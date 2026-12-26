package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.launcher.modrinth.*;
import dev.itsdropper.vanta.launcher.instance.DownloadUtil;
import dev.itsdropper.vanta.launcher.model.Instance;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

/**
 * Picks one version of every mod needed by the requested projects.
 *
 * <p>A backtracking search over a list of open needs. A need comes either from Modrinth's
 * dependency list or from the loader metadata inside a JAR, which often declares more.
 * Version lists and JAR metadata are fetched in parallel ahead of the search.</p>
 */
public final class ModrinthDependencyResolver {
    /* Fabric's OneConfig API uses an internal mod ID that differs from the project slug. */
    private static final Map<String, String> MOD_ID_PROJECT_SLUG_ALIASES = Map.of("oneconfigv1", "oneconfig");
    private static final String FABRIC_API = "P7dR8mSH";
    /** Candidate picks allowed before giving up; a solvable graph needs roughly one per mod. */
    private static final int MAX_ATTEMPTS = 600;
    private static final long VERSION_LIST_TTL_NANOS = TimeUnit.MINUTES.toNanos(5);

    private static final ExecutorService FETCHERS = Executors.newFixedThreadPool(8, task -> {
        Thread thread = new Thread(task, "vanta-mod-fetch");
        thread.setDaemon(true);
        return thread;
    });

    private final ModrinthClient client;
    private final InstalledModScanner installedModScanner;
    private final ModrinthArtifactDownloader downloader;

    private final ConcurrentMap<String, CompletableFuture<List<ModrinthVersion>>> versionCache =
            new ConcurrentHashMap<>();
    /** Keyed by Modrinth version ID, whose file never changes. */
    private final ConcurrentMap<String, CompletableFuture<JarInfo>> modMetadataCache = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, String> modIdProjectCache = new ConcurrentHashMap<>();
    private long versionsFetchedAt = System.nanoTime();

    public ModrinthDependencyResolver(ModrinthClient client, InstalledModScanner installedModScanner) {
        this(client, installedModScanner, DownloadUtil::downloadFile);
    }

    ModrinthDependencyResolver(ModrinthClient client, InstalledModScanner installedModScanner,
                               ModrinthArtifactDownloader downloader) {
        this.client = client;
        this.installedModScanner = installedModScanner;
        this.downloader = downloader;
    }

    public synchronized void clearCaches() {
        versionCache.clear();
        modMetadataCache.clear();
        modIdProjectCache.clear();
    }

    public String normalizeLoader(String loader) {
        return ModrinthLoaderIds.normalize(loader);
    }

    public synchronized List<ModrinthService.ResolvedMod> resolveModGraph(
            Instance instance, List<ModrinthProject> rootProjects,
            String requiredProjectId, List<String> requiredVersions
    ) throws IOException, InterruptedException {
        return resolveModGraph(instance, rootProjects, requiredProjectId, requiredVersions, Map.of());
    }

    public synchronized List<ModrinthService.ResolvedMod> resolveModGraph(
            Instance instance, List<ModrinthProject> rootProjects,
            String requiredProjectId, List<String> requiredVersions,
            Map<String, String> pinnedVersionIds
    ) throws IOException, InterruptedException {
        if (instance == null) throw new IllegalArgumentException("Instance cannot be null.");
        if (rootProjects == null) return List.of();
        LinkedHashSet<String> roots = new LinkedHashSet<>();
        for (ModrinthProject project : rootProjects) {
            if (project != null && project.getProjectId() != null && !project.getProjectId().isBlank()) {
                roots.add(project.getProjectId());
            }
        }
        Request request = new Request(instance, requiredProjectId,
                requiredVersions == null ? List.of() : requiredVersions,
                pinnedVersionIds == null ? Map.of() : pinnedVersionIds,
                Map.of(), Map.of(), Map.of());
        return resolve(request, roots);
    }

    /**
     * Resolves one chosen release plus its dependencies for an instance that already has mods.
     *
     * @param preferred  installed version ID per project, kept whenever it still fits
     * @param untracked  mod ID and version of hand-added JARs, which are never replaced
     */
    synchronized List<ModrinthService.ResolvedMod> resolveInstall(
            Instance instance, String projectId, ModrinthVersion root,
            Map<String, String> preferred, Map<String, String> untracked
    ) throws IOException, InterruptedException {
        Request request = new Request(instance, null, List.of(), Map.of(),
                root == null ? Map.of() : Map.of(projectId, root), preferred, untracked);
        return resolve(request, new LinkedHashSet<>(List.of(projectId)));
    }

