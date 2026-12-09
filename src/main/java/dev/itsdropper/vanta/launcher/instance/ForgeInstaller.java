package dev.itsdropper.vanta.launcher.instance;

import dev.itsdropper.vanta.json.JsonNode;
import dev.itsdropper.vanta.json.ArrayNode;
import dev.itsdropper.vanta.json.ObjectNode;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.Platform;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

public final class ForgeInstaller {

    private static final String PROMOTIONS_URL =
            "https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json";

    private static final String MAVEN_BASE =
            "https://maven.minecraftforge.net/net/minecraftforge/forge/";

    private ForgeInstaller() {
    }

    public static String findLatestLoaderVersion(
            String minecraftVersion
    ) throws Exception {

        if (minecraftVersion == null || minecraftVersion.isBlank()) {
            throw new IllegalArgumentException("Minecraft version cannot be empty.");
        }

        String metadataUrl =
                MAVEN_BASE
                        + "maven-metadata.xml";

        Path metadataFile =
                Files.createTempFile(
                        "vanta-forge-metadata-",
                        ".xml"
                );

        try {
            downloadVerifiedMavenArtifact(metadataUrl, metadataFile);

            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            var document = factory.newDocumentBuilder().parse(metadataFile.toFile());

            var versionNodes =
                    document.getElementsByTagName("version");

            List<String> candidates =
                    new ArrayList<>();

            String prefix =
                    minecraftVersion + "-";

            for (int i = 0; i < versionNodes.getLength(); i++) {
                String version =
                        versionNodes.item(i)
                                .getTextContent()
                                .trim();

                if (version.startsWith(prefix)
                        && version.length() > prefix.length()) {
                    candidates.add(
                            version.substring(prefix.length())
                    );
                }
            }

            if (candidates.isEmpty()) {
                throw new IllegalArgumentException(
                        "Forge is not available for Minecraft "
                                + minecraftVersion
                                + "."
                );
            }

            candidates.sort(
                    ForgeInstaller::compareVersions
            );

            return candidates.get(candidates.size() - 1);

        } finally {
            Files.deleteIfExists(metadataFile);
        }
    }

    /**
     * Forge publishes Maven checksum sidecars. Verify the sidecar format before
     * trusting its SHA-1, then let DownloadUtil verify the artifact before publish.
     */
    private static void downloadVerifiedMavenArtifact(String artifactUrl, Path destination) throws Exception {
        Path checksumFile = Files.createTempFile("vanta-forge-checksum-", ".sha1");
        try {
            DownloadUtil.downloadFile(artifactUrl + ".sha1", checksumFile);
            if (!Files.isRegularFile(checksumFile) || Files.size(checksumFile) > 1024) {
                throw new IOException("Forge Maven checksum sidecar is missing or oversized.");
            }
            String sidecar = Files.readString(checksumFile, StandardCharsets.US_ASCII).trim();
            String[] fields = sidecar.split("\\s+", 2);
            if (fields.length == 0 || !fields[0].matches("(?i)[0-9a-f]{40}")) {
                throw new IOException("Forge Maven returned an invalid SHA-1 checksum sidecar.");
            }
            DownloadUtil.downloadFile(artifactUrl, destination, fields[0]);
        } finally {
            Files.deleteIfExists(checksumFile);
        }
    }

    private static int compareVersions(
            String left,
            String right
    ) {
        String[] a = left.split("[.-]");
        String[] b = right.split("[.-]");

        int length = Math.max(a.length, b.length);

        for (int i = 0; i < length; i++) {
            String av = i < a.length ? a[i] : "0";
            String bv = i < b.length ? b[i] : "0";

            try {
                int ai = Integer.parseInt(av);
                int bi = Integer.parseInt(bv);

                if (ai != bi) {
                    return Integer.compare(ai, bi);
                }
            } catch (NumberFormatException e) {
                int comparison =
                        av.compareToIgnoreCase(bv);

                if (comparison != 0) {
                    return comparison;
                }
            }
        }

        return 0;
    }

