package dev.itsdropper.vanta.ui;

import dev.itsdropper.vanta.launcher.MinecraftLocator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.UUID;
import java.util.Properties;

public final class LauncherSettings {

    public enum CrashIsolationMode {
        ASK,
        ALWAYS_ALLOW,
        OFF
    }

    private static final Path SETTINGS_FILE =
            MinecraftLocator.getVantaDirectory().resolve("settings.properties");
    private static volatile boolean animationsEnabledCache = getBoolean("animationsEnabled", true);
    private static volatile String motionProfileCache = normalizeMotionProfile(getString("motionProfile", "Balanced"));
    private static volatile boolean glassUiEnabledCache = getBoolean("glassUiEnabled", true);
    private static volatile int glassStrengthCache = getInt("glassStrength", 75, 0, 100);
    private static volatile boolean ambientSceneEnabledCache = getBoolean("ambientSceneEnabled", false);

    private LauncherSettings() {
    }

    /** Language selected by the user; applied on the next launcher start. */
    public static String getPreferredLanguageCode() {
        String code = getString("languageCode", "en").trim();
        return Localization.isSupported(code) ? code : "en";
    }

    /** True once a language has been saved, either by the user or by first-run detection. */
    public static boolean hasLanguagePreference() {
        return load().containsKey("languageCode");
    }

    /** One-time notice that Vanta's data folder sits inside OneDrive. */
    public static boolean isOneDriveWarningShown() {
        return getBoolean("oneDriveWarningShown", false);
    }

    public static void setOneDriveWarningShown(boolean value) {
        setBoolean("oneDriveWarningShown", value);
    }

    public static void setPreferredLanguageCode(String languageCode) {
        if (languageCode == null) return;
        String normalized = languageCode.trim();
        if (Localization.isSupported(normalized)) {
            setString("languageCode", normalized);
        }
    }

    public static boolean isAnimationsEnabled() {
        return animationsEnabledCache;
    }

    public static void setAnimationsEnabled(boolean value) {
        animationsEnabledCache = value;
        setBoolean("animationsEnabled", value);
    }

    public static String getMotionProfile() {
        return motionProfileCache;
    }

    public static void setMotionProfile(String profile) {
        String normalized = normalizeMotionProfile(profile);
        if (normalized.equals(profile)) {
            motionProfileCache = normalized;
            setString("motionProfile", normalized);
        }
    }

    private static String normalizeMotionProfile(String profile) {
        return switch (profile == null ? "" : profile) {
            case "Subtle", "Balanced", "Expressive" -> profile;
            default -> "Balanced";
        };
    }

    public static boolean isGlassUiEnabled() {
        return glassUiEnabledCache;
    }

    public static void setGlassUiEnabled(boolean enabled) {
        glassUiEnabledCache = enabled;
        setBoolean("glassUiEnabled", enabled);
    }

    public static int getGlassStrength() {
        return glassStrengthCache;
    }

    public static void setGlassStrength(int strength) {
        glassStrengthCache = Math.max(0, Math.min(100, strength));
        setInt("glassStrength", glassStrengthCache);
    }

    public static String getBackdropVersion() {
        return getString("backdropVersion", "");
    }

    public static void setBackdropVersion(String version) {
        setString("backdropVersion", version == null ? "" : version);
    }

    public static boolean isAmbientSceneEnabled() {
        return ambientSceneEnabledCache;
    }

    public static void setAmbientSceneEnabled(boolean enabled) {
        ambientSceneEnabledCache = enabled;
        setBoolean("ambientSceneEnabled", enabled);
    }

    public static boolean isOverengineeredUiEnabled() {
        return getBoolean("overengineeredUi", false);
    }

    public static void setOverengineeredUiEnabled(boolean value) {
        setBoolean("overengineeredUi", value);
    }

    /** Experimental, opt-in cache for unchanged Minecraft launch metadata. */
    public static boolean isExperimentalLaunchCacheEnabled() {
        return getBoolean("experimentalLaunchCache", false);
    }

