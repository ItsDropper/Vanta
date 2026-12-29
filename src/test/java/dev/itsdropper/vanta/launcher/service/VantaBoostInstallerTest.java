package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.json.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class VantaBoostInstallerTest {
    private static String asset(String minecraft) {
        String name = "vantaboost-0.1.0+mc" + minecraft + ".jar";
        return "{\"name\":\"" + name + "\",\"browser_download_url\":\"https://example.test/" + name
                + "\",\"digest\":\"sha256:ab\"}";
    }

    private static final String RELEASE =
            "{\"assets\":[" + asset("1.21.11") + "," + asset("26.1.2") + "," + asset("26.4") + "]}";

    private static String pick(String minecraft) throws Exception {
        return VantaBoostInstaller.select(new ObjectMapper().readTree(RELEASE), minecraft).name();
    }

    @Test
    void picksTheJarForTheMinecraftVersion() throws Exception {
        assertEquals("vantaboost-0.1.0+mc1.21.11.jar", pick("1.21.11"));
        assertEquals("vantaboost-0.1.0+mc26.1.2.jar", pick("26.1.2"));
        assertEquals("vantaboost-0.1.0+mc26.4.jar", pick("26.4.1"));
    }

    @Test
    void refusesAVersionWithoutABuild() {
        assertThrows(IOException.class, () -> pick("1.21.1"));
        assertThrows(IOException.class, () -> pick("26.2"));
    }
}
