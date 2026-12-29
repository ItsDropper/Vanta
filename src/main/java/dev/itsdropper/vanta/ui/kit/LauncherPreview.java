package dev.itsdropper.vanta.ui.kit;

import javafx.scene.AccessibleRole;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;

/**
 * A miniature of the home screen drawn with the live theme colours, so a theme or accent change
 * is visible without leaving Appearance.
 */
public final class LauncherPreview extends Pane {
    private static final double WIDTH = 400;
    private static final double HEIGHT = 226;

    public LauncherPreview() {
        getStyleClass().add("launcher-preview");
        setMinSize(WIDTH, HEIGHT);
        setPrefSize(WIDTH, HEIGHT);
        setMaxSize(WIDTH, HEIGHT);
        setAccessibleRole(AccessibleRole.IMAGE_VIEW);
        setAccessibleText("Preview of the home screen in the current theme");

        add("preview-nav", 14, 12, 40, 7);
        add("preview-nav-muted", 66, 12, 26, 7);
        add("preview-nav-muted", 100, 12, 34, 7);
        add("preview-art", 214, 30, 172, 132);
        add("preview-title", 22, 92, 148, 18);
        add("preview-line", 22, 118, 96, 7);
        add("preview-play", 22, 136, 88, 26);
        add("preview-hotbar", 78, 176, 244, 38);
        for (int slot = 0; slot < 8; slot++) {
            add(slot == 0 ? "preview-slot-selected" : "preview-slot", 85 + slot * 29, 182, 26, 26);
        }
    }

    private void add(String style, double x, double y, double width, double height) {
        Region region = new Region();
        region.getStyleClass().add(style);
        region.resizeRelocate(x, y, width, height);
        region.setManaged(false);
        getChildren().add(region);
    }
}
