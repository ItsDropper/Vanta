package dev.itsdropper.vanta.launcher.instance;

import dev.itsdropper.vanta.json.JsonNode;
import dev.itsdropper.vanta.json.ObjectMapper;

import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.ui.LauncherSettings;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class MrpackInstaller {

    private static final ObjectMapper MAPPER =
            new ObjectMapper();

    private static final String INDEX_FILE =
            "modrinth.index.json";

    // Bound untrusted archive metadata and decompression independently of the
    // compressed archive size. These limits are intentionally generous for
    // ordinary Minecraft modpacks while preventing archive-bomb exhaustion.
    static final int MAX_ARCHIVE_ENTRIES = 100_000;
    static final int MAX_INDEX_BYTES = 4 * 1024 * 1024;
    static final long MAX_OVERRIDE_FILE_BYTES = 512L * 1024 * 1024;
    static final long MAX_OVERRIDE_TOTAL_BYTES = 2L * 1024 * 1024 * 1024;

// =============================================================
// IMPORT
// =============================================================

    public static Instance importMrpack(
            Path mrpack
    ) throws Exception {

        if (mrpack == null) {
            throw new IllegalArgumentException(
                    "Modpack file cannot be null."
            );
        }

        if (!Files.exists(mrpack)) {
            throw new IOException(
                    "Modpack file does not exist."
            );
        }

        if (!Files.isRegularFile(mrpack)) {
            throw new IOException(
                    "Modpack path is not a file."
            );
        }

        // ---------------------------------------------------------
        // READ INDEX
        // ---------------------------------------------------------

        JsonNode index =
                readIndex(
                        mrpack
                );

        validateIndex(
                index
        );

        JsonNode dependencies =
                index.get("dependencies");

        String minecraftVersion =
                dependencies
                        .get("minecraft")
                        .asText();

        String loader;
        String loaderVersion = null;

        if (dependencies.has("fabric-loader")) {

            loader =
                    "Fabric";

            loaderVersion =
                    dependencies
                            .get("fabric-loader")
                            .asText();

            if (loaderVersion.isBlank() || "null".equalsIgnoreCase(loaderVersion)) {
                throw new IllegalStateException("Modpack Fabric Loader version is missing.");
            }

        } else if (dependencies.has("quilt-loader")) {
            loader = "Quilt";
            loaderVersion = dependencies.path("quilt-loader").asText();
            if (loaderVersion.isBlank() || "null".equalsIgnoreCase(loaderVersion)) {
                throw new IllegalStateException("Modpack Quilt Loader version is missing.");
            }
        } else if (dependencies.has("ornithe")) {
            loader = "Ornithe";
            loaderVersion = dependencies.path("ornithe").asText();
            if (loaderVersion.isBlank() || "null".equalsIgnoreCase(loaderVersion)) {
                throw new IllegalStateException("Modpack Ornithe Loader version is missing.");
            }
        } else if (dependencies.has("neoforge")) {
            loader = "NeoForge";
            loaderVersion = dependencies.path("neoforge").asText();
            if (loaderVersion.isBlank() || "null".equalsIgnoreCase(loaderVersion)) {
                throw new IllegalStateException("Modpack NeoForge version is missing.");
            }
        } else if (dependencies.has("nilloader")) {
            loader = "NilLoader";
            loaderVersion = dependencies.path("nilloader").asText();
            if (loaderVersion.isBlank() || "null".equalsIgnoreCase(loaderVersion)) {
                throw new IllegalStateException("Modpack NilLoader version is missing.");
            }
        } else if (dependencies.has("forge")) {
            loader = "Forge";
            loaderVersion = dependencies.path("forge").asText();
            if (loaderVersion.isBlank() || "null".equalsIgnoreCase(loaderVersion)) {
                throw new IllegalStateException("Modpack Forge version is missing.");
            }
        } else {

            loader =
                    "Vanilla";
        }

        String name =
                index.path("name")
                        .asText("Imported Modpack");

        // ---------------------------------------------------------
        // CREATE BASE INSTANCE
        // ---------------------------------------------------------

        Instance instance;

        if ("Fabric".equals(loader)) {

            // Respect the loader version pinned by the modpack index.
            instance = InstanceInstaller.installFabric(name, minecraftVersion, loaderVersion);

        } else if ("Quilt".equals(loader)) {

            instance = InstanceInstaller.installQuilt(name, minecraftVersion, loaderVersion);

        } else if ("Ornithe".equals(loader)) {
            instance = InstanceInstaller.installOrnithe(name, minecraftVersion, loaderVersion);

        } else if ("NeoForge".equals(loader)) {

            instance = InstanceInstaller.installNeoForge(name, minecraftVersion, loaderVersion);

        } else if ("NilLoader".equals(loader)) {

            instance = InstanceInstaller.installNilLoader(name, minecraftVersion, loaderVersion);

        } else if ("Forge".equals(loader)) {

            instance = InstanceInstaller.installForge(name, minecraftVersion, loaderVersion);

        } else {

            instance =
                    InstanceInstaller.installVanilla(
                            name,
                            minecraftVersion
                    );
        }

        try {

            // -----------------------------------------------------
            // PACK FILES
            // -----------------------------------------------------

            installFiles(
                    mrpack,
                    index,
                    instance
            );

            // -----------------------------------------------------
            // OVERRIDES
            // -----------------------------------------------------

            installOverrides(
                    mrpack,
                    instance
            );

            return instance;

        } catch (Exception e) {

            try {
                InstanceManager.deleteInstance(
                        instance
                );
            } catch (Exception ignored) {
            }

            throw e;
        }
    }

// =============================================================
// READ INDEX
// =============================================================

    private static JsonNode readIndex(
            Path mrpack
    ) throws Exception {

        try (
                InputStream input =
                        Files.newInputStream(
                                mrpack
                        );

                ZipInputStream zip =
                        new ZipInputStream(
                                input
                        )
        ) {

            ZipEntry entry;
            int entryCount = 0;
            long skippedExpandedBytes = 0L;
            byte[] buffer = new byte[32 * 1024];

            while ((entry = zip.getNextEntry()) != null) {
                if (++entryCount > MAX_ARCHIVE_ENTRIES) {
                    throw new IOException("Modpack archive contains too many entries.");
                }

                if (!entry.isDirectory() && INDEX_FILE.equals(entry.getName())) {
                    byte[] indexBytes = zip.readNBytes(MAX_INDEX_BYTES + 1);
                    if (indexBytes.length > MAX_INDEX_BYTES) {
                        throw new IOException("Modrinth modpack index exceeds the maximum permitted size.");
                    }
                    return MAPPER.readTree(new ByteArrayInputStream(indexBytes));
                }

                // ZipInputStream drains the previous entry when advancing to
                // the next one. Drain explicitly under limits so an attacker
                // cannot hide a decompression bomb before the index entry.
                long entryBytes = 0L;
                int read;
                while ((read = zip.read(buffer)) != -1) {
                    entryBytes += read;
                    skippedExpandedBytes += read;
                    validateOverrideSize(entryBytes, skippedExpandedBytes);
                }
            }
        }

        throw new IllegalStateException(
                "Invalid .mrpack: modrinth.index.json is missing."
        );
    }

// =============================================================
// VALIDATE INDEX
// =============================================================

    static void validateIndex(
            JsonNode index
    ) {

        if (index == null
                || !index.isObject()) {

            throw new IllegalStateException(
                    "Invalid modrinth.index.json."
            );
        }

        int formatVersion =
                index.path(
                        "formatVersion"
                ).asInt(
                        -1
                );

        if (formatVersion != 1) {

            throw new IllegalStateException(
                    "Unsupported .mrpack format version: "
                            + formatVersion
            );
        }

        String game =
                index.path("game")
                        .asText();

        if (!"minecraft".equalsIgnoreCase(game)) {

            throw new IllegalStateException(
                    "This .mrpack is not a Minecraft modpack."
            );
        }

        JsonNode dependencies =
                index.get("dependencies");

        if (dependencies == null
                || !dependencies.isObject()) {

            throw new IllegalStateException(
                    "Modpack Minecraft dependency is missing."
            );
        }

        if (!dependencies.has("minecraft")
                || !dependencies.get("minecraft").isTextual()
                || dependencies.get("minecraft").asText().isBlank()) {
            throw new IllegalStateException("Modpack Minecraft version is missing.");
        }

        java.util.Set<String> supportedLoaderKeys = java.util.Set.of(
                "fabric-loader", "quilt-loader", "ornithe", "neoforge", "nilloader", "forge");
        int loaderCount = 0;
        var dependencyNames = dependencies.fieldNames();
        while (dependencyNames.hasNext()) {
            String dependency = dependencyNames.next();
            if ("minecraft".equals(dependency)) continue;
            if (!supportedLoaderKeys.contains(dependency)) {
                throw new IllegalStateException(
                        "This modpack declares an unsupported loader dependency: " + dependency);
            }
            loaderCount++;
        }
        if (loaderCount > 1) {
            throw new IllegalStateException("Modpack declares multiple competing Minecraft loaders.");
        }
    }

// =============================================================
// PACK FILES
// =============================================================

    private static void installFiles(
            Path mrpack,
            JsonNode index,
            Instance instance
    ) throws Exception {

        JsonNode files =
                index.get("files");

        if (files == null
                || !files.isArray()) {

            return;
        }

        if (files.size() > MAX_ARCHIVE_ENTRIES) {
            throw new IOException("Modpack declares too many downloadable files.");
        }

        List<PackFile> downloadsNeeded = new ArrayList<>();

        for (JsonNode file : files) {

            String path =
                    file.path("path")
                            .asText();

            if (path.isBlank()) {
                continue;
            }

            Path target =
                    resolveSafePath(
                            instance.getDirectory(),
                            path
                    );

            JsonNode downloads =
                    file.get("downloads");

            if (downloads == null
                    || !downloads.isArray()
                    || downloads.isEmpty()) {

                throw new IllegalStateException(
                        "No download URL for modpack file: "
                                + path
                );
            }

            String sha1 =
                    file.path("hashes")
                            .path("sha1")
                            .asText(null);

            String sha512 =
                    file.path("hashes")
                            .path("sha512")
                            .asText(null);

            List<String> urls = new ArrayList<>();

            for (JsonNode download : downloads) {

                if (download != null
                        && download.isTextual()
                        && download.asText().startsWith("https://")) {

                    urls.add(download.asText());
                }
            }

            if (urls.isEmpty()) {

                throw new IllegalStateException(
                        "No HTTPS download URL for modpack file: "
                                + path
                );
            }

            downloadsNeeded.add(new PackFile(path, target, urls, sha1, sha512));
        }

        // Every entry is validated before anything is downloaded.
        downloadAll(downloadsNeeded,
                LauncherSettings.getEffectiveDownloadThreads(downloadsNeeded.size()),
                MrpackInstaller::downloadAndVerify);
    }

    record PackFile(String path, Path target, List<String> urls, String sha1, String sha512) {
    }

    @FunctionalInterface
    interface PackFileFetcher {
        void fetch(String url, Path target, String sha1, String sha512) throws Exception;
    }

    /** Downloads the files side by side. The first file that cannot be fetched stops the rest. */
    static void downloadAll(List<PackFile> files, int threads, PackFileFetcher fetcher) throws Exception {
        if (files.isEmpty()) return;
        ExecutorService executor = Executors.newFixedThreadPool(Math.max(1, Math.min(threads, files.size())));
        try {
            CompletionService<Void> completed = new ExecutorCompletionService<>(executor);
            for (PackFile file : files) {
                completed.submit(() -> {
                    fetchFromAnyMirror(file, fetcher);
                    return null;
                });
            }
            for (int remaining = files.size(); remaining > 0; remaining--) {
                try {
                    completed.take().get();
                } catch (ExecutionException failure) {
                    if (failure.getCause() instanceof Exception cause) throw cause;
                    throw failure;
                }
            }
        } finally {
            executor.shutdownNow();
            // A failed install is cleaned up by the caller, so no worker may still be writing.
            executor.awaitTermination(30, TimeUnit.SECONDS);
        }
    }

    private static void fetchFromAnyMirror(PackFile file, PackFileFetcher fetcher) throws Exception {
        Exception failure = null;
        for (String url : file.urls()) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            try {
                fetcher.fetch(url, file.target(), file.sha1(), file.sha512());
                return;
            } catch (InterruptedException interrupted) {
                throw interrupted;
            } catch (Exception mirrorFailure) {
                failure = mirrorFailure;
            }
        }
        throw new IOException("Could not download modpack file: " + file.path(), failure);
    }

