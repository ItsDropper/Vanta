package dev.itsdropper.vanta.ui;

import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;

/**
 * Central localization entry point.
 *
 * The configured locale is loaded once during application startup. UI code
 * should resolve user-facing strings through this class rather than reading
 * resource bundles or the process-wide default locale directly.
 */
public final class Localization {

    private static final String BUNDLE_BASE_NAME = "dev.itsdropper.vanta.i18n.messages";

    public record Language(String code, String nativeName, String englishName) {
        @Override
        public String toString() {
            return nativeName + " (" + englishName + ")";
        }
    }

    private static final List<Language> SUPPORTED_LANGUAGES = List.of(
            new Language("en", "English", "English"),
            new Language("fi", "Suomi", "Finnish"),
            new Language("sv", "Svenska", "Swedish"),
            new Language("de", "Deutsch", "German"),
            new Language("fr", "Français", "French"),
            new Language("es", "Español", "Spanish"),
            new Language("it", "Italiano", "Italian"),
            new Language("nl", "Nederlands", "Dutch"),
            new Language("pt-PT", "Português", "Portuguese")
    );

    private static volatile Locale activeLocale = Locale.ENGLISH;
    private static volatile ResourceBundle activeBundle =
            ResourceBundle.getBundle(BUNDLE_BASE_NAME, Locale.ENGLISH);

    private Localization() {
    }

    /** Loads the saved language before any launcher views are constructed. */
    public static void initializeFromSettings() {
        // First run: start in the computer's language when Vanta has a translation for it, so a German or
        // Finnish player is not greeted in English. Existing installs keep whatever they had.
        if (!LauncherSettings.hasLanguagePreference() && OnboardingManager.shouldShow()) {
            String detected = supportedCodeFor(Locale.getDefault());
            if (detected != null) {
                LauncherSettings.setPreferredLanguageCode(detected);
            }
        }
        String code = LauncherSettings.getPreferredLanguageCode();
        Locale requested = Locale.forLanguageTag(code);
        if (!isSupported(code)) {
            requested = Locale.ENGLISH;
        }

        activeLocale = requested;
        activeBundle = ResourceBundle.getBundle(BUNDLE_BASE_NAME, requested);
    }

    /** The supported language code matching the locale's language, or null. Visible for tests. */
    static String supportedCodeFor(Locale locale) {
        if (locale == null) return null;
        String language = locale.getLanguage();
        for (Language candidate : SUPPORTED_LANGUAGES) {
            if (Locale.forLanguageTag(candidate.code()).getLanguage().equals(language)) {
                return candidate.code();
            }
        }
        return null;
    }

    public static String text(String key) {
        if (key == null || key.isBlank()) {
            return "";
        }
        try {
            return activeBundle.getString(key);
        } catch (java.util.MissingResourceException ignored) {
            return key;
        }
    }

    public static Locale getActiveLocale() {
        return activeLocale;
    }

    public static String getActiveLanguageCode() {
        return activeLocale.toLanguageTag();
    }

    public static List<Language> getSupportedLanguages() {
        return SUPPORTED_LANGUAGES;
    }

    public static boolean isSupported(String code) {
        return code != null && SUPPORTED_LANGUAGES.stream()
                .anyMatch(language -> language.code().equals(code));
    }
}
