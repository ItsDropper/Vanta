package dev.itsdropper.vanta.launcher.instance;

import dev.itsdropper.vanta.json.ObjectMapper;
import dev.itsdropper.vanta.launcher.MinecraftLocator;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.service.LaunchHistoryRepository;

import java.io.IOException;
import java.io.OutputStream;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipInputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Creates a full local instance backup. Unlike a Modrinth export, this preserves
 * worlds, screenshots, options, configs, mods, resource packs, and instance metadata.
 * Transient logs and extracted native libraries are omitted to reduce backup size.
 */
public final class InstanceBackupService {
    private InstanceBackupService() { }

    private static void recordTimeline(Instance instance, LaunchHistoryRepository.Outcome outcome, String message) {
        try {
            new LaunchHistoryRepository().recordActivity(instance, outcome, message);
        } catch (IOException | RuntimeException failure) {
            System.err.println("[Vanta Timeline] Could not record backup activity: "
                    + failure.getClass().getSimpleName());
        }
    }

    public static void createBackup(Instance instance, Path output) throws IOException {
        if (instance == null || instance.getDirectory() == null) {
            throw new IllegalArgumentException("A valid instance is required.");
        }
        if (output == null) throw new IllegalArgumentException("Backup destination is required.");

        Path source = instance.getDirectory().toAbsolutePath().normalize();
        if (!Files.isDirectory(source)) throw new IOException("Instance directory does not exist.");
        Path destination = output.toAbsolutePath().normalize();
        if (destination.startsWith(source)) {
            throw new IOException("The backup must be saved outside the instance directory.");
        }
        if (destination.getParent() != null) Files.createDirectories(destination.getParent());

        // A fixed temporary filename lets a second backup delete the first
        // backup's in-flight archive. Give every writer its own staging file;
        // the verified archive is still published atomically to the destination.
        Path temporary = destination.resolveSibling(destination.getFileName()
                + ".backup-in-progress-" + UUID.randomUUID());
        long added = 0;
        try {
            try (OutputStream stream = Files.newOutputStream(temporary);
                 ZipOutputStream zip = new ZipOutputStream(stream)) {
                List<Path> files;
                try (var walk = Files.walk(source)) {
                    files = walk.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                            .filter(path -> !path.getFileName().toString().equals(".installing"))
                            .filter(path -> !path.startsWith(source.resolve("logs")))
                            .filter(path -> !path.startsWith(source.resolve("natives")))
                            .sorted(Comparator.comparing(path -> source.relativize(path).toString()))
                            .toList();
                }
                byte[] buffer = new byte[64 * 1024];
                for (Path file : files) {
                    Path relative = source.relativize(file);
                    String entryName = relative.toString().replace('\\', '/');
                    zip.putNextEntry(new ZipEntry(entryName));
                    try (var input = Files.newInputStream(file)) {
                        int read;
                        while ((read = input.read(buffer)) != -1) zip.write(buffer, 0, read);
                    }
                    zip.closeEntry();
                    added++;
                }
                if (added == 0) throw new IOException("The instance contains no files to back up.");
            }
            verifyBackup(temporary);
            try {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            }
            recordTimeline(instance, LaunchHistoryRepository.Outcome.BACKUP_CREATED,
                    "Created and verified a full instance backup");
        } catch (Exception ex) {
            Files.deleteIfExists(temporary);
            if (ex instanceof IOException io) throw io;
            throw new IOException("Could not create instance backup.", ex);
        }
    }

    /** Summary returned after every archive entry has been fully read and CRC-checked. */
    public record BackupVerification(
            int entryCount,
            long expandedBytes,
            String instanceName,
            String minecraftVersion,
            String loader
    ) { }

