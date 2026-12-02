package dev.itsdropper.vanta.ui.views;

import dev.itsdropper.vanta.ui.Localization;
import dev.itsdropper.vanta.ui.async.UiExecutor;

import javafx.animation.RotateTransition;
import javafx.animation.PauseTransition;
import javafx.util.Duration;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.Alert;
import javafx.scene.control.TextArea;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import dev.itsdropper.vanta.launcher.instance.InstanceManager;
import dev.itsdropper.vanta.launcher.instance.InstanceRecoveryService;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.environment.EnvironmentDiagnosticService;
import dev.itsdropper.vanta.launcher.environment.EnvironmentDriftReport;
import dev.itsdropper.vanta.launcher.environment.EnvironmentLockfile;
import dev.itsdropper.vanta.launcher.environment.EnvironmentLockfileService;
import dev.itsdropper.vanta.launcher.state.InstanceState;
import dev.itsdropper.vanta.launcher.state.SharedState;
import dev.itsdropper.vanta.launcher.state.InstanceStateEngine;
import dev.itsdropper.vanta.launcher.instance.InstanceRepairService;
import dev.itsdropper.vanta.launcher.instance.SharedResourceRepairService;
import dev.itsdropper.vanta.launcher.service.LaunchHistoryRepository;
import dev.itsdropper.vanta.ui.components.IconView;
import dev.itsdropper.vanta.ui.components.InstanceCard;
import dev.itsdropper.vanta.ui.components.PageHeader;
import dev.itsdropper.vanta.ui.components.EmptyState;
import dev.itsdropper.vanta.ui.components.NotificationManager;
import dev.itsdropper.vanta.ui.AnimationUtils;
import dev.itsdropper.vanta.ui.LauncherSettings;
import dev.itsdropper.vanta.ui.VantaUI;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.IdentityHashMap;
import java.util.Map;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

public final class StateCenterView extends VBox implements dev.itsdropper.vanta.ui.LauncherViewLifecycle {
    private final VBox instanceList = new VBox(VantaUI.spacing(2));
    private final EnvironmentLockfileService environmentLockfileService = new EnvironmentLockfileService();
    private final EnvironmentDiagnosticService environmentDiagnosticService = new EnvironmentDiagnosticService();
    private final VBox diagnosticList = new VBox(VantaUI.spacing(2));
    private final VBox sharedList = new VBox(VantaUI.spacing(2));
    private final ScrollPane instanceScroll = new ScrollPane(instanceList);
    private final Label overallTitle = new Label(Localization.text("state.ready"));
    private final Label overallSubtitle = new Label(Localization.text("state.intro"));
    private final ProgressBar progress = new ProgressBar(0);
    private final Label progressLabel = new Label(Localization.text("state.health"));
    private final Button refreshButton = new Button(Localization.text("state.scanNow"), IconView.create(IconView.Type.REFRESH, 15));
    private final Button repairAllButton = new Button("Repair all");
    private final AtomicBoolean scanning = new AtomicBoolean(false);
    private volatile long scanGeneration;
    private final Map<Instance, HBox> liveInstanceCards = new IdentityHashMap<>();
    private final Map<Instance, HBox> liveDiagnosticCards = new IdentityHashMap<>();
    private final Map<String, HBox> liveSharedRows = new java.util.HashMap<>();

    public StateCenterView() {
        getStyleClass().add("state-center");
        dev.itsdropper.vanta.ui.ResponsiveLayout.bindPagePadding(this);
        setSpacing(VantaUI.spacing(5));

        PageHeader heading = new PageHeader(
                "State Center",
                "Understand what Vanta knows about every installed environment.",
                "page-title",
                "page-subtitle"
        );

        VBox heroText = new VBox(VantaUI.spacing(1), overallTitle, overallSubtitle);
        heroText.setMinWidth(0);
        overallTitle.getStyleClass().add("state-hero-title");
        overallSubtitle.getStyleClass().add("state-hero-subtitle");
        overallSubtitle.setWrapText(true);

        progress.setPrefWidth(220);
        progress.setPrefHeight(6);
        progress.getStyleClass().add("state-progress");

        progressLabel.getStyleClass().add("state-progress-label");
        VBox progressBox = new VBox(VantaUI.spacing(1), progressLabel, progress);

        FlowPane heroRow = new FlowPane(VantaUI.spacing(5), VantaUI.spacing(3), heroText, progressBox);
        heroRow.setAlignment(Pos.CENTER_LEFT);
        heroRow.setMaxWidth(Double.MAX_VALUE);

        StackPane hero = new StackPane(heroRow);
        hero.getStyleClass().add("state-hero");
        hero.setPadding(new Insets(VantaUI.spacing(5)));
        VantaUI.applySurface(hero, VantaUI.SurfaceRole.PANEL);

        refreshButton.getStyleClass().add("state-refresh-button");
        refreshButton.setAccessibleText(Localization.text("state.scanAccessible"));
        refreshButton.setOnAction(e -> refresh());

        Label sectionTitle = new Label(Localization.text("state.environments"));
        sectionTitle.getStyleClass().add("state-section-title");
        VantaUI.styleText(sectionTitle, VantaUI.TextRole.SECTION_TITLE);
        repairAllButton.getStyleClass().add("state-repair-button");
        repairAllButton.setAccessibleText("Rebuild all Vanta-managed installations and shared resources");
        repairAllButton.setOnAction(event -> repairEverything());
        HBox section = new HBox(VantaUI.spacing(2), sectionTitle, repairAllButton, refreshButton);
        section.setAlignment(Pos.CENTER_LEFT);

        instanceList.setFillWidth(true);
        instanceList.setPadding(new Insets(2));

        instanceScroll.getStyleClass().add("state-instance-scroll");
        instanceScroll.setFitToWidth(true);
        instanceScroll.setFitToHeight(false);
        instanceScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        instanceScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        instanceScroll.setPannable(true);
        instanceScroll.setFocusTraversable(false);
        VBox.setVgrow(instanceScroll, Priority.ALWAYS);

        VBox listCard = new VBox(instanceScroll);
        listCard.getStyleClass().add("state-list-card");
        listCard.setPadding(new Insets(VantaUI.spacing(3)));
        VantaUI.applySurface(listCard, VantaUI.SurfaceRole.PANEL);
        VBox.setVgrow(listCard, Priority.ALWAYS);

        Label sharedTitle = new Label(Localization.text("state.sharedResources"));
        sharedTitle.getStyleClass().add("state-section-title");
        VantaUI.styleText(sharedTitle, VantaUI.TextRole.SECTION_TITLE);
        Label diagnosticsTitle = new Label("Launch diagnostics");
        diagnosticsTitle.getStyleClass().add("state-section-title");
        VantaUI.styleText(diagnosticsTitle, VantaUI.TextRole.SECTION_TITLE);
        diagnosticList.setFillWidth(true);
        VBox diagnosticsCard = new VBox(VantaUI.spacing(3), diagnosticsTitle, diagnosticList);
        diagnosticsCard.getStyleClass().add("state-list-card");
        diagnosticsCard.setPadding(new Insets(VantaUI.spacing(4)));
        VantaUI.applySurface(diagnosticsCard, VantaUI.SurfaceRole.PANEL);

        VBox sharedCard = new VBox(VantaUI.spacing(3), sharedTitle, sharedList);
        sharedCard.getStyleClass().add("state-list-card");
        sharedCard.setPadding(new Insets(VantaUI.spacing(4)));
        VantaUI.applySurface(sharedCard, VantaUI.SurfaceRole.PANEL);

        getChildren().addAll(heading, hero, section, listCard, diagnosticsCard, sharedCard);

        if (LauncherSettings.isAnimationsEnabled()) {
            AnimationUtils.slideFadeVertical(heading, 12);
            AnimationUtils.slideFadeVertical(hero, 16);
            AnimationUtils.slideFadeVertical(section, 12);
            AnimationUtils.slideFadeVertical(listCard, 18);
        }

        // Before the first scan the lists show guidance instead of a blank box.
        prepareScreenshotPreview();
    }

