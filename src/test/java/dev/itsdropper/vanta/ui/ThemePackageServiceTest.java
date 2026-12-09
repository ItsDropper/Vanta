package dev.itsdropper.vanta.ui;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ThemePackageServiceTest {

    @TempDir
    Path temporaryDirectory;

    @Test
    void builtInVantaUsesTheOriginalBlueIdentity() {
        assertEquals("#0F6BFF", ThemeManager.getTheme("Vanta").accent());
        assertEquals("#0C0D0F", ThemeManager.getTheme("Vanta").background());
    }

    @Test
    void winterAlyaIsAnImageFreeBuiltInPreset() {
        ThemeManager.Theme theme = ThemeManager.getTheme("Winter Alya");
        assertEquals("#0F6BFF", theme.accent());
        assertEquals("#07111F", theme.background());
        assertEquals("#F1F7FF", theme.text());
    }

    @Test
    void writesAndReadsDeclarativeThemePackage() throws Exception {
        var definition = new ThemePackageService.ThemeDefinition(
                ThemePackageService.FORMAT_VERSION,
                "winter-alya",
                "Winter Alya",
                "An icy blue Vanta theme.",
                "ItsDropper",
                Map.of("accent", "#0F6BFF", "background", "#0C0D0F"),
                Map.of("home.launch", new ThemePackageService.ComponentStyle(
                        "#131416", "#FFFFFF", "#2B2C31", 8.0)),
                Map.of("home.welcome", "Welcome to Vanta"),
                Map.of()
        );
        Path packageFile = temporaryDirectory.resolve("winter-alya.vantatheme");

        ThemePackageService.write(definition, Map.of(), packageFile);
        var loaded = ThemePackageService.read(packageFile);

        assertEquals(definition.id(), loaded.definition().id());
        assertEquals(definition.name(), loaded.definition().name());
        assertEquals("#0F6BFF", loaded.definition().colors().get("accent"));
        assertEquals("Welcome to Vanta", loaded.definition().textOverrides().get("home.welcome"));
        assertTrue(loaded.assets().isEmpty());
    }

    @Test
    void rejectsUnknownColorTokens() {
        var definition = new ThemePackageService.ThemeDefinition(
                ThemePackageService.FORMAT_VERSION,
                "unsafe-theme",
                "Unsafe Theme",
                "",
                "",
                Map.of("stylesheet", "url(https://example.invalid/theme.css)"),
                Map.of(),
                Map.of(),
                Map.of()
        );

        assertThrows(IOException.class,
                () -> ThemePackageService.validateDefinition(definition, Map.of()));
    }

    @Test
    void rejectsImageSlotsThatEscapeThePackage() {
        var definition = new ThemePackageService.ThemeDefinition(
                ThemePackageService.FORMAT_VERSION,
                "unsafe-theme",
                "Unsafe Theme",
                "",
                "",
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of("home.hero", "../outside.png")
        );

        assertThrows(IOException.class,
                () -> ThemePackageService.validateDefinition(definition, Map.of()));
    }

    @Test
    void rejectsUnknownFormatVersions() {
        var definition = new ThemePackageService.ThemeDefinition(
                999,
                "future-theme",
                "Future Theme",
                "",
                "",
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of()
        );

        assertThrows(IOException.class,
                () -> ThemePackageService.validateDefinition(definition, Map.of()));
    }
}