    /**
     * Resolves one replacement release, keeping installed releases wherever they still fit.
     * {@code alsoRoots} are installed projects that may move to make the replacement work.
     */
    synchronized List<ModrinthService.ResolvedMod> resolveSwitch(
            Instance instance, String projectId, ModrinthVersion release, List<String> alsoRoots,
            Map<String, String> preferred, Map<String, String> untracked
    ) throws IOException, InterruptedException {
        LinkedHashSet<String> roots = new LinkedHashSet<>();
        roots.add(projectId);
        roots.addAll(alsoRoots);
        Request request = new Request(instance, projectId, List.of(), Map.of(),
                Map.of(projectId, release), preferred, untracked);
        return resolve(request, roots);
    }

    public InstalledMod readModMetadata(ModrinthVersion version) throws IOException {
        try {
            JarInfo info = await(jarInfo(version));
            return info.mod();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while reading mod metadata.", interrupted);
        }
    }

    /** Releases of one project, shared with any resolution or prefetch already running. */
    List<ModrinthVersion> versions(String projectId) throws IOException, InterruptedException {
        return await(versionsFuture(projectId));
    }

    void prefetch(Collection<String> projectIds) {
        projectIds.forEach(this::versionsFuture);
    }

    // ---------------------------------------------------------------- search

    private record Request(Instance instance, String requiredProjectId, List<String> requiredVersions,
                           Map<String, String> pinned, Map<String, ModrinthVersion> chosenRoots,
                           Map<String, String> preferred, Map<String, String> untracked) {
    }

    /** Something still missing: a project (maybe at an exact version) or a loader mod ID. */
    private record Need(String projectId, String versionId, String modId, String constraint, String requiredBy) {
        static Need project(String projectId, String versionId, String requiredBy) {
            return new Need(projectId, versionId, null, null, requiredBy);
        }

        static Need mod(String modId, String constraint, String requiredBy) {
            return new Need(null, null, modId, constraint, requiredBy);
        }
    }

    /** A JAR's own metadata and every mod ID it provides, including bundled libraries. */
    private record JarInfo(InstalledMod mod, Map<String, String> provides) {
        static final JarInfo UNKNOWN = new JarInfo(null, Map.of());
    }

    private static final class Search {
        final Request request;
        final LinkedHashMap<String, ModrinthVersion> chosen = new LinkedHashMap<>();
        int attempts;
        String reason = "no compatible version was found";

        Search(Request request) {
            this.request = request;
        }
    }

    private List<ModrinthService.ResolvedMod> resolve(Request request, LinkedHashSet<String> roots)
            throws IOException, InterruptedException {
        if (roots.isEmpty()) return List.of();
        if (System.nanoTime() - versionsFetchedAt > VERSION_LIST_TTL_NANOS) {
            versionCache.clear();
            versionsFetchedAt = System.nanoTime();
        }
        prefetch(roots);

        // The most constrained root goes first, so a dead end shows up early.
        Map<String, Integer> choices = new HashMap<>();
        for (String root : roots) choices.put(root, versions(root).size());
        List<Need> needs = roots.stream()
                .sorted(Comparator.<String, Boolean>comparing(root -> !root.equals(request.requiredProjectId()))
                        .thenComparing(choices::get))
                .map(root -> Need.project(root, null, "the requested mods"))
                .toList();

        Search search = new Search(request);
        if (!solve(search, needs)) {
            throw new IOException("Could not resolve compatible dependency graph for Minecraft "
                    + request.instance().getMinecraftVersion() + " (" + request.instance().getLoader() + "): "
                    + search.reason + ".");
        }
        return search.chosen.entrySet().stream()
                .map(entry -> new ModrinthService.ResolvedMod(entry.getKey(), entry.getValue()))
                .toList();
    }