    public static void setExperimentalLaunchCacheEnabled(boolean enabled) {
        setBoolean("experimentalLaunchCache", enabled);
    }

    public static boolean isUpdateChecksEnabled() {
        return getBoolean("updateChecksEnabled", true);
    }

    public static void setUpdateChecksEnabled(boolean value) {
        setBoolean("updateChecksEnabled", value);
    }

    public static boolean isAutoUpdateOnLaunchEnabled() {
        return getBoolean("autoUpdateOnLaunch", false);
    }

    public static void setAutoUpdateOnLaunchEnabled(boolean value) {
        setBoolean("autoUpdateOnLaunch", value);
    }

    public static int getNotificationDurationSeconds() {
        return getInt("notificationDurationSeconds", 3, 1, 10);
    }

    public static void setNotificationDurationSeconds(int value) {
        setInt("notificationDurationSeconds", clamp(value, 1, 10));
    }

    public static int getDownloadThreads() {
        return getInt("downloadThreads", 8, 1, 16);
    }

    public static void setDownloadThreads(int value) {
        setInt("downloadThreads", clamp(value, 1, 16));
    }

    public static boolean isParallelDownloadsEnabled() { return getBoolean("parallelDownloads", true); }
    public static void setParallelDownloadsEnabled(boolean value) { setBoolean("parallelDownloads", value); }
    public static boolean isHttp2Enabled() { return getBoolean("http2Enabled", true); }
    public static void setHttp2Enabled(boolean value) { setBoolean("http2Enabled", value); }
    public static boolean isDownloadCacheEnabled() { return getBoolean("downloadCache", true); }
    public static void setDownloadCacheEnabled(boolean value) { setBoolean("downloadCache", value); }
    public static boolean isAdaptiveDownloadsEnabled() { return getBoolean("adaptiveDownloads", true); }
    public static void setAdaptiveDownloadsEnabled(boolean value) { setBoolean("adaptiveDownloads", value); }
    public static boolean isResumableDownloadsEnabled() { return getBoolean("resumableDownloads", true); }
    public static void setResumableDownloadsEnabled(boolean value) { setBoolean("resumableDownloads", value); }
    public static boolean isSegmentedDownloadsEnabled() { return getBoolean("segmentedDownloads", false); }
    public static void setSegmentedDownloadsEnabled(boolean value) { setBoolean("segmentedDownloads", value); }

    public static int getEffectiveDownloadThreads(int taskCount) {
        if (!isParallelDownloadsEnabled()) return 1;
        int configured = getDownloadThreads();
        if (isAdaptiveDownloadsEnabled()) {
            int cpuLimit = Math.max(2, Runtime.getRuntime().availableProcessors() * 2);
            configured = Math.min(configured, cpuLimit);
        }
        return Math.max(1, Math.min(configured, Math.max(1, taskCount)));
    }

    public static boolean isConfirmRemovalsEnabled() {
        return getBoolean("confirmRemovalsEnabled", true);
    }

    public static void setConfirmRemovalsEnabled(boolean value) {
        setBoolean("confirmRemovalsEnabled", value);
    }

    public static boolean isAutoOpenBrowserEnabled() {
        return getBoolean("autoOpenBrowserEnabled", false);
    }

    public static void setAutoOpenBrowserEnabled(boolean value) {
        setBoolean("autoOpenBrowserEnabled", value);
    }

    public static int getDefaultRamMb() {
        return getInt("defaultRamMb", 4096, 1024, 16384);
    }

    public static void setDefaultRamMb(int value) {
        setInt("defaultRamMb", clamp(value, 1024, 16384));
    }

    public static int getDefaultWidth() {
        return getInt("defaultWidth", 1280, 640, 7680);
    }

    public static void setDefaultWidth(int value) {
        setInt("defaultWidth", clamp(value, 640, 7680));
    }

    public static int getDefaultHeight() {
        return getInt("defaultHeight", 720, 480, 4320);
    }

