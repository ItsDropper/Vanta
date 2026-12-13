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

    public ArtPane(String minecraftVersion) {
        setMouseTransparent(true);
        setMinSize(0, 0);
        picture.setPreserveRatio(true);
        picture.setSmooth(true);
        Region fade = new Region();
        fade.getStyleClass().add("art-pane-fade");
        getChildren().addAll(picture, fade);

        MojangReleaseArt.imageFor(minecraftVersion).thenCompose(url ->
                url != null ? java.util.concurrent.CompletableFuture.completedFuture(url) : MojangReleaseArt.newestImage())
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