    public static void installForge(
            Instance instance,
            String forgeVersion
    ) throws Exception {

        if (instance == null) {
            throw new IllegalArgumentException("Instance cannot be null.");
        }

        if (forgeVersion == null || forgeVersion.isBlank()) {
            throw new IllegalArgumentException("Forge version cannot be empty.");
        }

        String coordinate =
                instance.getMinecraftVersion()
                        + "-"
                        + forgeVersion;

        String installerName =
                "forge-"
                        + coordinate
                        + "-installer.jar";

        String url =
                MAVEN_BASE
                        + coordinate
                        + "/"
                        + installerName;

        Path installer =
                Files.createTempFile(
                        "vanta-forge-",
                        "-installer.jar"
                );

        boolean createdProfile = false;

        try {
            downloadVerifiedMavenArtifact(url, installer);

            Path target =
                    instance.getDirectory();

            /*
             * Forge's official client installer expects a Minecraft
             * launcher profile in the target directory. Vanta uses
             * isolated instance directories instead of the vanilla
             * launcher's profile system, so provide a minimal temporary
             * profile for the installer and remove it afterwards.
             */
            Path launcherProfile =
                    target.resolve("launcher_profiles.json");

            if (!Files.exists(launcherProfile)) {
                Files.writeString(
                        launcherProfile,
                        "{}",
                        StandardCharsets.UTF_8
                );
                createdProfile = true;
            }

            Path java =
                    resolveJava();

            Process process =
                    new ProcessBuilder(
                            java.toString(),
                            "-jar",
                            installer.toString(),
                            "--installClient",
                            target.toString()
                    )
                            .directory(target.toFile())
                            .redirectErrorStream(true)
                            .start();
            dev.itsdropper.vanta.LauncherProcessLifecycle.registerChildProcess(process);

            String output =
                    new String(
                            process.getInputStream().readAllBytes(),
                            StandardCharsets.UTF_8
                    );

            int exitCode =
                    process.waitFor();

            if (exitCode != 0) {
                throw new IOException(
                        "Forge installer failed (exit "
                                + exitCode
                                + "): "
                                + tail(output)
                );
            }

            Path metadata =
                    findForgeVersionMetadata(target);

            if (metadata == null) {
                throw new IOException(
                        "Forge installed, but no Forge version metadata was found."
                );
            }

            JsonNode forgeMetadata =
                    new dev.itsdropper.vanta.json.ObjectMapper()
                            .readTree(metadata.toFile());

            /*
             * Forge's installer uses the target directory as a
             * temporary Minecraft launcher root. Vanta, however,
             * keeps shared libraries in Vanta's shared per-user library directory.
             *
             * Copy every library produced by Forge into Vanta's
             * shared library store while preserving its Maven path.
             * This is critical for Forge's universal JAR and its
             * transitive dependencies.
             */
            syncForgeLibraries(
                    target
            );

            /*
             * Forge's generated version JSON is an overlay: it can
             * inherit the vanilla version and therefore omit fields
             * such as assetIndex. Vanta stores one self-contained
             * version.json, so merge Forge's fields onto the vanilla
             * metadata instead of replacing the vanilla metadata.
             */
            JsonNode vanillaMetadata =
                    MinecraftVersionResolver.downloadMetadata(
                            instance.getMinecraftVersion()
                    );

            ObjectNode mergedMetadata =
                    vanillaMetadata.deepCopy();

            forgeMetadata.fields().forEachRemaining(entry -> {
                if (!"inherits".equals(entry.getKey())
                        && !"libraries".equals(entry.getKey())) {
                    mergedMetadata.set(
                            entry.getKey(),
                            entry.getValue().deepCopy()
                    );
                }
            });

            JsonNode forgeLibraries =
                    forgeMetadata.get("libraries");

            if (forgeLibraries != null && forgeLibraries.isArray()) {
                ArrayNode libraries =
                        mergedMetadata.withArray("libraries");
                forgeLibraries.forEach(library ->
                        libraries.add(library.deepCopy())
                );
            }

            MinecraftVersionResolver.saveMetadata(
                    instance,
                    mergedMetadata
            );
        } finally {
            Files.deleteIfExists(installer);

            if (createdProfile) {
                Files.deleteIfExists(
                        instance.getDirectory()
                                .resolve("launcher_profiles.json")
                );
            }
        }
    }

