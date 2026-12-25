package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.json.ObjectMapper;
import dev.itsdropper.vanta.launcher.modrinth.*;
import dev.itsdropper.vanta.launcher.model.Instance;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;

import static org.junit.jupiter.api.Assertions.*;

class ModrinthResolverReliabilityTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path directory;

    private final Map<String, List<ModrinthVersion>> published = new HashMap<>();
    private final Map<String, byte[]> jars = new HashMap<>();
    private final Map<String, Integer> downloads = new HashMap<>();

    private Instance instance(String minecraft, String loader) {
        return new Instance("reliability", "Reliability", minecraft, loader, "0.16.0", directory);
    }

    private ModrinthVersion publish(String project, String id, String game, String loader, String dependencies)
            throws IOException {
        ModrinthVersion version = JSON.readValue("""
                {"id":"%s","project_id":"%s","version_number":"%s","version_type":"release",
                 "game_versions":["%s"],"loaders":["%s"],"dependencies":%s,
                 "files":[{"url":"https://downloads.invalid/%s","filename":"%s.jar","primary":true,"size":1}]}
                """.formatted(id, project, id, game, loader, dependencies, id, id), ModrinthVersion.class);
        published.computeIfAbsent(project, key -> new ArrayList<>()).add(version);
        return version;
    }

    /** A Fabric JAR, optionally with one library nested inside it. */
    private static byte[] jar(String modId, String depends, String bundledId) throws IOException {
        var bytes = new java.io.ByteArrayOutputStream();
        try (var out = new JarOutputStream(bytes)) {
            String nested = bundledId == null ? "" : ",\"jars\":[{\"file\":\"META-INF/jars/lib.jar\"}]";
            out.putNextEntry(new ZipEntry("fabric.mod.json"));
            out.write(("{\"schemaVersion\":1,\"id\":\"" + modId + "\",\"version\":\"1.0.0\",\"depends\":"
                    + depends + nested + "}").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if (bundledId != null) {
                out.putNextEntry(new ZipEntry("META-INF/jars/lib.jar"));
                out.write(jar(bundledId, "{}", null));
            }
        }
        return bytes.toByteArray();
    }

    private ModrinthDependencyResolver resolver() {
        ModrinthClient client = new ModrinthClient() {
            @Override
            public List<ModrinthVersion> getVersions(String project) {
                return published.getOrDefault(project, List.of());
            }

            @Override
            public ModrinthVersion getVersion(String id) {
                return published.values().stream().flatMap(List::stream)
                        .filter(version -> version.getId().equals(id)).findFirst().orElse(null);
            }

            @Override
            public ModrinthProject getProject(String idOrSlug) throws IOException {
                if (!published.containsKey(idOrSlug)) throw new IOException("HTTP 404");
                return JSON.readValue("{\"project_id\":\"" + idOrSlug + "\"}", ModrinthProject.class);
            }

            @Override
            public ModrinthSearchResult search(String query, ModrinthContentType type,
                                               String loader, String minecraft) throws IOException {
                return JSON.readValue("{\"hits\":[]}", ModrinthSearchResult.class);
            }
        };
        return new ModrinthDependencyResolver(client, new InstalledModScanner(), (url, target, sha1) -> {
            String id = url.substring(url.lastIndexOf('/') + 1);
            downloads.merge(id, 1, Integer::sum);
            Files.write(target, jars.getOrDefault(id, new byte[0]));
        });
    }

    private static List<String> ids(List<ModrinthService.ResolvedMod> graph) {
        return graph.stream().map(mod -> mod.version().getId()).toList();
    }

    private List<ModrinthService.ResolvedMod> resolve(Instance instance, String project) throws Exception {
        return resolver().resolveInstall(instance, project, null, Map.of(), Map.of());
    }

    @Test
    void aPatchReleaseModIsNotAcceptedOnTheBaseRelease() throws Exception {
        publish("app", "app-1.21.4", "1.21.4", "fabric", "[]");

        assertThrows(IOException.class, () -> resolve(instance("1.21", "fabric"), "app"));
    }

    @Test
    void yearBasedHotfixesShareTheirDrop() {
        assertTrue(ModCompatibility.supportsGame(List.of("26.1.2"), "26.1"));
        assertFalse(ModCompatibility.supportsGame(List.of("26.10"), "26.1"));
        assertFalse(ModCompatibility.supportsGame(List.of("1.21.4"), "1.21"));
    }

    @Test
    void quiltInstancesCanUseFabricReleases() throws Exception {
        publish("app", "app-v1", "1.21.1", "fabric", "[]");

        assertEquals(List.of("app-v1"), ids(resolve(instance("1.21.1", "quilt"), "app")));
    }

    @Test
    void followsADependencyThatNamesOnlyAFile() throws Exception {
        publish("app", "app-v1", "1.21.1", "fabric",
                "[{\"version_id\":\"lib-v1\",\"dependency_type\":\"required\"}]");
        publish("lib", "lib-v1", "1.21.1", "fabric", "[]");

        assertEquals(List.of("app-v1", "lib-v1"), ids(resolve(instance("1.21.1", "fabric"), "app")));
    }

    @Test
    void installsAnUndeclaredDependencyButNotABundledOne() throws Exception {
        publish("app", "app-v1", "1.21.1", "fabric", "[]");
        publish("outside", "outside-v1", "1.21.1", "fabric", "[]");
        jars.put("app-v1", jar("app", "{\"inside\":\"*\",\"outside\":\">=1.0.0\"}", "inside"));
        jars.put("outside-v1", jar("outside", "{}", null));

        assertEquals(List.of("app-v1", "outside-v1"), ids(resolve(instance("1.21.1", "fabric"), "app")));
        assertEquals(1, downloads.get("outside-v1"), "Each JAR is downloaded once.");
    }

    @Test
    void neverAddsASecondCopyOfAHandAddedMod() throws Exception {
        publish("app", "app-v1", "1.21.1", "fabric",
                "[{\"project_id\":\"lib\",\"dependency_type\":\"required\"}]");
        publish("lib", "lib-v1", "1.21.1", "fabric", "[]");
        jars.put("lib-v1", jar("lib", "{}", null));

        var graph = resolver().resolveInstall(instance("1.21.1", "fabric"), "app", null,
                Map.of(), Map.of("lib", "1.0.0"));

        assertEquals(List.of("app-v1"), ids(graph));
    }

    @Test
    void keepsAnInstalledDependencyThatStillFits() throws Exception {
        publish("app", "app-v1", "1.21.1", "fabric",
                "[{\"project_id\":\"lib\",\"dependency_type\":\"required\"}]");
        publish("lib", "lib-v2", "1.21.1", "fabric", "[]");
        publish("lib", "lib-v1", "1.21.1", "fabric", "[]");

        var graph = resolver().resolveInstall(instance("1.21.1", "fabric"), "app", null,
                Map.of("lib", "lib-v1"), Map.of());

        assertEquals(List.of("app-v1", "lib-v1"), ids(graph));
    }

    @Test
    void theFailureSaysWhatIsMissing() throws Exception {
        publish("app", "app-v1", "1.21.1", "fabric", "[]");
        jars.put("app-v1", jar("app", "{\"nowhere\":\"*\"}", null));

        IOException failure = assertThrows(IOException.class,
                () -> resolve(instance("1.21.1", "fabric"), "app"));

        assertTrue(failure.getMessage().contains("nowhere"), failure.getMessage());
    }
}
