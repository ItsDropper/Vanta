package dev.itsdropper.vanta.ui.views;

import dev.itsdropper.vanta.launcher.account.Account;
import dev.itsdropper.vanta.launcher.bundle.VantaBundleManifest;
import dev.itsdropper.vanta.launcher.bundle.VantaBundleRepository;
import dev.itsdropper.vanta.launcher.bundle.VantaProfileInstaller;
import dev.itsdropper.vanta.launcher.fps.FpsHardwareDetector;
import dev.itsdropper.vanta.launcher.fps.FpsHardwareProfile;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthProject;
import dev.itsdropper.vanta.launcher.service.AccountService;
import dev.itsdropper.vanta.launcher.service.ModrinthService;
import dev.itsdropper.vanta.launcher.service.VantaBoostInstaller;
import dev.itsdropper.vanta.ui.components.NotificationManager;
import dev.itsdropper.vanta.ui.AnimationUtils;
import dev.itsdropper.vanta.ui.LauncherSettings;
import dev.itsdropper.vanta.ui.Localization;
import dev.itsdropper.vanta.ui.OnboardingManager;
import dev.itsdropper.vanta.ui.async.UiExecutor;
import dev.itsdropper.vanta.ui.components.IconView;
import dev.itsdropper.vanta.ui.components.RemoteImage;
import dev.itsdropper.vanta.ui.kit.ArtPane;
import dev.itsdropper.vanta.ui.kit.VantaLogo;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * First-run setup. It fills the whole window, keeps panels to a minimum so the
 * artwork stays visible, and ends by installing the Vanta Client pack.
 */
public class OnboardingView extends StackPane {

    private enum Step { WELCOME, TERMS, ACCOUNT, CLIENT, MODS, REVIEW }

    private static final String PROFILE_RESOURCE = "profiles/vanta-client.json";
    private static final String NVIDIUM_BUNDLE = "nvidium";
    private static final String PERFORMANCE_BUNDLE = "performance";
    private static final String CLIENT_BUNDLE = "vanta-client";

    private final AccountService accountService;
    private final Runnable onFinished;
    private final Runnable onInstanceCreated;

    private final StackPane pageHost = new StackPane();
    private final ProgressBar topProgress = new ProgressBar(0);
    private final Label stepLabel = new Label();
    private final Button backButton = new Button(Localization.text("common.back"));
    private final Button nextButton = new Button(Localization.text("onboarding.next"));
    private final Button skipButton = new Button("Set up later");
    private final Label accountStatus = new Label();
    private final Button connectButton = new Button(Localization.text("onboarding.connectMicrosoft"));
    private final CheckBox usageTelemetry = new CheckBox(Localization.text("onboarding.usageOptIn"));
    private final CheckBox crashTelemetry = new CheckBox(Localization.text("onboarding.crashOptIn"));
    private final dev.itsdropper.vanta.ui.legal.LegalPane legalPane = new dev.itsdropper.vanta.ui.legal.LegalPane(300);
    private final TextField instanceName = new TextField();

    private final List<Step> steps = new ArrayList<>();
    private int index;
    private boolean installing;

    private VantaBundleManifest manifest;
    private String minecraftVersion = "1.21.11";
    private boolean includeClient = true;
    private boolean addNvidium = true;
    /** Off until chosen: VantaBoost is experimental. */
    private boolean addBoost;
    private volatile FpsHardwareProfile hardware;
    private final Map<String, BooleanProperty> modSelection = new LinkedHashMap<>();
    private final Map<String, ModCard> modCards = new LinkedHashMap<>();
    private final ExecutorService lookups = Executors.newFixedThreadPool(4, task -> {
        Thread thread = new Thread(task, "Vanta onboarding lookup");
        thread.setDaemon(true);
        return thread;
    });
    private final VBox rail = new VBox();
    private final Label footerNote = new Label();
    private String modTab = "all";
    private Label modBadge;
    private Label gpuLine;
    private VBox nvidiumBox;

