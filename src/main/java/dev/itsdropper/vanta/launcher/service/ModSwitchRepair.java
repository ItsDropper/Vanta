package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.launcher.download.DownloadCenterService;
import dev.itsdropper.vanta.launcher.instance.InstalledModManager;
import dev.itsdropper.vanta.launcher.instance.InstalledModRecord;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.modrinth.*;

import java.io.IOException;
import java.util.*;
import java.util.function.Consumer;

/**
 * Repairs incompatible mods by switching one of them to another compatible release.
 *
 * <p>Nothing is disabled unless the player asks for it through {@link #turnOff}. A release is
 * only installed after its JAR metadata agrees with every other enabled mod.</p>
 */
public final class ModSwitchRepair {
    /** Releases tried per mod before giving up on it. */
    private static final int MAX_RELEASES = 8;

    /** An installed, Modrinth-tracked mod that is part of a conflict. */
    public record Culprit(String projectId, String versionId, String modId, String version,
                          String filename, String name) {
    }

    /** A successful switch, with any other mods that had to move with it. */
    public record Switched(Culprit culprit, String toVersion, List<String> alsoChanged) {
    }

    /** {@code switched} is null when no release of any culprit works; {@code reason} then says why. */
    public record Outcome(Switched switched, String reason) {
    }

    public interface Listener {
        default void searching(Culprit culprit) { }
        default void testing(Culprit culprit, String version, int number, int total) { }
        /** Download progress of the release being tested, 0 to 1. */
        default void downloading(Culprit culprit, double fraction) { }
        default void rejected(Culprit culprit, String version, String reason) { }
        default void installing(Culprit culprit, String version) { }
        default void noRelease(Culprit culprit) { }
    }

    private final ModrinthClient client;
    private final InstalledModScanner scanner;
    private final ModrinthDependencyResolver dependencies;
    private final ModrinthInstallService installer;
    private final ModrinthRepairService repair;

    public ModSwitchRepair() {
        this(new ModrinthClient(), new InstalledModScanner());
    }

    private ModSwitchRepair(ModrinthClient client, InstalledModScanner scanner) {
        this.client = client;
        this.scanner = scanner;
        this.dependencies = new ModrinthDependencyResolver(client, scanner);
        ModrinthCatalogService catalog = new ModrinthCatalogService(client, scanner);
        this.installer = new ModrinthInstallService(client, scanner, catalog, dependencies);
        this.repair = new ModrinthRepairService(client, scanner, catalog, dependencies, installer);
    }

    ModSwitchRepair(ModrinthClient client, InstalledModScanner scanner, ModrinthDependencyResolver dependencies,
                    ModrinthInstallService installer, ModrinthRepairService repair) {
        this.client = client;
        this.scanner = scanner;
        this.dependencies = dependencies;
        this.installer = installer;
        this.repair = repair;
    }

    /**
     * The tracked mods behind the given mod IDs, project IDs or file names, in the same order.
     * Hand-added JARs are never returned, because Vanta must not replace them.
     */
    public List<Culprit> culprits(Instance instance, Collection<String> keys) throws IOException {
        List<InstalledModRecord> records = InstalledModManager.load(instance);
        Map<String, InstalledMod> installed = new HashMap<>();
        for (InstalledMod mod : scanner.scan(instance)) {
            if (mod != null && mod.getFilename() != null) installed.put(mod.getFilename(), mod);
        }
        Map<String, Culprit> found = new LinkedHashMap<>();
        for (String key : keys) {
            if (key == null || key.isBlank()) continue;
            for (InstalledModRecord record : records) {
                if (record.getProjectId() == null || record.getVersionId() == null) continue;
                InstalledMod mod = installed.get(record.getFilename());
                if (mod == null) continue;
                if (key.equalsIgnoreCase(mod.getModId()) || key.equals(record.getProjectId())
                        || key.equals(record.getFilename())) {
                    found.putIfAbsent(record.getProjectId(), new Culprit(record.getProjectId(),
                            record.getVersionId(), mod.getModId(), mod.getVersion(), record.getFilename(),
                            displayName(mod.getModId())));
                }
            }
        }
        return List.copyOf(found.values());
    }

