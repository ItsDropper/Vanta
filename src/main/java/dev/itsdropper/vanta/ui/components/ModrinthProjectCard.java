package dev.itsdropper.vanta.ui.components;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Background;
import javafx.scene.layout.BackgroundImage;
import javafx.scene.layout.BackgroundPosition;
import javafx.scene.layout.BackgroundRepeat;
import javafx.scene.layout.BackgroundSize;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Shared project-card layout used by the global and instance Modrinth browsers.
 * The views own data mapping and actions; this component owns presentation.
 */
public final class ModrinthProjectCard extends VBox {
    /** Height every grid card is given, so a row never depends on how a description wraps. */
    public static final double GRID_CARD_HEIGHT = 244;

    private static final double BANNER_HEIGHT = 92;
    private static final double ICON_SIZE = 44;

    /**
     * A project icon at a fixed size. The corners are rounded in the bitmap, so
     * no clip is needed and the icon scrolls as cheaply as plain text.
     */
    public static Node iconNode(String url, int size) {
        ImageView view = new ImageView();
        view.setFitWidth(size);
        view.setFitHeight(size);
        view.setSmooth(true);
        view.setMouseTransparent(true);
        StackPane box = new StackPane(view);
        box.setMinSize(size, size);
        box.setPrefSize(size, size);
        box.setMaxSize(size, size);
        box.getStyleClass().add("mod-icon-box");
        RemoteImage.load(url, size, size, Math.max(8, size * 0.22), RemoteImage.Shape.ROUNDED, view::setImage);
        return box;
    }

