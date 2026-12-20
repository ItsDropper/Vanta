package dev.itsdropper.vanta.ui;

import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import dev.itsdropper.vanta.launcher.instance.InstanceInstaller;
import dev.itsdropper.vanta.launcher.instance.InstanceManager;
import dev.itsdropper.vanta.launcher.bundle.VantaBundleManifest;
import dev.itsdropper.vanta.launcher.bundle.VantaBundleResolver;
import dev.itsdropper.vanta.launcher.bundle.VantaBundleState;
import dev.itsdropper.vanta.launcher.bundle.VantaBundleStateStore;
import dev.itsdropper.vanta.launcher.bundle.VantaBundleManifestSnapshotStore;
import dev.itsdropper.vanta.launcher.instance.InstanceInstallationProgress;
import dev.itsdropper.vanta.ui.components.InstanceCreationProgressDialog;
import dev.itsdropper.vanta.launcher.instance.EnvironmentGuardianService;
import dev.itsdropper.vanta.launcher.repair.CrashCaseRepository;
import dev.itsdropper.vanta.launcher.repair.FailureCategory;
import dev.itsdropper.vanta.launcher.repair.RepairDiagnosticEngine;
import dev.itsdropper.vanta.launcher.repair.RepairCoordinator;
import dev.itsdropper.vanta.launcher.instance.InstancePresets;
import dev.itsdropper.vanta.launcher.Platform;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.model.InstancePreset;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthContentType;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthProject;
import dev.itsdropper.vanta.launcher.service.*;
import dev.itsdropper.vanta.launcher.update.*;
import dev.itsdropper.vanta.ui.components.NotificationManager;
import dev.itsdropper.vanta.ui.components.CommandPalette;
import dev.itsdropper.vanta.ui.ThemeManager;
import dev.itsdropper.vanta.ui.VantaUI;
import dev.itsdropper.vanta.ui.SidebarScreenshotCapture;
import dev.itsdropper.vanta.ui.async.UiExecutor;
import dev.itsdropper.vanta.ui.LauncherSettings;
import dev.itsdropper.vanta.telemetry.TelemetryService;
import dev.itsdropper.vanta.ui.components.Sidebar;
import dev.itsdropper.vanta.ui.components.TopNav;
import dev.itsdropper.vanta.ui.components.MinecraftBackdrop;
import dev.itsdropper.vanta.ui.views.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import java.util.function.Consumer;

public class LauncherView {

    /** Height of the combined title bar and navigation row; full-window overlays start below it. */
    private static final double TITLE_BAR_HEIGHT = 56;

    private final StackPane root;
    private final MinecraftBackdrop backdrop;
    private final dev.itsdropper.vanta.ui.kit.ArtPane versionArt;
    private String backdropVersion = "";
    private final Stage stage;
    private final boolean screenshotMode;
    private final BorderPane window;

    private final AccountService accountService;
    private final MultiLaunchService launchService;
    private final EnvironmentGuardianService environmentGuardianService;
    private final DiscordPresenceService discordPresenceService;

    private final TopNav sidebar;
    private final StackPane content;
    private final ViewHost viewHost;

    private final HomeView homeView;
    private final AccountsView accountsView;
    private final SkinChangerView skinChangerView;
    private final InstancesView instancesView;
    private final GlobalModsView globalModsView;
    private final StateCenterView stateCenterView;
    private final SettingsView settingsView;
    private final CreateInstanceTypeView createInstanceTypeView;
    private final DownloadCenterView downloadCenterView;
    private final StatisticsView statisticsView;
    private final GameLogView gameLogView;
    private final ServerManagerView serverManagerView;
    private final ExperimentalView experimentalView;
    private final CrashLabView crashLabView;

    private final AtomicBoolean updateInProgress = new AtomicBoolean();
    private static final int MAX_AUTOMATIC_REPAIR_ATTEMPTS = 2;
    private final Map<String, Integer> automaticRepairAttempts = new HashMap<>();

    private final NotificationManager notifications;
    private final CommandPalette commandPalette;

    private final TitleBar titleBar;
    private LaunchService.LaunchState previousLaunchState = LaunchService.LaunchState.IDLE;
    private final Runnable onReady;
    private final javafx.event.EventHandler<javafx.scene.input.KeyEvent> keyboardShortcutHandler =
            this::handleKeyboardShortcut;


    public LauncherView(Stage stage) {
        this(stage, () -> {}, false);
    }

    public LauncherView(Stage stage, Runnable onReady) {
        this(stage, onReady, false);
    }

    /** Creates the normal launcher or an isolated UI screenshot session. */
    public LauncherView(Stage stage, Runnable onReady, boolean screenshotMode) {
        this.stage = stage;
        this.onReady = onReady;
        this.screenshotMode = screenshotMode;
        // Keep CSS-based rounded surfaces, but avoid custom JavaFX Path clips
        // in the live scene. On some Windows rendering pipelines these clips
        // can make the scene contents disappear after the splash-root swap.
        VantaUI.setSquircleClippingEnabled(false);

        root =
                new StackPane();
        VantaUI.install(root);

        backdrop = new MinecraftBackdrop();
        backdrop.widthProperty().bind(root.widthProperty());
        backdrop.heightProperty().bind(root.heightProperty());
        backdrop.setAccent(ThemeManager.loadAccent());
        backdrop.setEnabled(
                LauncherSettings.isAmbientSceneEnabled(),
                LauncherSettings.isAnimationsEnabled() && !screenshotMode
        );
        // Solid midnight base: with the painted scene off, the version artwork and panels sit on this.
        javafx.scene.layout.Region base = new javafx.scene.layout.Region();
        base.getStyleClass().add("app-base");
        base.setMouseTransparent(true);
        backdrop.setVisible(LauncherSettings.isAmbientSceneEnabled() && !screenshotMode);
        root.getChildren().addAll(base, backdrop);

        // The selected instance's release artwork sits over the painted scene (which stays as the fallback)
        // and under a scrim that keeps text readable while the picture stays visible through the panels.
        versionArt = dev.itsdropper.vanta.ui.kit.ArtPane.backdrop(
                LauncherSettings.getBackdropVersion());
        versionArt.getStyleClass().add("version-backdrop");
        javafx.scene.layout.Region versionScrim = new javafx.scene.layout.Region();
        versionScrim.getStyleClass().add("version-backdrop-scrim");
        versionScrim.setMouseTransparent(true);
        root.getChildren().addAll(versionArt, versionScrim);

        root.sceneProperty().addListener((observable, previousScene, nextScene) -> {
            if (previousScene != null) {
                previousScene.removeEventFilter(
                        javafx.scene.input.KeyEvent.KEY_PRESSED,
                        keyboardShortcutHandler
                );
            }
            if (nextScene != null) {
                nextScene.addEventFilter(
                        javafx.scene.input.KeyEvent.KEY_PRESSED,
                        keyboardShortcutHandler
                );
            }
        });

        window =
                new BorderPane();

        window.getStyleClass().add(
                "launcher"
        );

        root.getChildren().add(
                window
        );

        notifications =
                new NotificationManager(
                        root
                );

        dev.itsdropper.vanta.LauncherProcessLifecycle.registerCleanup(
                notifications::close
        );

        window.prefWidthProperty().bind(
                root.widthProperty()
        );

        window.prefHeightProperty().bind(
                root.heightProperty()
        );

        window.maxWidthProperty().bind(
                root.widthProperty()
        );

        window.maxHeightProperty().bind(
                root.heightProperty()
        );

        VantaUI.applySquircle(window, VantaUI.RADIUS_WINDOW);

        accountService =
                new AccountService();

        launchService =
                new MultiLaunchService(
                        accountService
                );
        launchService.setCrashIsolationApprovalHandler((instance, approve) -> {
            try {
                var conflict = new dev.itsdropper.vanta.launcher.diagnostics.ModBisectService()
                        .findUniqueManagedConflict(instance);
                if (conflict.isPresent()) {
                    var candidate = conflict.get();
                    notifications.confirm(
                            "Incompatible mods detected",
                            candidate.declaringModId() + " declares an incompatibility with "
                                    + candidate.incompatibleModId() + ". Disable "
                                    + candidate.declaringModId() + " and retry? Its JAR will be preserved as .DISABLED.",
                            "Disable mod",
                            approve
                    );
                    return;
                }
            } catch (Exception diagnosisFailure) {
                System.err.println("[Vanta Auto Repair] Quick incompatibility check failed: "
                        + diagnosisFailure.getClass().getSimpleName());
            }
            notifications.confirm(
                    "Allow automatic mod isolation?",
                    "Possible mod crash in " + instance.getName()
                            + ". Allow controlled isolation tests? Mod files will be preserved.",
                    "Allow isolation",
                    approve
            );
        });

        environmentGuardianService = new EnvironmentGuardianService(launchService);

        discordPresenceService =
                new DiscordPresenceService();

        launchService.addStateListener(state -> {
            Instance running = launchService.getRunningInstance();

            if (running != null) {
                discordPresenceService.update(running);
            } else if (state == LaunchService.LaunchState.IDLE) {
                discordPresenceService.clear();
            }

            NotificationManager manager = NotificationManager.getGlobal();

            if (manager != null) {
                if (state == LaunchService.LaunchState.PREPARING) {
                    manager.showProgress(
                            "Starting Minecraft",
                            "Preparing the selected instance..."
                    );
                } else if (state == LaunchService.LaunchState.RUNNING) {
                    if (LauncherSettings.isHideLauncherOnLaunchEnabled()) {
                        UiExecutor.shared().dispatchToUi(stage::hide);
                    }
                    manager.success(
                            "Minecraft started",
                            running == null
                                    ? "The Minecraft process is running."
                                    : running.getName() + " is now running."
                    );
                } else if (state == LaunchService.LaunchState.ERROR) {
                    LaunchFailure failure = launchService.getLastFailure();
                    manager.error(
                            failure == null ? "Minecraft launch failed" : failure.title(),
                            failure == null
                                    ? "Vanta could not start the instance."
                                    : failure.description()
                    );
                    if (failure != null) {
                        UiExecutor.shared().dispatchToUi(() -> showRepairView(failure));
                    }
                } else if (state == LaunchService.LaunchState.IDLE
                        && (previousLaunchState == LaunchService.LaunchState.CLOSING
                        || previousLaunchState == LaunchService.LaunchState.RUNNING
                        || previousLaunchState == LaunchService.LaunchState.STARTING)) {
                    if (LauncherSettings.isHideLauncherOnLaunchEnabled()) {
                        UiExecutor.shared().dispatchToUi(stage::show);
                    }
                    manager.success(
                            "Minecraft closed",
                            "The Minecraft process has exited."
                    );
                }
            }

            previousLaunchState = state;
        });

        titleBar =
                new TitleBar(
                        stage,
                        accountService
                );

        dev.itsdropper.vanta.LauncherProcessLifecycle.registerCleanup(
                accountService::close
        );
        dev.itsdropper.vanta.LauncherProcessLifecycle.registerCleanup(
                environmentGuardianService::close
        );
        dev.itsdropper.vanta.LauncherProcessLifecycle.registerCleanup(
                discordPresenceService::shutdown
        );

        sidebar = new TopNav();
        titleBar.setNavigation(sidebar);
        window.setTop(titleBar);

        content =
                new StackPane();

        content.getStyleClass().add(
                "content"
        );
        content.getStyleClass().add(
                "app-content"
        );

        viewHost = new ViewHost(content);

        // Pages live on one inset sheet; the margin leaves a frame gutter on
        // the right and bottom, the sidebar and title bar form the other sides.
        content.setPadding(
                new Insets(8)
        );

        BorderPane.setMargin(
                content,
                new Insets(0, 14, 14, 14)
        );

        window.setCenter(
                content
        );

        homeView =
                new HomeView(
                        accountService,
                        launchService,
                        this::showRepairView,
                        this::launchFromHome,
                        this::showCreateInstanceView,
                        () -> showPage(Sidebar.Page.INSTANCES)
                );

        homeView.setOnFeaturedVersion(version -> {
            if (version != null && !version.isBlank() && !version.equals(backdropVersion)) {
                backdropVersion = version;
                LauncherSettings.setBackdropVersion(version);
                versionArt.setVersion(version);
            }
        });

        accountsView =
                new AccountsView(
                        accountService
                );

        skinChangerView =
                new SkinChangerView(
                        accountService,
                        screenshotMode
                );

        instancesView =
                new InstancesView(
                        launchService,
                        this::showCreateInstanceView,
                        this::showInstanceMods,
                        screenshotMode
                );

        createInstanceTypeView =
                new CreateInstanceTypeView(
                        this::showCreateInstanceView,
                        this::showCustomCreateInstanceView,
                        this::showImportInstanceView,
                        this::showPresetInstanceView,
                        this::showModrinthModpackView,
                        this::showVantaProfilesView
                );

        globalModsView =
                new GlobalModsView(
                        this::showGlobalContentDetails,
                        screenshotMode
                );

        stateCenterView = new StateCenterView();
        downloadCenterView = new DownloadCenterView(screenshotMode);
        statisticsView = new StatisticsView();
        gameLogView = new GameLogView(launchService::getRecentOutput, launchService::addOutputListener);
        serverManagerView = new ServerManagerView();
        experimentalView = new ExperimentalView(accountService, this::showCrashCaseReviewView);
        crashLabView = new CrashLabView(this::showCrashCaseReviewView);

        settingsView =
                new SettingsView(
                        accountService,
                        this::setAccentColor,
                        this::showOnboarding,
                        this::performUpdate
                );

        sidebar.setOnPageSelected(
                this::showPage
        );

        commandPalette = new CommandPalette(createCommands());
        root.getChildren().add(commandPalette);
        StackPane.setAlignment(commandPalette, javafx.geometry.Pos.CENTER);

        AnimationUtils.installInteractiveAnimations(sidebar);
        AnimationUtils.installInteractiveAnimations(titleBar);

        if (!screenshotMode) {
            environmentGuardianService.start();
            installFileDrop();
            warnIfDataFolderInOneDrive();
            TelemetryService.track("launcher_started");
            showPage(switch (LauncherSettings.getStartPage()) {
                case "Instances" -> Sidebar.Page.INSTANCES;
                case "Mods" -> Sidebar.Page.MODS;
                default -> Sidebar.Page.HOME;
            });
            loadAccount();
            settingsView.refreshDebugAccess();
            if (LauncherSettings.isUpdateChecksEnabled()
                    || LauncherSettings.isAutoUpdateOnLaunchEnabled()) {
                checkForUpdates();
            }
            if (OnboardingManager.shouldShow()) {
                UiExecutor.shared().dispatchToUi(this::showOnboarding);
            } else if (!dev.itsdropper.vanta.ui.legal.LegalAcceptance.isCurrent()) {
                // Existing users accept the terms once, and again whenever either document changes.
                UiExecutor.shared().dispatchToUi(this::showLegalGate);
            }
        } else {
            homeView.prepareScreenshotPreview();
            stateCenterView.prepareScreenshotPreview();
            showPageForCapture(Sidebar.Page.HOME);
        }
    }