    public static void setDefaultHeight(int value) {
        setInt("defaultHeight", clamp(value, 480, 4320));
    }

    public static boolean isDefaultFullscreen() {
        return getBoolean("defaultFullscreen", false);
    }

    public static void setDefaultFullscreen(boolean value) {
        setBoolean("defaultFullscreen", value);
    }

    public static String getDefaultMinecraftVersion() {
        return getString("defaultMinecraftVersion", "");
    }

    public static void setDefaultMinecraftVersion(String value) {
        setString("defaultMinecraftVersion", value == null ? "" : value.trim());
    }

    public static String getDefaultLoader() {
        return getString("defaultLoader", "Fabric");
    }

    public static void setDefaultLoader(String value) {
        String loader = value == null ? "Fabric" : value.trim();
        if (!"Vanilla".equals(loader) && !"Fabric".equals(loader)
                && !"Quilt".equals(loader) && !"Forge".equals(loader)
                && !"NeoForge".equals(loader) && !"Ornithe".equals(loader)
                && !"Legacy Fabric".equals(loader) && !"Babric".equals(loader)
                && !"NilLoader".equals(loader) && !"LiteLoader".equals(loader)
                && !"ModLoader".equals(loader) && !"Rift".equals(loader)) {
            loader = "Fabric";
        }
        setString("defaultLoader", loader);
    }

    public static boolean isHideLauncherOnLaunchEnabled() {
        return getBoolean("hideLauncherOnLaunch", false);
    }

    public static void setHideLauncherOnLaunchEnabled(boolean value) {
        setBoolean("hideLauncherOnLaunch", value);
    }

    public static String getDefaultJavaPath() {
        return getString("defaultJavaPath", "");
    }

    public static void setDefaultJavaPath(String value) {
        setString("defaultJavaPath", value == null ? "" : value.trim());
    }

    public static String getDefaultJavaArguments() {
        return getString("defaultJavaArguments", "");
    }

    public static void setDefaultJavaArguments(String value) {
        setString("defaultJavaArguments", value == null ? "" : value.trim());
    }

    public static boolean isDiscordPresenceEnabled() {
        return getBoolean("discordPresenceEnabled", false);
    }

    public static void setDiscordPresenceEnabled(boolean value) {
        setBoolean("discordPresenceEnabled", value);
    }

    public static boolean isDiscordShowPlaytimeEnabled() {
        return getBoolean("discordShowPlaytime", true);
    }

    public static void setDiscordShowPlaytimeEnabled(boolean value) {
        setBoolean("discordShowPlaytime", value);
    }

    public static boolean isDiscordShowInstanceEnabled() {
        return getBoolean("discordShowInstance", true);
    }

    public static void setDiscordShowInstanceEnabled(boolean value) {
        setBoolean("discordShowInstance", value);
    }

    public static boolean isDiscordShowVersionEnabled() {
        return getBoolean("discordShowVersion", true);
    }

    public static void setDiscordShowVersionEnabled(boolean value) {
        setBoolean("discordShowVersion", value);
    }

    public static boolean isDiscordShowLoaderEnabled() {
        return getBoolean("discordShowLoader", true);
    }

    public static void setDiscordShowLoaderEnabled(boolean value) {
        setBoolean("discordShowLoader", value);
    }

    public static boolean isShowPlaytimeEnabled() { return getBoolean("showPlaytime", true); }
    public static void setShowPlaytimeEnabled(boolean value) { setBoolean("showPlaytime", value); }
    public static boolean isCompactInstancesEnabled() { return getBoolean("compactInstances", false); }
    public static void setCompactInstancesEnabled(boolean value) { setBoolean("compactInstances", value); }
    /** Page shown when Vanta opens: "Home", "Instances" or "Mods". */
    public static String getStartPage() {
        String value = getString("startPage", "Home");
        return "Instances".equals(value) || "Mods".equals(value) ? value : "Home";
    }
    public static void setStartPage(String value) {
        setString("startPage", "Instances".equals(value) || "Mods".equals(value) ? value : "Home");
    }

