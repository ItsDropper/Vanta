package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.launcher.modrinth.InstalledModScanner;
import dev.itsdropper.vanta.launcher.instance.InstalledModManager;
import dev.itsdropper.vanta.launcher.instance.WaitingMods;
import dev.itsdropper.vanta.launcher.instance.InstalledModRecord;
import dev.itsdropper.vanta.launcher.modrinth.*;
import dev.itsdropper.vanta.launcher.model.Instance;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Locale;

public class ModrinthService {
    private static final Map<String, String> DEPENDENCY_PROJECT_SLUG_ALIASES = Map.of(
            "oneconfigv1", "oneconfig"
    );

    static String modrinthSlugForDependency(String modId) {
        if (modId == null || modId.isBlank()) return modId;
        String normalized = modId.trim().toLowerCase(Locale.ROOT);
        return DEPENDENCY_PROJECT_SLUG_ALIASES.getOrDefault(normalized, normalized);
    }

    private final ModrinthClient client;
    private final InstalledModScanner installedModScanner = new InstalledModScanner();
    private final ModrinthCatalogService catalog;
    private final ModrinthDependencyResolver dependencies;
    private final ModrinthInstallService installer;
    private final ModrinthRepairService repair;

    public ModrinthService() {
        this(new ModrinthClient(), null);
    }

    ModrinthService(ModrinthClient client, ModrinthArtifactDownloader downloader) {
        this.client = client;
        catalog = new ModrinthCatalogService(client, installedModScanner);
        dependencies = downloader == null
                ? new ModrinthDependencyResolver(client, installedModScanner)
                : new ModrinthDependencyResolver(client, installedModScanner, downloader);
        installer = downloader == null
                ? new ModrinthInstallService(client, installedModScanner, catalog, dependencies)
                : new ModrinthInstallService(client, installedModScanner, catalog, dependencies, downloader);
        repair = new ModrinthRepairService(client, installedModScanner, catalog, dependencies, installer);
    }

    public List<ModrinthProject> searchMods(String query) throws IOException, InterruptedException { return catalog.searchMods(query); }

    public ModrinthSearchResult searchPage(
            String query,
            ModrinthContentType contentType,
            List<String> loaders,
            List<String> versions,
            List<String> categories,
            String index,
            int limit,
            int offset
    ) throws IOException, InterruptedException {
        return client.searchPage(
                query, contentType, loaders, versions, categories, index, limit, offset
        );
    }

    public List<ModrinthTag> getGameVersionTags() throws IOException, InterruptedException {
        return client.getGameVersionTags();
    }

    public List<ModrinthTag> getLoaderTags(ModrinthContentType contentType)
            throws IOException, InterruptedException {
        return client.getLoaderTags(contentType);
    }

    public List<ModrinthTag> getCategoryTags(ModrinthContentType contentType)
            throws IOException, InterruptedException {
        return client.getCategoryTags(contentType);
    }
    public List<ModrinthProject> searchMods(Instance instance, String query) throws IOException, InterruptedException { return catalog.searchMods(instance, query); }

    /**
     * Fast list search for the instance browser. Modrinth's search payload already
     * includes every field needed for result cards, so do not make a second request
     * to /project/{id} for each hit.
     */
    public List<ModrinthProject> searchModsFast(Instance instance, String query) throws IOException, InterruptedException {
        if (instance == null) throw new IllegalArgumentException("Instance cannot be null.");
        String loader = ModrinthLoaderIds.normalize(instance.getLoader());
        List<ModrinthSearchHit> hits = client.search(query, ModrinthContentType.MOD, loader, instance.getMinecraftVersion()).getHits();
        return mapSearchHits(hits);
    }

    /**
     * Paginated instance search. Loader and game version are implicit instance
     * constraints, not user-editable filters in BrowseModsView. Using the API
     * facets directly keeps total_hits and page boundaries accurate.
     */
    public ModrinthSearchResult searchModsPage(
            Instance instance,
            String query,
            String index,
            int limit,
            int offset
    ) throws IOException, InterruptedException {
        return searchModsPage(instance, query, index, limit, offset, true);
    }

