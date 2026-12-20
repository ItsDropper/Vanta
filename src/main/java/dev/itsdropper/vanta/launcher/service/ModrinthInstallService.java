package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.launcher.instance.*;
import dev.itsdropper.vanta.launcher.modrinth.*;
import dev.itsdropper.vanta.launcher.model.Instance;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

public final class ModrinthInstallService {
    private final ModrinthClient client;
    private final InstalledModScanner installedModScanner;
    private final ModrinthCatalogService catalog;
    private final ModrinthDependencyResolver dependencies;
    private final ModrinthArtifactDownloader downloader;

    private static void recordTimeline(Instance instance, LaunchHistoryRepository.Outcome outcome, String message) {
        try {
            new LaunchHistoryRepository().recordActivity(instance, outcome, message);
        } catch (IOException | RuntimeException failure) {
            System.err.println("[Vanta Timeline] Could not record Modrinth activity: "
                    + failure.getClass().getSimpleName());
        }
    }

    public ModrinthInstallService(ModrinthClient client, InstalledModScanner installedModScanner,
                                  ModrinthCatalogService catalog, ModrinthDependencyResolver dependencies) {
        this(client, installedModScanner, catalog, dependencies, DownloadUtil::downloadFile);
    }

    ModrinthInstallService(ModrinthClient client, InstalledModScanner installedModScanner,
                           ModrinthCatalogService catalog, ModrinthDependencyResolver dependencies,
                           ModrinthArtifactDownloader downloader) {
        this.client = Objects.requireNonNull(client, "client");
        this.installedModScanner = Objects.requireNonNull(installedModScanner, "installedModScanner");
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.dependencies = Objects.requireNonNull(dependencies, "dependencies");
        this.downloader = Objects.requireNonNull(downloader, "downloader");
    }

    /**
     * Restores any interrupted Modrinth graph installation before an instance
     * is exposed to the launcher or used to start Minecraft.
     */
    public static void recoverPendingTransactions(Instance instance) throws IOException {
        ModrinthGraphInstallTransaction.recover(instance);
    }

public Path installMod(
            Instance instance,
            ModrinthProject project
    ) throws IOException, InterruptedException {

        if (instance == null) {
            throw new IllegalArgumentException(
                    "Instance cannot be null."
            );
        }

        if (project == null) {
            throw new IllegalArgumentException(
                    "Project cannot be null."
            );
        }

        if (!ModrinthContentType.MOD
                .getApiValue()
                .equals(project.getProjectType())) {

            throw new IOException(
                    "Project is not a mod."
            );
        }

        return installMod(instance, project, ignored -> { });
    }

    public Path installMod(Instance instance, ModrinthProject project, Consumer<String> progress)
            throws IOException, InterruptedException {
        if (instance == null || project == null) {
            throw new IllegalArgumentException("Instance and project are required.");
        }
        if (!ModrinthContentType.MOD.getApiValue().equals(project.getProjectType())) {
            throw new IOException("Project is not a mod.");
        }
        Consumer<String> listener = progress == null ? ignored -> { } : progress;
        reportProgress(listener, "Resolving dependencies for " + project.getTitle() + "…");
        Path installed = ModrinthGraphInstallTransaction.execute(instance, () ->
                installModProject(instance, project.getProjectId(), new HashSet<>(), listener));
        recordTimeline(instance, LaunchHistoryRepository.Outcome.MOD_INSTALLED,
                "Installed Modrinth mod: " + project.getTitle());
        return installed;
    }

public Path installModVersion(
            Instance instance,
            String projectId,
            ModrinthVersion version
    ) throws IOException, InterruptedException {

        if (instance == null || projectId == null || projectId.isBlank() || version == null) {
            throw new IllegalArgumentException("Invalid mod version installation request.");
        }

        return installModVersion(instance, projectId, version, ignored -> { });
    }