    private boolean solve(Search search, List<Need> needs) throws IOException, InterruptedException {
        if (needs.isEmpty()) return true;
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        Need need = needs.get(0);
        List<Need> rest = needs.subList(1, needs.size());

        if (need.projectId() == null) {
            String present = providedVersion(search, need.modId());
            if (present != null) {
                if (accepts(need, present)) return solve(search, rest);
                search.reason = need.requiredBy() + " needs " + need.modId() + " " + need.constraint()
                        + " but " + present + " is selected";
                return false;
            }
            String provider = findProject(search.request.instance(), need.modId());
            if (provider == null) {
                search.reason = need.requiredBy() + " needs the mod '" + need.modId()
                        + "', which has no matching build on Modrinth";
                return false;
            }
            need = new Need(provider, null, need.modId(), need.constraint(), need.requiredBy());
        }

        String projectId = need.projectId();
        ModrinthVersion existing = search.chosen.get(projectId);
        if (existing != null) {
            if (need.versionId() != null && !need.versionId().equals(existing.getId())) {
                search.reason = need.requiredBy() + " needs a different version of " + projectId;
                return false;
            }
            if (need.modId() != null) {
                String version = info(existing).provides().get(need.modId());
                if (version == null || !accepts(need, version)) {
                    search.reason = need.requiredBy() + " needs " + need.modId() + " " + need.constraint();
                    return false;
                }
            }
            return solve(search, rest);
        }

        List<ModrinthVersion> candidates = candidatesFor(search.request, need);
        if (candidates.isEmpty()) {
            search.reason = need.requiredBy() + " needs " + projectId + ", which has no usable release";
            return false;
        }
        for (ModrinthVersion candidate : candidates) {
            if (++search.attempts > MAX_ATTEMPTS) {
                search.reason = "too many conflicting combinations (" + search.reason + ")";
                return false;
            }
            JarInfo info;
            try {
                info = info(candidate);
            } catch (IOException unreadable) {
                search.reason = "could not download " + projectId + " " + candidate.getVersionNumber()
                        + ": " + unreadable.getMessage();
                continue;
            }
            if (need.modId() != null) {
                String version = info.provides().get(need.modId());
                if (version == null || !accepts(need, version)) {
                    search.reason = "no " + need.modId() + " release matches " + need.constraint();
                    continue;
                }
            }
            String manual = info.mod() == null ? null : search.request.untracked().get(info.mod().getModId());
            if (manual != null && !search.request.chosenRoots().containsKey(projectId)) {
                // The player supplied this mod by hand. Adding a second copy would stop the game.
                if (need.modId() == null || accepts(need, manual)) return solve(search, rest);
                search.reason = "your hand-added " + info.mod().getModId() + " " + manual + " does not satisfy "
                        + need.requiredBy() + " (" + need.constraint() + ")";
                return false;
            }
            String conflict = unmetEnvironment(search.request.instance(), info);
            if (conflict == null) conflict = conflict(search, projectId, candidate, info);
            if (conflict != null) {
                search.reason = conflict;
                continue;
            }
            search.chosen.put(projectId, candidate);
            List<Need> next = new ArrayList<>(needsOf(search, candidate, info));
            next.addAll(rest);
            if (solve(search, next)) return true;
            search.chosen.remove(projectId);
            if (search.attempts > MAX_ATTEMPTS) return false;
        }
        return false;
    }

    private List<ModrinthVersion> candidatesFor(Request request, Need need)
            throws IOException, InterruptedException {
        String projectId = need.projectId();
        String pinned = request.pinned().get(projectId);
        ModrinthVersion forced = request.chosenRoots().get(projectId);
        if (forced != null) {
            boolean fits = (need.versionId() == null || need.versionId().equals(forced.getId()));
            return fits ? List.of(forced) : List.of();
        }
        List<ModrinthVersion> candidates = new ArrayList<>(ModCompatibility.candidates(
                versions(projectId), request.instance().getMinecraftVersion(), request.instance().getLoader()));
        candidates.removeIf(version -> primaryFile(version) == null
                || need.versionId() != null && !need.versionId().equals(version.getId())
                || pinned != null && !pinned.equals(version.getId())
                || projectId.equals(request.requiredProjectId()) && !ModVersionRules.matchesRequiredVersions(
                        version.getVersionNumber(), request.requiredVersions()));
        String installed = request.preferred().get(projectId);
        if (installed != null) {
            candidates.sort(Comparator.comparing(version -> !installed.equals(version.getId())));
        }
        return candidates;
    }

