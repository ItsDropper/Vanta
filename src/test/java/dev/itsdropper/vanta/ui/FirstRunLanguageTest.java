package dev.itsdropper.vanta.ui;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

class FirstRunLanguageTest {
    @Test
    void mapsSystemLocalesToSupportedLanguages() {
        assertEquals("fi", Localization.supportedCodeFor(Locale.forLanguageTag("fi-FI")));
        assertEquals("de", Localization.supportedCodeFor(Locale.GERMANY));
        assertEquals("pt-PT", Localization.supportedCodeFor(Locale.forLanguageTag("pt-BR")));
        assertEquals("en", Localization.supportedCodeFor(Locale.US));
    }

    @Test
    void unsupportedLanguagesFallBack() {
        assertNull(Localization.supportedCodeFor(Locale.JAPAN));
        assertNull(Localization.supportedCodeFor(null));
    }
}
