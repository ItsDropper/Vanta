package dev.itsdropper.vanta.launcher;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Extracts platform-native binaries from verified library archives.
 *
 * Archive limits are deliberately conservative: native dependency archives
 * should be small, and a corrupt or hostile archive must not be able to exhaust
 * disk space or keep the launcher busy decompressing unbounded data.
 */
public class NativeExtractor {
    static final int MAX_ARCHIVE_ENTRIES = 4_096;
    static final long MAX_ENTRY_BYTES = 128L * 1024 * 1024;
    static final long MAX_ARCHIVE_EXPANDED_BYTES = 512L * 1024 * 1024;
    private static final int COPY_BUFFER_BYTES = 32 * 1024;
    private static final String CACHE_MANIFEST = ".vanta-native-cache";

    public static void extract(Path nativeJar, Path outputFolder) throws Exception {
        if (nativeJar == null) {
            throw new IllegalArgumentException("Native JAR cannot be null.");
        }
        if (!Files.isRegularFile(nativeJar)) {
            throw new IllegalStateException("Native JAR does not exist: " + nativeJar);
        }
        if (outputFolder == null || Files.isSymbolicLink(outputFolder)) {
            throw new IllegalArgumentException("Native output directory must be a real directory.");
        }
        Files.createDirectories(outputFolder);

        // Count every entry, including ones we discard, so non-native files cannot bypass the archive limit.
        long expandedBytes = 0L;
        int entryCount = 0;
        byte[] buffer = new byte[COPY_BUFFER_BYTES];
        try (InputStream input = Files.newInputStream(nativeJar);
             ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                    if (++entryCount > MAX_ARCHIVE_ENTRIES) {
                        throw new IllegalStateException("Native archive contains too many entries.");
                    }
                    // Check the ZIP directory's size first, then enforce the limit again while streaming.
                    validateDeclaredEntrySize(entry.getSize());
                    String name = entry.getName();
                    // Non-native entries are still drained below so their expanded bytes count toward the archive limit.
                    boolean nativeFile = !entry.isDirectory()
                            && name != null && isNativeFileForCurrentPlatform(name);
                    Path output = nativeFile ? outputFolder.resolve(safeNativeFileName(name)) : null;

                    long entryBytes = 0L;
                    try (OutputStream out = nativeFile
                            ? Files.newOutputStream(output, StandardOpenOption.CREATE,
                                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)
                            : OutputStream.nullOutputStream()) {
                        int read;
                        while ((read = zip.read(buffer)) != -1) {
                            entryBytes += read;
                            expandedBytes += read;
                            validateExpandedSizes(entryBytes, expandedBytes);
                            out.write(buffer, 0, read);
                        }
                    }
                    if (entry.getSize() >= 0 && entryBytes != entry.getSize()) {
                        throw new IllegalStateException("Native archive entry size does not match its directory record.");
                    }
            }
        }
    }

    static void validateDeclaredEntrySize(long size) {
        if (size > MAX_ENTRY_BYTES) {
            throw new IllegalStateException("Native archive entry exceeds the permitted uncompressed size.");
        }
    }

    static void validateExpandedSizes(long entryBytes, long archiveBytes) {
        if (entryBytes > MAX_ENTRY_BYTES) {
            throw new IllegalStateException("Native archive entry exceeded the permitted uncompressed size.");
        }
        if (archiveBytes > MAX_ARCHIVE_EXPANDED_BYTES) {
            throw new IllegalStateException("Native archive exceeded the permitted total uncompressed size.");
        }
    }

    static String safeNativeFileName(String entryName) {
        if (entryName == null || entryName.isBlank()
                || entryName.indexOf(0) >= 0
                || entryName.indexOf(':') >= 0) {
            throw new IllegalStateException("Native archive contains an invalid native filename.");
        }
        // ZIP paths may use either separator; normalize before checking each component.
        String normalized = entryName.replace((char) 92, '/');
        if (normalized.startsWith("/")
                || java.util.Arrays.stream(normalized.split("/", -1))
                .anyMatch(segment -> segment.equals(".") || segment.equals(".."))) {
            throw new IllegalStateException("Native archive contains a path traversal entry.");
        }
        // Native libraries are flattened into one output directory, so only the validated basename is written.
        String fileName = normalized.substring(normalized.lastIndexOf('/') + 1);
        if (fileName.isBlank() || fileName.equals(".") || fileName.equals("..")
                || fileName.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalStateException("Native archive contains an unsafe native filename.");
        }
        return fileName;
    }

    private static boolean isNativeFileForCurrentPlatform(String name) {
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        return switch (Platform.operatingSystem()) {
            case WINDOWS -> lower.endsWith(".dll");
            case LINUX -> lower.endsWith(".so") || lower.matches(".*\\.so\\.[0-9.]+$");
            case MACOS -> lower.endsWith(".dylib") || lower.endsWith(".jnilib")
                    || lower.endsWith(".so");
            case UNKNOWN -> false;
        };
    }

    public static void extractAll(List<Path> jars, Path outputFolder) throws Exception {
        if (outputFolder == null) {
            throw new IllegalArgumentException("Native output directory is required.");
        }
        Path target = outputFolder.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(target)) {
            throw new IllegalStateException("Native output directory cannot be a symbolic link.");
        }
        if (Files.exists(target) && !Files.isDirectory(target)) {
            throw new IllegalStateException("Native output path is not a directory: " + target);
        }

        Path parent = target.getParent();
        if (parent == null) throw new IllegalStateException("Native output directory has no parent.");
        Files.createDirectories(parent);

        // Native archives are immutable, versioned artifacts installed through
        // DownloadUtil's checksum-verifying publication path. Re-extracting all
        // of them on every Play click needlessly decompresses the same binaries
        // and replaces a directory that the game could otherwise reuse.
        String fingerprint = archiveFingerprint(jars);
        if (isReusable(target, fingerprint)) {
            return;
        }

        String suffix = java.util.UUID.randomUUID().toString();
        // Build the complete native directory beside the live one; publish it only after every archive succeeds.
        Path staging = parent.resolve(target.getFileName() + ".staging-" + suffix);
        Path backup = parent.resolve(target.getFileName() + ".backup-" + suffix);
        boolean backedUp = false;
        boolean published = false;

        try {
            Files.createDirectory(staging);
            if (jars != null) {
                for (Path jar : jars) {
                    if (jar != null) extract(jar, staging);
                }
            }
            writeCacheManifest(staging, fingerprint);

            // Keep the previous native set until the staged replacement is ready to move into place.
            if (Files.exists(target)) {
                moveDirectory(target, backup);
                backedUp = true;
            }
            moveDirectory(staging, target);
            published = true;
        } catch (Exception failure) {
            if (backedUp && !Files.exists(target) && Files.exists(backup)) {
                try {
                    moveDirectory(backup, target);
                    backedUp = false;
                } catch (Exception rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
            }
            throw failure;
        } finally {
            // A failed extraction leaves the old target intact; discard only the temporary staging tree here.
            deleteTreeQuietly(staging);
            if (published && backedUp) deleteTreeQuietly(backup);
        }
    }

    private static String archiveFingerprint(List<Path> jars) throws java.io.IOException {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            if (jars != null) {
                for (Path jar : jars) {
                    if (jar == null) continue;
                    Path normalized = jar.toAbsolutePath().normalize();
                    if (!Files.isRegularFile(normalized, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                        throw new java.io.IOException("Native archive is missing: " + normalized);
                    }
                    String identity = normalized + "\\0" + Files.size(normalized)
                            + "\\0" + Files.getLastModifiedTime(normalized).toMillis() + "\\n";
                    digest.update(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                }
            }
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable.", impossible);
        }
    }

    private static boolean isReusable(Path directory, String fingerprint) {
        Path manifest = directory.resolve(CACHE_MANIFEST);
        if (!Files.isDirectory(directory, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(directory)
                || !Files.isRegularFile(manifest, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(manifest)) {
            return false;
        }
        try {
            List<String> lines = Files.readAllLines(manifest, java.nio.charset.StandardCharsets.UTF_8);
            if (lines.isEmpty() || !fingerprint.equals(lines.get(0))) return false;
            java.util.Set<String> expected = new java.util.HashSet<>();
            for (int i = 1; i < lines.size(); i++) {
                String[] fields = lines.get(i).split("\\t", -1);
                if (fields.length != 2 || fields[0].isBlank()) return false;
                long size = Long.parseLong(fields[1]);
                Path file = directory.resolve(fields[0]).normalize();
                if (!directory.equals(file.getParent())
                        || !expected.add(fields[0])
                        || !Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                        || Files.isSymbolicLink(file)
                        || Files.size(file) != size) {
                    return false;
                }
            }
            try (var files = Files.list(directory)) {
                java.util.Set<String> actual = files
                        .map(path -> path.getFileName().toString())
                        .collect(java.util.stream.Collectors.toSet());
                expected.add(CACHE_MANIFEST);
                return actual.equals(expected);
            }
        } catch (Exception invalidCache) {
            return false;
        }
    }

    private static void writeCacheManifest(Path directory, String fingerprint) throws java.io.IOException {
        List<Path> files;
        try (var paths = Files.list(directory)) {
            files = paths.filter(path -> Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();
        }
        StringBuilder content = new StringBuilder(fingerprint).append('\\n');
        for (Path file : files) {
            content.append(file.getFileName()).append('\\t')
                    .append(Files.size(file)).append('\\n');
        }
        Files.writeString(directory.resolve(CACHE_MANIFEST), content,
                java.nio.charset.StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }

    private static void moveDirectory(Path source, Path destination) throws java.io.IOException {
        try {
            Files.move(source, destination, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
            Files.move(source, destination);
        }
    }

    private static void deleteTreeQuietly(Path root) {
        if (root == null || !Files.exists(root)) return;
        try (var paths = Files.walk(root)) {
            for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        } catch (Exception ignored) {
            // Stale staging/backup directories are harmless and can be inspected manually.
        }
    }
}