    /** Render a stable preview without scanning any user data or touching disk. */
    public void prepareScreenshotPreview() {
        overallTitle.setText(Localization.text("state.ready"));
        overallSubtitle.setText(Localization.text("state.scanHelp"));
        progress.setProgress(0);
        refreshButton.setDisable(false);
        refreshButton.setText(Localization.text("state.scanNow"));

        instanceList.setAlignment(Pos.CENTER);
        instanceList.setFillWidth(true);
        instanceScroll.setFitToHeight(true);
        Button scanAction = new Button(Localization.text("state.scanNow"));
        scanAction.getStyleClass().add("vanta-button-primary");
        scanAction.setOnAction(e -> refresh());
        instanceList.getChildren().setAll(new EmptyState(
                "⌁",
                "Environment health",
                "No scan results yet",
                "Run a scan to inspect installed instances, missing files, configuration drift and repairable issues.",
                scanAction
        ));
        diagnosticList.setAlignment(Pos.CENTER);
        diagnosticList.getChildren().setAll(new EmptyState("⌕", "Launch diagnostics", "No diagnostic results yet",
                "Read-only checks of Minecraft metadata, runtime files, loader components and Java requirements appear here after a scan."));
        sharedList.setAlignment(Pos.CENTER);
        sharedList.getChildren().setAll(new EmptyState(
                "◇",
                Localization.text("state.sharedResources"),
                "Shared resources are ready to inspect",
                "Libraries, assets and other shared files appear here after the first environment scan."
        ));
    }

    @Override
    public void onShown() {
        if (LauncherSettings.isStateScanOnOpenEnabled()) {
            refresh();
        }
    }

    public void refresh() {
        if (!scanning.compareAndSet(false, true)) {
            return;
        }

        long generation = ++scanGeneration;
        refreshButton.setDisable(true);
        repairAllButton.setDisable(true);
        refreshButton.setText(Localization.text("state.scanning"));
        animateRefreshButton(true);
        overallTitle.setText(Localization.text("state.scanning"));
        overallSubtitle.setText(Localization.text("state.parallelStarting"));
        progressLabel.setText(Localization.text("state.scanProgress"));
        progress.setProgress(0);
        instanceList.setAlignment(Pos.TOP_LEFT);
        instanceScroll.setFitToHeight(false);
        sharedList.setAlignment(Pos.TOP_LEFT);
        instanceList.getChildren().clear();
        sharedList.getChildren().clear();
        diagnosticList.getChildren().clear();
        liveInstanceCards.clear();
        liveDiagnosticCards.clear();
        liveSharedRows.clear();

        UiExecutor.shared().execute(() -> {
            try {
                startParallelScan(generation);
            } catch (Throwable failure) {
                failure.printStackTrace();
                UiExecutor.shared().dispatchToUi(
                        () -> failScan(generation, "The State scanner stopped unexpectedly.")
                );
            }
        });
    }

