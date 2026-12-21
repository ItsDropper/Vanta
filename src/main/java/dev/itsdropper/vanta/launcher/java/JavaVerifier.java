
package dev.itsdropper.vanta.launcher.java;

import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.TimeUnit;

public class JavaVerifier {
    // Successful probes remain valid while the executable's identity is unchanged.
    private static final java.util.concurrent.ConcurrentMap<String, Boolean> PROBE_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static String probeKey(Path executablePath, int expectedVersion, String probe) throws java.io.IOException {
        Path executable = executablePath.toAbsolutePath().normalize();
        if (!java.nio.file.Files.isRegularFile(executable, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                || java.nio.file.Files.isSymbolicLink(executable)) {
            throw new java.io.IOException("Java executable is missing or unsafe: " + executable);
        }
        return executable + "|" + java.nio.file.Files.size(executable) + "|"
                + java.nio.file.Files.getLastModifiedTime(executable).toMillis()
                + "|" + expectedVersion + "|" + probe;
    }

    // =============================================================
    // VERIFY
    // =============================================================

    public static void verify(
            Path java,
            int expectedVersion
    ) throws Exception {

        String cacheKey = probeKey(java, expectedVersion, "version");
        if (Boolean.TRUE.equals(PROBE_CACHE.get(cacheKey))) {
            return;
        }

        Process process =
                new ProcessBuilder(
                        java.toString(),
                        "-version"
                )
                        .redirectErrorStream(true)
                        .start();
            dev.itsdropper.vanta.LauncherProcessLifecycle.registerChildProcess(process);

        String output =
                new String(
                        process.getInputStream()
                                .readAllBytes()
                );

        int exitCode =
                process.waitFor();

        if (exitCode != 0) {

            throw new IllegalStateException(
                    "Java failed verification:\n"
                            + output
            );
        }

        int actualVersion =
                parseVersion(output);

        if (actualVersion != expectedVersion) {

            throw new IllegalStateException(
                    "Java version mismatch.\n"
                            + "Expected: Java "
                            + expectedVersion
                            + "\n"
                            + "Found: Java "
                            + actualVersion
                            + "\n\n"
                            + output.trim()
            );
        }

        PROBE_CACHE.put(cacheKey, true);
        System.out.println(
                "Java verification successful: Java "
                        + actualVersion
                        + "\n"
                        + output.trim()
        );
    }


    /**
     * Checks whether this exact runtime accepts the Z Garbage Collector.
     * A major-version check alone is insufficient: custom Java installations
     * may use a VM or build that does not provide ZGC.
     */
    public static boolean supportsZgc(Path java) {
        if (java == null) return false;
        String cacheKey;
        try {
            cacheKey = probeKey(java, -1, "zgc");
        } catch (Exception unavailable) {
            return false;
        }
        Boolean cached = PROBE_CACHE.get(cacheKey);
        if (cached != null) return cached;
        Process process = null;
        try {
            process = new ProcessBuilder(
                    java.toAbsolutePath().normalize().toString(),
                    "-XX:+UseZGC",
                    "-version"
            ).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
            dev.itsdropper.vanta.LauncherProcessLifecycle.registerChildProcess(process);
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
                return false;
            }
            boolean supported = process.exitValue() == 0;
            PROBE_CACHE.put(cacheKey, supported);
            return supported;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            if (process != null) process.destroyForcibly();
            return false;
        } catch (Exception unavailable) {
            if (process != null) process.destroyForcibly();
            return false;
        }
    }

    // =============================================================
    // PARSE VERSION
    // =============================================================

    public static int parseVersion(
            String output
    ) {

        Matcher matcher =
                Pattern
                        .compile(
                                "version \"(?:1\\.)?(\\d+)"
                        )
                        .matcher(output);

        if (!matcher.find()) {

            throw new IllegalStateException(
                    "Could not determine Java version from:\n"
                            + output
            );
        }

        return Integer.parseInt(
                matcher.group(1)
        );
    }
}

