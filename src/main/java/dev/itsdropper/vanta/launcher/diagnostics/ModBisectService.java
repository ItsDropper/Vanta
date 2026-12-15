package dev.itsdropper.vanta.launcher.diagnostics;

import dev.itsdropper.vanta.launcher.diagnostics.ModBisectSession.ModInfo;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.instance.InstalledModManager;
import dev.itsdropper.vanta.launcher.modrinth.DependencyRequirement;
import dev.itsdropper.vanta.launcher.modrinth.InstalledMod;
import dev.itsdropper.vanta.launcher.modrinth.InstalledModScanner;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** Connects mod searches to a real instance: reads its mods and keeps its mod records in step with renames. */
public final class ModBisectService {

    /** Components the game provides itself, so they never count as a mod to switch on. */
    private static final Set<String> PLATFORM_IDS = Set.of(
            "minecraft", "java", "java-runtime", "fabricloader", "fabric-loader", "quilt_loader", "forge", "neoforge");

    private final InstalledModScanner scanner = new InstalledModScanner();

    public static Path modsDirectory(Instance instance) {
        return instance.getDirectory().resolve("mods");
    }

    public static boolean hasSavedSearch(Instance instance) {
        return Files.isRegularFile(ModBisectSession.journalFor(modsDirectory(instance)));
    }

    public Optional<ModBisectSession> resume(Instance instance) throws IOException {
        return ModBisectSession.resume(modsDirectory(instance), renamerFor(instance));
    }

    public ModBisectSession start(Instance instance) throws IOException {
        return ModBisectSession.create(modsDirectory(instance), inspect(instance), renamerFor(instance));
    }

    /** The enabled mod files of an instance with the ids they provide and require. */
    public List<ModInfo> inspect(Instance instance) throws IOException {
        Path mods = modsDirectory(instance);
        if (!Files.isDirectory(mods)) {
            return List.of();
        }
        List<Path> jars;
        try (Stream<Path> files = Files.list(mods)) {
            jars = files.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                    .sorted().toList();
        }
        List<ModInfo> result = new ArrayList<>();
        for (Path jar : jars) {
            InstalledMod metadata = scanner.scanFile(jar);
            Set<String> provides = new LinkedHashSet<>();
            Set<String> requires = new LinkedHashSet<>();
            String modId = null;
            if (metadata != null) {
                modId = metadata.getModId();
                if (metadata.getDependencies() != null) {
                    for (DependencyRequirement dependency : metadata.getDependencies()) {
                        if (dependency != null && !dependency.isOptional() && dependency.getModId() != null
                                && !PLATFORM_IDS.contains(dependency.getModId().toLowerCase(Locale.ROOT))) {
                            requires.add(dependency.getModId());
                        }
                    }
                }
            }
            try {
                provides.addAll(scanner.scanFabricModuleVersions(jar).keySet());
            } catch (RuntimeException unreadable) {
                // A jar without readable module metadata simply provides nothing extra.
            }
            result.add(new ModInfo(jar.getFileName().toString(), modId, provides, requires));
        }
        return result;
    }

    /**
     * Starts a search over enabled mods that Vanta can prove it manages.
     * Manually installed jars are deliberately excluded and remain enabled
     * throughout the search.
     */
    public Optional<ModBisectSession> startManaged(Instance instance) throws IOException {
        if (instance == null || instance.getDirectory() == null) {
            throw new IllegalArgumentException("A valid instance is required.");
        }
        Map<String, dev.itsdropper.vanta.launcher.instance.InstalledModRecord> managedRecords = new HashMap<>();
        for (dev.itsdropper.vanta.launcher.instance.InstalledModRecord record
                : InstalledModManager.load(instance)) {
            String filename = record.getFilename();
            if (filename != null && filename.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                managedRecords.put(filename, record);
            }
        }
        if (managedRecords.isEmpty()) {
            return Optional.empty();
        }

        List<ModInfo> candidates = new ArrayList<>();
        Path mods = modsDirectory(instance);
        for (ModInfo mod : inspect(instance)) {
            dev.itsdropper.vanta.launcher.instance.InstalledModRecord record =
                    managedRecords.get(mod.filename());
            if (record == null || record.getModId() == null || record.getVersion() == null) {
                continue;
            }
            InstalledMod metadata = scanner.scanFile(mods.resolve(mod.filename()));
            // The registry is an ownership boundary, but a user may have replaced
            // a JAR without changing its filename. Require its embedded identity
            // and version to still match the recorded Vanta installation.
            if (metadata != null
                    && record.getModId().equalsIgnoreCase(metadata.getModId())
                    && record.getVersion().equals(metadata.getVersion())) {
                candidates.add(mod);
            }
        }
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(ModBisectSession.create(modsDirectory(instance), candidates, renamerFor(instance)));
    }

