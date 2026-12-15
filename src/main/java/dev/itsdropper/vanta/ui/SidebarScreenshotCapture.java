package dev.itsdropper.vanta.ui;

import dev.itsdropper.vanta.ui.components.Sidebar;
import javafx.animation.PauseTransition;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.SnapshotParameters;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.util.Duration;
import javafx.stage.Window;
import javafx.scene.robot.Robot;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;

/** Captures all top-level sidebar destinations from a running JavaFX scene. */
public final class SidebarScreenshotCapture {
    private static final double PAGE_SETTLE_MILLIS = 1600.0;
    private static final int OVERVIEW_COLUMNS = 3;
    private static final int THUMBNAIL_WIDTH = 480;
    private static final int THUMBNAIL_HEIGHT = 300;
    private static final int LABEL_HEIGHT = 38;

    private static int lastNativeFingerprint;

    private static void logArtPanes(Node node, String label) {
        if (node instanceof dev.itsdropper.vanta.ui.kit.ArtPane art) {
            System.out.println("[" + label + "] " + art.diagnostic()
                    + " inScene=" + (art.getScene() != null) + " treeVisible=" + isTreeVisible(art));
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                logArtPanes(child, label);
            }
        }
    }

    private static boolean isTreeVisible(Node node) {
        for (Node n = node; n != null; n = n.getParent()) {
            if (!n.isVisible()) return false;
        }
        return true;
    }

    private SidebarScreenshotCapture() {
    }

    public static void capture(
            Parent root,
            Consumer<Sidebar.Page> navigate,
            Path outputDirectory,
            Consumer<Throwable> completion
    ) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(navigate, "navigate");
        Objects.requireNonNull(outputDirectory, "outputDirectory");
        Objects.requireNonNull(completion, "completion");

        try {
            Files.createDirectories(outputDirectory);
            List<Sidebar.Page> pages = List.of(Sidebar.Page.values());
            capturePage(root, navigate, outputDirectory, completion, pages, 0);
        } catch (Throwable failure) {
            completion.accept(failure);
        }
    }

    private static void capturePage(
            Parent root,
            Consumer<Sidebar.Page> navigate,
            Path outputDirectory,
            Consumer<Throwable> completion,
            List<Sidebar.Page> pages,
            int index
    ) {
        if (index >= pages.size()) {
            try {
                writeIndex(outputDirectory, pages);
                writeOverview(outputDirectory, pages);
                completion.accept(null);
            } catch (Throwable failure) {
                completion.accept(failure);
            }
            return;
        }

        Sidebar.Page page = pages.get(index);
        try {
            navigate.accept(page);
        } catch (Throwable failure) {
            completion.accept(failure);
            return;
        }

        PauseTransition settle = new PauseTransition(Duration.millis(PAGE_SETTLE_MILLIS));
        settle.setOnFinished(event -> {
            try {
                root.applyCss();
                root.layout();
                if (index == 0) {
                    System.out.printf(Locale.ROOT,
                            "UI capture scene: attached=%s scene=%.0fx%.0f root=%.0fx%.0f%n",
                            root.getScene() != null,
                            root.getScene() == null ? 0.0 : root.getScene().getWidth(),
                            root.getScene() == null ? 0.0 : root.getScene().getHeight(),
                            root.getLayoutBounds().getWidth(),
                            root.getLayoutBounds().getHeight());
                    dumpNodeTree(root, 0, 4);
                }
                logArtPanes(root, page.name());
                BufferedImage image = captureVisibleWindow(
                        root,
                        outputDirectory.resolve("debug-native.png"),
                        outputDirectory.resolve("debug-node.png")
                );
                writePng(image, outputDirectory.resolve(fileName(page)));
            } catch (Throwable failure) {
                completion.accept(failure);
                return;
            }
            capturePage(root, navigate, outputDirectory, completion, pages, index + 1);
        });
        settle.play();
    }


    /** A named non-sidebar destination captured from the same production scene. */
    public record CaptureTarget(String slug, String title, Runnable navigate) {
        public CaptureTarget {
            Objects.requireNonNull(slug, "slug");
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(navigate, "navigate");
            if (!slug.matches("[a-z0-9-]+")) {
                throw new IllegalArgumentException("Screenshot slug must be lowercase kebab-case");
            }
        }
    }

    /**
     * Captures nested production views separately from the stable sidebar set.
     * Keeping these in an additional directory preserves the sidebar artifact
     * contract while expanding visual coverage.
     */
    public static void captureAdditional(
            Parent root,
            List<CaptureTarget> targets,
            Path outputDirectory,
            Consumer<Throwable> completion
    ) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(targets, "targets");
        Objects.requireNonNull(outputDirectory, "outputDirectory");
        Objects.requireNonNull(completion, "completion");
        try {
            Files.createDirectories(outputDirectory);
            captureAdditionalPage(root, targets, outputDirectory, completion, 0);
        } catch (Throwable failure) {
            completion.accept(failure);
        }
    }

    private static void captureAdditionalPage(
            Parent root,
            List<CaptureTarget> targets,
            Path outputDirectory,
            Consumer<Throwable> completion,
            int index
    ) {
        if (index >= targets.size()) {
            try {
                writeAdditionalIndex(outputDirectory, targets);
                writeAdditionalOverview(outputDirectory, targets);
                completion.accept(null);
            } catch (Throwable failure) {
                completion.accept(failure);
            }
            return;
        }

        CaptureTarget target = targets.get(index);
        try {
            target.navigate().run();
        } catch (Throwable failure) {
            completion.accept(new IOException("Could not navigate to UI view: " + target.title(), failure));
            return;
        }

        PauseTransition settle = new PauseTransition(Duration.millis(PAGE_SETTLE_MILLIS));
        settle.setOnFinished(event -> {
            try {
                root.applyCss();
                root.layout();
                BufferedImage image = captureVisibleWindow(
                        root,
                        outputDirectory.resolve("debug-native.png"),
                        outputDirectory.resolve("debug-node.png")
                );
                writePng(image, outputDirectory.resolve(additionalFileName(index, target)));
                System.out.println("Captured additional UI view: " + target.title());
            } catch (Throwable failure) {
                completion.accept(new IOException("Screenshot failed for UI view: " + target.title(), failure));
                return;
            }
            captureAdditionalPage(root, targets, outputDirectory, completion, index + 1);
        });
        settle.play();
    }

    private static String additionalFileName(int index, CaptureTarget target) {
        return String.format(Locale.ROOT, "%02d-%s.png", index + 10, target.slug());
    }

    private static void writeAdditionalIndex(
            Path outputDirectory,
            List<CaptureTarget> targets
    ) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("# Vanta additional UI screenshots");
        lines.add("");
        lines.add("Production JavaFX views not represented by the sidebar destinations.");
        lines.add("");
        lines.add("![Additional UI views](overview.png)");
        lines.add("");
        for (int i = 0; i < targets.size(); i++) {
            CaptureTarget target = targets.get(i);
            lines.add(String.format(Locale.ROOT, "%02d. %s — %s",
                    i + 10, target.title(), additionalFileName(i, target)));
        }
        lines.add("");
        Files.writeString(outputDirectory.resolve("index.md"),
                String.join(System.lineSeparator(), lines),
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
    }

    private static void writeAdditionalOverview(
            Path outputDirectory,
            List<CaptureTarget> targets
    ) throws IOException {
        int rows = (int) Math.ceil(targets.size() / (double) OVERVIEW_COLUMNS);
        int cellHeight = THUMBNAIL_HEIGHT + LABEL_HEIGHT;
        BufferedImage overview = new BufferedImage(
                OVERVIEW_COLUMNS * THUMBNAIL_WIDTH,
                rows * cellHeight,
                BufferedImage.TYPE_INT_RGB
        );

        Graphics2D graphics = overview.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            graphics.setColor(new Color(11, 13, 18));
            graphics.fillRect(0, 0, overview.getWidth(), overview.getHeight());
            graphics.setFont(new Font("SansSerif", Font.BOLD, 15));

            for (int i = 0; i < targets.size(); i++) {
                CaptureTarget target = targets.get(i);
                BufferedImage screenshot = ImageIO.read(
                        outputDirectory.resolve(additionalFileName(i, target)).toFile());
                if (screenshot == null) {
                    throw new IOException("Could not decode screenshot for " + target.title());
                }
                int column = i % OVERVIEW_COLUMNS;
                int row = i / OVERVIEW_COLUMNS;
                int x = column * THUMBNAIL_WIDTH;
                int y = row * cellHeight;
                graphics.drawImage(screenshot, x, y, THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT, null);
                graphics.setColor(new Color(19, 23, 32));
                graphics.fillRect(x, y + THUMBNAIL_HEIGHT, THUMBNAIL_WIDTH, LABEL_HEIGHT);
                graphics.setColor(new Color(235, 239, 247));
                graphics.drawString(target.title(), x + 16, y + THUMBNAIL_HEIGHT + 24);
            }
        } finally {
            graphics.dispose();
        }

        if (!ImageIO.write(overview, "png", outputDirectory.resolve("overview.png").toFile())) {
            throw new IOException("No PNG image writer is available for the additional overview");
        }
    }

    private static void dumpNodeTree(Node node, int depth, int maxDepth) {
        String indent = "  ".repeat(depth);
        var bounds = node.getBoundsInLocal();
        System.out.printf(Locale.ROOT,
                "%s%s visible=%s managed=%s opacity=%.2f bounds=%.1fx%.1f%n",
                indent,
                node.getClass().getSimpleName(),
                node.isVisible(),
                node.isManaged(),
                node.getOpacity(),
                bounds.getWidth(),
                bounds.getHeight());

        if (depth >= maxDepth || !(node instanceof Parent parent)) {
            return;
        }
        int childCount = parent.getChildrenUnmodifiable().size();
        int shown = Math.min(childCount, 24);
        for (int i = 0; i < shown; i++) {
            dumpNodeTree(parent.getChildrenUnmodifiable().get(i), depth + 1, maxDepth);
        }
        if (childCount > shown) {
            System.out.println(indent + "  … " + (childCount - shown) + " more children");
        }
    }

    /**
     * Captures the visible native window first. Some headless JavaFX software
     * pipelines return a mostly empty node snapshot despite a correctly laid-out
     * scene, so on-screen pixels are the authoritative screenshot source.
     */
    private static BufferedImage captureVisibleWindow(
            Parent root,
            Path nativeDiagnostic,
            Path nodeDiagnostic
    ) throws IOException {
        // The window grab can show a frame the software renderer has not repainted yet (the scene graph
        // already holds the new page and its pictures), so render the scene itself first.
        try {
            root.applyCss();
            root.layout();
            SnapshotParameters direct = new SnapshotParameters();
            direct.setFill(javafx.scene.paint.Color.web("#0B0D12"));
            if (root.getScene() != null) {
                // Content that overflows the window must not make the picture taller than the window.
                direct.setViewport(new javafx.geometry.Rectangle2D(
                        root.getLayoutBounds().getMinX(), root.getLayoutBounds().getMinY(),
                        root.getScene().getWidth(), root.getScene().getHeight()));
            }
            BufferedImage rendered = toBufferedImage(root.snapshot(direct, null));
            if (hasVisualVariation(rendered)) {
                return rendered;
            }
        } catch (RuntimeException snapshotFailure) {
            System.err.println("JavaFX snapshot failed, trying the window grab: " + snapshotFailure);
        }
        Window window = root.getScene() == null ? null : root.getScene().getWindow();
        if (window != null && window.isShowing()) {
            int x = (int) Math.floor(window.getX());
            int y = (int) Math.floor(window.getY());
            int width = (int) Math.ceil(window.getWidth());
            int height = (int) Math.ceil(window.getHeight());
            if (width > 0 && height > 0) {
                try {
                    WritableImage screen = new Robot().getScreenCapture(
                            null, x, y, width, height, true
                    );
                    BufferedImage captured = toBufferedImage(screen);
                    int fingerprint = java.util.Arrays.hashCode(
                            captured.getRGB(0, 0, captured.getWidth(), captured.getHeight(), null, 0, captured.getWidth()));
                    if (hasVisualVariation(captured)) {
                        if (fingerprint != lastNativeFingerprint) {
                            lastNativeFingerprint = fingerprint;
                            return captured;
                        }
                        // The window grabbed the same pixels as the previous page: the frame is stale, so render the scene directly.
                        System.err.println("Native window capture repeated the previous page; using a JavaFX snapshot.");
                    } else {
                    writePngUnchecked(captured, nativeDiagnostic);
                    System.err.println("Native window capture was blank; preserved debug-native.png.");
                    }
                } catch (RuntimeException failure) {
                    System.err.println("Native window capture unavailable; trying JavaFX node snapshot: "
                            + failure.getMessage());
                }
            }
        }

        root.applyCss();
        root.layout();
        SnapshotParameters parameters = new SnapshotParameters();
        parameters.setFill(javafx.scene.paint.Color.web("#0B0D12"));
        BufferedImage fallback = toBufferedImage(root.snapshot(parameters, null));
        if (!hasVisualVariation(fallback)) {
            writePngUnchecked(fallback, nodeDiagnostic);
            System.err.println("JavaFX node capture was blank; preserved debug-node.png.");
            throw new IOException("Both native window and JavaFX node captures are blank or unrendered");
        }
        return fallback;
    }

    private static BufferedImage toBufferedImage(WritableImage image) throws IOException {
        int width = (int) Math.ceil(image.getWidth());
        int height = (int) Math.ceil(image.getHeight());
        if (width <= 0 || height <= 0) {
            throw new IOException("JavaFX produced an empty screenshot");
        }
        PixelReader reader = image.getPixelReader();
        if (reader == null) {
            throw new IOException("JavaFX screenshot has no pixel reader");
        }

        int[] pixels = new int[width * height];
        reader.getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width);
        BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        buffered.setRGB(0, 0, width, height, pixels, 0, width);
        return buffered;
    }

    private static boolean hasVisualVariation(BufferedImage image) {
        if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
            return false;
        }

        int width = image.getWidth();
        int height = image.getHeight();
        int[] samples = image.getRGB(0, 0, width, height, null, 0, width);
        Set<Integer> sampledColors = new HashSet<>();
        int sampleStep = Math.max(1, samples.length / 12_000);
        for (int i = 0; i < samples.length; i += sampleStep) {
            sampledColors.add(samples[i]);
            if (sampledColors.size() >= 64) {
                return true;
            }
        }
        return sampledColors.size() >= 32;
    }

    private static void writePng(BufferedImage image, Path destination) throws IOException {
        writePngUnchecked(image, destination);
        if (!hasVisualVariation(image)) {
            throw new IOException("Screenshot appears blank or unrendered");
        }
    }

    private static void writePngUnchecked(BufferedImage image, Path destination) throws IOException {
        if (!ImageIO.write(image, "png", destination.toFile())) {
            throw new IOException("No PNG image writer is available");
        }
    }

    private static void writeIndex(Path outputDirectory, List<Sidebar.Page> pages) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("# Vanta sidebar screenshots");
        lines.add("");
        lines.add("Captured from production JavaFX views at the launcher screenshot viewport.");
        lines.add("");
        lines.add("![All sidebar destinations](overview.png)");
        lines.add("");
        for (int i = 0; i < pages.size(); i++) {
            Sidebar.Page page = pages.get(i);
            lines.add(String.format(Locale.ROOT, "%02d. %s — %s — %s",
                    i + 1, page.title(), fileName(page), page.description()));
        }
        lines.add("");
        Files.writeString(outputDirectory.resolve("index.md"),
                String.join(System.lineSeparator(), lines),
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
    }

    /** Builds a compact overview while preserving each full-size page PNG. */
    private static void writeOverview(Path outputDirectory, List<Sidebar.Page> pages) throws IOException {
        int rows = (int) Math.ceil(pages.size() / (double) OVERVIEW_COLUMNS);
        int cellHeight = THUMBNAIL_HEIGHT + LABEL_HEIGHT;
        BufferedImage overview = new BufferedImage(
                OVERVIEW_COLUMNS * THUMBNAIL_WIDTH,
                rows * cellHeight,
                BufferedImage.TYPE_INT_RGB
        );

        Graphics2D graphics = overview.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            graphics.setColor(new Color(11, 13, 18));
            graphics.fillRect(0, 0, overview.getWidth(), overview.getHeight());
            graphics.setFont(new Font("SansSerif", Font.BOLD, 15));

            for (int i = 0; i < pages.size(); i++) {
                Sidebar.Page page = pages.get(i);
                BufferedImage screenshot = ImageIO.read(outputDirectory.resolve(fileName(page)).toFile());
                if (screenshot == null) {
                    throw new IOException("Could not decode screenshot for " + page.title());
                }

                int column = i % OVERVIEW_COLUMNS;
                int row = i / OVERVIEW_COLUMNS;
                int x = column * THUMBNAIL_WIDTH;
                int y = row * cellHeight;
                graphics.drawImage(screenshot, x, y, THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT, null);
                graphics.setColor(new Color(19, 23, 32));
                graphics.fillRect(x, y + THUMBNAIL_HEIGHT, THUMBNAIL_WIDTH, LABEL_HEIGHT);
                graphics.setColor(new Color(235, 239, 247));
                graphics.drawString(
                        String.format(Locale.ROOT, "%d  %s", i + 1, page.title()),
                        x + 16,
                        y + THUMBNAIL_HEIGHT + 24
                );
            }
        } finally {
            graphics.dispose();
        }

        if (!ImageIO.write(overview, "png", outputDirectory.resolve("overview.png").toFile())) {
            throw new IOException("No PNG image writer is available for the overview");
        }
    }

    private static String fileName(Sidebar.Page page) {
        String slug = page.title().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
        return String.format(Locale.ROOT, "%02d-%s.png", page.ordinal() + 1, slug);
    }
}
