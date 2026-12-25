package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.json.ObjectMapper;
import dev.itsdropper.vanta.launcher.instance.InstalledModManager;
import dev.itsdropper.vanta.launcher.instance.InstalledModRecord;
import dev.itsdropper.vanta.launcher.instance.WaitingMods;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthClient;
import dev.itsdropper.vanta.launcher.modrinth.ModrinthVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ModsFollowVersionTest {
    @TempDir
    Path directory;

    private Instance instance(String minecraft) {
        return new Instance("follow", "Follow", minecraft, "fabric", "0.16.0", directory);
    }

    private static ModrinthVersion version(String id, String minecraft) throws IOException {
        return new ObjectMapper().readValue("""
                {"id":"%s","project_id":"project","version_number":"1.0","version_type":"release",
                 "game_versions":["%s"],"loaders":["fabric"],"files":[],"dependencies":[]}
                """.formatted(id, minecraft), ModrinthVersion.class);
    }

    private static ModrinthService service(List<ModrinthVersion> published, Map<String, ModrinthVersion> known) {
        ModrinthClient client = new ModrinthClient() {
            @Override
            public List<ModrinthVersion> getVersions(String project) {
                return published;
            }

            @Override
            public Map<String, ModrinthVersion> getVersionsByHashes(List<String> hashes) {
                return known;
            }
        };
        return new ModrinthService(client, (url, destination, sha1) -> {
            throw new IOException("Nothing should be downloaded.");
        });
    }

    private Path jar(String name) throws IOException {
        Path mods = Files.createDirectories(directory.resolve("mods"));
        return Files.writeString(mods.resolve(name), "abc");
    }

    @Test
    void waitsWithoutABuildAndComesBackWhenItFits() throws Exception {
        Path jar = jar("example.jar");
        InstalledModManager.save(instance("1.21.1"), List.of(
                new InstalledModRecord("project", "old", "example", "1.0", "example.jar")));
        ModrinthService service = service(List.of(version("old", "1.21.1")), Map.of());

        var moved = service.reconcileManagedModsForCurrentVersion(instance("26.1"), null);
        assertEquals(1, moved.disabled());
        assertFalse(Files.exists(jar));
        assertTrue(WaitingMods.load(instance("26.1")).contains("project"));

        var back = service.reconcileManagedModsForCurrentVersion(instance("1.21.1"), null);
        assertEquals(1, back.updated());
        assertTrue(Files.exists(jar));
        assertTrue(WaitingMods.load(instance("1.21.1")).isEmpty());
    }

    @Test
    void modsTheUserDisabledStayDisabled() throws Exception {
        jar("example.jar.DISABLED");
        InstalledModManager.save(instance("1.21.1"), List.of(
                new InstalledModRecord("project", "old", "example", "1.0", "example.jar.DISABLED")));

        service(List.of(version("old", "1.21.1")), Map.of())
                .reconcileManagedModsForCurrentVersion(instance("1.21.1"), null);

        assertFalse(Files.exists(directory.resolve("mods/example.jar")));
    }

    @Test
    void identifiesAHandAddedJarByItsHashAndPreviewsIt() throws Exception {
        jar("dragged-in.jar");
        // SHA-1 of "abc".
        ModrinthService service = service(List.of(version("old", "1.21.1")),
                Map.of("a9993e364706816aba3e25717850c26c9cd0d89d", version("old", "1.21.1")));

        var preview = service.previewVersionChange(instance("1.21.1"), "26.1");

        assertEquals(1, preview.waiting().size());
        assertTrue(preview.unknown().isEmpty());
        assertEquals("project", InstalledModManager.load(instance("1.21.1")).get(0).getProjectId());
    }
}
