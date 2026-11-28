package dev.itsdropper.vanta.ui.views;

import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;

import java.util.EnumSet;

/**
 * Interactive Minecraft player preview. Drag to turn the player, scroll to zoom.
 *
 * <p>The player is drawn by {@link SkinRenderer}, a small software rasteriser,
 * instead of JavaFX 3D. That keeps the preview identical on machines without
 * 3D acceleration, gives crisp pixel-art texturing and lets the outer skin
 * layers be transparent without depth-sorting glitches.</p>
 */
public final class SkinModel3D extends StackPane {

    public enum Layer {
        HAT,
        JACKET,
        SLEEVES,
        TROUSERS
    }

    /** Render at twice the layout size so the picture stays sharp on high-DPI screens. */
    private static final double DETAIL = 2.0;
    private static final long MAX_PIXELS = 2_400_000L;

    private final ImageView view = new ImageView();
    private final EnumSet<Layer> visible = EnumSet.allOf(Layer.class);
    private SkinRenderer renderer;
    private Image skin;
    private Image cape;
    private boolean slimArms;
    private double yaw = 24;
    private double pitch = 6;
    private double zoom = 1;
    private WritableImage frame;
    private int[] pixels = new int[0];

    public SkinModel3D() {
        setMinSize(240, 300);
        setPrefSize(280, 340);
        setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        setStyle("-fx-background-color: transparent;");

        view.setSmooth(true);
        view.setPreserveRatio(false);
        view.setMouseTransparent(true);
        view.fitWidthProperty().bind(widthProperty());
        view.fitHeightProperty().bind(heightProperty());
        getChildren().add(view);

        widthProperty().addListener((o, a, b) -> render());
        heightProperty().addListener((o, a, b) -> render());

        double[] start = new double[4];
        setOnMousePressed(event -> {
            start[0] = event.getSceneX();
            start[1] = event.getSceneY();
            start[2] = yaw;
            start[3] = pitch;
            event.consume();
        });
        setOnMouseDragged(event -> {
            yaw = start[2] + (event.getSceneX() - start[0]) * 0.8;
            pitch = clamp(start[3] + (event.getSceneY() - start[1]) * 0.5, -60, 60);
            render();
            event.consume();
        });
        setOnScroll(event -> {
            zoom = clamp(zoom + event.getDeltaY() * 0.002, 0.7, 1.9);
            render();
            event.consume();
        });
    }

    public void setSkin(Image skin, boolean slimArms) {
        this.skin = skin;
        this.slimArms = slimArms;
        rebuild();
    }

    public void setCape(Image cape) {
        this.cape = cape;
        rebuild();
    }

    public void setSkinModel(boolean slimArms) {
        if (this.slimArms != slimArms) {
            this.slimArms = slimArms;
            rebuild();
        }
    }

    /** Shows or hides an outer layer; the base player stays. */
    public void setLayerVisible(Layer layer, boolean show) {
        if (show) {
            visible.add(layer);
        } else {
            visible.remove(layer);
        }
        render();
    }

    public boolean isLayerVisible(Layer layer) {
        return visible.contains(layer);
    }

    private void rebuild() {
        renderer = null;
        if (usable(skin, 64, 32)) {
            int width = (int) skin.getWidth();
            int height = (int) skin.getHeight();
            int[] skinPixels = read(skin);
            int[] capePixels = null;
            int capeWidth = 0;
            int capeHeight = 0;
            if (usable(cape, 22, 17)) {
                capeWidth = (int) cape.getWidth();
                capeHeight = (int) cape.getHeight();
                capePixels = read(cape);
            }
            renderer = new SkinRenderer(skinPixels, width, height, slimArms,
                    capePixels, capeWidth, capeHeight);
        }
        render();
    }

    private static boolean usable(Image image, int minWidth, int minHeight) {
        return image != null && !image.isError() && image.getPixelReader() != null
                && image.getWidth() >= minWidth && image.getHeight() >= minHeight;
    }

    private static int[] read(Image image) {
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        int[] out = new int[width * height];
        PixelReader reader = image.getPixelReader();
        reader.getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), out, 0, width);
        return out;
    }

    private void render() {
        double w = getWidth();
        double h = getHeight();
        if (renderer == null || w < 8 || h < 8) {
            view.setImage(null);
            return;
        }
        double detail = DETAIL;
        while (w * detail * h * detail > MAX_PIXELS && detail > 1) {
            detail -= 0.25;
        }
        int width = Math.max(1, (int) Math.round(w * detail));
        int height = Math.max(1, (int) Math.round(h * detail));
        if (frame == null || (int) frame.getWidth() != width || (int) frame.getHeight() != height) {
            frame = new WritableImage(width, height);
            pixels = new int[width * height];
        }
        EnumSet<SkinRenderer.Layer> hidden = EnumSet.noneOf(SkinRenderer.Layer.class);
        for (Layer layer : Layer.values()) {
            if (!visible.contains(layer)) {
                hidden.add(SkinRenderer.Layer.valueOf(layer.name()));
            }
        }
        renderer.render(pixels, width, height, yaw, pitch, zoom, hidden);
        frame.getPixelWriter().setPixels(0, 0, width, height,
                PixelFormat.getIntArgbPreInstance(), pixels, 0, width);
        view.setImage(frame);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
