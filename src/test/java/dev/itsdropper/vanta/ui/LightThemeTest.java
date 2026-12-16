package dev.itsdropper.vanta.ui;

import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LightThemeTest {
    @Test
    void lightThemeIsRegisteredAndDetectedAsLight() {
        ThemeManager.Theme light = ThemeManager.getThemes().get("Light");
        assertEquals("Light", light.name());
        assertTrue(ThemeManager.isLightPalette(light.background()));
    }

    @Test
    void everyOtherBuiltInThemeStaysDark() {
        ThemeManager.getThemes().forEach((name, theme) -> {
            if (!"Light".equals(name)) {
                assertFalse(ThemeManager.isLightPalette(theme.background()), name + " must not switch to light styling");
            }
        });
    }

    @Test
    void lightThemeTextIsReadableOnEverySurface() {
        ThemeManager.Theme light = ThemeManager.getThemes().get("Light");
        for (String surface : new String[]{light.background(), light.surface(), light.surfaceRaised(), light.surfaceHover()}) {
            Color background = Color.web(surface);
            assertTrue(VantaUI.contrastRatio(Color.web(light.text()), background) >= 7.0, "text on " + surface);
            assertTrue(VantaUI.contrastRatio(Color.web(light.muted()), background) >= 4.5, "muted on " + surface);
            assertTrue(VantaUI.contrastRatio(Color.web(light.subtle()), background) >= 4.5, "subtle on " + surface);
        }
    }
}
