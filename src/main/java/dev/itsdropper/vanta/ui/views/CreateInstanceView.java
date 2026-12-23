package dev.itsdropper.vanta.ui.views;

import dev.itsdropper.vanta.ui.Localization;
import dev.itsdropper.vanta.ui.components.PageHeader;
import dev.itsdropper.vanta.ui.components.WizardLayout;
import javafx.collections.transformation.FilteredList;
import javafx.scene.Node;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import dev.itsdropper.vanta.ui.components.InstanceCreationProgressDialog;
import dev.itsdropper.vanta.launcher.instance.InstanceInstallationProgress;
import dev.itsdropper.vanta.ui.async.UiExecutor;

import dev.itsdropper.vanta.json.JsonNode;
import dev.itsdropper.vanta.json.ObjectMapper;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import dev.itsdropper.vanta.launcher.instance.InstanceInstaller;
import dev.itsdropper.vanta.launcher.instance.LoaderCompatibilityService;
import dev.itsdropper.vanta.launcher.instance.VantaLoaderInstaller;
import dev.itsdropper.vanta.ui.LauncherSettings;
import dev.itsdropper.vanta.telemetry.TelemetryService;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;


public class CreateInstanceView extends VBox {

    private static final String VERSION_MANIFEST_URL =
            "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

    private static final ObjectMapper MAPPER =
            new ObjectMapper();