    /**
     * Searches the instance mod catalog. Compatibility constraints are applied
     * only when requested by the caller; leaving them off deliberately exposes
     * the wider Modrinth catalog without changing the selected instance.
     */
    public ModrinthSearchResult searchModsPage(
            Instance instance,
            String query,
            String index,
            int limit,
            int offset,
            boolean compatibleOnly
    ) throws IOException, InterruptedException {
        if (instance == null) throw new IllegalArgumentException("Instance cannot be null.");
        List<String> loaders = List.of();
        List<String> versions = List.of();
        if (compatibleOnly) {
            String loader = ModrinthLoaderIds.normalize(instance.getLoader());
            loaders = loader == null || loader.isBlank()
                    || loader.equalsIgnoreCase("vanilla") ? List.of() : List.of(loader);
            versions = instance.getMinecraftVersion() == null
                    || instance.getMinecraftVersion().isBlank()
                    ? List.of() : List.of(instance.getMinecraftVersion());
        }
        return client.searchPage(
                query, ModrinthContentType.MOD, loaders, versions,
                List.of(), index, limit, offset
        );
    }

    public List<ModrinthProject> mapSearchHitsToProjects(List<ModrinthSearchHit> hits) {
        return mapSearchHits(hits);
    }

    /**
     * First-paint query matching the global browser: filter by loader but do not
     * wait for Modrinth's additional exact Minecraft-version facet.
     */
    public List<ModrinthProject> searchModsFastBroad(Instance instance, String query) throws IOException, InterruptedException {
        if (instance == null) throw new IllegalArgumentException("Instance cannot be null.");
        String loader = ModrinthLoaderIds.normalize(instance.getLoader());
        return mapSearchHits(client.search(query, ModrinthContentType.MOD, loader, null).getHits());
    }

    public List<ModrinthProject> getMostDownloadedModsFast(Instance instance) throws IOException, InterruptedException {
        if (instance == null) throw new IllegalArgumentException("Instance cannot be null.");
        String loader = ModrinthLoaderIds.normalize(instance.getLoader());
        List<ModrinthSearchHit> hits = client.getMostDownloaded(ModrinthContentType.MOD, loader, instance.getMinecraftVersion()).getHits();
        return mapSearchHits(hits);
    }

    public List<ModrinthProject> getMostDownloadedModsFastBroad(Instance instance) throws IOException, InterruptedException {
        if (instance == null) throw new IllegalArgumentException("Instance cannot be null.");
        String loader = ModrinthLoaderIds.normalize(instance.getLoader());
        return mapSearchHits(client.getMostDownloaded(ModrinthContentType.MOD, loader, null).getHits());
    }

    private List<ModrinthProject> mapSearchHits(List<ModrinthSearchHit> hits) {
        List<ModrinthProject> projects = new ArrayList<>();
        if (hits == null) return projects;
        for (ModrinthSearchHit hit : hits) {
            if (hit == null || hit.getProjectId() == null || hit.getProjectId().isBlank()) continue;
            projects.add(ModrinthProject.fromSearchHit(hit));
        }
        return projects;
    }

    public List<ModrinthProject> search(String query, ModrinthContentType contentType, String loader, String minecraftVersion) throws IOException, InterruptedException { return catalog.search(query, contentType, loader, minecraftVersion); }
    public List<ModrinthProject> getMostDownloadedMods(Instance instance) throws IOException, InterruptedException { return catalog.getMostDownloadedMods(instance); }
    public List<ModrinthProject> getMostDownloaded(ModrinthContentType contentType, String loader, String minecraftVersion) throws IOException, InterruptedException { return catalog.getMostDownloaded(contentType, loader, minecraftVersion); }
    public List<ModrinthProject> searchResourcePacks(String query, String minecraftVersion) throws IOException, InterruptedException { return catalog.searchResourcePacks(query, minecraftVersion); }
    public List<ModrinthProject> searchShaders(String query, String minecraftVersion) throws IOException, InterruptedException { return catalog.searchShaders(query, minecraftVersion); }
    public List<ModrinthProject> searchModpacks(String query, String minecraftVersion) throws IOException, InterruptedException { return catalog.searchModpacks(query, minecraftVersion); }
    public ModrinthProject getProjectBySlug(String slug) throws IOException, InterruptedException { return catalog.getProjectBySlug(slug); }
    public Path installMod(Instance instance, ModrinthProject project) throws IOException, InterruptedException {
        return installer.installMod(instance, project);
    }

