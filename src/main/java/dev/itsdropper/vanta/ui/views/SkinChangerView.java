package dev.itsdropper.vanta.ui.views;

import dev.itsdropper.vanta.ui.async.UiExecutor;
import dev.itsdropper.vanta.telemetry.TelemetryService;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.itsdropper.vanta.launcher.MinecraftLocator;
import dev.itsdropper.vanta.launcher.account.Account;
import dev.itsdropper.vanta.launcher.service.AccountService;
import dev.itsdropper.vanta.launcher.service.AccountSkinService;
import dev.itsdropper.vanta.launcher.service.SkinLibraryService;
import dev.itsdropper.vanta.launcher.service.SkinLibraryService.SkinFile;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.CheckBox;
import dev.itsdropper.vanta.ui.components.PageHeader;
import dev.itsdropper.vanta.ui.components.EmptyState;
import dev.itsdropper.vanta.ui.VantaUI;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class SkinChangerView extends VBox implements dev.itsdropper.vanta.ui.LauncherViewLifecycle {

    private static final URI PROFILE_ENDPOINT =
            URI.create("https://api.minecraftservices.com/minecraft/profile");
    private static final URI SKIN_ENDPOINT =
            URI.create("https://api.minecraftservices.com/minecraft/profile/skins");
    private static final long MAX_SKIN_BYTES = 4L * 1024 * 1024;
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    private final AccountService accountService;
    private final Label accountLabel = new Label("Checking account...");
    private final Label fileLabel = new Label("Loading current account skin...");
    private final Label statusLabel = new Label("Loading the skin currently active on your account...");
    private final SkinModel3D modelPreview = new SkinModel3D();
    private final SkinLibraryService skinLibrary =
            new SkinLibraryService(MinecraftLocator.getVantaDirectoryPath().resolve("skins"));
    private final FlowPane accountSkinGrid = new FlowPane(VantaUI.spacing(3), VantaUI.spacing(3));
    private final FlowPane importedSkinGrid = new FlowPane(VantaUI.spacing(3), VantaUI.spacing(3));
    private final Label accountSkinsCount = new Label("0 skins");
    private final Label importedSkinsCount = new Label("0 skins");
    private List<SkinOption> accountSkins = List.of();
    private List<SkinFile> importedSkins = List.of();
    private final VBox previewCard;
    private final Label previewHeading;
    private final ComboBox<String> modelChoice = new ComboBox<>();
    private final ComboBox<CapeOption> capeChoice = new ComboBox<>();
    private final CheckBox hatLayer = new CheckBox("Hat");
    private final CheckBox jacketLayer = new CheckBox("Jacket");
    private final CheckBox sleevesLayer = new CheckBox("Sleeves");
    private final CheckBox trousersLayer = new CheckBox("Trousers");
    private final Button applyCapeButton = new Button("Equip selected cape");
    private final Button hideCapeButton = new Button("Hide cape");
    private final Button chooseButton = new Button("Choose & apply PNG");
    private final Button uploadButton = new Button("Apply skin");

    private Path selectedFile;
    private Image displayedSkin;
    private String currentAccountUuid;
    private int profileRequestGeneration;
    private boolean busy;
    private boolean active;
    private boolean listenerRegistered;
    private boolean accountStateInitialized;
    private final AccountService.AccountListener accountListener = account ->
            UiExecutor.shared().dispatchToUi(() -> {
                if (active) {
                    onAccountChanged(account);
                }
            });

    public SkinChangerView(AccountService accountService) {
        this(accountService, false);
    }

    public SkinChangerView(AccountService accountService, boolean screenshotPreview) {
        this.accountService = accountService;
        getStyleClass().addAll("page", "skin-changer-page", "vanta-consistent-page");
        setFillWidth(true);

        PageHeader header = new PageHeader(
                "Skin changer",
                "Preview your Minecraft skin with independently adjustable 3D outer layers.",
                "accounts-title",
                "accounts-subtitle"
        );
        header.getStyleClass().addAll("accounts-header", "skin-page-header");
        header.paddingProperty().bind(Bindings.createObjectBinding(() -> {
            double horizontal = dev.itsdropper.vanta.ui.ResponsiveLayout.gutter(header.getWidth());
            return new Insets(24, horizontal, 0, horizontal);
        }, header.widthProperty()));

        previewCard = new VBox(VantaUI.spacing(2));
        previewCard.setAlignment(Pos.CENTER);
        previewCard.setPadding(new Insets(VantaUI.spacing(4), VantaUI.spacing(3), VantaUI.spacing(5), VantaUI.spacing(3)));
        previewCard.getStyleClass().addAll("accounts-hero", "skin-preview-panel");
        VantaUI.applySurface(previewCard, VantaUI.SurfaceRole.PANEL);
        modelPreview.setAccessibleText("Interactive 3D preview of the selected Minecraft skin");
        previewCard.setMinWidth(264);
        previewCard.setPrefWidth(300);
        previewCard.setMaxWidth(320);
        previewHeading = new Label("Player preview");
        previewHeading.getStyleClass().add("accounts-card-name");
        VantaUI.styleText(previewHeading, VantaUI.TextRole.SECTION_TITLE);
        Label rotateHint = new Label("Drag to rotate, scroll to zoom");
        rotateHint.getStyleClass().add("accounts-subtitle");
        // A photo stage keeps the preview from reading as an empty box while the model loads.
        dev.itsdropper.vanta.ui.kit.CoverArt stageArt =
                new dev.itsdropper.vanta.ui.kit.CoverArt("skin-stage", "vanilla").rounded(12);
        StackPane stage = new StackPane(stageArt, modelPreview);
        stage.getStyleClass().add("skin-stage");
        stage.setMinHeight(360);
        stage.setPrefHeight(360);
        stageArt.sized(272, 360);
        previewCard.getChildren().addAll(previewHeading, stage, rotateHint, fileLabel);

        VBox controls = new VBox(VantaUI.spacing(3));
        controls.setPadding(new Insets(VantaUI.spacing(6)));
        controls.getStyleClass().addAll("accounts-hero", "skin-controls-panel");
        VantaUI.applySurface(controls, VantaUI.SurfaceRole.PANEL);
        controls.setMinWidth(0);
        controls.setPrefWidth(420);
        controls.setMaxWidth(Double.MAX_VALUE);

        Label accountHeading = new Label("Minecraft account");
        accountHeading.getStyleClass().add("accounts-card-name");
        VantaUI.styleText(accountHeading, VantaUI.TextRole.SECTION_TITLE);
        accountLabel.setWrapText(true);

        Label modelHeading = new Label("Skin model");
        modelHeading.getStyleClass().add("accounts-card-name");
        VantaUI.styleText(modelHeading, VantaUI.TextRole.SECTION_TITLE);
        modelChoice.getItems().setAll("Classic (Steve)", "Slim (Alex)");
        modelChoice.setValue("Classic (Steve)");
        modelChoice.setMaxWidth(Double.MAX_VALUE);
        modelChoice.valueProperty().addListener((observable, oldValue, newValue) -> {
            if (newValue != null) {
                modelPreview.setSkinModel(newValue.startsWith("Slim"));
            }
        });

        Label layersHeading = new Label("3D skin layers");
        layersHeading.getStyleClass().add("accounts-card-name");
        VantaUI.styleText(layersHeading, VantaUI.TextRole.SECTION_TITLE);
        for (CheckBox layerControl : List.of(hatLayer, jacketLayer, sleevesLayer, trousersLayer)) {
            layerControl.setSelected(true);
            layerControl.getStyleClass().add("skin-layer-toggle");
        }
        hatLayer.selectedProperty().addListener((obs, oldValue, visible) ->
                modelPreview.setLayerVisible(SkinModel3D.Layer.HAT, visible));
        jacketLayer.selectedProperty().addListener((obs, oldValue, visible) ->
                modelPreview.setLayerVisible(SkinModel3D.Layer.JACKET, visible));
        sleevesLayer.selectedProperty().addListener((obs, oldValue, visible) ->
                modelPreview.setLayerVisible(SkinModel3D.Layer.SLEEVES, visible));
        trousersLayer.selectedProperty().addListener((obs, oldValue, visible) ->
                modelPreview.setLayerVisible(SkinModel3D.Layer.TROUSERS, visible));
        FlowPane layerControls = new FlowPane(VantaUI.spacing(3), VantaUI.spacing(2),
                hatLayer, jacketLayer, sleevesLayer, trousersLayer);
        layerControls.setAlignment(Pos.CENTER_LEFT);
        updateLayerControls(null);

        Label capeHeading = new Label("Owned capes");
        capeHeading.getStyleClass().add("accounts-card-name");
        VantaUI.styleText(capeHeading, VantaUI.TextRole.SECTION_TITLE);
        capeChoice.setMaxWidth(Double.MAX_VALUE);
        capeChoice.setAccessibleText("Select an owned Minecraft cape");
        capeChoice.setPromptText("Loading account capes...");
        capeChoice.valueProperty().addListener((observable, oldValue, newValue) -> {
            modelPreview.setCape(newValue == null ? null : newValue.texture());
            updateAccountControls(accountService.getCurrentAccount());
        });
        applyCapeButton.getStyleClass().add("accounts-primary-button");
        hideCapeButton.getStyleClass().add("accounts-card-use");
        applyCapeButton.setAccessibleText("Apply the selected cape to the Minecraft profile");
        hideCapeButton.setAccessibleText("Hide the currently applied cape");
        applyCapeButton.setOnAction(event -> applySelectedCape());
        hideCapeButton.setOnAction(event -> hideCape());
        FlowPane capeActions = new FlowPane(VantaUI.spacing(2), VantaUI.spacing(2), applyCapeButton, hideCapeButton);
        capeActions.setAlignment(Pos.CENTER_LEFT);
        capeActions.setMaxWidth(Double.MAX_VALUE);

        Label formatHint = new Label(
                "Choose Classic or Slim first, then select a 64×64 or legacy 64×32 PNG. Selecting a file uploads it to your signed-in Minecraft Java profile immediately."
        );
        formatHint.setWrapText(true);
        formatHint.getStyleClass().add("accounts-subtitle");
        VantaUI.styleText(formatHint, VantaUI.TextRole.MUTED);

        chooseButton.getStyleClass().add("accounts-card-use");
        uploadButton.getStyleClass().add("accounts-primary-button");
        chooseButton.setAccessibleText("Choose a Minecraft skin PNG file");
        uploadButton.setAccessibleText("Upload the selected skin to the signed-in Minecraft profile");
        chooseButton.setOnAction(event -> chooseSkin());
        uploadButton.setOnAction(event -> uploadSkin());

        FlowPane actions = new FlowPane(VantaUI.spacing(2), VantaUI.spacing(2), chooseButton, uploadButton);
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.setMaxWidth(Double.MAX_VALUE);

        statusLabel.setWrapText(true);
        statusLabel.getStyleClass().add("accounts-subtitle");

        controls.getChildren().addAll(
                accountHeading, accountLabel,
                modelHeading, modelChoice,
                layersHeading, layerControls,
                capeHeading, capeChoice, capeActions,
                formatHint, actions, statusLabel
        );
        FlowPane body = new FlowPane(VantaUI.spacing(5), VantaUI.spacing(5), previewCard, controls);
        body.getStyleClass().add("skin-workspace");
        body.setAlignment(Pos.TOP_CENTER);
        body.setMaxWidth(Double.MAX_VALUE);
        body.paddingProperty().bind(Bindings.createObjectBinding(() -> {
            double horizontal = dev.itsdropper.vanta.ui.ResponsiveLayout.gutter(body.getWidth());
            return new Insets(24, horizontal, 32, horizontal);
        }, body.widthProperty()));

        VBox libraryPanel = buildSkinLibraryPanel();
        VBox workspace = new VBox(VantaUI.spacing(5), body, libraryPanel);
        workspace.setFillWidth(true);

        ScrollPane scroll = new ScrollPane(new VBox(header, workspace));
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.getStyleClass().add("accounts-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().add(scroll);

        if (screenshotPreview) {
            prepareScreenshotPreview();
        } else {
            fileLabel.setText("Skin preview loads when this screen is opened.");
            statusLabel.setText("Open this screen to load the skin currently active on your Minecraft account.");
        }
    }

    /** Provides truthful, deterministic UI state without connecting an account. */
    public void prepareScreenshotPreview() {
        accountLabel.setText("Connect a Minecraft Java account from Accounts to load your profile.");
        fileLabel.setText("No skin loaded");
        fileLabel.setWrapText(true);
        fileLabel.setMaxWidth(240);
        statusLabel.setText("Preview only. Account requests and skin uploads are disabled.");
        capeChoice.setPromptText("Sign in to load owned capes");
        modelChoice.setDisable(true);
        capeChoice.setDisable(true);
        hatLayer.setDisable(true);
        jacketLayer.setDisable(true);
        sleevesLayer.setDisable(true);
        trousersLayer.setDisable(true);
        applyCapeButton.setDisable(true);
        hideCapeButton.setDisable(true);
        chooseButton.setDisable(true);
        uploadButton.setDisable(true);
        Label previewMessage = new Label("Connect an account to preview your 3D skin");
        previewMessage.setWrapText(true);
        previewMessage.getStyleClass().add("accounts-subtitle");
        VantaUI.styleText(previewMessage, VantaUI.TextRole.MUTED);
        modelPreview.setVisible(false);
        modelPreview.setManaged(false);
        previewCard.getChildren().add(previewMessage);
    }

    @Override
    public void onShown() {
        active = true;
        if (!listenerRegistered) {
            listenerRegistered = true;
            accountService.addListener(accountListener);
        }
        onAccountChanged(accountService.getCurrentAccount());
    }

    @Override
    public void onHidden() {
        active = false;
        if (listenerRegistered) {
            accountService.removeListener(accountListener);
            listenerRegistered = false;
        }
        profileRequestGeneration++;
        currentAccountUuid = null;
        accountStateInitialized = false;
    }

    private void onAccountChanged(Account account) {
        String nextUuid = account == null ? null : account.getUuid();
        if (!accountStateInitialized
                || (nextUuid == null ? currentAccountUuid != null : !nextUuid.equals(currentAccountUuid))) {
            accountStateInitialized = true;
            currentAccountUuid = nextUuid;
            profileRequestGeneration++;
            selectedFile = null;
            displayedSkin = null;
            accountSkins = List.of();
            refreshImportedSkins();
            renderSkinLibrary();
            updateLayerControls(null);
            modelPreview.setSkin(null, false);
            fileLabel.setText(account == null
                    ? "Connect a Minecraft account to preview its skin."
                    : account.isOffline()
                            ? "Offline profiles do not have a Mojang skin profile."
                            : account.isElyBy()
                                    ? "Ely.by skin textures are supplied by Ely.by and load in-game."
                                    : "Loading current account skin...");
            if (account != null && account.isMicrosoft()) {
                statusLabel.setText("Fetching the skin currently active on your Minecraft profile...");
                loadCurrentSkin(account, profileRequestGeneration);
            } else {
                statusLabel.setText(account != null && account.isElyBy()
                        ? "Ely.by skin textures are handled by Ely.by. The launcher editor currently supports Microsoft profiles only."
                        : account != null && account.isOffline()
                                ? "Skin and cape management requires an authenticated online account."
                                : "Connect a Minecraft Java account from Accounts first.");
            }
        }
        updateAccountControls(account);
    }

    private void updateAccountControls(Account account) {
        if (account == null || !account.isMicrosoft()) {
            accountLabel.setText(account == null
                    ? "No Minecraft account connected. Connect one from Accounts first."
                    : account.isElyBy()
                            ? account.getUsername() + " · Ely.by profile (skin textures are provided by Ely.by)"
                            : account.getUsername() + " · Offline profile (skin and cape services unavailable)");
            uploadButton.setDisable(true);
            applyCapeButton.setDisable(true);
            hideCapeButton.setDisable(true);
            capeChoice.setDisable(true);
            chooseButton.setDisable(true);
            modelChoice.setDisable(true);
        } else {
            accountLabel.setText(account.getUsername() + " (" + account.getUuid() + ")");
            uploadButton.setDisable(busy || selectedFile == null);
            applyCapeButton.setDisable(busy || capeChoice.getValue() == null
                    || capeChoice.getValue().id().isBlank());
            hideCapeButton.setDisable(busy);
            capeChoice.setDisable(busy);
            chooseButton.setDisable(busy);
            modelChoice.setDisable(busy || displayedSkin == null
                    || displayedSkin.getHeight() < 64);
        }
    }

    private void loadCurrentSkin(Account account, int generation) {
        if (!active || account == null || !account.isMicrosoft()) {
            return;
        }
        CompletableFuture.supplyAsync(() -> {
            try {
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(PROFILE_ENDPOINT)
                        .header("Authorization", "Bearer " + account.getAccessToken())
                        .header("Accept", "application/json")
                        .timeout(Duration.ofSeconds(25))
                        .GET()
                        .build();
                HttpResponse<String> response = HTTP.send(
                        request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() != 200) {
                    throw new IOException("Minecraft profile returned HTTP " + response.statusCode());
                }

                JsonObject profile = JsonParser.parseString(response.body()).getAsJsonObject();
                JsonArray skins = profile.has("skins") && profile.get("skins").isJsonArray()
                        ? profile.getAsJsonArray("skins") : new JsonArray();
                JsonObject active = null;
                for (var element : skins) {
                    if (!element.isJsonObject()) continue;
                    JsonObject candidate = element.getAsJsonObject();
                    if (candidate.has("state")
                            && "ACTIVE".equalsIgnoreCase(candidate.get("state").getAsString())) {
                        active = candidate;
                        break;
                    }
                }
                if (active == null && !skins.isEmpty() && skins.get(0).isJsonObject()) {
                    active = skins.get(0).getAsJsonObject();
                }
                if (active == null || !active.has("url") || active.get("url").isJsonNull()) {
                    throw new IOException("Minecraft did not return an active skin for this profile.");
                }

                String skinUrl = active.get("url").getAsString();
                String variant = active.has("variant") && !active.get("variant").isJsonNull()
                        ? active.get("variant").getAsString() : "classic";
                String alias = active.has("alias") && !active.get("alias").isJsonNull()
                        ? active.get("alias").getAsString() : "Active account skin";
                Image image = new Image(skinUrl, false);
                if (image.isError() || image.getPixelReader() == null) {
                    throw new IOException("Minecraft returned a skin URL but its image could not be loaded.");
                }

                List<CapeOption> capes = new ArrayList<>();
                String activeCapeId = "";
                Image activeCapeImage = null;
                JsonArray capeArray = profile.has("capes") && profile.get("capes").isJsonArray()
                        ? profile.getAsJsonArray("capes") : new JsonArray();
                for (var element : capeArray) {
                    if (!element.isJsonObject()) continue;
                    JsonObject capeObject = element.getAsJsonObject();
                    String id = capeObject.has("id") ? capeObject.get("id").getAsString() : "";
                    String capeAlias = capeObject.has("alias") && !capeObject.get("alias").isJsonNull()
                            ? capeObject.get("alias").getAsString() : "Minecraft cape";
                    String capeUrl = capeObject.has("url") && !capeObject.get("url").isJsonNull()
                            ? capeObject.get("url").getAsString() : "";
                    boolean isActive = capeObject.has("state")
                            && "ACTIVE".equalsIgnoreCase(capeObject.get("state").getAsString());
                    Image capeTexture = capeUrl.isBlank() ? null : new Image(capeUrl, false);
                    if (capeTexture != null && (capeTexture.isError() || capeTexture.getPixelReader() == null)) {
                        capeTexture = null;
                    }
                    capes.add(new CapeOption(id, capeAlias, capeUrl, isActive, capeTexture));
                    if (isActive) {
                        activeCapeId = id;
                        activeCapeImage = capeTexture;
                    }
                }
                List<SkinOption> ownedSkins = new ArrayList<>();
                for (var element : skins) {
                    if (!element.isJsonObject()) continue;
                    JsonObject skinObject = element.getAsJsonObject();
                    if (!skinObject.has("url") || skinObject.get("url").isJsonNull()) continue;
                    String ownedUrl = skinObject.get("url").getAsString();
                    if (ownedUrl.isBlank()) continue;
                    String ownedVariant = skinObject.has("variant") && !skinObject.get("variant").isJsonNull()
                            ? skinObject.get("variant").getAsString().toLowerCase(java.util.Locale.ROOT)
                            : "classic";
                    if (!ownedVariant.equals("slim")) ownedVariant = "classic";
                    String skinId = skinObject.has("id") && !skinObject.get("id").isJsonNull()
                            ? skinObject.get("id").getAsString() : ownedUrl;
                    String ownedAlias = skinObject.has("alias") && !skinObject.get("alias").isJsonNull()
                            ? skinObject.get("alias").getAsString()
                            : "Skin " + (ownedSkins.size() + 1);
                    boolean isActive = skinObject.has("state")
                            && "ACTIVE".equalsIgnoreCase(skinObject.get("state").getAsString());
                    Image ownedImage = isActive ? image : new Image(ownedUrl, false);
                    if (ownedImage.isError() || ownedImage.getPixelReader() == null) continue;
                    ownedSkins.add(new SkinOption(skinId, ownedAlias, ownedVariant,
                            ownedUrl, isActive, ownedImage));
                }
                return new SkinProfile(image, variant, alias, null, capes,
                        activeCapeId, activeCapeImage, List.copyOf(ownedSkins));
            } catch (Exception ex) {
                return new SkinProfile(null, "classic", null, message(ex), List.of(), "", null, List.of());
            }
        }).thenAccept(result -> UiExecutor.shared().dispatchToUi(() -> {
            if (!active
                    || generation != profileRequestGeneration
                    || accountService.getCurrentAccount() == null
                    || !account.getUuid().equals(accountService.getCurrentAccount().getUuid())) {
                return;
            }
            if (result.image() == null) {
                fileLabel.setText("Current skin unavailable");
                if (selectedFile == null) {
                    statusLabel.setText("Could not load the active skin: " + result.error());
                }
                return;
            }

            displayedSkin = result.image();
            accountSkins = result.skins();
            renderSkinLibrary();
            updateLayerControls(displayedSkin);
            CapeOption noCape = new CapeOption("", "No cape", "", false, null);
            capeChoice.getItems().setAll(noCape);
            capeChoice.getItems().addAll(result.capes());
            CapeOption selectedCape = result.capes().stream()
                    .filter(CapeOption::active).findFirst().orElse(noCape);
            capeChoice.setValue(selectedCape);
            modelPreview.setCape(result.capeImage());
            boolean slim = result.image().getHeight() >= 64
                    && "slim".equalsIgnoreCase(result.variant());
            modelChoice.setValue(slim ? "Slim (Alex)" : "Classic (Steve)");
            if (selectedFile == null) {
                modelPreview.setSkin(displayedSkin, slim);
                fileLabel.setText(result.alias());
                statusLabel.setText("Showing the skin currently active on this Minecraft account.");
            }
        }));
    }

    private void updateLayerControls(Image image) {
        boolean supported = image != null && image.getHeight() >= 64;
        for (CheckBox control : List.of(hatLayer, jacketLayer, sleevesLayer, trousersLayer)) {
            control.setDisable(!supported);
        }
        modelChoice.setDisable(!supported || busy
                || accountService.getCurrentAccount() == null);
    }

    private void chooseSkin() {
        Account current = accountService.getCurrentAccount();
        if (current == null || !current.isMicrosoft()) {
            statusLabel.setText("Skin uploads require a Microsoft-authenticated Minecraft account.");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Choose Minecraft skin");
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("PNG skin images", "*.png")
        );

        Window owner = getScene() == null ? null : getScene().getWindow();
        java.io.File file = chooser.showOpenDialog(owner);
        if (file == null) return;

        try {
            Path path = file.toPath();
            long size = Files.size(path);
            if (size <= 0 || size > MAX_SKIN_BYTES) {
                throw new IOException("The skin file must be smaller than 4 MiB.");
            }

            Image image;
            try (InputStream input = Files.newInputStream(path)) {
                image = new Image(input);
            }
            if (image.isError() || image.getPixelReader() == null) {
                throw new IOException("The selected file is not a readable PNG image.");
            }

            int width = (int) image.getWidth();
            int height = (int) image.getHeight();
            if (width != 64 || (height != 64 && height != 32)) {
                throw new IOException("Minecraft skins must be 64×64 or 64×32 pixels.");
            }

            if (height == 32) {
                modelChoice.setValue("Classic (Steve)");
            }
            String importedVariant = height == 32 || !modelChoice.getValue().startsWith("Slim")
                    ? "classic" : "slim";
            SkinFile savedSkin = skinLibrary.importSkin(path, importedVariant);
            selectedFile = savedSkin.path();
            refreshImportedSkins();
            renderSkinLibrary();
            displayedSkin = image;
            updateLayerControls(displayedSkin);
            boolean slim = height >= 64 && modelChoice.getValue().startsWith("Slim");
            modelPreview.setSkin(image, slim);
            fileLabel.setText("Selected: " + file.getName());
            statusLabel.setText("Skin loaded into the 3D preview. Applying it to your Minecraft account...");
            uploadButton.setDisable(accountService.getCurrentAccount() == null || busy);
            uploadSkin();
        } catch (Exception ex) {
            statusLabel.setText("Could not use this skin: " + message(ex));
        }
    }

    private void uploadSkin() {
        Account account = accountService.getCurrentAccount();
        if (busy || account == null || !account.isMicrosoft() || selectedFile == null) return;

        Path file = selectedFile;
        String variant = modelChoice.getValue().startsWith("Slim") ? "slim" : "classic";
        setBusy(true, "Uploading skin to your Minecraft account...");
        CompletableFuture.runAsync(() -> {
            try {
                upload(account, file, variant);
                TelemetryService.track("feature_skin_change_used");
                AccountSkinService.clear(account);
                UiExecutor.shared().dispatchToUi(() -> {
                    selectedFile = null;
                    setBusy(false, "Skin applied to your Minecraft profile. Refreshing the active skin...");
                    fileLabel.setText("Refreshing active account skin...");
                    loadCurrentSkin(account, ++profileRequestGeneration);
                });
            } catch (Exception ex) {
                UiExecutor.shared().dispatchToUi(() -> setBusy(false, "Upload failed: " + message(ex)));
            }
        });
    }

    private void applyOwnedSkin(SkinOption skin) {
        Account account = accountService.getCurrentAccount();
        if (busy || account == null || !account.isMicrosoft() || skin == null || skin.url().isBlank()) return;
        setBusy(true, "Equipping " + skin.alias() + "...");
        CompletableFuture.runAsync(() -> {
            try {
                JsonObject payload = new JsonObject();
                payload.addProperty("variant", skin.variant());
                payload.addProperty("url", skin.url());
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(SKIN_ENDPOINT)
                        .header("Authorization", "Bearer " + account.getAccessToken())
                        .header("Accept", "application/json")
                        .header("Content-Type", "application/json")
                        .timeout(Duration.ofSeconds(45))
                        .POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8))
                        .build();
                HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    String detail = response.body() == null ? "" : response.body().strip();
                    if (detail.length() > 250) detail = detail.substring(0, 250);
                    throw new IOException("Minecraft Services returned HTTP " + response.statusCode()
                            + (detail.isBlank() ? "." : ": " + detail));
                }
                AccountSkinService.clear(account);
                TelemetryService.track("feature_skin_change_used");
                UiExecutor.shared().dispatchToUi(() -> {
                    selectedFile = null;
                    setBusy(false, "Skin equipped. Refreshing your account skin library...");
                    loadCurrentSkin(account, ++profileRequestGeneration);
                });
            } catch (Exception ex) {
                UiExecutor.shared().dispatchToUi(() -> setBusy(false, "Could not equip skin: " + message(ex)));
            }
        });
    }

    private void previewImportedSkin(SkinFile skin) {
        try {
            Image image = new Image(skin.path().toUri().toString(), 76, 76, true, false, true);
            if (image.isError() || image.getPixelReader() == null) {
                throw new IOException("The saved skin image could not be loaded.");
            }
            selectedFile = skin.path();
            displayedSkin = image;
            modelChoice.setValue(skin.variant().equals("slim") ? "Slim (Alex)" : "Classic (Steve)");
            modelPreview.setSkin(image, skin.variant().equals("slim"));
            updateLayerControls(image);
            fileLabel.setText("Selected: " + skin.name());
            statusLabel.setText("Skin loaded from your Vanta library. Select Apply skin to equip it.");
            updateAccountControls(accountService.getCurrentAccount());
        } catch (Exception ex) {
            statusLabel.setText("Could not preview saved skin: " + message(ex));
        }
    }

    private VBox buildSkinLibraryPanel() {
        VBox panel = new VBox(VantaUI.spacing(3));
        panel.setPadding(new Insets(VantaUI.spacing(5)));
        panel.getStyleClass().addAll("accounts-hero", "skin-library-panel");
        VantaUI.applySurface(panel, VantaUI.SurfaceRole.PANEL);

        Label title = new Label("Skin library");
        title.getStyleClass().add("accounts-card-name");
        VantaUI.styleText(title, VantaUI.TextRole.SECTION_TITLE);
        Label subtitle = new Label("Your Minecraft account skins and PNGs imported into Vanta.");
        subtitle.getStyleClass().add("accounts-subtitle");
        subtitle.setWrapText(true);

        Label accountHeading = new Label("Minecraft account skins");
        accountHeading.getStyleClass().add("accounts-card-name");
        accountSkinsCount.getStyleClass().add("accounts-subtitle");
        accountSkinGrid.getStyleClass().add("skin-library-grid");
        Label importedHeading = new Label("Imported skins");
        importedHeading.getStyleClass().add("accounts-card-name");
        importedSkinsCount.getStyleClass().add("accounts-subtitle");
        importedSkinGrid.getStyleClass().add("skin-library-grid");

        panel.getChildren().addAll(title, subtitle,
                new FlowPane(VantaUI.spacing(2), VantaUI.spacing(2), accountHeading, accountSkinsCount),
                accountSkinGrid,
                new FlowPane(VantaUI.spacing(2), VantaUI.spacing(2), importedHeading, importedSkinsCount),
                importedSkinGrid);
        refreshImportedSkins();
        renderSkinLibrary();
        return panel;
    }

    private void refreshImportedSkins() {
        try {
            importedSkins = skinLibrary.listSkins();
        } catch (IOException failure) {
            importedSkins = List.of();
            statusLabel.setText("Could not read the local skin library: " + message(failure));
        }
    }

    private void renderSkinLibrary() {
        accountSkinGrid.getChildren().clear();
        importedSkinGrid.getChildren().clear();
        accountSkinsCount.setText(accountSkins.size() + (accountSkins.size() == 1 ? " skin" : " skins"));
        importedSkinsCount.setText(importedSkins.size() + (importedSkins.size() == 1 ? " skin" : " skins"));

        if (accountSkins.isEmpty()) {
            Label empty = new Label(accountService.getCurrentAccount() == null
                    || !accountService.getCurrentAccount().isMicrosoft()
                    ? "Sign in with a Microsoft account to view its owned skins."
                    : "No account skins were returned by Minecraft.");
            empty.getStyleClass().add("accounts-subtitle");
            accountSkinGrid.getChildren().add(empty);
        } else {
            for (SkinOption skin : accountSkins) {
                VBox card = skinCard(skin.alias(), skin.image(),
                        skin.variant().equals("slim") ? "Slim model" : "Classic model",
                        skin.active() ? "Active" : "Equip",
                        skin.active() ? null : () -> applyOwnedSkin(skin), null);
                if (skin.active()) card.getStyleClass().add("skin-library-card-active");
                accountSkinGrid.getChildren().add(card);
            }
        }

        if (importedSkins.isEmpty()) {
            Label empty = new Label("Imported PNG skins will stay here between Vanta sessions.");
            empty.getStyleClass().add("accounts-subtitle");
            importedSkinGrid.getChildren().add(empty);
        } else {
            for (SkinFile skin : importedSkins) {
                VBox card = skinCard(skin.name(), loadLocalSkinImage(skin),
                        skin.variant().equals("slim") ? "Slim model · Local" : "Classic model · Local",
                        "Preview", () -> previewImportedSkin(skin),
                        () -> {
                            try {
                                skinLibrary.deleteSkin(skin.id());
                                if (selectedFile != null && selectedFile.equals(skin.path())) {
                                    selectedFile = null;
                                    updateAccountControls(accountService.getCurrentAccount());
                                }
                                refreshImportedSkins();
                                renderSkinLibrary();
                            } catch (IOException failure) {
                                statusLabel.setText("Could not remove saved skin: " + message(failure));
                            }
                        });
                importedSkinGrid.getChildren().add(card);
            }
        }
    }

    private Image loadLocalSkinImage(SkinFile skin) {
        Image image = new Image(skin.path().toUri().toString(), false);
        return image.isError() ? null : image;
    }

    private VBox skinCard(String name, Image image, String detail,
                          String actionText, Runnable action, Runnable removeAction) {
        VBox card = new VBox(VantaUI.spacing(1));
        card.setPrefWidth(142);
        card.setMinWidth(128);
        card.setMaxWidth(160);
        card.setPadding(new Insets(VantaUI.spacing(2)));
        card.setAlignment(Pos.TOP_CENTER);
        card.getStyleClass().add("skin-library-card");
        if (image != null) {
            ImageView thumbnail = new ImageView(image);
            thumbnail.setFitWidth(76);
            thumbnail.setFitHeight(76);
            thumbnail.setPreserveRatio(true);
            thumbnail.setSmooth(false);
            thumbnail.setAccessibleText(name + " skin preview");
            StackPane imageFrame = new StackPane(thumbnail);
            imageFrame.getStyleClass().add("skin-library-thumbnail");
            imageFrame.setMinHeight(82);
            imageFrame.setPrefHeight(82);
            card.getChildren().add(imageFrame);
        } else {
            Label unavailable = new Label("Preview unavailable");
            unavailable.getStyleClass().add("accounts-subtitle");
            card.getChildren().add(unavailable);
        }
        Label nameLabel = new Label(name);
        nameLabel.getStyleClass().add("skin-library-name");
        nameLabel.setWrapText(true);
        nameLabel.setMaxWidth(Double.MAX_VALUE);
        nameLabel.setAlignment(Pos.CENTER);
        Label detailLabel = new Label(detail);
        detailLabel.getStyleClass().add("accounts-subtitle");
        card.getChildren().addAll(nameLabel, detailLabel);
        FlowPane actions = new FlowPane(VantaUI.spacing(1), VantaUI.spacing(1));
        actions.setAlignment(Pos.CENTER);
        if (action != null) {
            Button button = new Button(actionText);
            button.getStyleClass().add("skin-library-action");
            button.setMaxWidth(Double.MAX_VALUE);
            button.setDisable(busy);
            button.setOnAction(event -> action.run());
            actions.getChildren().add(button);
        } else {
            Label active = new Label(actionText);
            active.getStyleClass().add("skin-library-active");
            actions.getChildren().add(active);
        }
        if (removeAction != null) {
            Button remove = new Button("Remove");
            remove.getStyleClass().add("skin-library-remove");
            remove.setDisable(busy);
            remove.setOnAction(event -> removeAction.run());
            actions.getChildren().add(remove);
        }
        card.getChildren().add(actions);
        return card;
    }

    private void applySelectedCape() {
        CapeOption selected = capeChoice.getValue();
        Account account = accountService.getCurrentAccount();
        if (busy || account == null || !account.isMicrosoft() || selected == null || selected.id().isBlank()) return;
        changeCape(account, selected.id(), false);
    }

    private void hideCape() {
        Account account = accountService.getCurrentAccount();
        if (busy || account == null || !account.isMicrosoft()) return;
        changeCape(account, null, true);
    }

    private void changeCape(Account account, String capeId, boolean hide) {
        if (account == null || !account.isMicrosoft()) return;
        setBusy(true, hide ? "Hiding cape on your Minecraft profile..." : "Equipping cape on your Minecraft profile...");
        CompletableFuture.runAsync(() -> {
            try {
                HttpRequest.Builder builder = HttpRequest.newBuilder()
                        .uri(URI.create("https://api.minecraftservices.com/minecraft/profile/capes/active"))
                        .header("Authorization", "Bearer " + account.getAccessToken())
                        .header("Accept", "application/json")
                        .timeout(Duration.ofSeconds(30));
                if (hide) {
                    builder.DELETE();
                } else {
                    builder.header("Content-Type", "application/json")
                            .PUT(HttpRequest.BodyPublishers.ofString(
                                    "{\"capeId\":\"" + capeId + "\"}", StandardCharsets.UTF_8));
                }
                HttpResponse<String> response = HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    String detail = response.body() == null ? "" : response.body().strip();
                    if (detail.length() > 250) detail = detail.substring(0, 250);
                    throw new IOException("Minecraft Services returned HTTP " + response.statusCode()
                            + (detail.isBlank() ? "." : ": " + detail));
                }
                AccountSkinService.clear(account);
                UiExecutor.shared().dispatchToUi(() -> {
                    setBusy(false, hide ? "Cape hidden. Refreshing profile..." : "Cape equipped. Refreshing profile...");
                    loadCurrentSkin(account, ++profileRequestGeneration);
                });
            } catch (Exception ex) {
                UiExecutor.shared().dispatchToUi(() -> setBusy(false, "Cape update failed: " + message(ex)));
            }
        });
    }

    private static void upload(Account account, Path file, String variant) throws Exception {
        if (account == null || !account.isMicrosoft()) {
            throw new IOException("Skin uploads require a Microsoft-authenticated Minecraft account.");
        }
        String boundary = "VantaSkin" + UUID.randomUUID().toString().replace("-", "");
        byte[] png = Files.readAllBytes(file);
        ByteArrayOutputStream body = new ByteArrayOutputStream();

        write(body, "--" + boundary + "\r\n");
        write(body, "Content-Disposition: form-data; name=\"variant\"\r\n\r\n");
        write(body, variant + "\r\n");
        write(body, "--" + boundary + "\r\n");
        write(body, "Content-Disposition: form-data; name=\"file\"; filename=\"skin.png\"\r\n");
        write(body, "Content-Type: image/png\r\n\r\n");
        body.write(png);
        write(body, "\r\n--" + boundary + "--\r\n");

        HttpRequest request = HttpRequest.newBuilder()
                .uri(SKIN_ENDPOINT)
                .header("Authorization", "Bearer " + account.getAccessToken())
                .header("Accept", "application/json")
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .timeout(Duration.ofSeconds(45))
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                .build();

        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            String detail = response.body() == null ? "" : response.body().strip();
            if (detail.length() > 300) detail = detail.substring(0, 300);
            throw new IOException("Minecraft Services returned HTTP " + response.statusCode()
                    + (detail.isBlank() ? "." : ": " + detail));
        }
    }

    private static void write(ByteArrayOutputStream output, String text) throws IOException {
        output.write(text.getBytes(StandardCharsets.UTF_8));
    }

    private void setBusy(boolean value, String message) {
        busy = value;
        statusLabel.setText(message);
        updateAccountControls(accountService.getCurrentAccount());
        renderSkinLibrary();
        if (value) {
            chooseButton.setDisable(true);
            uploadButton.setDisable(true);
            modelChoice.setDisable(true);
        }
    }

    private static String message(Throwable error) {
        return error.getMessage() == null || error.getMessage().isBlank()
                ? error.getClass().getSimpleName()
                : error.getMessage();
    }

    private record SkinProfile(Image image, String variant, String alias, String error,
                               List<CapeOption> capes, String activeCapeId, Image capeImage,
                               List<SkinOption> skins) { }

    private record SkinOption(String id, String alias, String variant, String url,
                              boolean active, Image image) { }

    private record CapeOption(String id, String alias, String url, boolean active, Image texture) {
        @Override
        public String toString() {
            return alias + (active ? " (equipped)" : "");
        }
    }
}
