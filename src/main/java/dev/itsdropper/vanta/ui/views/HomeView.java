package dev.itsdropper.vanta.ui.views;

import dev.itsdropper.vanta.ui.async.UiExecutor;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.shape.Rectangle;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyEvent;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.Stop;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import dev.itsdropper.vanta.launcher.account.Account;
import dev.itsdropper.vanta.launcher.instance.InstanceManager;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.model.ServerHistoryEntry;
import dev.itsdropper.vanta.launcher.service.AccountService;
import dev.itsdropper.vanta.launcher.service.InstanceUsageManager;
import dev.itsdropper.vanta.launcher.service.LaunchFailure;
import dev.itsdropper.vanta.launcher.service.MultiLaunchService;
import dev.itsdropper.vanta.launcher.service.ServerHistoryManager;
import dev.itsdropper.vanta.launcher.service.ServerTarget;
import dev.itsdropper.vanta.launcher.service.LaunchService;
import dev.itsdropper.vanta.ui.AnimationUtils;
import dev.itsdropper.vanta.ui.Localization;
import dev.itsdropper.vanta.ui.components.IconView;
import dev.itsdropper.vanta.ui.kit.ActionTile;
import dev.itsdropper.vanta.ui.kit.Badge;
import dev.itsdropper.vanta.ui.kit.Callout;
import dev.itsdropper.vanta.ui.kit.CoverArt;
import dev.itsdropper.vanta.ui.kit.IconButton;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Home: the selected instance's release art fills the right side, its name and Play sit bottom left,
 * and every instance is a slot in a nine-slot hotbar (keys 1-9, mouse wheel, Enter).
 */
public class HomeView extends StackPane implements dev.itsdropper.vanta.ui.LauncherViewLifecycle {

    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("MMM d");

    private final AccountService accountService;
    private final MultiLaunchService launchService;
    private final Consumer<LaunchFailure> onLaunchFailure;
    private final Consumer<Instance> onLaunchInstance;
    private final Runnable onCreateInstance;
    private final Runnable onViewAllInstances;

    private final StackPane featuredContainer = new StackPane();
    private Consumer<String> onFeaturedVersion;
    private VBox recentServersList;
    private VBox serversColumn;
    private Label recentServersStatus;
    private final Label accountLabel;
    private final Label launchStatusLabel;
    private HBox hotbar;
    private String featuredId;
    private final java.util.Map<String, Node> slots = new java.util.LinkedHashMap<>();
    private List<Instance> hotbarInstances = List.of();
    private final javafx.event.EventHandler<KeyEvent> hotbarKeys = this::onHotbarKey;
    private javafx.scene.Scene keyScene;
    private Instance featuredInstance;
    private Button featuredPlayButton;
    private Label recentStatus;
    private final java.util.Map<String, Label> playtimeLabels =
            new java.util.HashMap<>();
    private final java.util.Map<String, Instance> displayedInstances =
            new java.util.HashMap<>();
    private final Timeline playtimeTimer;
    private final AccountService.AccountListener accountListener = this::onAccountChanged;
    private final Consumer<LaunchService.LaunchState> launchStateListener =
            this::onLaunchStateChanged;
    private final Runnable serverHistoryListener =
            () -> UiExecutor.shared().dispatchToUi(this::refreshRecentServers);
    private boolean listenersRegistered;
    private final AtomicLong instanceRefreshSequence = new AtomicLong();
    private final AtomicLong serverRefreshSequence = new AtomicLong();

    public HomeView(
            AccountService accountService,
            MultiLaunchService launchService,
            Consumer<LaunchFailure> onLaunchFailure,
            Consumer<Instance> onLaunchInstance,
            Runnable onCreateInstance
    ) {
        this(accountService, launchService, onLaunchFailure, onLaunchInstance, onCreateInstance, null);
    }

