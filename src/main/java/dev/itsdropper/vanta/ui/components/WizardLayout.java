package dev.itsdropper.vanta.ui.components;

import dev.itsdropper.vanta.ui.kit.CoverArt;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;

/**
 * A step-by-step dialog-style layout. The left side shows what is being built
 * (a cover, a name and one line per step with its current value); the right side
 * holds one step at a time with Back and Next underneath.
 *
 * <p>The summary lines double as progress: finished steps show their value, the
 * current step is highlighted, and later steps stay dim.</p>
 */
public final class WizardLayout extends HBox {

    /** One page of the wizard. */
    public record Step(String summaryLabel, String title, String subtitle, Node content) {
    }

    private static final double LEFT_WIDTH = 330;
    private static final double HERO_HEIGHT = 300;

    private final List<Step> steps;
    private final StackPane heroHost = new StackPane();
    private final Label heroTitle = new Label();
    private final Label heroSubtitle = new Label();
    private final List<Label> summaryLabels = new ArrayList<>();
    private final List<Label> summaryValues = new ArrayList<>();
    private final Label stepTitle = new Label();
    private final Label stepSubtitle = new Label();
    private final StackPane stepHost = new StackPane();
    private final Label hint = new Label();
    private final Button backButton = new Button();
    private final Button nextButton = new Button();
    private final String nextText;
    private final String finishText;
    private final Runnable onLeaveFirst;
    private final Runnable onFinish;
    private final IntPredicate canAdvance;
    private int current;

    /**
     * @param canAdvance called with the step index before moving forward or finishing
     * @param onLeaveFirst runs when Back is used on the first step
     */
    public WizardLayout(List<Step> steps, String backText, String nextText, String finishText,
                        IntPredicate canAdvance, Runnable onLeaveFirst, Runnable onFinish) {
        this.steps = List.copyOf(steps);
        this.nextText = nextText;
        this.finishText = finishText;
        this.canAdvance = canAdvance;
        this.onLeaveFirst = onLeaveFirst;
        this.onFinish = onFinish;
        getStyleClass().add("wizard");
        setMaxWidth(1040);
        setMinHeight(560);
        setPrefHeight(600);

        getChildren().addAll(buildLeft(), buildRight(backText));
        HBox.setHgrow(getChildren().get(1), Priority.ALWAYS);
        show(0);
    }

    private Node buildLeft() {
        heroHost.setMinHeight(HERO_HEIGHT);
        Region shade = new Region();
        shade.getStyleClass().add("wizard-hero-shade");
        shade.setMouseTransparent(true);
        heroTitle.getStyleClass().add("wizard-hero-title");
        heroTitle.setWrapText(true);
        heroSubtitle.getStyleClass().add("wizard-hero-subtitle");
        VBox heroText = new VBox(3, heroTitle, heroSubtitle);
        heroText.setPadding(new Insets(0, 22, 20, 22));
        heroText.setAlignment(Pos.BOTTOM_LEFT);
        heroText.setMouseTransparent(true);
        StackPane hero = new StackPane(heroHost, shade, heroText);
        hero.setMinHeight(HERO_HEIGHT);
        hero.setPrefHeight(HERO_HEIGHT);
        hero.setMaxHeight(HERO_HEIGHT);
        StackPane.setAlignment(heroText, Pos.BOTTOM_LEFT);

        VBox summary = new VBox(10);
        summary.getStyleClass().add("wizard-summary");
        summary.setPadding(new Insets(16, 22, 22, 22));
        for (int i = 0; i < steps.size(); i++) {
            Label key = new Label(steps.get(i).summaryLabel());
            key.getStyleClass().add("wizard-summary-key");
            Label value = new Label();
            value.getStyleClass().add("wizard-summary-value");
            value.setMaxWidth(180);
            Region space = new Region();
            HBox.setHgrow(space, Priority.ALWAYS);
            HBox row = new HBox(8, key, space, value);
            row.setAlignment(Pos.CENTER_LEFT);
            summary.getChildren().add(row);
            summaryLabels.add(key);
            summaryValues.add(value);
        }

        VBox left = new VBox(hero, summary);
        left.getStyleClass().add("wizard-left");
        left.setMinWidth(LEFT_WIDTH);
        left.setPrefWidth(LEFT_WIDTH);
        left.setMaxWidth(LEFT_WIDTH);
        // One static clip rounds the left corners; nothing here scrolls.
        Rectangle clip = new Rectangle();
        clip.setArcWidth(36);
        clip.setArcHeight(36);
        clip.widthProperty().bind(left.widthProperty().add(40));
        clip.heightProperty().bind(left.heightProperty());
        left.setClip(clip);
        return left;
    }