    private List<CommandPalette.Command> createCommands() {
        List<CommandPalette.Command> commands = new ArrayList<>();

        // Sidebar.Page is the single source of truth for navigation labels,
        // descriptions and keyboard shortcuts used by both navigation surfaces.
        for (Sidebar.Page page : Sidebar.Page.values()) {
            commands.add(new CommandPalette.Command(
                    page.title(),
                    page.description(),
                    page.shortcutNumber() > 0 ? "Ctrl+" + page.shortcutNumber() : "",
                    () -> showPage(page)
            ));
        }

        commands.add(new CommandPalette.Command(
                "Create instance",
                "Install vanilla, Fabric, Forge or a modpack",
                "Ctrl+N",
                this::showCreateInstanceView
        ));
        commands.add(new CommandPalette.Command(
                "Import instance",
                "Import an existing Minecraft profile",
                "",
                this::showImportInstanceView
        ));
        commands.add(new CommandPalette.Command(
                "Repair Vanta installation",
                "Reinstall the latest verified launcher package without touching instances or settings",
                "",
                this::repairApplicationInstallation
        ));
        for (Instance instance : instancesView.getLoadedInstances()) {
            commands.add(new CommandPalette.Command(
                    "Launch " + instance.getName(),
                    "Minecraft " + instance.getMinecraftVersion() + " · " + instance.getDisplayLoader(),
                    "",
                    () -> launchFromHome(instance)
            ));
        }
        return List.copyOf(commands);
    }

    /**
     * Explicit application-level recovery. The normal update path already
     * verifies the release checksum and delegates replacement to the isolated
     * updater process, so this reuses that tested transaction instead of
     * attempting to overwrite the running jpackage image.
     */
    private void repairApplicationInstallation() {
        if (!Platform.supportsDesktop()) {
            notifications.error("Application repair unavailable",
                    "No packaged Vanta release is available for this operating system or architecture.");
            return;
        }

        javafx.scene.control.Alert confirmation = new javafx.scene.control.Alert(
                javafx.scene.control.Alert.AlertType.CONFIRMATION);
        confirmation.setTitle("Repair Vanta installation");
        confirmation.setHeaderText("Reinstall the latest Vanta release?");
        confirmation.setContentText(
                "Vanta will download the latest compatible application image, verify its SHA-256 checksum, "
                        + "and replace the current launcher using the external updater. Your instances, worlds, "
                        + "accounts and launcher settings are stored separately and will not be intentionally changed.");
        if (confirmation.showAndWait().orElse(javafx.scene.control.ButtonType.CANCEL)
                != javafx.scene.control.ButtonType.OK) {
            return;
        }

        notifications.showProgress("Repairing Vanta", "Checking the latest compatible release...");
        notifications.setProgress(-1.0);
        new UpdateChecker().check().thenAccept(updateInfo -> UiExecutor.shared().dispatchToUi(() -> {
            if (updateInfo.getDownloadUrl() == null
                    || (updateInfo.getSha256() == null && updateInfo.getChecksumUrl() == null)) {
                notifications.error("Application repair unavailable",
                        updateInfo.getReleaseNotes() == null || updateInfo.getReleaseNotes().isBlank()
                                ? "No compatible verified Vanta package is published."
                                : updateInfo.getReleaseNotes());
                return;
            }
            performUpdate(updateInfo);
        })).exceptionally(failure -> {
            UiExecutor.shared().dispatchToUi(() -> notifications.error(
                    "Application repair failed",
                    getUpdateErrorMessage(failure)));
            return null;
        });
    }

    private void showLegalGate() {
        dev.itsdropper.vanta.ui.views.LegalGateView gate = new dev.itsdropper.vanta.ui.views.LegalGateView(
                () -> root.getChildren().removeIf(
                        node -> node.getStyleClass().contains("onboarding-overlay")));
        StackPane overlay = new StackPane(gate);
        overlay.getStyleClass().add("onboarding-overlay");
        StackPane.setAlignment(gate, javafx.geometry.Pos.CENTER);
        root.getChildren().add(overlay);
        AnimationUtils.slideFadeIn(overlay, 18);
    }

    private void showOnboarding() {
        OnboardingView onboardingView =
                new OnboardingView(
                        accountService,
                        () -> root.getChildren().removeIf(
                                node -> node.getStyleClass().contains("onboarding-overlay")
                        ),
                        this::onboardingSetupFinished
                );

        // Covers the whole window apart from the title bar, so it can still be moved, minimised and closed.
        StackPane overlay = new StackPane(onboardingView);
        overlay.getStyleClass().add("onboarding-overlay");
        StackPane.setMargin(overlay, new Insets(TITLE_BAR_HEIGHT, 0, 0, 0));
        AnimationUtils.installInteractiveAnimations(onboardingView);
        root.getChildren().add(overlay);
        AnimationUtils.slideFadeIn(overlay, 18);
    }

