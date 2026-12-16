package dev.itsdropper.vanta.ui;

import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Labeled;
import javafx.scene.paint.Color;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.WeakHashMap;

/**
 * Central launcher appearance state.
 *
 * Theme colors are exposed as JavaFX looked-up colors. Installed packages are
 * data-only, validated and cached; component styling is keyed by stable Vanta IDs
 * or shared semantic control roles. No theme package code is executed.
 */
public final class ThemeManager {

    public static final String DEFAULT_ACCENT = "#0F6BFF";
    public static final String DEFAULT_THEME = "Vanta";

    public record Theme(
            String name,
            String accent,
            String background,
            String surface,
            String surfaceRaised,
            String surfaceHover,
            String border,
            String text,
            String muted,
            String subtle,
            String danger,
            String success
    ) {}

    private static final Map<String, Theme> THEMES = new LinkedHashMap<>();
    private static final Map<Node, String> COMPONENT_IDS = new WeakHashMap<>();
    private static final Map<Node, String> COMPONENT_BASE_STYLES = new WeakHashMap<>();
    private static final Map<Node, String> COMPONENT_BASE_TEXT = new WeakHashMap<>();
    private static final Map<Node, String> APPLIED_TEXT_OVERRIDES = new WeakHashMap<>();
    private static final Map<Node, Double> COMPONENT_BASE_OPACITY = new WeakHashMap<>();
    private static final Map<Node, Boolean> COMPONENT_BASE_VISIBILITY = new WeakHashMap<>();
    private static final Map<Node, Boolean> COMPONENT_BASE_MANAGED = new WeakHashMap<>();
    private static volatile Map<String, ThemePackageService.LoadedTheme> installedCache;
    private static final Path THEME_DIRECTORY =
            dev.itsdropper.vanta.launcher.MinecraftLocator.getVantaDirectory().resolve("themes");

    static {
        VantaFonts.ensureLoaded();
        register(new Theme("Vanta", "#0F6BFF", "#0C0D0F", "#131416", "#1A1B1E", "#232428", "#2B2C31",
                "#ECEAE4", "#A3A19A", "#85837C", "#EF6B6B", "#4FCB8E"));
        register(new Theme("Light", "#0F6BFF", "#E8EBF1", "#F2F4F8", "#FFFFFF", "#EAEEF5", "#D3D9E3",
                "#12161F", "#4A5465", "#5E6879", "#C62F45", "#17784A"));
        register(new Theme("Winter Alya", "#0F6BFF", "#07111F", "#0C1A2B", "#11243A", "#19334F", "#29445F",
                "#F1F7FF", "#B6CBE0", "#829DB9", "#FF8196", "#78DDBA"));
        register(new Theme("Midnight", "#7C9CFF", "#090B12", "#121622", "#181E2C", "#222A3A", "#2B3447",
                "#F2F5FF", "#8994AA", "#646F84", "#EF8C98", "#69D9A2"));
        register(new Theme("Nord", "#88C0D0", "#0E1419", "#182127", "#202B33", "#293740", "#354651",
                "#EAF2F4", "#91A5AE", "#6E8088", "#E48A94", "#83D6A5"));
        register(new Theme("Obsidian", "#A78BFA", "#0C0A11", "#17131F", "#211A2B", "#2B2237", "#3A2E49",
                "#F5F0FF", "#9A91A8", "#71687D", "#F08D9A", "#72D7A0"));
        register(new Theme("Ember", "#FF9B54", "#120D0A", "#1C1511", "#281D16", "#35251B", "#4A3527",
                "#FFF4EA", "#B19A87", "#7D6B5C", "#EF8A8A", "#75D39A"));
        register(new Theme("Forest", "#63D39A", "#0A110E", "#121D18", "#192820", "#21352A", "#30483A",
                "#ECF8F0", "#91A69A", "#687D70", "#E58C98", "#6FDEA0"));
        register(new Theme("Rose", "#F27C9B", "#120B10", "#1D131A", "#281B24", "#35232E", "#4A3140",
                "#FFF0F5", "#AE929E", "#7D6872", "#F08B99", "#73D6A0"));
        register(new Theme("Solar", "#F2C45F", "#12100A", "#1D1910", "#282116", "#352B1B", "#4B3E27",
                "#FFF9E8", "#AEA486", "#7D735B", "#E58B91", "#76D39A"));
        register(new Theme("Arctic", "#7DD3FC", "#07111B", "#0D1B29", "#132638", "#1B3448", "#29465C",
                "#F0F9FF", "#93B4C8", "#66869B", "#FB7185", "#6EE7B7"));
        register(new Theme("Amethyst", "#C4A7FF", "#100B1C", "#1A122B", "#251A3A", "#32234B", "#46335F",
                "#F7F2FF", "#B2A1CB", "#82719B", "#FB879A", "#7BE0B0"));
        register(new Theme("Crimson", "#FF647C", "#15090D", "#211017", "#2E1720", "#3D202C", "#58303D",
                "#FFF1F3", "#B99AA2", "#876A73", "#FF7185", "#78DDA5"));
        register(new Theme("Slate", "#A3B4CC", "#0D1117", "#161D27", "#1E2936", "#293747", "#38495C",
                "#F0F4F9", "#9AAABD", "#718197", "#F08B98", "#78DDA5"));
        register(new Theme("Cotton Candy", "#F0A6FF", "#140D19", "#211528", "#2C1C36", "#3A2545", "#52365F",
                "#FFF4FF", "#C0A2C7", "#907499", "#FF819B", "#78DDA5"));
        register(new Theme("Mono", "#E5E7EB", "#0B0B0C", "#151516", "#202022", "#2A2A2D", "#3B3B40",
                "#FAFAFA", "#A1A1AA", "#71717A", "#F87171", "#86EFAC"));
    }