    private void startParallelScan(long generation) {
        final List<Instance> instances;

        try {
            instances = InstanceManager.discoverInstances();
        } catch (Throwable ex) {
            ex.printStackTrace();
            UiExecutor.shared().dispatchToUi(() -> failScan(generation, "Vanta could not discover the installed environments."));
            return;
        }

        final int totalTasks = instances.size() + 2;
        final int workers = Math.max(
                1,
                Math.min(
                        LauncherSettings.getStateScanWorkers(),
                        Math.min(Math.max(1, totalTasks), UiExecutor.shared().parallelism())
                )
        );
        final java.util.concurrent.atomic.AtomicInteger completed = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger healthy = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger attention = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger broken = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.Set<String> brokenThings =
                java.util.Collections.synchronizedSet(new java.util.LinkedHashSet<>());

        UiExecutor.shared().dispatchToUi(() -> {
            if (generation != scanGeneration) return;

            for (Instance instance : instances) {
                HBox card = createScanningCard(instance);
                liveInstanceCards.put(instance, card);
                instanceList.getChildren().add(card);
            }

            addSharedPlaceholder("Libraries");
            addSharedPlaceholder("Assets");

            overallSubtitle.setText(
                    totalTasks + " scan tasks queued • " + workers + " workers active"
            );

            dev.itsdropper.vanta.ui.components.NotificationManager manager =
                    dev.itsdropper.vanta.ui.components.NotificationManager.getGlobal();
            if (manager != null) {
                manager.showProgress(
                        "State scan",
                        "0/" + totalTasks + " complete • " + workers + " workers active"
                );
                manager.setProgress(0);
            }
        });

        for (Instance instance : instances) {
            UiExecutor.shared().execute(() -> {
                InstanceState state;
                try {
                    state = InstanceStateEngine.inspect(instance, workers);
                } catch (Throwable ex) {
                    ex.printStackTrace();
                    state = new InstanceState(
                            InstanceState.Level.BROKEN,
                            Localization.text("state.scanFailed"),
                            "Vanta could not inspect this environment.",
                            0, 1, 0, 0, ""
                    );
                }

                final InstanceState finalState = state;
                EnvironmentDiagnosticService.Report diagnosticReport = null;
                try {
                    diagnosticReport = environmentDiagnosticService.inspect(instance);
                } catch (Throwable diagnosticFailure) {
                    System.err.println("[State Center] Diagnostic inspection failed for "
                            + safe(instance.getName(), "instance") + ": " + describeFailure(diagnosticFailure));
                }
                final EnvironmentDiagnosticService.Report finalDiagnosticReport = diagnosticReport;
                UiExecutor.shared().dispatchToUi(() -> {
                    if (generation != scanGeneration) return;
                    replaceInstanceCard(instance, finalState);
                    if (finalDiagnosticReport != null) replaceDiagnosticCard(instance, finalDiagnosticReport);
                    updateLiveSummary(instances.size(), healthy.get(), attention.get(), broken.get(),
                            completed.get(), totalTasks, brokenThings);
                });

                int done = completed.incrementAndGet();
                if (state.isHealthy()) healthy.incrementAndGet();
                else if (state.getLevel() == InstanceState.Level.ATTENTION) attention.incrementAndGet();
                else {
                    broken.incrementAndGet();
                    brokenThings.add(instance.getName());
                }

                updateScanProgress(generation, done, totalTasks, workers,
                        healthy.get(), attention.get(), broken.get(), instance.getName(), brokenThings);
                maybeFinishParallelScan(
                        generation, done, totalTasks, instances,
                        healthy, attention, broken, brokenThings
                );
            });
        }

        UiExecutor.shared().execute(() -> {
            SharedState state = InstanceStateEngine.inspectShared(
                    "Libraries",
                    dev.itsdropper.vanta.launcher.MinecraftLocator.getLibrariesDirectory(),
                    true,
                    workers
            );
            if (state.getLevel() == SharedState.Level.BROKEN) {
                broken.incrementAndGet();
                brokenThings.add("Libraries");
            } else if (state.getLevel() == SharedState.Level.ATTENTION) {
                attention.incrementAndGet();
            } else {
                healthy.incrementAndGet();
            }

            int done = completed.incrementAndGet();

            final SharedState finalState = state;
            UiExecutor.shared().dispatchToUi(() -> {
                if (generation != scanGeneration) return;
                replaceSharedRow(finalState);
            });

            updateScanProgress(generation, done, totalTasks, workers,
                    healthy.get(), attention.get(), broken.get(), "Libraries", brokenThings);
            maybeFinishParallelScan(
                        generation, done, totalTasks, instances,
                        healthy, attention, broken, brokenThings
                );
        });

        UiExecutor.shared().execute(() -> {
            SharedState state = InstanceStateEngine.inspectShared(
                    "Assets",
                    dev.itsdropper.vanta.launcher.MinecraftLocator.getVantaDirectory().resolve("assets"),
                    false,
                    workers
            );
            if (state.getLevel() == SharedState.Level.BROKEN) {
                broken.incrementAndGet();
                brokenThings.add("Assets");
            } else if (state.getLevel() == SharedState.Level.ATTENTION) {
                attention.incrementAndGet();
            } else {
                healthy.incrementAndGet();
            }

            int done = completed.incrementAndGet();

            final SharedState finalState = state;
            UiExecutor.shared().dispatchToUi(() -> {
                if (generation != scanGeneration) return;
                replaceSharedRow(finalState);
            });

            updateScanProgress(generation, done, totalTasks, workers,
                    healthy.get(), attention.get(), broken.get(), "Assets", brokenThings);
            maybeFinishParallelScan(
                        generation, done, totalTasks, instances,
                        healthy, attention, broken, brokenThings
                );
        });
    }

    private void maybeFinishParallelScan(
            long generation,
            int done,
            int total,
            List<Instance> instances,
            java.util.concurrent.atomic.AtomicInteger healthy,
            java.util.concurrent.atomic.AtomicInteger attention,
            java.util.concurrent.atomic.AtomicInteger broken,
            java.util.Set<String> brokenThings
    ) {
        if (done != total) {
            return;
        }

        UiExecutor.shared().dispatchToUi(() -> {
            if (generation != scanGeneration) return;

            progressLabel.setText(Localization.text("state.health"));
            progress.setProgress(instances.isEmpty()
                    ? 1.0
                    : (double) healthy.get() / instances.size());

            if (instances.isEmpty()) {
                overallTitle.setText(Localization.text("state.noEnvironments"));
                overallSubtitle.setText(
                        Localization.text("state.sharedScanned")
                );
            } else {
                int affected = attention.get() + broken.get();
                overallTitle.setText(
                        affected == 0
                                ? "ALL SYSTEMS HEALTHY"
                                : affected + " ENVIRONMENT" + (affected == 1 ? "" : "S") + " NEED ATTENTION"
                );
                overallSubtitle.setText(
                        broken.get() == 0
                                ? healthy.get() + " healthy  •  " + attention.get() + " attention"
                                : broken.get() + " broken: " + String.join(", ", brokenThings)
                );
            }

            dev.itsdropper.vanta.ui.components.NotificationManager manager =
                    dev.itsdropper.vanta.ui.components.NotificationManager.getGlobal();
            if (manager != null) {
                manager.setProgress(1.0);
                manager.success(
                        "State scan complete",
                        total + "/" + total + " checks complete • "
                                + healthy.get() + " healthy • "
                                + attention.get() + " attention • "
                                + broken.get() + " broken"
                );
            }

            scanning.set(false);
            refreshButton.setDisable(false);
            repairAllButton.setDisable(false);
            refreshButton.setText(Localization.text("state.scanAgain"));
            animateRefreshButton(false);
        });
    }

    private void updateScanProgress(
            long generation,
            int done,
            int total,
            int workers,
            int healthy,
            int attention,
            int broken,
            String completedName,
            java.util.Set<String> brokenThings
    ) {
        double fraction = total == 0 ? 1.0 : (double) done / total;

        UiExecutor.shared().dispatchToUi(() -> {
            if (generation != scanGeneration) return;

            progress.setProgress(fraction);
            overallSubtitle.setText(
                    done + "/" + total + " complete • "
                            + healthy + " healthy • "
                            + attention + " attention • "
                            + broken + " broken"
            );
            if (broken > 0) {
                overallSubtitle.setText(
                        broken + " broken: " + String.join(", ", brokenThings)
                );
            }

            dev.itsdropper.vanta.ui.components.NotificationManager manager =
                    dev.itsdropper.vanta.ui.components.NotificationManager.getGlobal();
            if (manager != null) {
                manager.updateProgress(
                        done + "/" + total + " complete • finished " + safe(completedName, "task")
                                + " • " + workers + " workers"
                );
                manager.setProgress(fraction);
            }
        });
    }

    private void updateLiveSummary(
            int instanceCount,
            int healthy,
            int attention,
            int broken,
            int done,
            int total,
            java.util.Set<String> brokenThings
    ) {
        if (done < total) {
            overallSubtitle.setText(
                    done + "/" + total + " complete • "
                            + healthy + " healthy • "
                            + attention + " attention • "
                            + broken + " broken"
            );
        }
    }

    private void failScan(long generation, String message) {
        if (generation != scanGeneration) {
            return;
        }

        overallTitle.setText(Localization.text("state.scanFailed"));
        overallSubtitle.setText(message);
        progressLabel.setText(Localization.text("state.scanProgress"));
        progress.setProgress(0);
        scanning.set(false);
        refreshButton.setDisable(false);
        repairAllButton.setDisable(false);
        refreshButton.setText(Localization.text("state.scanAgain"));
        animateRefreshButton(false);

        dev.itsdropper.vanta.ui.components.NotificationManager manager =
                dev.itsdropper.vanta.ui.components.NotificationManager.getGlobal();
        if (manager != null) {
            manager.error("State scan failed", message);
        }
    }