    public static boolean isRememberWindowBoundsEnabled() { return getBoolean("rememberWindowBounds", false); }
    public static void setRememberWindowBoundsEnabled(boolean value) { setBoolean("rememberWindowBounds", value); }
    public static boolean isWindowMaximized() { return getBoolean("windowMaximized", false); }
    public static void setWindowMaximized(boolean value) { setBoolean("windowMaximized", value); }
    public static boolean hasWindowBounds() { return load().containsKey("windowWidth"); }
    public static int getWindowX() { return getInt("windowX", 0, -32000, 32000); }
    public static int getWindowY() { return getInt("windowY", 0, -32000, 32000); }
    public static int getWindowWidth() { return getInt("windowWidth", 1440, 320, 20000); }
    public static int getWindowHeight() { return getInt("windowHeight", 900, 240, 20000); }
    public static synchronized void setWindowBounds(int x, int y, int width, int height) {
        Properties properties = load();
        properties.setProperty("windowX", Integer.toString(x));
        properties.setProperty("windowY", Integer.toString(y));
        properties.setProperty("windowWidth", Integer.toString(width));
        properties.setProperty("windowHeight", Integer.toString(height));
        save(properties);
    }

    public static boolean isStateScanOnOpenEnabled() { return getBoolean("stateScanOnOpen", true); }
    public static void setStateScanOnOpenEnabled(boolean value) { setBoolean("stateScanOnOpen", value); }
    public static boolean isNotificationsEnabled() { return getBoolean("notificationsEnabled", true); }
    public static void setNotificationsEnabled(boolean value) { setBoolean("notificationsEnabled", value); }
    public static boolean isRememberLastSettingsPageEnabled() { return getBoolean("rememberLastSettingsPage", true); }
    public static void setRememberLastSettingsPageEnabled(boolean value) { setBoolean("rememberLastSettingsPage", value); }
    public static String getLastSettingsPage() { return getString("lastSettingsPage", "Appearance"); }
    public static void setLastSettingsPage(String value) {
        if (value != null && !value.isBlank()) setString("lastSettingsPage", value.trim());
    }
    public static int getRecoveryPointRetention() {
        return getInt("recoveryPointRetention", 5, 1, 50);
    }

    public static void setRecoveryPointRetention(int value) {
        setInt("recoveryPointRetention", clamp(value, 1, 50));
    }

    public static boolean isAutomaticBackupsEnabled() {
        return getBoolean("automaticBackupsEnabled", false);
    }

    public static void setAutomaticBackupsEnabled(boolean value) {
        setBoolean("automaticBackupsEnabled", value);
    }

    public static int getAutomaticBackupIntervalHours() {
        return getInt("automaticBackupIntervalHours", 24, 6, 168);
    }

    public static void setAutomaticBackupIntervalHours(int value) {
        setInt("automaticBackupIntervalHours", clamp(value, 6, 168));
    }

    public static int getAutomaticBackupRetention() {
        return getInt("automaticBackupRetention", 3, 1, 20);
    }

    public static void setAutomaticBackupRetention(int value) {
        setInt("automaticBackupRetention", clamp(value, 1, 20));
    }

    public static int getDownloadRetries() { return getInt("downloadRetries", 3, 1, 8); }
    public static void setDownloadRetries(int value) { setInt("downloadRetries", clamp(value, 1, 8)); }
    public static boolean isVerifyDownloadsEnabled() { return getBoolean("verifyDownloads", true); }
    public static void setVerifyDownloadsEnabled(boolean value) { setBoolean("verifyDownloads", value); }
    public static boolean isAutoRepairOnLaunchEnabled() { return getBoolean("autoRepairOnLaunch", true); }
    public static void setAutoRepairOnLaunchEnabled(boolean value) { setBoolean("autoRepairOnLaunch", value); }

