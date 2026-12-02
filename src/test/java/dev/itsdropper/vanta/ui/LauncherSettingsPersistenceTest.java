package dev.itsdropper.vanta.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class LauncherSettingsPersistenceTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void atomicReplacementPreservesCompleteUtf8SettingsAndCleansTemporaryFile() throws Exception {
        Path settingsFile = temporaryDirectory.resolve("settings.properties");

        Properties original = new Properties();
        original.setProperty("themePreset", "Midnight");
        original.setProperty("languageCode", "fi");
        LauncherSettings.writeAtomically(settingsFile, original);

        Properties replacement = new Properties();
        replacement.setProperty("themePreset", "Arctic");
        replacement.setProperty("customText", "Ääkköset säilyvät");
        LauncherSettings.writeAtomically(settingsFile, replacement);

        Properties loaded = new Properties();
        try (var reader = Files.newBufferedReader(settingsFile, StandardCharsets.UTF_8)) {
            loaded.load(reader);
        }

        assertEquals("Arctic", loaded.getProperty("themePreset"));
        assertEquals("Ääkköset säilyvät", loaded.getProperty("customText"));
        assertFalse(loaded.containsKey("languageCode"));

        try (var entries = Files.list(temporaryDirectory)) {
            assertEquals(1L, entries.count(), "The completed atomic write must not leave a temporary file.");
        }
    }
}