    public OnboardingView(AccountService accountService, Runnable onFinished, Runnable onInstanceCreated) {
        this.accountService = accountService;
        this.onFinished = onFinished;
        this.onInstanceCreated = onInstanceCreated;

        getStyleClass().add("ob-root");
        usageTelemetry.setSelected(LauncherSettings.isUsageTelemetryEnabled());
        usageTelemetry.getStyleClass().add("settings-checkbox");
        crashTelemetry.setSelected(LauncherSettings.isCrashTelemetryEnabled());
        crashTelemetry.getStyleClass().add("settings-checkbox");

        try {
            manifest = new VantaBundleRepository().loadBundled(PROFILE_RESOURCE);
            minecraftVersion = manifest.minecraftVersions().get(0);
        } catch (Exception failure) {
            manifest = null;
        }
        instanceName.setText("Vanta " + minecraftVersion);
        instanceName.getStyleClass().add("create-field");

        // Hardware detection shells out to the OS; keep it off the UI thread.
        UiExecutor.shared().execute(() -> {
            FpsHardwareProfile detected = FpsHardwareDetector.detect();
            hardware = detected;
            Platform.runLater(this::hardwareReady);
        });

        steps.addAll(List.of(Step.WELCOME, Step.TERMS, Step.ACCOUNT, Step.CLIENT, Step.MODS, Step.REVIEW));

        // Selected version's art, blurred, fills the whole window; panels sit on top of it.
        ArtPane backdrop = ArtPane.backdrop(minecraftVersion);
        Region scrim = new Region();
        scrim.getStyleClass().add("ob-scrim");

        Node logo = VantaLogo.full(28, 20);
        rail.getStyleClass().add("ob-rail");
        rail.setPrefWidth(290);
        rail.setMinWidth(290);
        rail.setMaxWidth(290);
        rail.visibleProperty().bind(widthProperty().greaterThan(900));
        rail.managedProperty().bind(rail.visibleProperty());

        stepLabel.getStyleClass().add("ob-step-label");

        topProgress.setMaxWidth(Double.MAX_VALUE);
        topProgress.getStyleClass().add("ob-progress");

        pageHost.setAlignment(Pos.TOP_LEFT);
        ScrollPane scroll = new ScrollPane(pageHost);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.getStyleClass().add("ob-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        backButton.getStyleClass().add("vanta-button-secondary");
        nextButton.getStyleClass().addAll("vanta-button-primary", "button-large");
        skipButton.getStyleClass().add("ob-link");
        backButton.setOnAction(event -> previous());
        nextButton.setOnAction(event -> next());
        skipButton.setOnAction(event -> {
            OnboardingManager.markCompleted();
            onFinished.run();
        });
        footerNote.getStyleClass().add("ob-footer-note");
        Region footerSpacer = new Region();
        HBox.setHgrow(footerSpacer, Priority.ALWAYS);
        HBox footer = new HBox(12, footerNote, footerSpacer, skipButton, backButton, nextButton);
        footer.getStyleClass().add("ob-footer");
        footer.setAlignment(Pos.CENTER_RIGHT);

        VBox column = new VBox(scroll, footer);
        column.getStyleClass().add("ob-panel");
        HBox.setHgrow(column, Priority.ALWAYS);
        HBox.setMargin(column, new Insets(20, 20, 20, 0));
        HBox.setMargin(rail, new Insets(20, 16, 20, 20));
        HBox layout = new HBox(rail, column);

        BorderPane frame = new BorderPane();
        frame.setTop(topProgress);
        frame.setCenter(layout);
        getChildren().addAll(backdrop, scrim, frame);
        // The rail carries the logo; keep it a child so it stays with the steps.
        rail.getChildren().add(logo);

        showStep();
    }

    // ------------------------------------------------------------------ navigation

    private Step current() {
        return steps.get(index);
    }

    private boolean stepVisible(Step step) {
        return step != Step.MODS || (includeClient && manifest != null);
    }

    private int visibleCount() {
        int count = 0;
        for (Step step : steps) if (stepVisible(step)) count++;
        return count;
    }

    private int visiblePosition() {
        int position = 0;
        for (int i = 0; i <= index; i++) if (stepVisible(steps.get(i))) position++;
        return position;
    }

    /** Opens directly on the Vanta Client choice page; used by the screenshot capture only. */
    public static OnboardingView createClientStepScreenshotPreview() {
        OnboardingView view = new OnboardingView(null, () -> { }, () -> { });
        view.index = view.steps.indexOf(Step.CLIENT);
        view.showStep();
        return view;
    }

    private static String stepName(Step step) {
        return switch (step) {
            case WELCOME -> "Welcome";
            case TERMS -> "Terms";
            case ACCOUNT -> "Account";
            case CLIENT -> "Vanta Client";
            case MODS -> "Mods";
            case REVIEW -> "Finish";
        };
    }

    /** Vertical step list: done steps get a check, the current step is filled, a line joins them. */
    private void rebuildRail() {
        Node logo = rail.getChildren().isEmpty() ? null : rail.getChildren().get(0);
        rail.getChildren().clear();
        if (logo != null) rail.getChildren().add(logo);
        Region gap = new Region();
        gap.setMinHeight(34);
        rail.getChildren().add(gap);

        List<Step> shown = new ArrayList<>();
        for (Step step : steps) if (stepVisible(step)) shown.add(step);
        for (int i = 0; i < shown.size(); i++) {
            Step step = shown.get(i);
            int stepIndex = steps.indexOf(step);
            boolean done = stepIndex < index;
            boolean active = stepIndex == index;

            Label dot = new Label(done ? "\u2713" : String.valueOf(i + 1));
            dot.getStyleClass().add("ob-rail-dot");
            if (done) dot.getStyleClass().add("done");
            if (active) dot.getStyleClass().add("active");
            dot.setMinSize(28, 28);
            dot.setMaxSize(28, 28);
            dot.setAlignment(Pos.CENTER);
            Label name = new Label(stepName(step));
            name.getStyleClass().add("ob-rail-name");
            if (active) name.getStyleClass().add("active");
            HBox row = new HBox(14, dot, name);
            row.setAlignment(Pos.CENTER_LEFT);
            rail.getChildren().add(row);

            if (i < shown.size() - 1) {
                Region line = new Region();
                line.getStyleClass().add("ob-rail-line");
                if (done) line.getStyleClass().add("done");
                line.setMinSize(2, 26);
                line.setPrefSize(2, 26);
                line.setMaxSize(2, 26);
                VBox.setMargin(line, new Insets(0, 0, 0, 13));
                rail.getChildren().add(line);
            }
        }
        Region fill = new Region();
        VBox.setVgrow(fill, Priority.ALWAYS);
        rail.getChildren().add(fill);
    }

    private void updateFooterNote() {
        Step step = current();
        if (step == Step.MODS) {
            footerNote.setText("Selected " + selectedMods().size() + " mods");
        } else {
            footerNote.setText("");
        }
        if (modBadge != null) modBadge.setText(selectedMods().size() + " Mods Selected");
        footerNote.setVisible(!footerNote.getText().isEmpty());
        footerNote.setManaged(footerNote.isVisible());
    }

    private void showStep() {
        Step step = current();
        int total = visibleCount();
        int position = visiblePosition();
        stepLabel.setText(position + " of " + total);
        rebuildRail();
        updateFooterNote();
        topProgress.setProgress(position / (double) total);
        backButton.setDisable(index == 0 || installing);
        backButton.setVisible(!installing);
        skipButton.setVisible(step == Step.WELCOME);
        skipButton.setManaged(step == Step.WELCOME);

        nextButton.disableProperty().unbind();
        nextButton.setDisable(false);
        nextButton.setText(step == Step.REVIEW ? "Set up" : Localization.text("onboarding.next"));
        if (step == Step.TERMS) {
            nextButton.disableProperty().bind(legalPane.acceptedProperty().not());
        }

        Node page = switch (step) {
            case WELCOME -> welcomePage();
            case TERMS -> termsPage();
            case ACCOUNT -> accountPage();
            case CLIENT -> clientPage();
            case MODS -> modsPage();
            case REVIEW -> reviewPage();
        };
        pageHost.getChildren().setAll(page);
        AnimationUtils.slideFadeIn(page, 22);
    }

    private void previous() {
        if (index == 0 || installing) return;
        do {
            index--;
        } while (!stepVisible(steps.get(index)));
        showStep();
    }

    private void next() {
        if (installing) return;
        if (current() == Step.TERMS) {
            if (!legalPane.isAccepted()) return;
            dev.itsdropper.vanta.ui.legal.LegalAcceptance.accept();
        }
        if (current() == Step.REVIEW) {
            startSetup();
            return;
        }
        do {
            index++;
        } while (!stepVisible(steps.get(index)));
        showStep();
    }

    // ------------------------------------------------------------------ pages

    private VBox page(String title, String subtitle) {
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("ob-title");
        Label subtitleLabel = new Label(subtitle);
        subtitleLabel.getStyleClass().add("ob-subtitle");
        subtitleLabel.setWrapText(true);
        VBox box = new VBox(18, titleLabel, subtitleLabel);
        box.setPadding(new Insets(40, 48, 24, 48));
        box.setAlignment(Pos.TOP_LEFT);
        box.setMaxWidth(Double.MAX_VALUE);
        return box;
    }

    private Node welcomePage() {
        VBox box = page("Welcome to Vanta",
                "A few quick steps and you're playing. You can change everything later in settings.");
        box.getChildren().add(featureRow(IconView.Type.BOLT, "Faster by default",
                "Vanta Client comes with the best frame-rate mods already set up."));
        box.getChildren().add(featureRow(IconView.Type.INSTANCES, "Instances that stay separate",
                "Every setup gets its own mods, worlds and settings."));
        box.getChildren().add(featureRow(IconView.Type.SHIELD, "Yours to control",
                "Nothing is installed without you choosing it first."));
        return box;
    }

    private Node termsPage() {
        VBox box = page(Localization.text("onboarding.termsTitle"), Localization.text("onboarding.termsSubtitle"));
        Button decline = new Button(Localization.text("legal.decline"));
        decline.getStyleClass().add("vanta-button-secondary");
        decline.setOnAction(event -> Platform.exit());
        Label declineHint = new Label(Localization.text("legal.declineHint"));
        declineHint.getStyleClass().add("ob-subtitle");
        declineHint.setWrapText(true);
        HBox.setHgrow(declineHint, Priority.ALWAYS);
        HBox declineRow = new HBox(12, decline, declineHint);
        declineRow.setAlignment(Pos.CENTER_LEFT);
        box.getChildren().addAll(legalPane, declineRow);
        return box;
    }

    private Node accountPage() {
        VBox box = page(Localization.text("onboarding.accountTitle"), Localization.text("onboarding.accountBody"));
        Account account = accountService.getCurrentAccount();
        accountStatus.setText(account == null
                ? Localization.text("onboarding.noAccount")
                : Localization.text("onboarding.connectedAs") + account.getUsername());
        accountStatus.getStyleClass().removeAll("connected-label", "onboarding-account-status");
        accountStatus.getStyleClass().add(account == null ? "onboarding-account-status" : "connected-label");
        connectButton.getStyleClass().remove("vanta-button-primary");
        connectButton.getStyleClass().add("vanta-button-primary");
        connectButton.setGraphic(null);
        connectButton.setDisable(account != null);
        connectButton.setText(account == null
                ? Localization.text("onboarding.connectMicrosoft") : Localization.text("onboarding.accountConnected"));
        connectButton.setOnAction(event -> connectAccount());
        Label note = new Label(Localization.text("onboarding.skipAccount"));
        note.getStyleClass().add("ob-subtitle");
        note.setWrapText(true);
        box.getChildren().addAll(accountStatus, connectButton, note);
        return box;
    }

    private Node clientPage() {
        VBox box = page("Vanta Client",
                "The performance pack for Minecraft " + minecraftVersion
                        + ". It includes the Vanta Client mod and the best frame-rate mods.");
        if (manifest == null) {
            Label missing = new Label("The Vanta Client pack could not be loaded. You can still finish setup and create an instance later.");
            missing.getStyleClass().add("ob-subtitle");
            missing.setWrapText(true);
            box.getChildren().add(missing);
            includeClient = false;
            return box;
        }

        Label question = new Label("Include the Vanta Client pack?");
        question.getStyleClass().add("ob-question");
        int perfCount = modsOf(PERFORMANCE_BUNDLE).size();
        VBox yes = choiceCard("Yes, include it", "Vanta Client and " + perfCount + " frame-rate mods", includeClient);
        VBox no = choiceCard("No, just Fabric", "A clean Fabric instance with Fabric API", !includeClient);
        HBox choices = new HBox(14, yes, no);
        HBox.setHgrow(yes, Priority.ALWAYS);
        HBox.setHgrow(no, Priority.ALWAYS);
        yes.setOnMouseClicked(event -> {
            includeClient = true;
            showStep();
        });
        no.setOnMouseClicked(event -> {
            includeClient = false;
            showStep();
        });
        box.getChildren().addAll(question, choices);

        if (includeClient) {
            gpuLine = new Label();
            gpuLine.getStyleClass().add("ob-subtitle");
            gpuLine.setWrapText(true);
            nvidiumBox = new VBox(10);
            box.getChildren().addAll(gpuLine, nvidiumBox);
            hardwareReady();
        }

        Label boostQuestion = new Label("Add VantaBoost?");
        boostQuestion.getStyleClass().add("ob-question");
        VBox boostYes = choiceCard("Yes, add it",
                "Vanta's own performance mod, from its latest release. Experimental.", addBoost);
        VBox boostNo = choiceCard("Not now", "You can add it to an instance later", !addBoost);
        boostYes.setOnMouseClicked(event -> {
            addBoost = true;
            // Both replace how the game draws terrain, so only one of them goes in.
            addNvidium = false;
            showStep();
        });
        boostNo.setOnMouseClicked(event -> {
            addBoost = false;
            showStep();
        });
        HBox boostChoices = new HBox(14, boostYes, boostNo);
        HBox.setHgrow(boostYes, Priority.ALWAYS);
        HBox.setHgrow(boostNo, Priority.ALWAYS);
        box.getChildren().addAll(boostQuestion, boostChoices);
        return box;
    }

    /** Fills in the graphics-card line and the nvidium question once detection has finished. */
    private void hardwareReady() {
        if (gpuLine == null || nvidiumBox == null || current() != Step.CLIENT) return;
        FpsHardwareProfile profile = hardware;
        if (profile == null) {
            gpuLine.setText("Checking your graphics card…");
            return;
        }
        String gpuName = profile.gpuName();
        boolean readable = gpuName != null && !gpuName.isBlank() && gpuName.chars().anyMatch(Character::isLetter);
        gpuLine.setText(readable ? "Graphics card: " + gpuName : "Graphics card: not detected");
        nvidiumBox.getChildren().clear();
        if (profile.supportsNvidium()) {
            Label question = new Label("Add Nvidium?");
            question.getStyleClass().add("ob-question");
            VBox yes = choiceCard("Yes, add it", "Your card supports it. A faster renderer built on Sodium.", addNvidium);
            VBox no = choiceCard("No thanks", "Use Sodium's standard renderer", !addNvidium);
            yes.setOnMouseClicked(event -> {
                addNvidium = true;
                addBoost = false;
                showStep();
            });
            no.setOnMouseClicked(event -> {
                addNvidium = false;
                hardwareReady();
            });
            HBox row = new HBox(14, yes, no);
            HBox.setHgrow(yes, Priority.ALWAYS);
            HBox.setHgrow(no, Priority.ALWAYS);
            nvidiumBox.getChildren().addAll(question, row);
        } else {
            addNvidium = false;
            Label note = new Label("Nvidium needs an NVIDIA RTX or GTX 16-series card, so it isn't offered on this computer.");
            note.getStyleClass().add("ob-hint");
            note.setWrapText(true);
            nvidiumBox.getChildren().add(note);
        }
    }

    private Node modsPage() {
        VBox box = page("Mods", "Everything you need is already included. Turn off anything you don't want.");
        boolean nvidium = hardware != null && hardware.supportsNvidium() && addNvidium;
        if (!nvidium && NVIDIUM_BUNDLE.equals(modTab)) modTab = "all";

        HBox tabs = new HBox(8);
        tabs.setAlignment(Pos.CENTER_LEFT);
        tabs.getChildren().add(modTabButton("All", "all"));
        tabs.getChildren().add(modTabButton("Frame-rate", PERFORMANCE_BUNDLE));
        if (nvidium) tabs.getChildren().add(modTabButton("Nvidium", NVIDIUM_BUNDLE));
        Region tabSpacer = new Region();
        HBox.setHgrow(tabSpacer, Priority.ALWAYS);
        Label badge = new Label(selectedMods().size() + " Mods Selected");
        badge.getStyleClass().add("ob-count-badge");
        tabs.getChildren().addAll(tabSpacer, badge);
        box.getChildren().add(tabs);

        List<String> slugs = new ArrayList<>();
        if ("all".equals(modTab) || PERFORMANCE_BUNDLE.equals(modTab)) slugs.addAll(modsOf(PERFORMANCE_BUNDLE));
        if (nvidium && ("all".equals(modTab) || NVIDIUM_BUNDLE.equals(modTab))) slugs.addAll(modsOf(NVIDIUM_BUNDLE));

        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(14);
        for (int c = 0; c < 3; c++) {
            ColumnConstraints constraints = new ColumnConstraints();
            constraints.setPercentWidth(100.0 / 3);
            constraints.setHgrow(Priority.ALWAYS);
            grid.getColumnConstraints().add(constraints);
        }
        int position = 0;
        for (String slug : slugs) {
            ModCard card = modCards.computeIfAbsent(slug, this::createModCard);
            card.root().setMaxWidth(Double.MAX_VALUE);
            grid.add(card.root(), position % 3, position / 3);
            position++;
        }
        box.getChildren().add(grid);
        modBadge = badge;

        Label included = new Label("Also included: Fabric API and the Vanta Client mod.");
        included.getStyleClass().add("ob-hint");
        box.getChildren().add(included);
        return box;
    }

    private Button modTabButton(String label, String key) {
        Button tab = new Button(label);
        tab.getStyleClass().add("ob-tab");
        if (key.equals(modTab)) tab.getStyleClass().add("active");
        tab.setOnAction(event -> {
            modTab = key;
            showStep();
        });
        return tab;
    }

    private List<String> modsOf(String bundleId) {
        List<String> slugs = new ArrayList<>();
        if (manifest == null) return slugs;
        for (VantaBundleManifest.Bundle bundle : manifest.bundles()) {
            if (bundle.id().equals(bundleId)) {
                for (VantaBundleManifest.Mod mod : bundle.mods()) slugs.add(mod.projectId());
            }
        }
        return slugs;
    }

    private record ModCard(VBox root, Label title, Label description, ImageView icon, CheckBox toggle) {
    }

    private ModCard createModCard(String slug) {
        BooleanProperty selected = modSelection.computeIfAbsent(slug, key -> new SimpleBooleanProperty(true));

        ImageView icon = new ImageView();
        icon.setFitWidth(40);
        icon.setFitHeight(40);
        icon.getStyleClass().add("ob-mod-icon");
        Label title = new Label(prettySlug(slug));
        title.getStyleClass().add("ob-mod-title");
        Label description = new Label("Loading…");
        description.getStyleClass().add("ob-mod-description");
        description.setWrapText(true);
        description.setMaxHeight(48);
        description.setMinHeight(48);
        description.setAlignment(Pos.TOP_LEFT);
        CheckBox toggle = new CheckBox();
        toggle.getStyleClass().add("settings-checkbox");
        toggle.selectedProperty().bindBidirectional(selected);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        VBox text = new VBox(4, title, description);
        HBox head = new HBox(12, icon, spacer, toggle);
        head.setAlignment(Pos.TOP_LEFT);
        VBox root = new VBox(12, head, text);
        root.getStyleClass().add("ob-mod-card");
        if (selected.get()) root.getStyleClass().add("selected");
        selected.addListener((o, was, now) -> {
            updateFooterNote();
            root.getStyleClass().remove("selected");
            if (now) root.getStyleClass().add("selected");
        });
        root.setMinWidth(0);
        root.setOnMouseClicked(event -> {
            if (!toggle.isDisabled()) selected.set(!selected.get());
        });
        ModCard card = new ModCard(root, title, description, icon, toggle);

        lookups.submit(() -> {
            ModrinthProject project = null;
            try {
                project = new ModrinthService().getProjectBySlug(slug);
            } catch (Exception ignored) {
                // Shown as unavailable below.
            }
            ModrinthProject found = project;
            Platform.runLater(() -> {
                if (found == null) {
                    markUnavailable(card, selected, "Not found on Modrinth");
                    return;
                }
                title.setText(found.getTitle() == null || found.getTitle().isBlank() ? prettySlug(slug) : found.getTitle());
                String text2 = found.getDescription() == null ? "" : found.getDescription();
                description.setText(text2.length() > 110 ? text2.substring(0, 107) + "…" : text2);
                boolean fits = found.getGameVersions().contains(minecraftVersion)
                        && (found.getLoaders() == null || found.getLoaders().contains("fabric"));
                if (!fits) {
                    markUnavailable(card, selected, "Not available for " + minecraftVersion + " yet");
                }
                if (found.getIconUrl() != null && !found.getIconUrl().isBlank()) {
                    RemoteImage.load(found.getIconUrl(), 40, 40, 9, RemoteImage.Shape.ROUNDED, icon::setImage);
                }
            });
        });
        return card;
    }

    private void markUnavailable(ModCard card, BooleanProperty selected, String reason) {
        selected.set(false);
        card.toggle().setDisable(true);
        card.description().setText(reason);
        card.root().setOpacity(0.5);
    }

    private static String prettySlug(String slug) {
        StringBuilder builder = new StringBuilder();
        for (String part : slug.split("-")) {
            if (part.isEmpty()) continue;
            if (builder.length() > 0) builder.append(' ');
            builder.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return builder.toString();
    }

    private Node reviewPage() {
        VBox box = page("You're all set", "Review your setup, then finish.");
        Account account = accountService.getCurrentAccount();
        box.getChildren().add(summaryRow("Account", account == null ? "Not connected" : account.getUsername()));
        box.getChildren().add(summaryRow("Minecraft", minecraftVersion + " · Fabric"));
        if (includeClient && manifest != null) {
            box.getChildren().add(summaryRow("Vanta Client", "Included"));
            box.getChildren().add(summaryRow("Mods", selectedMods().size() + " selected"));
            if (hardware != null && hardware.supportsNvidium()) {
                box.getChildren().add(summaryRow("Nvidium", addNvidium ? "Included" : "Not included"));
            }
        } else {
            box.getChildren().add(summaryRow("Vanta Client", "Not included"));
        }
        box.getChildren().add(summaryRow("VantaBoost", addBoost ? "Included" : "Not included"));

        Label nameLabel = new Label("Instance name");
        nameLabel.getStyleClass().add("ob-question");
        instanceName.setMaxWidth(420);
        Label privacy = new Label(Localization.text("onboarding.privacyTitle"));
        privacy.getStyleClass().add("ob-question");
        box.getChildren().addAll(nameLabel, instanceName, privacy, usageTelemetry, crashTelemetry);
        return box;
    }

    private Node installingPage(ProgressBar bar, Label message) {
        VBox box = page("Setting up", "This can take a few minutes. Keep Vanta open.");
        bar.setMaxWidth(520);
        bar.getStyleClass().add("ob-progress");
        message.getStyleClass().add("ob-hint");
        box.getChildren().addAll(bar, message);
        return box;
    }

    // ------------------------------------------------------------------ setup

    private Set<String> selectedMods() {
        Set<String> chosen = new LinkedHashSet<>();
        for (String slug : modsOf(PERFORMANCE_BUNDLE)) {
            BooleanProperty selected = modSelection.get(slug);
            if (selected == null || selected.get()) chosen.add(slug);
        }
        if (addNvidium && hardware != null && hardware.supportsNvidium()) {
            for (String slug : modsOf(NVIDIUM_BUNDLE)) chosen.add(slug);
        }
        return chosen;
    }

    private void saveTelemetryConsent() {
        LauncherSettings.setUsageTelemetryEnabled(usageTelemetry.isSelected());
        LauncherSettings.setCrashTelemetryEnabled(crashTelemetry.isSelected());
    }

    private void startSetup() {
        saveTelemetryConsent();
        if (manifest == null) {
            OnboardingManager.markCompleted();
            onFinished.run();
            return;
        }
        installing = true;
        nextButton.setDisable(true);
        backButton.setVisible(false);
        skipButton.setVisible(false);
        skipButton.setManaged(false);
        ProgressBar bar = new ProgressBar(0);
        Label message = new Label("Starting…");
        pageHost.getChildren().setAll(installingPage(bar, message));

        Set<String> bundles = new LinkedHashSet<>();
        bundles.add("essentials");
        Set<String> mods = new LinkedHashSet<>();
        if (includeClient) {
            bundles.add(PERFORMANCE_BUNDLE);
            bundles.add(CLIENT_BUNDLE);
            mods = selectedMods();
            if (addNvidium && hardware != null && hardware.supportsNvidium()) bundles.add(NVIDIUM_BUNDLE);
        }
        String name = instanceName.getText() == null || instanceName.getText().isBlank()
                ? "Vanta " + minecraftVersion : instanceName.getText().trim();
        Set<String> finalBundles = bundles;
        Set<String> finalMods = mods;
        boolean boost = addBoost;

        UiExecutor.shared().execute(() -> {
            try {
                VantaProfileInstaller.Result result = VantaProfileInstaller.install(
                        manifest, name, minecraftVersion, finalBundles, finalMods,
                        (text, fraction) -> Platform.runLater(() -> {
                            message.setText(text);
                            bar.setProgress(fraction);
                        }));
                String boostProblem = boost ? installBoost(result, message) : null;
                Platform.runLater(() -> {
                    OnboardingManager.markCompleted();
                    onFinished.run();
                    onInstanceCreated.run();
                    NotificationManager notifications = NotificationManager.getGlobal();
                    if (boostProblem != null && notifications != null) {
                        notifications.error("VantaBoost wasn't added", boostProblem);
                    }
                });
            } catch (Throwable failure) {
                String reason = dev.itsdropper.vanta.launcher.auth.AuthManager.isTransientFailure(failure)
                        ? "Vanta couldn't reach the internet. Check your connection, then press Try again."
                        : failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
                Platform.runLater(() -> {
                    installing = false;
                    nextButton.setDisable(false);
                    nextButton.setText("Try again");
                    backButton.setVisible(true);
                    backButton.setDisable(false);
                    skipButton.setVisible(true);
                    skipButton.setManaged(true);
                    skipButton.setText("Skip for now");
                    message.setText(reason.startsWith("Vanta couldn't") ? reason : "Setup failed: " + reason);
                    bar.setProgress(0);
                });
            }
        });
    }

    /** The instance already exists, so a failure here is reported instead of failing setup. */
    private String installBoost(VantaProfileInstaller.Result result, Label message) {
        Platform.runLater(() -> message.setText("Downloading VantaBoost…"));
        try {
            new VantaBoostInstaller().installLatest(result.instance(), minecraftVersion);
            return null;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return "The download was interrupted.";
        } catch (Exception failure) {
            return "Your instance is ready without it. " + failure.getMessage();
        }
    }

    // ------------------------------------------------------------------ pieces

    private VBox choiceCard(String title, String detail, boolean selected) {
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("ob-choice-title");
        Label detailLabel = new Label(detail);
        detailLabel.getStyleClass().add("ob-choice-detail");
        detailLabel.setWrapText(true);
        VBox card = new VBox(4, titleLabel, detailLabel);
        card.getStyleClass().add("ob-choice");
        if (selected) card.getStyleClass().add("selected");
        card.setCursor(javafx.scene.Cursor.HAND);
        return card;
    }

    private HBox featureRow(IconView.Type icon, String title, String description) {
        StackPane badge = new StackPane(IconView.create(icon, 18));
        badge.getStyleClass().add("ob-feature-icon");
        badge.setMinSize(40, 40);
        badge.setMaxSize(40, 40);
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("ob-choice-title");
        Label descriptionLabel = new Label(description);
        descriptionLabel.getStyleClass().add("ob-choice-detail");
        descriptionLabel.setWrapText(true);
        VBox text = new VBox(2, titleLabel, descriptionLabel);
        HBox row = new HBox(14, badge, text);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private HBox summaryRow(String label, String value) {
        Label left = new Label(label);
        left.getStyleClass().add("ob-summary-label");
        Label right = new Label(value);
        right.getStyleClass().add("ob-summary-value");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox row = new HBox(left, spacer, right);
        row.getStyleClass().add("ob-summary-row");
        row.setMaxWidth(560);
        return row;
    }

    private void connectAccount() {
        connectButton.setDisable(true);
        connectButton.setText(Localization.text("onboarding.waiting"));
        ProgressIndicator progress = new ProgressIndicator();
        progress.setPrefSize(18, 18);
        connectButton.setGraphic(progress);

        UiExecutor.shared().execute(() -> {
            try {
                Account account = accountService.login();
                UiExecutor.shared().dispatchToUi(() -> {
                    accountStatus.setText(Localization.text("onboarding.connectedAs") + account.getUsername());
                    accountStatus.getStyleClass().remove("onboarding-account-status");
                    accountStatus.getStyleClass().add("connected-label");
                    connectButton.setGraphic(null);
                    connectButton.setText(Localization.text("onboarding.accountConnected"));
                    connectButton.setDisable(false);
                });
            } catch (Throwable ex) {
                UiExecutor.shared().dispatchToUi(() -> {
                    accountStatus.setText(Localization.text("onboarding.connectErrorPrefix")
                            + (ex.getMessage() == null ? ex.toString() : ex.getMessage()));
                    accountStatus.getStyleClass().remove("connected-label");
                    accountStatus.getStyleClass().add("onboarding-account-status");
                    connectButton.setGraphic(null);
                    connectButton.setText(Localization.text("common.retry"));
                    connectButton.setDisable(false);
                });
            }
        });
    }
}
