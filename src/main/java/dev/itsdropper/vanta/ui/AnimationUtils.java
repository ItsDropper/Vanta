package dev.itsdropper.vanta.ui;

import javafx.animation.FadeTransition;
import javafx.animation.ParallelTransition;
import javafx.animation.ScaleTransition;
import javafx.animation.Transition;
import javafx.animation.TranslateTransition;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.input.MouseEvent;
import javafx.util.Duration;
import javafx.animation.Interpolator;

public final class AnimationUtils {

    private static final String ENTRANCE_KEY = "vanta.entrance-transition";
    private static final String ENTRANCE_SCALE_X_KEY = "vanta.entrance-scale-x";
    private static final String ENTRANCE_SCALE_Y_KEY = "vanta.entrance-scale-y";

    private record Motion(double durationMs, double distance, double hoverScale,
                          double pressedScale, double entryScale) {}

    private AnimationUtils() {
    }

    private static Motion motion() {
        return switch (LauncherSettings.getMotionProfile()) {
            case "Subtle" -> new Motion(170, 7, 1.008, 0.992, 0.995);
            case "Expressive" -> new Motion(310, 18, 1.022, 0.982, 0.975);
            default -> new Motion(230, 13, 1.014, 0.988, 0.985);
        };
    }

    public static void slideFadeIn(Node node, double distance) {
        playEntrance(node, true, distance);
    }

    public static void slideFadeVertical(Node node, double distance) {
        playEntrance(node, false, distance);
    }

    private static void playEntrance(Node node, boolean horizontal, double requestedDistance) {
        if (node == null) return;
        if (!LauncherSettings.isAnimationsEnabled()) {
            cancelEntrance(node);
            return;
        }

        Motion profile = motion();
        double durationMs = profile.durationMs();
        double distance = Math.min(Math.abs(requestedDistance), profile.distance())
                * Math.signum(requestedDistance);
        double originalScaleX = node.getScaleX();
        double originalScaleY = node.getScaleY();

        node.getProperties().put(ENTRANCE_SCALE_X_KEY, originalScaleX);
        node.getProperties().put(ENTRANCE_SCALE_Y_KEY, originalScaleY);
        node.setOpacity(0.0);
        if (horizontal) {
            node.setTranslateX(distance);
            node.setTranslateY(0.0);
        } else {
            node.setTranslateY(distance);
            node.setTranslateX(0.0);
        }

        FadeTransition fade = new FadeTransition(Duration.millis(durationMs), node);
        fade.setFromValue(0.0);
        fade.setToValue(1.0);
        fade.setInterpolator(Interpolator.EASE_OUT);

        TranslateTransition slide = new TranslateTransition(Duration.millis(durationMs), node);
        if (horizontal) {
            slide.setFromX(distance);
            slide.setToX(0.0);
        } else {
            slide.setFromY(distance);
            slide.setToY(0.0);
        }
        slide.setInterpolator(Interpolator.EASE_OUT);

        ScaleTransition scale = new ScaleTransition(Duration.millis(durationMs), node);
        scale.setFromX(originalScaleX * profile.entryScale());
        scale.setFromY(originalScaleY * profile.entryScale());
        scale.setToX(originalScaleX);
        scale.setToY(originalScaleY);
        scale.setInterpolator(Interpolator.EASE_OUT);

        ParallelTransition transition = new ParallelTransition(fade, slide, scale);
        replaceEntranceTransition(node, transition);
        transition.setOnFinished(event -> {
            if (node.getProperties().get(ENTRANCE_KEY) == transition) {
                node.getProperties().remove(ENTRANCE_KEY);
            }
            restoreEntranceState(node);
        });
        transition.playFromStart();
    }