    /**
     * Global navigation shortcuts are limited to Ctrl+number so ordinary
     * text-editing shortcuts remain untouched.
     */
    private void handleKeyboardShortcut(javafx.scene.input.KeyEvent event) {
        if (!event.isControlDown() || event.isAltDown() || event.isMetaDown()) {
            return;
        }

        if (event.getCode() == javafx.scene.input.KeyCode.K) {
            if (commandPalette.isShowing()) {
                commandPalette.hide();
            } else {
                commandPalette.setCommands(createCommands());
                commandPalette.show();
            }
            event.consume();
            return;
        }

        if (commandPalette.isShowing()) {
            return;
        }

        if (event.getCode() == javafx.scene.input.KeyCode.N) {
            showCreateInstanceView();
            event.consume();
            return;
        }

        int shortcutNumber = switch (event.getCode()) {
            case DIGIT1, NUMPAD1 -> 1;
            case DIGIT2, NUMPAD2 -> 2;
            case DIGIT3, NUMPAD3 -> 3;
            case DIGIT4, NUMPAD4 -> 4;
            case DIGIT5, NUMPAD5 -> 5;
            case DIGIT6, NUMPAD6 -> 6;
            case DIGIT7, NUMPAD7 -> 7;
            case DIGIT8, NUMPAD8 -> 8;
            case DIGIT9, NUMPAD9 -> 9;
            default -> 0;
        };
        Sidebar.Page page = Sidebar.Page.fromShortcutNumber(shortcutNumber);

        if (page != null) {
            showPage(page);
            event.consume();
        }
    }

    private void showPage(
            Sidebar.Page page
    ) {

        String telemetryEvent = switch (page) {
            case HOME -> "view_home_opened";
            case INSTANCES -> "view_instances_opened";
            case MODS -> "view_mods_opened";
            case SETTINGS -> "view_settings_opened";
            default -> null;
        };
        if (!screenshotMode && telemetryEvent != null) {
            TelemetryService.track(telemetryEvent);
        }

        sidebar.setSelectedPage(
                page
        );

        switch (page) {

            case HOME -> showAnimatedContent(homeView);
            case ACCOUNTS -> showAnimatedContent(accountsView);
            case SKIN -> showAnimatedContent(skinChangerView);
            case INSTANCES -> showAnimatedContent(instancesView);
            case MODS -> showAnimatedContent(globalModsView);
            case STATE -> showStatePage();
            case CRASH_LAB -> showAnimatedContent(crashLabView);
            case STATS -> showAnimatedContent(statisticsView);
            case LOGS -> showAnimatedContent(gameLogView);
            case SETTINGS -> showAnimatedContent(settingsView);
            case DOWNLOADS -> showAnimatedContent(downloadCenterView);
            case SERVERS -> showAnimatedContent(serverManagerView);
            case EXPERIMENTAL -> showAnimatedContent(experimentalView);
        }
    }

    private void showPageForCapture(Sidebar.Page page) {
        sidebar.setSelectedPage(page);
        switch (page) {
            case HOME -> viewHost.showForCapture(homeView);
            case ACCOUNTS -> viewHost.showForCapture(accountsView);
            case SKIN -> viewHost.showForCapture(skinChangerView);
            case INSTANCES -> viewHost.showForCapture(instancesView);
            case MODS -> viewHost.showForCapture(globalModsView);
            case STATE -> viewHost.showForCapture(stateCenterView);
            case CRASH_LAB -> viewHost.showForCapture(crashLabView);
            case STATS -> viewHost.showForCapture(statisticsView);
            case LOGS -> viewHost.showForCapture(gameLogView);
            case SETTINGS -> viewHost.showForCapture(settingsView);
            case DOWNLOADS -> viewHost.showForCapture(downloadCenterView);
            case SERVERS -> viewHost.showForCapture(serverManagerView);
            case EXPERIMENTAL -> viewHost.showForCapture(experimentalView);
        }
    }

    /** Backwards-compatible entry point for the original sidebar capture command. */
    public void captureSidebarScreenshots(Path outputDirectory, Consumer<Throwable> completion) {
        captureUiScreenshots(outputDirectory, completion);
    }

    public void captureUiScreenshots(Path outputDirectory, Consumer<Throwable> completion) {
        // Screenshots should show Mojang's artwork when it is reachable, and record why when it is not.
        java.util.concurrent.CompletableFuture
                .supplyAsync(() -> {
                    StringBuilder report = new StringBuilder();
                    try {
                        java.util.concurrent.atomic.AtomicInteger okCount = new java.util.concurrent.atomic.AtomicInteger();
                        java.util.List<String> urls = dev.itsdropper.vanta.launcher.mojang.ReleaseKeyArt.allUrls();
                        java.util.concurrent.CountDownLatch probed = new java.util.concurrent.CountDownLatch(urls.size());
                        java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder()
                                .followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
                                .connectTimeout(java.time.Duration.ofSeconds(6)).build();
                        java.util.concurrent.ConcurrentHashMap<String, String> results = new java.util.concurrent.ConcurrentHashMap<>();
                        for (String url : urls) {
                            client.sendAsync(java.net.http.HttpRequest.newBuilder(java.net.URI.create(url))
                                            .timeout(java.time.Duration.ofSeconds(12))
                                            .header("User-Agent", "VantaLauncher/1.0").GET().build(),
                                    java.net.http.HttpResponse.BodyHandlers.ofByteArray())
                                    .whenComplete((response, error) -> {
                                        if (error != null) {
                                            results.put(url, "failed: " + error);
                                        } else {
                                            results.put(url, "HTTP " + response.statusCode() + " "
                                                    + response.headers().firstValue("content-type").orElse("?")
                                                    + " " + response.body().length + " bytes");
                                        }
                                        probed.countDown();
                                    });
                        }
                        probed.await(15, java.util.concurrent.TimeUnit.SECONDS);
                        urls.forEach(url -> report.append(url).append(" -> ").append(results.getOrDefault(url, "timeout")).append('\n'));
                        java.util.concurrent.CountDownLatch loaded = new java.util.concurrent.CountDownLatch(3);
                        for (String version : new String[]{"1.21.11", "1.21.4", "26.2"}) {
                            String url = dev.itsdropper.vanta.launcher.mojang.ReleaseKeyArt.urlFor(version);
                            javafx.application.Platform.runLater(() ->
                                    dev.itsdropper.vanta.ui.components.RemoteImage.load(url, 960, 540, 0,
                                            dev.itsdropper.vanta.ui.components.RemoteImage.Shape.ROUNDED,
                                            image -> { okCount.incrementAndGet(); loaded.countDown(); }, loaded::countDown));
                        }
                        loaded.await(8, java.util.concurrent.TimeUnit.SECONDS);
                        report.append("RemoteImage loaded ").append(okCount.get()).append(" of 3\n");
                    } catch (Throwable failure) {
                        report.append("art preload failed: ").append(failure).append('\n');
                    }
                    try {
                        Files.createDirectories(outputDirectory);
                        Files.writeString(outputDirectory.resolve("mojang-art.txt"), report.toString());
                    } catch (java.io.IOException ignored) {
                        // Diagnostic only.
                    }
                    return null;
                })
                .orTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .whenComplete((ignored, failure) -> javafx.application.Platform.runLater(() -> runUiCapture(outputDirectory, completion)));
    }

