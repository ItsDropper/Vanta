package dev.itsdropper.vanta.ui.kit;

import dev.itsdropper.vanta.launcher.instance.InstancePresets;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MinecraftScreenshotArtTest {

    @Test
    void everySuggestedPresetHasARealMinecraftScreenshotSource() {
        for (var preset : InstancePresets.getBuiltInPresets()) {
            if ("pvp".equalsIgnoreCase(preset.getId())) {
                continue;
            }
            assertTrue(MinecraftScreenshotArt.hasScreenshot(preset.getId()),
                    preset.getId() + " must have an explicit screenshot mapping");
            String url = MinecraftScreenshotArt.imageUrlFor(preset.getId());

            assertNotNull(url, preset.getId() + " must have a screenshot URL");
            assertTrue(
                    url.startsWith("https://upload.wikimedia.org/wikipedia/commons/"),
                    preset.getId() + " must use the verified Wikimedia original-file host"
            );
            assertTrue(
                    MinecraftScreenshotArt.sourcePageFor(preset.getId())
                            .startsWith("https://commons.wikimedia.org/wiki/File:"),
                    preset.getId() + " must expose its specific attribution page"
            );
        }
    }

    @Test
    void doesNotAddCombatPlaystylesToFirstRunScreenshotSuggestions() {
        assertFalse(MinecraftScreenshotArt.hasScreenshot("pvp"));
    }
}