// =============================================================
// DOWNLOAD
// =============================================================

    private static void downloadAndVerify(
            String url,
            Path target,
            String expectedSha1,
            String expectedSha512
    ) throws Exception {

        DownloadUtil.downloadFile(
                url,
                target,
                expectedSha1
        );

        boolean verified =
                false;

        if (expectedSha1 != null
                && !expectedSha1.isBlank()) {

            String actualSha1 =
                    calculateHash(
                            target,
                            "SHA-1"
                    );

            if (!actualSha1.equalsIgnoreCase(
                    expectedSha1
            )) {

                Files.deleteIfExists(
                        target
                );

                throw new IOException(
                        "SHA-1 verification failed for "
                                + target.getFileName()
                );
            }

            verified = true;
        }

        if (expectedSha512 != null
                && !expectedSha512.isBlank()) {

            String actualSha512 =
                    calculateHash(
                            target,
                            "SHA-512"
                    );

            if (!actualSha512.equalsIgnoreCase(
                    expectedSha512
            )) {

                Files.deleteIfExists(
                        target
                );

                throw new IOException(
                        "SHA-512 verification failed for "
                                + target.getFileName()
                );
            }

            verified = true;
        }

        if (!verified) {

            Files.deleteIfExists(
                    target
            );

            throw new IOException(
                    "Modpack file has no usable checksum: "
                            + target.getFileName()
            );
        }
    }

