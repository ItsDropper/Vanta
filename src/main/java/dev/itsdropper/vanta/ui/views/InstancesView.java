package dev.itsdropper.vanta.ui.views;

import dev.itsdropper.vanta.ui.Localization;
import dev.itsdropper.vanta.ui.ThemeManager;
import dev.itsdropper.vanta.ui.async.UiExecutor;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.stage.Popup;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.stage.FileChooser;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import dev.itsdropper.vanta.launcher.instance.InstanceManager;
import dev.itsdropper.vanta.launcher.instance.InstanceInstaller;
import dev.itsdropper.vanta.launcher.instance.InstanceInstallationProgress;
import dev.itsdropper.vanta.launcher.instance.MinecraftVersionResolver;
import dev.itsdropper.vanta.launcher.instance.LoaderCompatibilityService;
import dev.itsdropper.vanta.launcher.instance.InstanceBackupService;
import dev.itsdropper.vanta.launcher.instance.VPackService;
import dev.itsdropper.vanta.launcher.instance.InstanceRecoveryService;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.service.LaunchService;
import dev.itsdropper.vanta.launcher.service.ModrinthService;
import dev.itsdropper.vanta.launcher.service.InstanceUsageManager;
import dev.itsdropper.vanta.launcher.service.MultiLaunchService;
import dev.itsdropper.vanta.launcher.service.InstanceLibraryStore;
import dev.itsdropper.vanta.ui.components.IconView;
import dev.itsdropper.vanta.ui.components.InstanceCard;
import dev.itsdropper.vanta.ui.VantaUI;
import dev.itsdropper.vanta.ui.components.PageHeader;
import dev.itsdropper.vanta.ui.LauncherSettings;
import dev.itsdropper.vanta.ui.kit.Badge;
import dev.itsdropper.vanta.ui.kit.Chip;
import dev.itsdropper.vanta.ui.kit.CoverArt;
import dev.itsdropper.vanta.ui.kit.IconButton;
import dev.itsdropper.vanta.ui.kit.LoaderTheme;
import dev.itsdropper.vanta.ui.kit.SearchField;
import dev.itsdropper.vanta.ui.kit.SegmentedControl;
import dev.itsdropper.vanta.telemetry.TelemetryService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The instance library: a toolbar (search, sort, view mode, loader filter)
 * over art-led cards in a grid, or a dense list.
 */
public class InstancesView extends VBox {

    private static final String SORT_NAME = "Name (A–Z)";
    private static final String SORT_RECENT = "Recently played";
    private static final String SORT_PLAYED = "Most played";
    private static final String SORT_VERSION = "Version (newest)";
    private static final String SORT_LOADER = "Loader";

    private static final double GRID_GAP = 16;
    private static final double GRID_MIN_CARD = 300;
    private static final int INSTANCE_PAGE_SIZE = 48;

    private static final String ALL_INSTANCES = "All instances";
    private static final String FAVORITES_ONLY = "Favorites";
    private static final String GROUP_PREFIX = "Group: ";

    private final MultiLaunchService launchService;
    private final InstanceLibraryStore libraryStore = InstanceLibraryStore.shared();
    private final ComboBox<String> organizationFilter = new ComboBox<>();
    private String organizationFilterValue = ALL_INSTANCES;

    private final VBox instanceList;
    private final Label statusLabel;
    private final Badge countLabel;
    private Button backupButton;
    private Button refreshButton;

    private final Consumer<Instance> onInstanceSettings;
    private final Runnable onCreateInstance;

    private final TextField searchField;
    private final SegmentedControl<String> sortControl;
    private final SegmentedControl<InstanceCard.Layout> viewControl;
    private final Chip reverseChip;
    private final FlowPane loaderChips;
    private final ToggleGroup loaderGroup = new ToggleGroup();
    private final VBox toolbarBox;
    private final StackPane detailHost;
    private final List<InstanceCard> shownCards = new ArrayList<>();
    private final Map<String, String> searchableText = new java.util.HashMap<>();
    private final Map<String, String> groupById = new java.util.HashMap<>();
    private final Set<String> favoriteIds = new java.util.HashSet<>();
    private List<Instance> filteredInstances = List.of();
    private Pane renderedContainer;
    private Button loadMoreButton;
    private int renderedInstanceCount;
    private String selectedId;
    private String loaderFilter = "";
    private boolean rebuildingChips;

    private List<Instance> loadedInstances =
            List.of();

    // Only the newest scan may replace the visible instance list.
    private long refreshRequestId;
    private final Set<String> versionUpdatesInProgress = ConcurrentHashMap.newKeySet();

    public InstancesView(
            MultiLaunchService launchService,
            Runnable onCreateInstance,
            Consumer<Instance> onInstanceSettings
    ) {
        this(launchService, onCreateInstance, onInstanceSettings, false);
    }