    private ThemeManager() {}

    private static void register(Theme theme) {
        THEMES.put(theme.name(), theme);
    }

    public static Map<String, Theme> getThemes() {
        Map<String, Theme> result = new LinkedHashMap<>(THEMES);
        for (ThemePackageService.LoadedTheme installed : loadInstalledThemes().values()) {
            if (!THEMES.containsKey(installed.definition().id())) {
                result.put(installed.definition().id(), toTheme(installed.definition()));
            }
        }
        return Map.copyOf(result);
    }

    public static Theme getTheme(String name) {
        Theme builtIn = THEMES.get(name);
        if (builtIn != null) return builtIn;
        ThemePackageService.LoadedTheme installed = loadInstalledThemes().get(name);
        return installed == null ? THEMES.get(DEFAULT_THEME) : toTheme(installed.definition());
    }

    private static Theme toTheme(ThemePackageService.ThemeDefinition definition) {
        Map<String, String> colors = definition.colors() == null ? Map.of() : definition.colors();
        Theme fallback = THEMES.get(DEFAULT_THEME);
        return new Theme(definition.name(),
                colors.getOrDefault("accent", fallback.accent()),
                colors.getOrDefault("background", fallback.background()),
                colors.getOrDefault("surface", fallback.surface()),
                colors.getOrDefault("surfaceRaised", fallback.surfaceRaised()),
                colors.getOrDefault("surfaceHover", fallback.surfaceHover()),
                colors.getOrDefault("border", fallback.border()),
                colors.getOrDefault("text", fallback.text()),
                colors.getOrDefault("muted", fallback.muted()),
                colors.getOrDefault("subtle", fallback.subtle()),
                colors.getOrDefault("danger", fallback.danger()),
                colors.getOrDefault("success", fallback.success()));
    }