    private static final HttpClient HTTP =
            HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(10))
                    .build();

    // Instance installation has its own worker so long downloads, archive
    // extraction and loader setup cannot occupy the shared UI I/O pool.
    private static final ExecutorService INSTANCE_CREATION_EXECUTOR =
            Executors.newSingleThreadExecutor(
                    UiExecutor.namedDaemonThreadFactory("vanta-instance-creation"));

    private final TextField nameField;
    private final ComboBox<String> versionBox;
    private final ComboBox<String> loaderBox;
    private final Set<String> availableLoaders = new HashSet<>();
    private final Set<String> failedLoaders = new HashSet<>();

    private final Button createButton;
    private final Button backButton;
    private final WizardLayout wizard;
    private GridPane loaderGrid;
    private Label loaderNote;

    private final Label statusLabel;
    private final Button retryVersionsButton;
    private final Button retryLoadersButton;

    private final Runnable onBack;
    private final Runnable onCreated;
    private final Runnable onBrowseModpacks;

    private final AtomicInteger manifestRequestId = new AtomicInteger();
    private final AtomicInteger loaderCheckId = new AtomicInteger();
    private volatile boolean loaderChecksRunning;
    private volatile boolean loaderCheckCompleted;
    private volatile Future<?> activeLoaderCheck;

    public CreateInstanceView(
            Runnable onBack,
            Runnable onCreated,
            Runnable onBrowseModpacks
    ) {

        this.onBack = onBack;
        this.onCreated = onCreated;
        this.onBrowseModpacks = onBrowseModpacks;

        // =========================================================
        // PAGE
        // =========================================================

        getStyleClass().addAll("page", "vanta-consistent-page", "create-instance-page");
        dev.itsdropper.vanta.ui.ResponsiveLayout.bindPagePadding(this);
        setSpacing(16);

        // The combo boxes are the model; the wizard below is how they are shown.
        versionBox = new ComboBox<>();
        loaderBox = new ComboBox<>();
        loaderBox.getItems().addAll("Vanilla", "Fabric", "Quilt", "Forge", "NeoForge",
                "Ornithe", "Legacy Fabric");
        loaderBox.getSelectionModel().select("Vanilla");
        availableLoaders.add("Vanilla");

        nameField = new TextField();
        nameField.getStyleClass().add("create-field");
        nameField.setPrefHeight(44);

        statusLabel = new Label(Localization.text("createInstance.loadingMinecraftVersions"));
        statusLabel.getStyleClass().add("create-status");
        statusLabel.setWrapText(true);

        retryVersionsButton = new Button(Localization.text("common.retry"));
        retryVersionsButton.getStyleClass().add("secondary-button");
        retryVersionsButton.setAccessibleText(Localization.text("createInstance.retryAccessible"));
        retryVersionsButton.setOnAction(event -> loadVersions());
        retryVersionsButton.setVisible(false);
        retryVersionsButton.setManaged(false);

        retryLoadersButton = new Button(Localization.text("common.retry"));
        retryLoadersButton.getStyleClass().add("secondary-button");
        retryLoadersButton.setAccessibleText(Localization.text("createInstance.retryLoaderChecks"));
        retryLoadersButton.setOnAction(event -> checkLoaderAvailability(versionBox.getValue()));
        retryLoadersButton.setVisible(false);
        retryLoadersButton.setManaged(false);

        PageHeader header = new PageHeader(
                Localization.text("createInstance.title"),
                Localization.text("createInstance.subtitle"),
                "page-title", "page-subtitle");

        // ---------------------------------------------------------
        // Steps: version, loader, details
        // ---------------------------------------------------------
        Node versionStep = buildVersionStep();
        Node loaderStep = buildLoaderStep();
        Node detailsStep = buildDetailsStep(onBrowseModpacks);

        wizard = new WizardLayout(
                java.util.List.of(
                        new WizardLayout.Step(Localization.text("wizard.step.version"),
                                Localization.text("wizard.version.title"),
                                Localization.text("wizard.version.subtitle"), versionStep),
                        new WizardLayout.Step(Localization.text("wizard.step.loader"),
                                Localization.text("wizard.loader.title"),
                                Localization.text("wizard.loader.subtitle"), loaderStep),
                        new WizardLayout.Step(Localization.text("wizard.step.details"),
                                Localization.text("wizard.details.title"),
                                Localization.text("wizard.details.subtitle"), detailsStep)),
                Localization.text("common.back"),
                Localization.text("common.next"),
                Localization.text("createInstance.title"),
                this::canLeaveStep,
                () -> {
                    cancelLoaderCheck();
                    onBack.run();
                },
                this::createInstance);
        createButton = wizard.nextButton();
        backButton = wizard.backButton();
        createButton.setDisable(true);
        statusLabel.textProperty().addListener((o, a, b) -> wizard.setHint(b));
        wizard.setHint(statusLabel.getText());

        Runnable summary = this::refreshSummary;
        nameField.textProperty().addListener((o, a, b) -> summary.run());
        versionBox.valueProperty().addListener((o, a, b) -> {
            summary.run();
            checkLoaderAvailability(b);
        });
        loaderBox.valueProperty().addListener((o, a, b) -> {
            summary.run();
            refreshLoaderCards();
        });
        refreshSummary();

        HBox center = new HBox(wizard);
        center.setAlignment(Pos.TOP_CENTER);
        HBox.setHgrow(wizard, Priority.ALWAYS);
        getChildren().addAll(header, center);

        loadVersions();
    }

    // =============================================================
    // WIZARD STEPS
    // =============================================================

    private static boolean isOldVersion(String id) {
        return id.matches("^(b|a|c)\\d.*|^inf-.*|^rd-.*");
    }

    private Node buildVersionStep() {
        TextField search = new TextField();
        search.setPromptText(Localization.text("wizard.version.search"));
        search.getStyleClass().add("wizard-search");
        search.setPrefHeight(38);
        HBox.setHgrow(search, Priority.ALWAYS);

        ComboBox<String> kind = new ComboBox<>();
        kind.getItems().addAll(Localization.text("wizard.version.releases"),
                Localization.text("wizard.version.old"), Localization.text("wizard.version.all"));
        kind.getSelectionModel().select(0);
        kind.getStyleClass().add("wizard-kind");
        kind.setPrefHeight(38);

        FilteredList<String> shown = new FilteredList<>(versionBox.getItems());
        Runnable filter = () -> {
            String query = search.getText() == null ? "" : search.getText().trim().toLowerCase();
            int mode = kind.getSelectionModel().getSelectedIndex();
            shown.setPredicate(id -> (query.isEmpty() || id.toLowerCase().contains(query))
                    && (mode == 2 || (mode == 0) != isOldVersion(id)));
        };
        search.textProperty().addListener((o, a, b) -> filter.run());
        kind.valueProperty().addListener((o, a, b) -> filter.run());
        filter.run();

        ListView<String> list = new ListView<>(shown);
        list.getStyleClass().add("wizard-list");
        list.setFixedCellSize(46);
        list.setPlaceholder(new Label(Localization.text("wizard.version.none")));
        list.setCellFactory(view -> new ListCell<>() {
            private final StackPane radio = new StackPane(radioDot());
            private final Label text = new Label();
            private final Label tag = new Label();
            private final HBox row = new HBox(12, radio, text, spacer(), tag);

            {
                radio.getStyleClass().add("wizard-radio");
                radio.setMinSize(18, 18);
                radio.setMaxSize(18, 18);
                text.getStyleClass().add("wizard-option-title");
                tag.getStyleClass().add("wizard-option-tag");
                row.setAlignment(Pos.CENTER_LEFT);
                selectedProperty().addListener((o, a, b) -> radio.pseudoClassStateChanged(ON, b));
                getStyleClass().add("wizard-version-cell");
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    return;
                }
                text.setText(item);
                boolean latest = !isOldVersion(item) && item.equals(firstRelease());
                tag.setText(latest ? Localization.text("wizard.version.latest")
                        : isOldVersion(item) ? Localization.text("wizard.version.oldTag") : "");
                radio.pseudoClassStateChanged(ON, isSelected());
                setGraphic(row);
            }
        });

        boolean[] syncing = {false};
        Runnable pull = () -> {
            syncing[0] = true;
            String value = versionBox.getValue();
            if (value == null || !shown.contains(value)) {
                list.getSelectionModel().clearSelection();
            } else {
                list.getSelectionModel().select(value);
                list.scrollTo(Math.max(0, shown.indexOf(value) - 3));
            }
            syncing[0] = false;
        };
        versionBox.valueProperty().addListener((o, a, b) -> pull.run());
        shown.addListener((javafx.collections.ListChangeListener<String>) change -> pull.run());
        list.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            if (!syncing[0] && b != null) {
                versionBox.getSelectionModel().select(b);
            }
        });

        HBox tools = new HBox(10, search, new Label(Localization.text("wizard.version.show")), kind);
        tools.setAlignment(Pos.CENTER_LEFT);
        VBox.setVgrow(list, Priority.ALWAYS);
        VBox box = new VBox(12, tools, list, retryVersionsButton);
        return box;
    }

    private String firstRelease() {
        return versionBox.getItems().stream().filter(id -> !isOldVersion(id)).findFirst().orElse("");
    }

    private static Region radioDot() {
        Region dot = new Region();
        dot.getStyleClass().add("wizard-radio-dot");
        return dot;
    }

    private static Region spacer() {
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        return space;
    }

    private static final javafx.css.PseudoClass ON = javafx.css.PseudoClass.getPseudoClass("on");

    private Node buildLoaderStep() {
        loaderGrid = new GridPane();
        loaderGrid.setHgap(12);
        loaderGrid.setVgap(12);
        javafx.scene.layout.ColumnConstraints half = new javafx.scene.layout.ColumnConstraints();
        half.setPercentWidth(50);
        half.setFillWidth(true);
        javafx.scene.layout.ColumnConstraints other = new javafx.scene.layout.ColumnConstraints();
        other.setPercentWidth(50);
        other.setFillWidth(true);
        loaderGrid.getColumnConstraints().setAll(half, other);

        loaderNote = new Label();
        loaderNote.getStyleClass().add("wizard-note");
        loaderNote.setWrapText(true);

        VBox content = new VBox(14, loaderGrid, loaderNote, retryLoadersButton);
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("wizard-scroll");
        refreshLoaderCards();
        return scroll;
    }

    private String loaderBlurb(String loader) {
        return switch (loader) {
            case "Vanilla", "Fabric", "Quilt", "Forge", "NeoForge", "Legacy Fabric", "Babric" ->
                    Localization.text("wizard.loader." + loader.replace(" ", ""));
            case "VantaLoader" -> Localization.text("createInstance.vantaLoaderDescription");
            default -> Localization.text("wizard.loader.other");
        };
    }

    private void refreshLoaderCards() {
        if (loaderGrid == null) {
            return;
        }
        loaderGrid.getChildren().clear();
        String version = versionBox.getValue();
        if (loaderChecksRunning) {
            loaderNote.setText(Localization.text("createInstance.checkingLoadersPrefix")
                    + (version == null ? "" : version) + "...");
            return;
        }
        int index = 0;
        java.util.List<String> missing = new java.util.ArrayList<>();
        for (String loader : loaderBox.getItems()) {
            if (!availableLoaders.contains(loader)) {
                missing.add("ModLoader".equals(loader) ? "Risugami's ModLoader" : loader);
                continue;
            }
            String label = "ModLoader".equals(loader) ? "Risugami's ModLoader" : loader;
            StackPane radio = new StackPane(radioDot());
            radio.getStyleClass().add("wizard-radio");
            radio.setMinSize(18, 18);
            radio.setMaxSize(18, 18);
            boolean selected = loader.equals(loaderBox.getValue());
            radio.pseudoClassStateChanged(ON, selected);
            Label title = new Label(label);
            title.getStyleClass().add("wizard-option-title");
            Label blurb = new Label(loaderBlurb(loader));
            blurb.getStyleClass().add("wizard-option-blurb");
            blurb.setWrapText(true);
            VBox copy = new VBox(4, title, blurb);
            HBox.setHgrow(copy, Priority.ALWAYS);
            HBox card = new HBox(12, radio, copy);
            card.setAlignment(Pos.TOP_LEFT);
            card.getStyleClass().add("wizard-option");
            card.pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("selected"), selected);
            card.setMinHeight(92);
            card.setOnMouseClicked(event -> loaderBox.getSelectionModel().select(loader));
            card.setFocusTraversable(true);
            card.setAccessibleRole(javafx.scene.AccessibleRole.RADIO_BUTTON);
            card.setAccessibleText(label + ". " + blurb.getText());
            loaderGrid.add(card, index % 2, index / 2);
            index++;
        }
        if (missing.isEmpty()) {
            loaderNote.setText("");
        } else {
            loaderNote.setText(Localization.text("wizard.loader.unavailablePrefix")
                    + (version == null ? "" : version) + ": " + String.join(", ", missing) + ".");
        }
    }

    private Node buildDetailsStep(Runnable onBrowseModpacks) {
        Label nameLabel = new Label(Localization.text("createInstance.name"));
        nameLabel.getStyleClass().add("create-label");
        Label help = new Label(Localization.text("wizard.details.nameHelp"));
        help.getStyleClass().add("wizard-note");
        help.setWrapText(true);
        Button modpacks = new Button(Localization.text("common.browseModpacks"));
        modpacks.getStyleClass().add("secondary-button");
        modpacks.setOnAction(event -> {
            cancelLoaderCheck();
            onBrowseModpacks.run();
        });
        Label modpackHelp = new Label(Localization.text("wizard.details.modpackHelp"));
        modpackHelp.getStyleClass().add("wizard-note");
        modpackHelp.setWrapText(true);
        VBox box = new VBox(8, nameLabel, nameField, help);
        VBox more = new VBox(8, modpackHelp, modpacks);
        more.setPadding(new Insets(22, 0, 0, 0));
        more.setAlignment(Pos.TOP_LEFT);
        box.getChildren().add(more);
        return box;
    }

    private boolean canLeaveStep(int step) {
        if (step == 0) {
            if (versionBox.getValue() == null) {
                statusLabel.setText(Localization.text("createInstance.validationVersion"));
                return false;
            }
            return true;
        }
        if (step == 1) {
            if (loaderChecksRunning) {
                statusLabel.setText(Localization.text("createInstance.checkingLoaders"));
                return false;
            }
            String loader = loaderBox.getValue();
            return loader != null && availableLoaders.contains(loader);
        }
        return true;
    }

    private String autoName() {
        String version = versionBox.getValue();
        String loader = loaderBox.getValue() == null ? "Vanilla" : loaderBox.getValue();
        return version == null ? Localization.text("wizard.newInstance") : version + " " + loader;
    }

    private void refreshSummary() {
        String version = versionBox.getValue();
        String loader = loaderBox.getValue() == null ? "Vanilla" : loaderBox.getValue();
        String typed = nameField.getText() == null ? "" : nameField.getText().trim();
        String title = typed.isEmpty() ? autoName() : typed;
        nameField.setPromptText(autoName());
        wizard.setSummaryValue(0, version == null ? "" : version);
        wizard.setSummaryValue(1, version == null ? "" : loader);
        wizard.setSummaryValue(2, typed.isEmpty() ? Localization.text("wizard.optional") : typed);
        wizard.setHero(title, loader, title,
                version == null ? loader : "Minecraft " + version + " · " + loader, version);
    }

    // =============================================================
    // VERSIONS
    // =============================================================

    private void loadVersions() {
        int requestId = manifestRequestId.incrementAndGet();
        createButton.setDisable(true);
        versionBox.setDisable(true);
        versionBox.setPromptText(Localization.text("createInstance.loadingMinecraftVersions"));
        statusLabel.setText(Localization.text("createInstance.loadingManifest"));

        UiExecutor.shared().execute(() -> {
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(VERSION_MANIFEST_URL))
                        .timeout(Duration.ofSeconds(15))
                        .header("User-Agent", "VantaLauncher/1.0")
                        .GET()
                        .build();
                HttpResponse<String> response = HTTP.send(
                        request, HttpResponse.BodyHandlers.ofString()
                );

                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    throw new IllegalStateException(
                            "Minecraft version service returned HTTP " + response.statusCode()
                    );
                }

                JsonNode manifest = MAPPER.readTree(response.body());
                JsonNode versions = manifest.get("versions");
                if (versions == null || !versions.isArray()) {
                    throw new IllegalStateException(Localization.text("createInstance.invalidManifest"));
                }

                java.util.List<String> availableVersions = new java.util.ArrayList<>();
                for (JsonNode version : versions) {
                    JsonNode idNode = version.get("id");
                    JsonNode typeNode = version.get("type");
                    if (idNode == null || !idNode.isTextual()
                            || typeNode == null || !typeNode.isTextual()) {
                        continue;
                    }

                    String type = typeNode.asText();
                    if ("release".equals(type)
                            || "old_beta".equals(type)
                            || "old_alpha".equals(type)) {
                        availableVersions.add(idNode.asText());
                    }
                }

                UiExecutor.shared().dispatchToUi(() -> {
                    if (requestId != manifestRequestId.get()) return;
                    versionBox.getItems().setAll(availableVersions);
                    if (availableVersions.isEmpty()) {
                        versionBox.setDisable(true);
                        loaderBox.setDisable(true);
                        createButton.setDisable(true);
                        versionBox.setPromptText(Localization.text("createInstance.noVersions"));
                        statusLabel.setText(Localization.text("createInstance.emptyVersions"));
                        retryVersionsButton.setVisible(true);
                        retryVersionsButton.setManaged(true);
                        return;
                    }

                    versionBox.setDisable(false);
                    loaderBox.setDisable(false);
                    retryVersionsButton.setVisible(false);
                    retryVersionsButton.setManaged(false);
                    String preferredVersion = LauncherSettings.getDefaultMinecraftVersion();
                    statusLabel.setText(Localization.text("createInstance.versionsLoaded"));
                    if (!preferredVersion.isBlank() && availableVersions.contains(preferredVersion)) {
                        versionBox.getSelectionModel().select(preferredVersion);
                    } else {
                        versionBox.getSelectionModel().selectFirst();
                    }
                });
            } catch (Throwable ex) {
                ex.printStackTrace();
                UiExecutor.shared().dispatchToUi(() -> {
                    if (requestId != manifestRequestId.get()) return;
                    versionBox.getItems().clear();
                    versionBox.setDisable(true);
                    loaderBox.setDisable(true);
                    createButton.setDisable(true);
                    versionBox.setPromptText(Localization.text("createInstance.loadFailedTitle"));
                    statusLabel.setText(Localization.text("createInstance.loadFailed"));
                    retryVersionsButton.setVisible(true);
                    retryVersionsButton.setManaged(true);
                });
            }
        });
    }

    // =============================================================
    // LOADER AVAILABILITY
    // =============================================================

    private void checkLoaderAvailability(String minecraftVersion) {
        int requestId = loaderCheckId.incrementAndGet();
        Future<?> previousCheck = activeLoaderCheck;
        if (previousCheck != null) previousCheck.cancel(true);
        activeLoaderCheck = null;

        String previouslySelectedLoader = loaderCheckCompleted ? loaderBox.getValue() : null;
        availableLoaders.clear();
        failedLoaders.clear();
        availableLoaders.add("Vanilla");
        loaderBox.getItems().setAll(
                "Vanilla", "Fabric", "Quilt", "Forge", "NeoForge",
                "Ornithe", "Legacy Fabric", "Babric", "NilLoader",
                "LiteLoader", "ModLoader", "Rift", "Stein", "VantaLoader"
        );
        loaderBox.getSelectionModel().select("Vanilla");
        loaderBox.setDisable(true);
        // Selecting a Minecraft version is enough to leave step zero. Loader
        // compatibility is needed before leaving step one, not before that.
        // Keep Next available on the version step while the background check runs.
        createButton.setDisable(minecraftVersion == null || minecraftVersion.isBlank()
                || wizard.current() > 0);
        retryLoadersButton.setVisible(false);
        retryLoadersButton.setManaged(false);

        if (minecraftVersion == null || minecraftVersion.isBlank()) {
            loaderChecksRunning = false;
            loaderBox.setDisable(false);
            statusLabel.setText(Localization.text("createInstance.validationVersion"));
            return;
        }

        loaderChecksRunning = true;
        refreshLoaderCards();
        statusLabel.setText(
                Localization.text("createInstance.checkingLoadersPrefix") + minecraftVersion + "..."
        );

        try {
            activeLoaderCheck = UiExecutor.shared().execute(() ->
                    runLoaderCompatibilityCheck(requestId, minecraftVersion, previouslySelectedLoader));
        } catch (java.util.concurrent.RejectedExecutionException overloaded) {
            handleLoaderCheckFailure(requestId);
        }
    }

    private void runLoaderCompatibilityCheck(
            int requestId,
            String minecraftVersion,
            String previouslySelectedLoader
    ) {
        try {
            LoaderCompatibilityService.Report report =
                    LoaderCompatibilityService.checkMinecraftVersion(minecraftVersion);
            UiExecutor.shared().dispatchToUi(() ->
                    applyLoaderCompatibilityReport(
                            requestId, minecraftVersion, previouslySelectedLoader, report));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            UiExecutor.shared().dispatchToUi(() -> handleLoaderCheckFailure(requestId));
        } catch (RuntimeException failure) {
            UiExecutor.shared().dispatchToUi(() -> handleLoaderCheckFailure(requestId));
        }
    }

    private void applyLoaderCompatibilityReport(
            int requestId,
            String minecraftVersion,
            String previouslySelectedLoader,
            LoaderCompatibilityService.Report report
    ) {
        if (requestId != loaderCheckId.get()) return;

        activeLoaderCheck = null;
        availableLoaders.clear();
        availableLoaders.addAll(report.availableLoaders());
        failedLoaders.clear();
        failedLoaders.addAll(report.failedLoaders());
        loaderCheckCompleted = true;

        loaderBox.getItems().setAll(
                "Vanilla", "Fabric", "Quilt", "Forge", "NeoForge",
                "Ornithe", "Legacy Fabric", "Babric", "NilLoader",
                "LiteLoader", "ModLoader", "Rift", "Stein", "VantaLoader"
        );

        String preferredLoader = LauncherSettings.getDefaultLoader();
        String loaderToSelect = availableLoaders.contains(previouslySelectedLoader)
                ? previouslySelectedLoader
                : availableLoaders.contains(preferredLoader) ? preferredLoader : "Vanilla";
        loaderBox.getSelectionModel().select(loaderToSelect);

        loaderBox.setDisable(false);
        createButton.setDisable(false);
        loaderChecksRunning = false;

        boolean hasAnyModLoader = availableLoaders.stream()
                .anyMatch(loader -> !"Vanilla".equals(loader));
        if (report.hasFailures()) {
            statusLabel.setText(Localization.text("createInstance.loaderChecksFailed"));
            retryLoadersButton.setVisible(true);
            retryLoadersButton.setManaged(true);
        } else if (!hasAnyModLoader) {
            statusLabel.setText(
                    Localization.text("createInstance.noLoadersPrefix")
                            + minecraftVersion
                            + Localization.text("createInstance.vanillaOnlySuffix")
            );
        } else {
            statusLabel.setText(
                    Localization.text("createInstance.loadersCheckedPrefix")
                            + minecraftVersion + "."
            );
        }
        loaderBox.requestLayout();
        refreshLoaderCards();
    }

    private void cancelLoaderCheck() {
        loaderCheckId.incrementAndGet();
        Future<?> check = activeLoaderCheck;
        activeLoaderCheck = null;
        loaderChecksRunning = false;
        if (check != null) check.cancel(true);
    }

    private void handleLoaderCheckFailure(int requestId) {
        if (requestId != loaderCheckId.get()) return;

        activeLoaderCheck = null;
        loaderChecksRunning = false;
        loaderBox.setDisable(false);
        createButton.setDisable(false);
        failedLoaders.clear();
        failedLoaders.addAll(loaderBox.getItems().stream()
                .filter(loader -> !"Vanilla".equals(loader)).toList());
        loaderBox.requestLayout();
        statusLabel.setText(Localization.text("createInstance.loaderChecksFailed"));
        retryLoadersButton.setVisible(true);
        retryLoadersButton.setManaged(true);
        refreshLoaderCards();
    }

    // =============================================================
    // CREATE
    // =============================================================

    private void createInstance() {

        if (loaderChecksRunning) {

            statusLabel.setText(
                    Localization.text("createInstance.checkingLoaders")
            );

            return;
        }

        String typedName = nameField.getText().trim();
        String name = typedName.isBlank() ? autoName() : typedName;

        String version =
                versionBox.getValue();

        String loader =
                loaderBox.getValue();

        // ---------------------------------------------------------
        // VALIDATION
        // ---------------------------------------------------------


        if (version == null
                || version.isBlank()) {

            statusLabel.setText(
                    Localization.text("createInstance.validationVersion")
            );

            return;
        }

        if (loader == null
                || loader.isBlank()) {

            statusLabel.setText(
                    Localization.text("createInstance.validationLoader")
            );

            return;
        }

        if (failedLoaders.contains(loader)) {
            statusLabel.setText(Localization.text("createInstance.loaderChecksFailed"));
            retryLoadersButton.setVisible(true);
            retryLoadersButton.setManaged(true);
            return;
        }

        /*
         * Extra safety check: only install a loader that the
         * current version check actually exposed in the UI.
         */
        if ("Babric".equals(loader) && !availableLoaders.contains("Babric")) {
            loaderBox.getSelectionModel().select("Vanilla");
            statusLabel.setText(Localization.text("createInstance.babricUnavailable"));
            return;
        }

        if ("LiteLoader".equals(loader) && !availableLoaders.contains("LiteLoader")) {
            loaderBox.getSelectionModel().select("Vanilla");
            statusLabel.setText(Localization.text("createInstance.liteLoaderUnavailablePrefix") + version + ".");
            return;
        }

        if ("ModLoader".equals(loader) && !availableLoaders.contains("ModLoader")) {
            loaderBox.getSelectionModel().select("Vanilla");
            statusLabel.setText(Localization.text("createInstance.risugamiUnavailablePrefix") + version + ".");
            return;
        }

        if ("NilLoader".equals(loader) && !availableLoaders.contains("NilLoader")) {
            loaderBox.getSelectionModel().select("Vanilla");
            statusLabel.setText(Localization.text("createInstance.nilLoaderUnavailable"));
            return;
        }

        if ("Legacy Fabric".equals(loader) && !availableLoaders.contains("Legacy Fabric")) {
            loaderBox.getSelectionModel().select("Vanilla");
            statusLabel.setText(Localization.text("createInstance.legacyFabricUnavailablePrefix") + version + ".");
            return;
        }

        if ("Ornithe".equals(loader) && !availableLoaders.contains("Ornithe")) {
            loaderBox.getSelectionModel().select("Vanilla");
            statusLabel.setText(Localization.text("createInstance.ornitheUnavailablePrefix") + version + ".");
            return;
        }

        if ("NeoForge".equals(loader) && !availableLoaders.contains("NeoForge")) {
            loaderBox.getSelectionModel().select("Vanilla");
            statusLabel.setText(Localization.text("createInstance.neoForgeUnavailablePrefix") + version + ".");
            return;
        }

        if ("Quilt".equals(loader) && !availableLoaders.contains("Quilt")) {
            loaderBox.getSelectionModel().select("Vanilla");
            statusLabel.setText(Localization.text("createInstance.quiltUnavailablePrefix") + version + ".");
            return;
        }

        if ("VantaLoader".equals(loader)
                && (!availableLoaders.contains("VantaLoader")
                || !VantaLoaderInstaller.supportsMinecraftVersion(version))) {
            loaderBox.getSelectionModel().select("Vanilla");
            statusLabel.setText(Localization.text("createInstance.vantaLoaderUnavailablePrefix") + version + ".");
            return;
        }

        if ("Fabric".equals(loader)) {

            /* The loader was exposed only after the version check. */
            if (!availableLoaders.contains("Fabric")) {

                loaderBox.getSelectionModel()
                        .select("Vanilla");

                statusLabel.setText(
                        Localization.text("createInstance.fabricUnavailablePrefix")
                                + version
                                + "."
                );

                return;
            }
        }

        // ---------------------------------------------------------
        // LOCK UI
        // ---------------------------------------------------------

        createButton.setDisable(true);
        backButton.setDisable(true);
        nameField.setDisable(true);
        versionBox.setDisable(true);
        loaderBox.setDisable(true);

        createButton.setText(
                Localization.text("common.installing")
        );

        statusLabel.setText(
                Localization.text("createInstance.installingPrefix")
                        + version
                        + "..."
        );

        // ---------------------------------------------------------
        // INSTALL
        // ---------------------------------------------------------

        InstanceCreationProgressDialog progressDialog =
                new InstanceCreationProgressDialog(name, version, loader, onCreated);
        progressDialog.show();
        INSTANCE_CREATION_EXECUTOR.execute(() -> {
            try {
                InstanceInstallationProgress.withListener(update ->
                        UiExecutor.shared().dispatchToUi(() -> progressDialog.update(update)), () -> {
                    if ("VantaLoader".equals(loader)) InstanceInstaller.installVantaLoader(name, version);
                    else if ("Fabric".equals(loader)) InstanceInstaller.installFabric(name, version);
                    else if ("Quilt".equals(loader)) InstanceInstaller.installQuilt(name, version);
                    else if ("Ornithe".equals(loader)) InstanceInstaller.installOrnithe(name, version);
                    else if ("Legacy Fabric".equals(loader)) InstanceInstaller.installLegacyFabric(name, version);
                    else if ("Babric".equals(loader)) InstanceInstaller.installBabric(name, version);
                    else if ("NilLoader".equals(loader)) InstanceInstaller.installNilLoader(name, version);
                    else if ("LiteLoader".equals(loader)) InstanceInstaller.installLiteLoader(name, version);
                    else if ("ModLoader".equals(loader)) InstanceInstaller.installModLoader(name, version);
                    else if ("Rift".equals(loader)) InstanceInstaller.installRift(name, version);
                    else if ("Stein".equals(loader)) InstanceInstaller.installSteinLoader(name, version);
                    else if ("NeoForge".equals(loader)) InstanceInstaller.installNeoForge(name, version);
                    else if ("Forge".equals(loader)) InstanceInstaller.installForge(name, version);
                    else InstanceInstaller.installVanilla(name, version);
                });
                TelemetryService.track("feature_instance_created");
                UiExecutor.shared().dispatchToUi(() -> {
                    progressDialog.complete();
                    statusLabel.setText(Localization.text("createInstance.created"));
                });
            } catch (Throwable ex) {
                ex.printStackTrace();
                UiExecutor.shared().dispatchToUi(() -> {
                    progressDialog.fail(ex.getMessage());
                    createButton.setDisable(false);
                    backButton.setDisable(false);
                    nameField.setDisable(false);
                    versionBox.setDisable(false);
                    loaderBox.setDisable(false);
                    createButton.setText(Localization.text("common.createInstance"));
                    statusLabel.setText(ex.getMessage() != null ? ex.getMessage()
                            : Localization.text("createInstance.createFailed"));
                });
            }
        });

    }
}