    private List<Need> needsOf(Search search, ModrinthVersion version, JarInfo info)
            throws IOException, InterruptedException {
        Instance instance = search.request.instance();
        String name = info.mod() == null ? String.valueOf(version.getVersionNumber()) : info.mod().getModId();
        List<Need> needs = new ArrayList<>();
        for (ModrinthDependency dependency : dependenciesOf(version)) {
            if (!dependency.isRequired()) continue;
            String projectId = dependency.getProjectId();
            if (projectId == null || projectId.isBlank()) {
                // Some releases name only the exact file they need.
                if (dependency.getVersionId() == null || dependency.getVersionId().isBlank()) continue;
                ModrinthVersion named = client.getVersion(dependency.getVersionId());
                if (named == null) continue;
                projectId = named.getProjectId();
            }
            String versionId = dependency.getVersionId();
            needs.add(Need.project(projectId, versionId == null || versionId.isBlank() ? null : versionId, name));
            prefetch(List.of(projectId));
        }
        if (info.mod() == null) return needs;
        for (DependencyRequirement requirement : info.mod().getDependencies()) {
            if (requirement == null || requirement.isOptional()
                    || requirement.getModId() == null || requirement.getModId().isBlank()) {
                continue;
            }
            // Unmet game or loader requirements were already ruled out by unmetEnvironment.
            if (environment(instance, requirement.getModId(), requirement.getVersionConstraint()) != null) continue;
            if (info.provides().containsKey(requirement.getModId())) continue;
            needs.add(Need.mod(requirement.getModId(), requirement.getVersionConstraint(), name));
        }
        return needs;
    }

    /** Why this candidate cannot join the current selection, or null. */
    private String conflict(Search search, String projectId, ModrinthVersion candidate, JarInfo info)
            throws IOException, InterruptedException {
        for (Map.Entry<String, ModrinthVersion> entry : search.chosen.entrySet()) {
            ModrinthVersion other = entry.getValue();
            if (declaresIncompatible(candidate, entry.getKey()) || declaresIncompatible(other, projectId)) {
                return projectId + " and " + entry.getKey() + " are marked incompatible";
            }
            JarInfo otherInfo = info(other);
            String problem = breaks(info, otherInfo);
            if (problem == null) problem = breaks(otherInfo, info);
            if (problem == null) problem = rejects(candidate, info, entry.getKey(), other, otherInfo);
            if (problem == null) problem = rejects(other, otherInfo, projectId, candidate, info);
            if (problem != null) return problem;
        }
        return null;
    }

    private static String breaks(JarInfo breaking, JarInfo other) {
        if (breaking.mod() == null || breaking.mod().getBreaks() == null) return null;
        for (DependencyRequirement requirement : breaking.mod().getBreaks()) {
            String version = other.mod() == null ? null : other.mod().getModId().equals(requirement.getModId())
                    ? other.mod().getVersion() : null;
            if (version != null && ModVersionRules.matchesModVersionConstraint(
                    version, requirement.getVersionConstraint())) {
                return breaking.mod().getModId() + " breaks " + other.mod().getModId() + " " + version;
            }
        }
        return null;
    }

    /** Whether {@code requester}'s metadata rules out the other selected release. */
    private static String rejects(ModrinthVersion requester, JarInfo requesterInfo,
                                  String otherProjectId, ModrinthVersion other, JarInfo otherInfo) {
        for (ModrinthDependency declared : dependenciesOf(requester)) {
            // Modrinth's own declaration wins over the JAR's range.
            if (otherProjectId.equals(declared.getProjectId())) return null;
        }
        if (requesterInfo.mod() == null || otherInfo.mod() == null) return null;
        for (DependencyRequirement requirement : requesterInfo.mod().getDependencies()) {
            if (requirement == null || requirement.isOptional()
                    || !otherInfo.mod().getModId().equals(requirement.getModId())) {
                continue;
            }
            if (!ModVersionRules.matchesModVersionConstraint(
                    otherInfo.mod().getVersion(), requirement.getVersionConstraint())) {
                return requesterInfo.mod().getModId() + " does not accept " + requirement.getModId()
                        + " " + otherInfo.mod().getVersion();
            }
        }
        return null;
    }

    private static List<ModrinthDependency> dependenciesOf(ModrinthVersion version) {
        if (version.getDependencies() == null) return List.of();
        return version.getDependencies().stream().filter(Objects::nonNull).toList();
    }

    private static boolean declaresIncompatible(ModrinthVersion version, String projectId) {
        return dependenciesOf(version).stream()
                .anyMatch(dependency -> dependency.isIncompatible()
                        && projectId.equals(dependency.getProjectId()));
    }

    /** The version of {@code modId} already in the selection or added by hand, or null. */
    private String providedVersion(Search search, String modId) throws IOException, InterruptedException {
        for (ModrinthVersion version : search.chosen.values()) {
            String provided = info(version).provides().get(modId);
            if (provided != null) return provided;
        }
        return search.request.untracked().get(modId);
    }

