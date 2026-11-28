package dev.itsdropper.vanta.ui.kit;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.shape.SVGPath;

/**
 * The Vanta mark and wordmark. The mark is a V cut into two facets, a gold
 * left arm and a lighter right arm that stops short of the point, and the
 * wordmark sets VANTA in Poppins Bold with open letter spacing.
 */
public final class VantaLogo {

    private VantaLogo() {
    }

    /** Official launcher mark (720 x 487): a V whose wings meet at a rounded point. */
    private static final String LAUNCHER_PATH =
            "M0 5Q0 0 5 0L95 0C130 0 155 20 180 45L285 155C310 180 325 205 328 233L349 443A9 9 0 0 0 367 443L387 233C390 205 405 180 430 155L535 45C560 20 585 0 620 0L710 0Q715 0 715 5L715 85C715 125 700 155 680 173L376 473Q358 487 340 473L35 173C15 155 0 125 0 85Z";

    /** Official in-game client mark (612 x 483): two open brackets around a core. */
    private static final String CLIENT_PATH =
            "M194 0L267 0Q273 0 273 6L273 76Q273 82 267 82L231 82C209 82 189 94 176 114L107 214C97 228 95 236 95 246C95 256 97 264 107 278L176 379C189 399 209 409 231 409L267 409Q273 409 273 415L273 477Q273 483 267 483L194 483C164 483 141 469 122 444L14 289C4 274 0 261 0 246C0 231 4 218 14 204L122 49C141 24 164 0 194 0ZM418 0L345 0Q339 0 339 6L339 76Q339 82 345 82L381 82C403 82 423 94 436 114L505 214C515 228 517 236 517 246C517 256 515 264 505 278L436 379C423 399 403 409 381 409L345 409Q339 409 339 415L339 477Q339 483 345 483L418 483C448 483 471 469 490 444L598 289C608 274 612 261 612 246C612 231 608 218 598 204L490 49C471 24 448 0 418 0ZM306 143A102 102 0 1 0 306 347A102 102 0 1 0 306 143Z";

    /** The launcher V mark, {@code size} px wide, in the brand blue. */
    public static Node mark(double size) {
        return shape(LAUNCHER_PATH, size, size * 483 / 720);
    }

    /** The in-game client mark, {@code size} px wide, in the brand blue. */
    public static Node clientMark(double size) {
        return shape(CLIENT_PATH, size, size * 483 / 612);
    }

    private static javafx.scene.layout.Region shape(String content, double width, double height) {
        javafx.scene.layout.Region region = new javafx.scene.layout.Region();
        SVGPath path = new SVGPath();
        path.setContent(content);
        region.setShape(path);
        region.setScaleShape(true);
        region.setMinSize(width, height);
        region.setPrefSize(width, height);
        region.setMaxSize(width, height);
        region.getStyleClass().add("vanta-logo-mark");
        region.setMouseTransparent(true);
        region.setAccessibleText("Vanta");
        return region;
    }

    /**
     * VANTA in Poppins Bold, converted to outlines with open letter spacing (409.2 x 70.2).
     * Drawn as a shape, not as text, so it stays sharp at every size and screen scale
     * and never depends on font hinting or on the font having loaded.
     */
    private static final String WORDMARK_PATH =
            "M72.1 0L47.2 70.2L25.8 70.2L0.9 0L19.1 0L36.5 53L54 0L72.1 0ZM136.9 57.8L110.7 57.8L106.5 70.2L88.6 70.2L114 0L133.8 0L159.2 70.2L141.1 70.2L136.9 57.8ZM132.5 44.6L123.8 18.9L115.2 44.6L132.5 44.6ZM243.7 70.2L226.6 70.2L198 26.9L198 70.2L180.9 70.2L180.9 0L198 0L226.6 43.5L226.6 0L243.7 0L243.7 70.2ZM320.6 0L320.6 13.7L302 13.7L302 70.2L284.9 70.2L284.9 13.7L266.3 13.7L266.3 0L320.6 0ZM386.9 57.8L360.7 57.8L356.5 70.2L338.6 70.2L364 0L383.8 0L409.2 70.2L391.1 70.2L386.9 57.8ZM382.5 44.6L373.8 18.9L365.2 44.6L382.5 44.6Z";

    /** The VANTA wordmark; {@code fontSize} is the size of the Poppins text it replaces. */
    public static Node wordmark(double fontSize) {
        double height = fontSize * 0.70;
        javafx.scene.layout.Region word = shape(WORDMARK_PATH, height * 409.2 / 70.2, height);
        word.getStyleClass().remove("vanta-logo-mark");
        word.getStyleClass().add("vanta-logo-word");
        ((SVGPath) word.getShape()).setFillRule(javafx.scene.shape.FillRule.EVEN_ODD);
        return word;
    }

    /** Mark followed by wordmark. */
    public static HBox full(double markSize, double fontSize) {
        HBox box = new HBox(markSize * 0.42, mark(markSize), wordmark(fontSize));
        box.setAlignment(Pos.CENTER_LEFT);
        box.setAccessibleText("Vanta");
        return box;
    }
}