    public InstancesView(
            MultiLaunchService launchService,
            Runnable onCreateInstance,
            Consumer<Instance> onInstanceSettings,
            boolean screenshotPreview
    ) {
        this.launchService = launchService;
        this.onInstanceSettings = onInstanceSettings;
        this.onCreateInstance = onCreateInstance;

        getStyleClass().addAll("page", "instances-page");
        dev.itsdropper.vanta.ui.ResponsiveLayout.bindPagePadding(this);
        setSpacing(20);

        // Actions stay buttons so the menu can mirror them.
        backupButton = new Button(Localization.text("instances.backup"));
        backupButton.setAccessibleText(Localization.text("instances.backupAccessible"));
        backupButton.setTooltip(new Tooltip(Localization.text("instances.backupHelp")));
        backupButton.setOnAction(event -> backUpInstance());

        Button restoreButton = new Button(Localization.text("instances.restore"));
        restoreButton.setAccessibleText(Localization.text("instances.restoreAccessible"));
        restoreButton.setTooltip(new Tooltip(Localization.text("instances.restoreHelp")));
        restoreButton.setOnAction(event -> restoreInstanceBackup());

        Button verifyBackupButton = new Button(Localization.text("instances.verifyBackup"));
        verifyBackupButton.setAccessibleText(Localization.text("instances.verifyAccessible"));
        verifyBackupButton.setTooltip(new Tooltip(Localization.text("instances.verifyHelp")));
        verifyBackupButton.setOnAction(event -> verifyInstanceBackup());

        Button exportVPackButton = new Button(Localization.text("instances.exportVPack"));
        exportVPackButton.setAccessibleText(Localization.text("instances.exportVPackAccessible"));
        exportVPackButton.setTooltip(new Tooltip(Localization.text("instances.exportVPackHelp")));
        exportVPackButton.setOnAction(event -> exportVPack());

        Button importVPackButton = new Button(Localization.text("instances.importVPack"));
        importVPackButton.setAccessibleText(Localization.text("instances.importVPackAccessible"));
        importVPackButton.setTooltip(new Tooltip(Localization.text("instances.importVPackHelp")));
        importVPackButton.setOnAction(event -> importVPack());

        Button recoveryButton = new Button(Localization.text("instances.recovery"));
        recoveryButton.getStyleClass().add("vanta-button-secondary");
        recoveryButton.setAccessibleText(Localization.text("instances.recoveryAccessible"));
        recoveryButton.setTooltip(new Tooltip(Localization.text("instances.recoveryHelp")));
        recoveryButton.setOnAction(event -> manageRecoveryPoints(recoveryButton));

        ContextMenu transferMenu = new ContextMenu(
                mirrorAsMenuItem(backupButton),
                mirrorAsMenuItem(restoreButton),
                mirrorAsMenuItem(verifyBackupButton),
                mirrorAsMenuItem(recoveryButton),
                new SeparatorMenuItem(),
                mirrorAsMenuItem(exportVPackButton),
                mirrorAsMenuItem(importVPackButton)
        );
        ThemeManager.apply(transferMenu);
        IconButton transferButton = new IconButton(IconView.Type.MORE,
                "Backup and transfer actions", IconButton.Style.SECONDARY);
        transferButton.setTooltip(new Tooltip("Backup, restore and transfer"));
        transferButton.setOnAction(event -> transferMenu.show(transferButton, Side.BOTTOM, 0, 6));

        Button galleryButton = new Button(Localization.text("screenshots.gallery"));
        galleryButton.getStyleClass().add("vanta-button-secondary");
        galleryButton.setAccessibleText(Localization.text("screenshots.galleryAccessible"));
        galleryButton.setTooltip(new Tooltip(Localization.text("screenshots.galleryHelp")));
        galleryButton.setOnAction(event -> ScreenshotGalleryDialog.open(
                getScene() == null ? null : getScene().getWindow(),
                loadedInstances));

        Button templatesButton = new Button(Localization.text("instances.templates"));
        templatesButton.setGraphic(IconView.create(IconView.Type.PACKAGE, 16));
        templatesButton.getStyleClass().add("vanta-button-secondary");
        templatesButton.setAccessibleText(Localization.text("instances.templatesAccessible"));
        templatesButton.setTooltip(new Tooltip(Localization.text("instances.templatesHelp")));
        templatesButton.setOnAction(event -> InstanceTemplatesDialog.open(
                getScene() == null ? null : getScene().getWindow(),
                loadedInstances,
                selectedId,
                launchService,
                this::refresh));

        Button createButton = new Button(Localization.text("common.createInstance"));
        createButton.setGraphic(IconView.create(IconView.Type.PLUS, 16));
        createButton.getStyleClass().add("vanta-button-primary");
        createButton.setAccessibleText(Localization.text("instances.createAccessible"));
        createButton.setTooltip(new Tooltip("Create a new Minecraft instance"));
        createButton.setOnAction(event -> onCreateInstance.run());

        countLabel = Badge.mono(Localization.text("instances.countZero"));
        countLabel.getStyleClass().add("instances-count");

        PageHeader header = new PageHeader(
                "Instances",
                "Manage your Minecraft installations.",
                "page-title",
                "page-subtitle",
                countLabel,
                transferButton,
                galleryButton,
                templatesButton,
                createButton
        );

        // ---------------------------------------------------------- toolbar
        SearchField search = new SearchField(Localization.text("instances.searchPrompt"));
        searchField = search.textField();
        searchField.setAccessibleText(Localization.text("instances.searchAccessible"));
        search.setMinWidth(200);
        search.setPrefWidth(360);
        search.textProperty().addListener((observable, oldValue, newValue) -> filterInstances(newValue));

        Map<String, String> sortLabels = new LinkedHashMap<>();
        sortLabels.put(SORT_NAME, Localization.text("instances.sortName"));
        sortLabels.put(SORT_RECENT, Localization.text("instances.sortRecent"));
        sortLabels.put(SORT_PLAYED, Localization.text("instances.sortPlayed"));
        sortLabels.put(SORT_VERSION, Localization.text("instances.sortVersion"));
        sortLabels.put(SORT_LOADER, Localization.text("instances.sortLoader"));
        sortControl = new SegmentedControl<>(List.copyOf(sortLabels.keySet()), sortLabels::get, SORT_NAME);
        sortControl.setAccessibleText(Localization.text("instances.sortAccessible"));
        Tooltip.install(sortControl, new Tooltip(Localization.text("instances.sortHelp")));
        sortControl.valueProperty().addListener((observable, was, is) -> filterInstances(searchField.getText()));

        viewControl = new SegmentedControl<>(
                List.of(InstanceCard.Layout.GRID, InstanceCard.Layout.LIST),
                layout -> layout == InstanceCard.Layout.GRID
                        ? Localization.text("instances.viewGrid")
                        : Localization.text("instances.viewList"),
                LauncherSettings.isCompactInstancesEnabled()
                        ? InstanceCard.Layout.LIST : InstanceCard.Layout.GRID);
        viewControl.setAccessibleText(Localization.text("instances.viewAccessible"));
        viewControl.valueProperty().addListener((observable, was, is) -> filterInstances(searchField.getText()));

        refreshButton = new Button(Localization.text("common.refresh"));
        refreshButton.getStyleClass().add("vanta-button-secondary");
        refreshButton.setAccessibleText(Localization.text("instances.refreshAccessible"));
        refreshButton.setTooltip(new Tooltip(Localization.text("instances.refreshTooltip")));
        refreshButton.setOnAction(event -> refresh());

        organizationFilter.setPromptText("Organize");
        organizationFilter.setMinWidth(150);
        organizationFilter.setOnAction(event -> {
            String selected = organizationFilter.getValue();
            organizationFilterValue = selected == null ? ALL_INSTANCES : selected;
            filterInstances(searchField.getText());
        });

        FlowPane controls = new FlowPane(8, 8, search, sortControl, viewControl,
                organizationFilter, refreshButton);
        controls.setAlignment(Pos.CENTER_LEFT);
        controls.setRowValignment(javafx.geometry.VPos.CENTER);
        controls.getStyleClass().add("instances-controls");

        loaderChips = new FlowPane(8, 8);
        loaderChips.setAlignment(Pos.CENTER_LEFT);
        loaderChips.getStyleClass().add("instances-chips");
        reverseChip = new Chip(Localization.text("instances.reverse"));
        reverseChip.setAccessibleText(Localization.text("instances.reverseAccessible"));
        reverseChip.selectedProperty().addListener((observable, was, is) -> filterInstances(searchField.getText()));
        loaderGroup.selectedToggleProperty().addListener((observable, was, is) -> {
            if (rebuildingChips) {
                return;
            }
            if (is == null) {
                // Keep one chip selected: clicking the active chip returns to All.
                if (!loaderGroup.getToggles().isEmpty()) {
                    loaderGroup.selectToggle(loaderGroup.getToggles().get(0));
                }
                return;
            }
            loaderFilter = is.getUserData() == null ? "" : is.getUserData().toString();
            filterInstances(searchField.getText());
        });

        toolbarBox = new VBox(12, controls, loaderChips);
        toolbarBox.getStyleClass().add("instances-toolbar");
        toolbarBox.setVisible(false);
        toolbarBox.setManaged(false);

        // ------------------------------------------------------------- list
        instanceList = new VBox(0);
        instanceList.getStyleClass().add("instance-list");
        instanceList.setAlignment(Pos.TOP_CENTER);
        instanceList.setFillWidth(true);

        ScrollPane scrollPane = new ScrollPane(instanceList);
        scrollPane.setFitToWidth(true);
        scrollPane.setFitToHeight(false);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scrollPane.getStyleClass().add("instances-scroll");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        statusLabel = new Label(Localization.text("instances.scanning"));
        statusLabel.getStyleClass().add("instances-status");

        detailHost = new StackPane();
        detailHost.setMinWidth(InstanceDetailPanel.WIDTH);
        detailHost.setPrefWidth(InstanceDetailPanel.WIDTH);
        detailHost.setMaxWidth(InstanceDetailPanel.WIDTH);
        detailHost.setAlignment(Pos.TOP_CENTER);
        detailHost.getStyleClass().add("instance-detail-host");
        detailHost.setVisible(false);
        detailHost.setManaged(false);
        HBox body = new HBox(18, scrollPane, detailHost);
        HBox.setHgrow(scrollPane, Priority.ALWAYS);
        VBox.setVgrow(body, Priority.ALWAYS);

        getChildren().addAll(header, toolbarBox, body, statusLabel);

        launchService.addStateListener(this::onLaunchStateChanged);

        if (screenshotPreview) {
            countLabel.setText(Localization.text("instances.library"));
            statusLabel.setText(Localization.text("instances.previewNotice"));
            statusLabel.setVisible(false);
            statusLabel.setManaged(false);
            try {
                loadedInstances = List.of(
                        new Instance("preview-vanta", "Vanta Client", "1.21.11", "fabric", "0.18.1",
                                java.nio.file.Path.of("preview", "vanta-client")),
                        new Instance("preview-survival", "Survival", "1.21.4", "fabric", "0.16.9",
                                java.nio.file.Path.of("preview", "survival")),
                        new Instance("preview-pvp", "PvP", "1.8.9", "forge", "11.15.1",
                                java.nio.file.Path.of("preview", "pvp")),
                        new Instance("preview-vanilla", "Vanilla", "1.20.1", "vanilla", "",
                                java.nio.file.Path.of("preview", "vanilla")));
                rebuildSearchIndex();
                updateCount(loadedInstances.size());
                rebuildLoaderChips();
                rebuildOrganizationFilter();
                filterInstances("");
            } catch (RuntimeException ex) {
                loadedInstances = List.of();
                instanceList.getChildren().setAll(createEmptyState());
            }
        } else {
            refresh();
        }
    }

    public List<Instance> getLoadedInstances() {
        return List.copyOf(loadedInstances);
    }

    // =============================================================
    // REFRESH
    // =============================================================

    public void refresh() {

        long requestId = ++refreshRequestId;
        statusLabel.setText(Localization.text("instances.scanning"));
        refreshButton.setText(Localization.text("instances.refreshing"));
        refreshButton.setDisable(true);

        UiExecutor.shared().execute(() -> {
            List<Instance> instances;
            try {
                instances = InstanceManager.discoverInstances();
            } catch (Throwable ex) {
                ex.printStackTrace();
                UiExecutor.shared().dispatchToUi(() -> {
                    if (requestId != refreshRequestId) return;
                    // A failed rescan must not erase the last successfully loaded list.
                    refreshButton.setText(Localization.text("common.refresh"));
                    refreshButton.setDisable(false);
                    statusLabel.setText(loadedInstances.isEmpty()
                            ? Localization.text("instances.scanFailed")
                            : Localization.text("instances.refreshFailed"));
                });
                return;
            }

            UiExecutor.shared().dispatchToUi(() -> {
                if (requestId != refreshRequestId) return;

                refreshButton.setText(Localization.text("common.refresh"));
                refreshButton.setDisable(false);
                loadedInstances = List.copyOf(instances);
                rebuildSearchIndex();
                updateCount(loadedInstances.size());
                rebuildLoaderChips();
                rebuildOrganizationFilter();

                boolean hasInstances = !loadedInstances.isEmpty();
                toolbarBox.setVisible(hasInstances);
                toolbarBox.setManaged(hasInstances);

                if (loadedInstances.isEmpty()) {
                    instanceList.getChildren().setAll(createEmptyState());
                    statusLabel.setText("No Vanta instances found. Scanned: "
                            + dev.itsdropper.vanta.launcher.MinecraftLocator.getInstancesDirectory()
                                    .toAbsolutePath().normalize());
                    return;
                }

                // Re-apply the current query instead of unexpectedly clearing it
                // after rename, duplicate, icon change, or manual refresh.
                filterInstances(searchField.getText());
            });
        });

    }

    /** One chip per loader present in the library, plus All. */
    private void rebuildLoaderChips() {
        rebuildingChips = true;
        try {
            loaderChips.getChildren().clear();
            loaderGroup.getToggles().clear();
            Map<String, String> loaders = new LinkedHashMap<>();
            for (Instance instance : loadedInstances) {
                loaders.putIfAbsent(LoaderTheme.key(instance.getLoader()), LoaderTheme.label(instance.getLoader()));
            }
            if (!loaders.containsKey(loaderFilter)) {
                loaderFilter = "";
            }
            if (loaders.size() > 1) {
                addLoaderChip(Localization.text("instances.filterAll"), "");
                loaders.forEach((key, label) -> addLoaderChip(label, key));
                for (var toggle : loaderGroup.getToggles()) {
                    if (loaderFilter.equals(toggle.getUserData() == null ? "" : toggle.getUserData().toString())) {
                        loaderGroup.selectToggle(toggle);
                    }
                }
            } else {
                loaderFilter = "";
            }
            loaderChips.getChildren().add(reverseChip);
        } finally {
            rebuildingChips = false;
        }
    }

    private void addLoaderChip(String label, String key) {
        Chip chip = new Chip(label);
        chip.setUserData(key);
        chip.setToggleGroup(loaderGroup);
        loaderChips.getChildren().add(chip);
    }