    private static void syncForgeLibraries(
            Path instanceDirectory
    ) throws IOException {

        Path sourceLibraries =
                instanceDirectory.resolve("libraries");

        if (!Files.isDirectory(sourceLibraries)) {
            throw new IOException(
                    "Forge installer completed without creating a libraries directory."
            );
        }

        Path sharedLibraries =
                dev.itsdropper.vanta.launcher.MinecraftLocator
                        .getLibrariesDirectory();

        try (var stream = Files.walk(sourceLibraries)) {

            stream
                    .filter(Files::isRegularFile)
                    .forEach(source -> {

                        try {
                            Path relative =
                                    sourceLibraries.relativize(source);

                            Path target =
                                    sharedLibraries
                                            .resolve(relative)
                                            .normalize();

                            if (!target.startsWith(
                                    sharedLibraries.normalize()
                            )) {
                                throw new IOException(
                                        "Unsafe Forge library path: "
                                                + relative
                                );
                            }

                            Files.createDirectories(
                                    target.getParent()
                            );

                            /*
                             * Forge generated libraries are authoritative
                             * for this installation. Replace stale files,
                             * but never leave a zero-byte library behind.
                             */
                            Files.copy(
                                    source,
                                    target,
                                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                            );

                            if (!Files.isRegularFile(target)
                                    || Files.size(target) == 0) {
                                throw new IOException(
                                        "Forge library copy produced an invalid file: "
                                                + target
                                );
                            }

                        } catch (IOException e) {
                            throw new ForgeLibrarySyncException(e);
                        }
                    });
        } catch (ForgeLibrarySyncException e) {
            throw e.getCause();
        }
    }

    private static final class ForgeLibrarySyncException
            extends RuntimeException {

        private final IOException cause;

        private ForgeLibrarySyncException(
                IOException cause
        ) {
            this.cause = cause;
        }

        @Override
        public synchronized IOException getCause() {
            return cause;
        }
    }

    private static Path findForgeVersionMetadata(
            Path instanceDirectory
    ) throws IOException {

        Path versions =
                instanceDirectory.resolve("versions");

        if (!Files.isDirectory(versions)) {
            return null;
        }

        try (var stream = Files.walk(versions, 3)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".json"))
                    .filter(path -> path.getParent() != null
                            && path.getParent().getFileName() != null
                            && path.getParent().getFileName().toString()
                            .toLowerCase()
                            .contains("forge"))
                    .max(Comparator.comparingLong(path -> {
                        try {
                            return Files.getLastModifiedTime(path).toMillis();
                        } catch (IOException e) {
                            return 0L;
                        }
                    }))
                    .orElse(null);
        }
    }

    private static Path resolveJava() {

        String configured =
                System.getProperty("java.home");

        String executable =
                Platform.javaExecutableName();

        Path java =
                Path.of(
                        configured,
                        "bin",
                        executable
                );

        if (Files.isRegularFile(java)) {
            return java;
        }

        return Path.of(executable);
    }

    private static String textValue(
            JsonNode node,
            String key
    ) {

        JsonNode value =
                node == null ? null : node.get(key);

        return value == null || value.isNull()
                ? null
                : value.asText();
    }

    private static String tail(String output) {

        if (output == null || output.isBlank()) {
            return "No installer output was provided.";
        }

        output = output.trim();

        return output.length() > 1200
                ? output.substring(output.length() - 1200)
                : output;
    }
}