    public Path installMod(Instance instance, ModrinthProject project,
                           java.util.function.Consumer<String> progress)
            throws IOException, InterruptedException {
        return installer.installMod(instance, project, progress);
    }
    public Path installModVersion(Instance instance, String projectId, ModrinthVersion version) throws IOException, InterruptedException { return installer.installModVersion(instance, projectId, version); }
    public List<ResolvedMod> resolveModGraph(Instance instance, List<ModrinthProject> roots, String requiredProjectId, List<String> requiredVersions) throws IOException, InterruptedException { return dependencies.resolveModGraph(instance, roots, requiredProjectId, requiredVersions); }
    public List<ResolvedMod> resolveModGraph(
            Instance instance,
            List<ModrinthProject> roots,
            java.util.Map<String, String> pinnedVersionIds
    ) throws IOException, InterruptedException {
        return dependencies.resolveModGraph(instance, roots, null, List.of(), pinnedVersionIds);
    }
    public List<Path> installResolvedGraph(Instance instance, List<ResolvedMod> resolved) throws IOException, InterruptedException { return installer.installResolvedGraph(instance, resolved); }
    public Path repairModDependency(Instance instance, String projectId, List<String> requiredVersions) throws IOException, InterruptedException { return repair.repairModDependency(instance, projectId, requiredVersions); }
    public Path installResourcePack(Instance instance, ModrinthProject project) throws IOException, InterruptedException { return installer.installResourcePack(instance, project); }
    public Path installShader(Instance instance, ModrinthProject project) throws IOException, InterruptedException { return installer.installShader(instance, project); }
    @Deprecated
    public Path installDataPack(Instance instance, ModrinthProject project) throws IOException { return installer.installDataPack(instance, project); }
    public Path installDataPack(Instance instance, Path worldDirectory, ModrinthProject project) throws IOException, InterruptedException { return installer.installDataPack(instance, worldDirectory, project); }

    /**
     * Repairs mandatory dependencies declared by installed mod metadata before
     * Minecraft is started. Optional recommendations are deliberately ignored.
     */
    public List<InstalledModScanner.MissingDependency> repairMissingRequiredDependencies(
            Instance instance,
            java.util.function.Consumer<String> progress
    ) throws IOException, InterruptedException {
        Objects.requireNonNull(instance, "instance");
        java.util.function.Consumer<String> reporter = progress == null ? ignored -> { } : progress;
        List<InstalledModScanner.MissingDependency> missing =
                installedModScanner.findMissingRequiredDependencies(instance);
        if (missing.isEmpty()) return List.of();

        List<InstalledModScanner.MissingDependency> repaired = new ArrayList<>();
        for (InstalledModScanner.MissingDependency dependency : missing) {
            String modId = dependency.modId();
            String projectSlug = modrinthSlugForDependency(modId);
            reporter.accept("Resolving required dependency " + modId
                    + (projectSlug.equalsIgnoreCase(modId) ? "" : " (Modrinth: " + projectSlug + ")") + "...");
            ModrinthProject project = null;
            try {
                project = catalog.getProjectBySlug(projectSlug);
            } catch (IOException notFoundBySlug) {
                // Some loader IDs have a different upstream project slug.
            }

            if (project == null) {
                List<ModrinthProject> candidates = catalog.searchMods(instance, projectSlug);
                if (candidates != null) {
                    project = candidates.stream()
                            .filter(candidate -> candidate != null
                                    && projectSlug.equalsIgnoreCase(candidate.getSlug()))
                            .findFirst().orElse(null);
                }
            }

            if (project == null || project.getProjectId() == null
                    || project.getProjectId().isBlank()) {
                throw new IOException("A required mod dependency '" + modId
                        + "' declared by '" + dependency.requestingModId()
                        + "' is missing, and Vanta could not identify an exact Modrinth project. "
                        + "Minecraft was not started.");
            }

            reporter.accept("Installing " + project.getTitle() + "...");
            repairModDependency(instance, project.getProjectId(), List.of());

            boolean installed = installedModScanner.scan(instance).stream()
                    .anyMatch(mod -> mod != null && mod.getModId() != null
                            && modId.equalsIgnoreCase(mod.getModId()));
            if (!installed) {
                throw new IOException("Vanta attempted to install required dependency '" + modId
                        + "' but it is still missing. Minecraft was not started.");
            }
            repaired.add(dependency);
        }

        List<InstalledModScanner.MissingDependency> remaining =
                installedModScanner.findMissingRequiredDependencies(instance);
        if (!remaining.isEmpty()) {
            String unresolved = remaining.stream()
                    .map(InstalledModScanner.MissingDependency::modId)
                    .distinct().collect(java.util.stream.Collectors.joining(", "));
            throw new IOException("Required mod dependencies remain unresolved: "
                    + unresolved + ". Minecraft was not started.");
        }
        return List.copyOf(repaired);
    }

