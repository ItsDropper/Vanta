package dev.itsdropper.vanta.launcher.java;

import dev.itsdropper.vanta.launcher.MinecraftLocator;
import dev.itsdropper.vanta.launcher.Platform;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class JavaLocator {

    /**
     * Returns Vanta's dedicated Temurin HotSpot runtime after verifying that
     * the executable accepts the ZGC flag. This path is intentionally separate
     * from the user's configured Java and the ordinary managed runtime.
     */
    public static String getZgcCompatibleJava(int requiredVersion) throws Exception {
        if (requiredVersion < 15) {
            throw new IllegalArgumentException("ZGC requires Java 15 or newer.");
        }
        Path java = JavaInstaller.installZgcCompatible(requiredVersion);
        JavaVerifier.verify(java, requiredVersion);
        if (!JavaVerifier.supportsZgc(java)) {
            throw new IllegalStateException(
                    "Vanta installed Java " + requiredVersion
                            + ", but that runtime does not accept ZGC."
            );
        }
        return java.toString();
    }

    // =============================================================
    // GET JAVA
    // =============================================================

    public static String getJava(
            int requiredVersion
    ) throws Exception {

        if (requiredVersion <= 0) {
            throw new IllegalArgumentException(
                    "Invalid Java version: "
                            + requiredVersion
            );
        }

        /*
         * Minecraft 26.1+ requires Java 25.
         *
         * Always use Vanta's managed Java 25 instead of whatever
         * Java 25 happens to be installed on the machine.
         */
        // Java 25 is pinned to Vanta's managed runtime rather than whichever installation appears first on PATH.
        if (requiredVersion == 25) {

            Path managed =
                    getManagedJava(requiredVersion);

            if (managed == null) {

                System.out.println(
                        "Vanta Java 25 not found. "
                                + "Installing managed Java 25..."
                );

                managed =
                        JavaInstaller.install(
                                requiredVersion
                        );
            }

            JavaVerifier.verify(
                    managed,
                    requiredVersion
            );

            System.out.println(
                    "Using Vanta-managed Java 25: "
                            + managed
            );

            return managed.toString();
        }

        /*
         * For older Java versions, reuse the Java currently running Vanta
         * only when it is suitable for launching Minecraft. jpackage builds
         * commonly use a trimmed private runtime; that runtime may omit
         * jdk.httpserver, which Vanta enables for Minecraft/Essential. Passing
         * --add-modules=jdk.httpserver to such a runtime makes the child JVM
         * exit immediately with code 1.
         */
        int currentVersion =
                getCurrentJavaVersion();

        // Matching the feature version alone is not enough for trimmed jpackage runtimes.
        if (currentVersion == requiredVersion
                && hasSystemModule("jdk.httpserver")) {

            Path java =
                    Path.of(
                                    System.getProperty(
                                            "java.home"
                                    )
                            )
                            .resolve("bin")
                            .resolve(Platform.javaExecutableName());

            if (Files.isRegularFile(java)) {

                JavaVerifier.verify(
                        java,
                        requiredVersion
                );

                return java.toString();
            }

        }

        /*
         * Then check Vanta's own managed runtime.
         */
        // Prefer a runtime Vanta installed itself before searching unrelated system locations.
        Path managed =
                getManagedJava(
                        requiredVersion
                );

        if (managed != null) {

            System.out.println(
                    "Found Vanta Java "
                            + requiredVersion
                            + ": "
                            + managed
            );

            JavaVerifier.verify(
                    managed,
                    requiredVersion
            );

            return managed.toString();
        }

        /*
         * Then check Java installations already present on the
         * machine.
         */
        Path installed =
                findInstalledJava(
                        requiredVersion
                );

        if (installed != null) {

            System.out.println(
                    "Found installed Java "
                            + requiredVersion
                            + ": "
                            + installed
            );

            JavaVerifier.verify(
                    installed,
                    requiredVersion
            );

            return installed.toString();
        }

        /*
         * Nothing exists, so install it.
         */
        System.out.println(
                "Java "
                        + requiredVersion
                        + " not found."
        );

        Path installedJava =
                JavaInstaller.install(
                        requiredVersion
                );

        JavaVerifier.verify(
                installedJava,
                requiredVersion
        );

        return installedJava.toString();
    }

    // =============================================================
    // CURRENT JAVA
    // =============================================================

    private static int getCurrentJavaVersion() {

        return Runtime.version()
                .feature();
    }

    private static boolean hasSystemModule(String moduleName) {
        try {
            return java.lang.module.ModuleFinder.ofSystem()
                    .find(moduleName)
                    .isPresent();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    // =============================================================
    // MANAGED JAVA
    // =============================================================

    private static Path getManagedJava(
            int requiredVersion
    ) {

        Path javaDirectory =
                MinecraftLocator
                        .getVantaDirectory()
                        .resolve("java")
                        .resolve(
                                String.valueOf(
                                        requiredVersion
                                )
                        );

        if (!Files.isDirectory(javaDirectory)) {
            return null;
        }

        Path java =
                findJavaExecutable(
                        javaDirectory
                );

        if (java == null) {
            return null;
        }

        return java;
    }

    // =============================================================
    // FIND INSTALLED JAVA
    // =============================================================

    private static Path findInstalledJava(
            int requiredVersion
    ) {

        String programFiles = System.getenv("ProgramFiles");
        String javaHome = System.getenv("JAVA_HOME");
        String home = System.getProperty("user.home", "");

        Path[] locations = {
                javaHome != null && !javaHome.isBlank() ? Path.of(javaHome) : null,
                programFiles != null ? Path.of(programFiles, "Java") : null,
                programFiles != null ? Path.of(programFiles, "Eclipse Adoptium") : null,
                home.isBlank() ? null : Path.of(home, ".jdks"),
                home.isBlank() ? null : Path.of(home, ".sdkman", "candidates", "java"),
                home.isBlank() ? null : Path.of(home, "Library", "Java", "JavaVirtualMachines"),
                Path.of("/usr/lib/jvm"),
                Path.of("/usr/java"),
                Path.of("/opt/java"),
                Path.of("/opt/homebrew/opt/openjdk"),
                Path.of("/opt/homebrew/opt/openjdk@21"),
                Path.of("/usr/local/opt/openjdk"),
                Path.of("/Library/Java/JavaVirtualMachines")
        };

        // Check common vendor and package-manager locations before falling back to PATH.
        for (Path location : locations) {

            if (location == null
                    || !Files.isDirectory(location)) {
                continue;
            }

            Path found =
                    searchDirectory(
                            location,
                            requiredVersion
                    );

            if (found != null) {
                return found;
            }
        }

        String pathValue = System.getenv("PATH");
        if (pathValue != null && !pathValue.isBlank()) {
            for (String entry : pathValue.split(java.util.regex.Pattern.quote(
                    java.io.File.pathSeparator))) {
                if (entry.isBlank()) continue;
                Path candidate = Path.of(entry).resolve(Platform.javaExecutableName());
                if (Files.isRegularFile(candidate)
                        && isCorrectJavaVersion(candidate, requiredVersion)) {
                    return candidate.toAbsolutePath().normalize();
                }
            }
        }

        return null;
    }

    // =============================================================
    // SEARCH
    // =============================================================

    private static Path searchDirectory(
            Path directory,
            int requiredVersion
    ) {

        try {

            try (var stream =
                         Files.walk(
                                 directory,
                                 3
                         )) {

                // Keep the search shallow; this is a locator, not a recursive scan of the whole drive.
                return stream
                        .filter(Files::isDirectory)
                        .map(path ->
                                path.resolve("bin")
                                        .resolve(Platform.javaExecutableName())
                        )
                        .filter(Files::isRegularFile)
                        .filter(path ->
                                isCorrectJavaVersion(
                                        path,
                                        requiredVersion
                                )
                        )
                        .findFirst()
                        .orElse(null);
            }

        } catch (IOException ignored) {

            return null;
        }
    }

    // =============================================================
    // VERSION CHECK
    // =============================================================

    private static boolean isCorrectJavaVersion(
            Path java,
            int requiredVersion
    ) {

        try {

            // JAVA_HOME and directory names are hints only; verify the executable before accepting it.
            JavaVerifier.verify(
                    java,
                    requiredVersion
            );

            return true;

        } catch (Exception ignored) {

            return false;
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
                                 7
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
}

