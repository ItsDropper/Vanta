package dev.itsdropper.vanta.ui.views;

import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.service.InstanceUsageManager;
import dev.itsdropper.vanta.launcher.service.LaunchService;
import dev.itsdropper.vanta.ui.kit.Badge;
import dev.itsdropper.vanta.ui.kit.CoverArt;
import dev.itsdropper.vanta.ui.kit.KeyValueRow;
import dev.itsdropper.vanta.ui.Localization;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Persistent side panel showing the selected instance with one large action. */
final class InstanceDetailPanel extends VBox {

    static final double WIDTH = 360;

    private final Runnable onPlay;
    private final Runnable onSettings;
    private final Instance instance;
    private final Button playButton;

    InstanceDetailPanel(Instance instance, Runnable onPlay, Runnable onSettings) {
        this(instance, onPlay, onSettings, LaunchService.LaunchState.IDLE);
    }

    InstanceDetailPanel(Instance instance, Runnable onPlay, Runnable onSettings,
                        LaunchService.LaunchState launchState) {
        super(14);
        this.instance = instance;
        this.onPlay = onPlay;
        this.onSettings = onSettings;
        getStyleClass().add("instance-detail");
        setMinWidth(WIDTH);
        setPrefWidth(WIDTH);
        setMaxWidth(WIDTH);
        setPadding(new Insets(14));

        CoverArt art = new CoverArt(instance.getName(), instance.getLoader()).release(instance.getMinecraftVersion())
                .rounded(14).sized(WIDTH - 28, 210);
        StackPane artBox = new StackPane(art);
        artBox.setMaxWidth(WIDTH - 28);

        Label name = new Label(instance.getName());
        name.getStyleClass().add("instance-detail-name");
        name.setWrapText(true);

        HBox badges = new HBox(6, Badge.loader(instance.getDisplayLoader()),
                Badge.mono(instance.getMinecraftVersion()));
        badges.setAlignment(Pos.CENTER_LEFT);

        long seconds = InstanceUsageManager.getPlaytimeSeconds(instance);
        long last = InstanceUsageManager.getLastPlayed(instance);
        String lastText = last <= 0 ? "Never" : DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
                .format(Instant.ofEpochMilli(last).atZone(ZoneId.systemDefault()));
        VBox facts = new VBox(8,
                new KeyValueRow("Playtime", InstanceUsageManager.formatPlaytime(seconds)),
                new KeyValueRow("Last played", lastText),
                new KeyValueRow("Loader version", instance.getLoaderVersion() == null
                        || instance.getLoaderVersion().isBlank() ? "None" : instance.getLoaderVersion()));
        facts.getStyleClass().add("instance-detail-facts");

        playButton = new Button(Localization.text("common.play"));
        playButton.getStyleClass().addAll("vanta-button-primary", "instance-detail-play");
        playButton.setMaxWidth(Double.MAX_VALUE);
        playButton.setMinHeight(46);
        playButton.setPrefHeight(46);
        playButton.setOnAction(event -> onPlay.run());
        setLaunchState(launchState);

        Button settings = new Button("Manage");
        settings.getStyleClass().add("vanta-button-secondary");
        settings.setMinHeight(46);
        settings.setPrefHeight(46);
        settings.setOnAction(event -> onSettings.run());

        HBox actions = new HBox(10, playButton, settings);
        HBox.setHgrow(playButton, Priority.ALWAYS);
        playButton.setMaxWidth(Double.MAX_VALUE);

        VBox spacer = new VBox();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        getChildren().addAll(artBox, name, badges, facts, spacer, actions);
    }

    void setLaunchState(LaunchService.LaunchState state) {
        String label;
        boolean disabled = false;
        boolean running = false;
        switch (state) {
            case PREPARING -> { label = "Preparing…"; disabled = true; }
            case STARTING -> { label = "Starting…"; disabled = true; }
            case RUNNING -> { label = Localization.text("home.closeGame"); running = true; }
            case CLOSING -> { label = "Closing…"; disabled = true; running = true; }
            default -> label = Localization.text("common.play");
        }
        playButton.setText(label);
        playButton.setDisable(disabled);
        playButton.setAccessibleText((running ? "Close " : "Launch ") + instance.getName());
        playButton.setTooltip(new javafx.scene.control.Tooltip(
                disabled ? label + " " + instance.getName() : (running ? "Close " : "Launch ") + instance.getName()));
        playButton.getStyleClass().removeAll("vanta-button-primary", "vanta-button-secondary");
        playButton.getStyleClass().add(running ? "vanta-button-secondary" : "vanta-button-primary");
        if (!playButton.getStyleClass().contains("instance-detail-play")) {
            playButton.getStyleClass().add("instance-detail-play");
        }
    }
}
