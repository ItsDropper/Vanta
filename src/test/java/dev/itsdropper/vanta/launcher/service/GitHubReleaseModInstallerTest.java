package dev.itsdropper.vanta.launcher.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GitHubReleaseModInstallerTest {

    @Test
    void comparesReleaseVersionsNumerically() {
        assertTrue(GitHubReleaseModInstaller.isNewer("v4.0.0", "3.0.0"));
        assertTrue(GitHubReleaseModInstaller.isNewer("v4.10.0", "4.9.0"));
        assertFalse(GitHubReleaseModInstaller.isNewer("v4.0.0", "4.0.0"));
        assertFalse(GitHubReleaseModInstaller.isNewer("v3.9.9", "4.0.0"));
        assertFalse(GitHubReleaseModInstaller.isNewer("nightly", "4.0.0"));
    }

    @Test
    void replacingTheClientKeepsEverythingElse(@TempDir Path mods) throws IOException {
        for (String name : List.of(
                "dropperutils-3.0.0-1.21.11-linux-x86_64.jar",
                "vanta-client-3.5.0-1.21.11-linux-x86_64.jar",
                "dropperutils-4.0.0-1.21.11-linux-x86_64.jar",
                "dropperutils-2.0.0-1.21.11-linux-x86_64.jar.disabled",
                "sodium-fabric-0.8.12.jar")) {
            Files.createFile(mods.resolve(name));
        }

        GitHubReleaseModInstaller.removeOtherClientJars(mods, mods.resolve("dropperutils-4.0.0-1.21.11-linux-x86_64.jar"));

        try (var files = Files.list(mods)) {
            assertEquals(List.of(
                            "dropperutils-2.0.0-1.21.11-linux-x86_64.jar.disabled",
                            "dropperutils-4.0.0-1.21.11-linux-x86_64.jar",
                            "sodium-fabric-0.8.12.jar"),
                    files.map(file -> file.getFileName().toString()).sorted().toList());
        }
    }
}
