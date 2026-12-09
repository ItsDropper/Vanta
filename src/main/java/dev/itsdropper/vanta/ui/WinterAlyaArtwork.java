package dev.itsdropper.vanta.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.control.Label;

import java.io.InputStream;

/** Shared, local-only artwork composition for the Winter Alya appearance. */
public final class WinterAlyaArtwork {
    public static final String RESOURCE_DIRECTORY = "/images/themes/";
    public static final String PORTRAIT_RESOURCE = RESOURCE_DIRECTORY + "winter-alya-portrait.png";
    public static final String BANNER_RESOURCE = RESOURCE_DIRECTORY + "winter-alya-banner.png";
    /** Original upload name accepted so mobile users do not need to rename the banner. */
    public static final String BANNER_UPLOAD_RESOURCE = RESOURCE_DIRECTORY + "file_0000000086ec82109a1dc3776d18c3cc.png";

    private WinterAlyaArtwork() {}

    public static HBox createAppearanceHero() {
        StackPane artwork = new StackPane();
        artwork.getStyleClass().add("winter-alya-artwork");
        artwork.setMinSize(190, 220);
        artwork.setPrefSize(220, 250);
        artwork.setMaxSize(240, 270);

        ImageView banner = firstAvailableImage(BANNER_RESOURCE, BANNER_UPLOAD_RESOURCE);
        if (banner != null) {
            banner.setFitWidth(220);
            banner.setFitHeight(250);
            banner.setPreserveRatio(false);
            banner.getStyleClass().add("winter-alya-banner");
            artwork.getChildren().add(banner);
        }

        ImageView portrait = image(PORTRAIT_RESOURCE);
        if (portrait != null) {
            portrait.setFitWidth(220);
            portrait.setFitHeight(250);
            portrait.setPreserveRatio(true);
            portrait.setSmooth(true);
            portrait.setCache(true);
            artwork.getChildren().add(portrait);
        } else {
            Label placeholder = new Label("WINTER ALYA");
            placeholder.getStyleClass().add("winter-alya-artwork-placeholder");
            artwork.getChildren().add(placeholder);
        }

        VBox copy = new VBox(9);
        copy.setAlignment(Pos.CENTER_LEFT);
        copy.setPadding(new Insets(22, 24, 22, 8));
        Label eyebrow = new Label("VANTA THEME · 01");
        eyebrow.getStyleClass().add("winter-alya-eyebrow");
        Label title = new Label("Winter Alya");
        title.getStyleClass().add("winter-alya-title");
        Label description = new Label(
                "A quiet winter palette. Frosted whites, glacial blues and deep midnight surfaces, anchored by Vanta Blue."
        );
        description.getStyleClass().add("winter-alya-description");
        description.setWrapText(true);
        Label accent = new Label("VANTA BLUE  #0F6BFF");
        accent.getStyleClass().add("winter-alya-accent");
        copy.getChildren().addAll(eyebrow, title, description, accent);

        HBox hero = new HBox(18, artwork, copy);
        hero.getStyleClass().add("winter-alya-hero");
        hero.setAlignment(Pos.CENTER_LEFT);
        hero.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(copy, javafx.scene.layout.Priority.ALWAYS);
        return hero;
    }

    /** Shared image for launcher surfaces that normally show Minecraft scenery. */
    public static Image loadCoverImage() {
        ImageView selected = firstAvailableImage(BANNER_RESOURCE, BANNER_UPLOAD_RESOURCE, PORTRAIT_RESOURCE);
        return selected == null ? null : selected.getImage();
    }

    private static ImageView firstAvailableImage(String... resources) {
        for (String resource : resources) {
            ImageView candidate = image(resource);
            if (candidate != null) return candidate;
        }
        return null;
    }

    private static ImageView image(String resource) {
        try (InputStream stream = WinterAlyaArtwork.class.getResourceAsStream(resource)) {
            if (stream == null) return null;
            Image image = new Image(stream);
            if (image.isError() || image.getWidth() <= 0 || image.getHeight() <= 0) return null;
            return new ImageView(image);
        } catch (Exception ignored) {
            return null;
        }
    }
}