    public Path installModVersion(Instance instance, String projectId, ModrinthVersion version,
                                  Consumer<String> progress) throws IOException, InterruptedException {
        if (instance == null || projectId == null || projectId.isBlank() || version == null) {
            throw new IllegalArgumentException("Invalid mod version installation request.");
        }
        Consumer<String> listener = progress == null ? ignored -> { } : progress;
        Path installed = ModrinthGraphInstallTransaction.execute(instance, () ->
                installModVersion(instance, projectId, version, new HashSet<>(), listener));
        recordTimeline(instance, LaunchHistoryRepository.Outcome.MOD_UPDATED,
                "Installed selected Modrinth version for project " + projectId);
        return installed;
    }

public List<Path> installResolvedGraph(
            Instance instance,
            List<ModrinthService.ResolvedMod> resolvedMods
    ) throws IOException, InterruptedException {

        if (instance == null) {
            throw new IllegalArgumentException(
                    "Instance cannot be null."
            );
        }

        if (resolvedMods == null
                || resolvedMods.isEmpty()) {

            return List.of();
        }

        List<ModrinthService.ResolvedMod> validated = validateResolvedGraph(resolvedMods);
        if (validated.isEmpty()) {
            return List.of();
        }

        return installResolvedGraph(instance, validated, ignored -> { });
    }

    public List<Path> installResolvedGraph(Instance instance,
            List<ModrinthService.ResolvedMod> resolvedMods, Consumer<String> progress)
            throws IOException, InterruptedException {
        if (instance == null) throw new IllegalArgumentException("Instance cannot be null.");
        if (resolvedMods == null || resolvedMods.isEmpty()) return List.of();
        List<ModrinthService.ResolvedMod> validated = validateResolvedGraph(resolvedMods);
        if (validated.isEmpty()) return List.of();
        Consumer<String> listener = progress == null ? ignored -> { } : progress;
        List<Path> installed = ModrinthGraphInstallTransaction.execute(instance, () -> {
            List<Path> result = new ArrayList<>(validated.size());
            for (ModrinthService.ResolvedMod resolved : validated) {
                result.add(installResolvedVersion(
                        instance, resolved.projectId(), resolved.version(), listener));
            }
            return List.copyOf(result);
        });
        recordTimeline(instance, LaunchHistoryRepository.Outcome.MOD_INSTALLED,
                "Installed " + installed.size() + " resolved Modrinth mods as one dependency transaction");
        return installed;
    }


    private static List<ModrinthService.ResolvedMod> validateResolvedGraph(
            List<ModrinthService.ResolvedMod> resolvedMods
    ) throws IOException {
        Map<String, String> selectedVersions = new LinkedHashMap<>();
        List<ModrinthService.ResolvedMod> validated = new ArrayList<>(resolvedMods.size());

        for (ModrinthService.ResolvedMod resolved : resolvedMods) {
            if (resolved == null || resolved.projectId() == null || resolved.projectId().isBlank()
                    || resolved.version() == null || resolved.version().getId() == null
                    || resolved.version().getId().isBlank()) {
                throw new IOException("Resolved mod graph contains an incomplete entry.");
            }

            String previousVersion = selectedVersions.putIfAbsent(
                    resolved.projectId(), resolved.version().getId());
            if (previousVersion != null) {
                if (!previousVersion.equals(resolved.version().getId())) {
                    throw new IOException("Resolved mod graph selects conflicting versions for project "
                            + resolved.projectId() + ".");
                }
                continue;
            }
            validated.add(resolved);
        }
        return List.copyOf(validated);
    }

private void removeInstalledMod(
            Instance instance,
            String projectId
    ) throws IOException {

        if (instance == null || projectId == null || projectId.isBlank()) {
            return;
        }

        InstalledModRecord existing = InstalledModManager.findByProjectId(instance, projectId);
        if (existing != null && existing.getFilename() != null) {
            Path modsDirectory = instance.getDirectory().resolve("mods").toAbsolutePath().normalize();
            Path installedFile = resolveTrackedModPath(modsDirectory, existing.getFilename());
            if (Files.isRegularFile(installedFile)
                    && !installedFile.getFileName().toString().toLowerCase(java.util.Locale.ROOT)
                    .endsWith(".disabled")) {
                quarantineManagedFile(instance, installedFile, installedFile);
            }
        }

        InstalledModManager.removeByProjectId(instance, projectId);
    }

