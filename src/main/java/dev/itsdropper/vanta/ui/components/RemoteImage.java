package dev.itsdropper.vanta.ui.components;

import dev.itsdropper.vanta.ui.async.UiExecutor;
import javafx.scene.image.Image;

import javax.imageio.ImageIO;
import org.apache.batik.transcoder.TranscoderException;
import org.apache.batik.transcoder.TranscoderInput;
import org.apache.batik.transcoder.TranscoderOutput;
import org.apache.batik.transcoder.SVGAbstractTranscoder;
import org.apache.batik.transcoder.image.PNGTranscoder;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Area;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Loads remote pictures once, fits them to the size a card needs and rounds
 * the corners in the bitmap itself.
 *
 * <p>Rounding in the picture, rather than with a JavaFX clip on every
 * ImageView, keeps scrolling smooth: a clipped node is redrawn through an
 * off-screen buffer each frame, which is what made long result lists stutter.
 * Results are cached, and requests for the same picture share one download.</p>
 */
public final class RemoteImage {

    /** How the picture is cut to its box. */
    public enum Shape { ROUNDED, ROUNDED_TOP, BANNER }

    private static final int MAX_CACHED = 600;
    private static final int MAX_IMAGE_BYTES = 6 * 1024 * 1024;
    private static final double SCALE = 2.0;

