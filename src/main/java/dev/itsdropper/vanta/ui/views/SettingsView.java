package dev.itsdropper.vanta.ui.views;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Slider;
import javafx.scene.control.TextField;
import javafx.stage.FileChooser;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.StringConverter;

import dev.itsdropper.vanta.launcher.MinecraftLocator;
import dev.itsdropper.vanta.launcher.Platform;
import dev.itsdropper.vanta.launcher.account.Account;
import dev.itsdropper.vanta.launcher.instance.InstanceManager;
import dev.itsdropper.vanta.launcher.service.AccountService;
import dev.itsdropper.vanta.launcher.update.UpdateInfo;
import dev.itsdropper.vanta.launcher.update.UpdateService;
import dev.itsdropper.vanta.ui.DebugAccess;
import dev.itsdropper.vanta.ui.components.NotificationManager;
import dev.itsdropper.vanta.ui.components.LanguagePreferenceControl;
import dev.itsdropper.vanta.ui.components.PageHeader;
import dev.itsdropper.vanta.ui.LauncherSettings;
import dev.itsdropper.vanta.ui.Localization;
import dev.itsdropper.vanta.ui.ThemeManager;
import dev.itsdropper.vanta.ui.ThemePackageService;
import dev.itsdropper.vanta.ui.VantaUI;
import dev.itsdropper.vanta.ui.async.UiExecutor;
import dev.itsdropper.vanta.telemetry.TelemetryService;

import java.awt.Desktop;
import java.io.IOException;
import java.io.File;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.function.Consumer;

public class SettingsView extends BorderPane implements dev.itsdropper.vanta.ui.LauncherViewLifecycle {

    private final AccountService accountService;
    private final Consumer<String> onAccentChanged;
    private final Runnable onDebugOnboarding;
    private final Consumer<UpdateInfo> onVantaUpdate;
    private final HBox navigation = new HBox(6);
    private final TextField sectionSearch = new TextField();
    private final VBox header = new VBox(12);
    private final javafx.event.EventHandler<javafx.scene.input.KeyEvent> sectionKeys = this::onSectionKey;
    private javafx.scene.Scene keyScene;
    private final VBox content = new VBox(VantaUI.spacing(5));
    private final ComboBox<String> compactNavigation = new ComboBox<>();
    private final HBox compactNavigationBar = new HBox(VantaUI.spacing(3));
    private final AccountService.AccountListener accountListener = account ->
            dev.itsdropper.vanta.ui.async.UiExecutor.shared().dispatchToUi(this::refreshDebugAccess);
    private boolean accountListenerRegistered;
    private boolean updatingNavigation;

    private ColorPicker accentPicker;
    private TextField accentHexField;
    private Label accentValue;
    private Region accentPreview;
    private String accentColor;
    private String currentSection = "Appearance";
    private boolean debugAccess;

    public SettingsView(
            AccountService accountService,
            Consumer<String> onAccentChanged,
            Runnable onDebugOnboarding,
            Consumer<UpdateInfo> onVantaUpdate
    ) {
        this.accountService = accountService;
        this.onAccentChanged = onAccentChanged;
        this.onDebugOnboarding = onDebugOnboarding;
        this.onVantaUpdate = onVantaUpdate;

        this.accentColor = ThemeManager.loadAccent();

        getStyleClass().add("settings-shell");
        dev.itsdropper.vanta.ui.ResponsiveLayout.bindPagePadding(this);

        buildNavigation();

        content.setFillWidth(true);
        content.setMaxWidth(1040);
        content.setPadding(new Insets(0, 8, 24, 8));
        javafx.scene.layout.StackPane column = new javafx.scene.layout.StackPane(content);
        column.setAlignment(Pos.TOP_CENTER);

        ScrollPane scroll = new ScrollPane(column);
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(false);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.setPannable(true);
        scroll.setFocusTraversable(false);
        scroll.getStyleClass().add("settings-scroll");

        setTop(header);
        setCenter(scroll);
        buildCompactNavigation();
        widthProperty().addListener((observable, oldWidth, newWidth) ->
                updateNavigationLayout(newWidth.doubleValue())
        );

        String rememberedSection = LauncherSettings.isRememberLastSettingsPageEnabled()
                ? LauncherSettings.getLastSettingsPage()
                : "Appearance";
        if (!java.util.Set.of(
                "Appearance", "Discord", "General", "Minecraft", "Downloads",
                "Storage & Cache", "State", "Repair & Diagnostics", "About Vanta"
        ).contains(rememberedSection)) {
            rememberedSection = "Appearance";
        }
        selectSection(rememberedSection);
        refreshDebugAccess();
        applyAccent(accentColor);
        onAccentChanged.accept(accentColor);
    }

    private void buildCompactNavigation() {
        Label label = new Label(Localization.text("settings.label"));
        label.getStyleClass().add("settings-compact-label");
        compactNavigation.getItems().setAll(
                "Appearance", "Discord", "General", "Minecraft", "Downloads",
                "Storage & Cache", "State", "Repair & Diagnostics", "About Vanta"
        );
        compactNavigation.setConverter(new StringConverter<>() {
            @Override
            public String toString(String section) {
                return section == null ? "" : sectionLabel(section);
            }

            @Override
            public String fromString(String value) {
                return compactNavigation.getItems().stream()
                        .filter(section -> sectionLabel(section).equals(value))
                        .findFirst()
                        .orElse(null);
            }
        });
        compactNavigation.setMaxWidth(Double.MAX_VALUE);
        compactNavigation.setAccessibleText(Localization.text("settings.sectionAccessible"));
        compactNavigation.setOnAction(event -> {
            if (!updatingNavigation && compactNavigation.getValue() != null) {
                selectSection(compactNavigation.getValue());
            }
        });
        HBox.setHgrow(compactNavigation, Priority.ALWAYS);
        compactNavigationBar.getStyleClass().add("settings-compact-navigation");
        compactNavigationBar.setAlignment(Pos.CENTER_LEFT);
        compactNavigationBar.setPadding(new Insets(0, 0, 14, 0));
        compactNavigationBar.getChildren().setAll(label, compactNavigation);
    }

    private static final java.util.List<String> SECTIONS = java.util.List.of(
            "Appearance", "Discord", "General", "Minecraft", "Downloads",
            "Storage & Cache", "State", "Repair & Diagnostics", "About Vanta");

    /** Keys 1-9 jump to a page, matching the home hotbar. */
    private void onSectionKey(javafx.scene.input.KeyEvent event) {
        if (event.isShortcutDown() || event.isAltDown() || getScene() == null
                || event.getTarget() instanceof javafx.scene.control.TextInputControl) {
            return;
        }
        for (javafx.scene.Node node = this; node != null; node = node.getParent()) {
            if (!node.isVisible()) return;
        }
        int digit = event.getCode().ordinal() - javafx.scene.input.KeyCode.DIGIT1.ordinal();
        if (digit >= 0 && digit < SECTIONS.size()) {
            selectSection(SECTIONS.get(digit));
            event.consume();
        }
    }

    private void updateNavigationLayout(double width) {
        if (width <= 1) return;
        javafx.scene.Node wanted = width < 900 ? compactNavigationBar : navigation;
        if (header.getChildren().size() != 1 || header.getChildren().get(0) != wanted) {
            header.getChildren().setAll(wanted);
        }
    }

    @Override
    public void onShown() {
        if (!accountListenerRegistered) {
            accountService.addListener(accountListener);
            accountListenerRegistered = true;
        }
        if (keyScene == null && getScene() != null) {
            keyScene = getScene();
            keyScene.addEventHandler(javafx.scene.input.KeyEvent.KEY_PRESSED, sectionKeys);
        }
        refreshDebugAccess();
    }

    @Override
    public void onHidden() {
        if (accountListenerRegistered) {
            accountService.removeListener(accountListener);
            accountListenerRegistered = false;
        }
        if (keyScene != null) {
            keyScene.removeEventHandler(javafx.scene.input.KeyEvent.KEY_PRESSED, sectionKeys);
            keyScene = null;
        }
    }

    private void buildNavigation() {
        navigation.getStyleClass().add("settings-hotbar");
        navigation.setAlignment(Pos.CENTER);

        for (String section : SECTIONS) {
            navigation.getChildren().add(sectionButton(section));
        }

        sectionSearch.setPromptText(Localization.text("settings.searchPrompt"));
        sectionSearch.setAccessibleText(Localization.text("settings.searchAccessible"));
        sectionSearch.setTooltip(new javafx.scene.control.Tooltip(
                Localization.text("settings.searchTooltip")
        ));
        sectionSearch.getStyleClass().add("settings-search-field");
        sectionSearch.setPrefWidth(150);
        sectionSearch.setMinWidth(80);
        sectionSearch.textProperty().addListener((observable, oldValue, newValue) -> {
            String query = newValue == null ? "" : newValue.trim().toLowerCase(java.util.Locale.ROOT);
            for (var node : navigation.getChildren()) {
                if (node instanceof Button button) {
                    // Slots keep their place; the ones that do not match fade back.
                    boolean match = query.isEmpty()
                            || button.getText().toLowerCase(java.util.Locale.ROOT).contains(query);
                    button.setOpacity(match ? 1.0 : 0.25);
                }
            }
        });
        sectionSearch.setOnAction(event -> navigation.getChildren().stream()
                .filter(node -> node instanceof Button && node.getOpacity() == 1.0)
                .findFirst()
                .ifPresent(node -> ((Button) node).fire()));
        HBox.setMargin(sectionSearch, new Insets(0, 0, 0, 10));
        navigation.getChildren().add(sectionSearch);
    }

    private Button sectionButton(String section) {
        Button button = new Button(sectionLabel(section));
        button.setUserData(section);
        button.setAccessibleText(sectionLabel(section));
        button.setGraphic(dev.itsdropper.vanta.ui.components.IconView.create(sectionIcon(section), 20));
        button.setContentDisplay(javafx.scene.control.ContentDisplay.TOP);
        button.setWrapText(true);
        button.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        button.getStyleClass().add("settings-slot");
        button.setOnAction(event -> selectSection(section));
        return button;
    }

    private static dev.itsdropper.vanta.ui.components.IconView.Type sectionIcon(String section) {
        return switch (section) {
            case "Appearance" -> dev.itsdropper.vanta.ui.components.IconView.Type.IMAGE;
            case "Discord" -> dev.itsdropper.vanta.ui.components.IconView.Type.ACCOUNTS;
            case "General" -> dev.itsdropper.vanta.ui.components.IconView.Type.SETTINGS;
            case "Minecraft" -> dev.itsdropper.vanta.ui.components.IconView.Type.PACKAGE;
            case "Downloads" -> dev.itsdropper.vanta.ui.components.IconView.Type.DOWNLOAD;
            case "Storage & Cache" -> dev.itsdropper.vanta.ui.components.IconView.Type.FOLDER;
            case "State" -> dev.itsdropper.vanta.ui.components.IconView.Type.ACTIVITY;
            case "Repair & Diagnostics" -> dev.itsdropper.vanta.ui.components.IconView.Type.SHIELD;
            default -> dev.itsdropper.vanta.ui.components.IconView.Type.INFO;
        };
    }

    private static String sectionLabel(String section) {
        String key = switch (section) {
            case "Appearance" -> "settings.section.appearance";
            case "Discord" -> "settings.section.discord";
            case "General" -> "settings.section.general";
            case "Minecraft" -> "settings.section.minecraft";
            case "Downloads" -> "settings.section.downloads";
            case "Storage & Cache" -> "settings.section.storage";
            case "State" -> "settings.section.state";
            case "Repair & Diagnostics" -> "settings.section.diagnostics";
            case "About Vanta" -> "settings.section.about";
            default -> null;
        };
        return key == null ? section : Localization.text(key);
    }

    private void selectSection(String section) {
        currentSection = section;
        updatingNavigation = true;
        compactNavigation.setValue(section);
        updatingNavigation = false;
        if (LauncherSettings.isRememberLastSettingsPageEnabled()) {
            LauncherSettings.setLastSettingsPage(section);
        }
        content.getChildren().clear();

        switch (section) {
            case "Appearance" -> buildAppearancePage();
            case "Discord" -> buildDiscordPage();
            case "General" -> buildGeneralPage();
            case "Minecraft" -> buildMinecraftPage();
            case "Downloads" -> buildDownloadsPage();
            case "Storage & Cache" -> buildStoragePage();
            case "State" -> buildStatePage();
            case "Repair & Diagnostics" -> buildDiagnosticsPage();
            case "About Vanta" -> buildAboutPage();
            default -> buildPlaceholderPage(section);
        }

        dev.itsdropper.vanta.ui.AnimationUtils.installInteractiveAnimations(content);

        for (var node : navigation.getChildren()) {
            if (node instanceof Button button) {
                button.getStyleClass().remove("selected");
                if (section.equals(button.getUserData())) {
                    button.getStyleClass().add("selected");
                }
            }
        }
    }