    public static Map<String, ThemePackageService.LoadedTheme> loadInstalledThemes() {
        Map<String, ThemePackageService.LoadedTheme> cached = installedCache;
        if (cached != null) return cached;
        Map<String, ThemePackageService.LoadedTheme> installed = new LinkedHashMap<>();
        if (!Files.isDirectory(THEME_DIRECTORY)) return Map.of();
        try (var files = Files.list(THEME_DIRECTORY)) {
            files.filter(path -> path.getFileName().toString().endsWith(ThemePackageService.FILE_EXTENSION))
                    .limit(128).forEach(path -> {
                        try {
                            ThemePackageService.LoadedTheme loaded = ThemePackageService.read(path);
                            installed.put(loaded.definition().id(), loaded);
                        } catch (IOException ignored) {
                            // A damaged user package must not prevent Vanta from starting.
                        }
                    });
        } catch (IOException ignored) {
            return Map.of();
        }
        installedCache = Map.copyOf(installed);
        return installedCache;
    }

    public static void installTheme(Path source) throws IOException {
        ThemePackageService.LoadedTheme loaded = ThemePackageService.read(source);
        if (THEMES.containsKey(loaded.definition().id())) {
            throw new IOException("A built-in Vanta theme cannot be replaced.");
        }
        Files.createDirectories(THEME_DIRECTORY);
        Path destination = THEME_DIRECTORY.resolve(
                loaded.definition().id() + ThemePackageService.FILE_EXTENSION).normalize();
        if (!destination.getParent().equals(THEME_DIRECTORY.normalize())) {
            throw new IOException("Invalid theme package identifier.");
        }
        if (Files.exists(destination)) throw new IOException("A theme with this ID is already installed.");
        ThemePackageService.write(loaded.definition(), loaded.assets(), destination);
        installedCache = null;
    }

    public static void savePaletteToInstalledTheme(String themeId) throws IOException {
        ThemePackageService.LoadedTheme loaded = loadInstalledThemes().get(themeId);
        if (loaded == null) throw new IOException("Select an installed custom theme first.");
        Theme base = getTheme(themeId);
        Map<String, String> colors = new LinkedHashMap<>();
        colors.put("accent", loadAccent());
        colors.put("background", loadCustomColor("customBackground", base.background()));
        colors.put("surface", loadCustomColor("customSurface", base.surface()));
        colors.put("surfaceRaised", loadCustomColor("customRaisedSurface", base.surfaceRaised()));
        colors.put("surfaceHover", loadCustomColor("customHoverSurface", base.surfaceHover()));
        colors.put("border", loadCustomColor("customBorder", base.border()));
        colors.put("text", loadCustomColor("customText", base.text()));
        colors.put("muted", loadCustomColor("customMuted", base.muted()));
        colors.put("subtle", loadCustomColor("customSubtle", base.subtle()));
        colors.put("danger", loadCustomColor("customDanger", base.danger()));
        colors.put("success", loadCustomColor("customSuccess", base.success()));
        ThemePackageService.ThemeDefinition old = loaded.definition();
        updateInstalledTheme(new ThemePackageService.ThemeDefinition(
                old.formatVersion(), old.id(), old.name(), old.description(), old.author(),
                colors, old.componentStyles(), old.textOverrides(), old.imageSlots()));
    }

    public static void updateInstalledTheme(ThemePackageService.ThemeDefinition definition) throws IOException {
        if (definition == null) throw new IOException("Theme definition is required.");
        if (THEMES.containsKey(definition.id())) throw new IOException("Built-in themes cannot be overwritten.");
        ThemePackageService.LoadedTheme existing = loadInstalledThemes().get(definition.id());
        if (existing == null) throw new IOException("The selected theme is not installed.");
        ThemePackageService.write(definition, existing.assets(),
                THEME_DIRECTORY.resolve(definition.id() + ThemePackageService.FILE_EXTENSION));
        installedCache = null;
    }

    public static void exportTheme(String themeId, Path destination) throws IOException {
        ThemePackageService.LoadedTheme installed = loadInstalledThemes().get(themeId);
        if (installed == null) throw new IOException("Only installed custom themes can be exported.");
        ThemePackageService.write(installed.definition(), installed.assets(), destination);
    }