    /**
     * Retains a superseded or excluded managed JAR as a disabled file.
     * Both paths are journaled before the move so an interrupted graph transaction
     * restores the original file rather than losing it.
     */
    private static Path quarantineManagedFile(Instance instance, Path source, Path originalPath)
            throws IOException {
        Path disabled = originalPath.resolveSibling(originalPath.getFileName() + ".DISABLED");
        if (Files.exists(disabled)) {
            String originalName = originalPath.getFileName().toString();
            String modName = originalName.toLowerCase(java.util.Locale.ROOT).endsWith(".jar")
                    ? originalName.substring(0, originalName.length() - 4) : originalName;
            disabled = originalPath.resolveSibling(
                    modName + "." + UUID.randomUUID() + ".jar.DISABLED");
        }
        ModrinthGraphInstallTransaction.registerManagedPath(instance, source);
        ModrinthGraphInstallTransaction.registerManagedPath(instance, disabled);
        moveFile(source, disabled);
        return disabled;
    }

private Path installResolvedVersion(
            Instance instance,
            String projectId,
            ModrinthVersion version,
            Consumer<String> progress
    ) throws IOException, InterruptedException {

        if (projectId == null || projectId.isBlank() || version == null
                || version.getId() == null || version.getId().isBlank()) {
            throw new IOException("Resolved Modrinth installation has an invalid project or version identity.");
        }
        if (version.getProjectId() != null && !version.getProjectId().isBlank()
                && !projectId.equals(version.getProjectId())) {
            throw new IOException("Resolved Modrinth version belongs to a different project: " + projectId);
        }

        ModrinthFile file = catalog.findPrimaryFile(version);
        if (file == null || file.getUrl() == null || file.getUrl().isBlank()) {
            throw new IOException("Modrinth version has no downloadable file: " + projectId);
        }

        Path modsDirectory = instance.getDirectory().resolve("mods").toAbsolutePath().normalize();
        Files.createDirectories(modsDirectory);

        InstalledModRecord existing = InstalledModManager.findByProjectId(instance, projectId);
        if (existing != null && version.getId().equals(existing.getVersionId())
                && existing.getFilename() != null) {
            Path existingFile = resolveTrackedModPath(modsDirectory, existing.getFilename());
            if (Files.isRegularFile(existingFile)) {
                try {
                    ModrinthFileIntegrity.verify(existingFile, file);
                    return existingFile;
                } catch (IOException integrityFailure) {
                    // A registry match is not proof that the bytes are still intact.
                    // Keep the old file in the transaction rollback path and reinstall.
                    System.err.println("Installed Modrinth artifact failed checksum verification; reinstalling "
                            + existingFile.getFileName());
                }
            }
        }

        String filename = catalog.sanitizeFilename(file.getFilename());
        if (filename == null || filename.isBlank()) {
            throw new IOException("Modrinth returned an invalid mod filename.");
        }
        Path installedFile = modsDirectory.resolve(filename).normalize();
        if (!installedFile.startsWith(modsDirectory)) {
            throw new IOException("Mod filename escapes the instance mods directory.");
        }

        Path previousFile = existing == null || existing.getFilename() == null
                ? null : resolveTrackedModPath(modsDirectory, existing.getFilename());
        if (Files.exists(installedFile) && (previousFile == null || !installedFile.equals(previousFile))) {
            throw new IOException("A different file already exists at " + installedFile.getFileName()
                    + "; refusing to overwrite an untracked mod.");
        }

        Path stagedFile = modsDirectory.resolve(".vanta-stage-" + UUID.randomUUID() + ".jar");
        Path rollbackFile = previousFile != null && Files.isRegularFile(previousFile)
                ? modsDirectory.resolve(".vanta-rollback-" + UUID.randomUUID() + ".jar") : null;
        boolean previousMoved = false;
        boolean newFilePublished = false;

        // Persist every destination and temporary path before the first filesystem
        // mutation so startup recovery can clean even a crash between publication
        // and the installed-mod registry update.
        ModrinthGraphInstallTransaction.registerManagedPath(instance, installedFile);
        ModrinthGraphInstallTransaction.registerManagedPath(instance, stagedFile);
        if (rollbackFile != null) {
            ModrinthGraphInstallTransaction.registerManagedPath(instance, rollbackFile);
        }
        if (previousFile != null) {
            ModrinthGraphInstallTransaction.registerManagedPath(instance, previousFile);
        }

        try {
            // Download to a unique staging file; never touch the installed version during transfer.
            reportProgress(progress, "Downloading " + filename + "…");
            String expectedSha1 = ModrinthFileIntegrity.expectedSha1(file);
            downloader.download(file.getUrl(), stagedFile, expectedSha1);
            ModrinthFileIntegrity.verify(stagedFile, file);
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException("Mod installation was cancelled.");
            }
            if (!Files.isRegularFile(stagedFile) || Files.size(stagedFile) == 0) {
                throw new IOException("Downloaded mod file is empty or missing.");
            }
            if (file.getSize() > 0 && Files.size(stagedFile) != file.getSize()) {
                throw new IOException("Downloaded mod size does not match Modrinth metadata.");
            }

            reportProgress(progress, "Validating " + filename + "…");
            InstalledMod scanned = installedModScanner.scanFile(stagedFile);
            throwIfInterrupted();

            if (rollbackFile != null) {
                moveFile(previousFile, rollbackFile);
                previousMoved = true;
            }

            throwIfInterrupted();
            moveFile(stagedFile, installedFile);
            newFilePublished = true;

            InstalledModManager.add(instance, new InstalledModRecord(
                    projectId,
                    version.getId(),
                    scanned != null ? scanned.getModId() : null,
                    scanned != null ? scanned.getVersion() : version.getVersionNumber(),
                    installedFile.getFileName().toString()
            ));

            // Keep the superseded release available for manual recovery. It is
            // moved out of the active JAR set only after the new registry entry exists.
            if (rollbackFile != null && Files.isRegularFile(rollbackFile)) {
                String previousName = previousFile.getFileName().toString();
                if (previousName.toLowerCase(java.util.Locale.ROOT).endsWith(".disabled")) {
                    // Preserve an already-disabled release without stacking suffixes.
                    moveFile(rollbackFile, previousFile);
                } else {
                    quarantineManagedFile(instance, rollbackFile, previousFile);
                }
            }
            reportProgress(progress, "Installed " + filename + ".");
            return installedFile;
        } catch (Exception failure) {
            if (newFilePublished) {
                try { Files.deleteIfExists(installedFile); }
                catch (IOException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
            }
            if (previousMoved && rollbackFile != null && Files.exists(rollbackFile)) {
                try { moveFile(rollbackFile, previousFile); }
                catch (IOException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
            }
            if (failure instanceof InterruptedException interrupted) throw interrupted;
            if (failure instanceof IOException io) throw io;
            throw new IOException("Could not install mod transactionally: " + projectId, failure);
        } finally {
            try { Files.deleteIfExists(stagedFile); }
            catch (IOException cleanupFailure) {
                System.err.println("Could not remove staged mod file: " + cleanupFailure.getMessage());
            }
            if (rollbackFile != null && Files.exists(rollbackFile) && !previousMoved) {
                try { Files.deleteIfExists(rollbackFile); }
                catch (IOException cleanupFailure) {
                    System.err.println("Could not remove unused mod rollback file: " + cleanupFailure.getMessage());
                }
            }
        }
    }

    private static void reportProgress(Consumer<String> progress, String message) {
        dev.itsdropper.vanta.ui.components.NotificationManager notifications =
                dev.itsdropper.vanta.ui.components.NotificationManager.getGlobal();
        if (notifications != null) {
            // Update an owning install card when one exists. Otherwise the
            // DownloadCenterService owns the standalone transfer lifecycle.
            notifications.updateProgress(message);
        }
        try {
            progress.accept(message);
        } catch (RuntimeException listenerFailure) {
            System.err.println("Modrinth install progress listener failed: " + listenerFailure.getMessage());
        }
    }

    private static void throwIfInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException("Modrinth mod installation was cancelled.");
        }
    }

    private static Path resolveTrackedModPath(Path modsDirectory, String filename) throws IOException {
        Path resolved = modsDirectory.resolve(filename).normalize();
        if (!resolved.startsWith(modsDirectory)) {
            throw new IOException("Installed-mod registry contains an unsafe filename: " + filename);
        }
        return resolved;
    }

    private static void moveFile(Path source, Path destination) throws IOException {
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
            Files.move(source, destination);
        }
    }

