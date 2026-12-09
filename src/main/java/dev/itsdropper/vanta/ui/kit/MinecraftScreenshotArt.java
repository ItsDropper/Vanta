package dev.itsdropper.vanta.ui.kit;

import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Rectangle;
import javafx.geometry.Rectangle2D;
import dev.itsdropper.vanta.ui.ThemeManager;
import dev.itsdropper.vanta.ui.WinterAlyaArtwork;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A real Minecraft gameplay screenshot for a built-in playstyle profile.
 *
 * Screenshots are loaded lazily from Wikimedia Commons and cached in memory.
 * If the network is unavailable or a source disappears, the normal Vanta
 * procedural cover remains visible instead of leaving an empty card.
 */
public final class MinecraftScreenshotArt extends StackPane {

    private static final Map<String, String> SCREENSHOTS = Map.of(
            "fps-optimized", "https://upload.wikimedia.org/wikipedia/commons/9/9a/Minecraft_-_1.18_mountains.jpg",
            "performance", "https://upload.wikimedia.org/wikipedia/commons/d/dc/Minecraft_-_Frozen_ocean.jpg",
            "vanilla-plus", "https://upload.wikimedia.org/wikipedia/commons/c/ca/Minecraft_-_Taiga.jpg",
            "shaders", "https://upload.wikimedia.org/wikipedia/commons/9/97/Minecraft_-_Lush_caves.jpg",
            "minimal", "https://upload.wikimedia.org/wikipedia/commons/9/9a/Minecraft_-_1.18_mountains.jpg",
            "building", "https://upload.wikimedia.org/wikipedia/commons/c/c3/Xbox_Masterclass_Redstone_circuits.png"
    );

    private static final Map<String, String> SOURCE_PAGES = Map.of(
            "fps-optimized", "https://commons.wikimedia.org/wiki/File:Minecraft_-_1.18_mountains.jpg",
            "performance", "https://commons.wikimedia.org/wiki/File:Minecraft_-_Frozen_ocean.jpg",
            "vanilla-plus", "https://commons.wikimedia.org/wiki/File:Minecraft_-_Taiga.jpg",
            "shaders", "https://commons.wikimedia.org/wiki/File:Minecraft_-_Lush_caves.jpg",
            "minimal", "https://commons.wikimedia.org/wiki/File:Minecraft_-_1.18_mountains.jpg",
            "building", "https://commons.wikimedia.org/wiki/File:Xbox_Masterclass_Redstone_circuits.png"
    );

    private static final Map<String, Image> IMAGE_CACHE = new ConcurrentHashMap<>();

    private final ImageView screenshot = new ImageView();
    private final CoverArt fallback;
    private final Image image;

    public MinecraftScreenshotArt(String profileId) {
        getStyleClass().add("minecraft-screenshot-art");
        String url = imageUrlFor(profileId);
        fallback = new CoverArt(profileId == null ? "Minecraft" : profileId, "fabric");
        fallback.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);

        Image alyaArtwork = ThemeManager.isWinterAlyaActive() ? WinterAlyaArtwork.loadCoverImage() : null;
        image = alyaArtwork != null ? alyaArtwork : IMAGE_CACHE.computeIfAbsent(
                url,
                source -> new Image(source, 1280, 720, true, true, true)
        );

        screenshot.setPreserveRatio(false);
        screenshot.setSmooth(true);
        screenshot.setMouseTransparent(true);
        screenshot.fitWidthProperty().bind(widthProperty());
        screenshot.fitHeightProperty().bind(heightProperty());
        screenshot.setImage(image);
        screenshot.setVisible(false);

        getChildren().setAll(fallback, screenshot);

        image.progressProperty().addListener((observable, oldValue, newValue) -> refreshImage());
        image.errorProperty().addListener((observable, oldValue, newValue) -> {
            if (Boolean.TRUE.equals(newValue)) {
                IMAGE_CACHE.remove(url, image);
            }
            refreshImage();
        });
        widthProperty().addListener((observable, oldValue, newValue) -> updateViewport());
        heightProperty().addListener((observable, oldValue, newValue) -> updateViewport());

        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        clip.setArcWidth(16);
        clip.setArcHeight(16);
        setClip(clip);
        setMinSize(0, 0);

        refreshImage();
    }

    /** True only when this profile has its own deliberate screenshot mapping. */
    public static boolean hasScreenshot(String profileId) {
        String key = profileId == null ? "" : profileId.toLowerCase(java.util.Locale.ROOT);
        return SCREENSHOTS.containsKey(key);
    }

    /** Returns the verified Wikimedia original-file URL for a profile. */
    public static String imageUrlFor(String profileId) {
        String key = profileId == null ? "" : profileId.toLowerCase(java.util.Locale.ROOT);
        return SCREENSHOTS.getOrDefault(key, SCREENSHOTS.get("vanilla-plus"));
    }

    /** Returns the Commons file page used for attribution for a profile. */
    public static String sourcePageFor(String profileId) {
        String key = profileId == null ? "" : profileId.toLowerCase(java.util.Locale.ROOT);
        return SOURCE_PAGES.getOrDefault(
                key,
                "https://commons.wikimedia.org/wiki/Category:Screenshots_of_Minecraft"
        );
    }

    private void refreshImage() {
        boolean ready = !image.isError()
                && image.getProgress() >= 1.0
                && image.getWidth() > 0
                && image.getHeight() > 0;
        screenshot.setVisible(ready);
        fallback.setVisible(!ready);
        if (ready) {
            updateViewport();
        }
    }

    /** Centre-crops the source to the card's aspect ratio without stretching it. */
    private void updateViewport() {
        double width = getWidth();
        double height = getHeight();
        double sourceWidth = image.getWidth();
        double sourceHeight = image.getHeight();
        if (!screenshot.isVisible() || width <= 0 || height <= 0
                || sourceWidth <= 0 || sourceHeight <= 0) {
            return;
        }

        double targetRatio = width / height;
        double sourceRatio = sourceWidth / sourceHeight;
        double viewportWidth = sourceWidth;
        double viewportHeight = sourceHeight;
        double x = 0;
        double y = 0;

        if (sourceRatio > targetRatio) {
            viewportWidth = sourceHeight * targetRatio;
            x = (sourceWidth - viewportWidth) / 2.0;
        } else {
            viewportHeight = sourceWidth / targetRatio;
            y = (sourceHeight - viewportHeight) / 2.0;
        }

        screenshot.setViewport(new Rectangle2D(x, y, viewportWidth, viewportHeight));
    }
}