    /**
     * Returns every release compatible with the selected instance. The Modrinth
     * API returns newest-first; preserve that order for the version picker.
     */
    public List<ModrinthVersion> getCompatibleVersions(Instance instance, String projectId)
            throws IOException, InterruptedException {
        Objects.requireNonNull(instance, "instance");
        if (projectId == null || projectId.isBlank()) {
            throw new IllegalArgumentException("A Modrinth project ID is required.");
        }
        List<ModrinthVersion> versions = client.getVersions(projectId);
        if (versions == null || versions.isEmpty()) return List.of();
        return versions.stream()
                .filter(Objects::nonNull)
                .filter(version -> version.getId() != null && !version.getId().isBlank())
                .filter(version -> catalog.isCompatible(
                        version, instance.getMinecraftVersion(), instance.getLoader()))
                .toList();
    }

    /**
     * Installs a user-selected historical or current release for a Vanta-managed
     * mod. It uses the normal transactional dependency installer and preserves
     * the mod's enabled/disabled state.
     */
    public Path installTrackedModVersion(
            Instance instance,
            InstalledModRecord installed,
            ModrinthVersion selected,
            java.util.function.Consumer<String> progress
    ) throws IOException, InterruptedException {
        Objects.requireNonNull(instance, "instance");
        if (installed == null || installed.getProjectId() == null || installed.getProjectId().isBlank()) {
            throw new IOException("The installed mod is not linked to a Modrinth project.");
        }
        if (selected == null || selected.getId() == null || selected.getId().isBlank()) {
            throw new IOException("Select a valid Modrinth version.");
        }
        if (selected.getProjectId() != null && !selected.getProjectId().isBlank()
                && !installed.getProjectId().equals(selected.getProjectId())) {
            throw new IOException("The selected release belongs to a different Modrinth project.");
        }
        if (!catalog.isCompatible(selected, instance.getMinecraftVersion(), instance.getLoader())) {
            throw new IOException("The selected release is not compatible with this Minecraft version and loader.");
        }
        return installTrackedModUpdate(instance, new ModUpdate(installed, selected, false), progress);
    }

    /**
     * Finds newer Modrinth releases for installed mods, including jars added by
     * hand or imported that Modrinth recognises by their exact file hash.
     */
    public List<ModUpdate> checkForModUpdates(Instance instance)
            throws IOException, InterruptedException {
        Objects.requireNonNull(instance, "instance");
        List<ModUpdate> updates = new ArrayList<>();
        Path modsDirectory = instance.getDirectory().resolve("mods").toAbsolutePath().normalize();
        identifyUntrackedMods(instance);

        for (InstalledModRecord installed : InstalledModManager.load(instance)) {
            if (installed == null || installed.getProjectId() == null
                    || installed.getProjectId().isBlank()) {
                continue;
            }

            String filename = installed.getFilename();
            if (filename == null || filename.isBlank()) {
                continue;
            }
            Path installedPath = modsDirectory.resolve(filename).normalize();
            if (!installedPath.startsWith(modsDirectory)) {
                continue;
            }

            List<ModrinthVersion> versions = client.getVersions(installed.getProjectId());
            ModrinthVersion latest = catalog.findCompatibleVersion(
                    versions, instance.getMinecraftVersion(), instance.getLoader());
            if (latest == null || latest.getId() == null || latest.getId().isBlank()) {
                continue;
            }

            boolean artifactMissing = !Files.isRegularFile(installedPath);
            if (artifactMissing || !latest.getId().equals(installed.getVersionId())) {
                updates.add(new ModUpdate(installed, latest, artifactMissing));
            }
        }
        return List.copyOf(updates);
    }

    /**
     * Installs one checked update through the normal transactional installer.
     * Disabled mods remain disabled after replacement.
     */
    public Path installTrackedModUpdate(Instance instance, ModUpdate update)
            throws IOException, InterruptedException {
        return installTrackedModUpdate(instance, update, ignored -> { });
    }