    static {
        // Register the bundled WebP ImageIO provider before the first decode.
        ImageIO.scanForPlugins();
    }
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    private static final Map<String, Image> CACHE = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Image> eldest) {
            return size() > MAX_CACHED;
        }
    };
    private record Listener(Consumer<Image> success, Runnable failure) {}

    private static final Map<String, List<Listener>> PENDING = new java.util.HashMap<>();

    private RemoteImage() {
    }

    /**
     * Delivers the picture on the UI thread. Never throws: a failed download
     * simply never calls back, and the caller keeps its placeholder.
     */
    public static void load(String url, int width, int height, double radius, Shape shape,
                            Consumer<Image> target) {
        load(url, width, height, radius, shape, target, null);
    }

    /** Loads an image and reports an unsuccessful fetch on the UI thread. */
    public static void load(String url, int width, int height, double radius, Shape shape,
                            Consumer<Image> target, Runnable onFailure) {
        if (target == null) return;
        if (url == null || url.isBlank()) {
            dispatchFailure(onFailure);
            return;
        }
        final URI uri;
        try {
            uri = URI.create(url);
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http"))
                    || uri.getHost() == null) {
                dispatchFailure(onFailure);
                return;
            }
        } catch (IllegalArgumentException invalidUrl) {
            dispatchFailure(onFailure);
            return;
        }

        String key = width + "x" + height + "r" + radius + shape + "|" + url;
        synchronized (CACHE) {
            Image cached = CACHE.get(key);
            if (cached != null) {
                target.accept(cached);
                return;
            }
            List<Listener> waiting = PENDING.get(key);
            if (waiting != null) {
                waiting.add(new Listener(target, onFailure));
                return;
            }
            waiting = new ArrayList<>();
            waiting.add(new Listener(target, onFailure));
            PENDING.put(key, waiting);
        }
        try {
            UiExecutor.shared().execute(() -> fetch(key, uri, width, height, radius, shape));
        } catch (RuntimeException rejected) {
            List<Listener> waiting;
            synchronized (CACHE) {
                waiting = PENDING.remove(key);
            }
            dispatchFailures(waiting);
        }
    }

    private static void dispatchFailure(Runnable failure) {
        if (failure != null) UiExecutor.shared().dispatchToUi(failure);
    }

    private static void dispatchFailures(List<Listener> listeners) {
        if (listeners == null || listeners.isEmpty()) return;
        UiExecutor.shared().dispatchToUi(() -> listeners.forEach(listener -> {
            if (listener.failure() != null) listener.failure().run();
        }));
    }

    private static void fetch(String key, URI uri, int width, int height, double radius, Shape shape) {
        Image result = null;
        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(15))
                    .header("User-Agent", "VantaLauncher/1.0")
                    .GET().build();
            HttpResponse<InputStream> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() >= 200 && response.statusCode() < 300) {
                    byte[] encoded = body.readNBytes(MAX_IMAGE_BYTES + 1);
                    if (encoded.length <= MAX_IMAGE_BYTES) {
                        BufferedImage source = decode(encoded, uri, width, height);
                        if (source != null) {
                            result = toFxImage(fit(source, width, height, radius, shape));
                        }
                    }
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception ignored) {
            // The placeholder stays.
        }
        Image finished = result;
        List<Listener> waiting;
        synchronized (CACHE) {
            waiting = PENDING.remove(key);
            if (finished != null) CACHE.put(key, finished);
        }
        if (waiting != null) {
            if (finished != null) {
                UiExecutor.shared().dispatchToUi(() -> waiting.forEach(listener -> listener.success().accept(finished)));
            } else {
                dispatchFailures(waiting);
            }
        }
    }

    /**
     * Decodes the formats accepted by Modrinth's gallery uploader. The bundled
     * ImageIO provider handles WebP; Batik rasterizes SVG/SVGZ into a bounded
     * PNG before the normal crop/fit pipeline.
     */
    static BufferedImage decode(byte[] encoded, URI sourceUri, int width, int height) throws IOException {
        if (encoded == null || encoded.length == 0) return null;

        BufferedImage raster = ImageIO.read(new ByteArrayInputStream(encoded));
        if (raster != null) return raster;

        String path = sourceUri == null || sourceUri.getPath() == null
                ? "" : sourceUri.getPath().toLowerCase(java.util.Locale.ROOT);
        boolean gzip = path.endsWith(".svgz")
                || (encoded.length >= 2 && (encoded[0] & 0xff) == 0x1f && (encoded[1] & 0xff) == 0x8b);
        byte[] svgBytes = encoded;
        if (gzip) {
            try (GZIPInputStream input = new GZIPInputStream(new ByteArrayInputStream(encoded));
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                input.transferTo(output);
                svgBytes = output.toByteArray();
            }
        }

        if (!gzip && !looksLikeSvg(svgBytes, path)) return null;

        PNGTranscoder transcoder = new PNGTranscoder();
        // Never allow an untrusted gallery SVG to load remote/local resources.
        transcoder.addTranscodingHint(SVGAbstractTranscoder.KEY_ALLOW_EXTERNAL_RESOURCES, Boolean.FALSE);
        transcoder.addTranscodingHint(SVGAbstractTranscoder.KEY_EXECUTE_ONLOAD, Boolean.FALSE);
        transcoder.addTranscodingHint(SVGAbstractTranscoder.KEY_MAX_WIDTH,
                Float.valueOf(Math.max(1, width * (float) SCALE)));
        transcoder.addTranscodingHint(SVGAbstractTranscoder.KEY_MAX_HEIGHT,
                Float.valueOf(Math.max(1, height * (float) SCALE)));

        try (ByteArrayInputStream svgInput = new ByteArrayInputStream(svgBytes);
             ByteArrayOutputStream pngOutput = new ByteArrayOutputStream()) {
            transcoder.transcode(new TranscoderInput(svgInput), new TranscoderOutput(pngOutput));
            return ImageIO.read(new ByteArrayInputStream(pngOutput.toByteArray()));
        } catch (TranscoderException failure) {
            throw new IOException("Could not decode Modrinth SVG artwork.", failure);
        }
    }

    private static boolean looksLikeSvg(byte[] bytes, String path) {
        if (path.endsWith(".svg")) return true;
        int length = Math.min(bytes.length, 2048);
        String prefix = new String(bytes, 0, length, StandardCharsets.UTF_8)
                .replace("\uFEFF", "")
                .stripLeading()
                .toLowerCase(java.util.Locale.ROOT);
        return prefix.startsWith("<svg")
                || (prefix.startsWith("<?xml") && prefix.contains("<svg"));
    }

    /** Scales to cover the box at 2x, then cuts the corners. Package-visible for tests. */
    static BufferedImage fit(BufferedImage source, int width, int height, double radius, Shape shape) {
        int w = (int) Math.round(width * SCALE);
        int h = (int) Math.round(height * SCALE);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);

            double r = radius * SCALE;
            Area box = new Area(new RoundRectangle2D.Double(0, 0, w, h, r * 2, r * 2));
            if (shape == Shape.ROUNDED_TOP || shape == Shape.BANNER) {
                box.add(new Area(new Rectangle2D.Double(0, h / 2.0, w, h / 2.0)));
            }
            g.setClip(box);

            double scale = Math.max(w / (double) source.getWidth(), h / (double) source.getHeight());
            double dw = source.getWidth() * scale;
            double dh = source.getHeight() * scale;
            // Pixel-art icons look wrong when smoothed, so small sources stay crisp.
            if (shape != Shape.BANNER && source.getWidth() <= 64 && source.getHeight() <= 64) {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            }
            // Use the original artwork and crop to cover. Do not downsample it
            // to a tiny thumbnail and enlarge it again: that destroys detail.
            g.drawImage(source, (int) Math.round((w - dw) / 2), (int) Math.round((h - dh) / 2),
                    (int) Math.round(dw), (int) Math.round(dh), null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** Copies a bitmap into a JavaFX image without needing the javafx.swing module. */
    private static javafx.scene.image.WritableImage toFxImage(BufferedImage image) {
        int w = image.getWidth(), h = image.getHeight();
        int[] pixels = image.getRGB(0, 0, w, h, null, 0, w);
        javafx.scene.image.WritableImage out = new javafx.scene.image.WritableImage(w, h);
        out.getPixelWriter().setPixels(0, 0, w, h,
                javafx.scene.image.PixelFormat.getIntArgbInstance(), pixels, 0, w);
        return out;
    }
}