private Path installModVersion(
            Instance instance,
            String projectId,
            ModrinthVersion version,
            Set<String> resolvingProjects,
            Consumer<String> progress
    ) throws IOException, InterruptedException {

        if (projectId == null
                || projectId.isBlank()
                || version == null) {

            throw new IOException(
                    "Invalid dependency version."
            );
        }

        String resolveKey =
                projectId + ":" + version.getId();

        if (!resolvingProjects.add(resolveKey)) {

            throw new IOException(
                    "Circular dependency detected: "
                            + projectId
            );
        }

        try {

            List<ModrinthDependency> modDependencies =
                    version.getDependencies();

            if (modDependencies != null) {

                for (ModrinthDependency dependency :
                        modDependencies) {

                    if (dependency == null
                            || dependency.isOptional()
                            || dependency.isIncompatible()) {

                        continue;
                    }

                    String dependencyProjectId =
                            dependency.getProjectId();

                    if (dependencyProjectId == null
                            || dependencyProjectId.isBlank()) {

                        continue;
                    }

                    if (dependencies.hasCompatibleInstalledDependency(
                            instance,
                            dependency,
                            version
                    )) {
                        continue;
                    }

                    ModrinthVersion dependencyVersion =
                            dependencies.resolveDependencyVersion(
                                    instance,
                                    dependency
                            );

                    if (dependencyVersion == null) {

                        throw new IOException(
                                "No compatible version found for dependency "
                                        + dependencyProjectId
                        );
                    }

                    reportProgress(progress, "Resolving dependency " + dependencyProjectId + "…");
                    installModVersion(
                            instance,
                            dependencyProjectId,
                            dependencyVersion,
                            resolvingProjects,
                            progress
                    );
                }
            }

            return installResolvedVersion(
                    instance,
                    projectId,
                    version,
                    progress
            );

        } finally {
            resolvingProjects.remove(resolveKey);
        }
    }