    public static void deleteTheme(String themeId) throws IOException {
        if (themeId == null || THEMES.containsKey(themeId)) {
            throw new IOException("Built-in themes cannot be deleted.");
        }
        if (themeId.equals(loadThemeName())) {
            throw new IOException("Select another theme before deleting the active theme.");
        }
        Path target = THEME_DIRECTORY.resolve(themeId + ThemePackageService.FILE_EXTENSION).normalize();
        if (!target.getParent().equals(THEME_DIRECTORY.normalize())) throw new IOException("Invalid theme ID.");
        if (!Files.deleteIfExists(target)) throw new IOException("Theme is not installed.");
        installedCache = null;
    }

    public static void saveCurrentAsTheme(String name) throws IOException {
        if (name == null || name.isBlank() || name.trim().length() > 64) {
            throw new IOException("Theme name must be between 1 and 64 characters.");
        }
        String id = name.trim().toLowerCase(java.util.Locale.ROOT)
                .replaceAll("[^a-z0-9._-]+", "-")
                .replaceAll("^[.-]+|[.-]+$", "");
        if (!id.matches("[a-z0-9][a-z0-9._-]{0,95}") || THEMES.containsKey(id)
                || loadInstalledThemes().containsKey(id)) {
            throw new IOException("That theme name is unavailable. Choose a different name.");
        }
        Theme base = loadTheme();
        Map<String, String> colors = new LinkedHashMap<>();
        colors.put("accent", loadAccent());
        colors.put("background", loadCustomColor("customBackground", base.background()));
        colors.put("surface", loadCustomColor("customSurface", base.surface()));
        colors.put("surfaceRaised", loadCustomColor("customRaisedSurface", base.surfaceRaised()));
        colors.put("surfaceHover", loadCustomColor("customHoverSurface", base.surfaceHover()));
        colors.put("border", loadCustomColor("customBorder", base.border()));
        colors.put("text", loadCustomColor("customText", base.text()));
        colors.put("muted", loadCustomColor("customMuted", base.muted()));
        colors.put("subtle", loadCustomColor("customSubtle", base.subtle()));
        colors.put("danger", loadCustomColor("customDanger", base.danger()));
        colors.put("success", loadCustomColor("customSuccess", base.success()));
        ThemePackageService.ThemeDefinition definition = new ThemePackageService.ThemeDefinition(
                ThemePackageService.FORMAT_VERSION, id, name.trim(),
                "Custom theme created in Vanta.", "", colors, Map.of(), Map.of(), Map.of());
        Files.createDirectories(THEME_DIRECTORY);
        Path destination = THEME_DIRECTORY.resolve(id + ThemePackageService.FILE_EXTENSION);
        ThemePackageService.write(definition, Map.of(), destination);
        installedCache = null;
    }

    public static boolean isBuiltIn(String id) {
        return THEMES.containsKey(id);
    }

    public static void registerComponent(Node node, String stableId) {
        if (node == null || stableId == null || !stableId.matches("[a-z0-9][a-z0-9._-]{0,95}")) return;
        COMPONENT_IDS.put(node, stableId);
        COMPONENT_BASE_STYLES.putIfAbsent(node, node.getStyle() == null ? "" : node.getStyle());
        applyComponentStyle(node);
    }

    public static void registerText(Labeled node, String stableId) {
        if (node == null || stableId == null
                || !stableId.matches("[a-z0-9][a-z0-9._-]{0,95}")) return;
        node.setId(stableId);
        COMPONENT_BASE_TEXT.put(node, node.getText() == null ? "" : node.getText());
    }

    public static String text(String stableId, String fallback) {
        ThemePackageService.LoadedTheme active = loadInstalledThemes().get(loadThemeName());
        if (active == null || active.definition().textOverrides() == null) return fallback;
        return active.definition().textOverrides().getOrDefault(stableId, fallback);
    }