    private static boolean accepts(Need need, String version) {
        // Bundled modules (Fabric API's, for one) carry their own simple version numbers.
        return ModVersionRules.matchesModVersionConstraint(version, need.constraint())
                || ModVersionRules.matchesFabricModuleConstraint(version, need.constraint());
    }

    /** A requirement on the game, loader or Java that this instance cannot meet, or null. */
    private String unmetEnvironment(Instance instance, JarInfo info) {
        if (info.mod() == null) return null;
        for (DependencyRequirement requirement : info.mod().getDependencies()) {
            if (requirement != null && !requirement.isOptional() && requirement.getModId() != null
                    && Boolean.FALSE.equals(environment(
                    instance, requirement.getModId(), requirement.getVersionConstraint()))) {
                return info.mod().getModId() + " needs " + requirement.getModId() + " "
                        + requirement.getVersionConstraint();
            }
        }
        return null;
    }

    /** True or false for something the game itself supplies; null when it is a real mod. */
    private Boolean environment(Instance instance, String modId, String constraint) {
        String id = modId.trim().toLowerCase(Locale.ROOT);
        String loader = ModrinthLoaderIds.normalize(instance.getLoader());
        String loaderVersion = instance.getLoaderVersion();
        Set<String> provided = switch (loader) {
            case "fabric" -> Set.of("fabricloader");
            case "quilt" -> Set.of("quilt_loader", "quiltloader");
            case "forge" -> Set.of("forge", "javafml");
            case "neoforge" -> Set.of("neoforge", "javafml");
            case "babric", "bta-babric" -> Set.of("babric");
            case "legacyfabric" -> Set.of("legacyfabric", "fabricloader");
            case "java-agent" -> Set.of("java-agent", "vanta_loader");
            default -> Set.of(loader);
        };
        // Quilt stands in for Fabric Loader under its own version numbers.
        if ("quilt".equals(loader) && "fabricloader".equals(id)) return true;
        if (provided.contains(id)) {
            return loaderVersion != null && !loaderVersion.isBlank()
                    && ModVersionRules.matchesModVersionConstraint(loaderVersion, constraint);
        }
        return switch (id) {
            case "minecraft" -> ModVersionRules.matchesModVersionConstraint(
                    instance.getMinecraftVersion(), constraint);
            case "java" -> ModVersionRules.matchesModVersionConstraint(Integer.toString(Math.max(
                    Runtime.version().feature(), javaFor(instance.getMinecraftVersion()))), constraint);
            // Fabric Loader 0.15+ ships MixinExtras itself.
            case "mixinextras" -> "fabric".equals(loader) || "quilt".equals(loader) ? true : null;
            default -> null;
        };
    }

    private static int javaFor(String minecraftVersion) {
        if (minecraftVersion.startsWith("26.")) return 25;
        return minecraftVersion.startsWith("1.20.5") || minecraftVersion.startsWith("1.20.6")
                || minecraftVersion.startsWith("1.21") ? 21 : 17;
    }

    // ---------------------------------------------------------------- lookups

    private String findProject(Instance instance, String modId) throws IOException, InterruptedException {
        String id = modId.trim().toLowerCase(Locale.ROOT);
        if ("fabric".equals(id) || id.startsWith("fabric-") && fabricApiProvides(instance, modId)) {
            return FABRIC_API;
        }
        String cached = modIdProjectCache.get(cacheKey(instance, id));
        if (cached != null) return cached;

        // Most mods use their mod ID as the project slug, which costs one request to confirm.
        String alias = MOD_ID_PROJECT_SLUG_ALIASES.get(id);
        LinkedHashSet<String> slugs = new LinkedHashSet<>();
        if (alias != null) slugs.add(alias);
        slugs.add(id);
        slugs.add(id.replace('_', '-'));
        for (String slug : slugs) {
            try {
                ModrinthProject project = client.getProject(slug);
                if (project != null && project.getProjectId() != null
                        && provides(instance, project.getProjectId(), modId)) {
                    modIdProjectCache.put(cacheKey(instance, id), project.getProjectId());
                    return project.getProjectId();
                }
            } catch (IOException notASlug) {
                // Fall through to search.
            }
        }
        List<ModrinthSearchHit> hits = client.search(alias == null ? modId : alias, ModrinthContentType.MOD,
                normalizeLoader(instance.getLoader()), instance.getMinecraftVersion()).getHits();
        if (hits == null) return null;
        for (ModrinthSearchHit hit : hits) {
            if (hit != null && hit.getProjectId() != null && provides(instance, hit.getProjectId(), modId)) {
                modIdProjectCache.put(cacheKey(instance, id), hit.getProjectId());
                return hit.getProjectId();
            }
        }
        return null;
    }