    /** Permission policy for automated crash-triggered mod isolation. Defaults to explicit consent. */
    public static CrashIsolationMode getCrashIsolationMode() {
        String value = getString("crashIsolationMode", "ASK");
        try {
            return CrashIsolationMode.valueOf(value);
        } catch (IllegalArgumentException invalid) {
            return CrashIsolationMode.ASK;
        }
    }

    public static void setCrashIsolationMode(CrashIsolationMode mode) {
        setString("crashIsolationMode", (mode == null ? CrashIsolationMode.ASK : mode).name());
    }
    public static boolean isShowModrinthDownloadsEnabled() { return getBoolean("showModrinthDownloads", true); }
    public static void setShowModrinthDownloadsEnabled(boolean value) { setBoolean("showModrinthDownloads", value); }

    public static boolean isModrinthGridLayoutEnabled() {
        return getBoolean("modrinthGridLayout", true);
    }

    public static void setModrinthGridLayoutEnabled(boolean value) {
        setBoolean("modrinthGridLayout", value);
    }
    public static boolean isConfirmInstanceDeletionEnabled() { return getBoolean("confirmInstanceDeletion", true); }
    public static void setConfirmInstanceDeletionEnabled(boolean value) { setBoolean("confirmInstanceDeletion", value); }
    public static int getStateScanWorkers() {
        int fallback = Math.max(2, Math.min(Runtime.getRuntime().availableProcessors(), 8));
        return getInt("stateScanWorkers", fallback, 1, 32);
    }

    public static void setStateScanWorkers(int value) {
        setInt("stateScanWorkers", clamp(value, 1, 32));
    }

    public static boolean isStateAutoRepairEnabled() {
        return getBoolean("stateAutoRepair", false);
    }

    public static void setStateAutoRepairEnabled(boolean value) {
        setBoolean("stateAutoRepair", value);
    }

    public static boolean isUsageTelemetryEnabled() {
        return getBoolean("usageTelemetryEnabled", false);
    }

    public static void setUsageTelemetryEnabled(boolean value) {
        setBoolean("usageTelemetryEnabled", value);
    }

    public static boolean isCrashTelemetryEnabled() {
        return getBoolean("crashTelemetryEnabled", false);
    }

    public static void setCrashTelemetryEnabled(boolean value) {
        setBoolean("crashTelemetryEnabled", value);
    }

    static boolean isOnboardingCompleted() {
        return getBoolean("onboardingCompleted", false);
    }

    static void markOnboardingCompleted() {
        setBoolean("onboardingCompleted", true);
    }

    public static void resetOnboarding() {
        setBoolean("onboardingCompleted", false);
    }

    /** Version (the "last updated" date) of the Terms of Service the user accepted, or empty if none. */
    public static String getAcceptedTermsVersion() { return getString("legal.termsVersion", ""); }
    /** Version (the "last updated" date) of the Privacy Policy the user accepted, or empty if none. */
    public static String getAcceptedPrivacyVersion() { return getString("legal.privacyVersion", ""); }
    public static String getLegalAcceptedAt() { return getString("legal.acceptedAt", ""); }
    public static synchronized void recordLegalAcceptance(String termsVersion, String privacyVersion, String acceptedAt) {
        Properties properties = load();
        properties.setProperty("legal.termsVersion", termsVersion);
        properties.setProperty("legal.privacyVersion", privacyVersion);
        properties.setProperty("legal.acceptedAt", acceptedAt);
        save(properties);
    }

    public static String getVantaSocialSessionCredentialReference(String minecraftUuid) {
        if (minecraftUuid == null || !minecraftUuid.matches("[0-9a-fA-F-]{36}")) return "";
        return getString("vantaSocialSession." + minecraftUuid.toLowerCase(java.util.Locale.ROOT), "");
    }