    private void manageRecoveryPoints(Button actionButton) {
        if (loadedInstances.isEmpty()) {
            statusLabel.setText(Localization.text("instances.noRecovery"));
            return;
        }

        List<String> instanceLabels = loadedInstances.stream()
                .map(instance -> instance.getName() + " · Minecraft " + instance.getMinecraftVersion()
                        + " · " + instance.getDisplayLoader() + " [" + instance.getId() + "]")
                .toList();
        ChoiceDialog<String> instanceChooser = new ChoiceDialog<>(instanceLabels.get(0), instanceLabels);
        instanceChooser.setTitle(Localization.text("instances.recoveryTitle"));
        instanceChooser.setHeaderText(Localization.text("instances.chooseInstance"));
        instanceChooser.setContentText(Localization.text("instances.instanceLabel"));
        String selectedLabel = instanceChooser.showAndWait().orElse(null);
        if (selectedLabel == null) return;

        int selectedIndex = instanceLabels.indexOf(selectedLabel);
        if (selectedIndex < 0 || selectedIndex >= loadedInstances.size()) return;
        Instance selected = loadedInstances.get(selectedIndex);
        LaunchService.LaunchState launchState = launchService.getState(selected);
        if (launchState == LaunchService.LaunchState.PREPARING
                || launchState == LaunchService.LaunchState.STARTING
                || launchState == LaunchService.LaunchState.RUNNING
                || launchState == LaunchService.LaunchState.CLOSING) {
            new Alert(Alert.AlertType.WARNING,
                    Localization.text("instances.waitStopped"))
                    .showAndWait();
            return;
        }

        ChoiceDialog<String> actionChooser = new ChoiceDialog<>(
                "Create recovery point", List.of("Create recovery point", "Restore a recovery point"));
        actionChooser.setTitle(Localization.text("instances.recoveryTitle"));
        actionChooser.setHeaderText(selected.getName());
        actionChooser.setContentText(Localization.text("instances.chooseOperation"));
        String action = actionChooser.showAndWait().orElse(null);
        if (action == null) return;

        actionButton.setDisable(true);
        if (action.equals("Create recovery point")) {
            statusLabel.setText(Localization.text("instances.creatingRecoveryPrefix") + selected.getName() + "…");
            UiExecutor.shared().execute(() -> {
                try {
                    int recoveredTransactions =
                            InstanceRecoveryService.recoverInterruptedRestores(selected);
                    InstanceRecoveryService.RecoveryPoint point =
                            InstanceRecoveryService.createRecoveryPoint(selected, "Manual recovery point");
                    UiExecutor.shared().dispatchToUi(() -> {
                        actionButton.setDisable(false);
                        if (recoveredTransactions > 0) {
                            new Alert(Alert.AlertType.INFORMATION,
                                    "Vanta reconciled " + recoveredTransactions
                                            + " interrupted recovery transaction"
                                            + (recoveredTransactions == 1 ? "" : "s")
                                            + " before creating this point. Any incomplete restore was rolled back.")
                                    .show();
                        }
                        statusLabel.setText(Localization.text("instances.recoveryCreatedPrefix") + point.id());
                        new Alert(Alert.AlertType.INFORMATION,
                                "Recovery point created.\n\n"
                                        + "Files: " + point.fileCount() + "\n"
                                        + "Expanded size: " + String.format(Locale.ROOT, "%.2f MiB",
                                        point.expandedBytes() / (1024.0 * 1024.0)) + "\n"
                                        + "Retention: latest five recovery points per instance.\n\n"
                                        + "Worlds, screenshots, logs, and instance settings were not included.")
                                .show();
                    });
                } catch (Throwable failure) {
                    UiExecutor.shared().dispatchToUi(() -> {
                        actionButton.setDisable(false);
                        String message = failure.getMessage() == null
                                ? failure.getClass().getSimpleName() : failure.getMessage();
                        statusLabel.setText(Localization.text("instances.recoveryCreateFailedPrefix") + message);
                        new Alert(Alert.AlertType.ERROR, "Could not create recovery point.\n\n" + message).show();
                    });
                }
            });
            return;
        }

        statusLabel.setText(Localization.text("instances.loadingRecoveryHistory"));
        UiExecutor.shared().execute(() -> {
            try {
                int recoveredTransactions =
                        InstanceRecoveryService.recoverInterruptedRestores(selected);
                List<InstanceRecoveryService.RecoveryPoint> points =
                        InstanceRecoveryService.listRecoveryPoints(selected);
                UiExecutor.shared().dispatchToUi(() -> {
                    if (recoveredTransactions > 0) {
                        new Alert(Alert.AlertType.INFORMATION,
                                "Vanta reconciled " + recoveredTransactions
                                        + " interrupted recovery transaction"
                                        + (recoveredTransactions == 1 ? "" : "s")
                                        + ". Any incomplete restore was rolled back before its temporary files were removed.")
                                .show();
                    }
                    if (points.isEmpty()) {
                        actionButton.setDisable(false);
                        statusLabel.setText(Localization.text("instances.noRecoveryPointsPrefix") + selected.getName() + ".");
                        new Alert(Alert.AlertType.INFORMATION,
                                "This instance has no valid recovery points yet.").show();
                        return;
                    }

                    List<String> labels = points.stream()
                            .map(point -> java.time.Instant.ofEpochMilli(point.createdAtEpochMillis())
                                    + " · " + point.reason() + " · " + point.fileCount() + " files")
                            .toList();
                    ChoiceDialog<String> pointChooser = new ChoiceDialog<>(labels.get(0), labels);
                    pointChooser.setTitle(Localization.text("instances.restorePoint"));
                    pointChooser.setHeaderText(Localization.text("instances.chooseRecoveryPointPrefix") + selected.getName());
                    pointChooser.setContentText(Localization.text("instances.recoveryPointLabel"));
                    String chosen = pointChooser.showAndWait().orElse(null);
                    if (chosen == null) {
                        actionButton.setDisable(false);
                        return;
                    }

                    int pointIndex = labels.indexOf(chosen);
                    if (pointIndex < 0 || pointIndex >= points.size()) {
                        actionButton.setDisable(false);
                        return;
                    }
                    InstanceRecoveryService.RecoveryPoint point = points.get(pointIndex);
                    Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION,
                            "Recovery point: " + point.id() + "\n"
                                    + "Reason: " + point.reason() + "\n"
                                    + "Files: " + point.fileCount() + "\n"
                                    + "Expanded size: " + String.format(Locale.ROOT, "%.2f MiB",
                                    point.expandedBytes() / (1024.0 * 1024.0)) + "\n\n"
                                    + "This will replace the instance's current mods, config, resourcepacks, shaderpacks, and imported loader profiles "
                                    + "with the selected recovery point.\n\n"
                                    + "Worlds, screenshots, options, and instance metadata are not changed.\n\n"
                                    + "Vanta stages the replacement and attempts rollback if publication fails.");
                    confirmation.setTitle(Localization.text("instances.confirmRecovery"));
                    confirmation.setHeaderText(Localization.text("instances.restorePrefix") + point.id() + "?");
                    if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
                        actionButton.setDisable(false);
                        return;
                    }

                    statusLabel.setText(Localization.text("instances.restoringPoint"));
                    UiExecutor.shared().execute(() -> {
                        try {
                            InstanceRecoveryService.restoreRecoveryPoint(selected, point.id());
                            UiExecutor.shared().dispatchToUi(() -> {
                                actionButton.setDisable(false);
                                statusLabel.setText(Localization.text("instances.recoveryRestoredPrefix") + selected.getName() + ".");
                                new Alert(Alert.AlertType.INFORMATION,
                                        "Recovery completed.\n\n"
                                                + "Mods, configs, resource packs, and shader packs were restored. "
                                                + "Worlds and other user data were left untouched.").show();
                            });
                        } catch (Throwable failure) {
                            UiExecutor.shared().dispatchToUi(() -> {
                                actionButton.setDisable(false);
                                String message = failure.getMessage() == null
                                        ? failure.getClass().getSimpleName() : failure.getMessage();
                                statusLabel.setText(Localization.text("instances.recoveryFailedPrefix") + message);
                                new Alert(Alert.AlertType.ERROR,
                                        "Recovery failed. Vanta attempted to roll back any published directories.\n\n"
                                                + message).show();
                            });
                        }
                    });
                });
            } catch (Throwable failure) {
                UiExecutor.shared().dispatchToUi(() -> {
                    actionButton.setDisable(false);
                    String message = failure.getMessage() == null
                            ? failure.getClass().getSimpleName() : failure.getMessage();
                    statusLabel.setText(Localization.text("instances.recoveryHistoryFailedPrefix") + message);
                    new Alert(Alert.AlertType.ERROR, "Could not load recovery history.\n\n" + message).show();
                });
            }
        });
    }

    private void verifyInstanceBackup() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(Localization.text("instances.verifyTitle"));
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("ZIP backups (*.zip)", "*.zip"));
        java.io.File archive = chooser.showOpenDialog(
                getScene() == null ? null : getScene().getWindow());
        if (archive == null) return;

        backupButton.setDisable(true);
        statusLabel.setText(Localization.text("instances.verifyingBackup"));
        UiExecutor.shared().execute(() -> {
            try {
                InstanceBackupService.BackupVerification report =
                        InstanceBackupService.verifyBackup(archive.toPath());
                UiExecutor.shared().dispatchToUi(() -> {
                    backupButton.setDisable(false);
                    String size = String.format(Locale.ROOT, "%.2f GiB",
                            report.expandedBytes() / (1024.0 * 1024.0 * 1024.0));
                    statusLabel.setText(Localization.text("instances.backupVerifiedPrefix") + archive.getName()
                            + " · " + report.entryCount() + " entries");
                    Alert success = new Alert(Alert.AlertType.INFORMATION,
                            "Archive integrity checks passed.\n\n"
                                    + "Instance: " + report.instanceName() + "\n"
                                    + "Minecraft: " + report.minecraftVersion() + "\n"
                                    + "Loader: " + report.loader() + "\n"
                                    + "Entries: " + report.entryCount() + "\n"
                                    + "Expanded size: " + size + "\n\n"
                                    + "This verifies archive structure and CRC integrity; it does not prove that every game dependency is present or that Minecraft will launch.");
                    success.setTitle(Localization.text("instances.backupVerified"));
                    success.setHeaderText(archive.getName());
                    success.show();
                });
            } catch (Throwable failure) {
                UiExecutor.shared().dispatchToUi(() -> {
                    backupButton.setDisable(false);
                    String message = failure.getMessage() == null
                            ? failure.getClass().getSimpleName() : failure.getMessage();
                    statusLabel.setText(Localization.text("instances.backupVerifyFailedPrefix") + message);
                    new Alert(Alert.AlertType.ERROR,
                            "Vanta could not verify this backup.\n\n" + message).show();
                });
            }
        });
    }

    private void exportVPack() {
        if (loadedInstances.isEmpty()) {
            statusLabel.setText(Localization.text("instances.noneToBackup"));
            return;
        }

        List<String> labels = loadedInstances.stream()
                .map(instance -> instance.getName() + " · Minecraft " + instance.getMinecraftVersion()
                        + " · " + instance.getDisplayLoader() + " [" + instance.getId() + "]")
                .toList();
        ChoiceDialog<String> chooser = new ChoiceDialog<>(labels.get(0), labels);
        chooser.setTitle(Localization.text("instances.exportVPackTitle"));
        chooser.setHeaderText(Localization.text("instances.chooseVPackInstance"));
        chooser.setContentText(Localization.text("instances.instanceLabel"));
        String selectedLabel = chooser.showAndWait().orElse(null);
        if (selectedLabel == null) return;
        int selectedIndex = labels.indexOf(selectedLabel);
        if (selectedIndex < 0 || selectedIndex >= loadedInstances.size()) return;
        Instance selected = loadedInstances.get(selectedIndex);

        if (launchService.isRunning(selected)) {
            new Alert(Alert.AlertType.WARNING, Localization.text("instances.vpackStopFirst")).showAndWait();
            return;
        }

        VPackService.Options defaults = VPackService.Options.defaults();
        CheckBox mods = new CheckBox(Localization.text("instances.vpackMods"));
        CheckBox worlds = new CheckBox(Localization.text("instances.vpackWorlds"));
        CheckBox configs = new CheckBox(Localization.text("instances.vpackConfigs"));
        CheckBox resourcePacks = new CheckBox(Localization.text("instances.vpackResourcePacks"));
        CheckBox shaderPacks = new CheckBox(Localization.text("instances.vpackShaderPacks"));
        CheckBox screenshots = new CheckBox(Localization.text("instances.vpackScreenshots"));
        CheckBox gameSettings = new CheckBox(Localization.text("instances.vpackGameSettings"));
        CheckBox otherFiles = new CheckBox(Localization.text("instances.vpackOtherFiles"));
        mods.setSelected(defaults.mods());
        worlds.setSelected(defaults.worlds());
        configs.setSelected(defaults.configs());
        resourcePacks.setSelected(defaults.resourcePacks());
        shaderPacks.setSelected(defaults.shaderPacks());
        screenshots.setSelected(defaults.screenshots());
        gameSettings.setSelected(defaults.gameSettings());
        otherFiles.setSelected(defaults.otherFiles());

        VBox selection = new VBox(10,
                new Label(Localization.text("instances.vpackSelectionDescription")),
                mods, worlds, configs, resourcePacks, shaderPacks, screenshots, gameSettings, otherFiles);
        selection.setPrefWidth(360);
        Dialog<ButtonType> selectionDialog = new Dialog<>();
        selectionDialog.setTitle(Localization.text("instances.exportVPackTitle"));
        selectionDialog.setHeaderText(Localization.text("instances.vpackChooseContent"));
        selectionDialog.getDialogPane().setContent(selection);
        selectionDialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        if (selectionDialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;

        VPackService.Options options = new VPackService.Options(
                mods.isSelected(), worlds.isSelected(), configs.isSelected(),
                resourcePacks.isSelected(), shaderPacks.isSelected(), screenshots.isSelected(),
                gameSettings.isSelected(), otherFiles.isSelected());

        FileChooser saveChooser = new FileChooser();
        saveChooser.setTitle(Localization.text("instances.saveVPack"));
        saveChooser.setInitialFileName(safeFileName(selected.getName()) + ".vpack");
        saveChooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Vanta instance pack (*.vpack)", "*.vpack"));
        java.io.File selectedFile = saveChooser.showSaveDialog(getScene() == null ? null : getScene().getWindow());
        if (selectedFile == null) return;
        java.nio.file.Path output = selectedFile.toPath();
        if (!output.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".vpack")) {
            output = output.resolveSibling(output.getFileName() + ".vpack");
        }
        final java.nio.file.Path destination = output;

        backupButton.setDisable(true);
        statusLabel.setText(Localization.text("instances.vpackExporting") + selected.getName() + "…");
        UiExecutor.shared().execute(() -> {
            try {
                VPackService.createVPack(selected, destination, options);
                UiExecutor.shared().dispatchToUi(() -> {
                    backupButton.setDisable(false);
                    statusLabel.setText(Localization.text("instances.vpackExported") + destination.getFileName());
                    new Alert(Alert.AlertType.INFORMATION,
                            Localization.text("instances.vpackExportSuccess"))
                            .show();
                });
            } catch (Throwable failure) {
                UiExecutor.shared().dispatchToUi(() -> {
                    backupButton.setDisable(false);
                    String message = failure.getMessage() == null
                            ? failure.getClass().getSimpleName() : failure.getMessage();
                    statusLabel.setText(Localization.text("instances.vpackFailed") + message);
                    new Alert(Alert.AlertType.ERROR,
                            Localization.text("instances.vpackExportFailed") + "\n\n" + message).show();
                });
            }
        });
    }

    private void importVPack() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(Localization.text("instances.importVPackTitle"));
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Vanta instance packs (*.vpack)", "*.vpack"));
        java.io.File archive = chooser.showOpenDialog(getScene() == null ? null : getScene().getWindow());
        if (archive == null) return;

        backupButton.setDisable(true);
        statusLabel.setText(Localization.text("instances.vpackValidating"));
        UiExecutor.shared().execute(() -> {
            try {
                VPackService.Verification verification = VPackService.verifyVPack(archive.toPath());
                UiExecutor.shared().dispatchToUi(() -> {
                    String included = verification.includedCategories().stream()
                            .sorted()
                            .map(this::vpackCategoryLabel)
                            .collect(java.util.stream.Collectors.joining(", "));
                    String expandedSize = verification.expandedBytes() >= 1024L * 1024 * 1024
                            ? String.format(Locale.ROOT, "%.2f GiB",
                                    verification.expandedBytes() / (1024.0 * 1024 * 1024))
                            : String.format(Locale.ROOT, "%.2f MiB",
                                    verification.expandedBytes() / (1024.0 * 1024));
                    String details = Localization.text("instances.vpackPreviewDetails")
                            + "\n\n" + Localization.text("instances.vpackPreviewSource") + verification.instanceName()
                            + "\nMinecraft: " + verification.minecraftVersion()
                            + "\nLoader: " + verification.loader()
                            + "\nFiles: " + verification.entryCount()
                            + "\nExpanded size: " + expandedSize
                            + "\nIncluded: " + included;
                    Alert preview = new Alert(Alert.AlertType.INFORMATION, details,
                            ButtonType.OK, ButtonType.CANCEL);
                    preview.setTitle(Localization.text("instances.vpackPreviewTitle"));
                    preview.setHeaderText(Localization.text("instances.vpackPreviewHeader"));
                    if (preview.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
                        backupButton.setDisable(false);
                        statusLabel.setText(Localization.text("instances.vpackImportCancelled"));
                        return;
                    }

                    String suggestedName = archive.getName().replaceFirst("(?i)\\.vpack$", "") + " (Imported)";
                    TextInputDialog nameDialog = new TextInputDialog(suggestedName);
                    nameDialog.setTitle(Localization.text("instances.importVPackTitle"));
                    nameDialog.setHeaderText(Localization.text("instances.importVPackHeader"));
                    nameDialog.setContentText(Localization.text("instances.instanceName"));
                    String name = nameDialog.showAndWait().orElse(null);
                    if (name == null) {
                        backupButton.setDisable(false);
                        statusLabel.setText(Localization.text("instances.vpackImportCancelled"));
                        return;
                    }
                    if (name.isBlank()) {
                        backupButton.setDisable(false);
                        new Alert(Alert.AlertType.WARNING,
                                Localization.text("instances.vpackNameRequired")).showAndWait();
                        return;
                    }

                    String requestedName = name.trim();
                    statusLabel.setText(Localization.text("instances.vpackImporting"));
                    UiExecutor.shared().execute(() -> {
                        try {
                            // Re-verify during restore so a file changed after the preview is rejected.
                            Instance restored = VPackService.restoreVPack(archive.toPath(), requestedName);
                            UiExecutor.shared().dispatchToUi(() -> {
                                backupButton.setDisable(false);
                                statusLabel.setText(Localization.text("instances.vpackImported") + restored.getName());
                                refresh();
                                new Alert(Alert.AlertType.INFORMATION,
                                        Localization.text("instances.vpackImportSuccess") + "\n\n"
                                                + restored.getMinecraftVersion() + " · " + restored.getDisplayLoader())
                                        .show();
                            });
                        } catch (Throwable failure) {
                            UiExecutor.shared().dispatchToUi(() -> {
                                backupButton.setDisable(false);
                                String message = failure.getMessage() == null
                                        ? failure.getClass().getSimpleName() : failure.getMessage();
                                statusLabel.setText(Localization.text("instances.vpackFailed") + message);
                                new Alert(Alert.AlertType.ERROR,
                                        Localization.text("instances.vpackImportFailed") + "\n\n" + message).show();
                            });
                        }
                    });
                });
            } catch (Throwable failure) {
                UiExecutor.shared().dispatchToUi(() -> {
                    backupButton.setDisable(false);
                    String message = failure.getMessage() == null
                            ? failure.getClass().getSimpleName() : failure.getMessage();
                    statusLabel.setText(Localization.text("instances.vpackFailed") + message);
                    new Alert(Alert.AlertType.ERROR,
                            Localization.text("instances.vpackImportFailed") + "\n\n" + message).show();
                });
            }
        });
    }

    private String vpackCategoryLabel(String category) {
        return switch (category) {
            case "mods" -> Localization.text("instances.vpackMods");
            case "worlds" -> Localization.text("instances.vpackWorlds");
            case "configs" -> Localization.text("instances.vpackConfigs");
            case "resource-packs" -> Localization.text("instances.vpackResourcePacks");
            case "shader-packs" -> Localization.text("instances.vpackShaderPacks");
            case "screenshots" -> Localization.text("instances.vpackScreenshots");
            case "game-settings" -> Localization.text("instances.vpackGameSettings");
            case "other" -> Localization.text("instances.vpackOtherFiles");
            default -> category;
        };
    }

    private void restoreInstanceBackup() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(Localization.text("instances.selectBackup"));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("ZIP backups (*.zip)", "*.zip"));
        java.io.File archive = chooser.showOpenDialog(getScene() == null ? null : getScene().getWindow());
        if (archive == null) return;

        String filename = archive.getName();
        String suggestedName = filename.replaceFirst("(?i)-backup\\.zip$", "")
                .replaceFirst("(?i)\\.zip$", "") + " (Restored)";
        TextInputDialog nameDialog = new TextInputDialog(suggestedName);
        nameDialog.setTitle(Localization.text("instances.restoreBackup"));
        nameDialog.setHeaderText(Localization.text("instances.restoreAsNew"));
        nameDialog.setContentText(Localization.text("instances.instanceName"));
        String name = nameDialog.showAndWait().orElse(null);
        if (name == null) return;
        if (name.isBlank()) {
            new Alert(Alert.AlertType.WARNING, "Enter a name for the restored instance.").showAndWait();
            return;
        }

        backupButton.setDisable(true);
        statusLabel.setText(Localization.text("instances.restoringBackup"));
        UiExecutor.shared().execute(() -> {
            try {
                InstanceBackupService.restoreBackup(archive.toPath(), name);
                UiExecutor.shared().dispatchToUi(() -> {
                    backupButton.setDisable(false);
                    statusLabel.setText(Localization.text("instances.backupRestoredPrefix") + name.trim() + ".");
                    refresh();
                    new Alert(Alert.AlertType.INFORMATION,
                            "The backup was restored as a separate instance. The original instance and backup file were not changed.")
                            .show();
                });
            } catch (Throwable ex) {
                UiExecutor.shared().dispatchToUi(() -> {
                    backupButton.setDisable(false);
                    String message = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                    statusLabel.setText(Localization.text("instances.restoreFailedPrefix") + message);
                    new Alert(Alert.AlertType.ERROR, "Vanta could not restore this backup.\n\n" + message).show();
                });
            }
        });
    }

    private void backUpInstance() {
        if (loadedInstances.isEmpty()) {
            statusLabel.setText(Localization.text("instances.noneToBackup"));
            return;
        }

        List<String> instanceLabels = loadedInstances.stream()
                .map(instance -> instance.getName() + " · Minecraft " + instance.getMinecraftVersion()
                        + " · " + instance.getDisplayLoader() + " [" + instance.getId() + "]")
                .toList();
        ChoiceDialog<String> chooser = new ChoiceDialog<>(instanceLabels.get(0), instanceLabels);
        chooser.setTitle(Localization.text("instances.backupTitle"));
        chooser.setHeaderText(Localization.text("instances.chooseBackup"));
        chooser.setContentText(Localization.text("instances.instanceLabel"));
        String selectedLabel = chooser.showAndWait().orElse(null);
        if (selectedLabel == null) return;
        Instance selected = loadedInstances.get(instanceLabels.indexOf(selectedLabel));
        if (selected == null) return;

        if (launchService.isRunning(selected)) {
            new Alert(Alert.AlertType.WARNING,
                    "Close this Minecraft instance before backing it up. Backing up a live world can produce an inconsistent save.")
                    .showAndWait();
            return;
        }

        FileChooser saveChooser = new FileChooser();
        saveChooser.setTitle(Localization.text("instances.saveBackup"));
        saveChooser.setInitialFileName(safeFileName(selected.getName()) + "-backup.zip");
        saveChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("ZIP backup (*.zip)", "*.zip"));
        java.io.File selectedFile = saveChooser.showSaveDialog(getScene() == null ? null : getScene().getWindow());
        if (selectedFile == null) return;

        java.nio.file.Path destination = selectedFile.toPath();
        if (!destination.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")) {
            destination = destination.resolveSibling(destination.getFileName() + ".zip");
        }
        final java.nio.file.Path output = destination;
        backupButton.setDisable(true);
        statusLabel.setText(Localization.text("instances.backingUpPrefix") + selected.getName() + "… Worlds and settings are included.");

        UiExecutor.shared().execute(() -> {
            try {
                InstanceBackupService.createBackup(selected, output);
                TelemetryService.track("feature_backup_used");
                UiExecutor.shared().dispatchToUi(() -> {
                    backupButton.setDisable(false);
                    statusLabel.setText(Localization.text("instances.backupCreatedPrefix") + output.getFileName());
                    Alert success = new Alert(Alert.AlertType.INFORMATION,
                            "Full instance backup created. Worlds, mods, configs, resource packs, shader packs, screenshots, options, and instance metadata are preserved. Transient logs and extracted native libraries are excluded.");
                    success.setTitle(Localization.text("instances.backupComplete"));
                    success.setHeaderText(selected.getName());
                    success.show();
                });
            } catch (Throwable ex) {
                UiExecutor.shared().dispatchToUi(() -> {
                    backupButton.setDisable(false);
                    String message = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                    statusLabel.setText(Localization.text("instances.backupFailedPrefix") + message);
                    new Alert(Alert.AlertType.ERROR, "Vanta could not create the backup.\n\n" + message).show();
                });
            }
        });
    }

    private static String safeFileName(String name) {
        String safe = name == null ? "Vanta-Modpack" : name
                .replaceAll("[^a-zA-Z0-9._ -]", "_")
                .trim();
        return safe.isBlank() ? "Vanta-Modpack" : safe;
    }

    private void rebuildOrganizationFilter() {
        String previous = organizationFilterValue;
        List<String> options = new ArrayList<>();
        options.add(ALL_INSTANCES);
        options.add(FAVORITES_ONLY);
        for (String group : libraryStore.getGroups(loadedInstances)) {
            options.add(GROUP_PREFIX + group);
        }
        if (!options.contains(previous)) previous = ALL_INSTANCES;
        organizationFilterValue = previous;
        organizationFilter.getItems().setAll(options);
        organizationFilter.setValue(previous);
    }

    private void toggleFavorite(Instance instance) {
        if (instance == null) return;
        boolean favorite = !libraryStore.isFavorite(instance);
        statusLabel.setText(favorite ? "Adding to favorites…" : "Removing from favorites…");
        UiExecutor.shared().execute(() -> {
            try {
                libraryStore.setFavorite(instance, favorite);
                UiExecutor.shared().dispatchToUi(() -> {
                    rebuildSearchIndex();
                    rebuildOrganizationFilter();
                    filterInstances(searchField.getText());
                    statusLabel.setText(favorite ? "Added " + instance.getName() + " to favorites."
                            : "Removed " + instance.getName() + " from favorites.");
                });
            } catch (Exception failure) {
                UiExecutor.shared().dispatchToUi(() -> statusLabel.setText(
                        "Could not update favorite: " + errorMessage(failure)));
            }
        });
    }

    private void setInstanceGroup(Instance instance) {
        if (instance == null) return;
        TextInputDialog dialog = new TextInputDialog(libraryStore.getGroup(instance));
        dialog.setTitle("Organize instance");
        dialog.setHeaderText("Choose a group for " + instance.getName());
        dialog.setContentText("Group name (leave blank to remove):");
        String group = dialog.showAndWait().orElse(null);
        if (group == null) return;
        statusLabel.setText("Updating instance group…");
        UiExecutor.shared().execute(() -> {
            try {
                libraryStore.setGroup(instance, group);
                UiExecutor.shared().dispatchToUi(() -> {
                    rebuildSearchIndex();
                    rebuildOrganizationFilter();
                    filterInstances(searchField.getText());
                    statusLabel.setText(group.isBlank()
                            ? "Removed " + instance.getName() + " from its group."
                            : "Moved " + instance.getName() + " to " + group.trim() + ".");
                });
            } catch (Exception failure) {
                UiExecutor.shared().dispatchToUi(() -> statusLabel.setText(
                        "Could not update group: " + errorMessage(failure)));
            }
        });
    }

    private void filterInstances(String query) {
        if (loadedInstances.isEmpty()) {
            return;
        }

        String normalized = query == null
                ? ""
                : query.trim().toLowerCase(Locale.ROOT);

        Comparator<Instance> nameOrder = Comparator.<Instance, String>comparing(
                instance -> safeLower(instance.getName())
        );
        Comparator<Instance> selectedOrder = switch (sortControl.getValue() == null
                ? SORT_NAME : sortControl.getValue()) {
            case SORT_RECENT -> Comparator
                    .comparingLong(InstanceUsageManager::getLastPlayed)
                    .reversed()
                    .thenComparing(nameOrder);
            case SORT_PLAYED -> Comparator
                    .<Instance>comparingLong(instance -> InstanceUsageManager.getPlaytimeSeconds(instance)
                            + launchService.getSessionPlaytimeSeconds(instance))
                    .reversed()
                    .thenComparing(nameOrder);
            case SORT_VERSION -> (left, right) -> {
                int versionOrder = compareNatural(right.getMinecraftVersion(), left.getMinecraftVersion());
                return versionOrder != 0 ? versionOrder : nameOrder.compare(left, right);
            };
            case SORT_LOADER -> Comparator.<Instance, String>comparing(
                    instance -> safeLower(instance.getDisplayLoader())
            ).thenComparing(nameOrder);
            default -> nameOrder;
        };
        if (reverseChip.isSelected()) {
            selectedOrder = selectedOrder.reversed();
        }

        List<Instance> filtered = loadedInstances.stream()
                .filter(instance -> loaderFilter.isEmpty()
                        || loaderFilter.equals(LoaderTheme.key(instance.getLoader())))
                .filter(instance ->
                        normalized.isBlank()
                                || searchableText.getOrDefault(instance.getId(), "").contains(normalized))
                .filter(instance -> organizationFilterValue.equals(ALL_INSTANCES)
                        || (organizationFilterValue.equals(FAVORITES_ONLY) && favoriteIds.contains(instance.getId()))
                        || (organizationFilterValue.startsWith(GROUP_PREFIX)
                        && organizationFilterValue.substring(GROUP_PREFIX.length())
                                .equalsIgnoreCase(groupById.getOrDefault(instance.getId(), ""))))
                .sorted(selectedOrder)
                .toList();

        if (filtered.isEmpty()) {
            filteredInstances = List.of();
            renderedContainer = null;
            renderedInstanceCount = 0;
            shownCards.clear();
            loadMoreButton = null;
            select(null);
            instanceList.getChildren().setAll(createSearchEmptyState(query));
            statusLabel.setText(Localization.text("instances.noSearchMatches"));
            return;
        }

        renderInstances(filtered);
        statusLabel.setText(String.format(Locale.ROOT,
                Localization.text("instances.filteredStatus"), filtered.size(), loadedInstances.size()));
    }

    private static String safeLower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    private static int compareNatural(String left, String right) {
        String a = safeLower(left);
        String b = safeLower(right);
        int ai = 0;
        int bi = 0;
        while (ai < a.length() && bi < b.length()) {
            char ac = a.charAt(ai);
            char bc = b.charAt(bi);
            if (Character.isDigit(ac) && Character.isDigit(bc)) {
                int aEnd = ai;
                int bEnd = bi;
                while (aEnd < a.length() && Character.isDigit(a.charAt(aEnd))) aEnd++;
                while (bEnd < b.length() && Character.isDigit(b.charAt(bEnd))) bEnd++;
                int aSignificant = ai;
                int bSignificant = bi;
                while (aSignificant < aEnd && a.charAt(aSignificant) == '0') aSignificant++;
                while (bSignificant < bEnd && b.charAt(bSignificant) == '0') bSignificant++;
                int aLength = aEnd - aSignificant;
                int bLength = bEnd - bSignificant;
                if (aLength != bLength) return Integer.compare(aLength, bLength);
                for (int offset = 0; offset < aLength; offset++) {
                    int digitOrder = Character.compare(a.charAt(aSignificant + offset), b.charAt(bSignificant + offset));
                    if (digitOrder != 0) return digitOrder;
                }
                ai = aEnd;
                bi = bEnd;
                continue;
            }
            int characterOrder = Character.compare(ac, bc);
            if (characterOrder != 0) return characterOrder;
            ai++;
            bi++;
        }
        return Integer.compare(a.length() - ai, b.length() - bi);
    }

    private VBox createSearchEmptyState(String query) {
        Label title = new Label(Localization.text("instances.noMatchesTitle"));
        title.getStyleClass().add("instances-empty-title");

        Label description = new Label(String.format(Locale.ROOT,
                Localization.text("instances.searchNoMatchDescription"),
                query == null ? "" : query.trim()));
        description.setWrapText(true);
        description.getStyleClass().add("instances-empty-description");

        Button clearButton = new Button(Localization.text("instances.clear"));
        clearButton.getStyleClass().add("vanta-button-secondary");
        clearButton.setOnAction(event -> {
            searchField.clear();
            loaderGroup.getToggles().stream().findFirst().ifPresent(loaderGroup::selectToggle);
        });

        VBox empty = new VBox(12, title, description, clearButton);
        empty.setAlignment(Pos.CENTER);
        empty.setPadding(new Insets(48, 24, 48, 24));
        empty.getStyleClass().add("instances-empty-search");
        empty.setMaxWidth(Double.MAX_VALUE);
        return empty;
    }

    private void updateCount(int count) {
        countLabel.setText(count == 1
                ? Localization.text("instances.countOne")
                : String.format(Locale.ROOT, Localization.text("instances.countMany"), count));
    }

    private boolean isVersionUpdateRunning(Instance instance) {
        if (instance != null && versionUpdatesInProgress.contains(instance.getId())) {
            statusLabel.setText("Wait for the Minecraft version update to finish before changing this instance.");
            return true;
        }
        return false;
    }

    private void changeMinecraftVersion(Instance instance) {
        if (instance == null) return;
        if ("Stein".equalsIgnoreCase(instance.getLoader())) {
            new Alert(Alert.AlertType.INFORMATION,
                    "Stein instances are pinned to Minecraft 1.8.9 and cannot change game versions.")
                    .showAndWait();
            return;
        }
        if (launchService.isRunning(instance)) {
            new Alert(Alert.AlertType.WARNING,
                    "Close this Minecraft instance before changing its game version.")
                    .showAndWait();
            return;
        }
        if (InstanceManager.isInstallationInProgress(instance)) {
            new Alert(Alert.AlertType.WARNING,
                    "This instance is already being installed or repaired.")
                    .showAndWait();
            return;
        }
        if (!versionUpdatesInProgress.add(instance.getId())) return;

        statusLabel.setText("Loading Minecraft versions…");
        UiExecutor.shared().execute(() -> {
            try {
                List<String> versions = MinecraftVersionResolver.getAllVersions();
                UiExecutor.shared().dispatchToUi(() -> {
                    if (versions == null || versions.isEmpty()) {
                        versionUpdatesInProgress.remove(instance.getId());
                        statusLabel.setText("Could not load Minecraft versions.");
                        new Alert(Alert.AlertType.ERROR,
                                "Mojang's version manifest did not contain any Minecraft versions.")
                                .showAndWait();
                        return;
                    }

                    String initial = versions.contains(instance.getMinecraftVersion())
                            ? instance.getMinecraftVersion() : versions.get(0);
                    ChoiceDialog<String> chooser = new ChoiceDialog<>(initial, versions);
                    chooser.setTitle("Change Minecraft version");
                    chooser.setHeaderText("Update " + instance.getName());
                    chooser.setContentText("Minecraft version:");
                    String targetVersion = chooser.showAndWait().orElse(null);
                    if (targetVersion == null || targetVersion.equals(instance.getMinecraftVersion())) {
                        versionUpdatesInProgress.remove(instance.getId());
                        statusLabel.setText("");
                        return;
                    }

                    statusLabel.setText("Checking your mods for " + targetVersion + "…");
                    UiExecutor.shared().execute(() -> previewMinecraftVersionChange(instance, targetVersion));
                });
            } catch (Exception failure) {
                UiExecutor.shared().dispatchToUi(() -> {
                    versionUpdatesInProgress.remove(instance.getId());
                    statusLabel.setText("Could not load Minecraft versions.");
                    new Alert(Alert.AlertType.ERROR,
                            "Could not load Minecraft versions: " + errorMessage(failure))
                            .showAndWait();
                });
            }
        });
    }

    private void previewMinecraftVersionChange(Instance instance, String targetVersion) {
        String mods;
        try {
            mods = describe(new ModrinthService().previewVersionChange(instance, targetVersion), targetVersion);
        } catch (Exception unavailable) {
            mods = "Your mods could not be checked: " + errorMessage(unavailable);
        }
        String summary = mods;
        UiExecutor.shared().dispatchToUi(() -> {
            Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION,
                    summary + "\n\nA recovery point is created first.",
                    ButtonType.OK, ButtonType.CANCEL);
            confirmation.setTitle("Change Minecraft version");
            confirmation.setHeaderText("Change " + instance.getName()
                    + " from " + instance.getMinecraftVersion() + " to " + targetVersion + "?");
            confirmation.getDialogPane().setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
            if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
                versionUpdatesInProgress.remove(instance.getId());
                statusLabel.setText("");
                return;
            }
            statusLabel.setText("Checking loader compatibility for " + targetVersion + "…");
            UiExecutor.shared().execute(() -> performMinecraftVersionChange(instance, targetVersion));
        });
    }

    private static String describe(ModrinthService.VersionChangePreview preview, String targetVersion) {
        List<String> lines = new java.util.ArrayList<>();
        if (!preview.moving().isEmpty()) {
            lines.add("Updated for " + targetVersion + ": " + names(preview.moving()));
        }
        if (!preview.waiting().isEmpty()) {
            lines.add("No " + targetVersion + " build yet, off until there is one: " + names(preview.waiting()));
        }
        if (!preview.unknown().isEmpty()) {
            lines.add("Not on Modrinth, left as is: " + names(preview.unknown()));
        }
        return lines.isEmpty() ? "No mods need to change." : String.join("\n\n", lines);
    }

    private static String names(List<String> mods) {
        int shown = Math.min(8, mods.size());
        String listed = String.join(", ", mods.subList(0, shown));
        return mods.size() > shown ? listed + " and " + (mods.size() - shown) + " more" : listed;
    }

    private void performMinecraftVersionChange(Instance instance, String targetVersion) {
        try {
            LoaderCompatibilityService.Report report =
                    LoaderCompatibilityService.checkMinecraftVersion(targetVersion);
            LoaderCompatibilityService.Result loaderResult = report.results().get(instance.getLoader());
            if (loaderResult == null || loaderResult.status() != LoaderCompatibilityService.Status.AVAILABLE) {
                String reason = loaderResult == null
                        ? "Vanta does not have a compatibility result for " + instance.getLoader() + "."
                        : loaderResult.status() == LoaderCompatibilityService.Status.UNSUPPORTED
                        ? instance.getLoader() + " does not support Minecraft " + targetVersion + "."
                        : "Could not verify " + instance.getLoader()
                        + " compatibility. Check your connection and try again.";
                throw new IllegalStateException(reason);
            }

            String loaderVersion = "Vanilla".equalsIgnoreCase(instance.getLoader())
                    ? null : loaderResult.loaderVersion();
            if ("VantaLoader".equalsIgnoreCase(instance.getLoader())) {
                loaderVersion = dev.itsdropper.vanta.launcher.instance.VantaLoaderInstaller
                        .findLatestLoaderVersion();
            }

            // Block launch while the runtime and managed mod set are being rebuilt.
            InstanceManager.markInstallationStarted(instance);
            java.util.concurrent.atomic.AtomicReference<Instance> updatedReference =
                    new java.util.concurrent.atomic.AtomicReference<>();
            final String resolvedLoaderVersion = loaderVersion;
            InstanceInstallationProgress.withListener(update ->
                    UiExecutor.shared().dispatchToUi(() ->
                            statusLabel.setText(update.detail().isBlank()
                                    ? "Updating Minecraft…" : update.detail())),
                    () -> updatedReference.set(InstanceInstaller.updateMinecraftVersion(
                            instance, targetVersion, resolvedLoaderVersion)));

            Instance updated = updatedReference.get();
            if (updated == null) {
                throw new IllegalStateException("Minecraft version update completed without updated instance metadata.");
            }

            ModrinthService.ModReconciliationResult mods =
                    new ModrinthService().reconcileManagedModsForCurrentVersion(updated,
                            detail -> UiExecutor.shared().dispatchToUi(() -> statusLabel.setText(detail)));
            InstanceManager.markInstallationComplete(updated);

            UiExecutor.shared().dispatchToUi(() -> {
                versionUpdatesInProgress.remove(instance.getId());
                statusLabel.setText("Updated " + instance.getName() + " to Minecraft " + targetVersion
                        + ". Mods updated: " + mods.updated() + "; disabled: " + mods.disabled() + ".");
                refresh();
                if (!mods.failures().isEmpty()) {
                    new Alert(Alert.AlertType.WARNING,
                            "Minecraft was updated, but Vanta could not reconcile "
                                    + mods.failures().size() + " Modrinth-managed mod(s): "
                                    + String.join(", ", mods.failures())
                                    + ". Review those mods before launching the instance.")
                            .showAndWait();
                }
            });
        } catch (Exception failure) {
            UiExecutor.shared().dispatchToUi(() -> {
                versionUpdatesInProgress.remove(instance.getId());
                statusLabel.setText("Minecraft version update failed.");
                refresh();
                new Alert(Alert.AlertType.ERROR,
                        "Could not change Minecraft version: " + errorMessage(failure))
                        .showAndWait();
            });
        }
    }

    private static String errorMessage(Throwable failure) {
        String message = failure == null ? null : failure.getMessage();
        return message == null || message.isBlank()
                ? failure == null ? "Unknown error." : failure.getClass().getSimpleName()
                : message;
    }

    private void renderInstances(List<Instance> instances) {
        filteredInstances = List.copyOf(instances);
        renderedInstanceCount = 0;
        shownCards.clear();

        InstanceCard.Layout layout = viewControl.getValue() == null
                ? InstanceCard.Layout.GRID : viewControl.getValue();
        if (layout == InstanceCard.Layout.LIST) {
            VBox rows = new VBox(6);
            rows.getStyleClass().add("instances-rows");
            renderedContainer = rows;
        } else {
            FlowPane grid = new FlowPane(GRID_GAP, GRID_GAP);
            grid.getStyleClass().add("instances-grid");
            grid.setAlignment(Pos.TOP_LEFT);
            grid.widthProperty().addListener((observable, was, is) -> sizeGridCards(grid));
            renderedContainer = grid;
        }

        instanceList.getChildren().clear();
        instanceList.getChildren().add(renderedContainer);
        loadMoreButton = null;
        appendInstancePage(layout);
        Instance current = instances.stream()
                .filter(i -> i.getId().equals(selectedId)).findFirst()
                .orElse(instances.isEmpty() ? null : instances.get(0));
        select(current);
        updateCards();
    }

    private void appendInstancePage(InstanceCard.Layout layout) {
        if (renderedContainer == null || renderedInstanceCount >= filteredInstances.size()) return;
        int end = Math.min(filteredInstances.size(), renderedInstanceCount + INSTANCE_PAGE_SIZE);
        for (int index = renderedInstanceCount; index < end; index++) {
            Instance instance = filteredInstances.get(index);
            InstanceCard card = new InstanceCard(
                    instance,
                    () -> launch(instance),
                    () -> onInstanceSettings.accept(instance),
                    () -> deleteInstance(instance),
                    () -> showRenamePopup(instance),
                    () -> showDuplicatePopup(instance),
                    () -> showIconPopup(instance),
                    layout,
                    () -> changeMinecraftVersion(instance),
                    () -> toggleFavorite(instance),
                    () -> setInstanceGroup(instance)
            );
            card.setOnSelect(() -> select(card.getInstance()));
            renderedContainer.getChildren().add(card);
            shownCards.add(card);
        }
        renderedInstanceCount = end;
        if (renderedContainer instanceof FlowPane grid) sizeGridCards(grid);

        if (renderedInstanceCount < filteredInstances.size()) {
            if (loadMoreButton == null) {
                loadMoreButton = new Button();
                loadMoreButton.getStyleClass().add("vanta-button-secondary");
                loadMoreButton.setMaxWidth(Double.MAX_VALUE);
                loadMoreButton.setOnAction(event -> {
                    appendInstancePage(layout);
                    updateCards();
                });
                instanceList.getChildren().remove(loadMoreButton);
                instanceList.getChildren().add(loadMoreButton);
            }
            loadMoreButton.setText("Load more (" + (filteredInstances.size() - renderedInstanceCount) + ")");
        } else if (loadMoreButton != null) {
            instanceList.getChildren().remove(loadMoreButton);
            loadMoreButton = null;
        }
    }

    private void rebuildSearchIndex() {
        searchableText.clear();
        groupById.clear();
        favoriteIds.clear();
        for (Instance instance : loadedInstances) {
            String group = libraryStore.getGroup(instance);
            groupById.put(instance.getId(), group);
            String searchable = safeLower(instance.getName()) + " "
                    + safeLower(instance.getId()) + " "
                    + safeLower(instance.getMinecraftVersion()) + " "
                    + safeLower(instance.getDisplayLoader()) + " "
                    + safeLower(group);
            searchableText.put(instance.getId(), searchable);
            if (libraryStore.isFavorite(instance)) favoriteIds.add(instance.getId());
        }
    }

    private void select(Instance instance) {
        selectedId = instance == null ? null : instance.getId();
        for (InstanceCard card : shownCards) {
            card.setSelected(instance != null && card.getInstance().getId().equals(selectedId));
        }
        boolean show = instance != null;
        detailHost.setVisible(show);
        detailHost.setManaged(show);
        if (show) {
            detailHost.getChildren().setAll(new InstanceDetailPanel(
                    instance, () -> launch(instance), () -> onInstanceSettings.accept(instance),
                    launchService.getState(instance)));
        } else {
            detailHost.getChildren().clear();
        }
    }

    /** Spreads the available width over as many equal columns as fit. */
    private static void sizeGridCards(FlowPane grid) {
        double width = grid.getWidth();
        if (width <= 1) {
            return;
        }
        int columns = Math.max(1, (int) Math.floor((width + GRID_GAP) / (GRID_MIN_CARD + GRID_GAP)));
        double card = Math.floor((width - GRID_GAP * (columns - 1)) / columns);
        for (Node node : grid.getChildren()) {
            if (node instanceof Region region) {
                region.setMinWidth(card);
                region.setPrefWidth(card);
                region.setMaxWidth(card);
            }
        }
    }

    private void showRenamePopup(Instance instance) {
        showNamePopup(instance, false);
    }

    private void showDuplicatePopup(Instance instance) {
        showNamePopup(instance, true);
    }

    private void showNamePopup(Instance instance, boolean duplicate) {
        if (isVersionUpdateRunning(instance)) return;
        Popup popup = new Popup();
        popup.setAutoHide(true);
        VBox root = new VBox(VantaUI.spacing(3));
        root.getStyleClass().add("instance-action-popup");
        root.setPadding(new Insets(VantaUI.spacing(4)));
        VantaUI.applySurface(root, VantaUI.SurfaceRole.PANEL);
        Label title = new Label(duplicate ? "Duplicate instance" : "Rename instance");
        title.getStyleClass().add("instance-action-title");
        Label subtitle = new Label(duplicate ? "Create a complete copy with its own instance ID." : "Change the display name without moving the instance.");
        subtitle.getStyleClass().add("instance-action-subtitle");
        subtitle.setWrapText(true);
        TextField field = new TextField(duplicate ? "Copy of " + instance.getName() : instance.getName());
        field.getStyleClass().add("instance-action-field");
        HBox actions = new HBox(8);
        actions.setAlignment(Pos.CENTER_RIGHT);
        Button cancel = new Button(Localization.text("common.cancel"));
        cancel.getStyleClass().add("vanta-button-secondary");
        Button apply = new Button(duplicate ? "Duplicate" : "Save");
        apply.getStyleClass().add("vanta-button-primary");
        cancel.setOnAction(e -> popup.hide());
        apply.setOnAction(e -> {
            if (isVersionUpdateRunning(instance)) {
                popup.hide();
                return;
            }
            String name = field.getText() == null ? "" : field.getText().trim();
            if (name.isBlank()) return;
            popup.hide();
            statusLabel.setText((duplicate ? "Duplicating " : "Renaming ") + instance.getName() + "...");
            UiExecutor.shared().execute(() -> {
                try {
                    if (duplicate) InstanceManager.duplicateInstance(instance, name);
                    else InstanceManager.renameInstance(instance, name);
                    UiExecutor.shared().dispatchToUi(this::refresh);
                } catch (Throwable ex) {
                    UiExecutor.shared().dispatchToUi(() -> statusLabel.setText(ex.getMessage() == null ? "Operation failed." : ex.getMessage()));
                }
            });
        });
        actions.getChildren().addAll(cancel, apply);
        root.getChildren().addAll(title, subtitle, field, actions);
        ThemeManager.apply(root, ThemeManager.loadAccent());

        popup.getContent().add(root);
        showPopupCentered(popup, 430, duplicate ? 190 : 175);
        UiExecutor.shared().dispatchToUi(() -> { field.requestFocus(); field.selectAll(); });
    }

    private void showIconPopup(Instance instance) {
        if (isVersionUpdateRunning(instance)) return;
        Popup popup = new Popup();
        popup.setAutoHide(true);
        VBox root = new VBox(VantaUI.spacing(3));
        root.getStyleClass().add("instance-action-popup");
        root.setPadding(new Insets(VantaUI.spacing(4)));
        VantaUI.applySurface(root, VantaUI.SurfaceRole.PANEL);
        Label title = new Label(Localization.text("instances.iconTitle"));
        title.getStyleClass().add("instance-action-title");
        Label subtitle = new Label(Localization.text("instances.iconHelp"));
        subtitle.getStyleClass().add("instance-action-subtitle");
        subtitle.setWrapText(true);
        HBox choices = new HBox(8);
        choices.setAlignment(Pos.CENTER_LEFT);
        String[][] icons = {{"SHIELD","⬢"},{"PACKAGE","◆"},{"PICKAXE","⛏"},{"STAR","★"},{"FIRE","✦"},{"WORLD","◎"},{"CROWN","♛"},{"DIAMOND","◇"}};
        for (String[] icon : icons) {
            Button button = new Button("", InstanceCard.createIconGraphic(icon[0], 24));
            button.getStyleClass().add("instance-icon-choice");
            button.setTooltip(new javafx.scene.control.Tooltip(icon[0]));
            button.setOnAction(e -> {
                if (isVersionUpdateRunning(instance)) {
                    popup.hide();
                    return;
                }
                popup.hide();
                UiExecutor.shared().execute(() -> {
                    try { InstanceManager.setInstanceIcon(instance, icon[0]); UiExecutor.shared().dispatchToUi(this::refresh); }
                    catch (Throwable ex) { UiExecutor.shared().dispatchToUi(() -> statusLabel.setText(ex.getMessage() == null ? "Could not change icon." : ex.getMessage())); }
                });
            });
            choices.getChildren().add(button);
        }
        Button upload = new Button(Localization.text("instances.uploadPng"));
        upload.getStyleClass().add("vanta-button-secondary");
        upload.setOnAction(e -> {
            if (isVersionUpdateRunning(instance)) {
                popup.hide();
                return;
            }
            FileChooser chooser = new FileChooser();
            chooser.setTitle(Localization.text("instances.chooseIcon"));
            chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG images", "*.png"));
            java.io.File selected = chooser.showOpenDialog(getScene() == null ? null : getScene().getWindow());
            if (selected == null) return;
            popup.hide();
            UiExecutor.shared().execute(() -> {
                try {
                    java.nio.file.Files.copy(selected.toPath(), instance.getDirectory().resolve("icon.png"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    InstanceManager.setInstanceIcon(instance, "CUSTOM");
                    UiExecutor.shared().dispatchToUi(this::refresh);
                } catch (Throwable ex) {
                    UiExecutor.shared().dispatchToUi(() -> statusLabel.setText(ex.getMessage() == null ? "Could not upload icon." : ex.getMessage()));
                }
            });
        });
        root.getChildren().addAll(title, subtitle, choices, upload);
        ThemeManager.apply(root, ThemeManager.loadAccent());

        popup.getContent().add(root);
        showPopupCentered(popup, 430, 150);
    }

    private void showPopupCentered(Popup popup, double width, double height) {
        javafx.stage.Window window = getScene() == null ? null : getScene().getWindow();
        if (window == null) return;
        popup.show(window, window.getX() + Math.max(0, (window.getWidth() - width) / 2),
                window.getY() + Math.max(0, (window.getHeight() - height) / 2));
    }

    // =============================================================
    // DELETE
    // =============================================================

    private void deleteInstance(
            Instance instance
    ) {

        if (isVersionUpdateRunning(instance)) return;
        if (instance == null) {
            return;
        }

        LaunchService.LaunchState state =
                launchService.getState(instance);

        if (state == LaunchService.LaunchState.PREPARING
                || state == LaunchService.LaunchState.STARTING
                || state == LaunchService.LaunchState.CLOSING) {

            statusLabel.setText(
                    Localization.text("instances.waitTransition")
            );

            return;
        }

        if (launchService.isRunning(instance)) {
            statusLabel.setText(
                    Localization.text("instances.cannotDeleteRunning")
            );
            return;
        }

        statusLabel.setText(
                Localization.text("instances.deletingPrefix")
                        + instance.getName()
                        + "..."
        );

        UiExecutor.shared().execute(() -> {

                    try {

                        InstanceManager.deleteInstance(
                                instance
                        );

                        UiExecutor.shared().dispatchToUi(() -> {

                            statusLabel.setText(
                                    Localization.text("instances.deletedPrefix")
                                            + instance.getName()
                            );

                            refresh();
                        });

                    } catch (Throwable ex) {

                        ex.printStackTrace();

                        UiExecutor.shared().dispatchToUi(() ->
                                statusLabel.setText(
                                        ex.getMessage() != null
                                                ? ex.getMessage()
                                                : "Failed to delete instance."
                                )
                        );
                    }
        });



    }

    // =============================================================
    // LAUNCH STATE
    // =============================================================

    private void onLaunchStateChanged(
            LaunchService.LaunchState state
    ) {

        UiExecutor.shared().dispatchToUi(
                this::updateCards
        );
    }

    private void updateCards() {
        for (Node container : instanceList.getChildren()) {
            if (!(container instanceof Pane pane)) continue;
            for (Node node : pane.getChildren()) {
                if (!(node instanceof InstanceCard card)) continue;
                Instance cardInstance = card.getInstance();
                LaunchService.LaunchState instanceState = launchService.getState(cardInstance);
                card.setLaunchState(instanceState, instanceState != LaunchService.LaunchState.IDLE);
                if (cardInstance != null && cardInstance.getId().equals(selectedId)
                        && !detailHost.getChildren().isEmpty()
                        && detailHost.getChildren().get(0) instanceof InstanceDetailPanel panel) {
                    panel.setLaunchState(instanceState);
                }
            }
        }
    }

    /** A menu item that runs the same action and mirrors the disabled state of a button. */
    private static MenuItem mirrorAsMenuItem(Button source) {
        MenuItem item = new MenuItem(source.getText());
        item.setOnAction(event -> source.fire());
        item.disableProperty().bind(source.disabledProperty());
        return item;
    }

    // =============================================================
    // EMPTY STATE
    // =============================================================

    private HBox createEmptyState() {
        CoverArt art = new CoverArt("Vanta", "vanilla").rounded(10).sized(288, 162);

        Label title = new Label(Localization.text("instances.yourLibrary"));
        title.getStyleClass().add("instances-empty-title");
        title.setWrapText(true);

        Label description = new Label(Localization.text("instances.empty"));
        description.getStyleClass().add("instances-empty-description");
        description.setWrapText(true);
        description.setMaxWidth(420);

        Button createButton = new Button(Localization.text("common.createInstance"));
        createButton.setGraphic(IconView.create(IconView.Type.PLUS, 16));
        createButton.getStyleClass().addAll("vanta-button-primary", "button-large");
        createButton.setAccessibleText(Localization.text("instances.createAccessible"));
        createButton.setOnAction(event -> onCreateInstance.run());

        Button importButton = new Button(Localization.text("instances.importVPack"));
        importButton.getStyleClass().addAll("vanta-button-secondary", "button-large");
        importButton.setAccessibleText(Localization.text("instances.importVPackAccessible"));
        importButton.setOnAction(event -> importVPack());

        HBox actions = new HBox(8, createButton, importButton);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox copy = new VBox(8, title, description, actions);
        VBox.setMargin(actions, new Insets(8, 0, 0, 0));
        copy.setAlignment(Pos.CENTER_LEFT);
        copy.setMinWidth(0);
        HBox.setHgrow(copy, Priority.ALWAYS);

        HBox empty = new HBox(28, art, copy);
        empty.setAlignment(Pos.CENTER_LEFT);
        empty.setPadding(new Insets(20));
        empty.setMaxWidth(Double.MAX_VALUE);
        empty.getStyleClass().add("instances-empty");
        empty.setAccessibleText(title.getText() + ". " + description.getText());
        return empty;
    }

    // =============================================================
    // LAUNCH
    // =============================================================

    private void launch(
            Instance instance
    ) {

        LaunchService.LaunchState state =
                launchService.getState(instance);

        if (state == LaunchService.LaunchState.RUNNING) {
            launchService.close(instance);
            return;
        }

        if (state == LaunchService.LaunchState.PREPARING
                || state == LaunchService.LaunchState.STARTING
                || state == LaunchService.LaunchState.CLOSING) {
            return;
        }

        statusLabel.setText(
                Localization.text("instances.launchingPrefix")
                        + instance.getName()
                        + "..."
        );

        UiExecutor.shared().execute(() -> {

                    try {

                        launchService.launch(
                                instance
                        );

                    } catch (Throwable ex) {

                        ex.printStackTrace();

                        UiExecutor.shared().dispatchToUi(() ->
                                statusLabel.setText(
                                        ex.getMessage() != null
                                                ? ex.getMessage()
                                                : "Failed to launch Minecraft."
                                )
                        );
                    }
        });



    }
}