    public HomeView(
            AccountService accountService,
            MultiLaunchService launchService,
            Consumer<LaunchFailure> onLaunchFailure,
            Consumer<Instance> onLaunchInstance,
            Runnable onCreateInstance,
            Runnable onViewAllInstances
    ) {
        this.accountService = accountService;
        this.launchService = launchService;
        this.onLaunchFailure = onLaunchFailure;
        this.onLaunchInstance = onLaunchInstance;
        this.onCreateInstance = onCreateInstance;
        this.onViewAllInstances = onViewAllInstances;

        getStyleClass().addAll("page", "home-page");

        Label title = new Label(Localization.text("home.title"));
        title.getStyleClass().add("page-header-title");

        accountLabel = new Label(Localization.text("home.accountChecking"));
        accountLabel.getStyleClass().add("page-header-subtitle");

        launchStatusLabel = Badge.status(Localization.text("home.readyToPlay"), Badge.Tone.SUCCESS);
        launchStatusLabel.getStyleClass().add("home-status");
        launchStatusLabel.setAccessibleText(Localization.text("home.launchStatusReady"));

        featuredContainer.getStyleClass().add("home-stage");
        Label loading = new Label(Localization.text("home.libraryLoading"));
        loading.getStyleClass().add("home-muted");
        featuredContainer.getChildren().setAll(loading);
        featuredContainer.setMinHeight(330);
        VBox.setVgrow(featuredContainer, Priority.ALWAYS);

        VBox contentBox = new VBox(16, featuredContainer, createHotbar());
        contentBox.setFillWidth(true);
        contentBox.paddingProperty().bind(
                Bindings.createObjectBinding(() -> {
                    double gutter = dev.itsdropper.vanta.ui.ResponsiveLayout.gutter(getWidth());
                    return new Insets(8, gutter, 20, gutter);
                }, widthProperty())
        );
        contentBox.setMaxWidth(Double.MAX_VALUE);

        VBox servers = createServersColumn();
        servers.setMaxSize(300, Region.USE_PREF_SIZE);
        StackPane.setAlignment(servers, Pos.TOP_RIGHT);
        StackPane.setMargin(servers, new Insets(16, 32, 0, 0));

        ScrollPane homeScroll = new ScrollPane(contentBox);
        homeScroll.setFitToWidth(true);
        homeScroll.setFitToHeight(true);
        homeScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        homeScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        homeScroll.setPannable(false);
        homeScroll.getStyleClass().add("home-content-scroll");

        // The server list floats over the art, so it only shows where there is room beside the name.
        StackPane serversHolder = new StackPane(servers);
        serversHolder.setPickOnBounds(false);
        widthProperty().addListener((o, a, width) -> serversHolder.setVisible(width.doubleValue() >= 1100));

        getChildren().addAll(homeScroll, serversHolder);

        playtimeTimer = new Timeline(
                new KeyFrame(Duration.seconds(1), event -> updatePlaytimeLabels())
        );
        playtimeTimer.setCycleCount(Timeline.INDEFINITE);
        sceneProperty().addListener((observable, previousScene, nextScene) -> {
            if (nextScene == null) {
                playtimeTimer.stop();
            } else if (isVisible() && playtimeTimer.getStatus() != javafx.animation.Animation.Status.RUNNING) {
                playtimeTimer.play();
            }
        });
    }

    /** Called with the Minecraft version of the featured instance so the window backdrop can follow it. */
    public void setOnFeaturedVersion(Consumer<String> listener) {
        this.onFeaturedVersion = listener;
    }

    // ------------------------------------------------------------ sections

    private VBox createHotbar() {
        hotbar = new HBox(6);
        hotbar.setAlignment(Pos.CENTER);
        hotbar.setMaxWidth(Region.USE_PREF_SIZE);
        hotbar.getStyleClass().add("home-hotbar");
        hotbar.setOnScroll(event -> {
            double delta = event.getDeltaY() != 0 ? event.getDeltaY() : event.getDeltaX();
            if (delta != 0) {
                stepSelection(delta < 0 ? 1 : -1);
                event.consume();
            }
        });

        recentStatus = new Label(Localization.text("home.instancesLoading"));
        recentStatus.getStyleClass().add("home-muted");
        recentStatus.setWrapText(true);

        VBox section = new VBox(8, recentStatus, hotbar);
        section.setAlignment(Pos.CENTER);
        section.setFillWidth(false);
        return section;
    }

    private VBox createServersColumn() {
        recentServersList = new VBox(2);
        recentServersList.setFillWidth(true);
        recentServersList.getStyleClass().add("home-list");

        recentServersStatus = new Label(Localization.text("home.noServerHistory"));
        recentServersStatus.getStyleClass().add("home-muted");
        recentServersStatus.setWrapText(true);

        Label heading = new Label(Localization.text("home.serversTitle"));
        heading.getStyleClass().add("home-servers-title");

        VBox column = new VBox(4, heading, recentServersList, recentServersStatus);
        column.getStyleClass().add("home-servers");
        column.setFillWidth(true);
        column.setVisible(false);
        column.setManaged(false);
        serversColumn = column;
        return column;
    }

    /** Number keys pick a slot and Enter plays it, as in the game. */
    private void onHotbarKey(KeyEvent event) {
        if (!isShownOnScreen() || event.isShortcutDown() || event.isAltDown()
                || event.getTarget() instanceof TextInputControl) {
            return;
        }
        int digit = event.getCode().ordinal() - KeyCode.DIGIT1.ordinal();
        if (digit >= 0 && digit < hotbarInstances.size()) {
            selectFeatured(hotbarInstances.get(digit));
            event.consume();
        } else if (event.getCode() == KeyCode.ENTER && featuredInstance != null
                && !(event.getTarget() instanceof ButtonBase)
                && !(event.getTarget() instanceof StackPane pane && pane.getStyleClass().contains("home-slot"))) {
            launchOrCloseInstance(featuredInstance);
            event.consume();
        }
    }