private Path installModProject(
            Instance instance,
            String projectId,
            Set<String> resolvingProjects,
            Consumer<String> progress
    ) throws IOException, InterruptedException {

        if (projectId == null
                || projectId.isBlank()) {

            throw new IOException(
                    "Invalid Modrinth project ID."
            );
        }

        if (!resolvingProjects.add(projectId)) {

            throw new IOException(
                    "Circular Modrinth dependency detected: "
                            + projectId
            );
        }

        try {

            String loader =
                    catalog.normalizeLoader(
                            instance.getLoader()
                    );

            String minecraftVersion =
                    instance.getMinecraftVersion();

            List<ModrinthVersion> versions =
                    client.getVersions(projectId);

            ModrinthVersion compatibleVersion =
                    catalog.findCompatibleVersion(
                            versions,
                            minecraftVersion,
                            loader
                    );

            if (compatibleVersion == null) {

                throw new IOException(
                        "No compatible version found for "
                                + projectId
                                + " for Minecraft "
                                + minecraftVersion
                                + " / "
                                + loader
                );
            }

            List<ModrinthDependency> modDependencies =
                    compatibleVersion.getDependencies();

            if (modDependencies != null) {

                for (ModrinthDependency dependency :
                        modDependencies) {

                    if (dependency == null
                            || dependency.isOptional()
                            || dependency.isIncompatible()) {

                        continue;
                    }

                    String dependencyProjectId =
                            dependency.getProjectId();

                    if (dependencyProjectId == null
                            || dependencyProjectId.isBlank()) {

                        continue;
                    }

                    if (dependencies.hasCompatibleInstalledDependency(
                            instance,
                            dependency,
                            compatibleVersion
                    )) {
                        continue;
                    }

                    ModrinthVersion dependencyVersion =
                            dependencies.resolveDependencyVersion(
                                    instance,
                                    dependency
                            );

                    if (dependencyVersion == null) {

                        throw new IOException(
                                "No compatible version found for dependency "
                                        + dependencyProjectId
                        );
                    }

                    reportProgress(progress, "Resolving dependency " + dependencyProjectId + "…");
                    installModVersion(
                            instance,
                            dependencyProjectId,
                            dependencyVersion,
                            resolvingProjects,
                            progress
                    );
                }
            }

            return installResolvedVersion(
                    instance,
                    projectId,
                    compatibleVersion,
                    progress
            );

        } finally {
            resolvingProjects.remove(projectId);
        }
    }

public Path installResourcePack(
            Instance instance,
            ModrinthProject project
    ) throws IOException, InterruptedException {

        return installContent(
                instance,
                project,
                ModrinthContentType.RESOURCE_PACK,
                "resourcepacks"
        );
    }

public Path installShader(
            Instance instance,
            ModrinthProject project
    ) throws IOException, InterruptedException {

        return installContent(
                instance,
                project,
                ModrinthContentType.SHADER,
                "shaderpacks"
        );
    }

