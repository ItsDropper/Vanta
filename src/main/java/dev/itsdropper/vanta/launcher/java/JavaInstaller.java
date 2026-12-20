package dev.itsdropper.vanta.launcher.java;

import dev.itsdropper.vanta.launcher.MinecraftLocator;
import dev.itsdropper.vanta.launcher.Platform;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class JavaInstaller {

    // =============================================================
    // INSTALL JAVA
    // =============================================================

    public static Path install(int version) throws Exception {
        return install(version, String.valueOf(version));
    }

    /**
     * Installs a dedicated Eclipse Temurin HotSpot runtime for workloads that
     * require ZGC. It is kept separate from the ordinary managed runtime so
     * custom/legacy Java selections are never overwritten.
     */
    public static Path installZgcCompatible(int version) throws Exception {
        return install(version, version + "-zgc");
    }

    private static Path install(int version, String runtimeDirectory) throws Exception {
        if (version <= 0 || !runtimeDirectory.matches(version + "(?:-zgc)?")) {
            throw new IllegalArgumentException("Invalid managed Java runtime target.");
        }

        Path javaDirectory = MinecraftLocator.getVantaDirectory()
                .resolve("java")
                .resolve(runtimeDirectory);

        Files.createDirectories(
                javaDirectory
        );

        Path existing =
                findJavaExecutable(
                        javaDirectory
                );

        if (existing != null) {
            try {
                JavaVerifier.verify(existing, version);
                if (!runtimeDirectory.endsWith("-zgc") || JavaVerifier.supportsZgc(existing)) {
                    return existing;
                }
            } catch (Exception invalidRuntime) {
                System.err.println("Discarding invalid managed Java runtime: " + invalidRuntime.getMessage());
            }
            // Never reuse a partially extracted, wrong-version, or non-ZGC runtime.
            deleteDirectoryTree(javaDirectory);
            Files.createDirectories(javaDirectory);
        }

        dev.itsdropper.vanta.ui.components.NotificationManager notifications =
                dev.itsdropper.vanta.ui.components.NotificationManager.getGlobal();
        if (notifications != null) {
            notifications.showProgress("Installing Java " + version,
                    "Preparing the verified Temurin runtime...");
        }

        try {
            String os = Platform.adoptiumOs();
            String architecture = Platform.adoptiumArchitecture();
        String metadataUrl = "https://api.adoptium.net/v3/assets/latest/" + version
                + "/hotspot?architecture=" + architecture + "&image_type=jdk&os=" + os + "&vendor=eclipse";
        dev.itsdropper.vanta.json.JsonNode assets =
                dev.itsdropper.vanta.launcher.instance.DownloadUtil.downloadJson(metadataUrl);
        dev.itsdropper.vanta.json.JsonNode packageInfo = assets.isArray() && !assets.isEmpty()
                ? assets.get(0).path("binary").path("package")
                : dev.itsdropper.vanta.json.JsonNodeFactory.instance.nullNode();
        String downloadUrl = packageInfo.path("link").asText("");
        String expectedSha256 = packageInfo.path("checksum").asText("").toLowerCase(java.util.Locale.ROOT);
        if (!downloadUrl.startsWith("https://github.com/adoptium/")
                || !expectedSha256.matches("[0-9a-f]{64}")) {
            throw new IOException("Eclipse Temurin did not provide a trusted download URL and SHA-256 checksum.");
        }

            System.out.println(
                "Downloading Temurin Java "
                        + version
                        + "..."
        );

        boolean windows = Platform.operatingSystem() == Platform.OperatingSystem.WINDOWS;
        Path archive = javaDirectory.resolve(windows ? "java.zip" : "java.tar.gz");

        if (notifications != null) {
            notifications.updateProgress("Downloading the Temurin Java " + version + " archive...");
        }
        dev.itsdropper.vanta.launcher.instance.DownloadUtil.downloadFile(downloadUrl, archive, null);
        if (notifications != null) {
            notifications.updateProgress("Verifying the downloaded archive checksum...");
        }
        if (!sha256(archive).equals(expectedSha256)) {
            Files.deleteIfExists(archive);
            throw new IOException("Temurin Java archive failed SHA-256 verification.");
        }

        System.out.println(
                "Extracting Java "
                        + version
                        + "..."
        );

        if (notifications != null) {
            notifications.updateProgress("Extracting Java " + version + "...");
        }
        if (windows) {
            extractZip(archive, javaDirectory);
        } else {
            extractTarGz(archive, javaDirectory);
        }

        Files.deleteIfExists(archive);

        Path java =
                findJavaExecutable(
                        javaDirectory
                );

        if (java == null) {

            throw new IllegalStateException(
                    "Java "
                            + version
                            + " was downloaded, "
                            + "but the Java executable could not "
                            + "be found."
            );
        }

        /*
         * Verify that the downloaded runtime actually works and is
         * the expected Java version.
         */
        if (notifications != null) {
            notifications.updateProgress("Verifying Java " + version
                    + (runtimeDirectory.endsWith("-zgc") ? " and ZGC support..." : "..."));
        }
        JavaVerifier.verify(java, version);
        if (runtimeDirectory.endsWith("-zgc") && !JavaVerifier.supportsZgc(java)) {
            throw new IllegalStateException("The installed Temurin runtime does not support ZGC.");
        }

        System.out.println(
                "Java "
                        + version
                        + " installed successfully."
        );
        if (notifications != null) {
            notifications.finishProgress("Java installed", "Temurin Java " + version + " is ready.");
        }

        return java;
        } catch (Exception failure) {
            if (notifications != null) {
                notifications.failProgress("Java installation failed",
                        failure.getMessage() == null
                                ? "Vanta could not install a compatible Java runtime."
                                : failure.getMessage());
            }
            throw failure;
        }
    }

    private static void deleteDirectoryTree(Path directory) throws IOException {
        if (!Files.exists(directory)) return;
        try (var paths = Files.walk(directory)) {
            for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    // =============================================================
    // FIND JAVA EXECUTABLE
    // =============================================================

    private static Path findJavaExecutable(
            Path directory
    ) {

        try {

            try (var stream =
                         Files.walk(
                                 directory,
                                 6
                         )) {

                return stream
                        .filter(Files::isRegularFile)
                        .filter(path ->
                                path.getFileName()
                                        .toString()
                                        .equalsIgnoreCase(
                                                Platform.javaExecutableName()
                                        )
                        )
                        .filter(path ->
                                path.getParent() != null
                                        && path.getParent()
                                        .getFileName()
                                        .toString()
                                        .equalsIgnoreCase(
                                                "bin"
                                        )
                        )
                        .findFirst()
                        .orElse(null);
            }

        } catch (IOException e) {

            return null;
        }
    }

    private static String sha256(Path file) throws IOException {
        final java.security.MessageDigest digest;
        try {
            digest = java.security.MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable.", impossible);
        }
        try (InputStream input = Files.newInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        StringBuilder result = new StringBuilder(64);
        for (byte value : digest.digest()) result.append(String.format("%02x", value & 0xff));
        return result.toString();
    }

    // =============================================================
    // EXTRACT TAR.GZ (Linux/macOS)
    // =============================================================

    private static void extractTarGz(Path archive, Path destination) throws IOException {
        Process listing = new ProcessBuilder("tar", "-tzf", archive.toString())
                .redirectErrorStream(true).start();
            dev.itsdropper.vanta.LauncherProcessLifecycle.registerChildProcess(listing);
        String entries;
        try (InputStream input = listing.getInputStream()) {
            entries = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        try {
            if (listing.waitFor() != 0) {
                throw new IOException("The downloaded Java archive could not be inspected.");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while inspecting the Java archive.", interrupted);
        }

        Path root = destination.toAbsolutePath().normalize();
        for (String entry : entries.split("\\R")) {
            if (entry.isBlank()) continue;
            Path resolved = root.resolve(entry).normalize();
            if (Path.of(entry).isAbsolute() || !resolved.startsWith(root)) {
                throw new IOException("Unsafe Java archive entry rejected.");
            }
        }

        Process extraction = new ProcessBuilder(
                "tar", "-xzf", archive.toString(), "-C", root.toString())
                .redirectErrorStream(true).start();
            dev.itsdropper.vanta.LauncherProcessLifecycle.registerChildProcess(extraction);
        String output;
        try (InputStream input = extraction.getInputStream()) {
            output = new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        }
        try {
            if (extraction.waitFor() != 0) {
                throw new IOException("Java archive extraction failed: "
                        + (output.isBlank() ? "tar returned a non-zero exit code." : output));
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while extracting the Java archive.", interrupted);
        }
    }

    // =============================================================
    // EXTRACT ZIP
    // =============================================================

    private static void extractZip(
            Path zipFile,
            Path destination
    ) throws IOException {

        Path normalizedDestination =
                destination
                        .toAbsolutePath()
                        .normalize();

        try (ZipInputStream zip =
                     new ZipInputStream(
                             Files.newInputStream(
                                     zipFile
                             )
                     )) {

            ZipEntry entry;

            while ((entry =
                    zip.getNextEntry()) != null) {

                Path target =
                        normalizedDestination
                                .resolve(
                                        entry.getName()
                                )
                                .normalize();

                /*
                 * Prevent ZIP path traversal.
                 */
                if (!target.startsWith(
                        normalizedDestination
                )) {

                    throw new IOException(
                            "Unsafe ZIP entry: "
                                    + entry.getName()
                    );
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

                Files.copy(
                        zip,
                        target,
                        StandardCopyOption.REPLACE_EXISTING
                );
            }
        }
    }
}