    private HBox createScanningCard(Instance instance) {
        HBox card = new HBox(VantaUI.spacing(4));
        card.getStyleClass().add("state-card");
        card.setAlignment(Pos.CENTER_LEFT);
        card.setPadding(new Insets(VantaUI.spacing(4)));
        VantaUI.applySurface(card, VantaUI.SurfaceRole.CARD);

        StackPane icon = new StackPane(IconView.create(IconView.Type.REFRESH, 22));
        icon.getStyleClass().add("state-instance-icon");
        icon.getStyleClass().add("state-icon-attention");

        VBox text = new VBox(5);
        Label name = new Label(safe(instance.getName(), "Unnamed instance"));
        name.getStyleClass().add("state-instance-name");
        Label detail = new Label(
                safe(instance.getMinecraftVersion(), "Unknown version")
                        + "  •  " + safe(instance.getDisplayLoader(), "Unknown loader")
        );
        detail.getStyleClass().add("state-instance-detail");
        Label summary = new Label(Localization.text("state.scanningShort"));
        summary.getStyleClass().add("state-instance-summary");
        text.getChildren().addAll(name, detail, summary);
        HBox.setHgrow(text, Priority.ALWAYS);

        Label status = new Label(Localization.text("state.scanningUpper"));
        status.getStyleClass().add("state-status-attention");
        Label stats = new Label(Localization.text("state.waitingWorker"));
        stats.getStyleClass().add("state-stats");

        VBox right = new VBox(5, status, stats);
        right.setAlignment(Pos.CENTER_RIGHT);

        card.getChildren().addAll(icon, text, right);
        return card;
    }

    private void replaceInstanceCard(Instance instance, InstanceState state) {
        HBox replacement = createStateCard(instance, state);
        HBox old = liveInstanceCards.get(instance);
        if (old == null) {
            instanceList.getChildren().add(replacement);
            liveInstanceCards.put(instance, replacement);
            return;
        }

        int index = instanceList.getChildren().indexOf(old);
        if (index >= 0) {
            instanceList.getChildren().set(index, replacement);
        }
        liveInstanceCards.put(instance, replacement);

        if (LauncherSettings.isAnimationsEnabled()) {
            AnimationUtils.slideFadeVertical(replacement, 8);
        }
    }

    private void addSharedPlaceholder(String name) {
        HBox row = createSharedRow(name, null);
        liveSharedRows.put(name, row);
        sharedList.getChildren().add(row);
    }

    private void replaceSharedRow(SharedState state) {
        HBox replacement = createSharedRow(state.getName(), state);
        HBox old = liveSharedRows.get(state.getName());
        if (old == null) {
            sharedList.getChildren().add(replacement);
        } else {
            int index = sharedList.getChildren().indexOf(old);
            if (index >= 0) {
                sharedList.getChildren().set(index, replacement);
            }
        }
        liveSharedRows.put(state.getName(), replacement);
    }

    private HBox createSharedRow(String name, SharedState state) {
        HBox row = new HBox(VantaUI.spacing(3));
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("state-shared-row");
        VantaUI.applySurface(row, VantaUI.SurfaceRole.CARD);

        StackPane icon = new StackPane(IconView.create(
                "Libraries".equals(name) ? IconView.Type.PACKAGE : IconView.Type.FOLDER, 20));
        icon.getStyleClass().add("state-shared-icon");

        VBox text = new VBox(3);
        Label nameLabel = new Label(name);
        nameLabel.getStyleClass().add("state-shared-name");
        Label summary = new Label(
                state == null ? "Waiting for a State worker..." : state.getSummary()
        );
        summary.getStyleClass().add("state-shared-summary");
        text.getChildren().addAll(nameLabel, summary);
        HBox.setHgrow(text, Priority.ALWAYS);

        Label count = new Label(
                state == null ? "WAITING" : state.getFiles() + " files"
        );
        count.getStyleClass().add("state-shared-count");

        Label status = new Label(
                state == null ? Localization.text("state.scanningUpper") : state.getLevel().name()
        );
        status.getStyleClass().add(
                state == null
                        ? "state-shared-attention"
                        : "state-shared-" + state.getLevel().name().toLowerCase()
        );

        VBox right = new VBox(6);
        right.setAlignment(Pos.CENTER_RIGHT);

        if (state != null
                && state.getLevel() != SharedState.Level.HEALTHY) {
            Button repair = new Button(Localization.text("repair.action"));
            repair.getStyleClass().add("state-repair-button");
            repair.setFocusTraversable(false);
            repair.setOnAction(event -> repairSharedResource(name, repair));
            right.getChildren().add(repair);
        }

        right.getChildren().addAll(count, status);
        row.getChildren().addAll(icon, text, right);
        return row;
    }

    /**
     * Explicitly rebuild every Vanta-managed instance and the launcher's
     * shared libraries/assets, even when the latest scan reports them healthy.
     */
    private void repairEverything() {
        if (scanning.get()) return;

        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION);
        confirmation.setTitle("Repair Vanta installations");
        confirmation.setHeaderText("Rebuild all managed installations?");
        confirmation.setContentText(
                "Vanta will reinstall managed Minecraft and loader files for every recoverable instance, including interrupted installs with intact metadata. "
                        + "then rebuild shared libraries and assets. Mods, configs, saves, "
                        + "screenshots and resource packs are not intentionally removed. Directories with missing or unreadable instance metadata will be reported rather than guessed. "
                        + "This requires network access and can take some time."
        );
        if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        if (!scanning.compareAndSet(false, true)) return;

        long generation = ++scanGeneration;
        refreshButton.setDisable(true);
        repairAllButton.setDisable(true);
        repairAllButton.setText(Localization.text("state.repairing"));
        overallTitle.setText("REPAIRING VANTA");
        overallSubtitle.setText("Rebuilding every managed instance and shared resource…");

