package dev.itsdropper.vanta.ui.kit;

import dev.itsdropper.vanta.launcher.mojang.MojangReleaseArt;
import dev.itsdropper.vanta.ui.components.RemoteImage;
import javafx.application.Platform;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/** Mojang's artwork for one Minecraft release, cover-fitted, fading out towards the right. */
public final class ArtPane extends StackPane {
    private final ImageView picture = new ImageView();
    private boolean fallbackToNewest = true;

    /** Art for exactly this release, or nothing: callers keep their own picture when Mojang has none. */
    public static ArtPane exact(String minecraftVersion) {
        ArtPane pane = new ArtPane(null, false);
        pane.fallbackToNewest = false;
        pane.setVersion(minecraftVersion);
        return pane;
    }

    public ArtPane(String minecraftVersion) {
        this(minecraftVersion, true);
    }

    /** @param fadeRight whether the art fades out towards the right edge (side panes) or fills evenly (backdrops) */
    public ArtPane(String minecraftVersion, boolean fadeRight) {
        setMouseTransparent(true);
        setMinSize(0, 0);
        picture.setPreserveRatio(true);
        picture.setSmooth(true);
        Region fade = new Region();
        fade.getStyleClass().add("art-pane-fade");
        getChildren().add(picture);
        if (fadeRight) {
            getChildren().add(fade);
        }
        setVersion(minecraftVersion);
    }

    /** Loads the artwork for another release, keeping the current image until the new one arrives. */
    public void setVersion(String minecraftVersion) {
        if (minecraftVersion == null && !fallbackToNewest) {
            return;
        }
        MojangReleaseArt.imageFor(minecraftVersion).thenCompose(url ->
                url != null || !fallbackToNewest
                        ? java.util.concurrent.CompletableFuture.completedFuture(url) : MojangReleaseArt.newestImage())
                .thenAccept(url -> {
                    if (url != null) {
                        Platform.runLater(() -> RemoteImage.load(url, 1280, 1080, 0,
                                RemoteImage.Shape.ROUNDED, this::show));
                    }
                });
    }

    private void show(Image image) {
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
        double scale = Math.max(getWidth() / image.getWidth(), getHeight() / image.getHeight());
        picture.setFitWidth(image.getWidth() * scale);
        picture.setFitHeight(image.getHeight() * scale);
        picture.relocate((getWidth() - picture.getFitWidth()) / 2, (getHeight() - picture.getFitHeight()) / 2);
    }
}