    public Path installTrackedModUpdate(
            Instance instance,
            ModUpdate update,
            java.util.function.Consumer<String> progress
    ) throws IOException, InterruptedException {
        Objects.requireNonNull(update, "update");
        InstalledModRecord previous = update.installed();
        if (previous == null || previous.getProjectId() == null
                || previous.getProjectId().isBlank()) {
            throw new IOException("The installed mod record has no valid project identity.");
        }

        boolean wasDisabled = previous.getFilename() != null
                && previous.getFilename().toLowerCase(java.util.Locale.ROOT).endsWith(".jar.disabled");
        Path installed = installer.installModVersion(instance, previous.getProjectId(), update.latest(), progress);
        if (!wasDisabled) {
            return installed;
        }

        Path disabled = installed.resolveSibling(installed.getFileName() + ".DISABLED");
        if (Files.exists(disabled)) {
            String filename = installed.getFileName().toString();
            String modName = filename.toLowerCase(Locale.ROOT).endsWith(".jar")
                    ? filename.substring(0, filename.length() - 4) : filename;
            disabled = installed.resolveSibling(modName + "." + java.util.UUID.randomUUID() + ".jar.DISABLED");
        }
        try {
            try {
                Files.move(installed, disabled, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(installed, disabled);
            }

            InstalledModRecord replacement = new InstalledModRecord(
                    previous.getProjectId(),
                    update.latest().getId(),
                    previous.getModId(),
                    update.latest().getVersionNumber(),
                    disabled.getFileName().toString());
            InstalledModManager.add(instance, replacement);
            return disabled;
        } catch (IOException failure) {
            if (Files.exists(disabled) && !Files.exists(installed)) {
                try {
                    Files.move(disabled, installed, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
            }
            throw failure;
        }
    }

    /**
     * Starts tracking enabled jars that were added by hand or imported, when
     * Modrinth hosts that exact file. Unrecognised jars are never touched.
     */
    void identifyUntrackedMods(Instance instance) throws InterruptedException {
        try {
            List<InstalledModRecord> records = InstalledModManager.load(instance);
            java.util.Set<String> trackedFiles = new java.util.HashSet<>();
            java.util.Set<String> trackedProjects = new java.util.HashSet<>();
            for (InstalledModRecord record : records) {
                trackedFiles.add(record.getFilename());
                trackedProjects.add(record.getProjectId());
            }
            java.util.Map<String, Path> untracked = new java.util.LinkedHashMap<>();
            for (Path jar : enabledJars(instance)) {
                if (!trackedFiles.contains(jar.getFileName().toString())) untracked.put(sha1(jar), jar);
            }
            if (untracked.isEmpty()) return;
            java.util.Map<String, ModrinthVersion> found =
                    client.getVersionsByHashes(List.copyOf(untracked.keySet()));
            for (java.util.Map.Entry<String, Path> entry : untracked.entrySet()) {
                ModrinthVersion version = found.get(entry.getKey());
                if (version == null || version.getId() == null || version.getProjectId() == null
                        || !trackedProjects.add(version.getProjectId())) {
                    continue;
                }
                String modId = null;
                try {
                    var scanned = installedModScanner.scanFile(entry.getValue());
                    if (scanned != null) modId = scanned.getModId();
                } catch (Exception unreadable) {
                    // The file hash already identifies it; the mod id is only a label.
                }
                InstalledModManager.add(instance, new InstalledModRecord(
                        version.getProjectId(), version.getId(), modId,
                        version.getVersionNumber(), entry.getValue().getFileName().toString()));
            }
        } catch (IOException | RuntimeException unavailable) {
            System.err.println("[Vanta Modrinth] Could not identify added mods: " + unavailable.getMessage());
        }
    }

    private static List<Path> enabledJars(Instance instance) throws IOException {
        Path mods = instance.getDirectory().resolve("mods").toAbsolutePath().normalize();
        if (!Files.isDirectory(mods)) return List.of();
        try (var files = Files.list(mods)) {
            return files.filter(file -> file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                    .filter(file -> Files.isRegularFile(file) && !Files.isSymbolicLink(file))
                    .sorted()
                    .toList();
        }
    }

    private static String sha1(Path file) throws IOException {
        try (var input = Files.newInputStream(file)) {
            var digest = java.security.MessageDigest.getInstance("SHA-1");
            byte[] buffer = new byte[65536];
            for (int read = input.read(buffer); read >= 0; read = input.read(buffer)) {
                digest.update(buffer, 0, read);
            }
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IOException(impossible);
        }
    }

    /**
     * What changing this instance to another Minecraft version would do to its mods.
     * Nothing is moved or downloaded.
     */
    public VersionChangePreview previewVersionChange(Instance instance, String minecraftVersion)
            throws IOException, InterruptedException {
        Objects.requireNonNull(instance, "instance");
        identifyUntrackedMods(instance);
        List<String> moving = new ArrayList<>();
        List<String> waiting = new ArrayList<>();
        java.util.Set<String> parked = WaitingMods.load(instance);
        java.util.Set<String> trackedFiles = new java.util.HashSet<>();
        for (InstalledModRecord record : InstalledModManager.load(instance)) {
            if (record.getFilename() == null || record.getProjectId() == null) continue;
            trackedFiles.add(record.getFilename());
            boolean disabled = isDisabled(record.getFilename());
            if (disabled && !parked.contains(record.getProjectId())) continue;
            ModrinthVersion compatible = catalog.findCompatibleVersion(
                    client.getVersions(record.getProjectId()), minecraftVersion, instance.getLoader());
            if (compatible == null) {
                waiting.add(label(record));
            } else if (disabled || !compatible.getId().equals(record.getVersionId())) {
                moving.add(label(record));
            }
        }
        List<String> unknown = enabledJars(instance).stream()
                .map(file -> file.getFileName().toString())
                // Vanta Client is updated from its own releases when the game launches.
                .filter(name -> !trackedFiles.contains(name) && !name.startsWith("dropperutils-"))
                .toList();
        return new VersionChangePreview(moving, waiting, unknown);
    }

    /**
     * Reconciles identified mods after a Minecraft/loader change. A mod with no
     * build for the new target is disabled and remembered; it is enabled again as
     * soon as a compatible release exists. Mods the user disabled stay disabled,
     * and jars Modrinth does not recognise are untouched.
     */
    public ModReconciliationResult reconcileManagedModsForCurrentVersion(
            Instance instance,
            java.util.function.Consumer<String> progress
    ) throws IOException, InterruptedException {
        Objects.requireNonNull(instance, "instance");
        identifyUntrackedMods(instance);
        return reconcile(instance, progress == null ? ignored -> { } : progress, null);
    }

    /** Brings back mods that were waiting for a build. Does no network work when there are none. */
    public ModReconciliationResult restoreWaitingMods(
            Instance instance,
            java.util.function.Consumer<String> progress
    ) throws IOException, InterruptedException {
        java.util.Set<String> waiting = WaitingMods.load(instance);
        if (waiting.isEmpty()) return new ModReconciliationResult(0, 0, List.of());
        return reconcile(instance, progress == null ? ignored -> { } : progress, waiting);
    }

    private ModReconciliationResult reconcile(
            Instance instance,
            java.util.function.Consumer<String> listener,
            java.util.Set<String> onlyProjects
    ) throws IOException, InterruptedException {
        Path modsDirectory = instance.getDirectory().resolve("mods").toAbsolutePath().normalize();
        int updated = 0;
        int disabled = 0;
        List<String> failures = new ArrayList<>();
        java.util.Map<String, ModrinthVersion> targets = new java.util.LinkedHashMap<>();

        // Switch off everything without a build first, so an outdated jar cannot
        // block the dependency checks of the mods that are updated afterwards.
        for (InstalledModRecord installed : InstalledModManager.load(instance)) {
            if (installed == null || installed.getProjectId() == null
                    || installed.getProjectId().isBlank()
                    || installed.getFilename() == null || installed.getFilename().isBlank()
                    || (onlyProjects != null && !onlyProjects.contains(installed.getProjectId()))) {
                continue;
            }
            Path installedPath = modsDirectory.resolve(installed.getFilename()).normalize();
            if (!installedPath.startsWith(modsDirectory) || Files.isSymbolicLink(installedPath)) {
                failures.add(label(installed));
                continue;
            }
            try {
                listener.accept("Checking " + label(installed) + "…");
                List<ModrinthVersion> versions = client.getVersions(installed.getProjectId());
                if (versions == null || versions.isEmpty()) {
                    throw new IOException("Modrinth returned no version data for project "
                            + installed.getProjectId() + "; leaving the installed mod unchanged.");
                }
                ModrinthVersion compatible = catalog.findCompatibleVersion(
                        versions, instance.getMinecraftVersion(), instance.getLoader());
                if (compatible != null && compatible.getId() != null && !compatible.getId().isBlank()) {
                    targets.put(installed.getProjectId(), compatible);
                } else if (!isDisabled(installed.getFilename()) && Files.isRegularFile(installedPath)) {
                    setEnabled(instance, installed, false);
                    WaitingMods.add(instance, installed.getProjectId());
                    disabled++;
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw interrupted;
            } catch (Exception failure) {
                failures.add(label(installed));
                System.err.println("[Vanta Modrinth] Could not reconcile "
                        + installed.getProjectId() + ": " + failure.getMessage());
            }
        }

        for (java.util.Map.Entry<String, ModrinthVersion> target : targets.entrySet()) {
            // A previous graph update may already have refreshed this project
            // as a dependency. Always reconcile the current registry entry.
            InstalledModRecord current = InstalledModManager.findByProjectId(instance, target.getKey());
            if (current == null) continue;
            boolean restoring = false;
            try {
                if (WaitingMods.load(instance).contains(target.getKey()) && isDisabled(current.getFilename())
                        && Files.isRegularFile(modsDirectory.resolve(current.getFilename()))) {
                    current = setEnabled(instance, current, true);
                    restoring = true;
                }
                boolean artifactMissing = !Files.isRegularFile(modsDirectory.resolve(current.getFilename()));
                if (artifactMissing || !target.getValue().getId().equals(current.getVersionId())) {
                    installTrackedModUpdate(instance,
                            new ModUpdate(current, target.getValue(), artifactMissing), listener);
                    updated++;
                } else if (restoring) {
                    updated++;
                }
                if (!isDisabled(InstalledModManager.findByProjectId(instance, target.getKey()).getFilename())) {
                    WaitingMods.remove(instance, target.getKey());
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw interrupted;
            } catch (Exception failure) {
                failures.add(label(current));
                System.err.println("[Vanta Modrinth] Could not reconcile "
                        + target.getKey() + ": " + failure.getMessage());
                // The old build is wrong for this version, so it must not stay switched on.
                if (restoring && Files.isRegularFile(modsDirectory.resolve(current.getFilename()))) {
                    setEnabled(instance, current, false);
                }
            }
        }

        return new ModReconciliationResult(updated, disabled, List.copyOf(failures));
    }

    private static boolean isDisabled(String filename) {
        return filename.toLowerCase(Locale.ROOT).endsWith(".jar.disabled");
    }

    private static String label(InstalledModRecord record) {
        return record.getModId() == null || record.getModId().isBlank()
                ? record.getFilename() : record.getModId();
    }

    private static InstalledModRecord setEnabled(Instance instance, InstalledModRecord record, boolean enabled)
            throws IOException {
        Path mods = instance.getDirectory().resolve("mods").toAbsolutePath().normalize();
        String name = record.getFilename();
        String target = enabled ? name.substring(0, name.length() - ".disabled".length()) : name + ".DISABLED";
        if (Files.exists(mods.resolve(target))) {
            if (enabled) throw new IOException("A mod file named " + target + " already exists.");
            target = name.substring(0, name.length() - 4) + "." + java.util.UUID.randomUUID() + ".jar.DISABLED";
        }
        Files.move(mods.resolve(name), mods.resolve(target));
        InstalledModRecord renamed = new InstalledModRecord(record.getProjectId(), record.getVersionId(),
                record.getModId(), record.getVersion(), target);
        try {
            InstalledModManager.add(instance, renamed);
        } catch (IOException failure) {
            Files.move(mods.resolve(target), mods.resolve(name));
            throw failure;
        }
        return renamed;
    }

    public record VersionChangePreview(List<String> moving, List<String> waiting, List<String> unknown) { }

    public record ModReconciliationResult(int updated, int disabled, List<String> failures) { }

    public record ModUpdate(InstalledModRecord installed, ModrinthVersion latest, boolean artifactMissing) {}

    public record ResolvedMod(String projectId, ModrinthVersion version) {}
}
