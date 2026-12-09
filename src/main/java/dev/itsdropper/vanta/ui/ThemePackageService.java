package dev.itsdropper.vanta.ui;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Reads and writes portable, declarative Vanta theme packages.
 *
 * Theme packages contain data only. They cannot provide CSS, Java, scripts,
 * external URLs, or arbitrary filesystem paths. Assets stay inside the
 * package and are validated before a package is accepted.
 */
public final class ThemePackageService {

    public static final String FILE_EXTENSION = ".vantatheme";
    public static final int FORMAT_VERSION = 1;

    private static final long MAX_PACKAGE_BYTES = 32L * 1024 * 1024;
    private static final int MAX_ENTRIES = 64;
    private static final int MAX_ASSET_BYTES = 8 * 1024 * 1024;
    private static final int MAX_JSON_BYTES = 1024 * 1024;
    private static final int MAX_IMAGE_DIMENSION = 4096;
    private static final long MAX_IMAGE_PIXELS = 16_000_000L;
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z0-9][a-z0-9._-]{0,95}");
    private static final Set<String> COLOR_KEYS = Set.of(
            "accent", "background", "surface", "surfaceRaised", "surfaceHover",
            "border", "text", "muted", "subtle", "danger", "success"
    );
    private static final Gson GSON = new Gson();

    private ThemePackageService() {
    }

    /** Stable component styling is opt-in through Vanta-owned component IDs. */
    public record ComponentStyle(
            String background,
            String foreground,
            String border,
            Double radius,
            Double fontSize,
            String fontFamily,
            Double opacity,
            Boolean visible,
            Double padding
    ) {
        public ComponentStyle(String background, String foreground, String border, Double radius) {
            this(background, foreground, border, radius, null, null, null, null, null);
        }
    }

    /**
     * Versioned theme manifest. Keys in componentStyles, textOverrides and
     * imageSlots are stable Vanta component/slot IDs, never CSS selectors.
     * Image slot values point to files under assets/ in the same archive.
     */
    public record ThemeDefinition(
            int formatVersion,
            String id,
            String name,
            String description,
            String author,
            Map<String, String> colors,
            Map<String, ComponentStyle> componentStyles,
            Map<String, String> textOverrides,
            Map<String, String> imageSlots
    ) {
    }

    public record LoadedTheme(ThemeDefinition definition, Map<String, byte[]> assets) {
    }

    /**
     * Loads and validates a .vantatheme ZIP without extracting untrusted paths.
     * The caller receives asset bytes and decides when/where to persist them.
     */
    public static LoadedTheme read(Path source) throws IOException {
        if (source == null || !Files.isRegularFile(source)) {
            throw new IOException("Theme package does not exist.");
        }
        long archiveSize = Files.size(source);
        if (archiveSize <= 0 || archiveSize > MAX_PACKAGE_BYTES) {
            throw new IOException("Theme package must be between 1 byte and 32 MiB.");
        }

        byte[] manifest = null;
        Map<String, byte[]> assets = new LinkedHashMap<>();
        long expandedBytes = 0;
        int entries = 0;

        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(source))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES) {
                    throw new IOException("Theme package contains too many files.");
                }
                String name = entry.getName();
                if (entry.isDirectory()) continue;
                validateArchivePath(name);

                int limit = "theme.json".equals(name) ? MAX_JSON_BYTES : MAX_ASSET_BYTES;
                if (!"theme.json".equals(name) && !name.startsWith("assets/")) {
                    throw new IOException("Unsupported file in theme package: " + name);
                }

                byte[] bytes = readLimited(zip, limit);
                expandedBytes += bytes.length;
                if (expandedBytes > MAX_PACKAGE_BYTES) {
                    throw new IOException("Expanded theme package exceeds 32 MiB.");
                }

                if ("theme.json".equals(name)) {
                    if (manifest != null) throw new IOException("Theme package has duplicate manifests.");
                    manifest = bytes;
                } else {
                    if (assets.putIfAbsent(name, bytes) != null) {
                        throw new IOException("Theme package contains a duplicate asset.");
                    }
                    validateImage(name, bytes);
                }
                zip.closeEntry();
            }
        }

        if (manifest == null) throw new IOException("Theme package is missing theme.json.");

        final ThemeDefinition definition;
        try {
            definition = GSON.fromJson(new String(manifest, java.nio.charset.StandardCharsets.UTF_8),
                    ThemeDefinition.class);
        } catch (JsonParseException invalid) {
            throw new IOException("Theme manifest is not valid JSON.", invalid);
        }
        validateDefinition(definition, assets);
        return new LoadedTheme(definition, Map.copyOf(assets));
    }

    /** Writes a complete package atomically so an interrupted export is not left behind. */
    public static void write(
            ThemeDefinition definition,
            Map<String, byte[]> assets,
            Path destination
    ) throws IOException {
        Map<String, byte[]> safeAssets = assets == null ? Map.of() : assets;
        validateDefinition(definition, safeAssets);
        if (destination == null || destination.getFileName() == null) {
            throw new IOException("A destination file is required.");
        }

        Path parent = destination.toAbsolutePath().normalize().getParent();
        if (parent == null) throw new IOException("Invalid theme destination.");
        Files.createDirectories(parent);
        Path temporary = Files.createTempFile(parent, ".vanta-theme-", ".tmp");
        boolean moved = false;
        try {
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(temporary))) {
                putEntry(zip, "theme.json", GSON.toJson(definition)
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                for (Map.Entry<String, byte[]> asset : safeAssets.entrySet()) {
                    validateArchivePath(asset.getKey());
                    if (!asset.getKey().startsWith("assets/")) {
                        throw new IOException("Theme assets must be stored under assets/.");
                    }
                    validateImage(asset.getKey(), asset.getValue());
                    putEntry(zip, asset.getKey(), asset.getValue());
                }
            }
            if (Files.size(temporary) > MAX_PACKAGE_BYTES) {
                throw new IOException("Exported theme package exceeds 32 MiB.");
            }
            try {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        } finally {
            if (!moved) Files.deleteIfExists(temporary);
        }
    }

    public static void validateDefinition(ThemeDefinition definition, Map<String, byte[]> assets)
            throws IOException {
        if (definition == null || definition.formatVersion() != FORMAT_VERSION) {
            throw new IOException("Unsupported or missing Vanta theme format version.");
        }
        if (!validIdentifier(definition.id())) throw new IOException("Theme ID is invalid.");
        if (blankOrTooLong(definition.name(), 64)) throw new IOException("Theme name must be 1-64 characters.");
        if (tooLong(definition.description(), 500) || tooLong(definition.author(), 80)) {
            throw new IOException("Theme metadata exceeds the supported length.");
        }

        Map<String, String> colors = definition.colors() == null ? Map.of() : definition.colors();
        if (colors.size() > COLOR_KEYS.size()) throw new IOException("Theme contains too many color tokens.");
        for (Map.Entry<String, String> color : colors.entrySet()) {
            if (!COLOR_KEYS.contains(color.getKey()) || !ThemeManager.isValidAccent(color.getValue())) {
                throw new IOException("Theme contains an unsupported color token: " + color.getKey());
            }
        }

        Map<String, ComponentStyle> styles =
                definition.componentStyles() == null ? Map.of() : definition.componentStyles();
        if (styles.size() > 512) throw new IOException("Theme contains too many component overrides.");
        for (Map.Entry<String, ComponentStyle> entry : styles.entrySet()) {
            requireIdentifier(entry.getKey(), "component ID");
            ComponentStyle style = entry.getValue();
            if (style == null) throw new IOException("Component style cannot be empty.");
            validateOptionalColor(style.background());
            validateOptionalColor(style.foreground());
            validateOptionalColor(style.border());
            if (style.radius() != null
                    && (!Double.isFinite(style.radius()) || style.radius() < 0 || style.radius() > 32)) {
                throw new IOException("Component radius must be between 0 and 32.");
            }
            if (style.fontSize() != null
                    && (!Double.isFinite(style.fontSize()) || style.fontSize() < 8 || style.fontSize() > 48)) {
                throw new IOException("Component font size must be between 8 and 48 points.");
            }
            if (style.fontFamily() != null && !Set.of(
                    "Poppins", "Poppins SemiBold", "Geist", "Geist Medium", "Geist SemiBold"
            ).contains(style.fontFamily())) {
                throw new IOException("Theme font is not part of Vanta's supported font set.");
            }
            if (style.opacity() != null
                    && (!Double.isFinite(style.opacity()) || style.opacity() < 0 || style.opacity() > 1)) {
                throw new IOException("Component opacity must be between 0 and 1.");
            }
            if (style.padding() != null
                    && (!Double.isFinite(style.padding()) || style.padding() < 0 || style.padding() > 48)) {
                throw new IOException("Component padding must be between 0 and 48 points.");
            }
        }

        Map<String, String> text = definition.textOverrides() == null ? Map.of() : definition.textOverrides();
        if (text.size() > 512) throw new IOException("Theme contains too many text overrides.");
        for (Map.Entry<String, String> entry : text.entrySet()) {
            requireIdentifier(entry.getKey(), "text ID");
            if (entry.getValue() == null || entry.getValue().length() > 2048) {
                throw new IOException("Theme text overrides are limited to 2048 characters.");
            }
        }

        Map<String, String> images = definition.imageSlots() == null ? Map.of() : definition.imageSlots();
        if (images.size() > MAX_ENTRIES - 1) throw new IOException("Theme contains too many image slots.");
        Map<String, byte[]> availableAssets = assets == null ? Map.of() : assets;
        for (Map.Entry<String, String> image : images.entrySet()) {
            requireIdentifier(image.getKey(), "image slot ID");
            String path = image.getValue();
            validateArchivePath(path);
            if (!path.startsWith("assets/") || !availableAssets.containsKey(path)) {
                throw new IOException("Image slot references a missing packaged asset.");
            }
        }
        if (availableAssets.size() > MAX_ENTRIES - 1) {
            throw new IOException("Theme package contains too many image assets.");
        }
        long totalAssetBytes = 0;
        for (Map.Entry<String, byte[]> asset : availableAssets.entrySet()) {
            validateArchivePath(asset.getKey());
            if (!asset.getKey().startsWith("assets/")) {
                throw new IOException("Theme assets must be stored under assets/.");
            }
            if (asset.getValue() == null) throw new IOException("Theme asset cannot be empty.");
            totalAssetBytes += asset.getValue().length;
            if (totalAssetBytes > MAX_PACKAGE_BYTES - MAX_JSON_BYTES) {
                throw new IOException("Theme assets exceed the 32 MiB package limit.");
            }
            validateImage(asset.getKey(), asset.getValue());
        }
        if (GSON.toJson(definition).getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_JSON_BYTES) {
            throw new IOException("Theme manifest exceeds the 1 MiB limit.");
        }
    }

    private static void validateOptionalColor(String value) throws IOException {
        if (value != null && !ThemeManager.isValidAccent(value)) {
            throw new IOException("Component styles must use six-digit hexadecimal colors.");
        }
    }

    private static void validateImage(String path, byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_ASSET_BYTES) {
            throw new IOException("Theme image is empty or exceeds 8 MiB: " + path);
        }
        String lower = path.toLowerCase(java.util.Locale.ROOT);
        if (!(lower.endsWith(".png") || lower.endsWith(".jpg")
                || lower.endsWith(".jpeg") || lower.endsWith(".webp"))) {
            throw new IOException("Only PNG, JPEG and WebP theme images are supported.");
        }
        BufferedImage image;
        try {
            image = ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (RuntimeException invalid) {
            throw new IOException("Theme image could not be decoded: " + path, invalid);
        }
        if (image == null || image.getWidth() < 1 || image.getHeight() < 1
                || image.getWidth() > MAX_IMAGE_DIMENSION
                || image.getHeight() > MAX_IMAGE_DIMENSION
                || (long) image.getWidth() * image.getHeight() > MAX_IMAGE_PIXELS) {
            throw new IOException("Theme image dimensions are unsupported: " + path);
        }
    }

    private static byte[] readLimited(ZipInputStream zip, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = zip.read(buffer)) != -1) {
            if (output.size() + read > limit) throw new IOException("Theme package entry is too large.");
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    private static void putEntry(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(0L);
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }

    private static void validateArchivePath(String name) throws IOException {
        if (name == null || name.isBlank() || name.startsWith("/")
                || name.startsWith("\\") || name.contains("\\")
                || name.matches("^[A-Za-z]:.*")) {
            throw new IOException("Theme package contains an unsafe path.");
        }
        for (String segment : name.split("/")) {
            if (segment.isBlank() || ".".equals(segment) || "..".equals(segment)) {
                throw new IOException("Theme package contains an unsafe path.");
            }
        }
    }

    private static void requireIdentifier(String value, String label) throws IOException {
        if (!validIdentifier(value)) throw new IOException("Invalid " + label + ".");
    }

    private static boolean validIdentifier(String value) {
        return value != null && IDENTIFIER.matcher(value).matches();
    }

    private static boolean blankOrTooLong(String value, int max) {
        return value == null || value.isBlank() || value.length() > max;
    }

    private static boolean tooLong(String value, int max) {
        return value != null && value.length() > max;
    }
}