    /** A single metadata-declared incompatibility involving a Vanta-managed mod. */
    public record QuickConflict(String declaringModId, String incompatibleModId, String filename) {
    }

    /**
     * Finds one unambiguous, wildcard-version incompatibility declared by an installed mod.
     * Only the declaring JAR is offered for disabling, and only when its identity still
     * matches Vanta's installed-mod registry. Ambiguous or manually installed candidates
     * are deliberately left for the normal diagnostic/bisect flow.
     */
    public Optional<QuickConflict> findUniqueManagedConflict(Instance instance) throws IOException {
        if (instance == null || instance.getDirectory() == null) return Optional.empty();

        List<InstalledMod> installed = scanner.scan(instance);
        Map<String, List<InstalledMod>> byId = new HashMap<>();
        for (InstalledMod mod : installed) {
            if (mod != null && mod.getModId() != null) {
                byId.computeIfAbsent(mod.getModId().toLowerCase(Locale.ROOT), ignored -> new ArrayList<>())
                        .add(mod);
            }
        }

        List<QuickConflict> conflicts = new ArrayList<>();
        for (InstalledMod declaring : installed) {
            if (declaring == null || declaring.getModId() == null || declaring.getFilename() == null
                    || declaring.getBreaks() == null) continue;
            for (DependencyRequirement broken : declaring.getBreaks()) {
                if (broken == null || broken.getModId() == null
                        || !"*".equals(broken.getVersionConstraint())) continue;
                for (InstalledMod incompatible : byId.getOrDefault(
                        broken.getModId().toLowerCase(Locale.ROOT), List.of())) {
                    if (incompatible.getFilename().equals(declaring.getFilename())) continue;
                    conflicts.add(new QuickConflict(declaring.getModId(), incompatible.getModId(),
                            declaring.getFilename()));
                }
            }
        }

        if (conflicts.size() != 1) return Optional.empty();
        QuickConflict conflict = conflicts.get(0);
        boolean stillManaged = false;
        Path mods = modsDirectory(instance);
        for (dev.itsdropper.vanta.launcher.instance.InstalledModRecord record
                : InstalledModManager.load(instance)) {
            if (conflict.filename().equals(record.getFilename())
                    && record.getModId() != null
                    && record.getModId().equalsIgnoreCase(conflict.declaringModId())) {
                Path jar = mods.resolve(conflict.filename());
                InstalledMod metadata = scanner.scanFile(jar);
                stillManaged = metadata != null
                        && record.getVersion() != null
                        && record.getVersion().equals(metadata.getVersion())
                        && record.getModId().equalsIgnoreCase(metadata.getModId());
                break;
            }
        }
        return stillManaged ? Optional.of(conflict) : Optional.empty();
    }

    /**
     * Disables the exact managed JAR from a previously confirmed quick diagnosis.
     * The file is preserved as .DISABLED; registry changes are rolled back if they fail.
     */
    public void disableManagedConflict(Instance instance, QuickConflict conflict) throws IOException {
        if (instance == null || instance.getDirectory() == null || conflict == null) {
            throw new IllegalArgumentException("A valid instance and conflict are required.");
        }
        QuickConflict current = findUniqueManagedConflict(instance).orElseThrow(
                () -> new IOException("The incompatibility is no longer uniquely verified."));
        if (!current.equals(conflict)) {
            throw new IOException("The mod metadata changed after the repair was approved.");
        }

        Path mods = modsDirectory(instance).toAbsolutePath().normalize();
        if (Files.isSymbolicLink(mods)
                || !Files.isDirectory(mods, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("The instance mods directory is missing or unsafe.");
        }
        Path source = mods.resolve(conflict.filename()).normalize();
        Path destination = mods.resolve(conflict.filename() + ".DISABLED").normalize();
        if (!source.startsWith(mods) || !destination.startsWith(mods)
                || Files.isSymbolicLink(source)
                || !Files.isRegularFile(source, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                || Files.exists(destination, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("The mod file is missing, unsafe, or already has a disabled copy.");
        }

        // Same-directory rename; without REPLACE_EXISTING so a racing or pre-existing
        // disabled file can never be overwritten.
        Files.move(source, destination);
        try {
            int updatedRecords = InstalledModManager.renameByFilename(instance, conflict.filename(),
                    conflict.filename() + ".DISABLED");
            if (updatedRecords < 1) {
                throw new IOException("The managed-mod registry changed before the disable operation completed.");
            }
        } catch (IOException registryFailure) {
            try {
                Files.move(destination, source);
            } catch (IOException rollbackFailure) {
                registryFailure.addSuppressed(rollbackFailure);
            }
            throw registryFailure;
        }
    }

    private static ModBisectSession.Renamer renamerFor(Instance instance) {
        return (from, to) -> InstalledModManager.renameByFilename(instance, from, to);
    }
}