public Path installDataPack(
            Instance instance,
            Path worldDirectory,
            ModrinthProject project
    ) throws IOException, InterruptedException {
        if (instance == null || instance.getDirectory() == null) {
            throw new IllegalArgumentException("Instance cannot be null.");
        }
        if (worldDirectory == null) {
            throw new IllegalArgumentException("A Minecraft world must be selected.");
        }
        Path instanceRoot = instance.getDirectory().toAbsolutePath().normalize();
        Path world = worldDirectory.toAbsolutePath().normalize();
        Path saves = instanceRoot.resolve("saves").normalize();
        if (!world.startsWith(saves) || !Files.isRegularFile(world.resolve("level.dat"))) {
            throw new IOException("Selected directory is not a valid world belonging to this instance.");
        }
        if (project == null || !ModrinthContentType.DATA_PACK.getApiValue().equals(project.getProjectType())) {
            throw new IOException("Project is not a data pack.");
        }
        List<ModrinthVersion> versions = client.getVersions(project.getProjectId());
        ModrinthVersion compatible = catalog.findContentVersion(versions, instance.getMinecraftVersion());
        if (compatible == null) {
            throw new IOException("No compatible data pack version found for Minecraft "
                    + instance.getMinecraftVersion());
        }
        ModrinthFile file = catalog.findPrimaryFile(compatible);
        if (file == null || file.getUrl() == null || file.getUrl().isBlank()) {
            throw new IOException("Modrinth data pack version has no downloadable file.");
        }
        return installFile(file, world.resolve("datapacks"));
    }

@Deprecated
public Path installDataPack(
            Instance instance,
            ModrinthProject project
    ) throws IOException {
        throw new IOException("Data packs are world-specific. Select a Minecraft world before installing.");
    }

private Path installContent(
            Instance instance,
            ModrinthProject project,
            ModrinthContentType contentType,
            String directoryName
    ) throws IOException, InterruptedException {

        if (instance == null) {
            throw new IllegalArgumentException(
                    "Instance cannot be null."
            );
        }

        if (project == null) {
            throw new IllegalArgumentException(
                    "Project cannot be null."
            );
        }

        if (!contentType.getApiValue()
                .equals(project.getProjectType())) {

            throw new IOException(
                    "Project is not a "
                            + contentType.getDisplayName()
                            + "."
            );
        }

        List<ModrinthVersion> versions =
                client.getVersions(
                        project.getProjectId()
                );

        ModrinthVersion compatibleVersion =
                catalog.findContentVersion(
                        versions,
                        instance.getMinecraftVersion()
                );

        if (compatibleVersion == null) {

            throw new IOException(
                    "No compatible "
                            + contentType.getDisplayName()
                            + " version found for Minecraft "
                            + instance.getMinecraftVersion()
            );
        }

        ModrinthFile file =
                catalog.findPrimaryFile(
                        compatibleVersion
                );

        if (file == null) {

            throw new IOException(
                    "Modrinth version has no downloadable file."
            );
        }

        return installFile(
                file,
                instance.getDirectory()
                        .resolve(directoryName)
        );
    }

private Path installFile(
            ModrinthFile file,
            Path directory
    ) throws IOException {

        if (file.getUrl() == null
                || file.getUrl().isBlank()) {

            throw new IOException(
                    "Modrinth file has no download URL."
            );
        }

        Files.createDirectories(directory);

        String filename =
                catalog.sanitizeFilename(
                        file.getFilename()
                );

        Path destination =
                directory.resolve(filename);

        if (Files.exists(destination)) {
            return destination;
        }

        Path staged = directory.resolve(".vanta-content-" + UUID.randomUUID() + ".download");
        try {
            String expectedSha1 = ModrinthFileIntegrity.expectedSha1(file);
            DownloadUtil.downloadFile(file.getUrl(), staged, expectedSha1);
            ModrinthFileIntegrity.verify(staged, file);
            if (file.getSize() > 0 && Files.size(staged) != file.getSize()) {
                throw new IOException("Downloaded Modrinth file size does not match release metadata.");
            }
            moveFile(staged, destination);
        } catch (Exception e) {

            throw new IOException(
                    "Failed to download Modrinth file: "
                            + file.getFilename(),
                    e
            );
        } finally {
            Files.deleteIfExists(staged);
        }

        return destination;
    }
}