    /** "sodium-extra" reads as "Sodium Extra". */
    public static String displayName(String modId) {
        StringBuilder name = new StringBuilder();
        for (String word : modId.split("[-_]+")) {
            if (word.isEmpty()) continue;
            if (!name.isEmpty()) name.append(' ');
            name.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return name.isEmpty() ? modId : name.toString();
    }

    /** Tries each culprit in turn until one of its other releases fits, then installs that release. */
    public Outcome repair(Instance instance, List<Culprit> culprits, Listener listener)
            throws IOException, InterruptedException {
        String reason = "none of these mods is tracked by Vanta";
        Map<String, Set<String>> tried = RepairAttempts.load(instance);
        for (Culprit culprit : culprits) {
            listener.searching(culprit);
            List<ModrinthVersion> releases = new ArrayList<>(ModCompatibility.candidates(
                    dependencies.versions(culprit.projectId()),
                    instance.getMinecraftVersion(), instance.getLoader()));
            releases.removeIf(release -> culprit.versionId().equals(release.getId())
                    || tried.getOrDefault(culprit.projectId(), Set.of()).contains(release.getId()));
            if (releases.size() > MAX_RELEASES) releases = releases.subList(0, MAX_RELEASES);
            reason = culprit.name() + " has no other release for Minecraft " + instance.getMinecraftVersion();

            for (int i = 0; i < releases.size(); i++) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                ModrinthVersion release = releases.get(i);
                listener.testing(culprit, release.getVersionNumber(), i + 1, releases.size());
                Consumer<List<DownloadCenterService.Task>> watcher = downloadWatcher(culprit, release, listener);
                DownloadCenterService.getInstance().addListener(watcher);
                Plan plan;
                try {
                    plan = plan(instance, culprit, release);
                } catch (IOException unfit) {
                    reason = unfit.getMessage();
                    listener.rejected(culprit, release.getVersionNumber(), reason);
                    continue;
                } finally {
                    DownloadCenterService.getInstance().removeListener(watcher);
                }
                listener.installing(culprit, release.getVersionNumber());
                apply(instance, plan.changes());
                RepairAttempts.record(instance, culprit.projectId(), culprit.versionId(), release.getId());
                return new Outcome(new Switched(culprit, release.getVersionNumber(), plan.alsoChanged()), null);
            }
            listener.noRelease(culprit);
        }
        return new Outcome(null, reason);
    }

    /** Turns one mod off because the player chose to. The JAR is kept as .DISABLED. */
    public void turnOff(Instance instance, Culprit culprit) throws IOException, InterruptedException {
        ModrinthGraphInstallTransaction.execute(instance, () -> {
            repair.removeInstalledMod(instance, culprit.projectId());
            return null;
        });
    }

    private static Consumer<List<DownloadCenterService.Task>> downloadWatcher(
            Culprit culprit, ModrinthVersion release, Listener listener) {
        Set<String> urls = new HashSet<>();
        if (release.getFiles() != null) release.getFiles().forEach(file -> urls.add(file.getUrl()));
        return tasks -> tasks.stream()
                .filter(task -> task.active() && urls.contains(task.source()))
                .findFirst()
                .ifPresent(task -> listener.downloading(culprit, task.progress()));
    }

    private record Plan(List<ModrinthService.ResolvedMod> changes, List<String> alsoChanged) {
    }

    /** The smallest set of installs that puts {@code release} in place, or why it cannot be. */
    private Plan plan(Instance instance, Culprit culprit, ModrinthVersion release)
            throws IOException, InterruptedException {
        Map<String, InstalledModRecord> records = new LinkedHashMap<>();
        for (InstalledModRecord record : InstalledModManager.load(instance)) {
            if (record.getProjectId() != null && !isDisabled(record)) records.put(record.getProjectId(), record);
        }
        List<InstalledMod> enabled = scanner.scan(instance).stream()
                .filter(mod -> mod != null && mod.getFilename() != null
                        && !mod.getFilename().toLowerCase(Locale.ROOT).endsWith(".disabled"))
                .toList();
        Map<String, String> preferred = new HashMap<>();
        records.forEach((project, record) -> preferred.put(project, record.getVersionId()));
        Set<String> managedFiles = new HashSet<>();
        records.values().forEach(record -> managedFiles.add(record.getFilename()));
        Map<String, String> handAdded = new HashMap<>();
        enabled.stream().filter(mod -> !managedFiles.contains(mod.getFilename()))
                .forEach(mod -> handAdded.put(mod.getModId(), mod.getVersion()));

        // First move only this mod. If that leaves a mod that needs it unhappy, let those move too.
        IOException firstFailure;
        try {
            return verified(instance, culprit, release, List.of(), records, enabled, preferred, handAdded);
        } catch (IOException failure) {
            firstFailure = failure;
        }
        List<String> dependents = dependents(culprit.projectId(), records);
        if (dependents.isEmpty()) throw firstFailure;
        return verified(instance, culprit, release, dependents, records, enabled, preferred, handAdded);
    }

