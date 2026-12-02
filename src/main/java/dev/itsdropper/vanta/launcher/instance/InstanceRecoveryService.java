package dev.itsdropper.vanta.launcher.instance;

import dev.itsdropper.vanta.launcher.MinecraftLocator;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.service.LaunchHistoryRepository;
import dev.itsdropper.vanta.ui.LauncherSettings;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.nio.channels.FileChannel;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Local recovery points for replaceable instance content. Worlds and other
 * user-generated data are deliberately excluded.
 */
public final class InstanceRecoveryService {
    private static final List<String> RECOVERED_DIRECTORIES =
            List.of("mods", "config", "resourcepacks", "shaderpacks", "loader-profiles");
    private static final int MAX_ENTRIES = 100_000;
    private static final long MAX_EXPANDED_BYTES = 20L * 1024 * 1024 * 1024;

    @FunctionalInterface
    interface RestoreFaultInjector {
        void afterDirectoryPublished(String directoryName) throws IOException;
    }

    private static final RestoreFaultInjector NO_RESTORE_FAULT = directoryName -> { };

    public record RecoveryPoint(
            String id,
            long createdAtEpochMillis,
            String reason,
            long expandedBytes,
            int fileCount
    ) { }

    public record RecoveryFile(String path, long sizeBytes) { }

    private InstanceRecoveryService() { }

    private static void recordTimeline(Instance instance, LaunchHistoryRepository.Outcome outcome, String message) {
        try {
            new LaunchHistoryRepository().recordActivity(instance, outcome, message);
        } catch (IOException | RuntimeException failure) {
            System.err.println("[Vanta Timeline] Could not record recovery activity: "
                    + failure.getClass().getSimpleName());
        }
    }

    public static RecoveryPoint createRecoveryPoint(Instance instance, String reason) throws IOException {
        recoverInterruptedRestores(instance);
        return createRecoveryPoint(instance, reason, MinecraftLocator.getVantaDirectoryPath());
    }

    static RecoveryPoint createRecoveryPoint(Instance instance, String reason, Path vantaDirectory)
            throws IOException {
        return createRecoveryPoint(instance, reason, vantaDirectory, true);
    }

