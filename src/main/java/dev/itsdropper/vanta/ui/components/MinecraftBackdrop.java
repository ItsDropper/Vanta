package dev.itsdropper.vanta.ui.components;

import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.util.Duration;

import java.util.List;

/**
 * Locally rendered Minecraft-inspired night landscape used as the launcher's
 * ambient layer. It has no network assets and pauses its redraw loop whenever
 * the layer is hidden or motion is disabled.
 */
public final class MinecraftBackdrop extends StackPane {
    private final Canvas canvas = new Canvas();
    private final Timeline atmosphere;
    private double phase;
    private Color accent = Color.web("#7C9CFF");
    private boolean enabled;
    private boolean animated;

    public MinecraftBackdrop() {
        getStyleClass().add("minecraft-backdrop");
        setMouseTransparent(true);
        setManaged(false);
        setVisible(false);

        canvas.setMouseTransparent(true);
        canvas.widthProperty().bind(widthProperty());
        canvas.heightProperty().bind(heightProperty());
        canvas.widthProperty().addListener((o, a, b) -> draw());
        canvas.heightProperty().addListener((o, a, b) -> draw());
        getChildren().add(canvas);

        atmosphere = new Timeline(new KeyFrame(Duration.millis(120), event -> {
            phase = (phase + 0.0025) % 1.0;
            draw();
        }));
        atmosphere.setCycleCount(Animation.INDEFINITE);
    }

    public void setEnabled(boolean enabled, boolean animate) {
        this.enabled = enabled;
        this.animated = enabled && animate;
        setManaged(enabled);
        setVisible(enabled);

        if (animated) {
            if (atmosphere.getStatus() != Animation.Status.RUNNING) {
                atmosphere.play();
            }
        } else {
            atmosphere.stop();
            draw();
        }
    }

    public void setAccent(String hex) {
        try {
            accent = Color.web(hex);
            draw();
        } catch (IllegalArgumentException ignored) {
            // Keep the last valid accent when a caller supplies invalid input.
        }
    }

    private void draw() {
        if (!enabled) return;
        double w = getWidth(), h = getHeight();
        if (w <= 1 || h <= 1) return;

        GraphicsContext g = canvas.getGraphicsContext2D();
        g.clearRect(0, 0, w, h);
        g.setFill(new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#14283a")),
                new Stop(0.58, Color.web("#263d43")),
                new Stop(1, Color.web("#101b1b"))));
        g.fillRect(0, 0, w, h);

        // A very slow, low-contrast aurora gives the background depth without
        // competing with text or turning the launcher into a neon dashboard.
        double auroraX = 0.18 + Math.sin(phase * Math.PI * 2.0) * 0.12;
        Color aurora = new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 0.13);
        g.setFill(new RadialGradient(0, 0, 0.5, 0.5, 0.5, true, CycleMethod.NO_CYCLE,
                List.of(new Stop(0, aurora), new Stop(1, Color.TRANSPARENT))));
        g.fillOval(w * (auroraX - 0.18), h * 0.02, w * 0.78, h * 0.50);

        // Moonlight breathes very slightly; the period is long enough to read
        // as atmosphere rather than a visible pulse.
        double moonAlpha = 0.66 + Math.sin(phase * Math.PI * 2.0) * 0.035;
        g.setFill(new RadialGradient(0, 0, 0.5, 0.5, 0.5, true, CycleMethod.NO_CYCLE,
                List.of(
                        new Stop(0, Color.rgb(220, 226, 195, moonAlpha)),
                        new Stop(0.35, Color.rgb(220, 226, 195, 0.10)),
                        new Stop(1, Color.TRANSPARENT)
                )));
        g.fillOval(w * 0.78, h * 0.08, h * 0.28, h * 0.28);
        g.setFill(Color.rgb(220, 235, 225, 0.62));
        double[][] stars = {
                {.55,.16,1.5},{.66,.10,1},{.76,.22,1.2},{.87,.12,1},
                {.94,.28,1.4},{.48,.28,1},{.70,.34,.9},{.91,.42,.8}
        };
        double starAlpha = 0.48 + Math.sin(phase * Math.PI * 4.0) * 0.06;
        g.setFill(Color.rgb(220, 235, 225, starAlpha));
        for (double[] star : stars) {
            g.fillOval(w * star[0], h * star[1], star[2], star[2]);
        }

        g.setFill(Color.web("#243b3b"));
        polygon(g, w, h, new double[][]{
                {0,.72},{.10,.55},{.18,.65},{.29,.43},{.40,.68},
                {.52,.50},{.63,.68},{.76,.48},{.88,.64},{1,.48},{1,1},{0,1}
        });
        g.setFill(Color.web("#182e2c"));
        polygon(g, w, h, new double[][]{
                {0,.82},{.13,.70},{.24,.78},{.38,.62},{.51,.78},
                {.65,.64},{.79,.80},{.91,.66},{1,.75},{1,1},{0,1}
        });

        g.setFill(Color.web("#102522"));
        double[] trees = {.08,.17,.31,.44,.61,.72,.91};
        for (int i = 0; i < trees.length; i++) {
            double x = w * trees[i];
            double base = h * (.84 + (i % 2) * .04);
            double tree = h * (.16 + (i % 3) * .025);
            g.fillRect(x + w * .008, base - tree * .36, w * .012, tree * .48);
            g.fillRect(x - w * .012, base - tree, w * .052, tree * .56);
            g.fillRect(x - w * .004, base - tree * 1.24, w * .036, tree * .40);
        }

        g.setFill(new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.rgb(9, 22, 20, .18)),
                new Stop(1, Color.rgb(5, 12, 12, .92))));
        g.fillRect(0, h * .68, w, h * .32);
        g.setFill(new LinearGradient(0, 0, 1, 0, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.rgb(7, 13, 14, .86)),
                new Stop(.48, Color.rgb(7, 13, 14, .36)),
                new Stop(1, Color.rgb(7, 13, 14, .12))));
        g.fillRect(0, 0, w, h);
    }

    private static void polygon(GraphicsContext g, double w, double h, double[][] points) {
        double[] x = new double[points.length], y = new double[points.length];
        for (int i = 0; i < points.length; i++) {
            x[i] = points[i][0] * w;
            y[i] = points[i][1] * h;
        }
        g.fillPolygon(x, y, points.length);
    }
}
