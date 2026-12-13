package dev.itsdropper.vanta.ui.kit;

import dev.itsdropper.vanta.launcher.mojang.MojangReleaseArt;
import dev.itsdropper.vanta.ui.components.RemoteImage;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/**
 * The picture behind the whole launcher. The panels above it are translucent,
 * so the artwork stays visible everywhere. It starts with the bundled world
 * photo and switches to Mojang's newest release art once that has loaded.
 */
public final class LauncherBackdrop extends StackPane {
    private final ImageView picture = new ImageView();

    public LauncherBackdrop() {
        setMouseTransparent(true);
        picture.setPreserveRatio(true);
        picture.setSmooth(true);
        Region scrim = new Region();
        scrim.getStyleClass().add("launcher-backdrop-scrim");
        getChildren().addAll(picture, scrim);

        try (java.io.InputStream stream = LauncherBackdrop.class.getResourceAsStream("/images/home-background.png")) {
            if (stream != null) {
                Image bundled = new Image(stream);
                if (!bundled.isError()) {
                    show(bundled);
                }
            }
        } catch (Exception ignored) {
            // The scrim alone still gives a solid backdrop.
        }

        MojangReleaseArt.newestImage().thenAccept(url -> {
            if (url != null) {
                javafx.application.Platform.runLater(() -> RemoteImage.load(url, 1920, 1080, 0,
                        RemoteImage.Shape.ROUNDED, this::show));
            }
        });
    }

    private void show(Image image) {
        picture.setImage(image);
        requestLayout();
    }

    @Override
    protected void layoutChildren() {
        super.layoutChildren();
        Image image = picture.getImage();
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
            return;
        }
        // Cover the window: scale to the larger of the two ratios and centre.
        double scale = Math.max(getWidth() / image.getWidth(), getHeight() / image.getHeight());
        picture.setFitWidth(image.getWidth() * scale);
        picture.setFitHeight(image.getHeight() * scale);
        picture.relocate((getWidth() - picture.getFitWidth()) / 2, (getHeight() - picture.getFitHeight()) / 2);
    }
}