    private boolean isShownOnScreen() {
        for (Node node = this; node != null; node = node.getParent()) {
            if (!node.isVisible()) return false;
        }
        return getScene() != null;
    }

    private void stepSelection(int by) {
        if (hotbarInstances.isEmpty()) return;
        int index = 0;
        for (int i = 0; i < hotbarInstances.size(); i++) {
            if (hotbarInstances.get(i).getId().equals(featuredId)) index = i;
        }
        selectFeatured(hotbarInstances.get(Math.floorMod(index + by, hotbarInstances.size())));
    }

    private void fillHotbar(List<Instance> instances) {
        hotbar.getChildren().clear();
        slots.clear();
        hotbarInstances = List.copyOf(instances);
        for (int i = 0; i < instances.size(); i++) {
            StackPane slot = createSlot(instances.get(i), i + 1);
            slots.put(instances.get(i).getId(), slot);
            hotbar.getChildren().add(slot);
        }
        hotbar.getChildren().add(createNewSlot());
        Button viewAll = new Button("All instances");
        viewAll.getStyleClass().add("home-hotbar-all");
        viewAll.setAccessibleText("View all Minecraft instances");
        viewAll.setOnAction(event -> {
            if (onViewAllInstances != null) onViewAllInstances.run();
        });
        HBox.setMargin(viewAll, new Insets(0, 0, 0, 8));
        hotbar.getChildren().add(viewAll);
    }

    /** Fills the dashboard with stable explanatory content for CI screenshots. */
    public void prepareScreenshotPreview() {
        accountLabel.setText(Localization.text("home.accountFallback"));
        setLaunchBadge(Localization.text("home.preview"), Badge.Tone.NEUTRAL);
        hotbar.getChildren().clear();
        recentStatus.setManaged(true);
        recentStatus.setVisible(true);
        recentStatus.setText(Localization.text("home.previewRecentInstances"));
        recentServersList.getChildren().clear();
        recentServersStatus.setText(Localization.text("home.previewRecentServers"));

        // Sample library so the screenshot shows the populated layout. Nothing is written or launched.
        try {
            List<Instance> samples = List.of(
                    new Instance("preview-vanta", "Vanta Client", "1.21.11", "fabric", "0.18.1",
                            java.nio.file.Path.of("preview", "vanta-client")),
                    new Instance("preview-survival", "Survival", "1.21.4", "fabric", "0.16.9",
                            java.nio.file.Path.of("preview", "survival")),
                    new Instance("preview-pvp", "PvP", "1.8.9", "forge", "11.15.1",
                            java.nio.file.Path.of("preview", "pvp")));
            fillHotbar(samples);
            recentStatus.setText("");
            recentStatus.setVisible(false);
            recentStatus.setManaged(false);
            selectFeatured(samples.get(0));
        } catch (RuntimeException ex) {
            featuredContainer.getChildren().setAll(createFirstInstanceCard());
        }
    }

    public void onShown() {
        if (!listenersRegistered) {
            accountService.addListener(accountListener);
            launchService.addStateListener(launchStateListener);
            ServerHistoryManager.addListener(serverHistoryListener);
            listenersRegistered = true;
        }
        if (keyScene == null && getScene() != null) {
            keyScene = getScene();
            keyScene.addEventHandler(KeyEvent.KEY_PRESSED, hotbarKeys);
        }

        if (playtimeTimer.getStatus() != javafx.animation.Animation.Status.RUNNING) {
            playtimeTimer.play();
        }

        refreshAccount();
        updateLaunchStatus(launchService.getState());
        refreshRecentInstances();
        refreshRecentServers();
    }

    @Override
    public void onHidden() {
        if (listenersRegistered) {
            accountService.removeListener(accountListener);
            launchService.removeStateListener(launchStateListener);
            ServerHistoryManager.removeListener(serverHistoryListener);
            listenersRegistered = false;
        }

        if (keyScene != null) {
            keyScene.removeEventHandler(KeyEvent.KEY_PRESSED, hotbarKeys);
            keyScene = null;
        }
        playtimeTimer.stop();
        instanceRefreshSequence.incrementAndGet();
        serverRefreshSequence.incrementAndGet();
    }

    // ------------------------------------------------------------ instances

    public void refreshRecentInstances() {
        long request = instanceRefreshSequence.incrementAndGet();
        UiExecutor.shared().execute(() -> {
            try {
                List<Instance> instances =
                        InstanceUsageManager.sortByLastPlayed(
                                InstanceManager.discoverInstances()
                        );

                UiExecutor.shared().dispatchToUi(() -> {
                    if (request != instanceRefreshSequence.get()) return;
                    renderRecentInstances(instances);
                });

            } catch (Throwable ex) {
                ex.printStackTrace();
                UiExecutor.shared().dispatchToUi(() -> {
                    if (request != instanceRefreshSequence.get()) return;
                    hotbar.getChildren().clear();
                    hotbarInstances = List.of();
                    recentStatus.setManaged(true);
                    recentStatus.setVisible(true);
                    recentStatus.setText(Localization.text("home.recentLoadFailed"));
                    featuredContainer.getChildren().setAll(createInstanceLoadErrorCard());
                });
            }
        });
    }

