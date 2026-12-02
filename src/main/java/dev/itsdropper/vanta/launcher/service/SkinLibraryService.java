package dev.itsdropper.vanta.launcher.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Persistent, local-only storage for skins imported into Vanta. */
public final class SkinLibraryService {
    public static final long MAX_SKIN_BYTES = 4L * 1024L * 1024L;
    public static final int MAX_SKINS = 100;
    private static final Pattern FILE_NAME =
            Pattern.compile("(classic|slim)-([0-9a-f]{64})-([a-z0-9_-]{1,48})\\.png");

    private final Path directory;

    public SkinLibraryService(Path directory) {
        if (directory == null) throw new IllegalArgumentException("Skin library directory is required.");
        this.directory = directory.toAbsolutePath().normalize();
    }

    public List<SkinFile> listSkins() throws IOException {
        ensureDirectory();
        List<SkinFile> skins = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory, "*.png")) {
            for (Path entry : entries) {
                if (Files.isSymbolicLink(entry)
                        || !Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                Matcher matcher = FILE_NAME.matcher(entry.getFileName().toString());
                if (!matcher.matches()) continue;
                BasicFileAttributes attributes = Files.readAttributes(
                        entry, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (attributes.size() <= 0 || attributes.size() > MAX_SKIN_BYTES) continue;
                String name = displayName(matcher.group(3));
                skins.add(new SkinFile(entry.getFileName().toString(), name, matcher.group(1),
                        entry, attributes.size(), attributes.lastModifiedTime().toMillis()));
            }
        }
        skins.sort(Comparator.comparingLong(SkinFile::modifiedAt).reversed()
                .thenComparing(SkinFile::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(skins);
    }

    public SkinFile importSkin(Path source, String variant) throws IOException {
        if (source == null) throw new IllegalArgumentException("A skin file is required.");
        String normalizedVariant = normalizeVariant(variant);
        Path input = source.toAbsolutePath().normalize();
        if (input.getFileName() == null) throw new IOException("The selected path is not a skin file.");
        if (Files.isSymbolicLink(input)) {
            throw new IOException("Symbolic links cannot be imported as skins.");
        }
        BasicFileAttributes sourceAttributes = Files.readAttributes(
                input, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!sourceAttributes.isRegularFile()) throw new IOException("The selected skin is not a regular file.");
        if (sourceAttributes.size() <= 0 || sourceAttributes.size() > MAX_SKIN_BYTES) {
            throw new IOException("The skin file must be smaller than 4 MiB.");
        }
        if (!input.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".png")) {
            throw new IOException("Only PNG skin files can be imported.");
        }

        String digest = sha256(input);
        List<SkinFile> existing = listSkins();
        for (SkinFile skin : existing) {
            Matcher matcher = FILE_NAME.matcher(skin.id());
            if (matcher.matches() && matcher.group(1).equals(normalizedVariant)
                    && matcher.group(2).equals(digest)) {
                return skin;
            }
        }
        if (existing.size() >= MAX_SKINS) {
            throw new IOException("The skin library is full. Remove a skin before importing another.");
        }

        String displayName = input.getFileName().toString().replaceFirst("(?i)\\.png$", "");
        String slug = displayName.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9_-]+", "-")
                .replaceAll("^-+|-+$", "");
        if (slug.isBlank()) slug = "skin";
        if (slug.length() > 48) slug = slug.substring(0, 48);
        String fileName = normalizedVariant + "-" + digest + "-" + slug + ".png";
        Path target = directory.resolve(fileName).normalize();
        if (!target.getParent().equals(directory)) throw new IOException("Invalid skin library path.");

        Path temporary = Files.createTempFile(directory, ".skin-import-", ".tmp");
        try {
            try (InputStream in = Files.newInputStream(input);
                 OutputStream out = Files.newOutputStream(temporary, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                byte[] buffer = new byte[16 * 1024];
                long copied = 0;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    copied += read;
                    if (copied > MAX_SKIN_BYTES) throw new IOException("The skin file exceeds the 4 MiB limit.");
                    out.write(buffer, 0, read);
                }
                if (copied != sourceAttributes.size()) {
                    throw new IOException("The skin file changed while it was being imported.");
                }
            }
            if (!sha256(temporary).equals(digest)) {
                throw new IOException("The skin file changed while it was being imported.");
            }
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                try {
                    Files.move(temporary, target);
                } catch (FileAlreadyExistsException racedImport) {
                    return findImported(fileName);
                }
            } catch (FileAlreadyExistsException racedImport) {
                return findImported(fileName);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        return listSkins().stream().filter(skin -> skin.id().equals(fileName)).findFirst()
                .orElseThrow(() -> new IOException("Imported skin could not be verified in the library."));
    }

    public boolean deleteSkin(String id) throws IOException {
        if (id == null || !FILE_NAME.matcher(id).matches()) {
            throw new IOException("Invalid skin library entry.");
        }
        ensureDirectory();
        Path target = directory.resolve(id).normalize();
        if (!target.getParent().equals(directory) || Files.isSymbolicLink(target)) {
            throw new IOException("Invalid skin library path.");
        }
        if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return false;
        if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Skin library entries must be regular files.");
        }
        return Files.deleteIfExists(target);
    }

    private SkinFile findImported(String id) throws IOException {
        return listSkins().stream().filter(skin -> skin.id().equals(id)).findFirst()
                .orElseThrow(() -> new IOException("The imported skin could not be found after a concurrent import."));
    }

    private void ensureDirectory() throws IOException {
        if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(directory)) {
            throw new IOException("The skin library directory cannot be a symbolic link.");
        }
        Files.createDirectories(directory);
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("The skin library path is not a directory.");
        }
    }

    private static String normalizeVariant(String variant) {
        if (variant == null) return "classic";
        String value = variant.toLowerCase(Locale.ROOT);
        if (!value.equals("classic") && !value.equals("slim")) {
            throw new IllegalArgumentException("Skin model must be classic or slim.");
        }
        return value;
    }

    private static String displayName(String slug) {
        String words = slug.replace('_', ' ').replace('-', ' ').trim();
        if (words.isEmpty()) return "Imported skin";
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }

    private static String sha256(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = Files.newInputStream(file)) {
                byte[] buffer = new byte[16 * 1024];
                long total = 0;
                int read;
                while ((read = input.read(buffer)) != -1) {
                    total += read;
                    if (total > MAX_SKIN_BYTES) throw new IOException("The skin file exceeds the 4 MiB limit.");
                    digest.update(buffer, 0, read);
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable.", impossible);
        }
    }

    public record SkinFile(String id, String name, String variant, Path path, long size, long modifiedAt) { }
}
