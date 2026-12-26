package dev.itsdropper.vanta.ui.views;

import dev.itsdropper.vanta.ui.Localization;
import dev.itsdropper.vanta.ui.ResponsiveLayout;
import dev.itsdropper.vanta.ui.VantaUI;
import dev.itsdropper.vanta.ui.components.PageHeader;
import dev.itsdropper.vanta.ui.kit.Badge;
import dev.itsdropper.vanta.ui.kit.Card;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Live progress of a mod repair: four stages across the top, one card per mod that may change,
 * and the next action once it is done. All methods must be called on the JavaFX thread.
 */
public final class ModRepairView extends VBox {

    public enum Step { FIND, TEST, INSTALL, READY }

    /** A button offered once the repair has stopped. */
    public record Action(String label, boolean primary, Runnable run) {
    }

    private final List<ProgressBar> stepBars = new ArrayList<>();
    private final List<VBox> steps = new ArrayList<>();
    private final Label status = new Label();
    private final Label note = new Label();
    private final VBox rows = new VBox(10);
    private final FlowPane actions = new FlowPane(10, 10);
    private final Map<String, Row> rowsByKey = new LinkedHashMap<>();

    public ModRepairView(String instanceName, Runnable onBack) {
        getStyleClass().addAll("page", "vanta-consistent-page", "mod-repair-page");

        Button back = VantaUI.backButton();
        back.setOnAction(event -> onBack.run());
        PageHeader header = new PageHeader(Localization.text("modRepair.title"),
                Localization.text("modRepair.subtitle").formatted(instanceName), "page-title", "page-subtitle");

        HBox rail = new HBox(8);
        for (Step step : Step.values()) {
            ProgressBar bar = new ProgressBar(0);
            bar.setMaxWidth(Double.MAX_VALUE);
            Label label = new Label(Localization.text("modRepair.step." + step.name().toLowerCase()));
            label.getStyleClass().add("mod-repair-step-label");
            VBox column = new VBox(8, bar, label);
            column.getStyleClass().add("mod-repair-step");
            HBox.setHgrow(column, Priority.ALWAYS);
            column.setMaxWidth(Double.MAX_VALUE);
            column.setPrefWidth(0);
            stepBars.add(bar);
            steps.add(column);
            rail.getChildren().add(column);
        }

        status.getStyleClass().add("mod-repair-status");
        status.setWrapText(true);
        note.getStyleClass().add("mod-repair-note");
        note.setWrapText(true);
        VBox progress = new VBox(16, rail, new VBox(4, status, note));

        VBox content = new VBox(24, new VBox(12, back, header), progress, rows, actions);
        content.setMaxWidth(820);
        content.setFillWidth(true);
        ResponsiveLayout.bindPagePadding(content);
        StackPane centred = new StackPane(content);
        centred.setAlignment(Pos.TOP_CENTER);

        ScrollPane scroll = new ScrollPane(centred);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("settings-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().add(scroll);
    }

    /** Sample state for CI screenshots: a release being downloaded and checked. */
    public static ModRepairView testingPreview() {
        ModRepairView view = new ModRepairView("Survival 1.21.11", () -> {});
        view.step(Step.TEST, 0.42);
        view.status(Localization.text("modRepair.testingVersion").formatted("Sodium", "0.8.4"), null);
        Row sodium = view.row("sodium", "Sodium", "0.9.0");
        sodium.target("0.8.4");
        sodium.detail(Localization.text("modRepair.release").formatted(2, 6));
        sodium.progress(0.42);
        sodium.state(Localization.text("modRepair.testing"), Badge.Tone.ACCENT);
        view.row("iris", "Iris", "1.10.2");
        return view;
    }

    /** Sample state for CI screenshots: nothing works, so the player decides. */
    public static ModRepairView choicePreview() {
        ModRepairView view = new ModRepairView("Survival 1.21.11", () -> {});
        view.blocked(Step.TEST);
        view.status(Localization.text("modRepair.choose"), "sodium breaks optifabric 1.14.3");
        for (String[] mod : new String[][]{{"Sodium", "0.9.0"}, {"Optifabric", "1.14.3"}}) {
            Row row = view.row(mod[0], mod[0], mod[1]);
            row.detail(Localization.text("modRepair.noRelease"));
            row.state(Localization.text("modRepair.noMatch"), Badge.Tone.WARNING);
        }
        view.actions(List.of(
                new Action(Localization.text("modRepair.turnOff").formatted("Sodium"), false, () -> {}),
                new Action(Localization.text("modRepair.turnOff").formatted("Optifabric"), false, () -> {}),
                new Action(Localization.text("modRepair.keepAll"), false, () -> {})));
        return view;
    }

    /** Fills every stage before {@code step} and shows {@code fraction} of it; negative means unknown. */
    public void step(Step step, double fraction) {
        for (int i = 0; i < steps.size(); i++) {
            VBox column = steps.get(i);
            column.getStyleClass().removeAll("is-active", "is-done", "is-blocked");
            boolean done = i < step.ordinal() || i == step.ordinal() && step == Step.READY;
            if (done) {
                stepBars.get(i).setProgress(1);
                column.getStyleClass().add("is-done");
            } else if (i == step.ordinal()) {
                stepBars.get(i).setProgress(fraction < 0 ? ProgressBar.INDETERMINATE_PROGRESS : fraction);
                column.getStyleClass().add("is-active");
            } else {
                stepBars.get(i).setProgress(0);
            }
        }
    }

    /** Marks the current stage as waiting on the player or failed. */
    public void blocked(Step step) {
        step(step, 1);
        VBox column = steps.get(step.ordinal());
        column.getStyleClass().removeAll("is-active", "is-done");
        column.getStyleClass().add("is-blocked");
    }

    public void status(String headline, String detail) {
        status.setText(headline);
        note.setText(detail == null ? "" : detail);
        note.setVisible(detail != null && !detail.isBlank());
        note.setManaged(note.isVisible());
    }

    /** The card for one mod, created on first use. */
    public Row row(String key, String name, String currentVersion) {
        return rowsByKey.computeIfAbsent(key, ignored -> {
            Row row = new Row(name, currentVersion);
            rows.getChildren().add(row.card);
            return row;
        });
    }

    public void actions(List<Action> choices) {
        actions.getChildren().clear();
        for (Action choice : choices) {
            Button button = new Button(choice.label());
            button.getStyleClass().add(choice.primary() ? "primary-button" : "secondary-button");
            button.setOnAction(event -> {
                actions.setDisable(true);
                choice.run().run();
            });
            actions.getChildren().add(button);
        }
        actions.setDisable(false);
    }

    public static final class Row {
        private final Card card;
        private final Label from = new Label();
        private final Label arrow = new Label("→");
        private final Label to = new Label();
        private final Label detail = new Label();
        private final ProgressBar bar = new ProgressBar(0);
        private final HBox heading;
        private Badge badge;

        private Row(String name, String currentVersion) {
            Label initial = new Label(name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase());
            initial.getStyleClass().add("mod-repair-tile");

            Label title = new Label(name);
            title.getStyleClass().add("mod-repair-name");
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            badge = new Badge(Localization.text("modRepair.waiting"));
            heading = new HBox(10, title, gap, badge);
            heading.setAlignment(Pos.CENTER_LEFT);

            from.setText(currentVersion);
            from.getStyleClass().add("mod-repair-from");
            arrow.getStyleClass().add("mod-repair-arrow");
            to.getStyleClass().add("mod-repair-to");
            HBox versions = new HBox(8, from, arrow, to);
            versions.setAlignment(Pos.CENTER_LEFT);
            target(null);

            detail.getStyleClass().add("mod-repair-detail");
            detail.setWrapText(true);
            bar.setMaxWidth(Double.MAX_VALUE);

            VBox body = new VBox(8, heading, versions, detail, bar);
            HBox.setHgrow(body, Priority.ALWAYS);
            HBox line = new HBox(14, initial, body);
            card = new Card(line).padded(16);
            card.getStyleClass().add("mod-repair-row");
            detail(null);
            progress(null);
        }

        /** The version being tried or installed. */
        public void target(String version) {
            boolean shown = version != null;
            to.setText(shown ? version : "");
            arrow.setVisible(shown);
            arrow.setManaged(shown);
            to.setVisible(shown);
            to.setManaged(shown);
        }

        public void detail(String text) {
            detail.setText(text == null ? "" : text);
            detail.setVisible(text != null);
            detail.setManaged(text != null);
        }

        /** Null hides the bar, a negative value means the length is unknown. */
        public void progress(Double fraction) {
            bar.setVisible(fraction != null);
            bar.setManaged(fraction != null);
            if (fraction != null) bar.setProgress(fraction < 0 ? ProgressBar.INDETERMINATE_PROGRESS : fraction);
        }

        public void state(String label, Badge.Tone tone) {
            Badge next = new Badge(label, tone);
            heading.getChildren().set(heading.getChildren().indexOf(badge), next);
            badge = next;
            card.getStyleClass().removeAll("is-active", "is-done", "is-blocked");
            if (tone == Badge.Tone.ACCENT) card.getStyleClass().add("is-active");
            if (tone == Badge.Tone.SUCCESS) card.getStyleClass().add("is-done");
            if (tone == Badge.Tone.WARNING || tone == Badge.Tone.DANGER) card.getStyleClass().add("is-blocked");
        }
    }
}