    private Node buildRight(String backText) {
        stepTitle.getStyleClass().add("wizard-step-title");
        stepSubtitle.getStyleClass().add("wizard-step-subtitle");
        stepSubtitle.setWrapText(true);
        VBox head = new VBox(4, stepTitle, stepSubtitle);
        head.setPadding(new Insets(24, 28, 14, 28));

        stepHost.setPadding(new Insets(0, 28, 0, 28));
        VBox.setVgrow(stepHost, Priority.ALWAYS);

        hint.getStyleClass().add("wizard-hint");
        hint.setWrapText(true);
        hint.setMinWidth(0);
        HBox.setHgrow(hint, Priority.ALWAYS);
        hint.setMaxWidth(Double.MAX_VALUE);

        backButton.setText(backText);
        backButton.getStyleClass().addAll("secondary-button", "wizard-back");
        backButton.setOnAction(event -> {
            if (current == 0) {
                onLeaveFirst.run();
            } else {
                show(current - 1);
            }
        });
        nextButton.getStyleClass().addAll("primary-button", "wizard-next");
        nextButton.setOnAction(event -> advance());
        HBox footer = new HBox(12, hint, backButton, nextButton);
        footer.getStyleClass().add("wizard-footer");
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.setPadding(new Insets(14, 28, 14, 28));

        VBox right = new VBox(head, stepHost, footer);
        right.getStyleClass().add("wizard-right");
        right.setMinWidth(0);
        return right;
    }

    private void advance() {
        if (!canAdvance.test(current)) {
            return;
        }
        if (current == steps.size() - 1) {
            onFinish.run();
        } else {
            show(current + 1);
        }
    }

    public void show(int index) {
        current = Math.max(0, Math.min(steps.size() - 1, index));
        Step step = steps.get(current);
        stepTitle.setText(step.title());
        stepSubtitle.setText(step.subtitle());
        stepHost.getChildren().setAll(step.content());
        nextButton.setText(current == steps.size() - 1 ? finishText : nextText);
        for (int i = 0; i < steps.size(); i++) {
            Label key = summaryLabels.get(i);
            Label value = summaryValues.get(i);
            key.getStyleClass().removeAll("wizard-summary-current", "wizard-summary-done");
            value.getStyleClass().removeAll("wizard-summary-current", "wizard-summary-done");
            String state = i == current ? "wizard-summary-current" : i < current ? "wizard-summary-done" : null;
            if (state != null) {
                key.getStyleClass().add(state);
                value.getStyleClass().add(state);
            }
        }
    }

    public int current() {
        return current;
    }

    public void setSummaryValue(int step, String value) {
        if (step >= 0 && step < summaryValues.size()) {
            summaryValues.get(step).setText(value == null ? "" : value);
        }
    }

    public void setHero(String seed, String loader, String title, String subtitle) {
        setHero(seed, loader, title, subtitle, null);
    }

    /**
     * Shows the selected Minecraft release's official key art over the normal cover.
     * CoverArt keeps its bundled screenshot/procedural image visible when that release
     * has no published key art.
     */
    public void setHero(String seed, String loader, String title, String subtitle, String minecraftVersion) {
        CoverArt art = new CoverArt(seed, loader).release(minecraftVersion);
        art.setMinSize(0, HERO_HEIGHT);
        art.setPrefSize(LEFT_WIDTH, HERO_HEIGHT);
        art.setMaxSize(Double.MAX_VALUE, HERO_HEIGHT);
        heroHost.getChildren().setAll(art);
        heroTitle.setText(title);
        heroSubtitle.setText(subtitle);
    }

    public void setHint(String text) {
        hint.setText(text == null ? "" : text);
    }

    public void setBusy(boolean busy) {
        backButton.setDisable(busy);
        nextButton.setDisable(busy);
    }

    public void setNextEnabled(boolean enabled) {
        nextButton.setDisable(!enabled);
    }

    public void setFinishText(String text) {
        if (current == steps.size() - 1) {
            nextButton.setText(text);
        }
    }

    public Button nextButton() {
        return nextButton;
    }

    public Button backButton() {
        return backButton;
    }
}
