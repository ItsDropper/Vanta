package dev.itsdropper.vanta.launcher.instance;

import dev.itsdropper.vanta.json.JsonNode;
import dev.itsdropper.vanta.json.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SteinInstallerTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void pinsTheLatestPublishedSteinReleaseAndItsComponents() {
        assertEquals("0.1.48", SteinInstaller.VERSION);
        assertEquals("0.1.31", SteinInstaller.BRIDGE_VERSION);
        assertEquals("0.1.35", SteinInstaller.LOADER_VERSION);
        assertEquals(SteinInstaller.LOADER_VERSION, SteinInstaller.findLatestLoaderVersion());
        assertEquals(
                "https://github.com/stein-project/installer/releases/download/v0.1.48/SteinLoader-Installer.jar",
                SteinInstaller.INSTALLER_URL);
        assertEquals(
                "1580a40d9e8e4dd86e022f9a79ad94913d08690dd54a031aa3fcdd23b908abe4",
                SteinInstaller.INSTALLER_SHA256);
    }

    @Test
    void supportsOnlyMinecraft189OnSupportedPlatforms() {
        assertEquals(SteinInstaller.supportsCurrentPlatform(),
                SteinInstaller.supportsMinecraftVersion("1.8.9"));
        assertFalse(SteinInstaller.supportsMinecraftVersion("1.8.8"));
        assertFalse(SteinInstaller.supportsMinecraftVersion("1.9"));
        assertFalse(SteinInstaller.supportsMinecraftVersion(null));
    }

    @Test
    void acceptsVersionMetadataShapeProducedBySteinInstaller048() throws Exception {
        JsonNode metadata = JSON.readTree("""
                {
                  "id": "1.8.9-SteinLoader",
                  "mainClass": "dev.xavier.stein.bridge.launch.Main",
                  "minecraftArguments": "--username ${auth_player_name} --version ${version_name}",
                  "arguments": {
                    "game": ["--username", "${auth_player_name}"],
                    "jvm": ["-Djava.library.path=${natives_directory}"]
                  },
                  "libraries": [
                    {"name": "dev.xavier.stein:steinbridge:0.1.31"},
                    {"name": "dev.xavier.stein:steinloader:0.1.35"},
                    {"name": "org.lwjgl:lwjgl:3.3.3"},
                    {
                      "name": "dev.xavier.stein.lwjgl:lwjgl-glfw-natives-windows:3.3.3",
                      "natives": {"windows": "stein-natives"}
                    }
                  ]
                }
                """);

        SteinInstaller.validateGeneratedMetadata(metadata);
    }

    @Test
    void rejectsMetadataWithoutTheRequiredSteinComponents() throws Exception {
        JsonNode metadata = JSON.readTree("""
                {
                  "id": "1.8.9-SteinLoader",
                  "mainClass": "dev.xavier.stein.bridge.launch.Main",
                  "minecraftArguments": "--username ${auth_player_name}",
                  "libraries": [
                    {"name": "dev.xavier.stein:steinbridge:0.1.31"}
                  ]
                }
                """);

        assertThrows(IOException.class, () -> SteinInstaller.validateGeneratedMetadata(metadata));
    }
}