    private void renderRecentInstances(List<Instance> instances) {
        recentStatus.setManaged(true);
        recentStatus.setVisible(true);
        featuredContainer.getChildren().clear();
        playtimeLabels.clear();
        displayedInstances.clear();
        String keep = featuredId;
        featuredInstance = null;
        featuredPlayButton = null;

        // Eight slots for instances; the ninth creates one.
        List<Instance> slotted = instances.stream().limit(8).toList();
        if (slotted.isEmpty()) {
            hotbar.getChildren().clear();
            hotbarInstances = List.of();
            recentStatus.setText(Localization.text("home.noAdditionalInstances"));
            featuredContainer.getChildren().setAll(createFirstInstanceCard());
            return;
        }

        fillHotbar(slotted);
        selectFeatured(slotted.stream()
                .filter(instance -> instance.getId().equals(keep) && launchService.isRunning(instance))
                .findFirst()
                .orElse(slotted.get(0)));

        recentStatus.setText("");
        recentStatus.setVisible(false);
        recentStatus.setManaged(false);
    }

    private void updatePlaytimeLabels() {
        for (java.util.Map.Entry<String, Label> entry : playtimeLabels.entrySet()) {
            Instance instance = displayedInstances.get(entry.getKey());
            if (instance == null) {
                continue;
            }
            entry.getValue().setText(playtimeText(instance));
        }
    }

    private String playtimeText(Instance instance) {
        return InstanceUsageManager.formatPlaytime(
                InstanceUsageManager.getPlaytimeSeconds(instance)
                        + launchService.getSessionPlaytimeSeconds(instance));
    }

    private String lastPlayedText(Instance instance) {
        long millis = InstanceUsageManager.getLastPlayed(instance);
        if (millis <= 0) {
            return Localization.text("home.neverPlayed");
        }
        LocalDate day = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate();
        LocalDate today = LocalDate.now();
        if (day.equals(today)) {
            return Localization.text("home.today");
        }
        if (day.equals(today.minusDays(1))) {
            return Localization.text("home.yesterday");
        }
        return SHORT_DATE.format(day);
    }

    // ------------------------------------------------------------ hero

    /** Release art on the right, feathered into the window backdrop; copy bottom left. */
    private StackPane heroShell(CoverArt art, VBox copy, String minecraftVersion) {
        StackPane picture = new StackPane(art);
        if (minecraftVersion != null && !minecraftVersion.isBlank()) {
            picture.getChildren().add(dev.itsdropper.vanta.ui.kit.ArtPane.exact(minecraftVersion));
        }
        picture.setMouseTransparent(true);
        picture.setMinSize(0, 0);

        StackPane stage = new StackPane();
        // The art is a 540px square from Mojang, so it is never stretched far past that.
        javafx.beans.binding.DoubleBinding edge = Bindings.createDoubleBinding(
                () -> Math.max(0, Math.min(680, Math.min(stage.getHeight(), stage.getWidth() * 0.62))),
                stage.widthProperty(), stage.heightProperty());
        picture.prefWidthProperty().bind(edge);
        picture.prefHeightProperty().bind(edge);
        picture.maxWidthProperty().bind(edge);
        picture.maxHeightProperty().bind(edge);
        // Every edge fades out: sideways on the art, top and bottom on its frame.
        picture.setClip(fade(edge, true, new Stop(0.0, Color.TRANSPARENT), new Stop(0.42, Color.BLACK),
                new Stop(0.82, Color.BLACK), new Stop(1.0, Color.TRANSPARENT)));
        StackPane frame = new StackPane(picture);
        frame.setMouseTransparent(true);
        frame.setManaged(false);
        frame.setClip(fade(edge, false, new Stop(0.0, Color.TRANSPARENT), new Stop(0.16, Color.BLACK),
                new Stop(0.68, Color.BLACK), new Stop(1.0, Color.TRANSPARENT)));
        Runnable place = () -> frame.resizeRelocate(stage.getWidth() - edge.get(),
                (stage.getHeight() - edge.get()) / 2, edge.get(), edge.get());
        stage.widthProperty().addListener((o, a, b) -> place.run());
        stage.heightProperty().addListener((o, a, b) -> place.run());

        stage.getChildren().addAll(frame, copy, launchStatusLabel);
        stage.setMinSize(0, 330);
        copy.setMaxWidth(640);
        copy.setMaxHeight(Region.USE_PREF_SIZE);
        StackPane.setAlignment(copy, Pos.BOTTOM_LEFT);
        StackPane.setAlignment(launchStatusLabel, Pos.TOP_LEFT);
        return stage;
    }

