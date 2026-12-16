package dev.itsdropper.vanta.ui.kit;

import dev.itsdropper.vanta.launcher.mojang.MojangReleaseArt;
import dev.itsdropper.vanta.ui.components.RemoteImage;
import javafx.application.Platform;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/**
 * Mojang's artwork for one Minecraft release, cover-fitted into the pane.
 *
 * <p>Mojang publishes this picture as a 540x540 square, so it is only ever used
 * for the exact release it belongs to. A release without a picture shows nothing
 * (callers keep their own cover) instead of borrowing another version's art, and
 * a late answer for a previous version never replaces a newer request.</p>
 */
public final class ArtPane extends StackPane {
    private static final int SOURCE_EDGE = 540;

    private final ImageView picture = new ImageView();
    private final boolean fallbackToNewest;
    private int request;

    /** Side pane that fades towards the right; shows the newest release's art until a version is known. */
    public ArtPane(String minecraftVersion) {
        this(minecraftVersion, true, true, false);
    }

    /** Exact-release art only, evenly filling the pane. Nothing is shown when Mojang has no picture. */
    public static ArtPane exact(String minecraftVersion) {
        return new ArtPane(minecraftVersion, false, false, false);
    }

    /**
     * Exact-release art, enlarged and blurred so the square picture works as a full-window backdrop
     * without visible upscaling.
     */
    public static ArtPane backdrop(String minecraftVersion) {
        return new ArtPane(minecraftVersion, false, false, true);
    }

    private final boolean softSource;

    private ArtPane(String minecraftVersion, boolean fadeRight, boolean fallbackToNewest, boolean blur) {
        this.fallbackToNewest = fallbackToNewest;
        setMouseTransparent(true);
        setMinSize(0, 0);
        picture.setPreserveRatio(true);
        picture.setSmooth(true);
        // A tiny source scaled up smoothly reads as a blur without a per-frame Gaussian pass,
        // which is very slow on the software renderer used in CI.
        this.softSource = blur;
        getChildren().add(picture);
        if (fadeRight) {
            Region fade = new Region();
            fade.getStyleClass().add("art-pane-fade");
            getChildren().add(fade);
        }
        setVersion(minecraftVersion);
    }

    /** Loads the artwork for another release; the current picture stays until the new one arrives. */
    public void setVersion(String minecraftVersion) {
        boolean known = minecraftVersion != null && !minecraftVersion.isBlank();
        if (!known && !fallbackToNewest) {
            return;
        }
        int mine = ++request;
        (known ? MojangReleaseArt.imageFor(minecraftVersion) : MojangReleaseArt.newestImage())
                .thenCompose(url -> url != null || !fallbackToNewest
                        ? java.util.concurrent.CompletableFuture.completedFuture(url)
                        : MojangReleaseArt.newestImage())
                .thenAccept(url -> {
                    if (url != null) {
                        Platform.runLater(() -> {
                            if (mine == request) {
                                RemoteImage.load(url, softSource ? 64 : SOURCE_EDGE, softSource ? 64 : SOURCE_EDGE, 0,
                                        RemoteImage.Shape.ROUNDED, image -> {
                                            if (mine == request) {
                                                show(image);
                                            }
                                        });
                            }
                        });
                    }
                });
    }

    /** One-line state for screenshot diagnostics. */
    public String diagnostic() {
        Image image = picture.getImage();
        return String.format("ArtPane %.0fx%.0f visible=%s requestedAt=%d image=%s opacity=%.2f fit=%.0fx%.0f",
                getWidth(), getHeight(), isVisible(), request,
                image == null ? "none" : (int) image.getWidth() + "x" + (int) image.getHeight(),
                picture.getOpacity(), picture.getFitWidth(), picture.getFitHeight());
    }

    /** Three box-blur passes over a small picture; cheap, and smooth when scaled to the window. */
    private static Image soften(Image source) {
        int w = (int) source.getWidth();
        int h = (int) source.getHeight();
        if (w < 2 || h < 2 || source.getPixelReader() == null) {
            return source;
        }
        int[] px = new int[w * h];
        source.getPixelReader().getPixels(0, 0, w, h,
                javafx.scene.image.PixelFormat.getIntArgbInstance(), px, 0, w);
        int[] tmp = new int[px.length];
        for (int pass = 0; pass < 3; pass++) {
            boxBlur(px, tmp, w, h, 4, true);
            boxBlur(tmp, px, w, h, 4, false);
        }
        javafx.scene.image.WritableImage out = new javafx.scene.image.WritableImage(w, h);
        out.getPixelWriter().setPixels(0, 0, w, h, javafx.scene.image.PixelFormat.getIntArgbInstance(), px, 0, w);
        return out;
    }

    private static void boxBlur(int[] in, int[] out, int w, int h, int r, boolean horizontal) {
        int lines = horizontal ? h : w;
        int length = horizontal ? w : h;
        for (int line = 0; line < lines; line++) {
            for (int i = 0; i < length; i++) {
                long a = 0, rr = 0, g = 0, b = 0;
                int n = 0;
                for (int k = -r; k <= r; k++) {
                    int j = Math.max(0, Math.min(length - 1, i + k));
                    int c = horizontal ? in[line * w + j] : in[j * w + line];
                    a += c >>> 24; rr += (c >> 16) & 255; g += (c >> 8) & 255; b += c & 255;
                    n++;
                }
                int c = ((int) (a / n) << 24) | ((int) (rr / n) << 16) | ((int) (g / n) << 8) | (int) (b / n);
                if (horizontal) {
                    out[line * w + i] = c;
                } else {
                    out[i * w + line] = c;
                }
            }
        }
    }

    private void show(Image image) {
        if (softSource) {
            image = soften(image);
        }
        picture.setImage(image);
        picture.setOpacity(0);
        javafx.animation.FadeTransition in = new javafx.animation.FadeTransition(javafx.util.Duration.millis(420), picture);
        in.setToValue(1);
        in.play();
        requestLayout();
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        Image image = picture.getImage();
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
            return;
        }
        // Blurred edges fade to transparent, so overscan slightly to keep the window edges filled.
        double scale = Math.max(getWidth() / image.getWidth(), getHeight() / image.getHeight())
                * (picture.getEffect() == null ? 1.0 : 1.12);
        picture.setFitWidth(image.getWidth() * scale);
        picture.setFitHeight(image.getHeight() * scale);
        picture.relocate((getWidth() - picture.getFitWidth()) / 2, (getHeight() - picture.getFitHeight()) / 2);
    }
}
