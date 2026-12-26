package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.json.ObjectMapper;
import dev.itsdropper.vanta.launcher.instance.InstalledModManager;
import dev.itsdropper.vanta.launcher.instance.InstalledModRecord;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.modrinth.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;

import static org.junit.jupiter.api.Assertions.*;

class ModSwitchRepairTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path directory;

    private final Map<String, List<ModrinthVersion>> published = new HashMap<>();
    private final Map<String, byte[]> jars = new HashMap<>();
    private final List<InstalledModRecord> records = new ArrayList<>();

    private Instance instance() {
        return new Instance("switch", "Switch", "1.21.1", "fabric", "0.16.0", directory);
    }

    /** Publishes a release of {@code project}, whose JAR has mod ID {@code project}. */
    private void publish(String project, String number, String extraMetadata, String dependencies) throws Exception {
        String id = project + "-" + number;
        var bytes = new ByteArrayOutputStream();
        try (var out = new JarOutputStream(bytes)) {
            out.putNextEntry(new ZipEntry("fabric.mod.json"));
            out.write(("{\"schemaVersion\":1,\"id\":\"" + project + "\",\"version\":\"" + number + "\""
                    + extraMetadata + "}").getBytes(StandardCharsets.UTF_8));
        }
        jars.put(id + ".jar", bytes.toByteArray());
        published.computeIfAbsent(project, key -> new ArrayList<>()).add(JSON.readValue("""
                {"id":"%s","project_id":"%s","version_number":"%s","version_type":"release",
                 "game_versions":["1.21.1"],"loaders":["fabric"],"dependencies":%s,
                 "files":[{"url":"https://downloads.invalid/%s.jar","filename":"%s.jar","primary":true,
                   "size":%d,"hashes":{"sha1":"%s","sha512":"%s"}}]}
                """.formatted(id, project, number, dependencies, id, id, bytes.size(),
                hash("SHA-1", bytes.toByteArray()), hash("SHA-512", bytes.toByteArray())), ModrinthVersion.class));
    }

    private static String hash(String algorithm, byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(bytes));
    }

    private void install(String project, String number) throws IOException {
        Path mods = Files.createDirectories(directory.resolve("mods"));
        String filename = project + "-" + number + ".jar";
        Files.write(mods.resolve(filename), jars.get(filename));
        records.add(new InstalledModRecord(project, project + "-" + number, project, number, filename));
        InstalledModManager.save(instance(), records);
    }

    private boolean enabled(String file) {
        return Files.exists(directory.resolve("mods").resolve(file));
    }

    private record Services(ModSwitchRepair switching, ModrinthRepairService repair) {
    }

    private Services services() {
        ModrinthClient client = new ModrinthClient() {
            @Override
            public List<ModrinthVersion> getVersions(String project) {
                return published.getOrDefault(project, List.of());
            }

            @Override
            public ModrinthProject getProject(String idOrSlug) throws IOException {
                if (!published.containsKey(idOrSlug)) throw new IOException("HTTP 404");
                return JSON.readValue("{\"project_id\":\"" + idOrSlug + "\"}", ModrinthProject.class);
            }
        };
        ModrinthArtifactDownloader downloader = (url, target, sha1) ->
                Files.write(target, jars.get(url.substring(url.lastIndexOf('/') + 1)));
        InstalledModScanner scanner = new InstalledModScanner();
        var resolver = new ModrinthDependencyResolver(client, scanner, downloader);
        var catalog = new ModrinthCatalogService(client, scanner);
        var installer = new ModrinthInstallService(client, scanner, catalog, resolver, downloader);
        var repair = new ModrinthRepairService(client, scanner, catalog, resolver, installer);
        return new Services(new ModSwitchRepair(client, scanner, resolver, installer, repair), repair);
    }

    private static ModSwitchRepair.Outcome run(ModSwitchRepair repair, Instance instance, String... keys)
            throws Exception {
        return repair.repair(instance, repair.culprits(instance, List.of(keys)), new ModSwitchRepair.Listener() { });
    }

    @Test
    void repairingADependencyLeavesUnrelatedModsEnabled() throws Exception {
        publish("library", "1.0.0", "", "[]");
        publish("library", "2.0.0", "", "[]");
        publish("unrelated", "1.0.0", "", "[]");
        install("library", "1.0.0");
        install("unrelated", "1.0.0");

        services().repair().repairModDependency(instance(), "library", List.of("2.0.0"));

        assertTrue(enabled("library-2.0.0.jar"));
        assertFalse(enabled("library-1.0.0.jar"));
        assertTrue(enabled("unrelated-1.0.0.jar"), "an unrelated mod must stay enabled");
    }

    @Test
    void switchesToAReleaseThatNoLongerBreaksTheOtherMod() throws Exception {
        publish("renderer", "2.0.0", ",\"breaks\":{\"shaders\":\"*\"}", "[]");
        publish("renderer", "1.5.0", "", "[]");
        publish("shaders", "1.0.0", "", "[]");
        install("renderer", "2.0.0");
        install("shaders", "1.0.0");

        var outcome = run(services().switching(), instance(), "renderer", "shaders");

        assertEquals("1.5.0", outcome.switched().toVersion());
        assertTrue(enabled("renderer-1.5.0.jar"));
        assertTrue(enabled("renderer-2.0.0.jar.DISABLED"), "the old JAR is kept");
        assertTrue(enabled("shaders-1.0.0.jar"));
    }

    @Test
    void triesTheOtherModWhenTheFirstHasNoWorkingRelease() throws Exception {
        publish("renderer", "2.0.0", ",\"breaks\":{\"shaders\":\">=2\"}", "[]");
        publish("shaders", "2.0.0", "", "[]");
        publish("shaders", "1.0.0", "", "[]");
        install("renderer", "2.0.0");
        install("shaders", "2.0.0");

        var outcome = run(services().switching(), instance(), "renderer", "shaders");

        assertEquals("shaders", outcome.switched().culprit().modId());
        assertEquals("1.0.0", outcome.switched().toVersion());
        assertTrue(enabled("renderer-2.0.0.jar"));
    }

    @Test
    void disablesNothingWhenNoReleaseWorks() throws Exception {
        publish("renderer", "2.0.0", ",\"breaks\":{\"shaders\":\"*\"}", "[]");
        publish("renderer", "1.0.0", ",\"breaks\":{\"shaders\":\"*\"}", "[]");
        publish("shaders", "1.0.0", "", "[]");
        install("renderer", "2.0.0");
        install("shaders", "1.0.0");
        ModSwitchRepair repair = services().switching();

        var outcome = run(repair, instance(), "renderer", "shaders");

        assertNull(outcome.switched());
        assertNotNull(outcome.reason());
        assertTrue(enabled("renderer-2.0.0.jar"));
        assertTrue(enabled("shaders-1.0.0.jar"));

        repair.turnOff(instance(), repair.culprits(instance(), List.of("renderer")).get(0));
        assertFalse(enabled("renderer-2.0.0.jar"));
        assertTrue(enabled("renderer-2.0.0.jar.DISABLED"));
    }

    @Test
    void aSecondCrashMovesOnInsteadOfGoingBack() throws Exception {
        publish("renderer", "3.0.0", "", "[]");
        publish("renderer", "2.0.0", "", "[]");
        publish("renderer", "1.0.0", "", "[]");
        install("renderer", "3.0.0");
        ModSwitchRepair repair = services().switching();

        String first = run(repair, instance(), "renderer").switched().toVersion();
        String second = run(repair, instance(), "renderer").switched().toVersion();

        assertNotEquals("3.0.0", first);
        assertNotEquals("3.0.0", second);
        assertNotEquals(first, second);
        assertNull(run(repair, instance(), "renderer").switched());
    }

    @Test
    void handAddedModsAreNeverReplaced() throws Exception {
        publish("renderer", "1.0.0", "", "[]");
        Files.createDirectories(directory.resolve("mods"));
        Files.write(directory.resolve("mods").resolve("renderer-1.0.0.jar"), jars.get("renderer-1.0.0.jar"));

        assertTrue(services().switching().culprits(instance(), List.of("renderer")).isEmpty());
    }
}
