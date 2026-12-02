package dev.itsdropper.vanta.launcher.instance;

import dev.itsdropper.vanta.launcher.MinecraftLocator;
import dev.itsdropper.vanta.launcher.model.Instance;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Stores reusable, local instance templates as world-free Vanta packs.
 * Templates reuse the existing VPack verifier and restore transaction.
 */
public final class InstanceTemplateService {
    private static final String EXTENSION = ".vpack";

    private InstanceTemplateService() { }

    public record Template(
            String name,
            Path archive,
            VPackService.Verification verification,
            String validationError
    ) {
        public boolean isValid() { return verification != null && validationError == null; }
    }

    public static List<Template> list() throws IOException {
        Path directory = templateDirectory(false);
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) return List.of();
        try (var files = Files.list(directory)) {
            return files.filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(EXTENSION))
                    .filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .sorted(Comparator.comparingLong(InstanceTemplateService::modifiedTime).reversed())
                    .map(InstanceTemplateService::inspect)
                    .toList();
        }
    }

    public static Path save(Instance source, String requestedName, boolean replaceExisting)
            throws IOException {
        if (source == null || source.getDirectory() == null) {
            throw new IllegalArgumentException("Choose a valid source instance.");
        }
        String filename = safeTemplateFilename(requestedName);
        Path directory = templateDirectory(true);
        Path output = directory.resolve(filename + EXTENSION).normalize();
        if (!output.startsWith(directory)) throw new IOException("Invalid template destination.");
        if (Files.exists(output, LinkOption.NOFOLLOW_LINKS) && !replaceExisting) {
            throw new java.nio.file.FileAlreadyExistsException(output.toString());
        }

        // A template captures reusable client configuration, not a world backup.
        VPackService.Options options = new VPackService.Options(
                true, false, true, true, true, false, true, false);
        VPackService.createVPack(source, output, options);
        VPackService.Verification verification = VPackService.verifyVPack(output);
        if (verification.includedCategories().contains("worlds")
                || verification.includedCategories().contains("screenshots")) {
            Files.deleteIfExists(output);
            throw new IOException("The generated template unexpectedly contains worlds or screenshots.");
        }
        return output;
    }

    public static Instance restore(Path archive, String requestedInstanceName) throws IOException {
        if (archive == null || requestedInstanceName == null || requestedInstanceName.isBlank()) {
            throw new IllegalArgumentException("A template and new instance name are required.");
        }
        Path directory = templateDirectory(false);
        Path source = archive.toAbsolutePath().normalize();
        if (!source.startsWith(directory) || !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(source)
                || !source.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(EXTENSION)) {
            throw new IOException("Choose a valid template from Vanta's local templates folder.");
        }
        VPackService.Verification verification = VPackService.verifyVPack(source);
        if (verification.includedCategories().contains("worlds")
                || verification.includedCategories().contains("screenshots")) {
            throw new IOException("This pack contains world or screenshot data and is not a reusable template.");
        }
        return VPackService.restoreVPack(source, requestedInstanceName.trim());
    }

    public static void delete(Path archive) throws IOException {
        if (archive == null) throw new IllegalArgumentException("Choose a template to delete.");
        Path directory = templateDirectory(false);
        Path target = archive.toAbsolutePath().normalize();
        if (!target.startsWith(directory) || !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(target)
                || !target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(EXTENSION)) {
            throw new IOException("Choose a valid template from Vanta's local templates folder.");
        }
        Files.delete(target);
    }

    static String safeTemplateFilename(String value) throws IOException {
        if (value == null || value.isBlank()) throw new IOException("Template name cannot be empty.");
        String normalized = value.trim().replaceFirst("(?i)\\.vpack$", "")
                .replaceAll("[^\\p{L}\\p{N}._ -]", "_")
                .replaceAll("[ .-]{2,}", "-")
                .replaceAll("^[ .-]+|[ .-]+$", "");
        if (normalized.isBlank() || normalized.equals(".") || normalized.equals("..")) {
            throw new IOException("Enter a valid template name.");
        }
        if (normalized.length() > 64) normalized = normalized.substring(0, 64).replaceAll("[ .-]+$", "");
        if (normalized.isBlank() || normalized.matches("(?i)^(con|prn|aux|nul|com[1-9]|lpt[1-9])(?:\\\\..*)?$")) {
            throw new IOException("Enter a valid template name.");
        }
        return normalized;
    }

    private static Path templateDirectory(boolean create) throws IOException {
        Path vanta = MinecraftLocator.getVantaDirectory().toAbsolutePath().normalize();
        if (!Files.isDirectory(vanta, LinkOption.NOFOLLOW_LINKS)) {
            if (!create) return vanta.resolve("templates");
            Files.createDirectories(vanta);
        }
        Path directory = vanta.resolve("templates").normalize();
        if (!directory.startsWith(vanta) || Files.isSymbolicLink(directory)) {
            throw new IOException("Vanta's template directory is not a safe local directory.");
        }
        if (create) Files.createDirectories(directory);
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) return directory;
        Path realVanta = vanta.toRealPath();
        Path realDirectory = directory.toRealPath();
        if (!realDirectory.startsWith(realVanta) || !Files.isDirectory(realDirectory)) {
            throw new IOException("Vanta's template directory resolves outside its data directory.");
        }
        return realDirectory;
    }

    private static Template inspect(Path archive) {
        try {
            return new Template(
                    archive.getFileName().toString().replaceFirst("(?i)\\.vpack$", ""),
                    archive,
                    VPackService.verifyVPack(archive),
                    null
            );
        } catch (Exception failure) {
            return new Template(
                    archive.getFileName().toString().replaceFirst("(?i)\\.vpack$", ""),
                    archive,
                    null,
                    failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()
            );
        }
    }

    private static long modifiedTime(Path path) {
        try { return Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS).toMillis(); }
        catch (IOException ignored) { return 0L; }
    }
}
