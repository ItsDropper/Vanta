package dev.itsdropper.vanta.launcher.instance;

import dev.itsdropper.vanta.launcher.model.Instance;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class InstanceRecoveryServiceTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void recoveryPointIncludesManagedFoldersButExcludesWorlds() throws Exception {
        Path instanceDirectory = Files.createDirectory(temporaryDirectory.resolve("instance"));
        Instance instance = instance(instanceDirectory);
        Files.createDirectories(instanceDirectory.resolve("mods"));
        Files.createDirectories(instanceDirectory.resolve("config"));
        Files.createDirectories(instanceDirectory.resolve("resourcepacks"));
        Files.createDirectories(instanceDirectory.resolve("shaderpacks"));
        Files.createDirectories(instanceDirectory.resolve("loader-profiles"));
        Files.createDirectories(instanceDirectory.resolve("saves/world"));
        Files.writeString(instanceDirectory.resolve("mods/example.jar"), "mod-v1");
        Files.writeString(instanceDirectory.resolve("config/example.json"), "{}");
        Files.writeString(instanceDirectory.resolve("loader-profiles/custom.json"), "{\"libraries\":[]}");

        Files.writeString(instanceDirectory.resolve("saves/world/level.dat"), "world-data");

        InstanceRecoveryService.RecoveryPoint point =
                InstanceRecoveryService.createRecoveryPoint(instance, "Before loader repair", temporaryDirectory);

        Path archive = temporaryDirectory.resolve("recovery-points").resolve(instance.getId())
                .resolve(point.id() + ".zip");
        assertTrue(Files.isRegularFile(archive));
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            assertNotNull(zip.getEntry("mods/example.jar"));
            assertNotNull(zip.getEntry("config/example.json"));
            assertNotNull(zip.getEntry("resourcepacks/"));
            assertNotNull(zip.getEntry("shaderpacks/"));
            assertNotNull(zip.getEntry("loader-profiles/custom.json"));
            assertNull(zip.getEntry("saves/world/level.dat"));
        }
        assertEquals(1, InstanceRecoveryService.listRecoveryPoints(instance, temporaryDirectory).size());
    }

    @Test
    void restoreReplacesOnlyManagedDirectoriesAndPreservesWorlds() throws Exception {
        Path instanceDirectory = Files.createDirectory(temporaryDirectory.resolve("instance"));
        Instance instance = instance(instanceDirectory);
        for (String name : List.of("mods", "config", "resourcepacks", "shaderpacks", "loader-profiles", "saves/world")) {
            Files.createDirectories(instanceDirectory.resolve(name));
        }
        Files.writeString(instanceDirectory.resolve("mods/old.jar"), "old-mod");
        Files.writeString(instanceDirectory.resolve("config/old.json"), "old-config");
        Files.writeString(instanceDirectory.resolve("loader-profiles/old.json"), "{\"libraries\":[]}");

        Files.writeString(instanceDirectory.resolve("saves/world/level.dat"), "world-data");

        InstanceRecoveryService.RecoveryPoint point =
                InstanceRecoveryService.createRecoveryPoint(instance, "Known good state", temporaryDirectory);

        Files.writeString(instanceDirectory.resolve("mods/new.jar"), "new-mod");
        Files.writeString(instanceDirectory.resolve("config/new.json"), "new-config");
        Files.writeString(instanceDirectory.resolve("loader-profiles/new.json"), "{\"libraries\":[]}");

        Files.writeString(instanceDirectory.resolve("saves/world/level.dat"), "updated-world-data");

        InstanceRecoveryService.restoreRecoveryPoint(instance, point.id(), temporaryDirectory);

        assertTrue(Files.exists(instanceDirectory.resolve("mods/old.jar")));
        assertFalse(Files.exists(instanceDirectory.resolve("mods/new.jar")));
        assertTrue(Files.exists(instanceDirectory.resolve("config/old.json")));
        assertFalse(Files.exists(instanceDirectory.resolve("config/new.json")));
        assertTrue(Files.exists(instanceDirectory.resolve("loader-profiles/old.json")));
        assertFalse(Files.exists(instanceDirectory.resolve("loader-profiles/new.json")));
        assertEquals("updated-world-data",
                Files.readString(instanceDirectory.resolve("saves/world/level.dat")));

        List<InstanceRecoveryService.RecoveryPoint> points =
                InstanceRecoveryService.listRecoveryPoints(instance, temporaryDirectory);
        assertEquals(2, points.size(), "Restore should preserve the pre-restore state as a new point");
        InstanceRecoveryService.RecoveryPoint beforeRestore = points.stream()
                .filter(candidate -> candidate.reason().equals("Automatic snapshot before recovery restore"))
                .findFirst().orElseThrow();

        InstanceRecoveryService.restoreRecoveryPoint(instance, beforeRestore.id(), temporaryDirectory);
        assertTrue(Files.exists(instanceDirectory.resolve("mods/new.jar")),
                "The automatic pre-restore point should make the restore reversible");

        try (var children = Files.list(instanceDirectory)) {
            assertTrue(children.noneMatch(path -> path.getFileName().toString().startsWith(".vanta-recovery-")));
        }
    }

    @Test
    void restoringLegacyPointPreservesImportedLoaderProfiles() throws Exception {
        Path instanceDirectory = Files.createDirectory(temporaryDirectory.resolve("instance"));
        Instance instance = instance(instanceDirectory);
        Path currentProfiles = Files.createDirectories(instanceDirectory.resolve("loader-profiles"));
        Files.writeString(currentProfiles.resolve("custom.json"), "{\"libraries\":[]}");
        Path recoveryDirectory = Files.createDirectories(
                temporaryDirectory.resolve("recovery-points").resolve(instance.getId()));
        String pointId = "1700000000000-deadbeef";
        Path archive = recoveryDirectory.resolve(pointId + ".zip");

        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("recovery-point.txt"));
            zip.write("Vanta recovery point\nReason: Legacy point\n".getBytes(
                    java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
            for (String directory : List.of("mods", "config", "resourcepacks", "shaderpacks")) {
                zip.putNextEntry(new ZipEntry(directory + "/"));
                zip.closeEntry();
            }
            zip.putNextEntry(new ZipEntry("mods/legacy.jar"));
            zip.write("legacy-mod".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zip.closeEntry();
        }

        InstanceRecoveryService.restoreRecoveryPoint(instance, pointId, temporaryDirectory);

        assertEquals("{\"libraries\":[]}",
                Files.readString(instanceDirectory.resolve("loader-profiles/custom.json")));
        assertEquals("legacy-mod", Files.readString(instanceDirectory.resolve("mods/legacy.jar")));
    }

    @Test
    void recoveryPreviewListsValidatedFilesAndSizesWithoutChangingInstance() throws Exception {
        Path instanceDirectory = Files.createDirectory(temporaryDirectory.resolve("preview-instance"));
        Instance instance = instance(instanceDirectory);
        Path mods = Files.createDirectories(instanceDirectory.resolve("mods"));
        Path config = Files.createDirectories(instanceDirectory.resolve("config"));
        Files.writeString(mods.resolve("example.jar"), "mod-content");
        Files.writeString(config.resolve("settings.json"), "config-content");

        InstanceRecoveryService.RecoveryPoint point =
                InstanceRecoveryService.createRecoveryPoint(instance, "Preview fixture", temporaryDirectory);
        List<InstanceRecoveryService.RecoveryFile> files =
                InstanceRecoveryService.previewRecoveryPoint(instance, point.id(), temporaryDirectory);

        assertEquals(List.of("config/settings.json", "mods/example.jar"),
                files.stream().map(InstanceRecoveryService.RecoveryFile::path).toList());
        assertEquals((long) "mod-content".length(), files.stream()
                .filter(file -> file.path().equals("mods/example.jar"))
                .findFirst().orElseThrow().sizeBytes());
        assertEquals("mod-content", Files.readString(mods.resolve("example.jar")));
        assertEquals("config-content", Files.readString(config.resolve("settings.json")));
    }

    @Test
    void restoreRejectsSymbolicLinkArchiveWithoutChangingInstance() throws Exception {
        Path instanceDirectory = Files.createDirectory(temporaryDirectory.resolve("symlink-archive-instance"));
        Instance instance = instance(instanceDirectory);
        Path mods = Files.createDirectories(instanceDirectory.resolve("mods"));
        Files.writeString(mods.resolve("current.jar"), "keep-current");

        InstanceRecoveryService.RecoveryPoint point =
                InstanceRecoveryService.createRecoveryPoint(instance, "Symlink fixture", temporaryDirectory);
        Path archive = temporaryDirectory.resolve("recovery-points").resolve(instance.getId())
                .resolve(point.id() + ".zip");
        Path externalArchive = temporaryDirectory.resolve("external-recovery.zip");
        Files.copy(archive, externalArchive);
        Files.delete(archive);
        try {
            Files.createSymbolicLink(archive, externalArchive);
        } catch (UnsupportedOperationException | java.io.IOException | SecurityException unavailable) {
            Assumptions.assumeTrue(false, "Symbolic links are unavailable on this test host: " + unavailable);
        }

        assertThrows(java.io.IOException.class,
                () -> InstanceRecoveryService.previewRecoveryPoint(instance, point.id(), temporaryDirectory));
        assertThrows(java.io.IOException.class,
                () -> InstanceRecoveryService.restoreRecoveryPoint(instance, point.id(), temporaryDirectory));
        assertEquals("keep-current", Files.readString(mods.resolve("current.jar")));
        assertEquals(0, InstanceRecoveryService.listRecoveryPoints(instance, temporaryDirectory).size(),
                "A symlink must not be listed as a recovery point or create a pre-restore snapshot.");
    }

    @Test
    void restoreRejectsSymbolicLinkRecoveryDirectory() throws Exception {
        Path instanceDirectory = Files.createDirectory(temporaryDirectory.resolve("symlink-parent-instance"));
        Instance instance = instance(instanceDirectory);
        Path mods = Files.createDirectories(instanceDirectory.resolve("mods"));
        Files.writeString(mods.resolve("current.jar"), "keep-current");

        Path outside = Files.createDirectory(temporaryDirectory.resolve("outside-recovery"));
        String pointId = "1700000000000-deadbeef";
        Path storage = temporaryDirectory.resolve("isolated-vanta-data");
        Files.createDirectory(storage);
        try {
            Files.createSymbolicLink(storage.resolve("recovery-points"), outside);
        } catch (UnsupportedOperationException | java.io.IOException | SecurityException unavailable) {
            Assumptions.assumeTrue(false, "Symbolic links are unavailable on this test host: " + unavailable);
        }

        assertThrows(java.io.IOException.class,
                () -> InstanceRecoveryService.restoreRecoveryPoint(instance, pointId, storage));
        assertEquals("keep-current", Files.readString(mods.resolve("current.jar")));
        try (var files = Files.list(outside)) {
            assertEquals(0, files.count(), "The restore must not write through a symlinked recovery directory.");
        }
    }

    @Test
    void injectedFailureAfterPublishingFirstDirectoryRestoresOriginalTree() throws Exception {
        Path instanceDirectory = Files.createDirectory(temporaryDirectory.resolve("injected-failure-instance"));
        Instance instance = instance(instanceDirectory);
        Path mods = Files.createDirectories(instanceDirectory.resolve("mods"));
        Path config = Files.createDirectories(instanceDirectory.resolve("config"));
        Files.writeString(mods.resolve("known-good.jar"), "baseline-mod");
        Files.writeString(config.resolve("known-good.json"), "baseline-config");

        InstanceRecoveryService.RecoveryPoint point =
                InstanceRecoveryService.createRecoveryPoint(instance, "Baseline", temporaryDirectory);

        Files.writeString(mods.resolve("current.jar"), "current-mod");
        Files.delete(mods.resolve("known-good.jar"));
        Files.writeString(config.resolve("current.json"), "current-config");

        java.io.IOException injected = new java.io.IOException("injected publication failure");
        java.io.IOException actual = assertThrows(java.io.IOException.class,
                () -> InstanceRecoveryService.restoreRecoveryPoint(
                        instance, point.id(), temporaryDirectory,
                        directoryName -> {
                            if ("mods".equals(directoryName)) throw injected;
                        }));

        assertSame(injected, actual);
        assertEquals("current-mod", Files.readString(mods.resolve("current.jar")));
        assertFalse(Files.exists(mods.resolve("known-good.jar")));
        assertEquals("current-config", Files.readString(config.resolve("current.json")));
        assertTrue(Files.isRegularFile(
                temporaryDirectory.resolve("recovery-points").resolve(instance.getId())
                        .resolve(point.id() + ".zip")),
                "The selected recovery point must remain available after rollback.");

        try (var children = Files.list(instanceDirectory)) {
            assertTrue(children.noneMatch(path ->
                    path.getFileName().toString().startsWith(".vanta-recovery-")),
                    "A completed rollback must clean its transaction directory.");
        }
    }

    @Test
    void interruptedRestoreIsRolledBackFromJournal() throws Exception {
        Path instanceDirectory = Files.createDirectory(temporaryDirectory.resolve("instance"));
        Instance instance = instance(instanceDirectory);
        Path mods = Files.createDirectories(instanceDirectory.resolve("mods"));
        Path config = Files.createDirectories(instanceDirectory.resolve("config"));
        Path resourcepacks = Files.createDirectories(instanceDirectory.resolve("resourcepacks"));
        Files.writeString(mods.resolve("new.jar"), "partially-published");
        Files.writeString(config.resolve("old.json"), "old-config");
        Files.writeString(resourcepacks.resolve("old.zip"), "old-resource-pack");

        Path transaction = Files.createDirectory(instanceDirectory.resolve(".vanta-recovery-crash-test"));
        Path rollback = Files.createDirectory(transaction.resolve("rollback"));
        Files.createDirectories(transaction.resolve("staged"));
        Files.createDirectories(rollback.resolve("mods"));
        Files.createDirectories(rollback.resolve("config"));
        Files.writeString(rollback.resolve("mods/old.jar"), "old-mod");
        Files.writeString(rollback.resolve("config/old.json"), "old-config");
        Files.writeString(transaction.resolve("restore-journal.txt"),
                "VANTA-RECOVERY-TRANSACTION-V1\npresent=mods,config,resourcepacks\n");

        int recovered = InstanceRecoveryService.recoverInterruptedRestores(instance);

        assertEquals(1, recovered);
        assertEquals("old-mod", Files.readString(instanceDirectory.resolve("mods/old.jar")));
        assertEquals("old-config", Files.readString(instanceDirectory.resolve("config/old.json")));
        assertEquals("old-resource-pack",
                Files.readString(instanceDirectory.resolve("resourcepacks/old.zip")));
        assertFalse(Files.exists(instanceDirectory.resolve("shaderpacks")),
                "Directories absent before restore must not be left behind after rollback");
        assertFalse(Files.exists(transaction));
    }

    @Test
    void committedRestoreIsNotRolledBackDuringCleanupRecovery() throws Exception {
        Path instanceDirectory = Files.createDirectory(temporaryDirectory.resolve("instance"));
        Instance instance = instance(instanceDirectory);
        Path mods = Files.createDirectories(instanceDirectory.resolve("mods"));
        Files.writeString(mods.resolve("new.jar"), "committed-state");

        Path transaction = Files.createDirectory(instanceDirectory.resolve(".vanta-recovery-committed-test"));
        Files.createDirectories(transaction.resolve("staged"));
        Files.createDirectories(transaction.resolve("rollback"));
        Files.writeString(transaction.resolve("restore-journal.txt"),
                "VANTA-RECOVERY-TRANSACTION-V1\npresent=mods\n");
        Files.writeString(transaction.resolve("restore-committed"), "committed");

        int recovered = InstanceRecoveryService.recoverInterruptedRestores(instance);

        assertEquals(0, recovered);
        assertEquals("committed-state", Files.readString(instanceDirectory.resolve("mods/new.jar")));
        assertFalse(Files.exists(transaction));
    }

    @Test
    void keepsOnlyFiveMostRecentRecoveryPoints() throws Exception {
        Path instanceDirectory = Files.createDirectory(temporaryDirectory.resolve("instance"));
        Instance instance = instance(instanceDirectory);
        Files.createDirectories(instanceDirectory.resolve("mods"));
        Files.writeString(instanceDirectory.resolve("mods/example.jar"), "mod");

        for (int i = 0; i < 6; i++) {
            Files.writeString(instanceDirectory.resolve("mods/example.jar"), "mod-" + i);
            InstanceRecoveryService.createRecoveryPoint(instance, "Point " + i, temporaryDirectory);
        }

        assertEquals(5, InstanceRecoveryService.listRecoveryPoints(instance, temporaryDirectory).size());
    }

    private static Instance instance(Path directory) {
        return new Instance("recovery-test", "Recovery Test", "1.21.1",
                "fabric", "0.16.0", directory);
    }
}