// =============================================================
// OVERRIDES
// =============================================================

    private static void installOverrides(
            Path mrpack,
            Instance instance
    ) throws Exception {

        try (
                InputStream input =
                        Files.newInputStream(
                                mrpack
                        );

                ZipInputStream zip =
                        new ZipInputStream(
                                input
                        )
        ) {

            ZipEntry entry;

            int entryCount = 0;
            long totalExpandedBytes = 0L;
            byte[] buffer = new byte[32 * 1024];

            while ((entry = zip.getNextEntry()) != null) {
                if (++entryCount > MAX_ARCHIVE_ENTRIES) {
                    throw new IOException("Modpack archive contains too many entries.");
                }

                String entryName =
                        entry.getName();

                if (!entryName.startsWith("overrides/")) {
                    // Drain non-override entries explicitly under the same
                    // expansion limits; getNextEntry() otherwise drains them
                    // implicitly without giving this importer a byte budget.
                    long skippedEntryBytes = 0L;
                    int skippedRead;
                    while ((skippedRead = zip.read(buffer)) != -1) {
                        skippedEntryBytes += skippedRead;
                        totalExpandedBytes += skippedRead;
                        validateOverrideSize(skippedEntryBytes, totalExpandedBytes);
                    }
                    continue;
                }

                String relative =
                        entryName.substring(
                                "overrides/".length()
                        );

                if (relative.isBlank()) {
                    continue;
                }

                Path target = resolveOverridePath(
                        instance.getDirectory(), entryName, entry.isDirectory());

                if (target == null) {
                    continue;
                }

                if (entry.isDirectory()) {

                    Files.createDirectories(
                            target
                    );

                    continue;
                }

                if (target.getParent() != null) {

                    Files.createDirectories(
                            target.getParent()
                    );
                }

                // Stream with explicit per-entry and aggregate expanded-size
                // limits. ZipEntry.getSize() is attacker-controlled metadata
                // and is therefore not trusted for enforcement.
                long fileBytes = 0L;
                try (var output = Files.newOutputStream(target,
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                        StandardOpenOption.WRITE)) {
                    int read;
                    while ((read = zip.read(buffer)) != -1) {
                        fileBytes += read;
                        totalExpandedBytes += read;
                        validateOverrideSize(fileBytes, totalExpandedBytes);
                        output.write(buffer, 0, read);
                    }
                }
            }
        }
    }

    /**
     * Resolves an overrides/ ZIP entry. ZIP directory entries conventionally
     * end in '/', which is a separator rather than an empty path component.
     * Strip that one terminal separator before applying the strict path checks.
     * The overrides/ root itself has no destination and is intentionally ignored.
     */
    static Path resolveOverridePath(Path instanceDirectory, String entryName, boolean directory)
            throws IOException {
        if (entryName == null || !entryName.startsWith("overrides/")) {
            throw new IOException("Invalid modpack override entry: " + entryName);
        }

        String relative = entryName.substring("overrides/".length());
        if (directory && relative.endsWith("/")) {
            relative = relative.substring(0, relative.length() - 1);
        }
        if (relative.isBlank()) {
            return null;
        }
        return resolveSafePath(instanceDirectory, relative);
    }

    static void validateOverrideSize(long fileBytes, long totalExpandedBytes) throws IOException {
        if (fileBytes < 0 || totalExpandedBytes < 0
                || fileBytes > MAX_OVERRIDE_FILE_BYTES
                || totalExpandedBytes > MAX_OVERRIDE_TOTAL_BYTES) {
            throw new IOException("Modpack overrides exceed the permitted expanded size.");
        }
    }