    public static void installInteractiveAnimations(Node node) {
        if (node == null) return;

        boolean installHandlers = node.getProperties().putIfAbsent(
                "vanta.interactive-animation", Boolean.TRUE) == null;

        if (installHandlers && node instanceof Button) {
            node.addEventHandler(MouseEvent.MOUSE_ENTERED,
                    event -> animateScale(node, motion().hoverScale(), interactionDuration()));
            node.addEventHandler(MouseEvent.MOUSE_EXITED,
                    event -> animateScale(node, 1.0, interactionDuration()));
            node.addEventHandler(MouseEvent.MOUSE_PRESSED,
                    event -> animateScale(node, motion().pressedScale(), Duration.millis(75)));
            node.addEventHandler(MouseEvent.MOUSE_RELEASED,
                    event -> animateScale(node, node.isHover() ? motion().hoverScale() : 1.0,
                            interactionDuration()));
        }

        if (node instanceof Parent parent) {
            if (parent.getProperties().putIfAbsent(
                    "vanta.interactive-animation-child-listener", Boolean.TRUE) == null) {
                parent.getChildrenUnmodifiable().addListener((ListChangeListener<Node>) change -> {
                    while (change.next()) {
                        if (change.wasAdded()) {
                            for (Node child : change.getAddedSubList()) {
                                installInteractiveAnimations(child);
                            }
                        }
                    }
                });
            }

            for (Node child : parent.getChildrenUnmodifiable()) {
                installInteractiveAnimations(child);
            }
        }
    }

    private static Duration interactionDuration() {
        return Duration.millis(Math.max(90, motion().durationMs() * 0.55));
    }

    private static void replaceEntranceTransition(Node node, ParallelTransition transition) {
        Object previous = node.getProperties().get(ENTRANCE_KEY);
        if (previous instanceof Transition active) active.stop();
        node.getProperties().put(ENTRANCE_KEY, transition);
    }

    /** Stops a pending entrance animation before its view leaves the host. */
    public static void cancelEntrance(Node node) {
        if (node == null) return;
        Object previous = node.getProperties().remove(ENTRANCE_KEY);
        if (previous instanceof Transition active) active.stop();
        restoreEntranceState(node);
    }

    private static void restoreEntranceState(Node node) {
        Object scaleX = node.getProperties().remove(ENTRANCE_SCALE_X_KEY);
        Object scaleY = node.getProperties().remove(ENTRANCE_SCALE_Y_KEY);
        if (scaleX == null && scaleY == null) return;

        node.setOpacity(1.0);
        node.setTranslateX(0.0);
        node.setTranslateY(0.0);
        if (scaleX instanceof Number value) node.setScaleX(value.doubleValue());
        if (scaleY instanceof Number value) node.setScaleY(value.doubleValue());
    }

    /**
     * Cancels launcher-owned animations throughout a view subtree.
     * Only properties owned by AnimationUtils are reset; authored transforms
     * on unrelated controls and 3D previews are left untouched.
     */
    public static void cancelAnimations(Node node) {
        if (node == null) return;
        cancelEntrance(node);
        Object scale = node.getProperties().remove("vanta.scale-transition");
        if (scale instanceof ScaleTransition transition) {
            transition.stop();
            node.setScaleX(1.0);
            node.setScaleY(1.0);
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) cancelAnimations(child);
        }
    }

    private static void animateScale(Node node, double target, Duration duration) {
        if (!LauncherSettings.isAnimationsEnabled()) {
            Object previous = node.getProperties().remove("vanta.scale-transition");
            if (previous instanceof ScaleTransition transition) transition.stop();
            node.setScaleX(1.0);
            node.setScaleY(1.0);
            return;
        }

        Object previous = node.getProperties().get("vanta.scale-transition");
        if (previous instanceof ScaleTransition transition) transition.stop();

        ScaleTransition transition = new ScaleTransition(duration, node);
        transition.setToX(target);
        transition.setToY(target);
        transition.setInterpolator(Interpolator.EASE_OUT);
        node.getProperties().put("vanta.scale-transition", transition);
        transition.playFromStart();
    }
}