    private static String cacheKey(Instance instance, String modId) {
        return instance.getLoader() + '/' + instance.getMinecraftVersion() + '/' + modId;
    }

    private boolean fabricApiProvides(Instance instance, String modId) throws IOException, InterruptedException {
        return provides(instance, FABRIC_API, modId);
    }

    /** Checks the few newest releases; a project's mod IDs do not change between them. */
    private boolean provides(Instance instance, String projectId, String modId)
            throws IOException, InterruptedException {
        List<ModrinthVersion> releases = ModCompatibility.candidates(
                versions(projectId), instance.getMinecraftVersion(), instance.getLoader());
        for (ModrinthVersion release : releases.subList(0, Math.min(3, releases.size()))) {
            try {
                if (info(release).provides().containsKey(modId)) return true;
            } catch (IOException unreadable) {
                // Try the next release.
            }
        }
        return false;
    }

    private JarInfo info(ModrinthVersion version) throws IOException, InterruptedException {
        return await(jarInfo(version));
    }

    private CompletableFuture<List<ModrinthVersion>> versionsFuture(String projectId) {
        return cached(versionCache, projectId, () -> {
            List<ModrinthVersion> versions = client.getVersions(projectId);
            return versions == null ? List.of() : versions;
        });
    }

    private CompletableFuture<JarInfo> jarInfo(ModrinthVersion version) {
        ModrinthFile file = primaryFile(version);
        if (version.getId() == null || file == null || file.getUrl() == null || file.getUrl().isBlank()) {
            return CompletableFuture.completedFuture(JarInfo.UNKNOWN);
        }
        // Downloaded on the calling thread; a second caller waits on the same future.
        CompletableFuture<JarInfo> created = new CompletableFuture<>();
        CompletableFuture<JarInfo> running = modMetadataCache.putIfAbsent(version.getId(), created);
        if (running != null) return running;
        try {
            created.complete(downloadInfo(file));
        } catch (Exception failure) {
            modMetadataCache.remove(version.getId(), created);
            created.completeExceptionally(failure);
        }
        return created;
    }

    private JarInfo downloadInfo(ModrinthFile file) throws Exception {
        Path jar = Files.createTempFile("vanta-resolver-", ".jar");
        try {
            // Passing the checksum lets the installer reuse this download from the cache.
            downloader.download(file.getUrl(), jar,
                    file.getHashes() == null ? null : file.getHashes().get("sha1"));
            InstalledMod mod = installedModScanner.scanFile(jar);
            Map<String, String> provides = new HashMap<>(installedModScanner.scanFabricModuleVersions(jar));
            if (mod != null) provides.put(mod.getModId(), mod.getVersion());
            return new JarInfo(mod, Map.copyOf(provides));
        } finally {
            Files.deleteIfExists(jar);
        }
    }

    private static <T> CompletableFuture<T> cached(
            ConcurrentMap<String, CompletableFuture<T>> cache, String key, Callable<T> load) {
        CompletableFuture<T> created = new CompletableFuture<>();
        CompletableFuture<T> running = cache.putIfAbsent(key, created);
        if (running != null) return running;
        FETCHERS.execute(() -> {
            try {
                created.complete(load.call());
            } catch (Throwable failure) {
                cache.remove(key, created);
                created.completeExceptionally(failure);
            }
        });
        return created;
    }

    private static <T> T await(CompletableFuture<T> future) throws IOException, InterruptedException {
        try {
            return future.get();
        } catch (ExecutionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof IOException io) throw new IOException(io.getMessage(), io);
            if (cause instanceof InterruptedException) throw new InterruptedException();
            throw new IOException("Modrinth lookup failed: " + cause.getMessage(), cause);
        }
    }

    private static ModrinthFile primaryFile(ModrinthVersion version) {
        if (version == null || version.getFiles() == null || version.getFiles().isEmpty()) return null;
        return version.getFiles().stream().filter(ModrinthFile::isPrimary).findFirst()
                .orElse(version.getFiles().get(0));
    }
}
