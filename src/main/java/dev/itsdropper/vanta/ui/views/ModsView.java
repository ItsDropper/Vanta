package dev.itsdropper.vanta.ui.views;

import dev.itsdropper.vanta.ui.Localization;
import dev.itsdropper.vanta.ui.ThemeManager;
import dev.itsdropper.vanta.ui.async.UiExecutor;
import dev.itsdropper.vanta.ui.components.PageHeader;
import javafx.animation.PauseTransition;
import javafx.animation.TranslateTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListCell;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.stage.Popup;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;

import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.bundle.VantaBundleState;
import dev.itsdropper.vanta.launcher.bundle.VantaBundleStateStore;
import dev.itsdropper.vanta.launcher.service.LaunchHistoryRepository;
import dev.itsdropper.vanta.launcher.instance.InstalledModManager;
import dev.itsdropper.vanta.launcher.instance.InstalledModRecord;
import dev.itsdropper.vanta.launcher.service.ModrinthService;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthVersion;
import dev.itsdropper.vanta.launcher.service.ModrinthService.ModUpdate;
import dev.itsdropper.vanta.ui.components.IconView;
import dev.itsdropper.vanta.ui.LauncherSettings;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.awt.Desktop;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.ArrayList;
import java.util.Set;
import java.util.Map;
import java.util.HashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public class ModsView extends VBox {

    private final Instance instance;

    private final Runnable onBrowseContent;
    private final Runnable onInstanceSettings;
    private final Runnable onScreenshots;

    private final VBox contentList;
    private final VBox profileBanner = new VBox(6);
    private Set<String> profileManagedFilenames = Set.of();
    private Map<String, InstalledModRecord> managedModsByFilename = Map.of();
    private final Label statusLabel;
    private final TextField searchField;
    private final Button updateModsButton;
    private final ModrinthService modrinthService = new ModrinthService();
    private final AtomicBoolean updateOperationRunning = new AtomicBoolean();
    private final AtomicLong contentLoadGeneration = new AtomicLong();
    private final PauseTransition searchDebounce = new PauseTransition(javafx.util.Duration.millis(180));
    private Map<Path, Long> contentFileSizes = Map.of();
    private List<ModUpdate> pendingModUpdates = List.of();

    private record ProfileBannerInfo(String title, String details, Set<String> managedFilenames) {}

    private record ContentScanResult(
            List<Path> files,
            Map<String, InstalledModRecord> managedMods,
            Map<Path, Long> fileSizes,
            ProfileBannerInfo profileBanner
    ) {}

    private ContentType selectedType;

    private enum ContentType {
        ALL,
        MODS,
        RESOURCE_PACKS,
        SHADERS
    }

    private Button browseButtonRef;
    private Runnable onFindProblem;

    /** Adds the "Find problem mod" entry to the more menu. */
    public void setOnFindProblem(Runnable onFindProblem) {
        this.onFindProblem = onFindProblem;
    }

    public ModsView(
            Instance instance,
            Runnable onBrowseContent,
            Runnable onInstanceSettings,
            Runnable onScreenshots
    ) {

        this.instance =
                instance;

        this.onBrowseContent =
                onBrowseContent;

        this.onInstanceSettings =
                onInstanceSettings;

        this.onScreenshots =
                onScreenshots;

        this.selectedType =
                ContentType.MODS;

        getStyleClass().addAll("page", "instance-mods-page", "vanta-consistent-page");

        dev.itsdropper.vanta.ui.ResponsiveLayout.bindPagePadding(this);

        setSpacing(
                20
        );

        // =========================================================
        // HEADER
        // =========================================================

        PageHeader headerText = new PageHeader(
                "Installed Content",
                instance.getName()
                        + " • Minecraft "
                        + instance.getMinecraftVersion()
                        + " • "
                        + instance.getDisplayLoader(),
                "page-title",
                "page-subtitle"
        );

        searchField = new TextField();
        searchField.setPromptText(Localization.text("mods.searchPrompt"));
        searchField.setPrefWidth(280);
        searchField.setMinWidth(180);
        searchField.getStyleClass().add("instances-search");
        searchDebounce.setOnFinished(event -> loadInstalledContent());
        searchField.textProperty().addListener((observable, oldValue, newValue) -> {
            searchDebounce.playFromStart();
        });

        // =========================================================
        // NAVIGATION
        // =========================================================

        Button allButton =
                new Button(Localization.text("mods.all"));
        allButton.getStyleClass().add("content-tab");

        Button modsButton = new Button(Localization.text("contentBrowser.mods"));
        modsButton.getStyleClass().addAll("content-tab", "content-tab-active");

        Button packsButton = new Button(Localization.text("contentBrowser.packs"));
        packsButton.getStyleClass().add("content-tab");

        Button shadersButton = new Button(Localization.text("contentBrowser.shaders"));
        shadersButton.getStyleClass().add("content-tab");

        Button browseButton =
                new Button(
                        Localization.text("mods.browseContent"),
                        IconView.create(IconView.Type.SEARCH, 16)
                );

        browseButton.getStyleClass().add(
                "primary-button"
        );
        browseButtonRef = browseButton;

        Button screenshotsButton =
                new Button(
                        Localization.text("mods.screenshots"),
                        IconView.create(IconView.Type.PACKAGE, 16)
                );

        screenshotsButton.getStyleClass().add(
                "secondary-button"
        );

        Button settingsButton =
                new Button(
                        Localization.text("mods.instanceSettings"),
                        IconView.create(IconView.Type.SETTINGS, 16)
                );

        settingsButton.getStyleClass().add(
                "secondary-button"
        );

        allButton.setOnAction(
                event -> showContent(ContentType.ALL, allButton, modsButton, packsButton, shadersButton)
        );

        modsButton.setOnAction(
                event ->
                        showContent(
                                ContentType.MODS,
                                allButton,
                                modsButton,
                                packsButton,
                                shadersButton
                        )
        );

        packsButton.setOnAction(
                event ->
                        showContent(
                                ContentType.RESOURCE_PACKS,
                                allButton,
                                modsButton,
                                packsButton,
                                shadersButton
                        )
        );

        shadersButton.setOnAction(
                event ->
                        showContent(
                                ContentType.SHADERS,
                                allButton,
                                modsButton,
                                packsButton,
                                shadersButton
                        )
        );

        browseButton.setOnAction(
                event ->
                        onBrowseContent.run()
        );

        screenshotsButton.setOnAction(
                event ->
                        onScreenshots.run()
        );

        settingsButton.setOnAction(
                event ->
                        onInstanceSettings.run()
        );

        Button updateButton =
                new Button("Check for updates", IconView.create(IconView.Type.REFRESH, 16));
        updateButton.getStyleClass().add("secondary-button");
        updateButton.setTooltip(new Tooltip(
                "Check Vanta-managed Modrinth mods for compatible updates. Manually installed jars are not changed."));
        updateModsButton = updateButton;
        updateButton.setOnAction(event -> {
            if (!pendingModUpdates.isEmpty()) {
                updateTrackedMods();
            } else {
                checkForModUpdates();
            }
        });

        Button refreshButton =
                new Button(
                        Localization.text("common.refresh"),
                        IconView.create(IconView.Type.REFRESH, 16)
                );
        refreshButton.getStyleClass().add("secondary-button");
        refreshButton.setOnAction(event -> loadInstalledContent());

        Button folderButton =
                new Button(
                        Localization.text("mods.openFolder"),
                        IconView.create(IconView.Type.FOLDER, 16)
                );
        folderButton.getStyleClass().add("secondary-button");
        folderButton.setOnAction(event -> openContentFolder());

        HBox navigation =
                new HBox(
                        10,
                        allButton,
                        modsButton,
                        packsButton,
                        shadersButton
                );
        navigation.setAlignment(Pos.CENTER_LEFT);
        navigation.getStyleClass().add("instance-tabs");

        Button findProblemButton = new Button(
                dev.itsdropper.vanta.launcher.diagnostics.ModBisectService.hasSavedSearch(instance)
                        ? "Resume mod search" : "Find problem mod");
        findProblemButton.getStyleClass().add("secondary-button");
        findProblemButton.setOnAction(event -> {
            if (onFindProblem != null) {
                onFindProblem.run();
            }
        });

        javafx.scene.control.MenuButton moreMenu = new javafx.scene.control.MenuButton(
                null, IconView.create(IconView.Type.MORE, 18));
        moreMenu.getStyleClass().addAll("secondary-button", "instances-more-button");
        moreMenu.setAccessibleText("More content actions");
        moreMenu.setTooltip(new Tooltip("Refresh, find a problem mod, open folder, screenshots and instance settings"));
        moreMenu.getItems().addAll(
                mirrorAsMenuItem(refreshButton),
                mirrorAsMenuItem(findProblemButton),
                mirrorAsMenuItem(folderButton),
                new javafx.scene.control.SeparatorMenuItem(),
                mirrorAsMenuItem(screenshotsButton),
                mirrorAsMenuItem(settingsButton)
        );

        FlowPane actions =
                new FlowPane(
                        8,
                        8,
                        searchField,
                        browseButton,
                        updateButton,
                        moreMenu
                );
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.getStyleClass().add("page-action-row");

        VBox header =
                new VBox(
                        14,
                        headerText,
                        navigation,
                        actions
                );
        header.getStyleClass().add("mods-page-header");
        actions.getStyleClass().add("mods-toolbar");

        // =========================================================
        // CONTENT LIST
        // =========================================================

        contentList =
                new VBox(
                        12
                );

        contentList.getStyleClass().add(
                "instance-list"
        );

        ScrollPane scrollPane =
                new ScrollPane(
                        contentList
                );

        scrollPane.setFitToWidth(
                true
        );

        scrollPane.setHbarPolicy(
                ScrollPane.ScrollBarPolicy.NEVER
        );

        scrollPane.setVbarPolicy(
                ScrollPane.ScrollBarPolicy.AS_NEEDED
        );

        scrollPane.getStyleClass().add(
                "instances-scroll"
        );

        VBox.setVgrow(
                scrollPane,
                Priority.ALWAYS
        );

        // =========================================================
        // STATUS
        // =========================================================

        statusLabel =
                new Label();

        statusLabel.getStyleClass().add(
                "instances-status"
        );

        profileBanner.getStyleClass().add("vanta-profile-banner");
        profileBanner.setVisible(false);
        profileBanner.setManaged(false);

        // =========================================================
        // BUILD
        // =========================================================

        getChildren().addAll(
                header,
                profileBanner,
                scrollPane,
                statusLabel
        );

        loadInstalledContent();
    }

    private void checkForModUpdates() {
        if (!updateOperationRunning.compareAndSet(false, true)) return;
        updateModsButton.setDisable(true);
        updateModsButton.setText("Checking…");
        statusLabel.setText("Checking compatible Modrinth releases for Vanta-managed mods…");

        UiExecutor.shared().execute(() -> {
            try {
                List<ModUpdate> updates = modrinthService.checkForModUpdates(instance);
                UiExecutor.shared().dispatchToUi(() -> {
                    pendingModUpdates = updates;
                    updateOperationRunning.set(false);
                    updateModsButton.setDisable(false);
                    if (updates.isEmpty()) {
                        updateModsButton.setText("Check for updates");
                        statusLabel.setText("All Vanta-managed mods are current. Manually installed mods are not tracked for updates.");
                    } else {
                        updateModsButton.setText("Update " + updates.size());
                        long missing = updates.stream().filter(ModUpdate::artifactMissing).count();
                        statusLabel.setText(updates.size() + " compatible update"
                                + (updates.size() == 1 ? "" : "s") + " available"
                                + (missing == 0 ? "." : "; " + missing + " missing or damaged file(s) will be restored."));
                    }
                });
            } catch (Exception failure) {
                UiExecutor.shared().dispatchToUi(() -> {
                    updateOperationRunning.set(false);
                    updateModsButton.setDisable(false);
                    updateModsButton.setText("Retry update check");
                    statusLabel.setText("Could not check mod updates: "
                            + (failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()));
                });
            }
        });
    }

    private void updateTrackedMods() {
        if (pendingModUpdates.isEmpty() || !updateOperationRunning.compareAndSet(false, true)) return;
        List<ModUpdate> updates = pendingModUpdates;
        updateModsButton.setDisable(true);
        updateModsButton.setText("Updating…");
        pendingModUpdates = List.of();

        UiExecutor.shared().execute(() -> {
            int succeeded = 0;
            List<String> failures = new ArrayList<>();
            for (int index = 0; index < updates.size(); index++) {
                ModUpdate update = updates.get(index);
                final int current = index + 1;
                UiExecutor.shared().dispatchToUi(() -> statusLabel.setText(
                        "Updating " + current + " of " + updates.size() + ": "
                                + update.installed().getFilename()));
                try {
                    modrinthService.installTrackedModUpdate(instance, update, progress ->
                            UiExecutor.shared().dispatchToUi(() -> statusLabel.setText(progress)));
                    succeeded++;
                } catch (Exception failure) {
                    failures.add(update.installed().getFilename() + ": "
                            + (failure.getMessage() == null
                            ? failure.getClass().getSimpleName() : failure.getMessage()));
                }
            }

            int completed = succeeded;
            List<String> failed = List.copyOf(failures);
            UiExecutor.shared().dispatchToUi(() -> {
                updateOperationRunning.set(false);
                updateModsButton.setDisable(false);
                updateModsButton.setText("Check for updates");
                loadInstalledContent();
                if (failed.isEmpty()) {
                    statusLabel.setText("Updated " + completed + " mod"
                            + (completed == 1 ? "." : "s."));
                } else {
                    statusLabel.setText("Updated " + completed + " of " + updates.size()
                            + ". " + failed.size() + " failed: " + String.join("; ", failed));
                }
            });
        });
    }

    // =============================================================
    // SHOW CONTENT
    // =============================================================

    private static javafx.scene.control.MenuItem mirrorAsMenuItem(Button source) {
        javafx.scene.control.MenuItem item = new javafx.scene.control.MenuItem(source.getText());
        item.setOnAction(event -> source.fire());
        item.disableProperty().bind(source.disabledProperty());
        return item;
    }

    private void showContent(
            ContentType type,
            Button allButton,
            Button modsButton,
            Button packsButton,
            Button shadersButton
    ) {

        selectedType =
                type;
        boolean showModUpdates = type == ContentType.ALL || type == ContentType.MODS;
        updateModsButton.setVisible(showModUpdates);
        updateModsButton.setManaged(showModUpdates);

        setButtonStyle(
                allButton,
                type == ContentType.ALL
        );

        setButtonStyle(
                modsButton,
                type == ContentType.MODS
        );

        setButtonStyle(
                packsButton,
                type == ContentType.RESOURCE_PACKS
        );

        setButtonStyle(
                shadersButton,
                type == ContentType.SHADERS
        );

        loadInstalledContent();
    }

    private void setButtonStyle(
            Button button,
            boolean selected
    ) {

        button.getStyleClass().remove("content-tab-active");
        if (selected) {
            button.getStyleClass().add("content-tab-active");
        }
    }

    // =============================================================
    // LOAD CONTENT
    // =============================================================

    private void loadInstalledContent() {
        long requestId = contentLoadGeneration.incrementAndGet();
        ContentType requestedType = selectedType;
        String query = searchField.getText() == null
                ? ""
                : searchField.getText().trim().toLowerCase(java.util.Locale.ROOT);

        statusLabel.setText("Loading installed content…");

        try {
            UiExecutor.shared().execute(() -> {
                try {
                    ContentScanResult result = scanInstalledContent(requestedType, query);
                    UiExecutor.shared().dispatchToUi(() -> {
                        if (requestId != contentLoadGeneration.get() || requestedType != selectedType) {
                            return;
                        }
                        displayInstalledContent(result, requestedType, query);
                    });
                } catch (IOException failure) {
                    UiExecutor.shared().dispatchToUi(() -> {
                        if (requestId != contentLoadGeneration.get() || requestedType != selectedType) {
                            return;
                        }
                        contentList.getChildren().clear();
                        profileBanner.getChildren().clear();
                        profileBanner.setVisible(false);
                        profileBanner.setManaged(false);
                        profileManagedFilenames = Set.of();
                        managedModsByFilename = Map.of();
                        contentFileSizes = Map.of();
                        statusLabel.setText(Localization.text("mods.loadFailedPrefix")
                                + contentStatusName(requestedType) + "s.");
                        System.err.println("[Vanta Mods] Could not scan installed content: "
                                + failure.getMessage());
                    });
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException rejected) {
            statusLabel.setText("Vanta is busy. Try refreshing in a moment.");
        }
    }

    private ContentScanResult scanInstalledContent(ContentType type, String query) throws IOException {
        Path instanceDirectory = instance.getDirectory();
        Path selectedDirectory = switch (type) {
            case ALL -> instanceDirectory;
            case MODS -> instanceDirectory.resolve("mods");
            case RESOURCE_PACKS -> instanceDirectory.resolve("resourcepacks");
            case SHADERS -> instanceDirectory.resolve("shaderpacks");
        };

        List<Path> directories = type == ContentType.ALL
                ? List.of(
                        instanceDirectory.resolve("mods"),
                        instanceDirectory.resolve("resourcepacks"),
                        instanceDirectory.resolve("shaderpacks")
                )
                : List.of(selectedDirectory);

        List<Path> files = new ArrayList<>();
        Map<Path, Long> fileSizes = new HashMap<>();

        for (Path directory : directories) {
            Files.createDirectories(directory);
            try (var entries = Files.list(directory)) {
                entries.filter(path -> !Files.isDirectory(path))
                        .filter(path -> isValidContentFile(path, type))
                        .filter(path -> query.isEmpty()
                                || path.getFileName().toString().toLowerCase(java.util.Locale.ROOT)
                                .contains(query))
                        .forEach(path -> {
                            files.add(path);
                            try {
                                fileSizes.put(path, Files.size(path));
                            } catch (IOException ignored) {
                                // A file can disappear while the folder is being scanned.
                                fileSizes.put(path, 0L);
                            }
                        });
            }
        }

        files.sort(java.util.Comparator.comparing(
                path -> path.getFileName().toString().toLowerCase(java.util.Locale.ROOT)
        ));

        Map<String, InstalledModRecord> managedMods = new HashMap<>();
        Set<String> profileManaged = Set.of();
        ProfileBannerInfo bannerInfo = null;

        if (type == ContentType.ALL || type == ContentType.MODS) {
            List<InstalledModRecord> records = InstalledModManager.load(instance);
            for (InstalledModRecord record : records) {
                if (record != null && record.getFilename() != null && !record.getFilename().isBlank()) {
                    managedMods.put(record.getFilename(), record);
                }
            }
            bannerInfo = loadProfileBannerInfo(records);
            if (bannerInfo != null) {
                profileManaged = bannerInfo.managedFilenames();
            }
        }

        return new ContentScanResult(
                List.copyOf(files),
                Map.copyOf(managedMods),
                Map.copyOf(fileSizes),
                bannerInfo
        );
    }

    private ProfileBannerInfo loadProfileBannerInfo(List<InstalledModRecord> records) {
        try {
            VantaBundleStateStore store = new VantaBundleStateStore();
            VantaBundleState state = store.load(instance);
            if (state == null) {
                return null;
            }

            Set<String> registeredProjects = records.stream()
                    .map(InstalledModRecord::getProjectId)
                    .filter(projectId -> projectId != null && !projectId.isBlank())
                    .collect(java.util.stream.Collectors.toSet());

            // GitHub-release profile components are not in Modrinth's install registry.
            // Keep ownership only while the profile's Vanta Client jar is still present.
            boolean hasManagedVantaClient = state.installedManagedProjectIds().contains("vanta-client")
                    && records.stream().anyMatch(record -> {
                        String filename = record.getFilename();
                        return filename != null && filename.startsWith("dropperutils-")
                                && filename.endsWith(".jar");
                    });
            if (hasManagedVantaClient) {
                registeredProjects.add("vanta-client");
            }

            state = store.reconcileManagedProjects(instance, registeredProjects);
            Set<String> managedProjects = Set.copyOf(state.installedManagedProjectIds());
            Set<String> filenames = records.stream()
                    .filter(record -> managedProjects.contains(record.getProjectId())
                            || (managedProjects.contains("vanta-client")
                            && record.getFilename() != null
                            && record.getFilename().startsWith("dropperutils-")
                            && record.getFilename().endsWith(".jar")))
                    .map(InstalledModRecord::getFilename)
                    .filter(filename -> filename != null && !filename.isBlank())
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());

            return new ProfileBannerInfo(
                    state.profileId() + " · v" + state.profileVersion(),
                    state.selectedBundleIds().size() + " selected bundles · "
                            + filenames.size() + " profile-managed mods",
                    filenames
            );
        } catch (IOException | RuntimeException failure) {
            System.err.println("[Vanta Profiles] Could not refresh instance profile state: "
                    + failure.getClass().getSimpleName());
            return null;
        }
    }

    private void displayInstalledContent(ContentScanResult result, ContentType type, String query) {
        contentList.getChildren().clear();
        managedModsByFilename = result.managedMods();
        contentFileSizes = result.fileSizes();
        profileManagedFilenames = result.profileBanner() == null
                ? Set.of()
                : result.profileBanner().managedFilenames();
        showProfileBanner(result.profileBanner());

        if (result.files().isEmpty()) {
            boolean searching = !query.isBlank();
            String emptyMessage = switch (type) {
                case ALL -> "No installed content.";
                case MODS -> "No mods installed.";
                case RESOURCE_PACKS -> "No resource packs installed.";
                case SHADERS -> "No shaders installed.";
            };
            dev.itsdropper.vanta.ui.kit.EmptyState empty =
                    new dev.itsdropper.vanta.ui.kit.EmptyState(
                            IconView.Type.PACKAGE,
                            emptyMessage,
                            searching ? "Nothing matches your search." : "Browse Modrinth to add some.",
                            searching ? null : "Browse content",
                            browseButtonRef::fire
                    );
            empty.setMaxWidth(Double.MAX_VALUE);
            contentList.getChildren().add(empty);
            statusLabel.setText("0 " + contentStatusName(type) + "s installed.");
            return;
        }

        for (Path file : result.files()) {
            contentList.getChildren().add(type == ContentType.MODS
                    ? createModCard(file)
                    : createFileCard(file));
        }

        statusLabel.setText(result.files().size() + " " + contentStatusName(type)
                + (result.files().size() == 1 ? "" : "s") + " installed.");
    }

    private void showProfileBanner(ProfileBannerInfo info) {
        if (info == null) {
            profileBanner.getChildren().clear();
            profileBanner.setVisible(false);
            profileBanner.setManaged(false);
            return;
        }

        Label title = new Label(info.title());
        title.getStyleClass().add("vanta-profile-banner-title");
        Label details = new Label(info.details());
        details.getStyleClass().add("vanta-profile-banner-details");
        Label ownership = new Label(
                "Only mods installed and tracked by this profile are managed here. Other instance content is untouched.");
        ownership.getStyleClass().add("vanta-profile-banner-note");
        ownership.setWrapText(true);
        profileBanner.getChildren().setAll(title, details, ownership);
        profileBanner.setManaged(true);
        profileBanner.setVisible(true);
    }

    private static String contentStatusName(ContentType type) {
        return switch (type) {
            case ALL -> "item";
            case MODS -> "mod";
            case RESOURCE_PACKS -> "resource pack";
            case SHADERS -> "shader";
        };
    }

    private static boolean isValidContentFile(Path file, ContentType type) {

        String name =
                file.getFileName()
                        .toString()
                        .toLowerCase();

        return switch (type) {

            case ALL ->
                    name.endsWith(".jar") || name.toLowerCase().endsWith(".jar.disabled") || name.endsWith(".zip");

            case MODS ->
                    name.endsWith(".jar")
                            || name.toLowerCase().endsWith(".jar.disabled");

            case RESOURCE_PACKS, SHADERS ->
                    name.endsWith(".zip");
        };
    }

    // =============================================================
    // MOD CARD
    // =============================================================

    private VBox createModCard(
            Path mod
    ) {

        String filename =
                mod.getFileName()
                        .toString();

        ImageView icon =
                createIcon();

        VBox iconBox =
                createIconBox();

        iconBox.getChildren().add(
                icon
        );

        loadJarIcon(
                mod,
                icon
        );

        Label title =
                new Label(
                        cleanName(
                                filename
                        )
                );

        title.getStyleClass().add(
                "instance-name"
        );

        Label metadata =
                new Label(
                        Localization.text("mods.jarPrefix")
                                + formatSize(
                                getFileSize(mod)
                        )
                );

        metadata.getStyleClass().add(
                "instance-loader"
        );

        VBox information =
                new VBox(
                        5,
                        title,
                        metadata
                );
        if (profileManagedFilenames.contains(filename)) {
            Label profileTag = new Label("Vanta Profile");
            profileTag.getStyleClass().add("vanta-profile-mod-tag");
            information.getChildren().add(profileTag);
        }

        HBox.setHgrow(
                information,
                Priority.ALWAYS
        );

        boolean disabled =
                filename.toLowerCase().endsWith(".jar.disabled");

        javafx.scene.control.ToggleButton toggleButton =
                new javafx.scene.control.ToggleButton();
        javafx.scene.shape.Circle knob = new javafx.scene.shape.Circle(12);
        toggleButton.setGraphic(knob);
        toggleButton.setSelected(!disabled);
        knob.setFill(javafx.scene.paint.Color.WHITE);
        knob.setMouseTransparent(true);
        knob.setTranslateX(toggleButton.isSelected() ? 12 : -12);
        toggleButton.getStyleClass().add("mod-toggle");
        updateModToggleStyle(toggleButton);
        toggleButton.setTooltip(
                new Tooltip(
                        disabled
                                ? "Enable this mod"
                                : "Disable this mod"
                )
        );
        toggleButton.setOnAction(event -> {
            boolean enabled = toggleButton.isSelected();
            boolean animationsEnabled = LauncherSettings.isAnimationsEnabled();

            if (!toggleMod(mod)) {
                toggleButton.setSelected(!enabled);
                updateModToggleStyle(toggleButton);
                return;
            }

            updateModToggleStyle(toggleButton);
            toggleButton.setTooltip(new Tooltip(
                    enabled
                            ? "Disable this mod"
                            : "Enable this mod"
            ));

            int targetX = enabled ? 12 : -12;

            if (!animationsEnabled) {
                knob.setTranslateX(targetX);
                loadInstalledContent();
                return;
            }

            toggleButton.setDisable(true);

            TranslateTransition transition =
                    new TranslateTransition(
                            javafx.util.Duration.millis(220),
                            knob
                    );
            transition.setFromX(-targetX);
            transition.setToX(targetX);
            transition.setInterpolator(
                    javafx.animation.Interpolator.EASE_BOTH
            );
            transition.setOnFinished(e -> {
                knob.setTranslateX(targetX);
                toggleButton.setDisable(false);
                loadInstalledContent();
            });
            transition.play();
        });

        Button removeButton = new Button();
        removeButton.setGraphic(IconView.create(IconView.Type.TRASH, 16));
        removeButton.setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
        removeButton.setAccessibleText(Localization.text("common.delete"));
        removeButton.getStyleClass().add("icon-button");
        removeButton.setTooltip(new Tooltip(Localization.text("mods.removeTooltip")));
        removeButton.setOnAction(event -> {
            if (!LauncherSettings.isConfirmRemovalsEnabled()) {
                removeFile(mod);
                return;
            }

            Popup popup = new Popup();
            popup.setAutoHide(true);
            popup.setAutoFix(true);
            popup.setHideOnEscape(true);

            VBox root = new VBox(12);
            root.getStyleClass().add("modrinth-popup");
            double popupWidth = Math.min(430,
                    Math.max(280, removeButton.getScene().getWidth() - 32));
            root.setPrefWidth(popupWidth);
            root.setMaxWidth(popupWidth);

            Label removeTitle = new Label(Localization.text("mods.removeTitle"));
            removeTitle.getStyleClass().add("modrinth-popup-title");

            Label message = new Label(
                    Localization.text("mods.removePrefix") + cleanName(filename) + "?\\nThis will permanently remove the mod from this instance."
            );
            message.setWrapText(true);
            message.getStyleClass().add("modrinth-popup-subtitle");

            Button cancel = new Button(Localization.text("common.cancel"));
            cancel.getStyleClass().add("modrinth-popup-secondary");

            Button remove = new Button(Localization.text("common.delete"));
            remove.getStyleClass().add("modrinth-popup-danger");

            FlowPane actions = new FlowPane(8, 8, cancel, remove);
            actions.setAlignment(Pos.CENTER_RIGHT);
            actions.setMaxWidth(Double.MAX_VALUE);

            root.getChildren().addAll(removeTitle, message, actions);
        ThemeManager.apply(root, ThemeManager.loadAccent());

            popup.getContent().add(root);

            cancel.setOnAction(e -> popup.hide());
            remove.setOnAction(e -> {
                popup.hide();
                removeFile(mod);
            });

            javafx.geometry.Bounds bounds =
                    removeButton.localToScreen(removeButton.getBoundsInLocal());
            if (bounds != null) {
                popup.show(removeButton,
                        Math.max(20, bounds.getMaxX() - popupWidth),
                        bounds.getMinY() - 110);
            }
        });

        HBox buttons = new HBox(8);
        InstalledModRecord managedRecord = managedModsByFilename.get(filename);
        if (managedRecord != null && managedRecord.getProjectId() != null
                && !managedRecord.getProjectId().isBlank()) {
            Button versionsButton = new Button("Versions");
            versionsButton.getStyleClass().add("secondary-button");
            versionsButton.setTooltip(new Tooltip(
                    "Choose any Modrinth release compatible with this instance."));
            versionsButton.setOnAction(event -> showModVersionPicker(mod, managedRecord, versionsButton));
            buttons.getChildren().add(versionsButton);
        }
        buttons.getChildren().addAll(toggleButton, removeButton);

        HBox row =
                new HBox(
                        16,
                        iconBox,
                        information,
                        buttons
                );

        row.setAlignment(
                Pos.CENTER_LEFT
        );

        VBox card =
                new VBox(
                        row
                );

        card.setPadding(
                new Insets(
                        12,
                        8,
                        12,
                        12
                )
        );

        card.getStyleClass().add(
                "instance-card"
        );

        return card;
    }

    private void showModVersionPicker(Path mod, InstalledModRecord installed, Button sourceButton) {
        if (updateOperationRunning.get() || sourceButton.getScene() == null) return;
        sourceButton.setDisable(true);
        sourceButton.setText("Loading…");
        statusLabel.setText("Loading compatible Modrinth releases…");

        UiExecutor.shared().execute(() -> {
            try {
                List<ModrinthVersion> compatible = modrinthService.getCompatibleVersions(
                        instance, installed.getProjectId());
                UiExecutor.shared().dispatchToUi(() -> {
                    sourceButton.setDisable(false);
                    sourceButton.setText("Versions");
                    if (compatible.isEmpty()) {
                        statusLabel.setText("No compatible Modrinth releases were found for this instance.");
                        return;
                    }
                    openModVersionPicker(mod, installed, sourceButton, compatible);
                });
            } catch (Exception failure) {
                UiExecutor.shared().dispatchToUi(() -> {
                    sourceButton.setDisable(false);
                    sourceButton.setText("Versions");
                    statusLabel.setText("Could not load versions: " + (failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()));
                });
            }
        });
    }

    private void openModVersionPicker(
            Path mod,
            InstalledModRecord installed,
            Button sourceButton,
            List<ModrinthVersion> compatible
    ) {
        Popup popup = new Popup();
        popup.setAutoHide(true);
        popup.setAutoFix(true);
        popup.setHideOnEscape(true);

        VBox root = new VBox(12);
        root.getStyleClass().add("modrinth-popup");
        root.setPrefWidth(Math.min(460, Math.max(300, getScene().getWidth() - 32)));
        root.setMaxWidth(root.getPrefWidth());

        Label heading = new Label("Select mod version");
        heading.getStyleClass().add("modrinth-popup-title");
        Label context = new Label("Compatible with Minecraft " + instance.getMinecraftVersion()
                + " · " + instance.getDisplayLoader());
        context.getStyleClass().add("modrinth-popup-subtitle");
        context.setWrapText(true);

        ComboBox<ModrinthVersion> selector = new ComboBox<>();
        selector.getItems().setAll(compatible);
        selector.setMaxWidth(Double.MAX_VALUE);
        selector.setPrefWidth(420);
        java.util.function.Function<ModrinthVersion, String> versionLabel = version -> {
            String number = version.getVersionNumber() == null || version.getVersionNumber().isBlank()
                    ? version.getName() : version.getVersionNumber();
            if (number == null || number.isBlank()) number = version.getId();
            String type = version.getVersionType() == null ? "unknown" : version.getVersionType();
            return number + "  ·  " + type;
        };
        selector.setButtonCell(new ListCell<>() {
            @Override protected void updateItem(ModrinthVersion item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "Select a release" : versionLabel.apply(item));
            }
        });
        selector.setCellFactory(list -> new ListCell<>() {
            @Override protected void updateItem(ModrinthVersion item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : versionLabel.apply(item));
            }
        });
        ModrinthVersion current = compatible.stream()
                .filter(version -> installed.getVersionId() != null
                        && installed.getVersionId().equals(version.getId()))
                .findFirst().orElse(compatible.get(0));
        selector.getSelectionModel().select(current);

        Label details = new Label();
        details.getStyleClass().add("modrinth-popup-subtitle");
        details.setWrapText(true);
        Runnable updateDetails = () -> {
            ModrinthVersion selected = selector.getValue();
            if (selected == null) {
                details.setText("Select a release to continue.");
                return;
            }
            String gameVersions = selected.getGameVersions() == null ? "Unknown"
                    : String.join(", ", selected.getGameVersions());
            String loaders = selected.getLoaders() == null ? "Unknown"
                    : String.join(", ", selected.getLoaders());
            details.setText("Minecraft: " + gameVersions + "\nLoaders: " + loaders
                    + "\nDownloads: " + String.format(java.util.Locale.ROOT, "%,d", selected.getDownloads())
                    + (selected.getId().equals(installed.getVersionId()) ? "\nCurrently installed" : ""));
        };
        selector.valueProperty().addListener((observable, oldValue, newValue) -> updateDetails.run());
        updateDetails.run();

        Button cancel = new Button("Cancel");
        cancel.getStyleClass().add("modrinth-popup-secondary");
        Button install = new Button("Install selected version");
        install.getStyleClass().add("modrinth-popup-primary");
        install.setDisable(selector.getValue() == null
                || selector.getValue().getId().equals(installed.getVersionId()));
        selector.valueProperty().addListener((observable, oldValue, newValue) ->
                install.setDisable(newValue == null || newValue.getId().equals(installed.getVersionId())));

        FlowPane actions = new FlowPane(8, 8, cancel, install);
        actions.setAlignment(Pos.CENTER_RIGHT);
        root.getChildren().addAll(heading, context, selector, details, actions);
        ThemeManager.apply(root, ThemeManager.loadAccent());
        popup.getContent().add(root);
        cancel.setOnAction(event -> popup.hide());
        install.setOnAction(event -> {
            ModrinthVersion selected = selector.getValue();
            if (selected == null || !updateOperationRunning.compareAndSet(false, true)) return;
            selector.setDisable(true);
            install.setDisable(true);
            cancel.setDisable(true);
            statusLabel.setText("Installing " + versionLabel.apply(selected) + "…");
            updateModsButton.setDisable(true);
            UiExecutor.shared().execute(() -> {
                try {
                    modrinthService.installTrackedModVersion(instance, installed, selected,
                            progress -> UiExecutor.shared().dispatchToUi(() -> statusLabel.setText(progress)));
                    UiExecutor.shared().dispatchToUi(() -> {
                        updateOperationRunning.set(false);
                        updateModsButton.setDisable(false);
                        popup.hide();
                        loadInstalledContent();
                        statusLabel.setText("Installed " + versionLabel.apply(selected) + ".");
                    });
                } catch (Exception failure) {
                    UiExecutor.shared().dispatchToUi(() -> {
                        updateOperationRunning.set(false);
                        updateModsButton.setDisable(false);
                        selector.setDisable(false);
                        install.setDisable(false);
                        cancel.setDisable(false);
                        statusLabel.setText("Version install failed: " + (failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()));
                    });
                }
            });
        });

        javafx.geometry.Bounds bounds = sourceButton.localToScreen(sourceButton.getBoundsInLocal());
        if (bounds != null) {
            popup.show(sourceButton, Math.max(16, bounds.getMinX()), bounds.getMaxY() + 8);
        }
    }

    // =============================================================
    // RESOURCE PACK / SHADER CARD
    // =============================================================

    private VBox createFileCard(
            Path file
    ) {

        String filename =
                file.getFileName()
                        .toString();

        ImageView icon =
                createIcon();

        VBox iconBox =
                createIconBox();

        iconBox.getChildren().add(
                icon
        );

        loadZipIcon(
                file,
                icon
        );

        Label title =
                new Label(
                        cleanName(
                                filename
                        )
                );

        title.getStyleClass().add(
                "instance-name"
        );

        String parentName =
                file.getParent() == null
                        ? ""
                        : file.getParent()
                                .getFileName()
                                .toString()
                                .toLowerCase();

        String typeName;

        if (parentName.equals("mods")) {
            typeName = "JAR";
        } else if (parentName.equals("resourcepacks")) {
            typeName = "RESOURCE PACK";
        } else if (parentName.equals("shaderpacks")) {
            typeName = "SHADER";
        } else {
            typeName = switch (selectedType) {
                case MODS -> "JAR";
                case RESOURCE_PACKS -> "RESOURCE PACK";
                case SHADERS -> "SHADER";
                case ALL -> "CONTENT";
            };
        }

        Label metadata =
                new Label(
                        typeName
                                + " • "
                                + formatSize(
                                getFileSize(file)
                        )
                );

        metadata.getStyleClass().add(
                "instance-loader"
        );

        VBox information =
                new VBox(
                        5,
                        title,
                        metadata
                );

        HBox.setHgrow(
                information,
                Priority.ALWAYS
        );

        Button removeButton = new Button();
        removeButton.setGraphic(IconView.create(IconView.Type.TRASH, 16));
        removeButton.setContentDisplay(javafx.scene.control.ContentDisplay.GRAPHIC_ONLY);
        removeButton.setAccessibleText(Localization.text("common.delete"));
        removeButton.setTooltip(new Tooltip(Localization.text("common.delete")));
        removeButton.getStyleClass().add("icon-button");

        removeButton.setOnAction(
                event ->
                        removeFile(
                                file
                        )
        );

        HBox row =
                new HBox(
                        16,
                        iconBox,
                        information,
                        removeButton
                );

        row.setAlignment(
                Pos.CENTER_LEFT
        );

        VBox card =
                new VBox(
                        row
                );

        card.setPadding(
                new Insets(
                        12,
                        8,
                        12,
                        12
                )
        );

        card.getStyleClass().add(
                "instance-card"
        );

        return card;
    }

    // =============================================================
    // ICON
    // =============================================================

    private ImageView createIcon() {

        ImageView icon =
                new ImageView();

        icon.setFitWidth(
                52
        );

        icon.setFitHeight(
                52
        );

        icon.setPreserveRatio(
                true
        );

        icon.setSmooth(
                true
        );

        Rectangle clip =
                new Rectangle(
                        52,
                        52
                );

        clip.setArcWidth(
                14
        );

        clip.setArcHeight(
                14
        );

        icon.setClip(
                clip
        );

        return icon;
    }

    private VBox createIconBox() {

        VBox iconBox =
                new VBox();

        iconBox.setAlignment(
                Pos.CENTER
        );

        iconBox.setMinSize(
                52,
                52
        );

        iconBox.setPrefSize(
                52,
                52
        );

        iconBox.setMaxSize(
                52,
                52
        );

        iconBox.getStyleClass().add(
                "mod-icon-box"
        );

        return iconBox;
    }

    // =============================================================
    // LOAD MOD ICON
    // =============================================================

    private void loadJarIcon(
            Path mod,
            ImageView imageView
    ) {

        UiExecutor.shared().execute(() -> {

                    try {

                        try (JarFile jar =
                                     new JarFile(
                                             mod.toFile()
                                     )) {

                            String iconPath =
                                    findIconPath(
                                            jar
                                    );

                            if (iconPath == null) {
                                return;
                            }

                            var entry =
                                    jar.getJarEntry(
                                            iconPath
                                    );

                            if (entry == null) {
                                return;
                            }

                            BufferedImage bufferedImage;

                            try (InputStream input =
                                         jar.getInputStream(
                                                 entry
                                         )) {

                                bufferedImage =
                                        ImageIO.read(
                                                input
                                        );
                            }

                            if (bufferedImage == null) {
                                return;
                            }

                            Image image =
                                    bufferedImageToImage(
                                            bufferedImage
                                    );

                            UiExecutor.shared().dispatchToUi(() -> {

                                if (!image.isError()) {

                                    imageView.setImage(
                                            image
                                    );
                                }
                            });
                        }

                    } catch (Throwable ex) {

                        ex.printStackTrace();
                    }
        });


    }

    // =============================================================
    // LOAD ZIP ICON
    // =============================================================

    private void loadZipIcon(
            Path file,
            ImageView imageView
    ) {

        UiExecutor.shared().execute(() -> {

                    try {

                        try (ZipFile zip =
                                     new ZipFile(
                                             file.toFile()
                                     )) {

                            String iconPath =
                                    findZipIconPath(
                                            zip
                                    );

                            if (iconPath == null) {
                                return;
                            }

                            ZipEntry entry =
                                    zip.getEntry(
                                            iconPath
                                    );

                            if (entry == null) {
                                return;
                            }

                            BufferedImage bufferedImage;

                            try (InputStream input =
                                         zip.getInputStream(
                                                 entry
                                         )) {

                                bufferedImage =
                                        ImageIO.read(
                                                input
                                        );
                            }

                            if (bufferedImage == null) {
                                return;
                            }

                            Image image =
                                    bufferedImageToImage(
                                            bufferedImage
                                    );

                            UiExecutor.shared().dispatchToUi(() -> {

                                if (!image.isError()) {

                                    imageView.setImage(
                                            image
                                    );
                                }
                            });
                        }

                    } catch (Throwable ex) {

                        ex.printStackTrace();
                    }
        });


    }

    private Image bufferedImageToImage(
            BufferedImage bufferedImage
    ) throws IOException {

        ByteArrayOutputStream output =
                new ByteArrayOutputStream();

        ImageIO.write(
                bufferedImage,
                "png",
                output
        );

        return new Image(
                new ByteArrayInputStream(
                        output.toByteArray()
                )
        );
    }

    // =============================================================
    // FIND ZIP ICON
    // =============================================================

    private String findZipIconPath(
            ZipFile zip
    ) {

        if (selectedType ==
                ContentType.RESOURCE_PACKS) {

            String[] resourcePackIcons = {
                    "pack.png",
                    "assets/minecraft/pack.png",
                    "icon.png"
            };

            for (String path :
                    resourcePackIcons) {

                ZipEntry entry =
                        zip.getEntry(
                                path
                        );

                if (entry != null
                        && !entry.isDirectory()) {

                    return path;
                }
            }

            return findAnyPng(
                    zip
            );
        }

        String[] shaderIcons = {
                "shaders/icon.png",
                "icon.png",
                "preview.png",
                "thumbnail.png"
        };

        for (String path :
                shaderIcons) {

            ZipEntry entry =
                    zip.getEntry(
                            path
                    );

            if (entry != null
                    && !entry.isDirectory()) {

                return path;
            }
        }

        return findAnyPng(
                zip
        );
    }

    private String findAnyPng(
            ZipFile zip
    ) {

        var entries =
                zip.entries();

        while (entries.hasMoreElements()) {

            ZipEntry entry =
                    entries.nextElement();

            if (entry.isDirectory()) {
                continue;
            }

            String name =
                    entry.getName()
                            .toLowerCase();

            if (name.endsWith(".png")) {

                return entry.getName();
            }
        }

        return null;
    }

    // =============================================================
    // FIND JAR ICON
    // =============================================================

    private String findIconPath(
            JarFile jar
    ) {

        try {

            var fabricModJson =
                    jar.getJarEntry(
                            "fabric.mod.json"
                    );

            if (fabricModJson != null) {

                try (InputStream input =
                             jar.getInputStream(
                                     fabricModJson
                             )) {

                    String json =
                            new String(
                                    input.readAllBytes(),
                                    StandardCharsets.UTF_8
                            );

                    Pattern pattern =
                            Pattern.compile(
                                    "\"icon\"\\s*:\\s*\"([^\"]+)\""
                            );

                    Matcher matcher =
                            pattern.matcher(
                                    json
                            );

                    if (matcher.find()) {

                        String icon =
                                matcher.group(1);

                        if (jar.getJarEntry(icon) != null) {
                            return icon;
                        }
                    }

                    pattern =
                            Pattern.compile(
                                    "\"(?:16|32|64|128)\"\\s*:\\s*\"([^\"]+)\""
                            );

                    matcher =
                            pattern.matcher(
                                    json
                            );

                    while (matcher.find()) {

                        String icon =
                                matcher.group(1);

                        if (jar.getJarEntry(icon) != null) {
                            return icon;
                        }
                    }
                }
            }

        } catch (Throwable ex) {

            ex.printStackTrace();
        }

        String[] commonNames = {
                "icon.png",
                "icon.jpg",
                "icon.jpeg",
                "assets/icon.png"
        };

        for (String name :
                commonNames) {

            if (jar.getJarEntry(name) != null) {
                return name;
            }
        }

        return null;
    }

    // =============================================================
    // REMOVE
    // =============================================================

    private void updateModToggleStyle(javafx.scene.control.ToggleButton toggleButton) {
        toggleButton.getStyleClass().removeAll("mod-toggle-enabled", "mod-toggle-disabled");
        toggleButton.getStyleClass().add(
                toggleButton.isSelected() ? "mod-toggle-enabled" : "mod-toggle-disabled"
        );
    }

    private boolean toggleMod(Path file) {
        try {
            String name = file.getFileName().toString();
            Path target;

            if (name.toLowerCase().endsWith(".jar.disabled")) {
                target = file.resolveSibling(
                        name.substring(0, name.length() - ".DISABLED".length())
                );
            } else {
                target = file.resolveSibling(name + ".DISABLED");
            }

            Files.move(file, target);
            if (isModDirectory(file.getParent())) {
                try {
                    InstalledModManager.renameByFilename(
                            instance, name, target.getFileName().toString());
                } catch (IOException registryFailure) {
                    try {
                        Files.move(target, file);
                    } catch (IOException rollbackFailure) {
                        registryFailure.addSuppressed(rollbackFailure);
                    }
                    throw registryFailure;
                }
            }
            return true;
        } catch (IOException e) {
            statusLabel.setText(
                    Localization.text("mods.toggleFailed")
            );
            return false;
        }
    }

    private static boolean isModDirectory(Path directory) {
        return directory != null && directory.getFileName() != null
                && "mods".equalsIgnoreCase(directory.getFileName().toString());
    }

    private void openContentFolder() {
        Path directory = switch (selectedType) {
            case ALL -> instance.getDirectory();
            case MODS -> instance.getDirectory().resolve("mods");
            case RESOURCE_PACKS -> instance.getDirectory().resolve("resourcepacks");
            case SHADERS -> instance.getDirectory().resolve("shaderpacks");
        };

        try {
            Files.createDirectories(directory);

            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(directory.toFile());
            }
        } catch (Exception e) {
            statusLabel.setText(Localization.text("mods.openFolderFailed"));
        }
    }

    private void removeFile(
            Path file
    ) {

        List<InstalledModRecord> removedRecords = List.of();
        boolean managedMod = isModDirectory(file.getParent());

        try {
            if (managedMod) {
                removedRecords = InstalledModManager.removeByFilename(
                        instance, file.getFileName().toString());
            }

            Files.deleteIfExists(file);
            if (managedMod) {
                try {
                    new LaunchHistoryRepository().recordActivity(instance,
                            LaunchHistoryRepository.Outcome.MOD_REMOVED,
                            "Removed managed mod file: " + file.getFileName());
                } catch (IOException | RuntimeException historyFailure) {
                    System.err.println("[Vanta Timeline] Could not record mod removal: "
                            + historyFailure.getClass().getSimpleName());
                }
            }
            loadInstalledContent();

        } catch (IOException e) {
            if (managedMod) {
                for (InstalledModRecord record : removedRecords) {
                    try {
                        InstalledModManager.add(instance, record);
                    } catch (IOException restoreFailure) {
                        e.addSuppressed(restoreFailure);
                    }
                }
            }

            e.printStackTrace();
            statusLabel.setText(
                    Localization.text("mods.removeFailedPrefix")
                            + file.getFileName()
                            + "."
            );
        }
    }

    // =============================================================
    // NAME
    // =============================================================

    private String cleanName(
            String filename
    ) {

        String lower =
                filename.toLowerCase();

        if (lower.endsWith(".jar.disabled")) {
            return filename.substring(0, filename.length() - ".jar.DISABLED".length());
        }
        if (lower.endsWith(".jar")
                || lower.endsWith(".zip")) {

            return filename.substring(
                    0,
                    filename.length() - 4
            );
        }

        return filename;
    }

    // =============================================================
    // FILE SIZE
    // =============================================================

    private long getFileSize(Path path) {
        return contentFileSizes.getOrDefault(path, 0L);
    }

    private String formatSize(
            long bytes
    ) {

        if (bytes < 1024) {

            return bytes + " B";
        }

        if (bytes < 1024 * 1024) {

            return String.format(
                    "%.1f KB",
                    bytes / 1024.0
            );
        }

        return String.format(
                "%.1f MB",
                bytes / (1024.0 * 1024.0)
        );
    }
}