    private void buildAppearancePage() {
        pageHeader(
                "Appearance",
                "Set the theme, accent and visual density of Vanta."
        );

        VBox themeCard = card(
                "Theme",
                "Choose the foundation for Vanta's surfaces, text and status colors."
        );
        themeCard.getStyleClass().add("settings-theme-card");

        ComboBox<String> themeBox = new ComboBox<>();
        themeBox.getItems().addAll(ThemeManager.getThemes().keySet());
        themeBox.setValue(ThemeManager.loadThemeName());
        themeBox.setPrefWidth(260);
        themeBox.setAccessibleText("Launcher theme");

        Label themePreview = new Label();
        themePreview.getStyleClass().add("theme-preview-label");
        themePreview.setWrapText(true);

        Runnable refreshThemePreview = () -> {
            String selected = themeBox.getValue();
            if (selected != null) {
                themePreview.setText(ThemeManager.getTheme(selected).name() + "  ·  " + ThemeManager.getTheme(selected).accent());
            }
        };
        refreshThemePreview.run();

        VBox previewRow = card("Preview", "How the home screen looks with this theme.");
        previewRow.getChildren().add(new dev.itsdropper.vanta.ui.kit.LauncherPreview());
        content.getChildren().add(previewRow);

        javafx.scene.layout.HBox winterAlyaHero = dev.itsdropper.vanta.ui.WinterAlyaArtwork.createAppearanceHero();
        boolean winterAlyaSelected = "Winter Alya".equals(ThemeManager.loadThemeName());
        winterAlyaHero.setVisible(winterAlyaSelected);
        winterAlyaHero.setManaged(winterAlyaSelected);

        themeBox.setOnAction(event -> {
            String selected = themeBox.getValue();
            if (selected == null) return;

            ThemeManager.saveThemeName(selected);
            accentColor = ThemeManager.getTheme(selected).accent();
            ThemeManager.saveAccent(accentColor);
            applyAccent(accentColor);
            onAccentChanged.accept(accentColor);

            if (accentPicker != null) {
                accentPicker.setValue(Color.web(accentColor));
            }
            if (accentValue != null) {
                accentValue.setText(accentColor);
            }
            updateAccentPreview(null);
            refreshThemePreview.run();
            boolean showWinterArtwork = "Winter Alya".equals(selected);
            winterAlyaHero.setVisible(showWinterArtwork);
            winterAlyaHero.setManaged(showWinterArtwork);
        });

        HBox themeRow = new HBox(14, themeBox, themePreview);
        themeRow.setAlignment(Pos.CENTER_LEFT);
        themeCard.getChildren().add(themeRow);
        themeCard.getChildren().add(buildThemeManagerControls(themeBox));

        VBox accentCard = card(
                "Accent",
                "Used for active navigation, focus states, selections and progress."
        );
        accentCard.getStyleClass().add("settings-accent-card");

        accentPreview = new Region();
        accentPreview.getStyleClass().add("accent-preview");
        accentPreview.setMinSize(14, 14);
        accentPreview.setPrefSize(14, 14);
        accentPreview.setMaxSize(14, 14);

        accentPicker = new ColorPicker(Color.web(accentColor));
        accentPicker.getStyleClass().add("accent-picker");
        accentPicker.setAccessibleText("Choose launcher accent color");
        accentPicker.setTooltip(new javafx.scene.control.Tooltip("Choose an accent color"));

        accentHexField = new TextField(accentColor);
        accentHexField.getStyleClass().add("accent-hex-field");
        accentHexField.setPromptText("#0F6BFF");
        accentHexField.setPrefWidth(110);
        accentHexField.setAccessibleText("Accent color hexadecimal value");

        Button applyHex = new Button("Apply");
        applyHex.getStyleClass().add("primary-button");
        applyHex.setOnAction(event -> applyHexField());

        accentValue = new Label(accentColor);
        accentValue.getStyleClass().add("accent-value");

        accentPicker.valueProperty().addListener((observable, oldColor, newColor) -> {
            if (newColor != null) setAccent(toHex(newColor));
        });

        Label rgb = new Label();
        rgb.getStyleClass().add("settings-card-description");

        HBox accentMetadata = new HBox(9, accentPreview, accentValue, rgb);
        accentMetadata.setAlignment(Pos.CENTER_LEFT);

        FlowPane pickerRow = new FlowPane(
                10, 8,
                accentPicker,
                new Label("HEX"),
                accentHexField,
                applyHex,
                new Label("Current"),
                accentMetadata
        );
        pickerRow.setAlignment(Pos.CENTER_LEFT);
        accentCard.getChildren().add(pickerRow);
        updateAccentPreview(rgb);

        FlowPane presets = new FlowPane(8, 8);
        presets.setPrefWrapLength(560);
        addPreset(presets, "Vanta Blue", "#0F6BFF");
        addPreset(presets, "Gold", "#EBB54A");
        addPreset(presets, "Cyan", "#42C6E8");
        addPreset(presets, "Emerald", "#4FD18B");
        addPreset(presets, "Violet", "#8B7CFF");
        addPreset(presets, "Amber", "#F0B85B");
        addPreset(presets, "Rose", "#EF7187");
        addPreset(presets, "Arctic", "#7DD3FC");
        addPreset(presets, "Lime", "#A3E635");
        addPreset(presets, "Coral", "#FB7185");
        addPreset(presets, "Lavender", "#C4A7FF");
        addPreset(presets, "Ice", "#A5F3FC");
        addPreset(presets, "Crimson", "#FF647C");
        addPreset(presets, "Silver", "#E5E7EB");
        accentCard.getChildren().add(presets);

        Button reset = new Button("Reset accent to theme default");
        reset.getStyleClass().add("secondary-button");
        reset.setOnAction(event -> setAccent(ThemeManager.loadTheme().accent()));
        accentCard.getChildren().add(reset);

        VBox presentationCard = card(
                "Interface style",
                "Choose the visual treatment used across the launcher."
        );
        presentationCard.getStyleClass().add("settings-presentation-card");

        CheckBox overengineeredToggle = new CheckBox("Overengineered UI");
        overengineeredToggle.setSelected(LauncherSettings.isOverengineeredUiEnabled());
        overengineeredToggle.setAccessibleText("Enable or disable the overengineered user interface");
        Label presentationState = new Label(
                overengineeredToggle.isSelected() ? "Enhanced" : "Standard"
        );
        presentationState.getStyleClass().add("overengineered-state");
        overengineeredToggle.selectedProperty().addListener((observable, wasEnabled, enabled) -> {
            LauncherSettings.setOverengineeredUiEnabled(enabled);
            presentationState.setText(enabled ? "Enhanced" : "Standard");
            applyAccent(accentColor);
            onAccentChanged.accept(accentColor);
            NotificationManager manager = NotificationManager.getGlobal();
            if (manager != null) {
                manager.success(
                        enabled ? "Enhanced interface enabled" : "Standard interface restored",
                        enabled ? "The enhanced visual layer is now active." : "Vanta is using its standard appearance."
                );
            }
        });
        HBox presentationRow = new HBox(14, overengineeredToggle, presentationState);
        presentationRow.setAlignment(Pos.CENTER_LEFT);
        presentationCard.getChildren().add(presentationRow);

        VBox glassCard = card(
                "Glass & atmosphere",
                "Let the Minecraft night scene show through the launcher with restrained translucent surfaces."
        );
        glassCard.getStyleClass().add("settings-glass-card");

        CheckBox glassEnabled = new CheckBox("Use translucent glass surfaces");
        glassEnabled.setSelected(LauncherSettings.isGlassUiEnabled());
        glassEnabled.getStyleClass().add("settings-checkbox");
        glassEnabled.setAccessibleText("Enable translucent glass interface surfaces");

        Slider glassStrength = new Slider(0, 100, LauncherSettings.getGlassStrength());
        glassStrength.setMinWidth(180);
        glassStrength.setMaxWidth(320);
        glassStrength.setBlockIncrement(5);
        glassStrength.setMajorTickUnit(25);
        glassStrength.setShowTickMarks(false);
        glassStrength.setAccessibleText("Glass transparency strength");
        glassStrength.setDisable(!glassEnabled.isSelected());

        Label glassStrengthValue = new Label(LauncherSettings.getGlassStrength() + "%");
        glassStrengthValue.getStyleClass().add("settings-value-label");

        Label transparencyLabel = new Label("Transparency");
        transparencyLabel.setMinWidth(110);
        HBox glassStrengthRow = new HBox(12,
                transparencyLabel, glassStrength, glassStrengthValue);
        glassStrengthRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(glassStrength, Priority.ALWAYS);

        glassEnabled.selectedProperty().addListener((observable, wasEnabled, enabled) -> {
            LauncherSettings.setGlassUiEnabled(enabled);
            glassStrength.setDisable(!enabled);
            onAccentChanged.accept(accentColor);
        });

        glassStrength.valueProperty().addListener((observable, oldValue, newValue) ->
                glassStrengthValue.setText(Math.round(newValue.doubleValue()) + "%"));
        Runnable saveGlassStrength = () -> {
            LauncherSettings.setGlassStrength((int) Math.round(glassStrength.getValue()));
            onAccentChanged.accept(accentColor);
        };
        glassStrength.setOnMouseReleased(event -> saveGlassStrength.run());
        glassStrength.setOnKeyReleased(event -> saveGlassStrength.run());

        CheckBox ambientEnabled = new CheckBox("Show Minecraft ambient backdrop");
        ambientEnabled.setSelected(LauncherSettings.isAmbientSceneEnabled());
        ambientEnabled.getStyleClass().add("settings-checkbox");
        ambientEnabled.setTooltip(new javafx.scene.control.Tooltip(
                "Show a locally rendered Minecraft night landscape behind the glass surfaces."
        ));
        ambientEnabled.setOnAction(event -> {
            LauncherSettings.setAmbientSceneEnabled(ambientEnabled.isSelected());
            onAccentChanged.accept(accentColor);
        });

        glassCard.getChildren().addAll(glassEnabled, glassStrengthRow, ambientEnabled);

        VBox customColors = card(
                "Advanced color overrides",
                "Override individual interface colors. Changes are saved locally."
        );
        customColors.getStyleClass().add("settings-custom-palette-card");

        ColorPicker backgroundColor = customColorPicker("customBackground", ThemeManager.loadTheme().background());
        ColorPicker surfaceColor = customColorPicker("customSurface", ThemeManager.loadTheme().surface());
        ColorPicker raisedColor = customColorPicker("customRaisedSurface", ThemeManager.loadTheme().surfaceRaised());
        ColorPicker hoverColor = customColorPicker("customHoverSurface", ThemeManager.loadTheme().surfaceHover());
        ColorPicker borderColor = customColorPicker("customBorder", ThemeManager.loadTheme().border());
        ColorPicker textColor = customColorPicker("customText", ThemeManager.loadTheme().text());
        ColorPicker mutedColor = customColorPicker("customMuted", ThemeManager.loadTheme().muted());
        ColorPicker subtleColor = customColorPicker("customSubtle", ThemeManager.loadTheme().subtle());
        ColorPicker dangerColor = customColorPicker("customDanger", ThemeManager.loadTheme().danger());
        ColorPicker successColor = customColorPicker("customSuccess", ThemeManager.loadTheme().success());

        customColors.getChildren().addAll(
                colorSettingRow("Window background", "Main application shell and page canvas", backgroundColor),
                colorSettingRow("Card surfaces", "Panels and standard cards", surfaceColor),
                colorSettingRow("Raised surfaces", "Elevated cards, menus and focused surfaces", raisedColor),
                colorSettingRow("Hover surfaces", "Interactive hover states and highlighted panels", hoverColor),
                colorSettingRow("Borders", "Separators and control outlines", borderColor),
                colorSettingRow("Primary text", "Headings and high-priority text", textColor),
                colorSettingRow("Muted text", "Descriptions and secondary labels", mutedColor),
                colorSettingRow("Subtle text", "Low-emphasis labels and supporting details", subtleColor),
                colorSettingRow("Error color", "Warnings and destructive-action states", dangerColor),
                colorSettingRow("Success color", "Successful actions and completion states", successColor)
        );

        Button resetPalette = new Button("Reset palette");
        resetPalette.getStyleClass().add("secondary-button");
        resetPalette.setOnAction(event -> {
            ThemeManager.clearCustomColors();
            ThemeManager.apply(this, accentColor);
            onAccentChanged.accept(accentColor);
            backgroundColor.setValue(Color.web(ThemeManager.loadTheme().background()));
            surfaceColor.setValue(Color.web(ThemeManager.loadTheme().surface()));
            raisedColor.setValue(Color.web(ThemeManager.loadTheme().surfaceRaised()));
            hoverColor.setValue(Color.web(ThemeManager.loadTheme().surfaceHover()));
            borderColor.setValue(Color.web(ThemeManager.loadTheme().border()));
            textColor.setValue(Color.web(ThemeManager.loadTheme().text()));
            mutedColor.setValue(Color.web(ThemeManager.loadTheme().muted()));
            subtleColor.setValue(Color.web(ThemeManager.loadTheme().subtle()));
            dangerColor.setValue(Color.web(ThemeManager.loadTheme().danger()));
            successColor.setValue(Color.web(ThemeManager.loadTheme().success()));
            NotificationManager manager = NotificationManager.getGlobal();
            if (manager != null) manager.success("Palette reset", "Theme colors restored to their defaults.");
        });
        customColors.getChildren().add(resetPalette);

        content.getChildren().addAll(winterAlyaHero, themeCard, accentCard, presentationCard, glassCard, customColors);
    }

    private VBox buildThemeManagerControls(ComboBox<String> themeBox) {
        VBox managerBox = new VBox(10);
        managerBox.getStyleClass().add("theme-manager-controls");
        Label heading = new Label("Your themes");
        heading.getStyleClass().add("settings-info-label");
        Label description = new Label(
                "Import shared .vantatheme files, save your current look, or export a theme to share.");
        description.getStyleClass().add("settings-card-description");
        description.setWrapText(true);
        FlowPane actions = new FlowPane(8, 8);

        Button save = new Button("Save current as theme");
        save.getStyleClass().add("primary-button");
        save.setOnAction(event -> {
            javafx.scene.control.TextInputDialog dialog =
                    new javafx.scene.control.TextInputDialog("My Vanta");
            dialog.setTitle("Save theme");
            dialog.setHeaderText("Create a reusable theme");
            dialog.setContentText("Theme name");
            dialog.showAndWait().ifPresent(name -> {
                try {
                    ThemeManager.saveCurrentAsTheme(name);
                    themeBox.getItems().setAll(ThemeManager.getThemes().keySet().stream().sorted().toList());
                    String id = name.trim().toLowerCase(java.util.Locale.ROOT)
                            .replaceAll("[^a-z0-9._-]+", "-").replaceAll("^[.-]+|[.-]+$", "");
                    themeBox.setValue(id);
                    ThemeManager.saveThemeName(id);
                    accentColor = ThemeManager.loadAccent();
                    applyAccent(accentColor);
                    onAccentChanged.accept(accentColor);
                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) manager.success("Theme saved", name + " is now available in your themes.");
                } catch (IOException failure) {
                    showThemeError("Could not save theme", failure);
                }
            });
        });