    private void runUiCapture(Path outputDirectory, Consumer<Throwable> completion) {
        SidebarScreenshotCapture.capture(root, this::showPageForCapture, outputDirectory, failure -> {
            if (failure != null) {
                completion.accept(failure);
                return;
            }
            try {
                Path fixtureDirectory = Files.createTempDirectory("vanta-ui-capture-")
                        .resolve("instance");
                Files.createDirectories(fixtureDirectory);
                Instance previewInstance = new Instance(
                        "ci-preview",
                        "Vanta Preview",
                        "1.21.11",
                        "Fabric",
                        "0.18.2",
                        fixtureDirectory
                );
                InstancePreset previewPreset = InstancePresets.getBuiltInPresets().get(0);

                InstanceCreationProgressDialog[] progressDialogCapture = new InstanceCreationProgressDialog[1];
                List<SidebarScreenshotCapture.CaptureTarget> targets = List.of(
                        new SidebarScreenshotCapture.CaptureTarget(
                                "instance-mods", "Instance Mods",
                                () -> {
                                    sidebar.setSelectedPage(Sidebar.Page.INSTANCES);
                                    viewHost.showForCapture(new ModsView(
                                            previewInstance, () -> {}, () -> {}, () -> {}));
                                }),
                        new SidebarScreenshotCapture.CaptureTarget(
                                "instance-screenshots", "Instance Screenshots",
                                () -> {
                                    sidebar.setSelectedPage(Sidebar.Page.INSTANCES);
                                    viewHost.showForCapture(new ScreenshotsView(previewInstance, () -> {}));
                                }),
                        new SidebarScreenshotCapture.CaptureTarget(
                                "browse-mods", "Browse Mods",
                                () -> {
                                    sidebar.setSelectedPage(Sidebar.Page.INSTANCES);
                                    viewHost.showForCapture(new ContentBrowserView(
                                            previewInstance, ModrinthContentType.MOD, () -> {}, project -> {}));
                                }),
                        new SidebarScreenshotCapture.CaptureTarget(
                                "browse-resource-packs", "Browse Resource Packs",
                                () -> {
                                    sidebar.setSelectedPage(Sidebar.Page.INSTANCES);
                                    viewHost.showForCapture(new ContentBrowserView(
                                            previewInstance, ModrinthContentType.RESOURCE_PACK, () -> {}, project -> {}));
                                }),
                        new SidebarScreenshotCapture.CaptureTarget(
                                "content-details", "Content Details",
                                () -> {
                                    sidebar.setSelectedPage(Sidebar.Page.INSTANCES);
                                    viewHost.showForCapture(new ModDetailsView(
                                            previewInstance, "sodium", ModrinthContentType.MOD, () -> {}));
                                }),
                        new SidebarScreenshotCapture.CaptureTarget(
                                "create-instance-type", "Create Instance",
                                () -> {
                                    sidebar.setSelectedPage(Sidebar.Page.INSTANCES);
                                    viewHost.showForCapture(createInstanceTypeView);
                                }),
                        new SidebarScreenshotCapture.CaptureTarget(
                                "custom-instance", "Custom Instance Setup",
                                () -> {
                                    sidebar.setSelectedPage(Sidebar.Page.INSTANCES);
                                    viewHost.showForCapture(new CreateInstanceView(
                                            this::showCreateInstanceView, this::instanceCreated,
                                            this::showModrinthModpackView));
                                }),
                        new SidebarScreenshotCapture.CaptureTarget(
                                "import-instance", "Import Instance",
                                () -> {
                                    sidebar.setSelectedPage(Sidebar.Page.INSTANCES);
                                    viewHost.showForCapture(new ImportInstanceView(
                                            this::showCreateInstanceView, this::instanceCreated));
                                }),
                        new SidebarScreenshotCapture.CaptureTarget(
                                "instance-presets", "Instance Presets",
                                () -> {
                                    sidebar.setSelectedPage(Sidebar.Page.INSTANCES);
                                    viewHost.showForCapture(new InstancePresetView(
                                            this::showPresetConfigurationView, this::showCreateInstanceView));
                                }),
                        new SidebarScreenshotCapture.CaptureTarget(
                                "preset-configuration", "Preset Configuration",
                                () -> {
                                    sidebar.setSelectedPage(Sidebar.Page.INSTANCES);
                                    viewHost.showForCapture(new PresetConfigurationView(
                                            previewPreset, this::createPresetInstance,
                                            this::showPresetInstanceView, this::showModrinthModpackView));
                                }),
                        new SidebarScreenshotCapture.CaptureTarget(
                                "modpack-browser", "Modpack Browser",
                                () -> {
                                    sidebar.setSelectedPage(Sidebar.Page.INSTANCES);
                                    viewHost.showForCapture(new ModpackBrowserView(
                                            "1.21.11", this::showCreateInstanceView, this::instanceCreated));
                                }),
                        new SidebarScreenshotCapture.CaptureTarget(
                                "instance-settings", "Instance Settings",
                                () -> {
                                    sidebar.setSelectedPage(Sidebar.Page.INSTANCES);
                                    viewHost.showForCapture(new InstanceSettingsView(
                                            previewInstance, () -> {}, () -> {}));
                                }),
                        new SidebarScreenshotCapture.CaptureTarget(
                                "instance-repair", "Instance Repair",
                                () -> {
                                    sidebar.setSelectedPage(Sidebar.Page.INSTANCES);
                                    viewHost.showForCapture(new RepairView(
                                            previewInstance,
                                            "Repair Vanta Preview",
                                            "Review installation health and repair managed Minecraft files.",
                                            List.of(),
                                            () -> {},
                                            () -> {}
                                    ));
                                }),
                        new SidebarScreenshotCapture.CaptureTarget(
                                "crash-case-review", "Crash Case Review",
                                () -> {
                                    sidebar.setSelectedPage(Sidebar.Page.EXPERIMENTAL);
                                    viewHost.showForCapture(new CrashCaseReviewView(() -> {}));
                                }),
                        new SidebarScreenshotCapture.CaptureTarget(
                                "vanta-profiles", "Vanta Profiles",
                                () -> {
                                    sidebar.setSelectedPage(Sidebar.Page.INSTANCES);
                                    viewHost.showForCapture(new VantaProfilesView(
                                            () -> {},
                                            (manifest, name, version, bundles, mods) -> {}
                                    ));
                                }),
                        new SidebarScreenshotCapture.CaptureTarget(
                                "instance-creation-progress", "Instance Creation Progress",
                                () -> {
                                    if (progressDialogCapture[0] != null) {
                                        progressDialogCapture[0].closeForScreenshot();
                                    }
                                    progressDialogCapture[0] = new InstanceCreationProgressDialog(
                                            "Vanta Preview", "1.21.11", "Fabric", null, stage);
                                    progressDialogCapture[0].show();
                                    progressDialogCapture[0].update(new InstanceInstallationProgress.Update(
                                            InstanceInstallationProgress.Stage.INSTALLING_LOADER,
                                            "Downloading Fabric loader metadata and preparing its libraries."));
                                }),
                        new SidebarScreenshotCapture.CaptureTarget(
                                "onboarding-vanta-client", "Onboarding Vanta Client",
                                () -> {
                                    if (progressDialogCapture[0] != null) {
                                        progressDialogCapture[0].closeForScreenshot();
                                        progressDialogCapture[0] = null;
                                    }
                                    dev.itsdropper.vanta.ui.views.OnboardingView preview =
                                            dev.itsdropper.vanta.ui.views.OnboardingView.createClientStepScreenshotPreview();
                                    StackPane overlay = new StackPane(preview);
                                    overlay.getStyleClass().add("onboarding-overlay");
                                    StackPane.setMargin(overlay, new Insets(TITLE_BAR_HEIGHT, 0, 0, 0));
                                    root.getChildren().add(overlay);
                                })
                );

                SidebarScreenshotCapture.captureAdditional(
                        root,
                        targets,
                        outputDirectory.resolve("additional"),
                        captureFailure -> {
                            if (progressDialogCapture[0] != null) {
                                progressDialogCapture[0].closeForScreenshot();
                            }
                            root.getChildren().removeIf(node ->
                                    node.getStyleClass().contains("onboarding-overlay"));
                            completion.accept(captureFailure);
                        }
                );
            } catch (Throwable captureSetupFailure) {
                completion.accept(captureSetupFailure);
            }
        });
    }

    private void showStatePage() {
        viewHost.show(stateCenterView);
    }

    private void showAnimatedContent(Parent view) {
        viewHost.showAnimated(view);
    }

    // =============================================================
    // INSTALLED CONTENT
    // =============================================================

    private void useInstanceBackdrop(Instance instance) {
        String version = instance == null ? "" : instance.getMinecraftVersion();
        if (version == null || version.isBlank() || version.equals(backdropVersion)) {
            return;
        }
        backdropVersion = version;
        LauncherSettings.setBackdropVersion(version);
        versionArt.setVersion(version);
    }

    private void showInstanceMods(
            Instance instance
    ) {
        useInstanceBackdrop(instance);

        ModsView view =
                new ModsView(
                        instance,
                        () ->
                                showBrowseContent(
                                        instance,
                                        ModrinthContentType.MOD
                                ),
                        () ->
                                showInstanceSettings(
                                        instance
                                ),
                        () ->
                                showScreenshots(
                                        instance
                                )
                );

        view.setOnFindProblem(() -> showModBisect(instance));

        viewHost.show(
                view
        );
    }

    private void showModBisect(Instance instance) {
        viewHost.show(new dev.itsdropper.vanta.ui.views.ModBisectView(
                instance,
                () -> launchService.launch(instance),
                () -> launchService.isRunning(instance),
                () -> showInstanceMods(instance)));
    }

    // =============================================================
    // BROWSE CONTENT
    // =============================================================

    private void showBrowseContent(
            Instance instance,
            ModrinthContentType contentType
    ) {

        final ContentBrowserView[] viewHolder =
                new ContentBrowserView[1];

        viewHolder[0] =
                new ContentBrowserView(
                        instance,
                        contentType,
                        () ->
                                showInstanceMods(
                                        instance
                                ),
                        project ->
                                showContentDetails(
                                        instance,
                                        project,
                                        viewHolder[0].getContentType()
                                )
                );

        viewHost.show(
                viewHolder[0]
        );
    }

    // =============================================================
    // CONTENT DETAILS
    // =============================================================

    private void showContentDetails(
            Instance instance,
            ModrinthProject project,
            ModrinthContentType contentType
    ) {

        viewHost.show(
                new ModDetailsView(
                        instance,
                        project.getProjectId(),
                        contentType,
                        () ->
                                showBrowseContent(
                                        instance,
                                        contentType
                                )
                )
        );
    }

    // =============================================================
    // CREATE INSTANCE
    // =============================================================

    private void showCreateInstanceView() {

        viewHost.show(
                createInstanceTypeView
        );
    }

    private void showCustomCreateInstanceView() {

        CreateInstanceView createInstanceView =
                new CreateInstanceView(
                        this::showCreateInstanceView,
                        this::instanceCreated,
                        this::showModrinthModpackView
                );

        viewHost.show(
                createInstanceView
        );
    }

    private void showVantaProfilesView() {
        viewHost.show(new VantaProfilesView(
                this::showCreateInstanceView,
                this::createVantaProfileInstance
        ));
    }