        UiExecutor.shared().execute(() -> {
            List<String> failures = new java.util.ArrayList<>();
            int repaired = 0;
            List<Instance> instances;
            try {
                instances = InstanceManager.discoverRepairableInstances(failures::add);
            } catch (Throwable discoveryFailure) {
                failures.add("Instance discovery: " + describeFailure(discoveryFailure));
                instances = List.of();
            }

            List<Instance> refreshedInstances = new java.util.ArrayList<>();
            for (Instance instance : instances) {
                try {
                    refreshedInstances.add(InstanceRepairService.repair(instance));
                    repaired++;
                } catch (Throwable failure) {
                    refreshedInstances.add(instance);
                    failures.add(safe(instance.getName(), "Instance") + ": " + describeFailure(failure));
                }
            }

            try {
                SharedResourceRepairService.repair(refreshedInstances, true, true);
            } catch (Throwable failure) {
                failures.add("Shared libraries/assets: " + describeFailure(failure));
            }

            final int repairedCount = repaired;
            final int total = instances.size();
            final List<String> failed = List.copyOf(failures);
            UiExecutor.shared().dispatchToUi(() -> {
                if (generation != scanGeneration) return;
                scanning.set(false);
                repairAllButton.setText("Repair all");
                repairAllButton.setDisable(false);
                refreshButton.setDisable(false);
                NotificationManager manager = NotificationManager.getGlobal();
                if (manager != null) {
                    if (failed.isEmpty()) {
                        manager.success("Vanta repair complete",
                                repairedCount + " instance(s), shared libraries and assets were rebuilt.");
                    } else {
                        manager.error("Vanta repair partially completed",
                                repairedCount + "/" + total + " instances repaired. "
                                        + String.join(" | ", failed));
                    }
                }
                refresh();
            });
        });
    }

    private static String describeFailure(Throwable failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank()
                ? failure.getClass().getSimpleName()
                : message;
    }

    private void repairSharedResource(String name, Button button) {
        if (!confirmSharedRepair(name)) return;
        button.setDisable(true);
        button.setText(Localization.text("state.repairing"));

        UiExecutor.shared().execute(() -> {
            try {
                List<Instance> instances = InstanceManager.discoverInstances();
                boolean libraries = "Libraries".equals(name);
                boolean assets = "Assets".equals(name);

                SharedResourceRepairService.repair(instances, libraries, assets);

                SharedState repaired = libraries
                        ? InstanceStateEngine.inspectShared(
                                "Libraries",
                                dev.itsdropper.vanta.launcher.MinecraftLocator.getLibrariesDirectory(),
                                true,
                                LauncherSettings.getStateScanWorkers())
                        : InstanceStateEngine.inspectShared(
                                "Assets",
                                dev.itsdropper.vanta.launcher.MinecraftLocator.getVantaDirectory().resolve("assets"),
                                false,
                                LauncherSettings.getStateScanWorkers());

                UiExecutor.shared().dispatchToUi(() -> {
                    replaceSharedRow(repaired);
                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) {
                        manager.success("Shared resource repair complete",
                                name + " was repaired and rescanned.");
                    }
                });
            } catch (Throwable ex) {
                ex.printStackTrace();
                UiExecutor.shared().dispatchToUi(() -> {
                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) {
                        manager.error("Shared resource repair failed",
                                name + ": " + (ex.getMessage() == null
                                        ? ex.getClass().getSimpleName()
                                        : ex.getMessage()));
                    }
                    button.setDisable(false);
                    button.setText(Localization.text("repair.action"));
                });
            }
        });
    }

    private void repairInstanceManually(Instance instance, Button button) {
        if (!confirmInstanceRepair(instance)) return;
        button.setDisable(true);
        button.setText(Localization.text("state.repairing"));

        markInstanceRepairing(instance);

        UiExecutor.shared().execute(() -> {
            try {
                Instance repairedInstance = InstanceRepairService.repair(instance);
                InstanceState repaired = InstanceStateEngine.inspect(repairedInstance);
                EnvironmentDiagnosticService.Report repairedDiagnostics =
                        environmentDiagnosticService.inspect(repairedInstance);

                UiExecutor.shared().dispatchToUi(() -> {
                    replaceInstanceCard(repairedInstance, repaired);
                    replaceDiagnosticCard(instance, repairedDiagnostics);
                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) {
                        manager.success(
                                "State repair complete",
                                safe(instance.getName(), "Instance") + " was repaired and rescanned."
                        );
                    }
                });
            } catch (Throwable ex) {
                ex.printStackTrace();
                UiExecutor.shared().dispatchToUi(() -> {
                    InstanceState failedState = new InstanceState(
                            InstanceState.Level.BROKEN,
                            "REPAIR FAILED",
                            ex.getMessage() == null ? "Vanta could not repair this installation." : ex.getMessage(),
                            0, 1, 0, 0, ""
                    );
                    replaceInstanceCard(instance, failedState);

                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) {
                        manager.error(
                                "State repair failed",
                                safe(instance.getName(), "Instance") + ": "
                                        + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage())
                        );
                    }
                });
            }
        });
    }

    private void markInstanceRepairing(Instance instance) {
        HBox old = liveInstanceCards.get(instance);
        if (old == null) return;

        int index = instanceList.getChildren().indexOf(old);
        if (index < 0) return;

        HBox card = new HBox(16);
        card.getStyleClass().add("state-card");
        card.setAlignment(Pos.CENTER_LEFT);
        card.setPadding(new Insets(16));

        StackPane icon = new StackPane(IconView.create(IconView.Type.REFRESH, 22));
        icon.getStyleClass().addAll("state-instance-icon", "state-icon-attention");

        VBox text = new VBox(5);
        Label name = new Label(safe(instance.getName(), "Unnamed instance"));
        name.getStyleClass().add("state-instance-name");
        Label detail = new Label(Localization.text("state.repairingDescription"));
        detail.getStyleClass().add("state-instance-summary");
        text.getChildren().addAll(name, detail);
        HBox.setHgrow(text, Priority.ALWAYS);

        Label status = new Label(Localization.text("state.repairingUpper"));
        status.getStyleClass().add("state-status-attention");
        card.getChildren().addAll(icon, text, status);

        instanceList.getChildren().set(index, card);
        liveInstanceCards.put(instance, card);
    }

    private void showRepairFailure(Instance instance, Throwable failure) {
        NotificationManager manager = NotificationManager.getGlobal();
        if (manager != null) {
            manager.error(
                    "State repair failed",
                    safe(instance.getName(), "Instance") + ": "
                            + (failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage())
            );
        }
    }

    private HBox createStateCard(Instance instance, InstanceState state) {
        HBox card = new HBox(16);
        card.getStyleClass().add("state-card");
        card.setAlignment(Pos.CENTER_LEFT);
        card.setPadding(new Insets(16));

        StackPane icon = new StackPane();
        icon.getStyleClass().add("state-instance-icon");
        if ("CUSTOM".equalsIgnoreCase(instance.getIcon())
                && instance.getDirectory().resolve("icon.png").toFile().isFile()) {
            ImageView customIcon = new ImageView(new Image(
                    instance.getDirectory().resolve("icon.png").toUri().toString(), 28, 28, true, true));
            customIcon.setFitWidth(28);
            customIcon.setFitHeight(28);
            customIcon.setPreserveRatio(true);
            icon.getChildren().add(customIcon);
        } else {
            icon.getChildren().add(InstanceCard.createIconGraphic(instance.getIcon(), 28));
        }
        icon.getStyleClass().add("state-icon-" + state.getLevel().name().toLowerCase());

        VBox text = new VBox(5);
        Label name = new Label(safe(instance.getName(), "Unnamed instance"));
        name.getStyleClass().add("state-instance-name");
        Label detail = new Label(safe(instance.getMinecraftVersion(), "Unknown version")
                + "  •  " + safe(instance.getDisplayLoader(), "Unknown loader"));
        detail.getStyleClass().add("state-instance-detail");
        Label summary = new Label(safe(state.getSummary(), "No diagnostic summary."));
        summary.getStyleClass().add("state-instance-summary");
        Label fingerprint = new Label(Localization.text("state.prefix") + safe(state.getFingerprint(), ""));
        fingerprint.getStyleClass().add("state-fingerprint");

        text.getChildren().addAll(name, detail, summary, fingerprint);
        HBox.setHgrow(text, Priority.ALWAYS);

        Label status = new Label(state.getTitle());
        status.getStyleClass().add("state-status-" + state.getLevel().name().toLowerCase());
        Label stats = new Label(state.getChecksPassed() + "/" + state.getChecksTotal()
                + " checks  •  " + state.getMods() + " mods  •  " + state.getConfigs() + " configs");
        stats.getStyleClass().add("state-stats");

        VBox right = new VBox(6);
        right.setAlignment(Pos.CENTER_RIGHT);

        if (state.getLevel() != InstanceState.Level.HEALTHY) {
            Button repair = new Button(Localization.text("repair.action"));
            repair.getStyleClass().add("state-repair-button");
            repair.setFocusTraversable(false);
            repair.setOnAction(event -> repairInstanceManually(instance, repair));
            right.getChildren().add(repair);
        }

        Label baselineState = new Label(
                environmentLockfileService.hasBaseline(instance)
                        ? Localization.text("state.baselineSaved")
                        : "NO BASELINE"
        );
        baselineState.getStyleClass().add("state-environment-baseline");

        Button captureBaseline = new Button(
                environmentLockfileService.hasBaseline(instance)
                        ? Localization.text("state.updateBaseline")
                        : "SAVE BASELINE"
        );
        captureBaseline.getStyleClass().add("state-environment-button");
        captureBaseline.setFocusTraversable(false);

        Button compareEnvironment = new Button(Localization.text("state.checkDrift"));
        compareEnvironment.getStyleClass().add("state-environment-button");
        compareEnvironment.setFocusTraversable(false);
        compareEnvironment.setDisable(!environmentLockfileService.hasBaseline(instance));

        captureBaseline.setOnAction(event -> captureEnvironmentBaseline(
                instance, captureBaseline, compareEnvironment, baselineState
        ));
        compareEnvironment.setOnAction(event -> compareEnvironmentBaseline(
                instance, captureBaseline, compareEnvironment
        ));

        HBox environmentActions = new HBox(6, captureBaseline, compareEnvironment);
        environmentActions.setAlignment(Pos.CENTER_RIGHT);
        right.getChildren().addAll(status, stats, baselineState, environmentActions);
        card.getChildren().addAll(icon, text, right);
        return card;
    }

    private void replaceDiagnosticCard(Instance instance, EnvironmentDiagnosticService.Report report) {
        HBox card = new HBox(VantaUI.spacing(3));
        card.getStyleClass().add("state-card");
        card.setAlignment(Pos.CENTER_LEFT);
        card.setPadding(new Insets(VantaUI.spacing(3)));
        VantaUI.applySurface(card, VantaUI.SurfaceRole.CARD);

        VBox text = new VBox(4);
        Label name = new Label(safe(instance.getName(), "Unnamed instance"));
        name.getStyleClass().add("state-instance-name");
        long errors = report.count(EnvironmentDiagnosticService.Severity.ERROR);
        long warnings = report.count(EnvironmentDiagnosticService.Severity.WARNING);
        long info = report.count(EnvironmentDiagnosticService.Severity.INFO);
        Label summary = new Label(errors + " errors  •  " + warnings + " warnings  •  " + info + " informational");
        summary.getStyleClass().add("state-instance-summary");
        Label status = new Label(errors == 0 ? "NO LAUNCH BLOCKERS" : "LAUNCH ISSUES DETECTED");
        status.getStyleClass().add(errors == 0 ? "state-status-healthy" : "state-status-broken");
        text.getChildren().addAll(name, summary, status);
        HBox.setHgrow(text, Priority.ALWAYS);

        Button review = new Button("Review findings");
        review.getStyleClass().add("state-environment-button");
        review.setOnAction(event -> showEnvironmentDiagnostics(instance, report));
        card.getChildren().addAll(text, review);
        HBox previous = liveDiagnosticCards.put(instance, card);
        if (previous == null) {
            diagnosticList.getChildren().add(card);
        } else {
            int index = diagnosticList.getChildren().indexOf(previous);
            if (index >= 0) diagnosticList.getChildren().set(index, card);
        }
    }

    private void showEnvironmentDiagnostics(Instance instance, EnvironmentDiagnosticService.Report report) {
        Alert alert = new Alert(report.isHealthy() ? Alert.AlertType.INFORMATION : Alert.AlertType.WARNING);
        alert.setTitle("Launch diagnostics");
        alert.setHeaderText(safe(instance.getName(), "Instance") + " • "
                + report.count(EnvironmentDiagnosticService.Severity.ERROR) + " error(s), "
                + report.count(EnvironmentDiagnosticService.Severity.WARNING) + " warning(s)");
        alert.setContentText("Read-only inspection at " + report.checkedAt() + ". No files were modified.");
        String details = report.diagnostics().stream().map(item ->
                "[" + item.severity() + "] " + item.code() + "\n" + item.message()
                        + "\nRepairable by Vanta: " + (item.repairable() ? "yes" : "no")
        ).collect(java.util.stream.Collectors.joining("\n\n"));
        TextArea area = new TextArea(details.isBlank() ? "No findings." : details);
        area.setEditable(false);
        area.setWrapText(true);
        area.setPrefColumnCount(76);
        area.setPrefRowCount(Math.min(20, Math.max(5, report.diagnostics().size() * 3)));
        alert.getDialogPane().setExpandableContent(area);

        boolean hasRepairableError = report.diagnostics().stream().anyMatch(item ->
                item.severity() == EnvironmentDiagnosticService.Severity.ERROR && item.repairable());
        ButtonType repairAction = new ButtonType("Review repair…", ButtonBar.ButtonData.OTHER);
        if (hasRepairableError) alert.getButtonTypes().add(repairAction);
        alert.showAndWait().ifPresent(result -> {
            if (result == repairAction) {
                Button repairButton = new Button("Repair");
                repairInstanceManually(instance, repairButton);
            }
        });
    }

    private boolean confirmInstanceRepair(Instance instance) {
        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION);
        confirmation.setTitle("Review instance repair");
        confirmation.setHeaderText("Repair " + safe(instance.getName(), "this instance") + "?");
        confirmation.setContentText(
                "Repair reinstalls Vanta-managed Minecraft and loader runtime files (client, libraries, "
                        + "natives, assets and supported loader metadata). Before writing, Vanta creates "
                        + "a verified recovery point for mods, configs, resource packs, shader packs and "
                        + "loader profiles, plus a metadata rollback snapshot. Worlds and screenshots are "
                        + "not part of that recovery point. User content is not intentionally removed. "
                        + "This operation may download files and require network access."
        );
        return confirmation.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private boolean confirmSharedRepair(String name) {
        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION);
        confirmation.setTitle("Review shared-resource repair");
        confirmation.setHeaderText("Rebuild " + name + "?");
        confirmation.setContentText("Vanta will verify and download launcher-managed shared "
                + name.toLowerCase(java.util.Locale.ROOT) + ". This changes the shared cache used by instances; "
                + "no instance worlds, mods or configuration files are targeted. Network access may be required.");
        return confirmation.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private void captureEnvironmentBaseline(
            Instance instance,
            Button captureButton,
            Button compareButton,
            Label baselineState
    ) {
        captureButton.setDisable(true);
        compareButton.setDisable(true);
        captureButton.setText(Localization.text("state.saving"));

        UiExecutor.shared().execute(() -> {
            try {
                environmentLockfileService.write(instance);
                recordEnvironmentActivity(instance,
                        LaunchHistoryRepository.Outcome.ENVIRONMENT_BASELINE_SAVED,
                        "Saved environment baseline for future drift checks");
                UiExecutor.shared().dispatchToUi(() -> {
                    captureButton.setDisable(false);
                    captureButton.setText(Localization.text("state.updateBaseline"));
                    compareButton.setDisable(false);
                    baselineState.setText(Localization.text("state.baselineSaved"));
                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) {
                        manager.success(
                                "Environment baseline saved",
                                safe(instance.getName(), "Instance")
                                        + " can now be checked for changes."
                        );
                    }
                });
            } catch (Throwable failure) {
                UiExecutor.shared().dispatchToUi(() -> {
                    captureButton.setDisable(false);
                    boolean baselineExists = environmentLockfileService.hasBaseline(instance);
                    captureButton.setText(baselineExists ? Localization.text("state.updateBaseline") : "SAVE BASELINE");
                    compareButton.setDisable(!baselineExists);
                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) {
                        manager.error(
                                "Could not save environment baseline",
                                failure.getMessage() == null
                                        ? failure.getClass().getSimpleName()
                                        : failure.getMessage()
                        );
                    }
                });
            }
        });
    }

    private void compareEnvironmentBaseline(
            Instance instance,
            Button captureButton,
            Button compareButton
    ) {
        captureButton.setDisable(true);
        compareButton.setDisable(true);
        compareButton.setText(Localization.text("state.checking"));

        UiExecutor.shared().execute(() -> {
            try {
                EnvironmentLockfile baseline = environmentLockfileService.readBaseline(instance);
                EnvironmentDriftReport report = environmentLockfileService.compare(instance, baseline);
                recordEnvironmentActivity(instance,
                        report.isClean()
                                ? LaunchHistoryRepository.Outcome.ENVIRONMENT_CHECK_CLEAN
                                : LaunchHistoryRepository.Outcome.ENVIRONMENT_DRIFT_DETECTED,
                        report.isClean()
                                ? "Environment matches its saved baseline"
                                : "Detected " + report.changes().size() + " environment changes against baseline");
                UiExecutor.shared().dispatchToUi(() -> {
                    captureButton.setDisable(false);
                    compareButton.setDisable(false);
                    compareButton.setText(Localization.text("state.checkDrift"));
                    showEnvironmentDrift(instance, report);
                });
            } catch (Throwable failure) {
                UiExecutor.shared().dispatchToUi(() -> {
                    captureButton.setDisable(false);
                    compareButton.setDisable(!environmentLockfileService.hasBaseline(instance));
                    compareButton.setText(Localization.text("state.checkDrift"));
                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) {
                        manager.error(
                                "Environment comparison failed",
                                failure.getMessage() == null
                                        ? failure.getClass().getSimpleName()
                                        : failure.getMessage()
                        );
                    }
                });
            }
        });
    }

    private static void recordEnvironmentActivity(
            Instance instance,
            LaunchHistoryRepository.Outcome outcome,
            String message
    ) {
        try {
            new LaunchHistoryRepository().recordActivity(instance, outcome, message);
        } catch (java.io.IOException | RuntimeException failure) {
            // Timeline persistence is ancillary; it must never make a successful
            // baseline capture or read-only drift check appear to have failed.
            System.err.println("[Vanta Timeline] Could not record environment activity: "
                    + failure.getClass().getSimpleName());
        }
    }

    private void showEnvironmentDrift(Instance instance, EnvironmentDriftReport report) {
        Alert alert = new Alert(
                report.isClean() ? Alert.AlertType.INFORMATION : Alert.AlertType.WARNING
        );
        alert.setTitle(Localization.text("state.environmentComparison"));
        alert.setHeaderText(
                report.isClean()
                        ? "Environment matches its saved baseline"
                        : report.changes().size() + " environment change"
                                + (report.changes().size() == 1 ? "" : "s") + " detected"
        );
        alert.setContentText(
                safe(instance.getName(), "Instance")
                        + " • baseline captured " + report.baselineGeneratedAt()
                        + "\nCurrent scan " + report.observedAt()
                        + "\n\nThis comparison is read-only. No instance files were changed."
        );

        String details = report.isClean()
                ? "No differences were found in the Minecraft version, loader identity, required Java version, mods, resource packs, shader packs, or tracked configuration files."
                : report.changes().stream()
                        .map(change -> {
                            StringBuilder line = new StringBuilder(change.type().name())
                                    .append(": ").append(change.description());
                            if (change.filename() != null) {
                                line.append("\n  File: ").append(change.filename());
                            }
                            if (change.expectedSha256() != null) {
                                line.append("\n  Expected SHA-256: ").append(change.expectedSha256());
                            }
                            if (change.actualSha256() != null) {
                                line.append("\n  Actual SHA-256:   ").append(change.actualSha256());
                            }
                            return line.toString();
                        })
                        .collect(java.util.stream.Collectors.joining("\n\n"));

        TextArea detailsArea = new TextArea(details);
        detailsArea.setEditable(false);
        detailsArea.setWrapText(true);
        detailsArea.setPrefColumnCount(76);
        detailsArea.setPrefRowCount(Math.min(18, Math.max(5, report.changes().size() * 3)));
        alert.getDialogPane().setExpandableContent(detailsArea);
        ButtonType recoveryAction = new ButtonType("Review recovery points…", ButtonBar.ButtonData.OTHER);
        if (!report.isClean()) alert.getButtonTypes().add(recoveryAction);
        alert.showAndWait().ifPresent(result -> {
            if (result == recoveryAction) showRecoveryPointPreview(instance);
        });
    }

    private void showRecoveryPointPreview(Instance instance) {
        UiExecutor.shared().execute(() -> {
            final List<InstanceRecoveryService.RecoveryPoint> points;
            try {
                points = InstanceRecoveryService.listRecoveryPoints(instance);
            } catch (java.io.IOException failure) {
                UiExecutor.shared().dispatchToUi(() ->
                        showRecoveryError("Could not read recovery-point history", failure));
                return;
            }
            UiExecutor.shared().dispatchToUi(() -> showRecoveryPointChoices(instance, points));
        });
    }

    private void showRecoveryPointChoices(
            Instance instance, List<InstanceRecoveryService.RecoveryPoint> points
    ) {
        if (points.isEmpty()) {
            Alert empty = new Alert(Alert.AlertType.INFORMATION);
            empty.setTitle("No recovery points");
            empty.setHeaderText("No valid recovery points are available");
            empty.setContentText("A lockfile stores hashes and metadata, not copies of file contents. "
                    + "It cannot reconstruct removed or modified files. Create a recovery point before "
                    + "future changes if you need a restorable copy.");
            empty.showAndWait();
            return;
        }

        DateTimeFormatter timestamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                .withZone(ZoneId.systemDefault());
        Map<String, InstanceRecoveryService.RecoveryPoint> choices = new java.util.LinkedHashMap<>();
        for (InstanceRecoveryService.RecoveryPoint point : points) {
            String label = timestamp.format(Instant.ofEpochMilli(point.createdAtEpochMillis()))
                    + " • " + point.fileCount() + " files • "
                    + String.format(java.util.Locale.ROOT, "%.1f MiB", point.expandedBytes() / 1048576.0)
                    + " • " + safe(point.reason(), "Recovery point") + " [" + point.id() + "]";
            choices.put(label, point);
        }

        ChoiceDialog<String> chooser = new ChoiceDialog<>(choices.keySet().iterator().next(),
                List.copyOf(choices.keySet()));
        chooser.setTitle("Choose a recovery point");
        chooser.setHeaderText("Select the snapshot to inspect");
        chooser.setContentText("The selected point will be previewed before any files are changed.");
        chooser.showAndWait().ifPresent(label -> {
            InstanceRecoveryService.RecoveryPoint selected = choices.get(label);
            if (selected != null) previewAndRestoreRecoveryPoint(instance, selected);
        });
    }

    private void previewAndRestoreRecoveryPoint(
            Instance instance, InstanceRecoveryService.RecoveryPoint point
    ) {
        UiExecutor.shared().execute(() -> {
            final List<InstanceRecoveryService.RecoveryFile> files;
            try {
                files = InstanceRecoveryService.previewRecoveryPoint(instance, point.id());
            } catch (java.io.IOException failure) {
                UiExecutor.shared().dispatchToUi(() ->
                        showRecoveryError("Could not inspect the selected recovery point", failure));
                return;
            }
            UiExecutor.shared().dispatchToUi(() -> showRecoveryRestoreConfirmation(instance, point, files));
        });
    }

    private void showRecoveryRestoreConfirmation(
            Instance instance,
            InstanceRecoveryService.RecoveryPoint point,
            List<InstanceRecoveryService.RecoveryFile> files
    ) {
        String fileList;
        if (files.isEmpty()) {
            fileList = "The archive contains no user files.";
        } else {
            int visibleFiles = Math.min(files.size(), 2_000);
            fileList = files.subList(0, visibleFiles).stream()
                    .map(file -> file.path() + "  (" + file.sizeBytes() + " bytes)")
                    .collect(java.util.stream.Collectors.joining("\n"));
            if (visibleFiles < files.size()) {
                fileList += "\n… " + (files.size() - visibleFiles)
                        + " additional files are present in this recovery point.";
            }
        }
        Alert preview = new Alert(Alert.AlertType.CONFIRMATION);
        preview.setTitle("Recovery restore preview");
        preview.setHeaderText("Restore " + files.size() + " file(s) from " + point.id() + "?");
        preview.setContentText(
                "This replaces the complete managed directories: mods, config, resourcepacks, "
                        + "shaderpacks and loader-profiles. Legacy snapshots created before loader profiles "
                        + "were included preserve the current loader profiles. Vanta first creates a recovery point "
                        + "of the current state, stages the selected archive, and rolls back published directories "
                        + "if a write fails. Worlds, screenshots, saves, logs and other instance data are excluded. "
                        + "The selected snapshot contains " + point.expandedBytes() + " expanded bytes."
        );
        TextArea fileArea = new TextArea(fileList);
        fileArea.setEditable(false);
        fileArea.setWrapText(false);
        fileArea.setPrefColumnCount(88);
        fileArea.setPrefRowCount(Math.min(24, Math.max(6, files.size())));
        preview.getDialogPane().setExpandableContent(fileArea);
        ButtonType restore = new ButtonType("Restore this recovery point", ButtonBar.ButtonData.OK_DONE);
        preview.getButtonTypes().setAll(restore, ButtonType.CANCEL);
        preview.showAndWait().ifPresent(result -> {
            if (result == restore) restoreRecoveryPoint(instance, point);
        });
    }

    private void restoreRecoveryPoint(Instance instance, InstanceRecoveryService.RecoveryPoint point) {
        UiExecutor.shared().execute(() -> {
            try {
                InstanceRecoveryService.restoreRecoveryPoint(instance, point.id());
                UiExecutor.shared().dispatchToUi(() -> {
                    NotificationManager manager = NotificationManager.getGlobal();
                    if (manager != null) manager.success("Recovery point restored",
                            "Restored " + point.fileCount() + " files for " + safe(instance.getName(), "instance")
                                    + ". A pre-restore recovery point was also saved.");
                    refresh();
                });
            } catch (Throwable failure) {
                UiExecutor.shared().dispatchToUi(() ->
                        showRecoveryError("Recovery restore failed", failure));
            }
        });
    }

    private void showRecoveryError(String title, Throwable failure) {
        NotificationManager manager = NotificationManager.getGlobal();
        String message = failure.getMessage() == null
                ? failure.getClass().getSimpleName() : failure.getMessage();
        if (manager != null) manager.error(title, message);
        else {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle(title);
            alert.setContentText(message);
            alert.show();
        }
    }

    private void animateRefreshButton(boolean scanning) {
        if (!LauncherSettings.isAnimationsEnabled()) {
            refreshButton.setRotate(0);
            return;
        }

        if (scanning) {
            RotateTransition rotate = new RotateTransition(Duration.millis(850), refreshButton);
            rotate.setByAngle(360);
            rotate.setCycleCount(RotateTransition.INDEFINITE);
            rotate.play();
            refreshButton.getProperties().put("vanta.state.scan-rotation", rotate);
        } else {
            Object existing = refreshButton.getProperties().remove("vanta.state.scan-rotation");
            if (existing instanceof RotateTransition rotate) {
                rotate.stop();
            }
            refreshButton.setRotate(0);
        }
    }
    private static String safe(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