    public static byte[] image(String stableSlotId) {
        ThemePackageService.LoadedTheme active = loadInstalledThemes().get(loadThemeName());
        if (active == null || active.definition().imageSlots() == null) return null;
        String path = active.definition().imageSlots().get(stableSlotId);
        return path == null ? null : active.assets().get(path);
    }

    private static void applyComponentStyle(Node node) {
        String id = COMPONENT_IDS.get(node);
        ThemePackageService.LoadedTheme active = loadInstalledThemes().get(loadThemeName());
        if (id == null || active == null || active.definition().componentStyles() == null) return;
        ThemePackageService.ComponentStyle style = active.definition().componentStyles().get(id);
        if (style != null) applyStyle(node, style);
    }

    private static void applyStyle(Node node, ThemePackageService.ComponentStyle style) {
        StringBuilder css = new StringBuilder(COMPONENT_BASE_STYLES.getOrDefault(node, ""));
        if (style.background() != null) css.append("-fx-background-color:").append(style.background()).append(';');
        if (style.foreground() != null) css.append("-fx-text-fill:").append(style.foreground()).append(';');
        if (style.border() != null) css.append("-fx-border-color:").append(style.border()).append(';');
        if (style.radius() != null) css.append("-fx-background-radius:").append(style.radius()).append("px;");
        if (style.fontSize() != null) css.append("-fx-font-size:").append(style.fontSize()).append("px;");
        if (style.fontFamily() != null) css.append("-fx-font-family:'").append(style.fontFamily()).append("';");
        if (style.padding() != null) css.append("-fx-padding:").append(style.padding()).append("px;");
        node.setStyle(css.toString());
        if (style.opacity() != null) {
            COMPONENT_BASE_OPACITY.putIfAbsent(node, node.getOpacity());
            node.setOpacity(style.opacity());
        }
        if (style.visible() != null) {
            COMPONENT_BASE_VISIBILITY.putIfAbsent(node, node.isVisible());
            COMPONENT_BASE_MANAGED.putIfAbsent(node, node.isManaged());
            node.setVisible(style.visible());
            node.setManaged(style.visible());
        }
    }

    private static void restoreComponentBaseProperties(Node node) {
        String baseStyle = COMPONENT_BASE_STYLES.get(node);
        if (baseStyle != null) node.setStyle(baseStyle);
        Double baseOpacity = COMPONENT_BASE_OPACITY.get(node);
        if (baseOpacity != null) node.setOpacity(baseOpacity);
        Boolean baseVisibility = COMPONENT_BASE_VISIBILITY.get(node);
        if (baseVisibility != null) node.setVisible(baseVisibility);
        Boolean baseManaged = COMPONENT_BASE_MANAGED.get(node);
        if (baseManaged != null) node.setManaged(baseManaged);
    }