    private static RecoveryPoint createRecoveryPoint(
            Instance instance, String reason, Path vantaDirectory, boolean applyRetention
    ) throws IOException {
        Path instanceDirectory = requireInstanceDirectory(instance);
        String instanceId = safeInstanceId(instance.getId());
        Path recoveryDirectory = recoveryDirectory(instanceId, vantaDirectory);
        validateRecoveryStoragePath(recoveryDirectory, vantaDirectory);
        Files.createDirectories(recoveryDirectory);
        validateRecoveryStoragePath(recoveryDirectory, vantaDirectory);

        String id = Instant.now().toEpochMilli() + "-" + UUID.randomUUID().toString().substring(0, 8);
        Path destination = recoveryDirectory.resolve(id + ".zip");
        Path temporary = recoveryDirectory.resolve(id + ".zip.in-progress");
        String safeReason = reason == null || reason.isBlank() ? "Manual recovery point"
                : reason.replaceAll("[\\p{Cntrl}]", " ").trim();
        if (safeReason.isBlank()) safeReason = "Manual recovery point";
        if (safeReason.length() > 200) safeReason = safeReason.substring(0, 200);

        long expandedBytes = 0;
        int fileCount = 0;
        try {
            try (OutputStream output = Files.newOutputStream(temporary);
                 ZipOutputStream zip = new ZipOutputStream(output)) {
                zip.putNextEntry(new ZipEntry("recovery-point.txt"));
                zip.write(("Vanta recovery point\nInstance: " + instance.getName()
                        + "\nCreated: " + Instant.now()
                        + "\nReason: " + safeReason + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                zip.closeEntry();

                byte[] buffer = new byte[64 * 1024];
                for (String directoryName : RECOVERED_DIRECTORIES) {
                    Path directory = instanceDirectory.resolve(directoryName);
                    if (Files.isSymbolicLink(directory)) {
                        throw new IOException("Cannot snapshot a symbolic-link directory: " + directoryName);
                    }
                    if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)
                            && !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
                        throw new IOException("Expected an instance directory but found a file: " + directoryName);
                    }
                    zip.putNextEntry(new ZipEntry(directoryName + "/"));
                    zip.closeEntry();
                    if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) continue;

                    List<Path> files;
                    try (var walk = Files.walk(directory)) {
                        List<Path> visited = walk.toList();
                        if (visited.stream().anyMatch(Files::isSymbolicLink)) {
                            throw new IOException("Cannot snapshot symbolic links inside " + directoryName + ".");
                        }
                        files = visited.stream()
                                .filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                                .sorted(Comparator.comparing(path -> directory.relativize(path).toString()))
                                .toList();
                    }
                    for (Path file : files) {
                        Path relative = directory.relativize(file);
                        String entryName = directoryName + "/" + relative.toString().replace('\\', '/');
                        zip.putNextEntry(new ZipEntry(entryName));
                        try (InputStream input = Files.newInputStream(file)) {
                            int read;
                            while ((read = input.read(buffer)) != -1) {
                                expandedBytes += read;
                                if (expandedBytes > MAX_EXPANDED_BYTES) {
                                    throw new IOException("Recovery point exceeds the 20 GiB safety limit.");
                                }
                                zip.write(buffer, 0, read);
                            }
                        }
                        zip.closeEntry();
                        fileCount++;
                        if (fileCount > MAX_ENTRIES) throw new IOException("Recovery point contains too many files.");
                    }
                }
            }

            inspectArchive(temporary);
            try {
                Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, destination);
            }