// =============================================================
// SAFE PATH
// =============================================================

    static Path resolveSafePath(
            Path instanceDirectory,
            String relativePath
    ) throws IOException {

        if (relativePath == null
                || relativePath.isBlank()) {

            throw new IOException(
                    "Invalid empty modpack path."
            );
        }

        String normalized = relativePath.replace('\\', '/');

        if (normalized.startsWith("/")
                || normalized.matches("^[A-Za-z]:.*")
                || normalized.indexOf(':') >= 0
                || normalized.indexOf('\0') >= 0) {

            throw new IOException(
                    "Unsafe modpack path: "
                            + relativePath
            );
        }

        String[] segments = normalized.split("/", -1);
        for (String segment : segments) {
            if (segment.isBlank() || ".".equals(segment) || "..".equals(segment)
                    || segment.endsWith(".") || segment.endsWith(" ")
                    || segment.matches("(?i)^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\\..*)?$")) {
                throw new IOException("Unsafe modpack path: " + relativePath);
            }
            if (segment.chars().anyMatch(character -> "<>\\\"|?*".indexOf(character) >= 0)) {
                throw new IOException("Unsafe modpack path: " + relativePath);
            }
        }

        // These files are owned by Vanta, not by an imported Minecraft pack.
        // Compare case-insensitively because Windows filesystems commonly do.
        String firstSegment = segments[0];
        if (firstSegment.equalsIgnoreCase("settings.json")
                || firstSegment.equalsIgnoreCase("instance.json")
                || firstSegment.equalsIgnoreCase(".installing")) {
            throw new IOException("Modpack cannot replace Vanta-managed instance metadata: " + relativePath);
        }

        Path base =
                instanceDirectory
                        .toAbsolutePath()
                        .normalize();

        Path resolved =
                base.resolve(
                        normalized
                ).normalize();

        if (!resolved.startsWith(base)) {

            throw new IOException(
                    "Unsafe modpack path: "
                            + relativePath
            );
        }

        return resolved;
    }

// =============================================================
// HASH
// =============================================================

    private static String calculateHash(
            Path file,
            String algorithm
    ) throws Exception {

        MessageDigest digest =
                MessageDigest.getInstance(
                        algorithm
                );

        try (InputStream input =
                     Files.newInputStream(
                             file
                     )) {

            byte[] buffer =
                    new byte[8192];

            int read;

            while ((read = input.read(buffer)) != -1) {

                digest.update(
                        buffer,
                        0,
                        read
                );
            }
        }

        byte[] hash =
                digest.digest();

        StringBuilder result =
                new StringBuilder(
                        hash.length * 2
                );

        for (byte value : hash) {

            result.append(
                    String.format(
                            "%02x",
                            value & 0xff
                    )
            );
        }

        return result.toString();
    }


}
