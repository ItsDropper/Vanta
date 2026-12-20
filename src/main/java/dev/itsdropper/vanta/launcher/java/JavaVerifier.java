
package dev.itsdropper.vanta.launcher.java;

import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.TimeUnit;

public class JavaVerifier {

    // =============================================================
    // VERIFY
    // =============================================================

    public static void verify(
            Path java,
            int expectedVersion
    ) throws Exception {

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
        if (java == null || !java.toAbsolutePath().normalize().toFile().isFile()) {
            return false;
        }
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
                process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS);
                return false;
            }
            return process.exitValue() == 0;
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