    /**
     * Grid card with a crisp project-gallery banner behind the icon. If the gallery
     * artwork is unavailable, the project icon is used as a resilient fallback.
     */
    public ModrinthProjectCard(
            String iconUrl,
            String bannerUrl,
            Label title,
            Label author,
            Label description,
            int downloads,
            Button menuButton,
            Button actionButton,
            Runnable onOpen
    ) {
        super(0);
        getStyleClass().addAll("modrinth-project-card", "modrinth-banner-card");

        StackPane banner = new StackPane();
        banner.getStyleClass().add("modrinth-banner");
        banner.setMinHeight(BANNER_HEIGHT);
        banner.setPrefHeight(BANNER_HEIGHT);
        banner.setMaxHeight(BANNER_HEIGHT);
        // Keep artwork in an ImageView child instead of setting StackPane's
        // Background: the .modrinth-banner CSS background-color otherwise
        // overrides the programmatically assigned image background.
        ImageView bannerImage = new ImageView();
        bannerImage.setPreserveRatio(true);
        bannerImage.setSmooth(true);
        bannerImage.setMouseTransparent(true);
        bannerImage.fitWidthProperty().bind(banner.widthProperty());
        bannerImage.setFitHeight(BANNER_HEIGHT);
        // Crop the source to the card's actual aspect ratio, then scale it
        // without distortion. Recalculate when the responsive card resizes.
        Runnable updateViewport = () -> updateBannerViewport(bannerImage, banner);
        banner.widthProperty().addListener((obs, oldWidth, newWidth) -> updateViewport.run());
        bannerImage.imageProperty().addListener((obs, oldImage, newImage) -> updateViewport.run());
        java.util.function.Consumer<javafx.scene.image.Image> applyBanner = bannerImage::setImage;
        if (bannerUrl != null && !bannerUrl.isBlank()) {
            RemoteImage.load(bannerUrl, 420, (int) BANNER_HEIGHT, 11, RemoteImage.Shape.BANNER,
                    applyBanner, () -> RemoteImage.load(iconUrl, 420, (int) BANNER_HEIGHT, 11,
                            RemoteImage.Shape.BANNER, applyBanner));
        } else {
            RemoteImage.load(iconUrl, 420, (int) BANNER_HEIGHT, 11, RemoteImage.Shape.BANNER, applyBanner);
        }
        Region fade = new Region();
        fade.getStyleClass().add("modrinth-banner-fade");
        fade.setMouseTransparent(true);
        Node icon = iconNode(iconUrl, (int) ICON_SIZE);
        StackPane.setAlignment(icon, Pos.BOTTOM_LEFT);
        StackPane.setMargin(icon, new Insets(0, 0, 10, 14));
        banner.getChildren().addAll(bannerImage, fade, icon);

        title.getStyleClass().add("modrinth-project-title");
        title.setMinWidth(0);
        title.setMaxWidth(Double.MAX_VALUE);
        author.getStyleClass().add("modrinth-project-author");
        author.setMinWidth(0);
        author.setMaxWidth(Double.MAX_VALUE);
        String authorText = author.getText() == null ? "" : author.getText().trim();
        String downloadsText = downloads > 0 ? compactNumber(downloads) + " downloads" : "";
        author.setText(authorText.isEmpty() ? downloadsText
                : downloadsText.isEmpty() ? authorText : authorText + "  ·  " + downloadsText);
        author.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        description.getStyleClass().add("modrinth-project-description");
        description.setWrapText(true);
        description.setMinHeight(34);
        description.setPrefHeight(34);
        description.setMaxHeight(34);

        Region grow = new Region();
        VBox.setVgrow(grow, Priority.ALWAYS);
        Region footerSpace = new Region();
        HBox.setHgrow(footerSpace, Priority.ALWAYS);
        HBox footer = new HBox(8, actionButton, footerSpace, menuButton);
        footer.setAlignment(Pos.CENTER_LEFT);

        VBox body = new VBox(2, title, author, description, grow, footer);
        body.setPadding(new Insets(10, 14, 14, 14));
        VBox.setVgrow(body, Priority.ALWAYS);

        getChildren().addAll(banner, body);
        setMinHeight(0);
        setCursor(javafx.scene.Cursor.HAND);
        if (onOpen != null) {
            setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY
                        && !(event.getTarget() instanceof Button)
                        && !isInsideButton(event.getTarget())) {
                    onOpen.run();
                }
            });
        }
    }

    private static boolean hasBannerArtwork(String iconUrl, String bannerUrl) {
        return (bannerUrl != null && !bannerUrl.isBlank())
                || (iconUrl != null && !iconUrl.isBlank());
    }

    private static StackPane createBannerHeader(String iconUrl, String bannerUrl) {
        StackPane banner = new StackPane();
        banner.getStyleClass().add("modrinth-banner");
        banner.setMinHeight(BANNER_HEIGHT);
        banner.setPrefHeight(BANNER_HEIGHT);
        banner.setMaxHeight(BANNER_HEIGHT);
        ImageView bannerImage = new ImageView();
        bannerImage.setPreserveRatio(false);
        bannerImage.setSmooth(true);
        bannerImage.setMouseTransparent(true);
        bannerImage.fitWidthProperty().bind(banner.widthProperty());
        bannerImage.setFitHeight(BANNER_HEIGHT);
        java.util.function.Consumer<javafx.scene.image.Image> apply = bannerImage::setImage;
        if (bannerUrl != null && !bannerUrl.isBlank()) {
            RemoteImage.load(bannerUrl, 420, (int) BANNER_HEIGHT, 11, RemoteImage.Shape.BANNER,
                    apply, () -> RemoteImage.load(iconUrl, 420, (int) BANNER_HEIGHT, 11,
                            RemoteImage.Shape.BANNER, apply));
        } else {
            RemoteImage.load(iconUrl, 420, (int) BANNER_HEIGHT, 11, RemoteImage.Shape.BANNER, apply);
        }
        banner.getChildren().add(bannerImage);
        return banner;
    }

    private static void updateBannerViewport(ImageView imageView, StackPane banner) {
        javafx.scene.image.Image image = imageView.getImage();
        double targetWidth = banner.getWidth();
        double targetHeight = BANNER_HEIGHT;
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0
                || targetWidth <= 0 || targetHeight <= 0) {
            imageView.setViewport(null);
            return;
        }

        double imageWidth = image.getWidth();
        double imageHeight = image.getHeight();
        double targetRatio = targetWidth / targetHeight;
        double imageRatio = imageWidth / imageHeight;
        if (imageRatio > targetRatio) {
            double cropWidth = imageHeight * targetRatio;
            imageView.setViewport(new Rectangle2D(
                    (imageWidth - cropWidth) / 2.0, 0, cropWidth, imageHeight));
        } else {
            double cropHeight = imageWidth / targetRatio;
            imageView.setViewport(new Rectangle2D(
                    0, (imageHeight - cropHeight) / 2.0, imageWidth, cropHeight));
        }
    }

    private static boolean isInsideButton(Object target) {
        Node node = target instanceof Node n ? n : null;
        while (node != null) {
            if (node instanceof Button) {
                return true;
            }
            node = node.getParent();
        }
        return false;
    }

    public ModrinthProjectCard(
            Node icon,
            Label title,
            Label author,
            Label description,
            Node tags,
            int downloads,
            int followers,
            String updated,
            Button menuButton,
            Button installButton,
            boolean grid,
            Runnable onOpen
    ) {
        this(icon, title, author, description, tags, downloads, followers, updated,
                null, null, menuButton, installButton, grid, onOpen);
    }

    public ModrinthProjectCard(
            Node icon,
            Label title,
            Label author,
            Label description,
            Node tags,
            int downloads,
            int followers,
            String updated,
            String iconUrl,
            String bannerUrl,
            Button menuButton,
            Button installButton,
            boolean grid,
            Runnable onOpen
    ) {
        super(12);
        title.getStyleClass().add("modrinth-project-title");
        author.getStyleClass().add("modrinth-project-author");
        description.getStyleClass().add("modrinth-project-description");
        description.setWrapText(true);
        description.setMaxHeight(42);

        HBox titleLine = new HBox(8, title, author);
        titleLine.setAlignment(Pos.CENTER_LEFT);
        VBox information = new VBox(5, titleLine, description, tags);
        HBox.setHgrow(information, Priority.ALWAYS);

        HBox stats = new HBox(14,
                statLine(IconView.Type.DOWNLOAD, compactNumber(downloads)),
                statLine(IconView.Type.STAR, compactNumber(followers)));
        if (updated != null && !updated.isBlank()) {
            stats.getChildren().add(statLine(IconView.Type.CLOCK, updated));
        }
        stats.getStyleClass().add("modrinth-project-stats");
        stats.setAlignment(Pos.CENTER_LEFT);

        setPadding(new Insets(16));
        getStyleClass().add("modrinth-project-card");

        if (grid) {
            VBox names = new VBox(2, title, author);
            names.setAlignment(Pos.CENTER_LEFT);
            names.setMinWidth(0);
            HBox.setHgrow(names, Priority.ALWAYS);
            HBox nameLine = new HBox(8, names, menuButton);
            nameLine.setAlignment(Pos.TOP_LEFT);
            description.setMaxHeight(40);
            VBox right = new VBox(6, nameLine, description);
            right.setMinWidth(0);
            HBox.setHgrow(right, Priority.ALWAYS);
            HBox heading = new HBox(12, icon, right);
            heading.setAlignment(Pos.TOP_LEFT);
            Region grow = new Region();
            VBox.setVgrow(grow, Priority.ALWAYS);
            Region footerSpace = new Region();
            HBox.setHgrow(footerSpace, Priority.ALWAYS);
            HBox footer = new HBox(10, stats, footerSpace, installButton);
            footer.setAlignment(Pos.CENTER_LEFT);
            if (hasBannerArtwork(iconUrl, bannerUrl)) {
                getChildren().add(createBannerHeader(iconUrl, bannerUrl));
            }
            getChildren().addAll(heading, tags, grow, footer);
            getStyleClass().add("modrinth-project-grid-card");
        } else {
            HBox actions = new HBox(8, menuButton, installButton);
            actions.setAlignment(Pos.CENTER_RIGHT);
            VBox right = new VBox(8, stats, actions);
            right.setAlignment(Pos.CENTER_RIGHT);
            stats.setAlignment(Pos.CENTER_RIGHT);
            HBox row = new HBox(14, icon, information, right);
            row.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(information, Priority.ALWAYS);
            if (hasBannerArtwork(iconUrl, bannerUrl)) {
                getChildren().add(createBannerHeader(iconUrl, bannerUrl));
            }
            getChildren().add(row);
        }

        setCursor(javafx.scene.Cursor.HAND);
        if (onOpen != null) {
            setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY
                        && !(event.getTarget() instanceof Button)) {
                    onOpen.run();
                }
            });
        }
    }

    private HBox statLine(IconView.Type symbol, String value) {
        javafx.scene.Node icon = IconView.create(symbol, 13);
        icon.getStyleClass().add("modrinth-stat-icon");
        Label text = new Label(value);
        text.getStyleClass().add("modrinth-stat-value");
        HBox line = new HBox(6, icon, text);
        line.setAlignment(Pos.CENTER_RIGHT);
        return line;
    }

    private static String compactNumber(long value) {
        if (value >= 1_000_000_000L) return String.format(java.util.Locale.ROOT, "%.1fB", value / 1_000_000_000.0);
        if (value >= 1_000_000L) return String.format(java.util.Locale.ROOT, "%.1fM", value / 1_000_000.0);
        if (value >= 10_000L) return String.format(java.util.Locale.ROOT, "%.1fK", value / 1_000.0);
        return String.format(java.util.Locale.ROOT, "%,d", value);
    }
}