    private void createVantaProfileInstance(
            VantaBundleManifest manifest,
            String name,
            String minecraftVersion,
            Set<String> selectedBundles,
            Set<String> selectedOptionalMods
    ) {
        final VantaBundleResolver.Resolution resolution;
        try {
            resolution = new VantaBundleResolver().resolve(
                    manifest, minecraftVersion, manifest.loader(),
                    selectedBundles, selectedOptionalMods);
        } catch (IOException invalidSelection) {
            notifications.error("Profile selection is invalid", invalidSelection.getMessage());
            return;
        }

        notifications.showProgress("Installing " + manifest.profileId(),
                "Preparing Minecraft " + minecraftVersion + "...");
        UiExecutor.shared().execute(() -> {
            Instance instance = null;
            try {
                notifications.updateProgress("Installing Minecraft " + minecraftVersion + "...");
                instance = switch (manifest.loader()) {
                    case "vanta-loader" -> InstanceInstaller.installVantaLoader(name, minecraftVersion);
                    case "fabric" -> InstanceInstaller.installFabric(name, minecraftVersion);
                    case "quilt" -> InstanceInstaller.installQuilt(name, minecraftVersion);
                    case "forge" -> InstanceInstaller.installForge(name, minecraftVersion);
                    case "neoforge" -> InstanceInstaller.installNeoForge(name, minecraftVersion);
                    case "ornithe" -> InstanceInstaller.installOrnithe(name, minecraftVersion);
                    case "legacy-fabric" -> InstanceInstaller.installLegacyFabric(name, minecraftVersion);
                    case "babric" -> InstanceInstaller.installBabric(name, minecraftVersion);
                    case "nilloader" -> InstanceInstaller.installNilLoader(name, minecraftVersion);
                    case "liteloader" -> InstanceInstaller.installLiteLoader(name, minecraftVersion);
                    case "modloader" -> InstanceInstaller.installModLoader(name, minecraftVersion);
                    case "rift" -> InstanceInstaller.installRift(name, minecraftVersion);
                    case "stein" -> InstanceInstaller.installSteinLoader(name, minecraftVersion);
                    default -> throw new IOException("This Vanta profile uses an unsupported loader: "
                            + manifest.loader());
                };

                ModrinthService modrinth = new ModrinthService();
                List<VantaBundleResolver.ResolvedMod> releaseMods = resolution.mods().stream()
                        .filter(mod -> mod.githubRelease() != null).toList();
                List<VantaBundleResolver.ResolvedMod> modrinthMods = resolution.mods().stream()
                        .filter(mod -> mod.githubRelease() == null).toList();
                List<ModrinthProject> roots = new ArrayList<>();
                for (VantaBundleResolver.ResolvedMod mod : modrinthMods) {
                    notifications.updateProgress("Resolving " + mod.projectId() + "...");
                    ModrinthProject project = modrinth.getProjectBySlug(mod.projectId());
                    if (project == null) {
                        throw new IOException("Modrinth project was not found: " + mod.projectId());
                    }
                    roots.add(project);
                }

                java.util.Map<String, String> pinnedVersions = new java.util.LinkedHashMap<>();
                for (VantaBundleResolver.ResolvedMod mod : modrinthMods) {
                    if (mod.versionId() != null) pinnedVersions.put(mod.projectId(), mod.versionId());
                }
                List<ModrinthService.ResolvedMod> graph = roots.isEmpty()
                        ? List.of()
                        : modrinth.resolveModGraph(instance, roots, pinnedVersions);

                if (!graph.isEmpty()) {
                    notifications.updateProgress("Installing profile mods and dependencies...");
                    modrinth.installResolvedGraph(instance, graph);
                }
                List<String> managedProjectIds = new ArrayList<>(graph.stream()
                        .map(ModrinthService.ResolvedMod::projectId).distinct().toList());
                for (VantaBundleResolver.ResolvedMod mod : releaseMods) {
                    notifications.updateProgress("Installing latest " + mod.projectId() + "...");
                    GitHubReleaseModInstaller.InstalledArtifact installed =
                            new GitHubReleaseModInstaller().installLatest(instance, mod.githubRelease(), minecraftVersion);
                    managedProjectIds.add(mod.projectId());
                    notifications.updateProgress("Installed " + installed.fileName());
                }
                List<String> managedProjects = managedProjectIds.stream().distinct().toList();
                new VantaBundleManifestSnapshotStore().save(instance, manifest);
                new VantaBundleStateStore().save(instance, new VantaBundleState(
                        VantaBundleState.SUPPORTED_SCHEMA_VERSION,
                        resolution.profileId(),
                        resolution.profileVersion(),
                        resolution.selectedBundleIds(),
                        selectedOptionalMods.stream().sorted().toList(),
                        managedProjects,
                        null
                ));

                UiExecutor.shared().dispatchToUi(() -> {
                    notifications.success("Vanta profile installed",
                            manifest.profileId() + " is ready with " + managedProjects.size()
                                    + " managed mods and dependencies.");
                    instanceCreated();
                });
            } catch (Throwable failure) {
                if (instance != null) {
                    try {
                        InstanceManager.deleteInstance(instance);
                    } catch (IOException cleanupFailure) {
                        failure.addSuppressed(cleanupFailure);
                    }
                }
                String message = failure.getMessage() == null
                        ? failure.getClass().getSimpleName() : failure.getMessage();
                UiExecutor.shared().dispatchToUi(() ->
                        notifications.error("Vanta profile installation failed", message));
            }
        });
    }

    // =============================================================
    // DRAG AND DROP
    // =============================================================