    private Plan verified(Instance instance, Culprit culprit, ModrinthVersion release, List<String> alsoRoots,
                          Map<String, InstalledModRecord> records, List<InstalledMod> enabled,
                          Map<String, String> preferred, Map<String, String> handAdded)
            throws IOException, InterruptedException {
        List<ModrinthService.ResolvedMod> graph = dependencies.resolveSwitch(
                instance, culprit.projectId(), release, alsoRoots, preferred, handAdded);
        List<ModrinthService.ResolvedMod> changes = graph.stream()
                .filter(mod -> !mod.version().getId().equals(preferred.get(mod.projectId())))
                .toList();

        // What the mods folder would look like afterwards, according to the JARs themselves.
        Set<String> replacedFiles = new HashSet<>();
        List<InstalledMod> incoming = new ArrayList<>();
        for (ModrinthService.ResolvedMod change : changes) {
            InstalledModRecord old = records.get(change.projectId());
            if (old != null) replacedFiles.add(old.getFilename());
            InstalledMod metadata = dependencies.readModMetadata(change.version());
            if (metadata != null) incoming.add(metadata);
        }
        List<InstalledMod> staying = enabled.stream()
                .filter(mod -> !replacedFiles.contains(mod.getFilename()))
                .toList();
        for (InstalledMod added : incoming) {
            for (InstalledMod other : staying) {
                if (added.getModId() != null && added.getModId().equals(other.getModId())) continue;
                String problem = problem(added, other);
                if (problem == null) problem = problem(other, added);
                if (problem != null) throw new IOException(problem);
            }
        }

        List<String> alsoChanged = new ArrayList<>();
        for (ModrinthService.ResolvedMod change : changes) {
            if (change.projectId().equals(culprit.projectId())) continue;
            InstalledModRecord old = records.get(change.projectId());
            alsoChanged.add((old == null ? change.projectId() : old.getModId())
                    + " " + change.version().getVersionNumber());
        }
        return new Plan(changes, List.copyOf(alsoChanged));
    }

    /** What {@code mod} declares that {@code other} violates, or null. */
    private static String problem(InstalledMod mod, InstalledMod other) {
        if (other.getModId() == null || other.getVersion() == null) return null;
        if (mod.getBreaks() != null) {
            for (DependencyRequirement broken : mod.getBreaks()) {
                if (other.getModId().equals(broken.getModId()) && ModVersionRules.matchesModVersionConstraint(
                        other.getVersion(), broken.getVersionConstraint())) {
                    return mod.getModId() + " breaks " + other.getModId() + " " + other.getVersion();
                }
            }
        }
        if (mod.getDependencies() != null) {
            for (DependencyRequirement needed : mod.getDependencies()) {
                if (needed != null && !needed.isOptional() && other.getModId().equals(needed.getModId())
                        && !ModVersionRules.matchesModVersionConstraint(
                        other.getVersion(), needed.getVersionConstraint())) {
                    return mod.getModId() + " needs " + needed.getModId() + " " + needed.getVersionConstraint();
                }
            }
        }
        return null;
    }

    /** Installed projects whose current release requires {@code projectId}. */
    private List<String> dependents(String projectId, Map<String, InstalledModRecord> records)
            throws IOException, InterruptedException {
        dependencies.prefetch(records.keySet());
        List<String> dependents = new ArrayList<>();
        for (InstalledModRecord record : records.values()) {
            for (ModrinthVersion version : dependencies.versions(record.getProjectId())) {
                if (!record.getVersionId().equals(version.getId()) || version.getDependencies() == null) continue;
                if (version.getDependencies().stream().anyMatch(dependency -> dependency != null
                        && dependency.isRequired() && projectId.equals(dependency.getProjectId()))) {
                    dependents.add(record.getProjectId());
                }
            }
        }
        return dependents;
    }

    private void apply(Instance instance, List<ModrinthService.ResolvedMod> changes)
            throws IOException, InterruptedException {
        ModrinthGraphInstallTransaction.execute(instance, () -> {
            for (ModrinthService.ResolvedMod change : changes) {
                repair.removeInstalledMod(instance, change.projectId());
            }
            installer.installResolvedGraph(instance, changes);
            return null;
        });
    }

    private static boolean isDisabled(InstalledModRecord record) {
        return record.getFilename() == null
                || record.getFilename().toLowerCase(Locale.ROOT).endsWith(".disabled");
    }
}