    private static Rectangle fade(javafx.beans.binding.DoubleBinding edge, boolean sideways, Stop... stops) {
        Rectangle mask = new Rectangle();
        mask.widthProperty().bind(edge);
        mask.heightProperty().bind(edge);
        mask.setFill(new javafx.scene.paint.LinearGradient(0, 0, sideways ? 1 : 0, sideways ? 0 : 1,
                true, CycleMethod.NO_CYCLE, stops));
        return mask;
    }

    private void selectFeatured(Instance instance) {
        featuredId = instance.getId();
        featuredInstance = instance;
        if (onFeaturedVersion != null) {
            onFeaturedVersion.accept(instance.getMinecraftVersion());
        }
        featuredPlayButton = null;
        playtimeLabels.clear();
        displayedInstances.clear();
        featuredContainer.getChildren().setAll(createFeaturedInstanceCard(instance));
        updateLaunchControls();
        updateLaunchStatus(launchService.getState());
        slots.forEach((id, slot) -> {
            slot.getStyleClass().remove("home-slot-selected");
            if (id.equals(featuredId)) {
                slot.getStyleClass().add("home-slot-selected");
            }
        });
    }

    private StackPane createNewSlot() {
        Label plus = new Label("+");
        plus.getStyleClass().add("home-slot-plus");
        StackPane slot = slotShell(plus, Localization.text("home.createInstanceAccessible"));
        slot.getStyleClass().add("home-slot-new");
        Tooltip.install(slot, new Tooltip(Localization.text("common.createInstance")));
        Runnable open = () -> {
            if (onCreateInstance != null) onCreateInstance.run();
        };
        slot.setOnMouseClicked(event -> open.run());
        slot.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) {
                open.run();
                event.consume();
            }
        });
        return slot;
    }

    private static StackPane slotShell(Node content, String accessibleText) {
        StackPane slot = new StackPane(content);
        slot.getStyleClass().add("home-slot");
        slot.setMinSize(72, 72);
        slot.setPrefSize(72, 72);
        slot.setMaxSize(72, 72);
        slot.setAccessibleRole(AccessibleRole.BUTTON);
        slot.setAccessibleText(accessibleText);
        slot.setFocusTraversable(true);
        return slot;
    }

    private StackPane createFeaturedInstanceCard(Instance instance) {
        CoverArt art = new CoverArt(instance.getName(), instance.getLoader());

        HBox badges = new HBox(6,
                Badge.loader(instance.getLoader()),
                Badge.mono(instance.getMinecraftVersion()));
        badges.setAlignment(Pos.CENTER_LEFT);

        Label name = new Label(instance.getName());
        name.getStyleClass().add("home-hero-name");
        name.setWrapText(true);
        name.setMinWidth(0);
        name.setMaxHeight(84);

        Label playtime = new Label(playtimeText(instance));
        playtime.getStyleClass().add("home-stat-value");
        playtimeLabels.put(instance.getId(), playtime);
        displayedInstances.put(instance.getId(), instance);

        Label lastPlayed = new Label(lastPlayedText(instance));
        lastPlayed.getStyleClass().add("home-stat-value");

        HBox stats = new HBox(32,
                stat(Localization.text("home.statPlaytime"), playtime),
                stat(Localization.text("home.statLastPlayed"), lastPlayed));
        stats.setAlignment(Pos.CENTER_LEFT);

        Button play = new Button();
        play.getStyleClass().addAll("vanta-button-primary", "button-large", "home-play");
        featuredPlayButton = play;
        updatePlayButtonState(play, instance);
        play.setOnAction(event -> launchOrCloseInstance(instance));
        AnimationUtils.installInteractiveAnimations(play);

        Region fill = new Region();
        VBox.setVgrow(fill, Priority.ALWAYS);
        VBox copy = new VBox(14, badges, name, stats, fill, play);
        copy.setAlignment(Pos.TOP_LEFT);
        copy.setPadding(new Insets(0, 0, 12, 0));
        copy.getStyleClass().add("home-hero-copy");
        play.setMinWidth(220);
        play.setMaxWidth(Region.USE_PREF_SIZE);
        return heroShell(art, copy, instance.getMinecraftVersion());
    }

    private VBox stat(String label, Label value) {
        Label key = new Label(label);
        key.getStyleClass().add("home-stat-label");
        VBox box = new VBox(2, key, value);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private Node createInstanceLoadErrorCard() {
        Button retry = new Button(Localization.text("common.retry"));
        retry.getStyleClass().add("vanta-button-secondary");
        retry.setAccessibleText(Localization.text("home.retryInstancesAccessible"));
        retry.setOnAction(event -> refreshRecentInstances());
        AnimationUtils.installInteractiveAnimations(retry);

        Callout callout = new Callout(
                Callout.Tone.DANGER,
                Localization.text("home.libraryLoadFailedTitle"),
                Localization.text("home.libraryLoadFailedBody"),
                retry);
        callout.setMaxWidth(Double.MAX_VALUE);
        StackPane.setAlignment(callout, Pos.TOP_LEFT);
        return callout;
    }

    private StackPane createFirstInstanceCard() {
        CoverArt art = new CoverArt("Vanta", "vanilla");

        Label title = new Label(Localization.text("home.emptyTitle"));
        title.getStyleClass().add("home-hero-name");
        title.setWrapText(true);

        Label description = new Label(Localization.text("home.emptyDescription"));
        description.setWrapText(true);
        description.getStyleClass().add("home-muted");

        Button create = new Button(Localization.text("common.createInstance"));
        create.setGraphic(IconView.create(IconView.Type.PLUS, 16));
        create.getStyleClass().addAll("vanta-button-primary", "button-large", "home-play");
        create.setAccessibleText(Localization.text("home.createInstanceAccessible"));
        create.setTooltip(new Tooltip(Localization.text("home.createInstanceTooltip")));
        create.setOnAction(event -> {
            if (onCreateInstance != null) onCreateInstance.run();
        });
        AnimationUtils.installInteractiveAnimations(create);

        Region fill = new Region();
        VBox.setVgrow(fill, Priority.ALWAYS);
        VBox copy = new VBox(12, title, description, fill, create);
        copy.setPadding(new Insets(0, 0, 12, 0));
        create.setMaxWidth(Region.USE_PREF_SIZE);
        description.setMaxWidth(380);
        return heroShell(art, copy, null);
    }

    // ------------------------------------------------------------ rows

    private StackPane createSlot(Instance instance, int number) {
        CoverArt art = new CoverArt(instance.getName(), instance.getLoader())
                .release(instance.getMinecraftVersion()).rounded(7).sized(64, 64);
        Label key = new Label(Integer.toString(number));
        key.getStyleClass().add("home-slot-key");
        key.setMouseTransparent(true);

        StackPane slot = slotShell(art, instance.getName() + ", slot " + number);
        slot.getChildren().add(key);
        StackPane.setAlignment(key, Pos.TOP_LEFT);
        Tooltip.install(slot, new Tooltip(instance.getName() + "  " + instance.getMinecraftVersion()));
        slot.setOnMouseClicked(event -> {
            if (event.getClickCount() >= 2) {
                launchOrCloseInstance(instance);
            } else {
                selectFeatured(instance);
            }
        });
        slot.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) {
                selectFeatured(instance);
                event.consume();
            }
        });
        return slot;
    }

    // ------------------------------------------------------------ actions

    private void launchOrCloseInstance(Instance instance) {
        if (instance == null) {
            return;
        }

        LaunchService.LaunchState state = launchService.getState(instance);
        if (state == LaunchService.LaunchState.RUNNING) {
            launchService.close(instance);
            return;
        }
        if (state == LaunchService.LaunchState.PREPARING
                || state == LaunchService.LaunchState.STARTING
                || state == LaunchService.LaunchState.CLOSING) {
            return;
        }

        UiExecutor.shared().execute(() -> {
            try {
                // Server quick-play is handled by the separate server history section.
                launchService.launch(instance);
            } catch (Throwable ex) {
                ex.printStackTrace();
                LaunchFailure failure = launchService.getLastFailure();

                UiExecutor.shared().dispatchToUi(() -> {
                    if (failure != null) {
                        onLaunchFailure.accept(failure);
                    } else {
                        onLaunchFailure.accept(new LaunchFailure(
                                Localization.text("home.launchFailedTitle"),
                                ex.getMessage() != null
                                        ? ex.getMessage()
                                        : Localization.text("home.launchFailedBody"),
                                ""
                        ));
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------ servers

    public void refreshRecentServers() {
        long request = serverRefreshSequence.incrementAndGet();
        UiExecutor.shared().execute(() -> {
            try {
                List<Instance> instances = InstanceManager.discoverInstances();
                List<ServerHistoryEntry> history = ServerHistoryManager.getRecent();

                UiExecutor.shared().dispatchToUi(() -> {
                    if (request != serverRefreshSequence.get()) return;
                    renderRecentServers(instances, history);
                });
            } catch (Throwable ex) {
                ex.printStackTrace();
                UiExecutor.shared().dispatchToUi(() -> {
                    if (request != serverRefreshSequence.get()) return;
                    recentServersList.getChildren().clear();
                    recentServersStatus.setVisible(true);
                    recentServersStatus.setManaged(true);
                    recentServersStatus.setText(Localization.text("home.serversLoadFailed"));
                });
            }
        });
    }

    private void renderRecentServers(
            List<Instance> instances,
            List<ServerHistoryEntry> history
    ) {
        recentServersList.getChildren().clear();

        List<ServerHistoryEntry> recent = history.stream().limit(5).toList();

        // Nothing to show means no section, rather than an empty box.
        serversColumn.setVisible(!recent.isEmpty());
        serversColumn.setManaged(!recent.isEmpty());

        if (recent.isEmpty()) {
            recentServersStatus.setVisible(true);
            recentServersStatus.setManaged(true);
            recentServersStatus.setText(Localization.text("home.serversEmpty"));
            return;
        }

        int rendered = 0;

        for (ServerHistoryEntry entry : recent) {
            Instance instance = instances.stream()
                    .filter(candidate ->
                            entry.getInstanceId() != null
                                    && candidate.getId().equals(entry.getInstanceId()))
                    .findFirst()
                    .orElseGet(() -> instances.stream()
                            .filter(candidate ->
                                    candidate.getName().equalsIgnoreCase(entry.getInstanceName()))
                            .findFirst()
                            .orElse(null));

            recentServersList.getChildren().add(createRecentServerRow(instance, entry));
            rendered++;
        }

        if (rendered == 0) {
            recentServersStatus.setVisible(true);
            recentServersStatus.setManaged(true);
            recentServersStatus.setText(Localization.text("home.serversUnavailable"));
            return;
        }

        recentServersStatus.setText("");
        recentServersStatus.setVisible(false);
        recentServersStatus.setManaged(false);
    }

    private HBox createRecentServerRow(
            Instance instance,
            ServerHistoryEntry server
    ) {
        Label name = new Label(server.getDisplayName());
        name.getStyleClass().add("home-row-name");
        name.setTextOverrun(OverrunStyle.ELLIPSIS);
        name.setMinWidth(0);

        Label metadata = new Label(
                instance != null
                        ? "Using " + instance.getName()
                        : Localization.text("home.instanceMissingTitle"));
        metadata.getStyleClass().add("home-muted");
        metadata.setTextOverrun(OverrunStyle.ELLIPSIS);
        metadata.setMinWidth(0);

        VBox info = new VBox(2, name, metadata);
        info.setAlignment(Pos.CENTER_LEFT);
        info.setMinWidth(0);
        HBox.setHgrow(info, Priority.ALWAYS);

        boolean instanceAvailable = instance != null;
        ServerTarget runningTarget = launchService.getRunningServerTarget();
        boolean serverRunning =
                instanceAvailable
                        && launchService.isRunning(instance)
                        && runningTarget != null
                        && runningTarget.host().equalsIgnoreCase(server.getHost())
                        && runningTarget.port() == server.getPort();

        String serverActionDescription = !instanceAvailable
                ? Localization.text("home.instanceMissingPrefix") + server.getDisplayName() + Localization.text("home.instanceMissingSuffix")
                : (serverRunning ? Localization.text("home.closeMinecraftPrefix") : Localization.text("home.joinPrefix"))
                        + server.getDisplayName()
                        + (serverRunning ? "" : Localization.text("home.usingPrefix") + instance.getName());

        IconButton play = new IconButton(
                serverRunning ? IconView.Type.CLOSE : IconView.Type.PLAY,
                serverActionDescription,
                serverRunning ? IconButton.Style.DANGER : IconButton.Style.SECONDARY);
        play.getStyleClass().add("home-row-play");
        play.setDisable(!instanceAvailable);
        play.setOnAction(event -> launchServer(instance, server));
        AnimationUtils.installInteractiveAnimations(play);

        HBox row = new HBox(12, info, play);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(8, 10, 8, 12));
        row.setMinWidth(0);
        row.setMaxWidth(Double.MAX_VALUE);
        row.getStyleClass().add("home-row");

        row.setAccessibleRole(AccessibleRole.BUTTON);
        row.setAccessibleText(Localization.text("home.joinPrefix") + server.getDisplayName()
                + (instanceAvailable ? Localization.text("home.usingPrefix") + instance.getName() : Localization.text("home.unavailableSuffix")));
        row.setFocusTraversable(instanceAvailable);
        row.setOnMouseClicked(event -> {
            if (event.getTarget() == play || play.isHover() || instance == null) {
                return;
            }
            launchServer(instance, server);
        });
        row.setOnKeyPressed(event -> {
            if (event.getTarget() == row && instanceAvailable
                    && (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE)) {
                launchServer(instance, server);
                event.consume();
            }
        });
        return row;
    }

    private void launchServer(Instance instance, ServerHistoryEntry server) {
        if (instance == null) {
            return;
        }
        if (launchService.isRunning(instance)) {
            launchService.close(instance);
            return;
        }

        UiExecutor.shared().execute(() -> {
            try {
                launchService.launch(
                        instance,
                        new ServerTarget(server.getHost(), server.getPort())
                );
            } catch (Exception ex) {
                LaunchFailure failure = launchService.getLastFailure();
                if (failure != null) {
                    UiExecutor.shared().dispatchToUi(() -> onLaunchFailure.accept(failure));
                } else {
                    ex.printStackTrace();
                }
            }
        });
    }

    // ------------------------------------------------------------ account and status

    public void refreshAccount() {
        setAccount(accountService.getCurrentAccount());
    }

    public void setAccount(Account account) {
        if (account == null) {
            accountLabel.setText(Localization.text("home.noAccount"));
            return;
        }

        accountLabel.setText(Localization.text("home.signedInAsPrefix") + account.getUsername());
    }

    private void onAccountChanged(Account account) {
        UiExecutor.shared().dispatchToUi(() -> setAccount(account));
    }

    private void setLaunchBadge(String text, Badge.Tone tone) {
        launchStatusLabel.setText(text);
        launchStatusLabel.getStyleClass().removeIf(style -> style.startsWith("badge-")
                && !style.equals("badge-mono") && !style.equals("badge-dot"));
        launchStatusLabel.getStyleClass().add("badge-" + tone.name().toLowerCase(java.util.Locale.ROOT));
    }

    private void updateLaunchStatus(LaunchService.LaunchState state) {
        String label;
        Badge.Tone tone;
        switch (state) {
            case PREPARING, STARTING -> {
                label = Localization.text("home.starting");
                tone = Badge.Tone.ACCENT;
            }
            case RUNNING -> {
                label = Localization.text("home.running");
                tone = Badge.Tone.SUCCESS;
            }
            case CLOSING -> {
                label = Localization.text("home.closing");
                tone = Badge.Tone.WARNING;
            }
            case ERROR -> {
                label = Localization.text("home.launchFailed");
                tone = Badge.Tone.DANGER;
            }
            case IDLE -> {
                label = Localization.text("home.readyToPlay");
                tone = Badge.Tone.SUCCESS;
            }
            default -> {
                label = Localization.text("home.vantaReady");
                tone = Badge.Tone.SUCCESS;
            }
        }
        setLaunchBadge(label, tone);
        launchStatusLabel.setAccessibleText(Localization.text("home.launchStatusPrefix") + label.toLowerCase());
    }

    private void updateLaunchControls() {
        if (featuredInstance != null && featuredPlayButton != null) {
            updatePlayButtonState(featuredPlayButton, featuredInstance);
        }
    }

    private void updatePlayButtonState(Button button, Instance instance) {
        LaunchService.LaunchState state = launchService.getState(instance);
        boolean running = state == LaunchService.LaunchState.RUNNING
                || state == LaunchService.LaunchState.CLOSING;
        boolean transitioning = state == LaunchService.LaunchState.PREPARING
                || state == LaunchService.LaunchState.STARTING
                || state == LaunchService.LaunchState.CLOSING;
        String label = switch (state) {
            case PREPARING -> "Preparing…";
            case STARTING -> "Starting…";
            case RUNNING -> Localization.text("home.closeGame");
            case CLOSING -> "Closing…";
            default -> Localization.text("common.play");
        };
        button.setDisable(transitioning);
        button.setText(label);
        button.setGraphic(IconView.create(running ? IconView.Type.CLOSE : IconView.Type.PLAY, 18));
        String accessible = (running ? "Close " : transitioning ? label + " " : "Launch ") + instance.getName();
        button.setAccessibleText(accessible);
        button.setTooltip(new Tooltip(accessible));
        button.getStyleClass().removeAll("vanta-button-primary", "vanta-button-secondary");
        button.getStyleClass().add(running ? "vanta-button-secondary" : "vanta-button-primary");
        if (!button.getStyleClass().contains("button-large")) button.getStyleClass().add("button-large");
        if (!button.getStyleClass().contains("home-play")) button.getStyleClass().add("home-play");
    }

    private void onLaunchStateChanged(LaunchService.LaunchState state) {
        UiExecutor.shared().dispatchToUi(() -> {
            updateLaunchControls();
            LaunchService.LaunchState aggregateState = launchService.getState();
            updateLaunchStatus(aggregateState == LaunchService.LaunchState.IDLE
                    && state == LaunchService.LaunchState.ERROR
                    ? LaunchService.LaunchState.ERROR : aggregateState);
            // Preparation/closing events only affect the status badge.
            // Avoid rescanning the instance directory for every transition.
            if (state == LaunchService.LaunchState.RUNNING
                    || state == LaunchService.LaunchState.IDLE
                    || state == LaunchService.LaunchState.ERROR) {
                refreshRecentInstances();
                refreshRecentServers();
            }

            if (state == LaunchService.LaunchState.ERROR) {
                LaunchFailure failure = launchService.getLastFailure();
                if (failure != null) {
                    onLaunchFailure.accept(failure);
                }
            }
        });
    }
}