        Button importButton = new Button("Import theme");
        importButton.getStyleClass().add("secondary-button");
        importButton.setOnAction(event -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Import Vanta theme");
            chooser.getExtensionFilters().add(
                    new FileChooser.ExtensionFilter("Vanta themes", "*.vantatheme"));
            File selected = chooser.showOpenDialog(getScene() == null ? null : getScene().getWindow());
            if (selected == null) return;
            try {
                ThemeManager.installTheme(selected.toPath());
                themeBox.getItems().setAll(ThemeManager.getThemes().keySet().stream().sorted().toList());
                NotificationManager manager = NotificationManager.getGlobal();
                if (manager != null) manager.success("Theme imported",
                        "The theme is installed. Select it from the theme list to apply it.");
            } catch (IOException failure) {
                showThemeError("Theme could not be imported", failure);
            }
        });

        Button exportButton = new Button("Export selected");
        exportButton.getStyleClass().add("secondary-button");
        exportButton.setOnAction(event -> {
            String selectedTheme = themeBox.getValue();
            if (selectedTheme == null || ThemeManager.isBuiltIn(selectedTheme)) {
                showThemeError("Built-in theme", new IOException("Choose an imported or saved theme to export."));
                return;
            }
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Export Vanta theme");
            chooser.setInitialFileName(selectedTheme + ThemePackageService.FILE_EXTENSION);
            chooser.getExtensionFilters().add(
                    new FileChooser.ExtensionFilter("Vanta themes", "*.vantatheme"));
            File target = chooser.showSaveDialog(getScene() == null ? null : getScene().getWindow());
            if (target == null) return;
            try {
                ThemeManager.exportTheme(selectedTheme, target.toPath());
                NotificationManager manager = NotificationManager.getGlobal();
                if (manager != null) manager.success("Theme exported", "Your theme package is ready to share.");
            } catch (IOException failure) {
                showThemeError("Theme could not be exported", failure);
            }
        });

        Button savePalette = new Button("Save palette to selected");
        savePalette.getStyleClass().add("secondary-button");
        savePalette.setOnAction(event -> {
            String selectedTheme = themeBox.getValue();
            if (selectedTheme == null || ThemeManager.isBuiltIn(selectedTheme)) {
                showThemeError("Save a custom theme first",
                        new IOException("Choose one of your saved or imported themes."));
                return;
            }
            try {
                ThemeManager.savePaletteToInstalledTheme(selectedTheme);
                NotificationManager manager = NotificationManager.getGlobal();
                if (manager != null) manager.success("Theme palette saved",
                        "Your current color settings are now part of " + selectedTheme + ".");
            } catch (IOException failure) {
                showThemeError("Could not save theme palette", failure);
            }
        });

        Button deleteButton = new Button("Delete selected");
        deleteButton.getStyleClass().add("danger-button");
        deleteButton.setOnAction(event -> {
            String selected = themeBox.getValue();
            if (selected == null || ThemeManager.isBuiltIn(selected)) {
                showThemeError("Built-in theme", new IOException("Built-in themes cannot be deleted."));
                return;
            }
            try {
                if (selected.equals(ThemeManager.loadThemeName())) {
                    ThemeManager.saveThemeName(ThemeManager.DEFAULT_THEME);
                    accentColor = ThemeManager.loadAccent();
                    applyAccent(accentColor);
                    onAccentChanged.accept(accentColor);
                }
                ThemeManager.deleteTheme(selected);
                themeBox.getItems().setAll(ThemeManager.getThemes().keySet().stream().sorted().toList());
                themeBox.setValue(ThemeManager.DEFAULT_THEME);
                accentColor = ThemeManager.loadAccent();
                applyAccent(accentColor);
                onAccentChanged.accept(accentColor);
                NotificationManager manager = NotificationManager.getGlobal();
                if (manager != null) manager.success("Theme deleted", selected + " was removed.");
            } catch (IOException failure) {
                showThemeError("Theme could not be deleted", failure);
            }
        });

        actions.getChildren().addAll(save, importButton, exportButton, savePalette, deleteButton);
        // The per-component editor is a developer tool: keep it out of sight until asked for.
        javafx.scene.control.TitledPane advanced = new javafx.scene.control.TitledPane(
                "Advanced: component editor", buildThemeComponentEditor(themeBox));
        advanced.setExpanded(false);
        advanced.setAnimated(false);
        advanced.getStyleClass().add("settings-advanced-pane");
        managerBox.getChildren().addAll(heading, description, actions, advanced);
        return managerBox;
    }

    private VBox buildThemeComponentEditor(ComboBox<String> themeBox) {
        VBox editor = new VBox(10);
        editor.getStyleClass().add("theme-component-editor");
        Label title = new Label("Component editor");
        title.getStyleClass().add("settings-info-label");
        Label hint = new Label(
                "Edit shared component roles or target a component by its stable JavaFX ID. Changes are stored in the selected theme.");
        hint.getStyleClass().add("settings-card-description");
        hint.setWrapText(true);

        ComboBox<String> component = new ComboBox<>();
        component.getItems().setAll(
                "button.primary", "button.secondary", "button.danger", "button.swatch",
                "style.settings-card", "style.settings-theme-card", "style.settings-accent-card",
                "style.settings-presentation-card", "style.settings-glass-card",
                "style.settings-custom-palette-card", "style.sidebar", "style.sidebar-item",
                "style.card", "style.instance-card", "style.mod-card", "Custom component ID");
        component.setEditable(true);
        component.setValue("button.primary");
        component.setMaxWidth(260);

        TextField customId = new TextField();
        customId.setPromptText("component.your-id");
        customId.setMaxWidth(260);
        customId.setVisible(false);
        customId.setManaged(false);
        component.setOnAction(event -> {
            boolean custom = "Custom component ID".equals(component.getValue());
            customId.setVisible(custom);
            customId.setManaged(custom);
        });

        ColorPicker background = new ColorPicker(Color.web("#131416"));
        ColorPicker foreground = new ColorPicker(Color.web("#ECEAE4"));
        ColorPicker border = new ColorPicker(Color.web("#2B2C31"));
        Slider radius = new Slider(0, 24, 8);
        radius.setShowTickLabels(true);
        radius.setMajorTickUnit(8);
        radius.setBlockIncrement(1);
        Label radiusValue = new Label("8 px");
        radius.valueProperty().addListener((o, oldValue, value) ->
                radiusValue.setText(Math.round(value.doubleValue()) + " px"));
        ComboBox<String> fontFamily = new ComboBox<>();
        fontFamily.getItems().setAll("Geist", "Geist Medium", "Geist SemiBold",
                "Poppins", "Poppins SemiBold");
        fontFamily.setPromptText("Keep default font");
        Slider fontSize = new Slider(8, 48, 14);
        fontSize.setShowTickLabels(true);
        fontSize.setMajorTickUnit(10);
        Slider opacity = new Slider(0, 1, 1);
        opacity.setBlockIncrement(0.05);
        Slider padding = new Slider(0, 48, 8);
        padding.setMajorTickUnit(12);
        padding.setShowTickLabels(true);
        CheckBox visible = new CheckBox("Visible");
        visible.setSelected(true);

        Runnable loadStyle = () -> {
            String id = "Custom component ID".equals(component.getValue())
                    ? customId.getText().trim() : component.getValue();
            ThemePackageService.LoadedTheme selected = ThemeManager.loadInstalledThemes().get(themeBox.getValue());
            ThemePackageService.ComponentStyle style = selected == null
                    || selected.definition().componentStyles() == null
                    ? null : selected.definition().componentStyles().get(id);
            if (style != null) {
                if (style.background() != null) background.setValue(Color.web(style.background()));
                if (style.foreground() != null) foreground.setValue(Color.web(style.foreground()));
                if (style.border() != null) border.setValue(Color.web(style.border()));
                if (style.radius() != null) radius.setValue(style.radius());
                if (style.fontFamily() != null) fontFamily.setValue(style.fontFamily());
                if (style.fontSize() != null) fontSize.setValue(style.fontSize());
                if (style.opacity() != null) opacity.setValue(style.opacity());
                if (style.padding() != null) padding.setValue(style.padding());
                visible.setSelected(style.visible() == null || style.visible());
            } else {
                fontFamily.setValue(null);
                fontSize.setValue(14);
                opacity.setValue(1);
                padding.setValue(8);
                visible.setSelected(true);
            }
        };
        component.setOnAction(event -> {
            boolean custom = "Custom component ID".equals(component.getValue());
            customId.setVisible(custom);
            customId.setManaged(custom);
            loadStyle.run();
        });
        customId.textProperty().addListener((o, oldValue, value) -> loadStyle.run());

        FlowPane colors = new FlowPane(10, 8,
                colorSettingRow("Background", "Component fill", background),
                colorSettingRow("Text", "Foreground", foreground),
                colorSettingRow("Border", "Outline", border));
        colors.setAlignment(Pos.CENTER_LEFT);

        Button saveStyle = new Button("Save component style");
        saveStyle.getStyleClass().add("primary-button");
        saveStyle.setOnAction(event -> {
            String selectedId = themeBox.getValue();
            if (selectedId == null || ThemeManager.isBuiltIn(selectedId)) {
                showThemeError("Save a custom theme first",
                        new IOException("Component overrides are saved into your own imported or saved theme."));
                return;
            }
            String componentId = "Custom component ID".equals(component.getValue())
                    ? customId.getText().trim() : component.getValue();
            if (componentId.isBlank() || !componentId.matches("[a-z0-9][a-z0-9._-]{0,95}")) {
                showThemeError("Invalid component ID",
                        new IOException("Use a stable ID containing lowercase letters, numbers, dots, underscores or hyphens."));
                return;
            }
            ThemePackageService.LoadedTheme loaded = ThemeManager.loadInstalledThemes().get(selectedId);
            if (loaded == null) return;
            java.util.Map<String, ThemePackageService.ComponentStyle> styles =
                    new java.util.LinkedHashMap<>(loaded.definition().componentStyles() == null
                            ? java.util.Map.of() : loaded.definition().componentStyles());
            styles.put(componentId, new ThemePackageService.ComponentStyle(
                    toHex(background.getValue()), toHex(foreground.getValue()),
                    toHex(border.getValue()), radius.getValue(), fontSize.getValue(),
                    fontFamily.getValue(), opacity.getValue(), visible.isSelected(), padding.getValue()));
            ThemePackageService.ThemeDefinition old = loaded.definition();
            ThemePackageService.ThemeDefinition updated = new ThemePackageService.ThemeDefinition(
                    old.formatVersion(), old.id(), old.name(), old.description(), old.author(),
                    old.colors(), styles, old.textOverrides(), old.imageSlots());
            try {
                ThemeManager.updateInstalledTheme(updated);
                applyAccent(accentColor);
                onAccentChanged.accept(accentColor);
                NotificationManager manager = NotificationManager.getGlobal();
                if (manager != null) manager.success("Component style saved",
                        componentId + " will use the saved style wherever that ID or role is present.");
            } catch (IOException failure) {
                showThemeError("Could not save component style", failure);
            }
        });

        TextField textId = new TextField();
        textId.setPromptText("text.welcome.title");
        TextField replacement = new TextField();
        replacement.setPromptText("Replacement text");
        Button saveText = new Button("Save text override");
        saveText.getStyleClass().add("secondary-button");
        saveText.setOnAction(event -> {
            String selectedId = themeBox.getValue();
            String key = textId.getText().trim();
            if (selectedId == null || ThemeManager.isBuiltIn(selectedId)) {
                showThemeError("Save a custom theme first",
                        new IOException("Text overrides are saved into your own theme."));
                return;
            }
            if (!key.matches("[a-z0-9][a-z0-9._-]{0,95}") || replacement.getText().length() > 2048) {
                showThemeError("Invalid text override",
                        new IOException("Use a stable text ID and keep replacement text under 2048 characters."));
                return;
            }
            ThemePackageService.LoadedTheme loaded = ThemeManager.loadInstalledThemes().get(selectedId);
            if (loaded == null) return;
            java.util.Map<String, String> overrides =
                    new java.util.LinkedHashMap<>(loaded.definition().textOverrides() == null
                            ? java.util.Map.of() : loaded.definition().textOverrides());
            overrides.put(key, replacement.getText());
            ThemePackageService.ThemeDefinition old = loaded.definition();
            try {
                ThemeManager.updateInstalledTheme(new ThemePackageService.ThemeDefinition(
                        old.formatVersion(), old.id(), old.name(), old.description(), old.author(),
                        old.colors(), old.componentStyles(), overrides, old.imageSlots()));
                applyAccent(accentColor);
                onAccentChanged.accept(accentColor);
                NotificationManager manager = NotificationManager.getGlobal();
                if (manager != null) manager.success("Text override saved",
                        "The override is stored and will apply to components using " + key + ".");
            } catch (IOException failure) {
                showThemeError("Could not save text override", failure);
            }
        });

        HBox radiusRow = new HBox(10, new Label("Corner radius"), radius, radiusValue);
        radiusRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(radius, Priority.ALWAYS);
        HBox fontRow = new HBox(10, new Label("Font"), fontFamily,
                new Label("Size"), fontSize);
        fontRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(fontSize, Priority.ALWAYS);
        FlowPane spacingRow = new FlowPane(10, 8, new Label("Opacity"), opacity,
                new Label("Padding"), padding, visible);
        spacingRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(opacity, Priority.ALWAYS);
        HBox.setHgrow(padding, Priority.ALWAYS);
        FlowPane textRow = new FlowPane(8, 8, textId, replacement, saveText);
        HBox.setHgrow(textId, Priority.ALWAYS);
        HBox.setHgrow(replacement, Priority.ALWAYS);
        editor.getChildren().addAll(title, hint, component, customId, colors, radiusRow, fontRow, spacingRow, saveStyle, textRow);
        return editor;
    }

    private void showThemeError(String title, IOException failure) {
        javafx.scene.control.Alert alert = new javafx.scene.control.Alert(
                javafx.scene.control.Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(title);
        alert.setContentText(failure.getMessage() == null ? "The theme operation failed." : failure.getMessage());
        alert.initOwner(getScene() == null ? null : getScene().getWindow());
        alert.show();
    }

    private ColorPicker customColorPicker(String key, String fallback) {
        ColorPicker picker = new ColorPicker(Color.web(ThemeManager.loadCustomColor(key, fallback)));
        picker.getStyleClass().add("accent-picker");
        picker.setOnAction(event -> {
            Color selected = picker.getValue();
            if (selected == null) return;
            String hex = toHex(selected);
            ThemeManager.saveCustomColor(key, hex);
            ThemeManager.apply(this, accentColor);
            onAccentChanged.accept(accentColor);
        });
        return picker;
    }

    private HBox colorSettingRow(String title, String description, ColorPicker picker) {
        VBox labels = new VBox(3);
        Label name = new Label(title);
        name.getStyleClass().add("settings-info-label");
        Label detail = new Label(description);
        detail.getStyleClass().add("settings-card-description");
        detail.setWrapText(true);
        labels.getChildren().addAll(name, detail);
        HBox row = new HBox(12, labels, picker);
        row.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(labels, Priority.ALWAYS);
        return row;
    }
    private void applyHexField() {
        String value = accentHexField.getText().trim();
        if (ThemeManager.isValidAccent(value)) {
            setAccent(value);
        } else {
            accentHexField.setText(accentColor);
            accentHexField.selectAll();
        }
    }

    private void updateAccentPreview(Label rgbLabel) {
        if (accentPreview != null) {
            accentPreview.setStyle(
                    "-fx-background-color: " + accentColor + ";"
                            + "-fx-background-radius: 5px;"
                            + "-fx-border-color: rgba(255,255,255,0.18);"
                            + "-fx-border-radius: 5px;"
            );
        }

        if (accentHexField != null && !accentHexField.getText().equals(accentColor)) {
            accentHexField.setText(accentColor);
        }

        if (rgbLabel != null) {
            Color color = Color.web(accentColor);
            rgbLabel.setText(
                    "RGB "
                            + Math.round(color.getRed() * 255)
                            + ", "
                            + Math.round(color.getGreen() * 255)
                            + ", "
                            + Math.round(color.getBlue() * 255)
            );
        }
    }

    private void addPreset(FlowPane container, String name, String hex) {
        Button button = new Button();
        javafx.scene.shape.Circle dot = new javafx.scene.shape.Circle(9, Color.web(hex));
        dot.getStyleClass().add("accent-swatch-dot");
        button.setGraphic(dot);
        button.setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
        button.setTooltip(new javafx.scene.control.Tooltip(name + "  " + hex));
        button.setAccessibleText(name);
        button.getStyleClass().add("accent-swatch");
        button.setOnAction(event -> setAccent(hex));
        container.getChildren().add(button);
    }

    private void setAccent(String hex) {
        if (!ThemeManager.isValidAccent(hex)) {
            return;
        }

        accentColor = hex.toUpperCase();

        if (accentPicker != null
                && !accentPicker.getValue().equals(Color.web(accentColor))) {
            accentPicker.setValue(Color.web(accentColor));
        }

        if (accentValue != null) {
            accentValue.setText(accentColor);
        }

        applyAccent(accentColor);
        ThemeManager.saveAccent(accentColor);
        onAccentChanged.accept(accentColor);

        NotificationManager manager = NotificationManager.getGlobal();
        if (manager != null) {
            manager.success("Appearance updated", "Accent color changed to " + accentColor + ".");
        }

        updateAccentPreview(null);
    }

    private void buildDiscordPage() {
        pageHeader(
                "Discord",
                "Show what you are playing in Discord with a configurable Rich Presence."
        );

        VBox connection = card(
                "Rich Presence",
                "Vanta connects to the Discord desktop app locally using the official Vanta Discord application."
        );

        CheckBox enabled = new CheckBox("Enable Discord Rich Presence");
        enabled.setSelected(LauncherSettings.isDiscordPresenceEnabled());
        enabled.getStyleClass().add("settings-checkbox");
        enabled.setOnAction(event -> {
            LauncherSettings.setDiscordPresenceEnabled(enabled.isSelected());
            NotificationManager manager = NotificationManager.getGlobal();
            if (manager != null) {
                manager.success(
                        "Discord Rich Presence",
                        enabled.isSelected() ? "Rich Presence enabled." : "Rich Presence disabled."
                );
            }
        });

        connection.getChildren().add(
                enabled
        );

        VBox activity = card(
                "Activity details",
                "Choose what Vanta puts into the two text lines of the Discord activity."
        );

        CheckBox showInstance = new CheckBox("Show instance name");
        showInstance.setSelected(LauncherSettings.isDiscordShowInstanceEnabled());
        showInstance.getStyleClass().add("settings-checkbox");
        showInstance.setOnAction(event ->
                LauncherSettings.setDiscordShowInstanceEnabled(showInstance.isSelected())
        );

        CheckBox showPlaytime = new CheckBox("Show total instance playtime");
        showPlaytime.setSelected(LauncherSettings.isDiscordShowPlaytimeEnabled());
        showPlaytime.getStyleClass().add("settings-checkbox");
        showPlaytime.setOnAction(event ->
                LauncherSettings.setDiscordShowPlaytimeEnabled(showPlaytime.isSelected())
        );

        CheckBox showVersion = new CheckBox("Show Minecraft version");
        showVersion.setSelected(LauncherSettings.isDiscordShowVersionEnabled());
        showVersion.getStyleClass().add("settings-checkbox");
        showVersion.setOnAction(event ->
                LauncherSettings.setDiscordShowVersionEnabled(showVersion.isSelected())
        );

        CheckBox showLoader = new CheckBox("Show mod loader");
        showLoader.setSelected(LauncherSettings.isDiscordShowLoaderEnabled());
        showLoader.getStyleClass().add("settings-checkbox");
        showLoader.setOnAction(event ->
                LauncherSettings.setDiscordShowLoaderEnabled(showLoader.isSelected())
        );

        activity.getChildren().addAll(
                showInstance,
                showPlaytime,
                showVersion,
                showLoader
        );

        VBox note = card(
                "Setup",
                "Discord Rich Presence uses Vanta's official Discord application automatically. Vanta does not send your Discord token or account credentials."
        );

        content.getChildren().addAll(connection, activity, note);
    }

    private void buildGeneralPage() {
        pageHeader(
                "General",
                "Launcher behavior and interaction preferences."
        );

        LanguagePreferenceControl languagePreferences = new LanguagePreferenceControl();

        VBox behavior = card(
                "Launcher behavior",
                "These options affect the launcher itself rather than individual Minecraft instances."
        );

        CheckBox animations = new CheckBox("Use interface animations");
        animations.setSelected(LauncherSettings.isAnimationsEnabled());
        animations.getStyleClass().add("settings-checkbox");
        animations.setOnAction(event -> {
            LauncherSettings.setAnimationsEnabled(animations.isSelected());
            onAccentChanged.accept(accentColor);
        });

        ComboBox<String> motionProfile = new ComboBox<>();
        motionProfile.getItems().addAll("Subtle", "Balanced", "Expressive");
        motionProfile.setValue(LauncherSettings.getMotionProfile());
        motionProfile.setAccessibleText("Interface motion profile");
        motionProfile.setTooltip(new javafx.scene.control.Tooltip(
                "Controls transition duration, travel distance and interaction response."
        ));
        motionProfile.setDisable(!animations.isSelected());
        motionProfile.setOnAction(event -> LauncherSettings.setMotionProfile(motionProfile.getValue()));
        animations.selectedProperty().addListener((observable, wasEnabled, enabled) ->
                motionProfile.setDisable(!enabled));
        HBox motionRow = new HBox(10, new Label("Motion profile"), motionProfile);
        motionRow.setAlignment(Pos.CENTER_LEFT);

        CheckBox updates = new CheckBox("Check for launcher updates on startup");
        updates.setSelected(LauncherSettings.isUpdateChecksEnabled());
        updates.getStyleClass().add("settings-checkbox");
        updates.setOnAction(event ->
                LauncherSettings.setUpdateChecksEnabled(updates.isSelected())
        );

        CheckBox autoUpdate = new CheckBox("Automatically install launcher updates on every launch");
        autoUpdate.setSelected(LauncherSettings.isAutoUpdateOnLaunchEnabled());
        autoUpdate.getStyleClass().add("settings-checkbox");

        boolean nativeUpdaterSupported = Platform.supportsDesktop();
        updates.setDisable(!nativeUpdaterSupported);
        autoUpdate.setDisable(!nativeUpdaterSupported);
        if (!nativeUpdaterSupported) {
            javafx.scene.control.Tooltip unsupportedUpdateTooltip =
                    new javafx.scene.control.Tooltip(
                            "Automatic updates are unavailable for this operating system or CPU architecture."
                    );
            updates.setTooltip(unsupportedUpdateTooltip);
            autoUpdate.setTooltip(unsupportedUpdateTooltip);
        } else {
            autoUpdate.setTooltip(new javafx.scene.control.Tooltip(
                    "When an update is available, Vanta downloads, verifies and installs it automatically, then restarts."
            ));
        }
        autoUpdate.setOnAction(event ->
                LauncherSettings.setAutoUpdateOnLaunchEnabled(autoUpdate.isSelected())
        );

        CheckBox confirmations = new CheckBox("Confirm destructive content actions");
        confirmations.setSelected(LauncherSettings.isConfirmRemovalsEnabled());
        confirmations.getStyleClass().add("settings-checkbox");
        confirmations.setOnAction(event ->
                LauncherSettings.setConfirmRemovalsEnabled(confirmations.isSelected())
        );

        CheckBox hideLauncher = new CheckBox("Hide Vanta when Minecraft starts");
        hideLauncher.setSelected(LauncherSettings.isHideLauncherOnLaunchEnabled());
        hideLauncher.getStyleClass().add("settings-checkbox");
        hideLauncher.setTooltip(new javafx.scene.control.Tooltip(
                "Hide the launcher window after Minecraft successfully starts. Vanta can be shown again from the taskbar."
        ));
        hideLauncher.setOnAction(event ->
                LauncherSettings.setHideLauncherOnLaunchEnabled(hideLauncher.isSelected())
        );

        CheckBox autoOpenBrowser = new CheckBox("Automatically open web links in your browser");
        autoOpenBrowser.setSelected(LauncherSettings.isAutoOpenBrowserEnabled());
        autoOpenBrowser.getStyleClass().add("settings-checkbox");
        autoOpenBrowser.setTooltip(new javafx.scene.control.Tooltip(
                "Automatically open supported authentication links in your default browser."
        ));
        autoOpenBrowser.setOnAction(event ->
                LauncherSettings.setAutoOpenBrowserEnabled(autoOpenBrowser.isSelected())
        );

        javafx.scene.control.ComboBox<String> startPage = new javafx.scene.control.ComboBox<>();
        startPage.getItems().addAll("Home", "Instances", "Mods");
        startPage.setValue(LauncherSettings.getStartPage());
        startPage.setAccessibleText("Page shown when Vanta opens");
        startPage.setOnAction(event -> LauncherSettings.setStartPage(startPage.getValue()));
        HBox startPageRow = new HBox(8, new Label("Open on"), startPage);
        startPageRow.setAlignment(Pos.CENTER_LEFT);
        startPageRow.getStyleClass().add("settings-inline-row");

        CheckBox rememberWindow = new CheckBox("Remember window size and position");
        rememberWindow.setSelected(LauncherSettings.isRememberWindowBoundsEnabled());
        rememberWindow.getStyleClass().add("settings-checkbox");
        rememberWindow.setTooltip(new javafx.scene.control.Tooltip(
                "Reopen Vanta at the size and position it had when you closed it."
        ));
        rememberWindow.setOnAction(event ->
                LauncherSettings.setRememberWindowBoundsEnabled(rememberWindow.isSelected())
        );

        behavior.getChildren().addAll(
                startPageRow,
                rememberWindow,
                animations,
                motionRow,
                updates,
                autoUpdate,
                confirmations,
                hideLauncher,
                autoOpenBrowser
        );

        VBox dataCard = card(
                "Vanta data",
                "Launcher-owned configuration is kept locally in the Vanta directory."
        );

        Path vantaDirectory = MinecraftLocator.getVantaDirectory();
        addInfoRow(dataCard, "Data directory", vantaDirectory.toString());
        addInfoRow(dataCard, "Settings", vantaDirectory.resolve("settings.properties").toString());

        HBox dataActions = new HBox(8,
                actionButton("OPEN VANTA FOLDER", () -> openDirectory(vantaDirectory)),
                actionButton("EXPORT SETTINGS", this::exportSettingsBackup),
                actionButton("IMPORT SETTINGS", this::importSettingsBackup)
        );
        dataActions.setAlignment(Pos.CENTER_LEFT);
        dataActions.setSpacing(8);
        dataCard.getChildren().add(dataActions);

        VBox runtimeCard = card(
                "Runtime",
                "The Java runtime currently executing Vanta."
        );

        addInfoRow(runtimeCard, "Java", System.getProperty("java.version", "Unknown"));
        addInfoRow(runtimeCard, "Java home", System.getProperty("java.home", "Unknown"));

        VBox workspace = card("Workspace", "Control how the main Vanta pages behave and how much information they show.");
        CheckBox playtime = new CheckBox("Show playtime on instance cards");
        playtime.setSelected(LauncherSettings.isShowPlaytimeEnabled());
        playtime.getStyleClass().add("settings-checkbox");
        playtime.setOnAction(e -> LauncherSettings.setShowPlaytimeEnabled(playtime.isSelected()));
        CheckBox compact = new CheckBox("Use compact instance cards");
        compact.setSelected(LauncherSettings.isCompactInstancesEnabled());
        compact.getStyleClass().add("settings-checkbox");
        compact.setOnAction(e -> LauncherSettings.setCompactInstancesEnabled(compact.isSelected()));
        CheckBox modrinthDownloads = new CheckBox("Show download counts in Modrinth browsing");
        modrinthDownloads.setSelected(LauncherSettings.isShowModrinthDownloadsEnabled());
        modrinthDownloads.getStyleClass().add("settings-checkbox");
        modrinthDownloads.setOnAction(e -> LauncherSettings.setShowModrinthDownloadsEnabled(modrinthDownloads.isSelected()));

        CheckBox autoRepairOnLaunch = new CheckBox("Attempt automatic instance repair on launch");
        autoRepairOnLaunch.setSelected(LauncherSettings.isAutoRepairOnLaunchEnabled());
        autoRepairOnLaunch.getStyleClass().add("settings-checkbox");
        autoRepairOnLaunch.setOnAction(e -> LauncherSettings.setAutoRepairOnLaunchEnabled(autoRepairOnLaunch.isSelected()));

        Label crashIsolationLabel = new Label("Automated crash mod isolation");
        crashIsolationLabel.getStyleClass().add("settings-card-title");
        ComboBox<String> crashIsolationMode = new ComboBox<>();
        crashIsolationMode.getItems().setAll("Ask every time", "Always allow", "Off");
        crashIsolationMode.setMaxWidth(Double.MAX_VALUE);
        crashIsolationMode.setAccessibleText("Automated crash mod isolation permission");
        crashIsolationMode.setTooltip(new javafx.scene.control.Tooltip(
                "Controls whether Vanta may automatically run mod-isolation tests after a diagnosed mod crash."
        ));
        crashIsolationMode.setValue(switch (LauncherSettings.getCrashIsolationMode()) {
            case ALWAYS_ALLOW -> "Always allow";
            case OFF -> "Off";
            case ASK -> "Ask every time";
        });
        crashIsolationMode.setOnAction(event -> {
            String selected = crashIsolationMode.getValue();
            LauncherSettings.setCrashIsolationMode(switch (selected == null ? "Ask every time" : selected) {
                case "Always allow" -> LauncherSettings.CrashIsolationMode.ALWAYS_ALLOW;
                case "Off" -> LauncherSettings.CrashIsolationMode.OFF;
                default -> LauncherSettings.CrashIsolationMode.ASK;
            });
        });
        Label crashIsolationHelp = new Label(
                "Ask shows an approval notification before any mod is isolated. Dismissing it leaves the instance unchanged. "
                        + "Isolation only disables Vanta-managed mod files; it does not delete them."
        );
        crashIsolationHelp.getStyleClass().add("settings-card-description");
        crashIsolationHelp.setWrapText(true);

        CheckBox notifications = new CheckBox("Show launcher notifications");
        notifications.setSelected(LauncherSettings.isNotificationsEnabled());
        notifications.getStyleClass().add("settings-checkbox");
        notifications.setOnAction(e -> LauncherSettings.setNotificationsEnabled(notifications.isSelected()));
        Label notificationDurationLabel = new Label();
        notificationDurationLabel.getStyleClass().add("instance-setting-value");
        Slider notificationDuration = new Slider(1, 10, LauncherSettings.getNotificationDurationSeconds());
        notificationDuration.setMajorTickUnit(1);
        notificationDuration.setMinorTickCount(0);
        notificationDuration.setSnapToTicks(true);
        notificationDuration.setShowTickLabels(true);
        notificationDuration.setShowTickMarks(true);
        notificationDuration.setMaxWidth(Double.MAX_VALUE);
        Runnable updateNotificationDuration = () -> notificationDurationLabel.setText(
                (int) Math.round(notificationDuration.getValue()) + " seconds"
        );
        notificationDuration.valueProperty().addListener((o, oldValue, newValue) -> updateNotificationDuration.run());
        updateNotificationDuration.run();
        Button saveNotificationDuration = new Button("SAVE NOTIFICATION DURATION");
        saveNotificationDuration.getStyleClass().add("secondary-button");
        saveNotificationDuration.setOnAction(e -> {
            LauncherSettings.setNotificationDurationSeconds((int) Math.round(notificationDuration.getValue()));
            NotificationManager manager = NotificationManager.getGlobal();
            if (manager != null) manager.success("Notification timing saved", "Success notifications will stay visible for " +
                    LauncherSettings.getNotificationDurationSeconds() + " seconds.");
        });

        CheckBox remember = new CheckBox("Remember the last Settings section");
        remember.setSelected(LauncherSettings.isRememberLastSettingsPageEnabled());
        remember.getStyleClass().add("settings-checkbox");
        remember.setOnAction(e -> LauncherSettings.setRememberLastSettingsPageEnabled(remember.isSelected()));
        CheckBox stateScan = new CheckBox("Scan State automatically when opened");
        stateScan.setSelected(LauncherSettings.isStateScanOnOpenEnabled());
        stateScan.getStyleClass().add("settings-checkbox");
        stateScan.setOnAction(e -> LauncherSettings.setStateScanOnOpenEnabled(stateScan.isSelected()));
        workspace.getChildren().addAll(
                playtime, compact, modrinthDownloads, autoRepairOnLaunch,
                crashIsolationLabel, crashIsolationMode, crashIsolationHelp, notifications,
                new Label("Success notification duration"), notificationDurationLabel,
                notificationDuration, saveNotificationDuration, remember, stateScan
        );

        VBox rollback = card(
                "Vanta version rollback",
                "Install an older published Vanta release. This rolls back the launcher itself, not Minecraft instances."
        );

        ComboBox<UpdateInfo> versions = new ComboBox<>();
        versions.setPromptText("Select a Vanta version");
        versions.setMaxWidth(Double.MAX_VALUE);
        versions.setConverter(new StringConverter<>() {
            @Override
            public String toString(UpdateInfo info) {
                return info == null ? "" : info.getLatestVersion().replaceFirst("^[vV]", "");
            }

            @Override
            public UpdateInfo fromString(String string) {
                return null;
            }
        });

        Button rollbackButton = new Button("ROLL BACK VANTA");
        rollbackButton.getStyleClass().add("secondary-button");
        rollbackButton.setDisable(true);
        versions.valueProperty().addListener((obs, oldValue, newValue) ->
                rollbackButton.setDisable(newValue == null)
        );

        rollbackButton.setOnAction(event -> {
            UpdateInfo selected = versions.getValue();
            if (selected == null) {
                return;
            }

            Alert confirm = new Alert(
                    Alert.AlertType.CONFIRMATION,
                    "Vanta will be replaced with version "
                            + selected.getLatestVersion().replaceFirst("^[vV]", "")
                            + " and restarted. Continue?",
                    ButtonType.CANCEL,
                    ButtonType.OK
            );
            confirm.setTitle("Roll Back Vanta");
            confirm.setHeaderText("Roll back launcher version");

            if (confirm.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
                onVantaUpdate.accept(selected);
            }
        });

        rollback.getChildren().addAll(
                versions,
                rollbackButton
        );

        content.getChildren().addAll(
                languagePreferences,
                behavior,
                workspace,
                dataCard,
                runtimeCard,
                rollback
        );

        loadRollbackVersions(versions, rollbackButton);
    }


    private void exportSettingsBackup() {
        Path settingsFile = MinecraftLocator.getVantaDirectory().resolve("settings.properties");
        if (!Files.isRegularFile(settingsFile)) {
            NotificationManager manager = NotificationManager.getGlobal();
            if (manager != null) manager.error("Export failed", "The settings file does not exist yet.");
            return;
        }

        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export Vanta settings");
        chooser.setInitialFileName("vanta-settings.properties");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Vanta settings (*.properties)", "*.properties"));
        File selected = chooser.showSaveDialog(getScene() == null ? null : getScene().getWindow());
        if (selected == null) return;

        Path target = selected.toPath();
        if (!target.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".properties")) {
            target = target.resolveSibling(target.getFileName() + ".properties");
        }

        try {
            Files.copy(settingsFile, target, StandardCopyOption.REPLACE_EXISTING);
            NotificationManager manager = NotificationManager.getGlobal();
            if (manager != null) manager.success("Settings exported", "Backup saved to " + target);
        } catch (IOException ex) {
            NotificationManager manager = NotificationManager.getGlobal();
            if (manager != null) manager.error("Export failed", ex.getMessage() == null ? "Could not write the backup." : ex.getMessage());
        }
    }

    private void importSettingsBackup() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Import Vanta settings");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Vanta settings (*.properties)", "*.properties"));
        File selected = chooser.showOpenDialog(getScene() == null ? null : getScene().getWindow());
        if (selected == null) return;

        Properties parsed = new Properties();
        try (var reader = Files.newBufferedReader(selected.toPath())) {
            parsed.load(reader);
        } catch (IOException | IllegalArgumentException ex) {
            NotificationManager manager = NotificationManager.getGlobal();
            if (manager != null) manager.error("Import failed", "The selected file is not a valid settings backup.");
            return;
        }

        Alert confirm = new Alert(
                Alert.AlertType.CONFIRMATION,
                "Import these settings and replace the current Vanta settings file? Export a backup first if you want to preserve the current configuration.",
                ButtonType.CANCEL,
                ButtonType.OK
        );
        confirm.setTitle("Import Vanta settings");
        confirm.setHeaderText("Replace current launcher settings");
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;

        if (!LauncherSettings.replaceSettings(parsed)) {
            NotificationManager manager = NotificationManager.getGlobal();
            if (manager != null) manager.error("Import failed", "Could not safely replace the settings file.");
            return;
        }
        NotificationManager manager = NotificationManager.getGlobal();
        if (manager != null) manager.success("Settings imported", "Restart Vanta to apply every imported option consistently.");
    }

    private void loadRollbackVersions(
            ComboBox<UpdateInfo> versions,
            Button rollbackButton
    ) {
        versions.setPromptText("Loading available versions...");

        UiExecutor.shared().execute(() -> {
            try {
                UpdateService service = new UpdateService();
                var available = service.getAvailableVersions(loadVersion());

                UiExecutor.shared().dispatchToUi(() -> {
                    versions.getItems().setAll(available);
                    versions.setPromptText(
                            available.isEmpty()
                                    ? "No rollback versions available"
                                    : "Select a Vanta version"
                    );
                });
            } catch (Exception e) {
                UiExecutor.shared().dispatchToUi(() -> {
                    versions.setPromptText("Could not load Vanta versions");
                    rollbackButton.setDisable(true);

                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) {
                        manager.error(
                                "Rollback versions unavailable",
                                "Vanta could not load published launcher releases."
                        );
                    }
                });
            }
        });

    }

    private void buildMinecraftPage() {
        pageHeader(
                "Minecraft",
                "Set defaults used when Vanta creates a new instance. Existing instances keep their own settings."
        );

        VBox defaults = card(
                "New instance defaults",
                "These values are copied into settings.json when a new instance is created."
        );

        Slider ram = new Slider(1024, 16384, LauncherSettings.getDefaultRamMb());
        ram.setBlockIncrement(512);
        ram.setMajorTickUnit(4096);
        ram.setMinorTickCount(7);
        ram.setSnapToTicks(true);
        ram.setShowTickMarks(true);
        ram.setMaxWidth(Double.MAX_VALUE);

        Label ramValue = new Label();
        ramValue.getStyleClass().add("instance-setting-value");
        Runnable updateRam = () ->
                ramValue.setText(((int) Math.round(ram.getValue() / 512.0) * 512) + " MB");
        ram.valueProperty().addListener((o, oldValue, newValue) -> updateRam.run());
        updateRam.run();

        HBox ramPresets = new HBox(6);
        for (int gigabytes : new int[]{2, 4, 6, 8, 10, 12, 14, 16}) {
            // Offering more than this computer can spare just invites a slow or failed launch.
            if (gigabytes * 1024 > dev.itsdropper.vanta.launcher.SystemMemory.recommendedMaxMb()
                    && gigabytes > 2) {
                continue;
            }
            Button preset = new Button(gigabytes + " GB");
            preset.getStyleClass().add("accent-preset");
            preset.setOnAction(event -> ram.setValue(gigabytes * 1024));
            ramPresets.getChildren().add(preset);
        }

        TextField width = new TextField(String.valueOf(LauncherSettings.getDefaultWidth()));
        width.getStyleClass().add("create-field");

        TextField height = new TextField(String.valueOf(LauncherSettings.getDefaultHeight()));
        height.getStyleClass().add("create-field");

        TextField javaPath = new TextField(LauncherSettings.getDefaultJavaPath());
        javaPath.getStyleClass().add("create-field");
        javaPath.setPromptText("Auto-detect compatible Java");

        TextField javaArguments = new TextField(LauncherSettings.getDefaultJavaArguments());
        javaArguments.getStyleClass().add("create-field");
        javaArguments.setPromptText("Optional JVM arguments");

        Button browseJava = new Button("BROWSE");
        browseJava.getStyleClass().add("secondary-button");
        browseJava.setOnAction(event -> {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Select default Java executable");
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(
                    Platform.operatingSystem() == Platform.OperatingSystem.WINDOWS
                            ? "Java executable (java.exe)" : "Java executable",
                    Platform.javaExecutableName()
            ));
            File selected = chooser.showOpenDialog(getScene() == null ? null : getScene().getWindow());
            if (selected != null) javaPath.setText(selected.getAbsolutePath());
        });

        Label javaValidationStatus = new Label("Validate a Java executable before saving it as the default.");
        javaValidationStatus.getStyleClass().add("settings-card-description");
        javaValidationStatus.setWrapText(true);
        Button validateJava = new Button("TEST JAVA");
        validateJava.getStyleClass().add("secondary-button");
        validateJava.setTooltip(new javafx.scene.control.Tooltip(
                "Runs the selected Java executable with -version and checks that it starts successfully."
        ));
        validateJava.setOnAction(event -> {
            String configured = javaPath.getText() == null ? "" : javaPath.getText().trim();
            Path executable;
            if (configured.isBlank()) {
                executable = Path.of(System.getProperty("java.home"), "bin",
                        Platform.javaExecutableName());
            } else {
                executable = Path.of(configured);
            }
            if (!Files.isRegularFile(executable)) {
                javaValidationStatus.setText("Java executable not found: " + executable);
                return;
            }

            validateJava.setDisable(true);
            javaValidationStatus.setText("Starting Java version check…");
            UiExecutor.shared().execute(() -> {
                String result;
                boolean success = false;
                Process process = null;
                try {
                    process = new ProcessBuilder(executable.toString(), "-version")
                            .redirectErrorStream(true)
                            .start();
            dev.itsdropper.vanta.LauncherProcessLifecycle.registerChildProcess(process);
                    boolean exited = process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS);
                    if (!exited) {
                        process.descendants().forEach(ProcessHandle::destroyForcibly);
                        process.destroyForcibly();
                        process.waitFor(1, java.util.concurrent.TimeUnit.SECONDS);
                        result = "Java did not exit within 10 seconds. Check that the selected executable is valid.";
                    } else {
                        String output;
                        try (var reader = new java.io.BufferedReader(
                                new java.io.InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                            output = reader.lines().limit(8).collect(java.util.stream.Collectors.joining(" "));
                        }
                        success = process.exitValue() == 0;
                        result = (success ? "Java check passed: " : "Java returned an error: ")
                                + (output.isBlank() ? "No version output." : output);
                    }
                } catch (Exception ex) {
                    result = "Java check failed: " +
                            (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage());
                    if (process != null) process.destroyForcibly();
                }
                final String message = result;
                final boolean passed = success;
                UiExecutor.shared().dispatchToUi(() -> {
                    validateJava.setDisable(false);
                    javaValidationStatus.setText(message);
                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) {
                        if (passed) manager.success("Java executable valid", message);
                        else manager.error("Java validation failed", message);
                    }
                });
            });
        });

        HBox javaPathRow = new HBox(8, javaPath, browseJava);
        HBox.setHgrow(javaPath, Priority.ALWAYS);
        HBox javaValidationRow = new HBox(8, validateJava, javaValidationStatus);
        javaValidationRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(javaValidationStatus, Priority.ALWAYS);

        ComboBox<String> jvmPreset = new ComboBox<>();
        jvmPreset.getItems().addAll(
                "Choose JVM preset…",
                "Default (no extra arguments)",
                "G1GC balanced",
                "Low-pause G1GC",
                "Diagnostics (GC logging)"
        );
        jvmPreset.getSelectionModel().selectFirst();
        jvmPreset.setMaxWidth(Double.MAX_VALUE);
        jvmPreset.setOnAction(event -> {
            String selected = jvmPreset.getValue();
            if (selected == null) return;
            switch (selected) {
                case "Default (no extra arguments)" -> javaArguments.clear();
                case "G1GC balanced" -> javaArguments.setText("-XX:+UseG1GC -XX:+UnlockExperimentalVMOptions -XX:G1NewSizePercent=20 -XX:G1ReservePercent=20 -XX:MaxGCPauseMillis=50");
                case "Low-pause G1GC" -> javaArguments.setText("-XX:+UseG1GC -XX:MaxGCPauseMillis=100 -XX:+ParallelRefProcEnabled");
                case "Diagnostics (GC logging)" -> javaArguments.setText("-Xlog:gc*:file=gc.log:time,uptime,level,tags");
                default -> { }
            }
        });

        ComboBox<String> resolutionPreset = new ComboBox<>();
        resolutionPreset.getItems().addAll("Custom resolution", "1280 × 720", "1600 × 900", "1920 × 1080", "2560 × 1440", "3840 × 2160");
        resolutionPreset.getSelectionModel().selectFirst();
        resolutionPreset.setMaxWidth(Double.MAX_VALUE);
        resolutionPreset.setOnAction(event -> {
            String selected = resolutionPreset.getValue();
            if (selected == null || selected.equals("Custom resolution")) return;
            String[] dimensions = selected.split(" × ");
            width.setText(dimensions[0]);
            height.setText(dimensions[1]);
        });

        CheckBox fullscreen = new CheckBox("Start new instances in fullscreen");
        fullscreen.setSelected(LauncherSettings.isDefaultFullscreen());
        fullscreen.getStyleClass().add("settings-checkbox");

        TextField defaultVersion = new TextField(LauncherSettings.getDefaultMinecraftVersion());
        defaultVersion.getStyleClass().add("create-field");
        defaultVersion.setPromptText("Leave blank to use the newest release");

        ComboBox<String> defaultLoader = new ComboBox<>();
        defaultLoader.getItems().addAll("Fabric", "Quilt", "Forge", "NeoForge", "Ornithe", "Legacy Fabric", "Babric", "NilLoader", "LiteLoader", "Rift", "Stein", "Vanilla");
        defaultLoader.getSelectionModel().select(LauncherSettings.getDefaultLoader());
        defaultLoader.setMaxWidth(Double.MAX_VALUE);
        defaultLoader.getStyleClass().add("create-combo");


        Button save = new Button("SAVE MINECRAFT DEFAULTS");
        save.getStyleClass().add("primary-button");
        save.setOnAction(event -> {
            try {
                int ramMb = (int) Math.round(ram.getValue() / 512.0) * 512;
                int w = Integer.parseInt(width.getText().trim());
                int h = Integer.parseInt(height.getText().trim());

                if (w < 640 || h < 480) {
                    throw new NumberFormatException();
                }

                LauncherSettings.setDefaultRamMb(ramMb);
                LauncherSettings.setDefaultWidth(w);
                LauncherSettings.setDefaultHeight(h);
                LauncherSettings.setDefaultFullscreen(fullscreen.isSelected());
                LauncherSettings.setDefaultMinecraftVersion(defaultVersion.getText());
                LauncherSettings.setDefaultLoader(defaultLoader.getValue());
                LauncherSettings.setDefaultJavaPath(javaPath.getText());
                LauncherSettings.setDefaultJavaArguments(javaArguments.getText());

                NotificationManager manager = NotificationManager.getGlobal();
                if (manager != null) {
                    manager.success(
                            "Minecraft defaults saved",
                            "New instances will use the updated defaults."
                    );
                }
            } catch (NumberFormatException ignored) {
                width.setText(String.valueOf(LauncherSettings.getDefaultWidth()));
                height.setText(String.valueOf(LauncherSettings.getDefaultHeight()));

                NotificationManager manager = NotificationManager.getGlobal();
                if (manager != null) {
                    manager.error(
                            "Invalid resolution",
                            "Use a resolution of at least 640×480."
                    );
                }
            }
        });

        defaults.getChildren().addAll(
                new Label("Memory"),
                ramValue,
                ram,
                createInput("Resolution width", width),
                createInput("Resolution height", height),
                createInput("Resolution preset", resolutionPreset),
                createInput("Java executable", javaPathRow),
                javaValidationRow,
                createInput("JVM argument preset", jvmPreset),
                createInput("JVM arguments", javaArguments),
                createInput("Default Minecraft version", defaultVersion),
                createInput("Default mod loader", defaultLoader),
                fullscreen,
                save
        );

        VBox paths = card(
                "Minecraft storage",
                "Shared launcher data is separate from each instance."
        );

        Path instances = MinecraftLocator.getInstancesDirectory();
        Path libraries = MinecraftLocator.getLibrariesDirectory();

        addInfoRow(paths, "Instances", instances.toString());
        addInfoRow(paths, "Libraries", libraries.toString());

        paths.getChildren().addAll(
                actionButton("OPEN INSTANCES", () -> openDirectory(instances)),
                actionButton("OPEN LIBRARIES", () -> openDirectory(libraries))
        );

        content.getChildren().addAll(defaults, paths);
    }

    private void buildDownloadsPage() {
        pageHeader(
                "Downloads",
                "Tune how aggressively Vanta downloads Minecraft assets."
        );

        VBox workers = card(
                "Download workers",
                "More workers can improve throughput on fast connections; fewer workers reduce concurrent network and disk activity."
        );

        Slider slider = new Slider(1, 16, LauncherSettings.getDownloadThreads());
        slider.setMajorTickUnit(1);
        slider.setMinorTickCount(0);
        slider.setSnapToTicks(true);
        slider.setShowTickLabels(true);
        slider.setShowTickMarks(true);
        slider.setMaxWidth(Double.MAX_VALUE);

        Label value = new Label();
        value.getStyleClass().add("instance-setting-value");
        Runnable update = () -> value.setText(
                String.valueOf((int) Math.round(slider.getValue())) + " workers"
        );
        slider.valueProperty().addListener((o, oldValue, newValue) -> update.run());
        update.run();

        HBox presets = new HBox(8);
        for (int workerCount : new int[]{2, 4, 8, 12, 16}) {
            Button preset = new Button(workerCount + "×");
            preset.getStyleClass().add("accent-preset");
            preset.setOnAction(event -> {
                slider.setValue(workerCount);
                update.run();
            });
            presets.getChildren().add(preset);
        }

        Button save = new Button("SAVE DOWNLOAD SETTINGS");
        save.getStyleClass().add("primary-button");
        save.setOnAction(event -> {
            LauncherSettings.setDownloadThreads((int) Math.round(slider.getValue()));
            NotificationManager manager = NotificationManager.getGlobal();
            if (manager != null) {
                manager.success(
                        "Download settings saved",
                        "Vanta will use " + (int) Math.round(slider.getValue()) + " download workers."
                );
            }
        });

        Label presetLabel = new Label("Quick presets");
        presetLabel.getStyleClass().add("settings-card-description");
        workers.getChildren().addAll(value, slider, presetLabel, presets, save);

        VBox layout = card(
                "Storage",
                "These locations are managed by Vanta and can be opened directly."
        );

        addInfoRow(layout, "Instances", MinecraftLocator.getInstancesDirectory().toString());
        addInfoRow(layout, "Libraries", MinecraftLocator.getLibrariesDirectory().toString());
        addInfoRow(layout, "Launcher data", MinecraftLocator.getVantaDirectory().toString());

        layout.getChildren().add(
                new Label(
                        "Vanta verifies downloaded Minecraft assets with SHA-1 before installing them."
                )
        );
        layout.getChildren().get(layout.getChildren().size() - 1)
                .getStyleClass().add("settings-card-description");

        VBox reliability = card("Download reliability", "Control verification, retries and recovery for network downloads.");
        CheckBox verify = new CheckBox("Verify downloaded files before installation");
        verify.setSelected(LauncherSettings.isVerifyDownloadsEnabled());
        verify.getStyleClass().add("settings-checkbox");
        verify.setOnAction(e -> LauncherSettings.setVerifyDownloadsEnabled(verify.isSelected()));
        Slider retries = new Slider(1, 8, LauncherSettings.getDownloadRetries());
        retries.setMajorTickUnit(1); retries.setMinorTickCount(0); retries.setSnapToTicks(true); retries.setShowTickLabels(true); retries.setShowTickMarks(true); retries.setMaxWidth(Double.MAX_VALUE);
        Label retryValue = new Label(LauncherSettings.getDownloadRetries() + " retries"); retryValue.getStyleClass().add("instance-setting-value");
        retries.valueProperty().addListener((o,a,b) -> retryValue.setText((int)Math.round(b.doubleValue()) + " retries"));
        Button saveReliability = new Button("SAVE DOWNLOAD RELIABILITY"); saveReliability.getStyleClass().add("primary-button");
        saveReliability.setOnAction(e -> {
            LauncherSettings.setDownloadRetries((int)Math.round(retries.getValue()));
            NotificationManager manager = NotificationManager.getGlobal();
            if (manager != null) manager.success("Download settings saved", "Retry policy updated.");
        });

        VBox acceleration = card("Download acceleration", "These options affect future downloads. They never bypass checksum verification when a checksum is available.");
        CheckBox parallel = new CheckBox("Download independent files concurrently");
        parallel.setSelected(LauncherSettings.isParallelDownloadsEnabled());
        parallel.getStyleClass().add("settings-checkbox");
        parallel.setOnAction(e -> LauncherSettings.setParallelDownloadsEnabled(parallel.isSelected()));
        CheckBox reuse = new CheckBox("Prefer HTTP/2 multiplexing");
        reuse.setSelected(LauncherSettings.isHttp2Enabled());
        reuse.getStyleClass().add("settings-checkbox");
        reuse.setTooltip(new javafx.scene.control.Tooltip("Prefer HTTP/2 multiplexing when the server supports it. HTTP/1.1 remains available as a compatibility fallback."));
        reuse.setOnAction(e -> LauncherSettings.setHttp2Enabled(reuse.isSelected()));
        CheckBox cache = new CheckBox("Cache verified files for reuse across instances");
        cache.setSelected(LauncherSettings.isDownloadCacheEnabled());
        cache.getStyleClass().add("settings-checkbox");
        cache.setOnAction(e -> LauncherSettings.setDownloadCacheEnabled(cache.isSelected()));
        CheckBox adaptive = new CheckBox("Adapt download concurrency to available CPU capacity");
        adaptive.setSelected(LauncherSettings.isAdaptiveDownloadsEnabled());
        adaptive.getStyleClass().add("settings-checkbox");
        adaptive.setOnAction(e -> LauncherSettings.setAdaptiveDownloadsEnabled(adaptive.isSelected()));
        CheckBox resume = new CheckBox("Resume interrupted downloads when supported");
        resume.setSelected(LauncherSettings.isResumableDownloadsEnabled());
        resume.getStyleClass().add("settings-checkbox");
        resume.setOnAction(e -> LauncherSettings.setResumableDownloadsEnabled(resume.isSelected()));
        CheckBox segmented = new CheckBox("Use parallel segments for large files (experimental)");
        segmented.setSelected(LauncherSettings.isSegmentedDownloadsEnabled());
        segmented.getStyleClass().add("settings-checkbox");
        segmented.setTooltip(new javafx.scene.control.Tooltip("Only works when a server supports byte-range requests. Some hosts throttle parallel ranges, so leave this off if downloads become less reliable."));
        segmented.setOnAction(e -> LauncherSettings.setSegmentedDownloadsEnabled(segmented.isSelected()));
        acceleration.getChildren().addAll(parallel, reuse, cache, adaptive, resume, segmented);

        content.getChildren().addAll(workers, reliability, acceleration, layout);
    }

    private void buildStoragePage() {
        pageHeader(
                "Storage & Cache",
                "Inspect Vanta's local download cache and reclaim space without touching Minecraft instances or personal files."
        );

        Path vantaDirectory = MinecraftLocator.getVantaDirectory();
        Path cacheDirectory = vantaDirectory.resolve("download-cache");

        VBox overview = card(
                "Verified download cache",
                "Vanta can reuse checksum-verified files to avoid downloading the same Minecraft libraries again. Clearing this cache does not remove installed instances; files can be downloaded again when needed."
        );

        addInfoRow(overview, "Cache location", cacheDirectory.toString());
        addInfoRow(overview, "Vanta data location", vantaDirectory.toString());

        Label cacheSize = new Label("Calculating cache size…");
        cacheSize.getStyleClass().add("instance-setting-value");
        Label cacheStatus = new Label("Cache contents are inspected locally. No files are uploaded.");
        cacheStatus.getStyleClass().add("settings-card-description");
        cacheStatus.setWrapText(true);

        Button refresh = new Button("REFRESH SIZE");
        refresh.getStyleClass().add("secondary-button");
        refresh.setOnAction(e -> refreshDownloadCacheSize(cacheDirectory, cacheSize, cacheStatus, refresh));

        Button open = actionButton("OPEN CACHE FOLDER", () -> {
            try {
                Files.createDirectories(cacheDirectory);
                openDirectory(cacheDirectory);
            } catch (IOException ex) {
                NotificationManager manager = NotificationManager.getGlobal();
                if (manager != null) manager.error("Could not open cache", ex.getMessage() == null
                        ? "Vanta could not open the download cache folder." : ex.getMessage());
            }
        });

        Button clear = new Button("CLEAR DOWNLOAD CACHE");
        clear.getStyleClass().add("danger-button");
        clear.setTooltip(new javafx.scene.control.Tooltip(
                "Delete only Vanta's verified download cache. Installed Minecraft files and instances are not affected."
        ));
        clear.setOnAction(e -> {
            Alert confirm = new Alert(
                    Alert.AlertType.CONFIRMATION,
                    "Delete Vanta's verified download cache? Installed instances and Minecraft files will remain untouched. Cached files can be downloaded again later.",
                    ButtonType.CANCEL,
                    ButtonType.OK
            );
            confirm.setTitle("Clear Download Cache");
            confirm.setHeaderText("Free space used by cached downloads");
            if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;

            clear.setDisable(true);
            refresh.setDisable(true);
            cacheStatus.setText("Clearing cached downloads…");
            UiExecutor.shared().execute(() -> {
                Exception failure = null;
                try {
                    if (Files.exists(cacheDirectory)) {
                        try (var walk = Files.walk(cacheDirectory)) {
                            for (Path item : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                                Files.deleteIfExists(item);
                            }
                        }
                    }
                } catch (Exception ex) {
                    failure = ex;
                }
                Exception result = failure;
                UiExecutor.shared().dispatchToUi(() -> {
                    clear.setDisable(false);
                    refresh.setDisable(false);
                    if (result == null) {
                        cacheStatus.setText("Download cache cleared. Vanta will recreate it when needed.");
                        cacheSize.setText("0 bytes");
                        NotificationManager manager = NotificationManager.getGlobal();
                        if (manager != null) manager.success("Cache cleared", "Verified download cache removed. Installed instances were not changed.");
                    } else {
                        cacheStatus.setText("Could not completely clear the cache: " +
                                (result.getMessage() == null ? result.getClass().getSimpleName() : result.getMessage()));
                        NotificationManager manager = NotificationManager.getGlobal();
                        if (manager != null) manager.error("Cache cleanup incomplete", "Some cached files could not be removed.");
                        refreshDownloadCacheSize(cacheDirectory, cacheSize, cacheStatus, refresh);
                    }
                });
            });
        });

        HBox actions = new HBox(8, refresh, open, clear);
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.setSpacing(8);
        overview.getChildren().addAll(cacheSize, actions, cacheStatus);

        VBox duplicates = buildDuplicatesCard();

        VBox downloadPolicy = card(
                "Download behavior",
                "These options affect future downloads. Existing verified cache entries remain local until you clear them."
        );
        CheckBox cacheEnabled = new CheckBox("Reuse checksum-verified downloads");
        cacheEnabled.setSelected(LauncherSettings.isDownloadCacheEnabled());
        cacheEnabled.getStyleClass().add("settings-checkbox");
        cacheEnabled.setTooltip(new javafx.scene.control.Tooltip(
                "Reuse files only when their SHA-1 matches the expected checksum."
        ));
        cacheEnabled.setOnAction(e -> {
            LauncherSettings.setDownloadCacheEnabled(cacheEnabled.isSelected());
            cacheStatus.setText(cacheEnabled.isSelected()
                    ? "Verified cache reuse enabled for future downloads."
                    : "Cache reuse disabled. Existing cached files are retained until you clear them.");
        });
        downloadPolicy.getChildren().add(cacheEnabled);

        Path recoveryDirectory = vantaDirectory.resolve("recovery-points");
        VBox recoveryPolicy = card(
                "Instance recovery retention",
                "Recovery points protect mods, configs, resource packs, shader packs, and imported loader profiles before repair, version updates, or restore operations. Worlds and screenshots are not included."
        );
        addInfoRow(recoveryPolicy, "Recovery-point location", recoveryDirectory.toString());

        ComboBox<Integer> recoveryRetention = new ComboBox<>();
        recoveryRetention.getItems().setAll(1, 3, 5, 10, 20, 50);
        recoveryRetention.setValue(LauncherSettings.getRecoveryPointRetention());
        recoveryRetention.setAccessibleText("Recovery points to retain per instance");
        recoveryRetention.setTooltip(new javafx.scene.control.Tooltip(
                "Choose how many recent recovery points Vanta keeps for each instance."
        ));
        recoveryRetention.setMinWidth(120);
        recoveryRetention.setOnAction(event -> {
            Integer selected = recoveryRetention.getValue();
            if (selected == null) return;
            LauncherSettings.setRecoveryPointRetention(selected);
            NotificationManager manager = NotificationManager.getGlobal();
            if (manager != null) {
                manager.success("Recovery retention updated",
                        "Vanta will keep up to " + selected + " recovery points per instance.");
            }
        });
        Label retentionLabel = new Label("Recovery points per instance");
        retentionLabel.getStyleClass().add("settings-card-title");
        Label retentionDescription = new Label(
                "Older points are pruned the next time Vanta creates or restores a recovery point. "
                        + "At least one recovery point is always retained."
        );
        retentionDescription.getStyleClass().add("settings-card-description");
        retentionDescription.setWrapText(true);
        HBox retentionRow = new HBox(12, retentionLabel, recoveryRetention);
        retentionRow.setAlignment(Pos.CENTER_LEFT);
        recoveryPolicy.getChildren().addAll(retentionRow, retentionDescription);

        Path automaticBackupDirectory = vantaDirectory.resolve("automatic-backups");
        VBox guardianPolicy = card(
                "Automatic full-instance backups",
                "Create verified ZIP snapshots of each instance, including worlds and user configuration. Vanta skips instances it currently knows are running. Minecraft launched outside Vanta is not detected, so close external game processes before relying on an automatic snapshot."
        );
        addInfoRow(guardianPolicy, "Automatic backup location", automaticBackupDirectory.toString());

        CheckBox automaticBackups = new CheckBox("Enable automatic full-instance backups");
        automaticBackups.setSelected(LauncherSettings.isAutomaticBackupsEnabled());
        automaticBackups.getStyleClass().add("settings-checkbox");
        automaticBackups.setTooltip(new javafx.scene.control.Tooltip(
                "When enabled, Vanta checks periodically and creates a full backup when an instance is due."
        ));

        ComboBox<Integer> backupInterval = new ComboBox<>();
        backupInterval.getItems().setAll(6, 12, 24, 48, 72, 168);
        backupInterval.setValue(LauncherSettings.getAutomaticBackupIntervalHours());
        backupInterval.setAccessibleText("Automatic backup interval in hours");
        backupInterval.setMinWidth(120);
        backupInterval.disableProperty().bind(automaticBackups.selectedProperty().not());
        backupInterval.setOnAction(event -> {
            Integer selected = backupInterval.getValue();
            if (selected != null) LauncherSettings.setAutomaticBackupIntervalHours(selected);
        });

        ComboBox<Integer> backupRetention = new ComboBox<>();
        backupRetention.getItems().setAll(1, 2, 3, 5, 10, 20);
        backupRetention.setValue(LauncherSettings.getAutomaticBackupRetention());
        backupRetention.setAccessibleText("Automatic full-instance backups to retain");
        backupRetention.setMinWidth(120);
        backupRetention.disableProperty().bind(automaticBackups.selectedProperty().not());
        backupRetention.setOnAction(event -> {
            Integer selected = backupRetention.getValue();
            if (selected != null) LauncherSettings.setAutomaticBackupRetention(selected);
        });

        automaticBackups.setOnAction(event -> {
            boolean enabled = automaticBackups.isSelected();
            LauncherSettings.setAutomaticBackupsEnabled(enabled);
            NotificationManager manager = NotificationManager.getGlobal();
            if (enabled && manager != null) {
                manager.success("Automatic backups enabled",
                        "Vanta will create full backups when instances are idle and due.");
            }
        });

        HBox backupControls = new HBox(12,
                new Label("Back up every"), backupInterval, new Label("hours"),
                new Label("Keep per instance"), backupRetention);
        backupControls.setAlignment(Pos.CENTER_LEFT);
        Label guardianDescription = new Label(
                "Defaults to off. Backups run locally while Vanta is open, skip instances Vanta knows are running, "
                        + "and prune older archives only after a new backup has passed integrity verification. "
                        + "Processes launched outside Vanta are not detected."
        );
        guardianDescription.getStyleClass().add("settings-card-description");
        guardianDescription.setWrapText(true);
        Button openAutomaticBackups = new Button("OPEN BACKUP FOLDER");
        openAutomaticBackups.getStyleClass().add("secondary-button");
        openAutomaticBackups.setOnAction(event -> openDirectory(automaticBackupDirectory));
        guardianPolicy.getChildren().addAll(
                automaticBackups, backupControls, guardianDescription, openAutomaticBackups);

        VBox safety = card(
                "Storage safety",
                "Cache cleanup is restricted to the dedicated Vanta download-cache directory. It does not scan or delete files from your Windows profile, game saves, screenshots, mods, or instance folders."
        );
        content.getChildren().addAll(overview, downloadPolicy, recoveryPolicy, guardianPolicy, safety);
        refreshDownloadCacheSize(cacheDirectory, cacheSize, cacheStatus, refresh);
    }

    private void refreshDownloadCacheSize(
            Path cacheDirectory,
            Label sizeLabel,
            Label statusLabel,
            Button refreshButton
    ) {
        refreshButton.setDisable(true);
        statusLabel.setText("Inspecting local cache files…");
        UiExecutor.shared().execute(() -> {
            long total = 0L;
            long files = 0L;
            Exception failure = null;
            try {
                if (Files.exists(cacheDirectory)) {
                    try (var walk = Files.walk(cacheDirectory)) {
                        for (Path path : walk.filter(Files::isRegularFile).toList()) {
                            try {
                                total = Math.addExact(total, Files.size(path));
                                files++;
                            } catch (ArithmeticException ignored) {
                                total = Long.MAX_VALUE;
                            }
                        }
                    }
                }
            } catch (Exception ex) {
                failure = ex;
            }
            final long bytes = total;
            final long count = files;
            final Exception error = failure;
            UiExecutor.shared().dispatchToUi(() -> {
                refreshButton.setDisable(false);
                if (error != null) {
                    sizeLabel.setText("Size unavailable");
                    statusLabel.setText("Could not inspect the cache: " +
                            (error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()));
                    return;
                }
                sizeLabel.setText(formatStorageSize(bytes) + " across " + count + " file" + (count == 1 ? "" : "s"));
                statusLabel.setText(count == 0
                        ? "The download cache is empty."
                        : "Cache contents were measured locally. No file contents were uploaded or modified.");
            });
        });
    }

    private static String formatStorageSize(long bytes) {
        if (bytes < 1024) return bytes + " bytes";
        double value = bytes;
        String[] units = {"KB", "MB", "GB", "TB"};
        int unit = -1;
        do {
            value /= 1024.0;
            unit++;
        } while (value >= 1024.0 && unit < units.length - 1);
        return String.format(java.util.Locale.ROOT, "%.2f %s", value, units[unit]);
    }

    private void buildStatePage() {
        pageHeader(
                "State",
                "Configure how Vanta scans, reports and repairs installed environments."
        );

        VBox scanner = card(
                "Scanner performance",
                "Choose how many background workers Vanta can use during State scans. More workers can improve I/O-heavy scans."
        );

        Slider scanWorkers = new Slider(1, 32, LauncherSettings.getStateScanWorkers());
        scanWorkers.setMajorTickUnit(4);
        scanWorkers.setMinorTickCount(3);
        scanWorkers.setSnapToTicks(true);
        scanWorkers.setShowTickLabels(true);
        scanWorkers.setShowTickMarks(true);
        scanWorkers.setMaxWidth(Double.MAX_VALUE);

        Label scanWorkerValue = new Label();
        scanWorkerValue.getStyleClass().add("instance-setting-value");

        Runnable updateValue = () ->
                scanWorkerValue.setText((int) Math.round(scanWorkers.getValue()) + " scan workers");
        scanWorkers.valueProperty().addListener((o, oldValue, newValue) -> updateValue.run());
        updateValue.run();

        HBox presets = new HBox(8);
        for (int workerCount : new int[]{2, 4, 8, 12, 16, 24}) {
            Button preset = new Button(workerCount + "×");
            preset.getStyleClass().add("accent-preset");
            preset.setOnAction(event -> scanWorkers.setValue(workerCount));
            presets.getChildren().add(preset);
        }

        Button save = new Button("SAVE SCAN WORKERS");
        save.getStyleClass().add("primary-button");
        save.setOnAction(event -> {
            int workers = (int) Math.round(scanWorkers.getValue());
            LauncherSettings.setStateScanWorkers(workers);
            NotificationManager manager = NotificationManager.getGlobal();
            if (manager != null) {
                manager.success("State scanner settings saved",
                        "Vanta will use " + workers + " workers on the next State scan.");
            }
        });

        scanner.getChildren().addAll(
                scanWorkerValue,
                scanWorkers,
                new Label("Quick presets"),
                presets,
                save
        );

        VBox repair = card(
                "Repair previews",
                "Repairs are always explicit. State Center shows the affected environment and asks for confirmation before changing managed files."
        );

        Label manual = new Label(
                "Automatic repair during background scans is disabled. Review launch diagnostics first; each repair preview explains the files affected and the recovery point created before writes."
        );
        manual.getStyleClass().add("settings-card-description");
        manual.setWrapText(true);

        repair.getChildren().add(manual);
        content.getChildren().addAll(scanner, repair);
    }

    private void buildDiagnosticsPage() {
        pageHeader(
                "Repair & Diagnostics",
                "Inspect launcher state and control how destructive actions behave."
        );

        VBox health = card(
                "Environment",
                "Basic local state available without modifying an instance."
        );

        int instanceCount = 0;
        try {
            instanceCount = InstanceManager.discoverInstances().size();
        } catch (Throwable ignored) {
        }

        addInfoRow(health, "Discovered instances", String.valueOf(instanceCount));
        addInfoRow(health, "Vanta directory", MinecraftLocator.getVantaDirectory().toString());

        CheckBox confirmations = new CheckBox("Confirm mod removals");
        confirmations.setSelected(LauncherSettings.isConfirmRemovalsEnabled());
        confirmations.getStyleClass().add("settings-checkbox");
        confirmations.setOnAction(event ->
                LauncherSettings.setConfirmRemovalsEnabled(confirmations.isSelected())
        );

        CheckBox instanceDeletion = new CheckBox("Confirm instance deletion");
        instanceDeletion.setSelected(LauncherSettings.isConfirmInstanceDeletionEnabled());
        instanceDeletion.getStyleClass().add("settings-checkbox");
        instanceDeletion.setOnAction(e -> LauncherSettings.setConfirmInstanceDeletionEnabled(instanceDeletion.isSelected()));

        health.getChildren().addAll(
                confirmations,
                instanceDeletion,
                actionButton(
                        "OPEN DATA FOLDER",
                        () -> openDirectory(MinecraftLocator.getVantaDirectory())
                )
        );

        VBox telemetry = card(
                "Optional telemetry",
                "Usage statistics and crash diagnostics are separate opt-ins. Crash diagnostics can include a redacted exception message, stack trace and short error excerpt from a new Minecraft crash report. Common credentials, identifiers, IP addresses and local paths are filtered, but automated redaction is not perfect."
        );

        CheckBox usageTelemetry = new CheckBox("Send anonymous usage statistics");
        usageTelemetry.setSelected(LauncherSettings.isUsageTelemetryEnabled());
        usageTelemetry.getStyleClass().add("settings-checkbox");

        CheckBox crashTelemetry = new CheckBox("Send crash diagnostics");
        crashTelemetry.setSelected(LauncherSettings.isCrashTelemetryEnabled());
        crashTelemetry.getStyleClass().add("settings-checkbox");

        String initialTelemetryStatus;
        if (usageTelemetry.isSelected() && crashTelemetry.isSelected()) {
            initialTelemetryStatus = "Usage statistics and crash reporting are enabled.";
        } else if (usageTelemetry.isSelected()) {
            initialTelemetryStatus = "Usage statistics are enabled. Crash reporting remains disabled.";
        } else if (crashTelemetry.isSelected()) {
            initialTelemetryStatus = "Crash reporting is enabled. Usage statistics remain disabled.";
        } else {
            initialTelemetryStatus = "Telemetry is disabled unless you explicitly enable a category.";
        }
        Label telemetryStatus = new Label(initialTelemetryStatus);
        telemetryStatus.getStyleClass().add("settings-card-description");
        telemetryStatus.setWrapText(true);

        Button testTelemetry = new Button("TEST USAGE TELEMETRY DELIVERY");
        testTelemetry.getStyleClass().add("secondary-button");
        testTelemetry.setDisable(!usageTelemetry.isSelected());
        testTelemetry.setTooltip(new javafx.scene.control.Tooltip(
                "Sends one synthetic telemetry_test event. It does not include account or device information."
        ));

        Button testCrashTelemetry = new Button("TEST CRASH REPORT DELIVERY");
        testCrashTelemetry.getStyleClass().add("secondary-button");
        testCrashTelemetry.setDisable(!crashTelemetry.isSelected());
        testCrashTelemetry.setTooltip(new javafx.scene.control.Tooltip(
                "Sends a clearly labelled synthetic crash report through the real crash endpoint. It does not crash Minecraft."
        ));

        usageTelemetry.setOnAction(event -> {
            LauncherSettings.setUsageTelemetryEnabled(usageTelemetry.isSelected());
            testTelemetry.setDisable(!usageTelemetry.isSelected());
            telemetryStatus.setText(usageTelemetry.isSelected()
                    ? "Usage statistics enabled. Vanta will send only allowlisted usage events."
                    : "Usage statistics disabled. No new usage events will be sent.");
        });

        crashTelemetry.setOnAction(event -> {
            LauncherSettings.setCrashTelemetryEnabled(crashTelemetry.isSelected());
            testCrashTelemetry.setDisable(!crashTelemetry.isSelected());
            telemetryStatus.setText(crashTelemetry.isSelected()
                    ? "Crash reporting enabled. Sanitized exception messages and stack traces from new Minecraft crash reports may be sent."
                    : "Crash reporting disabled. No new crash reports will be sent.");
        });

        testTelemetry.setOnAction(event -> {
            if (!LauncherSettings.isUsageTelemetryEnabled()) {
                telemetryStatus.setText("Enable anonymous usage statistics before testing delivery.");
                return;
            }

            testTelemetry.setDisable(true);
            telemetryStatus.setText("Sending a synthetic test event...");
            TelemetryService.testUsageDelivery().whenComplete((statusCode, failure) ->
                    UiExecutor.shared().dispatchToUi(() -> {
                        testTelemetry.setDisable(!LauncherSettings.isUsageTelemetryEnabled());
                        if (failure != null) {
                            telemetryStatus.setText(
                                    "Telemetry test failed: " + failure.getClass().getSimpleName()
                            );
                        } else if (statusCode != null && statusCode == 201) {
                            telemetryStatus.setText(
                                    "Telemetry delivery succeeded (HTTP 201). The test event was accepted by Vanta's telemetry API."
                            );
                        } else {
                            telemetryStatus.setText(
                                    "Telemetry API rejected the test event (HTTP "
                                            + statusCode + "). Check the Worker event allowlist and deployment."
                            );
                        }
                    })
            );
        });

        testCrashTelemetry.setOnAction(event -> {
            if (!LauncherSettings.isCrashTelemetryEnabled()) {
                telemetryStatus.setText("Enable crash reporting before testing delivery.");
                return;
            }

            testCrashTelemetry.setDisable(true);
            telemetryStatus.setText("Sending a synthetic crash-report test. Minecraft will not be crashed...");
            TelemetryService.testCrashDelivery().whenComplete((statusCode, failure) ->
                    UiExecutor.shared().dispatchToUi(() -> {
                        testCrashTelemetry.setDisable(!LauncherSettings.isCrashTelemetryEnabled());
                        if (failure != null) {
                            telemetryStatus.setText(
                                    "Crash-report test failed: " + failure.getClass().getSimpleName()
                            );
                        } else if (statusCode != null && statusCode == 201) {
                            telemetryStatus.setText(
                                    "Crash-report delivery succeeded (HTTP 201). A clearly labelled VantaTelemetryTestException row was stored."
                            );
                        } else {
                            telemetryStatus.setText(
                                    "Crash-report API rejected the test (HTTP " + statusCode
                                            + "). Check the Worker schema, D1 migration and deployment."
                            );
                        }
                    })
            );
        });

        telemetry.getChildren().addAll(
                usageTelemetry,
                crashTelemetry,
                testTelemetry,
                testCrashTelemetry,
                telemetryStatus
        );

        VBox safety = card(
                "What diagnostics change",
                "The launcher does not silently rewrite files from this page. Instance dependency repair remains available from the instance repair flow."
        );

        if (debugAccess) {
            VBox debug = card(
                    "Developer Debug",
                    "Owner-only launcher diagnostics. These controls are hidden from all other Minecraft accounts."
            );

            addInfoRow(debug, "Launcher PID", String.valueOf(ProcessHandle.current().pid()));
            addInfoRow(debug, "Java", System.getProperty("java.version", "Unknown"));
            addInfoRow(debug, "Java VM", System.getProperty("java.vm.name", "Unknown"));
            addInfoRow(debug, "OS", System.getProperty("os.name", "Unknown") + " " + System.getProperty("os.version", ""));
            addInfoRow(debug, "Architecture", System.getProperty("os.arch", "Unknown"));
            addInfoRow(debug, "Processors", String.valueOf(Runtime.getRuntime().availableProcessors()));
            addInfoRow(debug, "JVM max memory", formatBytes(Runtime.getRuntime().maxMemory()));
            addInfoRow(debug, "JVM allocated", formatBytes(Runtime.getRuntime().totalMemory()));
            addInfoRow(debug, "Working directory", System.getProperty("user.dir", "Unknown"));
            Account debugAccount = accountService.getCurrentAccount();
            addInfoRow(debug, "Account UUID", debugAccount == null ? "Not signed in" : debugAccount.getUuid());
            addInfoRow(debug, "Vanta data", MinecraftLocator.getVantaDirectory().toString());
            addInfoRow(debug, "Settings file", MinecraftLocator.getVantaDirectory().resolve("settings.properties").toString());

            HBox debugActions = new HBox(8);
            debugActions.getChildren().addAll(
                    actionButton("OPEN DATA", () -> openDirectory(MinecraftLocator.getVantaDirectory())),
                    actionButton("OPEN SETTINGS", () -> openFile(MinecraftLocator.getVantaDirectory().resolve("settings.properties"))),
                    actionButton("REFRESH", () -> selectSection("Repair & Diagnostics"))
            );

            Button testOnboarding = new Button("TEST ONBOARDING");
            testOnboarding.getStyleClass().add("debug-button");
            testOnboarding.setOnAction(event -> {
                LauncherSettings.resetOnboarding();
                NotificationManager manager = NotificationManager.getGlobal();
                if (manager != null) {
                    manager.success(
                            "Onboarding debug",
                            "Opening the first-run onboarding flow."
                    );
                }
                onDebugOnboarding.run();
            });

            VBox tests = card(
                    "Live launcher tests",
                    "These tests exercise real Vanta dependencies and local paths. They do not modify Minecraft instances."
            );

            Button testModrinth = new Button("TEST MODRINTH API");
            testModrinth.getStyleClass().add("debug-button");
            testModrinth.setOnAction(event -> runDebugTest(
                    "Modrinth API",
                    "https://api.modrinth.com/v2/project/fabric-api"
            ));

            Button testMinecraft = new Button("TEST MINECRAFT API");
            testMinecraft.getStyleClass().add("debug-button");
            testMinecraft.setOnAction(event -> runDebugTest(
                    "Minecraft version API",
                    "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
            ));

            Button testStorage = new Button("TEST STORAGE");
            testStorage.getStyleClass().add("debug-button");
            testStorage.setOnAction(event -> runStorageTest());

            Button testJava = new Button("TEST JAVA RUNTIME");
            testJava.getStyleClass().add("debug-button");
            testJava.setOnAction(event -> runJavaRuntimeTest());

            HBox testButtons = new HBox(8, testModrinth, testMinecraft, testStorage, testJava);
            tests.getChildren().add(testButtons);

            debug.getChildren().addAll(debugActions, testOnboarding, tests);
            content.getChildren().add(debug);
        }

        content.getChildren().addAll(health, telemetry, safety);
    }

    private void runDebugTest(String name, String url) {
        UiExecutor.shared().execute(() -> {
            try {
                HttpClient client = HttpClient.newBuilder()
                        .connectTimeout(java.time.Duration.ofSeconds(8))
                        .build();

                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(java.time.Duration.ofSeconds(12))
                        .GET()
                        .build();

                HttpResponse<Void> response =
                        client.send(request, HttpResponse.BodyHandlers.discarding());

                UiExecutor.shared().dispatchToUi(() -> {
                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) {
                        if (response.statusCode() >= 200 && response.statusCode() < 300) {
                            manager.success(name + " test passed", "HTTP " + response.statusCode());
                        } else {
                            manager.error(name + " test failed", "HTTP " + response.statusCode());
                        }
                    }
                });
            } catch (Throwable ex) {
                UiExecutor.shared().dispatchToUi(() -> {
                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) {
                        manager.error(name + " test failed",
                                ex.getClass().getSimpleName() + ": " +
                                        (ex.getMessage() == null ? "No details." : ex.getMessage()));
                    }
                });
            }
        });
    }

    private void runStorageTest() {
        UiExecutor.shared().execute(() -> {
            Path testFile = MinecraftLocator.getVantaDirectory().resolve(".vanta-debug-test");
            try {
                Files.createDirectories(testFile.getParent());
                byte[] payload = "VANTA_DEBUG_TEST".getBytes(StandardCharsets.UTF_8);
                Files.write(testFile, payload);
                byte[] read = Files.readAllBytes(testFile);
                Files.deleteIfExists(testFile);

                if (!java.util.Arrays.equals(payload, read)) {
                    throw new IOException("Read-back data did not match.");
                }

                UiExecutor.shared().dispatchToUi(() -> {
                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) {
                        manager.success("Storage test passed", "Write, read and delete completed successfully.");
                    }
                });
            } catch (Throwable ex) {
                try {
                    Files.deleteIfExists(testFile);
                } catch (IOException ignored) {
                }

                UiExecutor.shared().dispatchToUi(() -> {
                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) {
                        manager.error("Storage test failed",
                                ex.getClass().getSimpleName() + ": " +
                                        (ex.getMessage() == null ? "No details." : ex.getMessage()));
                    }
                });
            }
        });
    }

    private void runJavaRuntimeTest() {
        UiExecutor.shared().execute(() -> {
            try {
                Path javaBinary = Path.of(
                        System.getProperty("java.home"),
                        "bin",
                        Platform.javaExecutableName()
                );

                if (!Files.isRegularFile(javaBinary)) {
                    throw new IOException("Java executable was not found at " + javaBinary);
                }

                Process process = new ProcessBuilder(
                        javaBinary.toString(),
                        "-version"
                ).redirectErrorStream(true).start();
            dev.itsdropper.vanta.LauncherProcessLifecycle.registerChildProcess(process);

                boolean finished = process.waitFor(8, java.util.concurrent.TimeUnit.SECONDS);
                if (!finished) {
                    process.descendants().forEach(ProcessHandle::destroyForcibly);
                    process.destroyForcibly();
                    process.waitFor(1, java.util.concurrent.TimeUnit.SECONDS);
                    throw new IOException("java -version timed out.");
                }

                if (process.exitValue() != 0) {
                    throw new IOException("java -version exited with code " + process.exitValue());
                }

                UiExecutor.shared().dispatchToUi(() -> {
                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) {
                        manager.success("Java runtime test passed",
                                javaBinary + " executed successfully.");
                    }
                });
            } catch (Throwable ex) {
                UiExecutor.shared().dispatchToUi(() -> {
                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) {
                        manager.error("Java runtime test failed",
                                ex.getClass().getSimpleName() + ": " +
                                        (ex.getMessage() == null ? "No details." : ex.getMessage()));
                    }
                });
            }
        });
    }

    public void refreshDebugAccess() {
        Account account = accountService.getCurrentAccount();
        boolean next = DebugAccess.isOwner(account);

        if (next != debugAccess) {
            debugAccess = next;

            if ("Repair & Diagnostics".equals(currentSection)) {
                selectSection("Repair & Diagnostics");
            }
        }
    }

    private void buildAboutPage() {
        pageHeader(
                "About Vanta",
                "Launcher information and local configuration status."
        );

        VBox about = card(
                "Vanta",
                "Modern launcher UI, isolated instances, Modrinth integration and automatic dependency handling."
        );

        addInfoRow(about, "Version", loadVersion());
        addInfoRow(about, "UI", "JavaFX");
        addInfoRow(about, "Content", "Modrinth");
        addInfoRow(about, "Telemetry", "Not required");

        Label privacy = new Label(
                "Vanta keeps launcher settings local. Minecraft authentication is handled through the existing Microsoft authentication flow."
        );
        privacy.getStyleClass().add("settings-card-description");
        privacy.setWrapText(true);

        about.getChildren().add(privacy);
        content.getChildren().add(about);
    }

    private void pageHeader(String title, String subtitle) {
        if (!"About Vanta".equals(currentSection)) {
            Button reset = new Button("Reset section");
            reset.getStyleClass().add("secondary-button");
            reset.setTooltip(new javafx.scene.control.Tooltip(
                    "Restore the recommended defaults for this section."
            ));
            reset.setOnAction(event -> resetCurrentSection());
            content.getChildren().add(new PageHeader(
                    title,
                    "",
                    "settings-page-title",
                    "settings-page-subtitle",
                    reset
            ));
            return;
        }

        content.getChildren().add(new PageHeader(
                title,
                "",
                "settings-page-title",
                "settings-page-subtitle"
        ));
    }

    private void resetCurrentSection() {
        Alert confirm = new Alert(
                Alert.AlertType.CONFIRMATION,
                "Restore the recommended defaults for " + currentSection
                        + "? Settings shared with other sections may also change.",
                ButtonType.CANCEL,
                ButtonType.OK
        );
        confirm.setTitle("Reset " + currentSection);
        confirm.setHeaderText("Reset this settings section");
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;

        switch (currentSection) {
            case "Appearance" -> {
                ThemeManager.saveThemeName(ThemeManager.DEFAULT_THEME);
                ThemeManager.saveAccent(ThemeManager.DEFAULT_ACCENT);
                ThemeManager.clearCustomColors();
                LauncherSettings.setOverengineeredUiEnabled(false);
                LauncherSettings.setGlassUiEnabled(true);
                LauncherSettings.setGlassStrength(62);
                LauncherSettings.setAmbientSceneEnabled(true);
                accentColor = ThemeManager.loadAccent();
                applyAccent(accentColor);
                onAccentChanged.accept(accentColor);
            }
            case "Discord" -> {
                LauncherSettings.setDiscordPresenceEnabled(false);
                LauncherSettings.setDiscordShowPlaytimeEnabled(true);
                LauncherSettings.setDiscordShowInstanceEnabled(true);
                LauncherSettings.setDiscordShowVersionEnabled(true);
                LauncherSettings.setDiscordShowLoaderEnabled(true);
            }
            case "General" -> {
                LauncherSettings.setStartPage("Home");
                LauncherSettings.setRememberWindowBoundsEnabled(false);
                LauncherSettings.setAnimationsEnabled(true);
                LauncherSettings.setMotionProfile("Balanced");
                LauncherSettings.setUpdateChecksEnabled(true);
                LauncherSettings.setAutoUpdateOnLaunchEnabled(false);
                LauncherSettings.setConfirmRemovalsEnabled(true);
                LauncherSettings.setHideLauncherOnLaunchEnabled(false);
                LauncherSettings.setAutoOpenBrowserEnabled(false);
                LauncherSettings.setShowPlaytimeEnabled(true);
                LauncherSettings.setCompactInstancesEnabled(false);
                LauncherSettings.setShowModrinthDownloadsEnabled(true);
                LauncherSettings.setAutoRepairOnLaunchEnabled(true);
                LauncherSettings.setCrashIsolationMode(LauncherSettings.CrashIsolationMode.ASK);
                LauncherSettings.setNotificationsEnabled(true);
                LauncherSettings.setNotificationDurationSeconds(3);
                LauncherSettings.setRememberLastSettingsPageEnabled(true);
                LauncherSettings.setStateScanOnOpenEnabled(true);
            }
            case "Minecraft" -> {
                LauncherSettings.setDefaultRamMb(4096);
                LauncherSettings.setDefaultWidth(1280);
                LauncherSettings.setDefaultHeight(720);
                LauncherSettings.setDefaultFullscreen(false);
                LauncherSettings.setDefaultMinecraftVersion("");
                LauncherSettings.setDefaultLoader("Fabric");
                LauncherSettings.setDefaultJavaPath("");
                LauncherSettings.setDefaultJavaArguments("");
            }
            case "Downloads" -> {
                LauncherSettings.setDownloadThreads(8);
                LauncherSettings.setDownloadRetries(3);
                LauncherSettings.setVerifyDownloadsEnabled(true);
                LauncherSettings.setParallelDownloadsEnabled(true);
                LauncherSettings.setHttp2Enabled(true);
                LauncherSettings.setDownloadCacheEnabled(true);
                LauncherSettings.setAdaptiveDownloadsEnabled(true);
                LauncherSettings.setResumableDownloadsEnabled(true);
                LauncherSettings.setSegmentedDownloadsEnabled(false);
            }
            case "Storage & Cache" -> LauncherSettings.setDownloadCacheEnabled(true);
            case "State" -> {
                LauncherSettings.setStateScanWorkers(
                        Math.max(2, Math.min(Runtime.getRuntime().availableProcessors(), 8))
                );
                LauncherSettings.setStateAutoRepairEnabled(false);
            }
            case "Repair & Diagnostics" -> {
                LauncherSettings.setConfirmRemovalsEnabled(true);
                LauncherSettings.setConfirmInstanceDeletionEnabled(true);
                LauncherSettings.setUsageTelemetryEnabled(false);
                LauncherSettings.setCrashTelemetryEnabled(false);
            }
            default -> { return; }
        }

        selectSection(currentSection);
        NotificationManager manager = NotificationManager.getGlobal();
        if (manager != null) {
            manager.success(
                    "Settings restored",
                    currentSection + " was restored to its recommended defaults."
            );
        }
    }

    private VBox card(String title, String description) {
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("settings-card-title");

        // Descriptions stay available as help on the title instead of printing a paragraph per section.
        if (description != null && !description.isBlank()) {
            titleLabel.setTooltip(new javafx.scene.control.Tooltip(description));
        }

        VBox card = new dev.itsdropper.vanta.ui.kit.SettingsBand(titleLabel, VantaUI.spacing(3));
        // The class stays so custom theme components that target settings cards still apply.
        card.getStyleClass().add("settings-card");
        return card;
    }

    private void addInfoRow(VBox parent, String label, String value) {
        HBox row = new HBox(VantaUI.spacing(3));
        row.setAlignment(Pos.CENTER_LEFT);

        Label key = new Label(label);
        key.getStyleClass().add("settings-info-label");

        Label valueLabel = new Label(value);
        valueLabel.getStyleClass().add("settings-info-value");
        valueLabel.setWrapText(true);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        row.getChildren().addAll(key, spacer, valueLabel);
        parent.getChildren().add(row);
    }

    private static String sentenceCase(String text) {
        if (text == null || text.length() < 2 || !text.equals(text.toUpperCase(java.util.Locale.ROOT))) {
            return text;
        }
        return text.charAt(0) + text.substring(1).toLowerCase(java.util.Locale.ROOT);
    }

    private Button actionButton(String text, Runnable action) {
        Button button = new Button(sentenceCase(text));
        button.getStyleClass().add("secondary-button");
        button.setOnAction(event -> action.run());
        return button;
    }

    private VBox createInput(String labelText, javafx.scene.Node input) {
        Label label = new Label(labelText);
        label.getStyleClass().add("instance-setting-label");
        return new VBox(6, label, input);
    }

    private void openDirectory(Path directory) {
        try {
            Files.createDirectories(directory);
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(directory.toFile());
            }
        } catch (Exception ignored) {
            NotificationManager manager = NotificationManager.getGlobal();
            if (manager != null) {
                manager.error("Could not open folder", directory.toString());
            }
        }
    }

    private void openFile(Path file) {
        try {
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                Files.createFile(file);
            }

            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(file.toFile());
            }
        } catch (Exception ignored) {
            NotificationManager manager = NotificationManager.getGlobal();
            if (manager != null) {
                manager.error("Could not open file", file.toString());
            }
        }
    }

    /** Finds identical files across instances and the cache and merges them into hard links. */
    private VBox buildDuplicatesCard() {
        VBox card = card(
                "Duplicate files",
                "Identical mods, packs and libraries can be stored once and shared between instances. Worlds, configs and saves are never touched, and each file is checked again before it is merged."
        );
        Label summary = new Label("Scan to see how much space can be freed.");
        summary.getStyleClass().add("settings-card-description");
        summary.setWrapText(true);
        javafx.scene.control.ProgressBar bar = new javafx.scene.control.ProgressBar(0);
        bar.setMaxWidth(Double.MAX_VALUE);
        bar.setVisible(false);
        bar.setManaged(false);

        Button scan = new Button("Scan for duplicates");
        scan.getStyleClass().add("secondary-button");
        Button reclaim = new Button("Free up space");
        reclaim.getStyleClass().add("primary-button");
        reclaim.setDisable(true);
        HBox actions = new HBox(8, scan, reclaim);
        actions.setAlignment(Pos.CENTER_LEFT);

        dev.itsdropper.vanta.launcher.storage.StorageDeduplicationService service =
                new dev.itsdropper.vanta.launcher.storage.StorageDeduplicationService();
        dev.itsdropper.vanta.launcher.storage.StorageDeduplicationService.Report[] found = {null};

        scan.setOnAction(e -> {
            scan.setDisable(true);
            reclaim.setDisable(true);
            bar.setProgress(javafx.scene.control.ProgressIndicator.INDETERMINATE_PROGRESS);
            bar.setVisible(true);
            bar.setManaged(true);
            summary.setText("Looking for identical files…");
            UiExecutor.shared().execute(() -> {
                try {
                    var report = service.scan(
                            dev.itsdropper.vanta.launcher.storage.StorageDeduplicationService.defaultRoots(),
                            (phase, done, total) -> UiExecutor.shared().dispatchToUi(() -> {
                                summary.setText(phase + "…");
                                bar.setProgress(total > 0 ? (double) done / total
                                        : javafx.scene.control.ProgressIndicator.INDETERMINATE_PROGRESS);
                            }),
                            null);
                    UiExecutor.shared().dispatchToUi(() -> {
                        found[0] = report;
                        bar.setVisible(false);
                        bar.setManaged(false);
                        scan.setDisable(false);
                        if (report.groups().isEmpty()) {
                            summary.setText("No duplicates found. Nothing to free up.");
                        } else {
                            summary.setText(formatBytes(report.reclaimableBytes()) + " can be freed from "
                                    + report.duplicateFiles() + " duplicate files.");
                            reclaim.setDisable(false);
                        }
                    });
                } catch (Exception failure) {
                    UiExecutor.shared().dispatchToUi(() -> {
                        bar.setVisible(false);
                        bar.setManaged(false);
                        scan.setDisable(false);
                        summary.setText("The scan could not finish: " + (failure.getMessage() == null
                                ? failure.getClass().getSimpleName() : failure.getMessage()));
                    });
                }
            });
        });

        reclaim.setOnAction(e -> {
            var report = found[0];
            if (report == null) return;
            scan.setDisable(true);
            reclaim.setDisable(true);
            bar.setProgress(0);
            bar.setVisible(true);
            bar.setManaged(true);
            summary.setText("Merging duplicates…");
            UiExecutor.shared().execute(() -> {
                var outcome = service.reclaim(report,
                        (phase, done, total) -> UiExecutor.shared().dispatchToUi(
                                () -> bar.setProgress(total > 0 ? (double) done / total : 0)),
                        null);
                UiExecutor.shared().dispatchToUi(() -> {
                    found[0] = null;
                    bar.setVisible(false);
                    bar.setManaged(false);
                    scan.setDisable(false);
                    summary.setText("Freed " + formatBytes(outcome.reclaimedBytes()) + "."
                            + (outcome.skipped() > 0
                            ? " " + outcome.skipped() + " files were skipped because they changed or are in use."
                            : ""));
                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) {
                        manager.success("Space freed", formatBytes(outcome.reclaimedBytes()) + " reclaimed.");
                    }
                });
            });
        });

        card.getChildren().addAll(summary, bar, actions);
        return card;
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024L * 1024L) {
            return bytes + " B";
        }
        if (bytes < 1024L * 1024L * 1024L) {
            return String.format("%.0f MB", bytes / 1024.0 / 1024.0);
        }
        return String.format("%.1f GB", bytes / 1024.0 / 1024.0 / 1024.0);
    }

    private String loadVersion() {
        Properties properties = new Properties();

        try (InputStream stream = getClass().getResourceAsStream("/version.properties")) {
            if (stream != null) {
                properties.load(stream);
                String version = properties.getProperty("version");
                if (version != null && !version.contains("${")) {
                    return version;
                }
            }
        } catch (IOException ignored) {
        }

        return "1.1.8";
    }

    private void buildPlaceholderPage(String section) {
        pageHeader(section, "This section is ready for Vanta's next settings modules.");
    }

    private void applyAccent(String hex) {
        ThemeManager.apply(this, hex);
    }

    private static String toHex(Color color) {
        return String.format(
                "#%02X%02X%02X",
                Math.round(color.getRed() * 255),
                Math.round(color.getGreen() * 255),
                Math.round(color.getBlue() * 255)
        );
    }

    private static final class StackPaneLike extends javafx.scene.layout.StackPane {
        private StackPaneLike(javafx.scene.Node... nodes) {
            getChildren().addAll(nodes);
        }
    }
}