            RecoveryPoint point = new RecoveryPoint(id, parseTimestamp(id), safeReason, expandedBytes, fileCount);
            recordTimeline(instance, LaunchHistoryRepository.Outcome.RECOVERY_CREATED,
                    "Created a local recovery point: " + safeReason);
            if (applyRetention) {
                try {
                    pruneRecoveryPoints(instanceId, LauncherSettings.getRecoveryPointRetention(), vantaDirectory);
                } catch (IOException cleanupFailure) {
                    System.err.println("Recovery point was saved, but retention cleanup failed: "
                            + cleanupFailure.getMessage());
                }
            }
            return point;
        } catch (Exception failure) {
            Files.deleteIfExists(temporary);
            Files.deleteIfExists(destination);
            if (failure instanceof IOException io) throw io;
            throw new IOException("Could not create an instance recovery point.", failure);
        }
    }

    public static List<RecoveryPoint> listRecoveryPoints(Instance instance) throws IOException {
        recoverInterruptedRestores(instance);
        return listRecoveryPoints(instance, MinecraftLocator.getVantaDirectoryPath());
    }

    static List<RecoveryPoint> listRecoveryPoints(Instance instance, Path vantaDirectory) throws IOException {
        String instanceId = safeInstanceId(instance == null ? null : instance.getId());
        Path directory = recoveryDirectory(instanceId, vantaDirectory);
        validateRecoveryStoragePath(directory, vantaDirectory);
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) return List.of();

        List<RecoveryPoint> points = new ArrayList<>();
        try (var files = Files.list(directory)) {
            for (Path archive : files.filter(path ->
                    path.getFileName().toString().matches("[0-9]{13}-[a-f0-9]{8}\\.zip")
                            && !Files.isSymbolicLink(path)
                            && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)).toList()) {
                try {
                    points.add(readPoint(archive));
                } catch (IOException invalid) {
                    // A damaged point is left untouched and is not offered for restore.
                }
            }
        }
        points.sort(Comparator.comparingLong(RecoveryPoint::createdAtEpochMillis).reversed()
                .thenComparing(RecoveryPoint::id, Comparator.reverseOrder()));
        return List.copyOf(points);
    }

    /**
     * Returns the exact files contained in a recovery point without extracting or
     * changing the instance. The archive is validated before its entries are exposed.
     */
    public static List<RecoveryFile> previewRecoveryPoint(Instance instance, String recoveryPointId)
            throws IOException {
        return previewRecoveryPoint(instance, recoveryPointId, MinecraftLocator.getVantaDirectoryPath());
    }

    static List<RecoveryFile> previewRecoveryPoint(
            Instance instance, String recoveryPointId, Path vantaDirectory
    ) throws IOException {
        String instanceId = safeInstanceId(instance == null ? null : instance.getId());
        if (recoveryPointId == null || !recoveryPointId.matches("[0-9]{13}-[a-f0-9]{8}")) {
            throw new IllegalArgumentException("Invalid recovery point identifier.");
        }
        Path recoveryDirectory = recoveryDirectory(instanceId, vantaDirectory);
        validateRecoveryStoragePath(recoveryDirectory, vantaDirectory);
        Path archive = recoveryDirectory.resolve(recoveryPointId + ".zip").normalize();
        if (!archive.startsWith(recoveryDirectory) || Files.isSymbolicLink(archive)
                || !Files.isRegularFile(archive, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Recovery point no longer exists or is unsafe.");
        }
        inspectArchive(archive);
        List<RecoveryFile> files = new ArrayList<>();
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || "recovery-point.txt".equals(entry.getName())) continue;
                files.add(new RecoveryFile(entry.getName(), Math.max(0L, entry.getSize())));
            }
        }
        files.sort(Comparator.comparing(RecoveryFile::path, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(files);
    }

    /**
     * Restores only the managed user-content directories. The new tree is fully staged
     * before publication; current directories are retained for rollback until
     * all replacements have succeeded.
     */
    public static void restoreRecoveryPoint(Instance instance, String recoveryPointId) throws IOException {
        recoverInterruptedRestores(instance);
        restoreRecoveryPoint(instance, recoveryPointId, MinecraftLocator.getVantaDirectoryPath());
    }

    static void restoreRecoveryPoint(Instance instance, String recoveryPointId, Path vantaDirectory)
            throws IOException {
        restoreRecoveryPoint(instance, recoveryPointId, vantaDirectory, NO_RESTORE_FAULT);
    }

    static void restoreRecoveryPoint(
            Instance instance,
            String recoveryPointId,
            Path vantaDirectory,
            RestoreFaultInjector faultInjector
    ) throws IOException {
        if (faultInjector == null) throw new IllegalArgumentException("Restore fault injector cannot be null.");
        Path instanceDirectory = requireInstanceDirectory(instance);
        String instanceId = safeInstanceId(instance.getId());
        if (recoveryPointId == null || !recoveryPointId.matches("[0-9]{13}-[a-f0-9]{8}")) {
            throw new IllegalArgumentException("Invalid recovery point identifier.");
        }
        Path recoveryDirectory = recoveryDirectory(instanceId, vantaDirectory);
        validateRecoveryStoragePath(recoveryDirectory, vantaDirectory);
        Path archive = recoveryDirectory.resolve(recoveryPointId + ".zip").normalize();
        if (!archive.startsWith(recoveryDirectory) || Files.isSymbolicLink(archive)
                || !Files.isRegularFile(archive, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Recovery point no longer exists or is unsafe.");
        }
        inspectArchive(archive);

        // Preserve the current state before replacing it, so a restore can itself be undone.
        createRecoveryPoint(instance, "Automatic snapshot before recovery restore", vantaDirectory, false);

        Path transaction = Files.createTempDirectory(instanceDirectory, ".vanta-recovery-");
        Path staged = transaction.resolve("staged");
        Path rollback = transaction.resolve("rollback");
        Files.createDirectories(staged);
        Files.createDirectories(rollback);
        List<String> movedOld = new ArrayList<>();
        List<String> published = new ArrayList<>();
        boolean committed = false;
        boolean rollbackComplete = false;

        try {
            extractManagedDirectories(archive, staged);
            preserveLoaderProfilesFromLegacyRecoveryPoints(instanceDirectory, staged);
            Set<String> originallyPresent = new HashSet<>();
            for (String directoryName : RECOVERED_DIRECTORIES) {
                Path current = instanceDirectory.resolve(directoryName);
                if (Files.isSymbolicLink(current)) {
                    throw new IOException("Cannot restore over a symbolic-link directory: " + directoryName);
                }
                if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                    if (!Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                        throw new IOException("Expected an instance directory but found a file: " + directoryName);
                    }
                    originallyPresent.add(directoryName);
                }
            }
            writeRestoreJournal(transaction, originallyPresent);
            for (String directoryName : RECOVERED_DIRECTORIES) {
                Path current = instanceDirectory.resolve(directoryName);
                Path old = rollback.resolve(directoryName);
                if (originallyPresent.contains(directoryName)) {
                    move(current, old);
                    movedOld.add(directoryName);
                }
                Path replacement = staged.resolve(directoryName);
                Files.createDirectories(replacement);
                move(replacement, current);
                published.add(directoryName);
                faultInjector.afterDirectoryPublished(directoryName);
            }
            writeRestoreCommitMarker(transaction);
            committed = true;
        } catch (Exception failure) {
            IOException rollbackFailure = null;
            for (int i = published.size() - 1; i >= 0; i--) {
                String name = published.get(i);
                try {
                    deleteTree(instanceDirectory.resolve(name));
                } catch (IOException ex) {
                    rollbackFailure = ex;
                }
            }
            for (int i = movedOld.size() - 1; i >= 0; i--) {
                String name = movedOld.get(i);
                try {
                    move(rollback.resolve(name), instanceDirectory.resolve(name));
                } catch (IOException ex) {
                    rollbackFailure = ex;
                }
            }
            rollbackComplete = rollbackFailure == null;
            if (rollbackFailure != null) failure.addSuppressed(rollbackFailure);
            if (failure instanceof IOException io) throw io;
            throw new IOException("Recovery restore failed; Vanta attempted to roll back the changed directories.", failure);
        } finally {
            if (committed || rollbackComplete) {
                try {
                    deleteTree(transaction);
                } catch (IOException cleanupFailure) {
                    System.err.println("Recovery transaction cleanup failed; leaving its directory for inspection: "
                            + transaction + " (" + cleanupFailure.getMessage() + ")");
                }
            }
            try {
                pruneRecoveryPoints(instanceId, LauncherSettings.getRecoveryPointRetention(), vantaDirectory);
            } catch (IOException cleanupFailure) {
                System.err.println("Recovery retention cleanup failed: " + cleanupFailure.getMessage());
            }
        }
        if (committed) {
            recordTimeline(instance, LaunchHistoryRepository.Outcome.RECOVERY_RESTORED,
                    "Restored a local recovery point");
        }
    }

    /**
     * Reverses any restore transaction interrupted before Vanta could report success.
     * A journal is published atomically before the first live directory is moved.
     */
    public static int recoverInterruptedRestores(Instance instance) throws IOException {
        Path instanceDirectory = requireInstanceDirectory(instance);
        int recovered = 0;
        try (var entries = Files.list(instanceDirectory)) {
            for (Path transaction : entries
                    .filter(path -> path.getFileName().toString().startsWith(".vanta-recovery-"))
                    .toList()) {
                if (Files.isSymbolicLink(transaction)
                        || !Files.isDirectory(transaction, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("An unsafe recovery transaction entry requires manual inspection: "
                            + transaction.getFileName());
                }
                String transactionName = transaction.getFileName().toString();
                if (!transactionName.matches("\\.vanta-recovery-[A-Za-z0-9-]+")) {
                    throw new IOException("An unrecognized recovery transaction directory requires manual inspection: "
                            + transactionName);
                }
                Path journal = transaction.resolve("restore-journal.txt");
                if (!Files.exists(journal, LinkOption.NOFOLLOW_LINKS)) {
                    // Publication cannot start until the complete journal exists. This also
                    // safely handles a crash immediately after the temporary directory was made.
                    deleteTree(transaction);
                    recovered++;
                    continue;
                }
                Path staged = transaction.resolve("staged");
                Path rollback = transaction.resolve("rollback");
                if (Files.isSymbolicLink(staged) || !Files.isDirectory(staged, LinkOption.NOFOLLOW_LINKS)
                        || Files.isSymbolicLink(rollback) || !Files.isDirectory(rollback, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Recovery transaction staging or rollback data is missing or unsafe: "
                            + transaction);
                }
                if (Files.isSymbolicLink(journal) || !Files.isRegularFile(journal, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Recovery transaction journal is not a regular file: " + transaction);
                }
                Path committedMarker = transaction.resolve("restore-committed");
                if (Files.exists(committedMarker, LinkOption.NOFOLLOW_LINKS)) {
                    if (Files.isSymbolicLink(committedMarker)
                            || !Files.isRegularFile(committedMarker, LinkOption.NOFOLLOW_LINKS)) {
                        throw new IOException("Recovery commit marker is unsafe: " + transaction);
                    }
                    // Publication completed; only transaction-directory cleanup was interrupted.
                    deleteTree(transaction);
                    continue;
                }
                List<String> lines = Files.readAllLines(journal, java.nio.charset.StandardCharsets.UTF_8);
                if (lines.size() != 2 || !"VANTA-RECOVERY-TRANSACTION-V1".equals(lines.get(0))
                        || !lines.get(1).startsWith("present=")) {
                    throw new IOException("Unrecognized recovery transaction journal: " + transaction);
                }
                Set<String> originallyPresent = new HashSet<>();
                String value = lines.get(1).substring("present=".length());
                if (!value.isBlank()) {
                    for (String name : value.split(",", -1)) {
                        if (!RECOVERED_DIRECTORIES.contains(name) || !originallyPresent.add(name)) {
                            throw new IOException("Invalid recovery transaction journal: " + transaction);
                        }
                    }
                }

                for (int i = RECOVERED_DIRECTORIES.size() - 1; i >= 0; i--) {
                    String name = RECOVERED_DIRECTORIES.get(i);
                    Path current = instanceDirectory.resolve(name);
                    Path previous = rollback.resolve(name);
                    boolean previousExists = Files.exists(previous, LinkOption.NOFOLLOW_LINKS);
                    if (originallyPresent.contains(name)) {
                        if (previousExists) {
                            if (Files.isSymbolicLink(previous)
                                    || !Files.isDirectory(previous, LinkOption.NOFOLLOW_LINKS)) {
                                throw new IOException("Unsafe rollback directory in transaction: " + name);
                            }
                            deleteTree(current);
                            move(previous, current);
                        } else if (Files.isSymbolicLink(current)
                                || !Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) {
                            throw new IOException("Original instance directory cannot be recovered: " + name);
                        }
                    } else {
                        deleteTree(current);
                    }
                }
                deleteTree(transaction);
                recovered++;
            }
        }
        return recovered;
    }

    private static void writeRestoreJournal(Path transaction, Set<String> originallyPresent) throws IOException {
        List<String> ordered = RECOVERED_DIRECTORIES.stream()
                .filter(originallyPresent::contains)
                .toList();
        String contents = "VANTA-RECOVERY-TRANSACTION-V1\npresent="
                + String.join(",", ordered) + "\n";
        Path temporary = transaction.resolve("restore-journal.txt.in-progress");
        Path journal = transaction.resolve("restore-journal.txt");
        Files.writeString(temporary, contents, java.nio.charset.StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
        move(temporary, journal);
    }

    private static void writeRestoreCommitMarker(Path transaction) throws IOException {
        Path temporary = transaction.resolve("restore-committed.in-progress");
        Path marker = transaction.resolve("restore-committed");
        Files.writeString(temporary, "committed", java.nio.charset.StandardCharsets.UTF_8,
                StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
        move(temporary, marker);
    }

    /**
     * Recovery points created before loader-profiles became a managed snapshot
     * directory do not contain that entry. Preserve the current profiles when
     * restoring those older archives instead of silently deleting user imports.
     */
    private static void preserveLoaderProfilesFromLegacyRecoveryPoints(
            Path instanceDirectory, Path stagedRoot
    ) throws IOException {
        Path stagedProfiles = stagedRoot.resolve("loader-profiles");
        if (Files.exists(stagedProfiles, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }

        Path currentProfiles = instanceDirectory.resolve("loader-profiles");
        if (Files.isSymbolicLink(currentProfiles)) {
            throw new IOException("Cannot preserve a symbolic-link loader profile directory.");
        }
        if (!Files.exists(currentProfiles, LinkOption.NOFOLLOW_LINKS)) {
            Files.createDirectories(stagedProfiles);
            return;
        }
        if (!Files.isDirectory(currentProfiles, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Expected loader-profiles to be a directory.");
        }

        try (var walk = Files.walk(currentProfiles)) {
            for (Path source : walk.toList()) {
                if (Files.isSymbolicLink(source)) {
                    throw new IOException("Cannot preserve symbolic links in loader-profiles.");
                }
                Path relative = currentProfiles.relativize(source);
                Path destination = stagedProfiles.resolve(relative).normalize();
                if (!destination.startsWith(stagedProfiles)) {
                    throw new IOException("Loader profile path escapes recovery staging.");
                }
                if (Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
                    Files.createDirectories(destination);
                } else if (Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
                    Files.createDirectories(destination.getParent());
                    Files.copy(source, destination, StandardCopyOption.COPY_ATTRIBUTES);
                } else {
                    throw new IOException("Unsupported entry in loader-profiles: " + source);
                }
            }
        }
    }

    private static void extractManagedDirectories(Path archive, Path stagedRoot) throws IOException {
        Set<String> seen = new HashSet<>();
        long expanded = 0;
        int entries = 0;
        byte[] buffer = new byte[64 * 1024];
        try (InputStream input = Files.newInputStream(archive);
             ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES + 16) throw new IOException("Recovery archive contains too many entries.");
                String raw = entry.getName();
                if (raw == null || raw.isBlank() || raw.indexOf((char) 0) >= 0) {
                    throw new IOException("Recovery archive contains an invalid path.");
                }
                String normalized = raw.replace('\\', '/');
                Path relative = Path.of(normalized).normalize();
                if (relative.isAbsolute() || relative.startsWith("..") || normalized.startsWith("/")
                        || normalized.matches("^[A-Za-z]:.*")) {
                    throw new IOException("Recovery archive contains an unsafe path.");
                }
                String key = relative.toString().replace('\\', '/').toLowerCase(Locale.ROOT);
                if (!seen.add(key)) throw new IOException("Recovery archive contains duplicate paths.");
                if (key.equals("recovery-point.txt")) {
                    while (zip.read(buffer) != -1) { /* consume and CRC-check */ }
                    zip.closeEntry();
                    continue;
                }
                String top = relative.getNameCount() == 0 ? "" : relative.getName(0).toString();
                if (!RECOVERED_DIRECTORIES.contains(top)) {
                    throw new IOException("Recovery archive contains an unmanaged path: " + raw);
                }
                Path output = stagedRoot.resolve(relative).normalize();
                if (!output.startsWith(stagedRoot)) throw new IOException("Recovery path escapes staging.");
                if (entry.isDirectory()) {
                    Files.createDirectories(output);
                } else {
                    Files.createDirectories(output.getParent());
                    try (OutputStream out = Files.newOutputStream(output)) {
                        int read;
                        while ((read = zip.read(buffer)) != -1) {
                            expanded += read;
                            if (expanded > MAX_EXPANDED_BYTES) throw new IOException("Recovery archive exceeds its size limit.");
                            out.write(buffer, 0, read);
                        }
                    }
                }
                zip.closeEntry();
            }
        } catch (java.util.zip.ZipException ex) {
            throw new IOException("Recovery archive is corrupt or failed its CRC check.", ex);
        } catch (java.nio.file.InvalidPathException ex) {
            throw new IOException("Recovery archive contains an invalid path.", ex);
        }
    }

    private static RecoveryPoint readPoint(Path archive) throws IOException {
        inspectArchive(archive);
        long timestamp = parseTimestamp(archive.getFileName().toString().replaceFirst("\\.zip$", ""));
        long expandedBytes = 0;
        int files = 0;
        String reason = "Recovery point";
        byte[] buffer = new byte[4096];
        try (InputStream input = Files.newInputStream(archive);
             ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.getName().equals("recovery-point.txt")) {
                    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                    int read;
                    while ((read = zip.read(buffer)) != -1) {
                        if (out.size() + read > 16 * 1024) throw new IOException("Recovery metadata is too large.");
                        out.write(buffer, 0, read);
                    }
                    String metadata = out.toString(java.nio.charset.StandardCharsets.UTF_8);
                    for (String line : metadata.split("\\R")) {
                        if (line.startsWith("Reason: ")) reason = line.substring("Reason: ".length());
                    }
                } else if (!entry.isDirectory()) {
                    files++;
                    int read;
                    while ((read = zip.read(buffer)) != -1) expandedBytes += read;
                }
                zip.closeEntry();
            }
        }
        return new RecoveryPoint(archive.getFileName().toString().replaceFirst("\\.zip$", ""),
                timestamp, reason, expandedBytes, files);
    }

    private static void inspectArchive(Path archive) throws IOException {
        Set<String> names = new HashSet<>();
        long expanded = 0;
        int entries = 0;
        byte[] buffer = new byte[64 * 1024];
        try (InputStream input = Files.newInputStream(archive);
             ZipInputStream zip = new ZipInputStream(input)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES + 16) throw new IOException("Recovery archive contains too many entries.");
                String name = entry.getName();
                if (name == null || name.isBlank() || name.indexOf((char) 0) >= 0) throw new IOException("Invalid recovery archive path.");
                String normalized = name.replace('\\', '/');
                Path relative = Path.of(normalized).normalize();
                if (relative.isAbsolute() || relative.startsWith("..") || normalized.startsWith("/")
                        || normalized.matches("^[A-Za-z]:.*")) throw new IOException("Unsafe recovery archive path.");
                String key = relative.toString().replace('\\', '/').toLowerCase(Locale.ROOT);
                if (!names.add(key)) throw new IOException("Duplicate recovery archive path.");
                if (key.equals("recovery-point.txt") && entry.isDirectory()) {
                    throw new IOException("Recovery point metadata must be a file.");
                }
                if (!key.equals("recovery-point.txt")) {
                    String top = relative.getNameCount() == 0 ? "" : relative.getName(0).toString();
                    if (!RECOVERED_DIRECTORIES.contains(top)
                            || (relative.getNameCount() == 1 && !entry.isDirectory())) {
                        throw new IOException("Unexpected recovery archive entry.");
                    }
                }
                int read;
                while ((read = zip.read(buffer)) != -1) {
                    expanded += read;
                    if (expanded > MAX_EXPANDED_BYTES) throw new IOException("Recovery archive exceeds its size limit.");
                }
                zip.closeEntry();
            }
        } catch (java.util.zip.ZipException ex) {
            throw new IOException("Recovery archive is corrupt or failed its CRC check.", ex);
        } catch (java.nio.file.InvalidPathException ex) {
            throw new IOException("Recovery archive contains an invalid path.", ex);
        }
        if (!names.contains("recovery-point.txt")) throw new IOException("Recovery point metadata is missing.");
        for (String directory : RECOVERED_DIRECTORIES) {
            // loader-profiles was added after the original recovery format; old
            // archives legitimately omit it and restore preserves current profiles.
            if (!directory.equals("loader-profiles") && !names.contains(directory)) {
                throw new IOException("Recovery point is missing " + directory + ".");
            }
        }
    }

    private static void pruneRecoveryPoints(String instanceId, int retention, Path vantaDirectory) throws IOException {
        Path directory = recoveryDirectory(instanceId, vantaDirectory);
        validateRecoveryStoragePath(directory, vantaDirectory);
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) return;
        try (var files = Files.list(directory)) {
            List<Path> archives = files.filter(path ->
                            path.getFileName().toString().matches("[0-9]{13}-[a-f0-9]{8}\\.zip")
                                    && !Files.isSymbolicLink(path)
                                    && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .sorted(Comparator.comparing((Path path) -> path.getFileName().toString()).reversed())
                    .toList();
            for (int i = retention; i < archives.size(); i++) Files.deleteIfExists(archives.get(i));
        }
    }

    private static Path recoveryDirectory(String instanceId) {
        return recoveryDirectory(instanceId, MinecraftLocator.getVantaDirectoryPath());
    }

    private static Path recoveryDirectory(String instanceId, Path vantaDirectory) {
        if (vantaDirectory == null) throw new IllegalArgumentException("Vanta data directory is required.");
        return vantaDirectory.toAbsolutePath().normalize()
                .resolve("recovery-points").resolve(instanceId).normalize();
    }

    /**
     * Reject symlinked storage components before reading a recovery archive. Checking
     * only the final ZIP is insufficient: a symlinked parent could redirect the
     * restore outside Vanta's recovery-point directory.
     */
    private static void validateRecoveryStoragePath(Path recoveryDirectory, Path vantaDirectory)
            throws IOException {
        Path root = vantaDirectory.toAbsolutePath().normalize();
        Path recoveryRoot = root.resolve("recovery-points").normalize();
        if (Files.isSymbolicLink(root)
                || (Files.exists(root, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("Vanta data directory is not a safe directory.");
        }
        if (Files.isSymbolicLink(recoveryRoot)
                || (Files.exists(recoveryRoot, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isDirectory(recoveryRoot, LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("Recovery-point storage directory is not safe.");
        }
        if (Files.isSymbolicLink(recoveryDirectory)
                || (Files.exists(recoveryDirectory, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isDirectory(recoveryDirectory, LinkOption.NOFOLLOW_LINKS))) {
            throw new IOException("Instance recovery-point directory is not safe.");
        }
    }

    private static Path requireInstanceDirectory(Instance instance) throws IOException {
        if (instance == null || instance.getDirectory() == null || instance.getId() == null) {
            throw new IllegalArgumentException("A valid instance is required.");
        }
        Path directory = instance.getDirectory().toAbsolutePath().normalize();
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Instance directory does not exist or is a symbolic link.");
        }
        return directory;
    }

    private static String safeInstanceId(String id) {
        if (id == null || !id.matches("[A-Za-z0-9._-]{1,100}") || id.equals(".") || id.equals("..")) {
            throw new IllegalArgumentException("Invalid instance identifier.");
        }
        return id;
    }

    private static long parseTimestamp(String id) {
        try {
            return Long.parseLong(id.substring(0, id.indexOf('-')));
        } catch (RuntimeException ex) {
            return 0L;
        }
    }

    private static void move(Path source, Path destination) throws IOException {
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
            Files.move(source, destination);
        }
    }

    private static void deleteTree(Path root) throws IOException {
        if (root == null || !Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return;
        try (var walk = Files.walk(root)) {
            for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }
}
