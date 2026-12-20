package dev.itsdropper.vanta.launcher;

import dev.itsdropper.vanta.json.JsonNode;
import dev.itsdropper.vanta.json.ObjectMapper;
import dev.itsdropper.vanta.json.VantaJson;

import dev.itsdropper.vanta.launcher.instance.InstanceManager;
import dev.itsdropper.vanta.launcher.instance.MinecraftSecurityMitigationService;
import dev.itsdropper.vanta.launcher.instance.MinecraftSecurityUpdateService;
import dev.itsdropper.vanta.launcher.instance.NilLoaderInstaller;
import dev.itsdropper.vanta.launcher.instance.SteinInstaller;
import dev.itsdropper.vanta.launcher.instance.VantaLoaderInstaller;
import dev.itsdropper.vanta.launcher.loader.LoaderStackManager;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.model.InstanceSettings;
import dev.itsdropper.vanta.launcher.model.VersionManifest;
import dev.itsdropper.vanta.launcher.service.ServerTarget;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class LaunchDataBuilder {

    public static LaunchData build(
            Instance instance
    ) {
        return build(instance, null);
    }

    public static LaunchData build(
            Instance instance,
            ServerTarget server
    ) {

        if (instance == null) {
            throw new IllegalArgumentException(
                    "Instance cannot be null."
            );
        }

        // =========================================================
        // INSTANCE
        // =========================================================

        Path instanceDirectory =
                instance.getDirectory();

        // A saved stack is validated before reading the already-merged
        // version metadata. ClasspathBuilder and MinecraftLauncher then
        // consume that merged metadata through the normal launch path.
        LoaderStackManager.validateForLaunch(instance);

        // =========================================================
        // VERSION MANIFEST
        // =========================================================

        VersionManifest manifest =
                VersionReader.readVersion(
                        instanceDirectory
                );

        if (manifest == null) {

            throw new IllegalStateException(
                    "Version metadata not found for instance: "
                            + instance.getName()
            );
        }

        // =========================================================
        // SETTINGS
        // =========================================================

        InstanceSettings settings;

        try {

            settings =
                    InstanceManager.loadSettings(
                            instance
                    );

        } catch (Exception e) {

            throw new IllegalStateException(
                    "Failed to load settings for instance: "
                            + instance.getName(),
                    e
            );
        }

        // =========================================================
        // CLASSPATH
        // =========================================================

        List<Path> classpath =
                ClasspathBuilder.build(
                        instance
                );

        List<Path> nativeJars =
                ClasspathBuilder.buildNativeJars(
                        instance
                );

        // =========================================================
        // GAME JAR
        // =========================================================

        Path gameJar =
                instanceDirectory
                        .resolve("minecraft")
                        .resolve("client.jar");

        // =========================================================
        // BUILD
        // =========================================================

        LaunchData data =
                new LaunchData();

        // ---------------------------------------------------------
        // MINECRAFT
        // ---------------------------------------------------------

        data.minecraftDirectory =
                instanceDirectory;

        data.gameJar =
                gameJar;

        data.nativesDirectory =
                instanceDirectory
                        .resolve("natives");

        data.mainClass =
                manifest.mainClass;

        data.version =
                instance.getMinecraftVersion();

        if (MinecraftSecurityUpdateService.isMitigationRequired(instance)) {
            try {
                data.securityAgent = MinecraftSecurityMitigationService.ensureAgent();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(
                        "Interrupted while preparing Minecraft's security mitigation.", interrupted);
            } catch (IOException failure) {
                throw new IllegalStateException(
                        "Could not prepare Minecraft's verified security mitigation.", failure);
            }
        }

        data.versionType = manifest.type;
        data.minecraftArguments = manifest.minecraftArguments;

        data.loader =
                instance.getLoader();

        data.loaderVersion =
                instance.getLoaderVersion();

        if ("NeoForge".equalsIgnoreCase(instance.getLoader())) {
            if (data.loaderVersion == null || data.loaderVersion.isBlank()) {
                throw new IllegalStateException("NeoForge instance has no NeoForge version.");
            }
            Path versionJson = instanceDirectory.resolve("minecraft").resolve("version.json");
            try {
                JsonNode metadata = VantaJson.mapper().readTree(versionJson.toFile());
                JsonNode gameArguments = metadata.path("arguments").path("game");
                data.neoForgeFmlVersion = argumentValue(gameArguments, "--fml.fmlVersion");
                data.neoFormVersion = argumentValue(gameArguments, "--fml.neoFormVersion");
                data.neoForgeJvmArguments = stringArguments(metadata.path("arguments").path("jvm"));
                if (data.neoForgeJvmArguments.isEmpty()) {
                    throw new IllegalStateException(
                            "NeoForge launch metadata is missing its required JVM arguments. Repair this instance before launching.");
                }
                Path librariesDirectory = MinecraftLocator.getLibrariesDirectoryPath()
                        .toAbsolutePath().normalize();
                data.neoForgeJvmArguments = data.neoForgeJvmArguments.stream()
                        .map(argument -> argument.replace("${library_directory}", librariesDirectory.toString())
                                .replace("${classpath_separator}", java.io.File.pathSeparator))
                        .toList();
            } catch (java.io.IOException e) {
                throw new IllegalStateException("Could not read NeoForge launch metadata.", e);
            }
            // NeoForge 26.1+ removed the separate FML version from its
            // VersionInfo contract. Older 1.x releases still require it.
            if (requiresNeoForgeFmlVersion(data.version)
                    && (data.neoForgeFmlVersion == null || data.neoForgeFmlVersion.isBlank())) {
                throw new IllegalStateException(
                        "NeoForge launch metadata is missing its FML version. Repair this instance before launching.");
            }
            if (data.neoFormVersion == null || data.neoFormVersion.isBlank()) {
                throw new IllegalStateException(
                        "NeoForge launch metadata is missing its NeoForm version. Repair this instance before launching.");
            }
        }

        if ("NilLoader".equalsIgnoreCase(instance.getLoader())) {
            Path agent = NilLoaderInstaller.agentPath(instance);
            if (!NilLoaderInstaller.hasAgentEntrypoint(agent)) {
                throw new IllegalStateException(
                        "NilLoader agent is missing or invalid. Repair this instance before launching.");
            }
            data.javaAgent = agent;
        }

        if ("VantaLoader".equalsIgnoreCase(instance.getLoader())) {
            data.minecraftMappings = instanceDirectory.resolve("minecraft").resolve("client_mappings.txt");
            if (!java.nio.file.Files.isRegularFile(data.minecraftMappings)) {
                throw new IllegalStateException("Official Minecraft client mappings are missing. Repair this VantaLoader instance before launching.");
            }
            Path agent = VantaLoaderInstaller.agentPath(instance);
            if (!VantaLoaderInstaller.isValidAgentJar(agent)) {
                throw new IllegalStateException(
                        "VantaLoader agent is missing or invalid. Repair this instance before launching.");
            }
            data.javaAgent = agent;
        }

        // ---------------------------------------------------------
        // ASSETS
        // ---------------------------------------------------------

        if (manifest.assetIndex != null
                && manifest.assetIndex.id != null
                && !manifest.assetIndex.id.isBlank()) {
            data.assetIndex = manifest.assetIndex.id;
        }

        // ---------------------------------------------------------
        // CLASSPATH
        // ---------------------------------------------------------

        data.classpath =
                classpath;

        data.nativeJars =
                nativeJars;

        // ---------------------------------------------------------
        // JAVA VERSION
        // ---------------------------------------------------------

        data.javaVersion =
                resolveJavaVersion(
                        manifest,
                        data.version
                );

        // =========================================================
        // SETTINGS
        // =========================================================

        data.ramMb =
                clampRamToSystem(settings.getRamMb(), physicalMemoryMb());

        data.javaArguments =
                settings.getJavaArguments();

        data.gameArguments =
                settings.getGameArguments();

        data.width =
                settings.getWidth();

        data.height =
                settings.getHeight();

        data.fullscreen =
                settings.isFullscreen();

        data.javaPath =
                settings.getJavaPath();

        if ("Stein".equalsIgnoreCase(instance.getLoader())) {
            if (!SteinInstaller.supportsMinecraftVersion(instance.getMinecraftVersion())) {
                throw new IllegalStateException("Stein instances support Minecraft 1.8.9 only.");
            }
            data.javaVersion = 25;
            data.javaPath = SteinInstaller.javaExecutable(instance).toString();
        }

        if (server != null) {
            data.serverHost = server.host();
            data.serverPort = server.port();
        }

        return data;
    }

    /**
     * Keeps the requested heap from starving the operating system: at least 2 GB (or a quarter of the
     * machine, whichever is larger) stays free. A 4 GB default on a 4 GB laptop otherwise swaps or fails to
     * reserve the heap, which looks like a broken launcher.
     */
    static int clampRamToSystem(int requestedMb, long physicalMb) {
        if (physicalMb <= 0) return requestedMb;
        long reserve = Math.max(2048L, physicalMb / 4L);
        int cap = (int) Math.max(1024L, physicalMb - reserve);
        if (requestedMb > cap) {
            System.out.println("[Vanta Launch] Lowering memory from " + requestedMb + " MB to " + cap
                    + " MB so this computer keeps enough free for the system.");
            return cap;
        }
        return requestedMb;
    }

    private static long physicalMemoryMb() {
        try {
            var os = java.lang.management.ManagementFactory.getOperatingSystemMXBean();
            if (os instanceof com.sun.management.OperatingSystemMXBean sun) {
                return sun.getTotalMemorySize() / (1024L * 1024L);
            }
        } catch (Throwable ignored) {
            // Unknown total memory: use the configured value unchanged.
        }
        return 0L;
    }

    private static List<String> stringArguments(JsonNode arguments) {
        List<String> result = new ArrayList<>();
        if (arguments == null || !arguments.isArray()) {
            return result;
        }
        for (JsonNode argument : arguments) {
            if (argument != null && argument.isTextual()) {
                result.add(argument.asText());
            }
        }
        return result;
    }

    private static String argumentValue(JsonNode arguments, String key) {
        if (arguments == null || arguments.isMissingNode() || arguments.isNull()) {
            return null;
        }
        if (arguments.isObject()) {
            JsonNode direct = arguments.get(key);
            if (direct != null && direct.isValueNode() && !direct.asText().isBlank()) {
                return direct.asText();
            }
            var fields = arguments.fields();
            while (fields.hasNext()) {
                String value = argumentValue(fields.next().getValue(), key);
                if (value != null && !value.isBlank()) return value;
            }
            return null;
        }
        if (!arguments.isArray()) return null;
        for (int i = 0; i < arguments.size(); i++) {
            JsonNode current = arguments.get(i);
            if (current != null && current.isTextual()) {
                String token = current.asText();
                if (key.equals(token) && i + 1 < arguments.size()) {
                    JsonNode next = arguments.get(i + 1);
                    if (next != null && next.isTextual() && !next.asText().isBlank()) {
                        return next.asText();
                    }
                }
                String assignmentPrefix = key + "=";
                if (token.startsWith(assignmentPrefix)) {
                    String value = token.substring(assignmentPrefix.length()).trim();
                    if (!value.isBlank()) {
                        return value;
                    }
                }
            }
            String nested = argumentValue(current, key);
            if (nested != null && !nested.isBlank()) return nested;
        }
        return null;
    }

    private static boolean requiresNeoForgeFmlVersion(String minecraftVersion) {
        if (minecraftVersion == null || minecraftVersion.isBlank()) return true;
        String firstComponent = minecraftVersion.split("\\.", 2)[0];
        try {
            return Integer.parseInt(firstComponent) < 26;
        } catch (NumberFormatException ignored) {
            // Unknown version schemes retain the conservative legacy contract.
            return true;
        }
    }

    // =============================================================
    // JAVA VERSION
    // =============================================================

    private static int resolveJavaVersion(
            VersionManifest manifest,
            String minecraftVersion
    ) {

        /*
         * Modern Minecraft metadata explicitly tells us which
         * Java version is required. Always prefer that value.
         */
        if (manifest.javaVersion != null
                && manifest.javaVersion.majorVersion > 0) {

            return manifest.javaVersion.majorVersion;
        }

        /*
         * Older Minecraft metadata does not contain javaVersion.
         *
         * Fall back based on the Minecraft version instead of
         * blindly using Java 21.
         */

        if (minecraftVersion == null
                || minecraftVersion.isBlank()) {

            return 8;
        }

        String version =
                minecraftVersion.trim();

        /*
         * Snapshot / Alpha / Beta / Classic and other very old
         * versions are safest on Java 8.
         */
        if (version.startsWith("a")
                || version.startsWith("b")
                || version.startsWith("c")
                || version.startsWith("rd-")
                || version.startsWith("inf-")) {

            return 8;
        }

        /*
         * Versions before 1.17 use Java 8.
         */
        if (version.startsWith("1.")) {

            String[] parts =
                    version.substring(2).split("\\.");

            try {

                int minor =
                        Integer.parseInt(parts[0]);

                if (minor <= 16) {
                    return 8;
                }

                if (minor == 17) {
                    return 16;
                }

                /*
                 * 1.18+ normally uses Java 17 unless its metadata
                 * explicitly specifies something else.
                 */
                if (minor >= 18) {
                    return 17;
                }

            } catch (NumberFormatException ignored) {
                // Fall through to the safe legacy default.
            }
        }

        /*
         * Unknown metadata without a Java requirement.
         *
         * Java 8 is preferable to assuming a modern runtime for
         * an unknown legacy version.
         */
        return 8;
    }
}