    private static boolean isModFile(java.io.File file) {
        return file.isFile() && file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".jar");
    }

    private static boolean isModpackFile(java.io.File file) {
        return file.isFile() && file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".mrpack");
    }

    private boolean onboardingVisible() {
        return root.getChildren().stream().anyMatch(node -> node.getStyleClass().contains("onboarding-overlay"));
    }

    /** Lets people drop mod .jar files or a .mrpack modpack anywhere on the window instead of hunting for Import. */
    private void installFileDrop() {
        root.setOnDragOver(event -> {
            if (!onboardingVisible() && event.getDragboard().hasFiles()
                    && event.getDragboard().getFiles().stream().anyMatch(f -> isModFile(f) || isModpackFile(f))) {
                event.acceptTransferModes(javafx.scene.input.TransferMode.COPY);
            }
            event.consume();
        });
        root.setOnDragDropped(event -> {
            boolean handled = false;
            if (!onboardingVisible() && event.getDragboard().hasFiles()) {
                handled = handleDroppedFiles(event.getDragboard().getFiles(), event.getScreenX(), event.getScreenY());
            }
            event.setDropCompleted(handled);
            event.consume();
        });
    }

    private boolean handleDroppedFiles(java.util.List<java.io.File> files, double screenX, double screenY) {
        java.io.File modpack = files.stream().filter(LauncherView::isModpackFile).findFirst().orElse(null);
        if (modpack != null) {
            ImportInstanceView importView = new ImportInstanceView(
                    this::showCreateInstanceView,
                    this::instanceCreated,
                    this::refreshAfterPrismMigration
            );
            viewHost.show(importView);
            importView.importDroppedModpack(modpack);
            return true;
        }
        java.util.List<java.io.File> mods = files.stream().filter(LauncherView::isModFile).toList();
        if (mods.isEmpty()) {
            notifications.error("Can't add that file", "Drop mod .jar files or a .mrpack modpack onto Vanta.");
            return false;
        }
        UiExecutor.shared().execute(() -> {
            java.util.List<Instance> instances = InstanceManager.discoverInstances();
            UiExecutor.shared().dispatchToUi(() -> {
                if (instances.isEmpty()) {
                    notifications.error("No instance to add to", "Create an instance first, then drop the mods again.");
                } else if (instances.size() == 1) {
                    addDroppedMods(instances.get(0), mods);
                } else {
                    javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
                    javafx.scene.control.MenuItem header = new javafx.scene.control.MenuItem(
                            "Add " + mods.size() + (mods.size() == 1 ? " mod" : " mods") + " to…");
                    header.setDisable(true);
                    menu.getItems().add(header);
                    instances.stream().limit(15).forEach(instance -> {
                        javafx.scene.control.MenuItem item = new javafx.scene.control.MenuItem(instance.getName());
                        item.setOnAction(action -> addDroppedMods(instance, mods));
                        menu.getItems().add(item);
                    });
                    menu.show(root, screenX, screenY);
                }
            });
        });
        return true;
    }

    private void addDroppedMods(Instance instance, java.util.List<java.io.File> mods) {
        notifications.showProgress("Adding mods", "Copying files into " + instance.getName() + "...");
        UiExecutor.shared().execute(() -> {
            int added = 0;
            int skipped = 0;
            String failure = null;
            try {
                java.nio.file.Path directory = instance.getDirectory().resolve("mods");
                java.nio.file.Files.createDirectories(directory);
                for (java.io.File mod : mods) {
                    java.nio.file.Path target = directory.resolve(mod.getName());
                    if (java.nio.file.Files.exists(target) || !looksLikeJar(mod.toPath())) {
                        skipped++;
                        continue;
                    }
                    java.nio.file.Files.copy(mod.toPath(), target);
                    added++;
                    int completed = added + skipped;
                    notifications.reportOperationProgress("Adding mods",
                            "Copied " + completed + " of " + mods.size() + " files into " + instance.getName() + "...");

                }
            } catch (java.io.IOException e) {
                failure = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            int addedCount = added;
            int skippedCount = skipped;
            String error = failure;
            UiExecutor.shared().dispatchToUi(() -> {
                if (error != null) {
                    notifications.failProgress("Couldn't add the mods", error);
                } else if (addedCount == 0) {
                    notifications.failProgress("Nothing added",
                            "Those files are already in " + instance.getName() + " or aren't valid mod .jar files.");
                } else {
                    notifications.finishProgress("Mods added",
                            "Copied " + addedCount + (addedCount == 1 ? " mod" : " mods")
                                    + " to " + instance.getName() + (skippedCount > 0
                                    ? ". " + skippedCount + " skipped." : "."));
                }
            });
        });
    }

    /** A jar is a zip archive, which always starts with "PK". */
    private static boolean looksLikeJar(java.nio.file.Path file) {
        try (java.io.InputStream in = java.nio.file.Files.newInputStream(file)) {
            return in.read() == 'P' && in.read() == 'K';
        } catch (java.io.IOException e) {
            return false;
        }
    }

    /** OneDrive syncing game files makes Minecraft slow and can corrupt worlds; say so once. */
    private void warnIfDataFolderInOneDrive() {
        if (LauncherSettings.isOneDriveWarningShown()) {
            return;
        }
        String path = dev.itsdropper.vanta.launcher.MinecraftLocator.getVantaDirectory().toString();
        if (!path.toLowerCase(java.util.Locale.ROOT).contains("onedrive")) {
            return;
        }
        LauncherSettings.setOneDriveWarningShown(true);
        notifications.error(
                "Vanta's folder is inside OneDrive",
                "OneDrive syncs every game file, which can slow Minecraft and conflict with your worlds. "
                        + "Consider excluding the Vanta folder from OneDrive sync."
        );
    }

    private void showImportInstanceView() {

        ImportInstanceView importInstanceView =
                new ImportInstanceView(
                        this::showCreateInstanceView,
                        this::instanceCreated,
                        this::refreshAfterPrismMigration
                );

        viewHost.show(
                importInstanceView
        );
    }

    private void refreshAfterPrismMigration(String summary) {
        instancesView.refresh();
        homeView.refreshRecentInstances();
        notifications.success("Prism migration finished", "Vanta refreshed its instance library. The import report remains visible here.");
    }

    private void showPresetInstanceView() {

        InstancePresetView presetView =
                new InstancePresetView(
                        this::showPresetConfigurationView,
                        this::showCreateInstanceView
                );

        viewHost.show(
                presetView
        );
    }

    private void showPresetConfigurationView(
            InstancePreset preset
    ) {

        PresetConfigurationView configurationView =
                new PresetConfigurationView(
                        preset,
                        this::createPresetInstance,
                        this::showPresetInstanceView,
                        this::showModrinthModpackView
                );

        viewHost.show(
                configurationView
        );
    }


    private void createPresetInstance(
            InstancePreset preset,
            String name,
            String minecraftVersion
    ) {

        notifications.showProgress(
                "Installing " + preset.getName(),
                "Preparing Minecraft "
                        + minecraftVersion
                        + "..."
        );

        UiExecutor.shared().execute(() -> {

                    try {

                        notifications.updateProgress(
                                "Installing Minecraft "
                                        + minecraftVersion
                                        + "..."
                        );

                        if ("fps-optimized".equalsIgnoreCase(
                                preset.getId()
                        )) {
                            dev.itsdropper.vanta.launcher.fps.FpsInstanceGenerator.Result result =
                                    dev.itsdropper.vanta.launcher.fps.FpsInstanceGenerator.generate(
                                            name,
                                            minecraftVersion
                                    );

                            String gpu =
                                    result.hardware().gpuName();

                            String nvidium =
                                    result.nvidiumInstalled()
                                            ? " NVIDIA optimization enabled."
                                            : "";

                            notifications.success(
                                    "FPS instance ready",
                                    preset.getName()
                                            + " ("
                                            + minecraftVersion
                                            + ") generated for "
                                            + gpu
                                            + "."
                                            + nvidium
                            );

                            UiExecutor.shared().dispatchToUi(
                                    this::instanceCreated
                            );
                            return;
                        }

                        Instance instance;

                        if ("Fabric".equalsIgnoreCase(
                                preset.getLoader()
                        )) {

                            instance =
                                    InstanceInstaller.installFabric(
                                            name,
                                            minecraftVersion
                                    );

                        } else {

                            instance =
                                    InstanceInstaller.installVanilla(
                                            name,
                                            minecraftVersion
                                    );
                        }

                        ModrinthService modrinthService =
                                new ModrinthService();

                        List<String> skippedMods =
                                new ArrayList<>();

                        List<String> skippedShaders =
                                new ArrayList<>();

                        // =====================================================
                        // INSTALL MODS
                        // =====================================================

                        if (preset.getMods() != null) {

                            for (String modSlug :
                                    preset.getMods()) {

                                notifications.updateProgress(
                                        "Installing "
                                                + modSlug
                                                + "..."
                                );

                                System.out.println(
                                        "Resolving preset mod: "
                                                + modSlug
                                );

                                try {

                                    ModrinthProject project =
                                            modrinthService.getProjectBySlug(
                                                    modSlug
                                            );

                                    if (project == null) {

                                        skippedMods.add(
                                                modSlug
                                        );

                                        System.out.println(
                                                "[Vanta] Skipping preset mod "
                                                        + modSlug
                                                        + ": project not found."
                                        );

                                        continue;
                                    }

                                    modrinthService.installMod(
                                            instance,
                                            project
                                    );

                                } catch (IOException
                                         | InterruptedException e) {

                                    String message =
                                            e.getMessage();

                                    if (message != null
                                            && message.contains(
                                            "No compatible version found"
                                    )) {

                                        skippedMods.add(
                                                modSlug
                                        );

                                        System.out.println(
                                                "[Vanta] Skipping preset mod "
                                                        + modSlug
                                                        + ": no compatible version found."
                                        );

                                        continue;
                                    }

                                    throw e;
                                }
                            }
                        }

                        // =====================================================
                        // INSTALL SHADERS
                        // =====================================================

                        if (preset.getShaders() != null) {

                            for (String shaderSlug :
                                    preset.getShaders()) {

                                notifications.updateProgress(
                                        "Installing shader "
                                                + shaderSlug
                                                + "..."
                                );

                                System.out.println(
                                        "Resolving preset shader: "
                                                + shaderSlug
                                );

                                try {

                                    ModrinthProject project =
                                            modrinthService.getProjectBySlug(
                                                    shaderSlug
                                            );

                                    if (project == null) {

                                        skippedShaders.add(
                                                shaderSlug
                                        );

                                        System.out.println(
                                                "[Vanta] Skipping preset shader "
                                                        + shaderSlug
                                                        + ": project not found."
                                        );

                                        continue;
                                    }

                                    modrinthService.installShader(
                                            instance,
                                            project
                                    );

                                } catch (IOException
                                         | InterruptedException e) {

                                    String message =
                                            e.getMessage();

                                    if (message != null
                                            && message.contains(
                                            "No compatible shader version found"
                                    )) {

                                        skippedShaders.add(
                                                shaderSlug
                                        );

                                        System.out.println(
                                                "[Vanta] Skipping preset shader "
                                                        + shaderSlug
                                                        + ": no compatible version found."
                                        );

                                        continue;
                                    }

                                    throw e;
                                }
                            }
                        }

                        // =====================================================
                        // RESULT
                        // =====================================================

                        List<String> skipped =
                                new ArrayList<>();

                        skipped.addAll(
                                skippedMods
                        );

                        skipped.addAll(
                                skippedShaders
                        );

                        if (skipped.isEmpty()) {

                            notifications.success(
                                    "Installation complete",
                                    preset.getName()
                                            + " ("
                                            + minecraftVersion
                                            + ") is ready to play."
                            );

                        } else {

                            String skippedText =
                                    String.join(
                                            ", ",
                                            skipped
                                    );

                            notifications.success(
                                    "Installation complete",
                                    preset.getName()
                                            + " ("
                                            + minecraftVersion
                                            + ") is ready. "
                                            + "Could not install: "
                                            + skippedText
                            );
                        }

                        UiExecutor.shared().dispatchToUi(
                                this::instanceCreated
                        );

                    } catch (Throwable ex) {

                        ex.printStackTrace();

                        notifications.error(
                                "Installation failed",
                                getErrorMessage(ex)
                        );

                        UiExecutor.shared().dispatchToUi(() ->
                                showPresetConfigurationView(
                                        preset
                                )
                        );
                    }

        });


    }



    private String getErrorMessage(
            Throwable throwable
    ) {

        Throwable current =
                throwable;

        while (current.getCause() != null) {

            current = current.getCause();
        }

        String message =
                current.getMessage();

        if (message == null
                || message.isBlank()) {

            return current
                    .getClass()
                    .getSimpleName();
        }

        return message;
    }

    // =============================================================
    // MODRINTH MODPACKS
    // =============================================================

    private void showModrinthModpackView() {

        ModpackBrowserView modpackBrowserView =
                new ModpackBrowserView(
                        "1.21.11",
                        this::showCreateInstanceView,
                        this::instanceCreated
                );

        viewHost.show(
                modpackBrowserView
        );
    }

    // =============================================================
    // INSTANCE
    // =============================================================

    private void instanceCreated() {

        notifications.success(
                "Instance created",
                "The new Minecraft instance is ready."
        );

        instancesView.refresh();
        homeView.refreshRecentInstances();

        viewHost.show(
                instancesView
        );
    }

    /** After first-run setup the person wants to play: land on Home, where Play is, not on the instance list. */
    private void onboardingSetupFinished() {
        instancesView.refresh();
        homeView.refreshRecentInstances();
        showPage(Sidebar.Page.HOME);
        notifications.success(
                "You're ready to play",
                "Press Play on the Home page to start Minecraft."
        );
    }

    private void launchFromHome(Instance instance) {
        if (instance == null) {
            return;
        }

        UiExecutor.shared().execute(() -> {
            try {
                launchService.launch(instance);
            } catch (Throwable ex) {
                ex.printStackTrace();

                UiExecutor.shared().dispatchToUi(() ->
                        notifications.error(
                                "Minecraft failed to launch",
                                ex.getMessage() != null
                                        ? ex.getMessage()
                                        : "Vanta could not start this instance."
                        )
                );
            }
        });

    }

    private void showInstances() {

        viewHost.show(
                instancesView
        );
    }

    // =============================================================
    // INSTANCE SETTINGS
    // =============================================================

    private void showInstanceSettings(
            Instance instance
    ) {
        useInstanceBackdrop(instance);

        InstanceSettingsView instanceSettingsView =
                new InstanceSettingsView(
                        instance,
                        () ->
                                showInstanceMods(
                                        instance
                                ),
                        () ->
                                showInstanceMods(
                                        instance
                                )
                );

        viewHost.show(
                instanceSettingsView
        );
    }

    private void showScreenshots(
            Instance instance
    ) {

        ScreenshotsView screenshotsView =
                new ScreenshotsView(
                        instance,
                        () ->
                                showInstanceMods(
                                        instance
                                )
                );

        viewHost.show(
                screenshotsView
        );
    }

    // =============================================================
    // ACCOUNT
    // =============================================================

    private void loadAccount() {

        UiExecutor.shared().execute(() -> {

                    try {

                        accountService.loadAccount();

                        UiExecutor.shared().dispatchToUi(() -> {

                            homeView.setAccount(
                                    accountService.getCurrentAccount()
                            );

                            accountsView.updateAccountDisplay();

                            onReady.run();
                        });

                    } catch (Throwable ex) {

                        ex.printStackTrace();

                        notifications.error(
                                "Account error",
                                getErrorMessage(ex)
                        );
                    }

        });


    }

    private void checkForUpdates() {
        // Only query releases when a matching native package target exists.
        if (!Platform.supportsDesktop()) {
            return;
        }

        UpdateChecker updateChecker =
                new UpdateChecker();

        updateChecker
                .check()
                .thenAccept(updateInfo -> {

                    if (!updateInfo.isUpdateAvailable()) {
                        return;
                    }

                    if (LauncherSettings.isAutoUpdateOnLaunchEnabled()) {
                        UiExecutor.shared().dispatchToUi(() ->
                                performUpdate(updateInfo)
                        );
                        return;
                    }

                    UiExecutor.shared().dispatchToUi(() ->
                            titleBar.showUpdate(
                                    updateInfo
                            )
                    );

                    titleBar.setUpdateAction(
                            this::performUpdate
                    );


                })
                .exceptionally(error -> {
                    // Most often the computer is offline. That is not worth a red notification on every
                    // start; the next launch checks again.
                    System.err.println("[Vanta Update] Update check failed: " + error);
                    return null;
                });
    }

    // =============================================================
    // UPDATE
    // =============================================================


    private void performUpdate(
            UpdateInfo updateInfo
    ) {
        if (!updateInProgress.compareAndSet(false, true)) {
            notifications.error(
                    "Update already running",
                    "Vanta is already downloading or installing an update."
            );
            return;
        }

        if (launchService.getRunningInstance() != null) {
            // Updating restarts Vanta, which would also close the running game and lose unsaved progress.
            updateInProgress.set(false);
            notifications.error(
                    "Close Minecraft first",
                    "Updating restarts Vanta and would close your game. Quit Minecraft, then press Update again."
            );
            return;
        }

        if (!Platform.supportsDesktop()) {
            updateInProgress.set(false);
            notifications.error(
                    "Automatic updates unavailable",
                    "No Vanta update package is published for this operating system or CPU architecture."
            );
            return;
        }

        notifications.showProgress(
                "Updating Vanta",
                "Preparing update..."
        );

        notifications.setProgress(0.0);

        UiExecutor.shared().execute(() -> {

                    try {

                        String version =
                                updateInfo
                                        .getLatestVersion()
                                        .replaceFirst(
                                                "^[vV]",
                                                ""
                                        );

                        UpdateDownloader downloader =
                                new UpdateDownloader();

                        notifications.updateProgress(
                                "Downloading Vanta "
                                        + version
                                        + "..."
                        );

                        Path updateZip =
                                downloader.downloadAndVerify(
                                        updateInfo,
                                        notifications::updateProgress,
                                        notifications::setProgress
                                );

                        notifications.updateProgress(
                                "Preparing Vanta "
                                        + version
                                        + "..."
                        );

                        notifications.setProgress(
                                -1.0
                        );

                        Path applicationDirectory =
                                ApplicationLocator
                                        .getApplicationDirectory();

                        notifications.updateProgress(
                                "Restarting Vanta..."
                        );

                        notifications.setProgress(
                                -1.0
                        );

                        UpdaterLauncher.start(
                                ProcessHandle
                                        .current()
                                        .pid(),
                                updateZip,
                                applicationDirectory
                        );

                        UpdaterLauncher.exitOriginalProcess();

                    } catch (InterruptedException e) {

                        Thread.currentThread()
                                .interrupt();

                        logUpdateError(e);

                        notifications.error(
                                "Update failed",
                                "The update was interrupted."
                        );

                    } catch (Exception e) {

                        logUpdateError(e);

                        notifications.error(
                                "Update failed",
                                getUpdateErrorMessage(e)
                        );
                    } finally {
                        updateInProgress.set(false);
                    }

        });


    }



    private String getUpdateErrorMessage(
            Throwable throwable
    ) {

        Throwable current =
                throwable;

        while (current.getCause() != null) {
            current = current.getCause();
        }

        String message =
                current.getMessage();

        if (message == null
                || message.isBlank()) {

            return "Vanta could not complete the update.";
        }

        return message;
    }

    private void logUpdateError(
            Throwable throwable
    ) {

        try {

            Path log =
                    Path.of(
                            System.getProperty(
                                    "java.io.tmpdir"
                            ),
                            "Vanta-update-error.log"
                    );

            Files.writeString(
                    log,
                    throwable.toString()
                            + System.lineSeparator(),
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING
            );

            try (var writer =
                         Files.newBufferedWriter(
                                 log,
                                 StandardOpenOption.APPEND
                         )) {

                throwable.printStackTrace(
                        new java.io.PrintWriter(
                                writer
                        )
                );
            }

        } catch (Exception ignored) {
        }
    }

    private void setAccentColor(String accent) {

        if (!ThemeManager.isValidAccent(accent)) {
            return;
        }

        ThemeManager.apply(
                root,
                accent
        );

        ThemeManager.apply(
                window,
                accent
        );
        backdrop.setAccent(accent);
        backdrop.setEnabled(
                LauncherSettings.isAmbientSceneEnabled(),
                LauncherSettings.isAnimationsEnabled() && !screenshotMode
        );        backdrop.setVisible(LauncherSettings.isAmbientSceneEnabled() && !screenshotMode);
    }

    // =============================================================
    // ROOT
    // =============================================================

    public Parent getRoot() {

        return root;
    }

    // =============================================================
    // GLOBAL MOD DETAILS
    // =============================================================

    private void showGlobalContentDetails(
            String projectId,
            ModrinthContentType contentType
    ) {

        viewHost.show(
                new ModDetailsView(
                        null,
                        projectId,
                        contentType,
                        () ->
                                viewHost.show(
                                        globalModsView
                                )
                )
        );
    }

    private void showCrashCaseReviewView() {
        viewHost.show(new CrashCaseReviewView(() -> showPage(Sidebar.Page.CRASH_LAB)));
    }

    private CrashCaseRepository.CrashCase findConfirmedCrashCase(String log) {
        try {
            return new CrashCaseRepository().findConfirmedCase(log);
        } catch (IOException failure) {
            System.err.println("[Vanta Crash Review] Could not match a confirmed case: "
                    + failure.getClass().getSimpleName());
            return null;
        }
    }

    private List<CrashCaseRepository.VerifiedFix> findLocalFixReferences(
            List<RepairView.RepairIssue> issues
    ) {
        try {
            CrashCaseRepository repository = new CrashCaseRepository();
            List<CrashCaseRepository.VerifiedFix> references = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (RepairView.RepairIssue issue : issues) {
                if (issue == null || issue.type() == null) continue;
                FailureCategory category = FailureCategory.fromRepairType(issue.type());
                if (category == FailureCategory.UNKNOWN) continue;
                for (CrashCaseRepository.VerifiedFix fix : repository.findVerifiedFixes(category, 3)) {
                    if (seen.add(fix.fingerprint())) references.add(fix);
                }
            }
            return references.stream().limit(6).toList();
        } catch (IOException failure) {
            System.err.println("[Vanta Crash Review] Could not load local verified fixes: " + failure.getMessage());
            return List.of();
        }
    }

    private void saveCrashCaseForReview(String log) {
        try {
            FailureCategory proposed = RepairDiagnosticEngine.diagnose(log).stream()
                    .map(dev.itsdropper.vanta.launcher.repair.RepairDiagnosis::category)
                    .filter(category -> category != FailureCategory.UNKNOWN)
                    .findFirst().orElse(null);
            new CrashCaseRepository().recordForReview(log, proposed);
            notifications.success(
                    "Crash report saved locally",
                    "A sanitized copy was saved on this device. Nothing was uploaded."
            );
            showCrashCaseReviewView();
        } catch (Exception failure) {
            notifications.error(
                    "Could not save crash report",
                    failure.getMessage() == null ? "The local crash case could not be saved." : failure.getMessage()
            );
        }
    }

    private void showRepairView(
            LaunchFailure failure
    ) {
        if (failure.isExternalCause()) {
            notifications.error(failure.title(), failure.description());
            showPage(Sidebar.Page.HOME);
            return;
        }

        Instance instance = launchService.getFailedInstance();

        if (instance == null) {
            notifications.error(
                    "Minecraft failed to launch",
                    "Vanta could not determine which instance failed."
            );
            return;
        }

        if (instance == null) {

            notifications.error(
                    "Minecraft failed to launch",
                    "Vanta could not determine which instance failed."
            );

            return;
        }

        List<RepairView.RepairIssue> issues =
                LaunchFailureParser.parse(
                        failure.details()
                );

        // Always give the user a repair path, even when no specialized
        // dependency signature matched. The fallback only repairs
        // Vanta-managed Minecraft files and preserves user content.
        if (issues.isEmpty()) {
            issues = new java.util.ArrayList<>();
            List<dev.itsdropper.vanta.launcher.repair.RepairDiagnosis> diagnoses =
                    dev.itsdropper.vanta.launcher.repair.RepairDiagnosticEngine.diagnose(
                            failure.details()
                    );
            for (dev.itsdropper.vanta.launcher.repair.RepairDiagnosis diagnosis : diagnoses) {
                String details = diagnosis.description()
                        + "\nEvidence: " + diagnosis.evidence()
                        + "\nRecommended steps: " + String.join("; ", diagnosis.suggestedActions());
                issues.add(new RepairView.RepairIssue(
                        diagnosis.category().name(),
                        diagnosis.title(),
                        details
                ));
            }
            if (issues.isEmpty()) {
                issues.add(new RepairView.RepairIssue(
                        "GENERAL DIAGNOSTIC",
                        failure.title(),
                        failure.description()
                ));
            }
        }

        // A manually confirmed match for this exact sanitized report is stronger
        // evidence than a generic classifier label. Feed its category into the
        // existing coordinator and expose its reviewed fix references in RepairView.
        CrashCaseRepository.CrashCase confirmedCase = findConfirmedCrashCase(failure.details());
        if (confirmedCase != null) {
            FailureCategory confirmedCategory = confirmedCase.confirmedCategory();
            boolean alreadyRepresented = issues.stream().anyMatch(issue -> issue != null
                    && FailureCategory.fromRepairType(issue.type()) == confirmedCategory);
            if (!alreadyRepresented) {
                issues.add(0, new RepairView.RepairIssue(
                        confirmedCategory.name(),
                        "Previously confirmed cause: " + confirmedCategory.name().replace('_', ' '),
                        "This exact sanitized crash fingerprint matches a manually confirmed case "
                                + "(" + confirmedCase.occurrences() + " observations). "
                                + "Its category is included in repair selection. Verified fix notes "
                                + "are shown below; free-text notes are not executed automatically."
                ));
            }
        }

        final List<RepairView.RepairIssue> repairIssues = List.copyOf(issues);

        boolean hasAutomaticRepair =
                repairIssues.stream()
                        .anyMatch(
                                RepairView.RepairIssue::canRepair
                        );

        if (LauncherSettings.isAutoRepairOnLaunchEnabled()
                && hasAutomaticRepair
                && beginAutomaticRepairAttempt(instance, failure)) {
            attemptAutomaticRepair(instance, repairIssues, failure);
            return;
        }

        // If no exact dependency/version action exists, let the existing repair
        // coordinator authorize a managed-file integrity rebuild for installation
        // damage or genuinely unclassified failures. Known external, graphics,
        // authentication and mod-runtime causes remain outside this repair path.
        if (LauncherSettings.isAutoRepairOnLaunchEnabled()
                && RepairCoordinator.shouldRepairManagedInstallation(repairIssues)
                && beginAutomaticRepairAttempt(instance, failure)) {
            attemptManagedInstallationRepair(instance, failure);
            return;
        }

// Show the actual launch error as a notification.
        notifications.error(
                failure.title(),
                failure.description()
        );

        final Instance repairInstance = instance;

        RepairView repairView =
                new RepairView(
                        repairInstance,
                        failure.title(),
                        failure.description(),
                        repairIssues,
                        () -> showPage(
                                Sidebar.Page.HOME
                        ),
                        () -> repairIssues(
                                repairInstance,
                                repairIssues
                        ),
                        () -> restoreRepairMetadata(repairInstance),
                        () -> saveCrashCaseForReview(failure.details()),
                        this::showCrashCaseReviewView,
                        findLocalFixReferences(repairIssues)
                );

        viewHost.show(
                repairView
        );
    }

    private boolean beginAutomaticRepairAttempt(Instance instance, LaunchFailure failure) {
        if (instance == null || instance.getId() == null || instance.getId().isBlank()
                || failure == null) return false;
        String evidence = failure.details() == null || failure.details().isBlank()
                ? failure.title() + "\n" + failure.description()
                : failure.details();
        String fingerprint = CrashCaseRepository.fingerprint(CrashCaseRepository.sanitize(evidence));
        String key = instance.getId() + ":" + fingerprint;
        int attempts = automaticRepairAttempts.getOrDefault(key, 0);
        if (attempts >= MAX_AUTOMATIC_REPAIR_ATTEMPTS) {
            System.out.println("[Vanta Repair] Automatic repair retry budget exhausted for " + fingerprint);
            return false;
        }
        automaticRepairAttempts.put(key, attempts + 1);
        return true;
    }

    private void attemptManagedInstallationRepair(Instance instance, LaunchFailure failure) {
        notifications.showProgress(
                "Repairing Minecraft",
                "Rebuilding Vanta-managed Minecraft files..."
        );
        UiExecutor.shared().execute(() -> {
            try {
                Instance repairedInstance =
                        dev.itsdropper.vanta.launcher.instance.InstanceRepairService.repair(instance);
                notifications.success(
                        "Repair complete",
                        "Vanta rebuilt the managed installation while preserving mods, configs and worlds."
                );
                launchAfterRepairAsync(repairedInstance);
            } catch (Throwable ex) {
                notifications.error("Automatic repair failed", getErrorMessage(ex));
                UiExecutor.shared().dispatchToUi(() -> showRepairView(failure));
            }
        });
    }

    private void attemptAutomaticRepair(
            Instance instance,
            List<RepairView.RepairIssue> issues,
            LaunchFailure failure
    ) {
        List<RepairView.RepairIssue> repairPlan =
                RepairCoordinator.planAutomaticRepairs(issues);
        if (repairPlan.isEmpty()) {
            UiExecutor.shared().dispatchToUi(() -> showRepairView(failure));
            return;
        }

        notifications.showProgress(
                "Repairing Minecraft",
                "Applying " + repairPlan.size() + " verified repair action"
                        + (repairPlan.size() == 1 ? "..." : "s...")
        );

        UiExecutor.shared().execute(() -> {
            try {
                Instance repairedInstance = instance;
                ModrinthService modrinthService = new ModrinthService();

                for (RepairView.RepairIssue issue : repairPlan) {
                    if (issue.canRepairMinecraftVersion()) {
                        String targetVersion = issue.repairMinecraftVersion();
                        if (!targetVersion.equalsIgnoreCase(repairedInstance.getMinecraftVersion())) {
                            System.out.println("[Vanta Repair] Updating Minecraft to " + targetVersion);
                            repairedInstance = InstanceInstaller.updateMinecraftVersion(
                                    repairedInstance, targetVersion);
                        }

                        // Reconcile on every attempt, including a retry after a
                        // previous version update partially reconciled the tracked
                        // mods. The operation is idempotent and leaves untracked JARs
                        // and previously disabled projects alone.
                        ModrinthService.ModReconciliationResult reconciliation =
                                modrinthService.reconcileManagedModsForCurrentVersion(
                                        repairedInstance,
                                        progress -> System.out.println("[Vanta Repair] " + progress)
                                );
                        if (!reconciliation.failures().isEmpty()) {
                            throw new IOException(
                                    "Some Vanta-managed mods could not be reconciled for Minecraft "
                                            + targetVersion + ": " + String.join(", ", reconciliation.failures())
                            );
                        }
                        System.out.println("[Vanta Repair] Managed mods updated: "
                                + reconciliation.updated() + ", disabled: " + reconciliation.disabled());
                        continue;
                    }

                    String projectSlug = issue.repairProjectId();
                    if (projectSlug == null || projectSlug.isBlank()) {
                        throw new IOException("An automatic repair action did not contain a Modrinth project.");
                    }

                    System.out.println("[Vanta Repair] Resolving Modrinth project " + projectSlug
                            + " with required versions " + issue.repairVersions());
                    ModrinthProject project = modrinthService.getProjectBySlug(projectSlug);
                    if (project == null || project.getProjectId() == null
                            || project.getProjectId().isBlank()) {
                        throw new IOException("Could not resolve Modrinth project: " + projectSlug);
                    }

                    modrinthService.repairModDependency(
                            repairedInstance,
                            project.getProjectId(),
                            issue.repairVersions()
                    );
                    System.out.println("[Vanta Repair] Repaired Modrinth project " + projectSlug);
                }

                notifications.success(
                        "Repair complete",
                        "Vanta applied all identified repairs and is checking the instance again."
                );
                launchAfterRepairAsync(repairedInstance);
            } catch (Exception ex) {
                if (ex instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                ex.printStackTrace();
                notifications.error("Automatic repair could not finish", getErrorMessage(ex));
                UiExecutor.shared().dispatchToUi(() -> showRepairView(failure));
            }
        });
    }


    /**
     * Launch after a repair without performing installation, network, or process
     * preparation work on the JavaFX application thread.
     */
    private void launchAfterRepairAsync(Instance instance) {
        UiExecutor.shared().execute(() -> {
            try {
                launchService.launch(instance);
            } catch (Exception ex) {
                ex.printStackTrace();
                UiExecutor.shared().dispatchToUi(() ->
                        notifications.error(
                                "Minecraft still failed",
                                getErrorMessage(ex)
                        )
                );
            }
        });
    }

    private void restoreRepairMetadata(Instance instance) {
        try {
            boolean restored = dev.itsdropper.vanta.launcher.repair.RepairBackupService
                    .restoreLatest(instance.getDirectory());
            if (restored) {
                notifications.success(
                        "Metadata restored",
                        "The most recent Vanta repair metadata snapshot was restored. Mods, configs and worlds were not changed."
                );
            } else {
                notifications.error("No backup found", "Vanta could not find a metadata backup to restore.");
            }
        } catch (Exception ex) {
            notifications.error("Restore failed", getErrorMessage(ex));
        }
    }

    private void repairIssues(
            Instance instance,
            List<RepairView.RepairIssue> issues
    ) {

        notifications.showProgress(
                "Repairing instance",
                "Resolving dependencies..."
        );

        UiExecutor.shared().execute(() -> {

                    try {

                        ModrinthService modrinthService =
                                new ModrinthService();



                        for (RepairView.RepairIssue issue :
                                issues) {

                            if (!issue.canRepair()) {
                                continue;
                            }

                            notifications.updateProgress(
                                    "Installing "
                                            + issue.repairProjectId()
                                            + " "
                                            + String.join(
                                            " or ",
                                            issue.repairVersions()
                                    )
                                            + "..."
                            );

                            ModrinthProject project =
                                    modrinthService.getProjectBySlug(
                                            issue.repairProjectId()
                                    );

                            modrinthService.repairModDependency(
                                    instance,
                                    project.getProjectId(),
                                    issue.repairVersions()
                            );

                        }

                        // This callback is reached only after the user presses Repair.
                        // Rebuild the complete Vanta-managed installation even if one or
                        // more Modrinth dependencies were repaired above.
                        notifications.updateProgress(
                                "Rebuilding Minecraft metadata, client, libraries, natives, assets and loader..."
                        );
                        dev.itsdropper.vanta.launcher.instance.InstanceRepairService.repair(instance);


                        notifications.success(
                                "Repair complete",
                                "The instance installation and its managed dependencies were rebuilt. User mods, configs and worlds were preserved."
                        );

                        UiExecutor.shared().dispatchToUi(() ->
                                showPage(
                                        Sidebar.Page.HOME
                                )
                        );

                    } catch (Throwable ex) {

                        ex.printStackTrace();

                        notifications.error(
                                "Repair failed",
                                getErrorMessage(ex)
                        );
                    }

        });


    }
}