    /**
     * Verifies a Vanta backup without extracting it. Reading each entry to EOF
     * causes ZipInputStream to validate its CRC. Paths, duplicate entries,
     * expansion size, and instance metadata are validated before a restore is
     * allowed to write anything.
     */
    public static BackupVerification verifyBackup(Path archive) throws IOException {
        if (archive == null || !Files.isRegularFile(archive)) {
            throw new IOException("Select an existing Vanta ZIP backup.");
        }

        Set<String> names = new HashSet<>();
        long expandedBytes = 0;
        int entries = 0;
        byte[] buffer = new byte[64 * 1024];
        byte[] metadataBytes = null;

        try (InputStream input = Files.newInputStream(archive);
             ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > 100_000) {
                    throw new IOException("Backup contains too many entries.");
                }
                String rawName = entry.getName();
                if (rawName == null || rawName.isBlank() || rawName.indexOf('\0') >= 0) {
                    throw new IOException("Backup contains an invalid path.");
                }
                String normalizedName = rawName.replace('\\', '/');
                Path relative = Path.of(normalizedName).normalize();
                if (relative.isAbsolute() || relative.startsWith("..")
                        || normalizedName.startsWith("/")
                        || normalizedName.matches("^[A-Za-z]:.*")) {
                    throw new IOException("Backup contains an unsafe path: " + rawName);
                }
                String key = relative.toString().replace('\\', '/')
                        .toLowerCase(java.util.Locale.ROOT);
                if (!names.add(key)) {
                    throw new IOException("Backup contains duplicate paths: " + rawName);
                }

                boolean metadataEntry = key.equals("instance.json");
                ByteArrayOutputStream metadata = metadataEntry ? new ByteArrayOutputStream() : null;
                int read;
                while ((read = zip.read(buffer)) != -1) {
                    expandedBytes += read;
                    if (expandedBytes > 100L * 1024 * 1024 * 1024) {
                        throw new IOException("Backup expands beyond the 100 GiB safety limit.");
                    }
                    if (metadata != null) {
                        if (metadata.size() + read > 1024 * 1024) {
                            throw new IOException("Backup instance metadata exceeds the 1 MiB safety limit.");
                        }
                        metadata.write(buffer, 0, read);
                    }
                }
                if (metadata != null) metadataBytes = metadata.toByteArray();
                zip.closeEntry();
            }
        } catch (java.util.zip.ZipException failure) {
            throw new IOException("Backup archive is corrupt or failed its CRC integrity check.", failure);
        } catch (java.nio.file.InvalidPathException failure) {
            throw new IOException("Backup contains an invalid archive path.", failure);
        }

        if (entries == 0 || metadataBytes == null) {
            throw new IOException("This ZIP is not a Vanta instance backup (instance.json is missing).");
        }

        final Instance original;
        try {
            original = new ObjectMapper().readValue(metadataBytes, Instance.class);
        } catch (Exception failure) {
            throw new IOException("The backup's instance metadata is invalid.", failure);
        }
        if (original.getMinecraftVersion() == null || original.getMinecraftVersion().isBlank()
                || original.getLoader() == null || original.getLoader().isBlank()) {
            throw new IOException("The backup is missing Minecraft version or loader metadata.");
        }

        return new BackupVerification(entries, expandedBytes, original.getName(),
                original.getMinecraftVersion(), original.getLoader());
    }

    /**
     * Restores a full backup as a separate instance. Archive paths are validated
     * before writing, and an installation marker hides partial restores from discovery.
     */
    public static Instance restoreBackup(Path archive, String requestedName) throws IOException {
        return restoreBackup(archive, requestedName, false);
    }

    static Instance restoreBackup(Path archive, String requestedName, boolean archiveAlreadyVerified)
            throws IOException {
        return restoreBackup(archive, requestedName, archiveAlreadyVerified, false);
    }

    static Instance restoreBackup(
            Path archive, String requestedName, boolean archiveAlreadyVerified, boolean sanitizeJavaPath
    ) throws IOException {
        if (archive == null || !Files.isRegularFile(archive)) {
            throw new IOException("Select an existing Vanta ZIP backup.");
        }
        if (requestedName == null || requestedName.isBlank()) {
            throw new IllegalArgumentException("Restored instance name cannot be empty.");
        }

        // Complete a read-only integrity and safety pass before creating any restore files.
        if (!archiveAlreadyVerified) verifyBackup(archive);

        Path instancesRoot = MinecraftLocator.getInstancesDirectory().toAbsolutePath().normalize();
        String id = "restored-" + UUID.randomUUID().toString().substring(0, 12);
        Path target = instancesRoot.resolve(id).normalize();
        if (!target.startsWith(instancesRoot) || Files.exists(target)) {
            throw new IOException("Could not allocate a safe restore destination.");
        }

        Files.createDirectories(target);
        Path marker = target.resolve(".installing");
        Files.createFile(marker);
        boolean completed = false;
        try {
            Set<String> names = new HashSet<>();
            long expandedBytes = 0;
            int entries = 0;
            byte[] buffer = new byte[64 * 1024];
            try (InputStream input = Files.newInputStream(archive);
                 ZipInputStream zip = new ZipInputStream(input)) {
                java.util.zip.ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    if (++entries > 100_000) throw new IOException("Backup contains too many entries.");
                    String rawName = entry.getName();
                    if (rawName == null || rawName.isBlank() || rawName.indexOf('\0') >= 0) {
                        throw new IOException("Backup contains an invalid path.");
                    }
                    String normalizedName = rawName.replace('\\', '/');
                    Path relative = Path.of(normalizedName).normalize();
                    if (relative.isAbsolute() || relative.startsWith("..")
                            || normalizedName.startsWith("/") || normalizedName.matches("^[A-Za-z]:.*")) {
                        throw new IOException("Backup contains an unsafe path: " + rawName);
                    }
                    // VPack metadata describes the archive and must not become a game file.
                    if (relative.toString().equalsIgnoreCase("vanta-pack.json")) {
                        zip.closeEntry();
                        continue;
                    }
                    if (relative.toString().isBlank()) {
                        zip.closeEntry();
                        continue;
                    }
                    String key = relative.toString().replace('\\', '/')
                            .toLowerCase(java.util.Locale.ROOT);
                    if (!names.add(key)) throw new IOException("Backup contains duplicate paths: " + rawName);
                    Path output = target.resolve(relative).normalize();
                    if (!output.startsWith(target)) throw new IOException("Backup path escapes the restore directory.");
                    if (entry.isDirectory()) {
                        Files.createDirectories(output);
                    } else {
                        Files.createDirectories(output.getParent());
                        try (OutputStream out = Files.newOutputStream(output)) {
                            int read;
                            while ((read = zip.read(buffer)) != -1) {
                                expandedBytes += read;
                                if (expandedBytes > 100L * 1024 * 1024 * 1024) {
                                    throw new IOException("Backup expands beyond the 100 GiB safety limit.");
                                }
                                out.write(buffer, 0, read);
                            }
                        }
                    }
                    zip.closeEntry();
                }
            }

            Path metadata = target.resolve("instance.json");
            if (!Files.isRegularFile(metadata)) throw new IOException("This ZIP is not a Vanta instance backup (instance.json is missing).");
            ObjectMapper mapper = new ObjectMapper();
            Instance original;
            try {
                original = mapper.readValue(metadata.toFile(), Instance.class);
            } catch (Exception ex) {
                throw new IOException("The backup's instance metadata is invalid.", ex);
            }
            if (original.getMinecraftVersion() == null || original.getMinecraftVersion().isBlank()
                    || original.getLoader() == null || original.getLoader().isBlank()) {
                throw new IOException("The backup is missing Minecraft version or loader metadata.");
            }
            if (sanitizeJavaPath) {
                sanitizePortableSettings(target.resolve("settings.json"));
            }
            Instance restored = new Instance(id, requestedName.trim(), original.getMinecraftVersion(),
                    original.getLoader(), original.getLoaderVersion(), target, original.getIcon());
            mapper.writerWithDefaultPrettyPrinter().writeValue(metadata.toFile(), restored);
            Files.deleteIfExists(marker);
            completed = true;
            recordTimeline(restored, LaunchHistoryRepository.Outcome.BACKUP_RESTORED,
                    "Restored a full backup as a separate instance");
            return restored;
        } finally {
            if (!completed) {
                try (var walk = Files.walk(target)) {
                    walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                        try { Files.deleteIfExists(path); } catch (IOException ignored) { }
                    });
                } catch (IOException ignored) { }
            }
        }
    }

    /**
     * Removes machine-specific Java executable paths when restoring a portable VPack.
     * Full local ZIP backups retain their original per-instance runtime selection.
     */
    static void sanitizePortableSettings(Path settingsFile) throws IOException {
        if (!Files.exists(settingsFile, LinkOption.NOFOLLOW_LINKS)) return;
        if (Files.isSymbolicLink(settingsFile)
                || !Files.isRegularFile(settingsFile, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Portable instance settings are not a regular file.");
        }

        if (Files.size(settingsFile) > 1024L * 1024) {
            throw new IOException("Portable instance settings.json exceeds the 1 MiB safety limit.");
        }
        ObjectMapper mapper = new ObjectMapper();
        final dev.itsdropper.vanta.json.JsonNode settings;
        try {
            settings = mapper.readTree(settingsFile.toFile());
        } catch (Exception failure) {
            throw new IOException("Portable instance settings.json is invalid.", failure);
        }
        if (settings == null || !settings.isObject()) {
            throw new IOException("Portable instance settings.json must contain a JSON object.");
        }
        ((dev.itsdropper.vanta.json.ObjectNode) settings).put("javaPath", "");

        Path temporary = Files.createTempFile(settingsFile.getParent(), "settings-portable-", ".tmp");
        try {
            mapper.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(), settings);
            try {
                Files.move(temporary, settingsFile, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, settingsFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

}
