package dev.itsdropper.vanta.launcher.server;

import dev.itsdropper.vanta.launcher.modrinth.ModrinthContentType;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class ServerPluginManagerServiceTest {

    @Test
    void onlySearchesTheModrinthPluginProjectType() {
        assertEquals("plugin", ModrinthContentType.PLUGIN.getApiValue());
    }

    @Test
    void acceptsOnlyTheOfficialModrinthHttpsCdn() throws Exception {
        assertEquals("cdn.modrinth.com",
                ServerPluginManagerService.validateDownloadUrl(
                        "https://cdn.modrinth.com/data/project/version/plugin.jar").getHost());

        assertThrows(IOException.class, () -> ServerPluginManagerService.validateDownloadUrl(
                "http://cdn.modrinth.com/data/project/version/plugin.jar"));
        assertThrows(IOException.class, () -> ServerPluginManagerService.validateDownloadUrl(
                "https://cdn.modrinth.com.attacker.example/plugin.jar"));
        assertThrows(IOException.class, () -> ServerPluginManagerService.validateDownloadUrl(
                "https://user@cdn.modrinth.com/plugin.jar"));
        assertThrows(IOException.class, () -> ServerPluginManagerService.validateDownloadUrl(
                "https://cdn.modrinth.com:8443/plugin.jar"));
        assertThrows(IOException.class, () -> ServerPluginManagerService.validateDownloadUrl(
                "file:///tmp/plugin.jar"));
    }

    @Test
    void acceptsSafeJarFilenamesAndNormalizesUnsafeCharacters() throws Exception {
        assertEquals("Example-Plugin.jar",
                ServerPluginManagerService.safeJarFilename("Example-Plugin.jar"));
        assertEquals("Plugin_Name.jar",
                ServerPluginManagerService.safeJarFilename("Plugin Name.jar"));
    }

    @Test
    void rejectsPathsAndNonJarArtifacts() {
        assertThrows(IOException.class,
                () -> ServerPluginManagerService.safeJarFilename("../plugin.jar"));
        assertThrows(IOException.class,
                () -> ServerPluginManagerService.safeJarFilename("plugins/plugin.jar"));
        assertThrows(IOException.class,
                () -> ServerPluginManagerService.safeJarFilename("plugins\\\\plugin.jar"));
        assertThrows(IOException.class,
                () -> ServerPluginManagerService.safeJarFilename("plugin.zip"));
        assertThrows(IOException.class,
                () -> ServerPluginManagerService.safeJarFilename(" "));
    }
}
