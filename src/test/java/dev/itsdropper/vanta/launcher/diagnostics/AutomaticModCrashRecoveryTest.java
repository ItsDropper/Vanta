package dev.itsdropper.vanta.launcher.diagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.itsdropper.vanta.launcher.instance.InstalledModManager;
import dev.itsdropper.vanta.launcher.instance.InstalledModRecord;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.ui.LauncherSettings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

class AutomaticModCrashRecoveryTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void automaticallyIsolatesOnlyVantaManagedModsAndRestoresTheWorkingSet() throws IOException {
        boolean previousSetting = LauncherSettings.isAutoRepairOnLaunchEnabled();
        LauncherSettings.setAutoRepairOnLaunchEnabled(true);
        try {
            Instance instance = new Instance(
                    "automatic-recovery-test", "Recovery test", "1.21.1",
                    "Fabric", "0.16.0", temporaryDirectory);
            Path mods = Files.createDirectories(temporaryDirectory.resolve("mods"));
            createMod(mods.resolve("suspect.jar"), "suspect");
            createMod(mods.resolve("other-managed.jar"), "other_managed");
            createMod(mods.resolve("manual.jar"), "manual");

            InstalledModManager.save(instance, List.of(
                    new InstalledModRecord("suspect-project", "v1", "suspect", "1", "suspect.jar"),
                    new InstalledModRecord("other-project", "v1", "other_managed", "1", "other-managed.jar")
            ));

            assertTrue(AutomaticModCrashRecovery.startForCrash(
                    instance, "Mod suspect failed to initialize during startup"));
            assertTrue(AutomaticModCrashRecovery.isActive(instance));
            assertTrue(Files.exists(mods.resolve("manual.jar")));
            assertFalse(Files.exists(mods.resolve("suspect.jar")));
            assertFalse(Files.exists(mods.resolve("other-managed.jar")));

            AutomaticModCrashRecovery.Result result;
            do {
                int exitCode = Files.exists(mods.resolve("suspect.jar")) ? 1 : 0;
                result = AutomaticModCrashRecovery.recordExit(instance, exitCode, false,
                        "Mod suspect failed to initialize during startup");
            } while (result == AutomaticModCrashRecovery.Result.NEXT_TEST);

            assertEquals(AutomaticModCrashRecovery.Result.FIXED, result);
            assertFalse(AutomaticModCrashRecovery.isActive(instance));
            assertFalse(Files.exists(mods.resolve("suspect.jar")));
            assertTrue(Files.exists(mods.resolve("other-managed.jar")));
            assertTrue(Files.exists(mods.resolve("manual.jar")));
            assertTrue(Files.exists(mods.resolve("suspect.jar.DISABLED")));
            assertFalse(AutomaticModCrashRecovery.startForCrash(
                    instance, "Mod suspect failed to initialize during startup"));
        } finally {
            LauncherSettings.setAutoRepairOnLaunchEnabled(previousSetting);
        }
    }

    @Test
    void automaticallyTestsAndDisablesTheOnlyManagedModWithoutTouchingManualMods() throws IOException {
        boolean previousSetting = LauncherSettings.isAutoRepairOnLaunchEnabled();
        LauncherSettings.setAutoRepairOnLaunchEnabled(true);
        try {
            Path directory = Files.createDirectories(temporaryDirectory.resolve("single-managed"));
            Instance instance = new Instance(
                    "single-managed-test", "Single managed mod test", "1.21.1",
                    "Fabric", "0.16.0", directory);
            Path mods = Files.createDirectories(directory.resolve("mods"));
            createMod(mods.resolve("managed.jar"), "managed");
            createMod(mods.resolve("manual.jar"), "manual");
            InstalledModManager.save(instance, List.of(
                    new InstalledModRecord("managed-project", "v1", "managed", "1", "managed.jar")
            ));

            assertTrue(AutomaticModCrashRecovery.startForCrash(
                    instance, "Mod managed failed to initialize during startup"));
            assertFalse(Files.exists(mods.resolve("managed.jar")));
            assertTrue(Files.exists(mods.resolve("manual.jar")));

            AutomaticModCrashRecovery.Result result = AutomaticModCrashRecovery.recordExit(
                    instance, 0, false, "Minecraft reached a stable client startup");

            assertEquals(AutomaticModCrashRecovery.Result.FIXED, result);
            assertFalse(AutomaticModCrashRecovery.isActive(instance));
            assertTrue(Files.exists(mods.resolve("managed.jar.DISABLED")));
            assertTrue(Files.exists(mods.resolve("manual.jar")));
        } finally {
            LauncherSettings.setAutoRepairOnLaunchEnabled(previousSetting);
        }
    }

    @Test
    void unrelatedFailureAbortsTheSearchAndRestoresEveryManagedMod() throws IOException {
        boolean previousSetting = LauncherSettings.isAutoRepairOnLaunchEnabled();
        LauncherSettings.setAutoRepairOnLaunchEnabled(true);
        try {
            Path directory = Files.createDirectories(temporaryDirectory.resolve("unrelated-failure"));
            Instance instance = new Instance(
                    "unrelated-recovery-test", "Unrelated recovery test", "1.21.1",
                    "Fabric", "0.16.0", directory);
            Path mods = Files.createDirectories(directory.resolve("mods"));
            createMod(mods.resolve("managed-a.jar"), "managed_a");
            createMod(mods.resolve("managed-b.jar"), "managed_b");
            InstalledModManager.save(instance, List.of(
                    new InstalledModRecord("project-a", "v1", "managed_a", "1", "managed-a.jar"),
                    new InstalledModRecord("project-b", "v1", "managed_b", "1", "managed-b.jar")
            ));

            assertTrue(AutomaticModCrashRecovery.startForCrash(
                    instance, "Mod managed_a failed to initialize during startup"));
            AutomaticModCrashRecovery.Result result = AutomaticModCrashRecovery.recordExit(
                    instance, 1, false, "Could not find or load main class net.minecraft.client.main.Main");

            assertEquals(AutomaticModCrashRecovery.Result.INCONCLUSIVE, result);
            assertFalse(AutomaticModCrashRecovery.isActive(instance));
            assertTrue(Files.exists(mods.resolve("managed-a.jar")));
            assertTrue(Files.exists(mods.resolve("managed-b.jar")));
            assertFalse(Files.exists(mods.resolve("managed-a.jar.DISABLED")));
            assertFalse(Files.exists(mods.resolve("managed-b.jar.DISABLED")));
        } finally {
            LauncherSettings.setAutoRepairOnLaunchEnabled(previousSetting);
        }
    }

    @Test
    void replacedJarWithTheSameFilenameIsNotTreatedAsVantaManaged() throws IOException {
        boolean previousSetting = LauncherSettings.isAutoRepairOnLaunchEnabled();
        LauncherSettings.setAutoRepairOnLaunchEnabled(true);
        try {
            Path directory = Files.createDirectories(temporaryDirectory.resolve("replaced-jar"));
            Instance instance = new Instance(
                    "replaced-jar-test", "Replaced jar test", "1.21.1",
                    "Fabric", "0.16.0", directory);
            Path mods = Files.createDirectories(directory.resolve("mods"));
            createMod(mods.resolve("managed-a.jar"), "managed_a");
            createMod(mods.resolve("managed-b.jar"), "managed_b");
            InstalledModManager.save(instance, List.of(
                    new InstalledModRecord("project-a", "v1", "managed_a", "1", "managed-a.jar"),
                    new InstalledModRecord("project-b", "v1", "managed_b", "1", "managed-b.jar")
            ));

            // The filename is still registered, but its embedded identity has changed.
            createMod(mods.resolve("managed-b.jar"), "user_replacement");

            // The replaced JAR is excluded, but the one still-verified managed
            // candidate can safely be tested against the no-managed-mod baseline.
            assertTrue(AutomaticModCrashRecovery.startForCrash(
                    instance, "Mod managed_a failed to initialize during startup"));
            assertTrue(AutomaticModCrashRecovery.isActive(instance));
            assertFalse(Files.exists(mods.resolve("managed-a.jar")));
            assertTrue(Files.exists(mods.resolve("managed-a.jar.DISABLED")));
            assertTrue(Files.exists(mods.resolve("managed-b.jar")));
            AutomaticModCrashRecovery.cancel(instance);
            assertTrue(Files.exists(mods.resolve("managed-a.jar")));
            assertTrue(Files.exists(mods.resolve("managed-b.jar")));
        } finally {
            LauncherSettings.setAutoRepairOnLaunchEnabled(previousSetting);
        }
    }

    @Test
    void stableClientStartupCompletesATestEvenWhenVantaTerminatesTheProcess() throws IOException {
        boolean previousSetting = LauncherSettings.isAutoRepairOnLaunchEnabled();
        LauncherSettings.setAutoRepairOnLaunchEnabled(true);
        try {
            Path directory = Files.createDirectories(temporaryDirectory.resolve("stable-startup"));
            Instance instance = new Instance(
                    "stable-startup-test", "Stable startup test", "1.21.1",
                    "Fabric", "0.16.0", directory);
            Path mods = Files.createDirectories(directory.resolve("mods"));
            createMod(mods.resolve("managed-a.jar"), "managed_a");
            createMod(mods.resolve("managed-b.jar"), "managed_b");
            InstalledModManager.save(instance, List.of(
                    new InstalledModRecord("project-a", "v1", "managed_a", "1", "managed-a.jar"),
                    new InstalledModRecord("project-b", "v1", "managed_b", "1", "managed-b.jar")
            ));

            assertTrue(AutomaticModCrashRecovery.startForCrash(
                    instance, "Mod managed_a failed to initialize during startup"));
            assertTrue(AutomaticModCrashRecovery.isSuccessfulClientStartupLine(
                    "[Render thread/INFO]: Sound engine started"));
            assertFalse(AutomaticModCrashRecovery.isSuccessfulClientStartupLine(
                    "[main/INFO]: Loading Minecraft"));

            AutomaticModCrashRecovery.Result result = AutomaticModCrashRecovery.recordExit(
                    instance, 143, false, "Process terminated by Vanta after stable startup", true);

            assertEquals(AutomaticModCrashRecovery.Result.NEXT_TEST, result);
            assertTrue(AutomaticModCrashRecovery.isActive(instance));
            AutomaticModCrashRecovery.cancel(instance);
            assertTrue(Files.exists(mods.resolve("managed-a.jar")));
            assertTrue(Files.exists(mods.resolve("managed-b.jar")));
        } finally {
            LauncherSettings.setAutoRepairOnLaunchEnabled(previousSetting);
        }
    }

    @Test
    void explicitUserCancellationWinsOverAQueuedSuccessfulStartup() throws IOException {
        boolean previousSetting = LauncherSettings.isAutoRepairOnLaunchEnabled();
        LauncherSettings.setAutoRepairOnLaunchEnabled(true);
        try {
            Path directory = Files.createDirectories(temporaryDirectory.resolve("user-cancel"));
            Instance instance = new Instance(
                    "user-cancel-test", "User cancellation test", "1.21.1",
                    "Fabric", "0.16.0", directory);
            Path mods = Files.createDirectories(directory.resolve("mods"));
            createMod(mods.resolve("managed-a.jar"), "managed_a");
            createMod(mods.resolve("managed-b.jar"), "managed_b");
            InstalledModManager.save(instance, List.of(
                    new InstalledModRecord("project-a", "v1", "managed_a", "1", "managed-a.jar"),
                    new InstalledModRecord("project-b", "v1", "managed_b", "1", "managed-b.jar")
            ));

            assertTrue(AutomaticModCrashRecovery.startForCrash(
                    instance, "Mod managed_a failed to initialize during startup"));
            AutomaticModCrashRecovery.Result result = AutomaticModCrashRecovery.recordExit(
                    instance, 143, true, "User closed Minecraft", true);

            assertEquals(AutomaticModCrashRecovery.Result.CANCELLED, result);
            assertFalse(AutomaticModCrashRecovery.isActive(instance));
            assertTrue(Files.exists(mods.resolve("managed-a.jar")));
            assertTrue(Files.exists(mods.resolve("managed-b.jar")));
        } finally {
            LauncherSettings.setAutoRepairOnLaunchEnabled(previousSetting);
        }
    }

    @Test
    void directDependencyDiagnosisTakesPriorityOverModBisection() throws IOException {
        Path directory = Files.createDirectories(temporaryDirectory.resolve("dependency-first"));
        Instance instance = new Instance(
                "dependency-first-test", "Dependency-first test", "1.21.1",
                "Fabric", "0.16.0", directory);
        Path mods = Files.createDirectories(directory.resolve("mods"));
        createMod(mods.resolve("managed.jar"), "managed");
        InstalledModManager.save(instance, List.of(
                new InstalledModRecord("managed-project", "v1", "managed", "1", "managed.jar")
        ));

        String evidence = "Mod managed failed to initialize during startup. "
                + "Mod managed requires fabric-api mod version 0.100 or newer.";

        assertFalse(AutomaticModCrashRecovery.isEligibleCrash(instance, evidence));
        assertFalse(AutomaticModCrashRecovery.startForCrash(instance, evidence));
        assertTrue(Files.exists(mods.resolve("managed.jar")));
        assertFalse(AutomaticModCrashRecovery.isActive(instance));
    }

    private static void createMod(Path file, String id) throws IOException {
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(file))) {
            jar.putNextEntry(new JarEntry("fabric.mod.json"));
            jar.write(("{\"schemaVersion\":1,\"id\":\"" + id
                    + "\",\"version\":\"1\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            jar.closeEntry();
        }
    }
}
