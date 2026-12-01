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
            assertTrue(Files.exists(mods.resolve("suspect.jar.disabled")));
            assertFalse(AutomaticModCrashRecovery.startForCrash(
                    instance, "Mod suspect failed to initialize during startup"));
        } finally {
            LauncherSettings.setAutoRepairOnLaunchEnabled(previousSetting);
        }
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