    private static void applyComponentStylesRecursively(Node node) {
        restoreComponentBaseProperties(node);
        if (!COMPONENT_IDS.containsKey(node)) {
            String explicitId = node.getId();
            if (explicitId != null && !explicitId.isBlank()
                    && explicitId.matches("[A-Za-z0-9._-]{1,96}")) {
                COMPONENT_IDS.put(node, "component." + explicitId.toLowerCase(java.util.Locale.ROOT));
                COMPONENT_BASE_STYLES.put(node, node.getStyle() == null ? "" : node.getStyle());
            }
        }
        applyComponentStyle(node);
        ThemePackageService.LoadedTheme active = loadInstalledThemes().get(loadThemeName());
        if (node instanceof Labeled labeled) {
            String previousOverride = APPLIED_TEXT_OVERRIDES.remove(node);
            String baseText = COMPONENT_BASE_TEXT.get(node);
            if (previousOverride != null && baseText != null
                    && previousOverride.equals(labeled.getText())) {
                labeled.setText(baseText);
            }
            String nodeId = node.getId();
            String override = active == null || active.definition().textOverrides() == null || nodeId == null
                    ? null : active.definition().textOverrides().get(
                    "text." + nodeId.toLowerCase(java.util.Locale.ROOT));
            if (override != null) {
                COMPONENT_BASE_TEXT.putIfAbsent(node, labeled.getText() == null ? "" : labeled.getText());
                labeled.setText(override);
                APPLIED_TEXT_OVERRIDES.put(node, override);
            }
        }
        if (active != null && active.definition().componentStyles() != null) {
            for (String styleClass : node.getStyleClass()) {
                String stableId = switch (styleClass) {
                    case "primary-button" -> "button.primary";
                    case "secondary-button" -> "button.secondary";
                    case "danger-button" -> "button.danger";
                    case "accent-swatch" -> "button.swatch";
                    default -> "style." + styleClass.toLowerCase(java.util.Locale.ROOT);
                };
                ThemePackageService.ComponentStyle style =
                        active.definition().componentStyles().get(stableId);
                if (style != null) {
                    COMPONENT_BASE_STYLES.putIfAbsent(node, node.getStyle() == null ? "" : node.getStyle());
                    applyStyle(node, style);
                }
            }
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) applyComponentStylesRecursively(child);
        }
    }

    public static String loadThemeName() {
        return getString("themePreset", DEFAULT_THEME);
    }

    public static boolean isWinterAlyaActive() {
        return "Winter Alya".equals(loadThemeName());
    }

    public static void saveThemeName(String name) {
        if (THEMES.containsKey(name) || loadInstalledThemes().containsKey(name)) {
            setString("themePreset", name);
            clearCustomColors();
            clearAccent();
        }
    }

    public static void clearAccent() {
        LauncherSettings.updateSettings(properties -> properties.remove("accentColor"));
    }

    public static Theme loadTheme() {
        return getTheme(loadThemeName());
    }

    public static String loadAccent() {
        String custom = getString("accentColor", "");
        boolean migrated = Boolean.parseBoolean(getString("appearance.vantaBlueMigrationV1", "false"));
        if (!migrated) {
            if (DEFAULT_THEME.equals(loadThemeName()) && "#EBB54A".equalsIgnoreCase(custom)) {
                custom = DEFAULT_ACCENT;
                saveAccent(DEFAULT_ACCENT);
            }
            setString("appearance.vantaBlueMigrationV1", "true");
        }
        if (isValidAccent(custom)) return custom.toUpperCase();
        return loadTheme().accent();
    }

    public static void saveAccent(String accent) {
        if (!isValidAccent(accent)) return;
        setString("accentColor", accent.toUpperCase());
    }

    public static void apply(Node node, String accent) {
        if (node == null) return;

        // Popups, dialogs and sub-scenes are themed through this method; the
        // class lets the shared design-system selectors apply to them too.
        if (!node.getStyleClass().contains("vanta-ui-root")) {
            node.getStyleClass().add("vanta-ui-root");
        }

        boolean overengineered = LauncherSettings.isOverengineeredUiEnabled();
        toggleStyleClass(node, "overengineered-ui", overengineered);
        boolean glassEnabled = LauncherSettings.isGlassUiEnabled();
        toggleStyleClass(node, "glass-ui", glassEnabled);
        toggleStyleClass(node, "ambient-ui", LauncherSettings.isAmbientSceneEnabled());
        toggleStyleClass(node, "winter-alya", "Winter Alya".equals(loadThemeName()));

        // Read appearance settings once. Applying a theme is on the UI path
        // and can happen for many popups; repeated disk reads here add latency.
        Properties settings = load();
        Theme base = getTheme(settings.getProperty("themePreset", DEFAULT_THEME));
        String effectiveAccent = isValidAccent(accent) ? accent.toUpperCase() : base.accent();
        String background = loadCustomColor(settings, "customBackground", base.background());
        toggleStyleClass(node, "light-ui", isLightPalette(background));
        String surface = loadCustomColor(settings, "customSurface", base.surface());
        String raised = loadCustomColor(settings, "customRaisedSurface", base.surfaceRaised());
        String hoverSurface = loadCustomColor(settings, "customHoverSurface", base.surfaceHover());
        String border = loadCustomColor(settings, "customBorder", base.border());
        String textColor = loadCustomColor(settings, "customText", base.text());
        String muted = loadCustomColor(settings, "customMuted", base.muted());
        String subtle = loadCustomColor(settings, "customSubtle", base.subtle());
        Color contrastSurface = Color.web(hoverSurface);
        textColor = toHex(VantaUI.ensureContrast(Color.web(textColor), contrastSurface, 4.5));
        muted = toHex(VantaUI.ensureContrast(Color.web(muted), contrastSurface, 4.5));
        subtle = toHex(VantaUI.ensureContrast(Color.web(subtle), contrastSurface, 4.5));
        String danger = loadCustomColor(settings, "customDanger", base.danger());
        String success = loadCustomColor(settings, "customSuccess", base.success());
        Color color = Color.web(effectiveAccent);
        String accentForeground = toHex(VantaUI.accessibleTextColor(color));

        String soft = toHex(color.darker().darker());
        String accentHover = toHex(color.brighter());
        String rgb = Math.round(color.getRed() * 255) + "," +
                Math.round(color.getGreen() * 255) + "," +
                Math.round(color.getBlue() * 255);

        int glassStrength = LauncherSettings.getGlassStrength();
        double glass = glassStrength / 100.0;
        String glassWindow = withAlpha(Color.web(background), 1.0 - glass * 0.55);
        String glassPage = withAlpha(Color.web(surface), 1.0 - glass * 0.45);
        String glassCard = withAlpha(Color.web(raised), 1.0 - glass * 0.32);
        String glassHover = withAlpha(Color.web(hoverSurface), 1.0 - glass * 0.27);
        String glassInset = withAlpha(Color.web(background), 1.0 - glass * 0.40);

        node.setStyle(
                "-fx-vantaaccent: " + effectiveAccent + ";" +
                "-fx-vantaaccentforeground: " + accentForeground + ";" +
                "-fx-vantaaccentsoft: " + soft + ";" +
                "-fx-vantaaccenthover: " + accentHover + ";" +
                "-fx-vantaaccentrgb: " + rgb + ";" +
                "-fx-vantaaccent-a10: rgba(" + rgb + ",0.10);" +
                "-fx-vantaaccent-a18: rgba(" + rgb + ",0.18);" +
                "-fx-vantaaccent-a30: rgba(" + rgb + ",0.30);" +
                "-fx-vantaaccent-a55: rgba(" + rgb + ",0.55);" +
                "-fx-vantabg: " + (glassEnabled ? glassWindow : background) + ";" +
                "-fx-vantabgsolid: " + background + ";" +
                "-fx-vantasurface: " + (glassEnabled ? glassPage : surface) + ";" +
                "-fx-vantasurfaceraised: " + (glassEnabled ? glassCard : raised) + ";" +
                "-fx-vantasurfacehover: " + (glassEnabled ? glassHover : hoverSurface) + ";" +
                "-fx-vantaborder: " + border + ";" +
                "-fx-vantatext: " + textColor + ";" +
                "-fx-vantamuted: " + muted + ";" +
                "-fx-vantasubtle: " + subtle + ";" +
                "-fx-vantadanger: " + danger + ";" +
                "-fx-vantasuccess: " + success + ";" +
                "-fx-vantaglasswindow: " + glassWindow + ";" +
                "-fx-vantaglasspage: " + glassPage + ";" +
                "-fx-vantaglasscard: " + glassCard + ";" +
                "-fx-vantaglasshover: " + glassHover + ";" +
                "-fx-vantaglassinset: " + glassInset + ";" +
                // Set the root's actual Paint property directly. JavaFX does
                // not reliably type custom inline lookup properties as Paint.
                "-fx-background-color: " + frameBackground(node, glassEnabled, glassWindow, background) + ";"
        );
        applyComponentStylesRecursively(node);
    }

    /**
     * The launcher frame is see-through in glass mode so the selected version's artwork shows behind every page;
     * the window root and non-glass themes keep their solid or tinted colour.
     */
    private static String frameBackground(Node node, boolean glassEnabled, String glassWindow, String background) {
        if (glassEnabled && node.getStyleClass().contains("launcher")) {
            return "transparent";
        }
        return glassEnabled ? glassWindow : background;
    }

    /** A palette is light when its window colour is closer to white than to black by relative luminance. */
    static boolean isLightPalette(String background) {
        Color color = Color.web(background);
        double luminance = 0.2126 * linear(color.getRed()) + 0.7152 * linear(color.getGreen())
                + 0.0722 * linear(color.getBlue());
        return luminance > 0.35;
    }

    private static double linear(double channel) {
        return channel <= 0.03928 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    }

    private static void toggleStyleClass(Node node, String styleClass, boolean enabled) {
        if (enabled && !node.getStyleClass().contains(styleClass)) {
            node.getStyleClass().add(styleClass);
        } else if (!enabled) {
            node.getStyleClass().remove(styleClass);
        }
    }

    private static String withAlpha(Color color, double alpha) {
        // CSS requires a dot decimal separator regardless of the host locale.
        return "rgba("
                + Math.round(color.getRed() * 255) + ","
                + Math.round(color.getGreen() * 255) + ","
                + Math.round(color.getBlue() * 255) + ","
                + Double.toString(Math.max(0.0, Math.min(1.0, alpha)))
                + ")";
    }

    /**
     * Context menus use a separate popup scene and do not inherit looked-up
     * colors from the owner window. Install the shared styles and theme on
     * the popup root before its first CSS pass.
     */
    public static void apply(ContextMenu menu) {
        if (menu == null) return;
        menu.setOnShowing(event -> {
            Scene popupScene = menu.getScene();
            if (popupScene == null) return;
            Stylesheets.addTo(popupScene);
            apply(popupScene.getRoot(), loadAccent());
        });
    }

    public static void applyTheme(Node node, String themeName) {
        if (!getThemes().containsKey(themeName)) return;
        saveThemeName(themeName);
        apply(node, loadAccent());
    }

    public static String loadCustomColor(String key, String fallback) {
        String value = getString(key, "");
        return isValidAccent(value) ? value.toUpperCase() : fallback;
    }

    private static String loadCustomColor(
            Properties settings,
            String key,
            String fallback
    ) {
        String value = settings.getProperty(key, "");
        return isValidAccent(value) ? value.toUpperCase() : fallback;
    }

    public static void saveCustomColor(String key, String value) {
        if (!isValidAccent(value)) return;
        setString(key, value.toUpperCase());
    }

    public static void clearCustomColors() {
        LauncherSettings.updateSettings(properties -> {
            properties.remove("customBackground");
            properties.remove("customSurface");
            properties.remove("customRaisedSurface");
            properties.remove("customHoverSurface");
            properties.remove("customBorder");
            properties.remove("customText");
            properties.remove("customMuted");
            properties.remove("customSubtle");
            properties.remove("customDanger");
            properties.remove("customSuccess");
        });
    }

    public static boolean isValidAccent(String accent) {
        return accent != null && accent.matches("#[0-9a-fA-F]{6}");
    }

    private static String getString(String key, String fallback) {
        Properties properties = load();
        return properties.getProperty(key, fallback);
    }

    private static void setString(String key, String value) {
        LauncherSettings.updateSettings(properties -> properties.setProperty(key, value));
    }

    private static Properties load() {
        return LauncherSettings.loadSettingsSnapshot();
    }

    private static String toHex(Color color) {
        return String.format("#%02X%02X%02X",
                Math.round(color.getRed() * 255),
                Math.round(color.getGreen() * 255),
                Math.round(color.getBlue() * 255));
    }
}
