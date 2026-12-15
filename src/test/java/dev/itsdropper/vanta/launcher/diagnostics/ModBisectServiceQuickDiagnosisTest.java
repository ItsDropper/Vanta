package dev.itsdropper.vanta.launcher.diagnostics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.itsdropper.vanta.launcher.instance.InstalledModManager;
import dev.itsdropper.vanta.launcher.instance.InstalledModRecord;
import dev.itsdropper.vanta.launcher.model.Instance;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

class ModBisectServiceQuickDiagnosisTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void offersOneManagedModWithAnExplicitWildcardBreakDeclaration() throws IOException {
        Instance instance = new Instance(
                "quick-conflict", "Quick conflict", "1.21.1",
                "Fabric", "0.16.0", temporaryDirectory);
        Path mods = Files.createDirectories(temporaryDirectory.resolve("mods"));
        createMod(mods.resolve("declaring.jar"), "declaring", "{\"other\":\"*\"}");
        createMod(mods.resolve("other.jar"), "other", "{}");
        InstalledModManager.save(instance, List.of(
                new InstalledModRecord("declaring-project", "v1", "declaring", "1.0",
                        "declaring.jar")));

        ModBisectService service = new ModBisectService();
        ModBisectService.QuickConflict conflict =
                service.findUniqueManagedConflict(instance).orElseThrow();

        assertEquals("declaring", conflict.declaringModId());
        assertEquals("other", conflict.incompatibleModId());
        assertEquals("declaring.jar", conflict.filename());

        service.disableManagedConflict(instance, conflict);

        assertFalse(Files.exists(mods.resolve("declaring.jar")));
        assertTrue(Files.isRegularFile(mods.resolve("declaring.jar.DISABLED")));
        assertTrue(Files.isRegularFile(mods.resolve("other.jar")));
        assertEquals("declaring.jar.DISABLED",
                InstalledModManager.load(instance).get(0).getFilename());
    }

    @Test
    void ignoresManualModsAndAmbiguousConflictSets() throws IOException {
        Path directory = Files.createDirectories(temporaryDirectory.resolve("manual"));
        Instance instance = new Instance(
                "manual-conflict", "Manual conflict", "1.21.1",
                "Fabric", "0.16.0", directory);
        Path mods = Files.createDirectories(directory.resolve("mods"));
        createMod(mods.resolve("declaring.jar"), "declaring", "{\"other\":\"*\"}");
        createMod(mods.resolve("other.jar"), "other", "{}");

        // A metadata match is not enough: Vanta must still own the exact JAR.
        assertTrue(new ModBisectService().findUniqueManagedConflict(instance).isEmpty());

        InstalledModManager.save(instance, List.of(
                new InstalledModRecord("declaring-project", "v1", "declaring", "1.0",
                        "declaring.jar")));
        assertTrue(new ModBisectService().findUniqueManagedConflict(instance).isPresent());

        createMod(mods.resolve("declaring.jar"), "declaring",
                "{\"other\":\"*\",\"third\":\"*\"}");
        createMod(mods.resolve("third.jar"), "third", "{}");
        assertTrue(new ModBisectService().findUniqueManagedConflict(instance).isEmpty());
    }

    @Test
    void neverOverwritesAnExistingDisabledJar() throws IOException {
        Instance instance = new Instance(
                "existing-disabled", "Existing disabled file", "1.21.1",
                "Fabric", "0.16.0", temporaryDirectory);
        Path mods = Files.createDirectories(temporaryDirectory.resolve("mods"));
        createMod(mods.resolve("declaring.jar"), "declaring", "{\"other\":\"*\"}");
        createMod(mods.resolve("other.jar"), "other", "{}");
        InstalledModManager.save(instance, List.of(
                new InstalledModRecord("declaring-project", "v1", "declaring", "1.0",
                        "declaring.jar")));
        Path existingDisabled = mods.resolve("declaring.jar.DISABLED");
        Files.writeString(existingDisabled, "preserve this existing file");

        ModBisectService service = new ModBisectService();
        ModBisectService.QuickConflict conflict =
                service.findUniqueManagedConflict(instance).orElseThrow();

        assertThrows(IOException.class, () -> service.disableManagedConflict(instance, conflict));
        assertTrue(Files.isRegularFile(mods.resolve("declaring.jar")));
        assertEquals("preserve this existing file", Files.readString(existingDisabled));
    }

    private static void createMod(Path file, String id, String breaks) throws IOException {
        String metadata = "{\"schemaVersion\":1,\"id\":\"" + id
                + "\",\"version\":\"1.0\",\"breaks\":" + breaks + "}";
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(file))) {
            jar.putNextEntry(new JarEntry("fabric.mod.json"));
            jar.write(metadata.getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
    }
}