    public static void setVantaSocialSessionCredentialReference(String minecraftUuid, String reference) {
        if (minecraftUuid == null || !minecraftUuid.matches("[0-9a-fA-F-]{36}")) {
            throw new IllegalArgumentException("Invalid Minecraft account identifier.");
        }
        setString("vantaSocialSession." + minecraftUuid.toLowerCase(java.util.Locale.ROOT),
                reference == null ? "" : reference);
    }

    /**
     * Shared settings-file access for other UI services. All mutations must go
     * through this method so read-modify-write operations cannot overwrite one
     * another across LauncherSettings and ThemeManager.
     */
    static synchronized Properties loadSettingsSnapshot() {
        return load();
    }

    static synchronized void updateSettings(java.util.function.Consumer<Properties> update) {
        java.util.Objects.requireNonNull(update, "update");
        Properties properties = load();
        update.accept(properties);
        save(properties);
    }

    public static synchronized boolean replaceSettings(Properties replacement) {
        if (replacement == null) return false;
        Properties snapshot = new Properties();
        snapshot.putAll(replacement);
        try {
            writeAtomically(SETTINGS_FILE, snapshot);
            animationsEnabledCache = Boolean.parseBoolean(snapshot.getProperty("animationsEnabled", "true"));
            motionProfileCache = normalizeMotionProfile(snapshot.getProperty("motionProfile", "Balanced"));
            glassUiEnabledCache = Boolean.parseBoolean(snapshot.getProperty("glassUiEnabled", "true"));
            glassStrengthCache = parseBoundedInt(snapshot.getProperty("glassStrength"), 75, 0, 100);
            ambientSceneEnabledCache = Boolean.parseBoolean(snapshot.getProperty("ambientSceneEnabled", "false"));
            return true;
        } catch (IOException failure) {
            return false;
        }
    }

    private static boolean getBoolean(String key, boolean fallback) {
        Properties properties = load();
        return Boolean.parseBoolean(properties.getProperty(key, Boolean.toString(fallback)));
    }

    private static int parseBoundedInt(String value, int fallback, int min, int max) {
        if (value == null) return fallback;
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(value.trim())));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static int getInt(String key, int fallback, int min, int max) {
        Properties properties = load();
        try {
            return clamp(Integer.parseInt(properties.getProperty(key, Integer.toString(fallback))), min, max);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static synchronized void setBoolean(String key, boolean value) {
        Properties properties = load();
        properties.setProperty(key, Boolean.toString(value));
        save(properties);
    }

    private static synchronized void setInt(String key, int value) {
        Properties properties = load();
        properties.setProperty(key, Integer.toString(value));
        save(properties);
    }

    private static String getString(String key, String fallback) {
        Properties properties = load();
        return properties.getProperty(key, fallback);
    }

    private static synchronized void setString(String key, String value) {
        Properties properties = load();
        properties.setProperty(key, value);
        save(properties);
    }

    private static Properties load() {
        Properties properties = new Properties();

        // Settings are launcher-owned data. Never follow a redirected settings
        // file into an unrelated location.
        if (Files.isSymbolicLink(SETTINGS_FILE)
                || !Files.isRegularFile(SETTINGS_FILE, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return properties;
        }

        try (var reader = Files.newBufferedReader(SETTINGS_FILE, java.nio.charset.StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException ignored) {
        }

        return properties;
    }

    private static synchronized void save(Properties properties) {
        try {
            writeAtomically(SETTINGS_FILE, properties);
        } catch (IOException ignored) {
            // Settings are best-effort preferences; preserve the previous file
            // rather than exposing a partially written replacement.
        }
    }

    static void writeAtomically(Path destination, Properties properties) throws IOException {
        Path parent = destination.toAbsolutePath().normalize().getParent();
        if (parent == null || destination.getFileName() == null) {
            throw new IOException("Settings destination has no parent directory.");
        }
        Files.createDirectories(parent);
        Path temporary = parent.resolve(destination.getFileName() + "." + UUID.randomUUID() + ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temporary, java.nio.charset.StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                properties.store(writer, "Vanta launcher settings");
            }
            try {
                Files.move(temporary, destination,
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
