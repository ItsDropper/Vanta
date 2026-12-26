package dev.itsdropper.vanta.launcher.instance;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MrpackDownloadTest {
    private static MrpackInstaller.PackFile file(String name, String... urls) {
        return new MrpackInstaller.PackFile(name, Path.of(name), List.of(urls), null, null);
    }

    @Test
    void filesDownloadSideBySide() throws Exception {
        // Each download waits for the other three, so a sequential loop would time out.
        CyclicBarrier together = new CyclicBarrier(4);
        Set<String> fetched = ConcurrentHashMap.newKeySet();
        List<MrpackInstaller.PackFile> files = new ArrayList<>();
        for (int i = 0; i < 4; i++) files.add(file("mod" + i, "https://a/" + i));

        MrpackInstaller.downloadAll(files, 4, (url, target, sha1, sha512) -> {
            together.await(10, TimeUnit.SECONDS);
            fetched.add(url);
        });

        assertEquals(4, fetched.size());
    }

    @Test
    void aDeadMirrorFallsBackToTheNext() throws Exception {
        List<String> tried = new ArrayList<>();

        MrpackInstaller.downloadAll(List.of(file("mod", "https://dead/x", "https://alive/x")), 1,
                (url, target, sha1, sha512) -> {
                    tried.add(url);
                    if (url.contains("dead")) throw new IOException("HTTP 404");
                });

        assertEquals(List.of("https://dead/x", "https://alive/x"), tried);
    }

    @Test
    void aFileWithNoWorkingMirrorIsNamed() {
        IOException failure = assertThrows(IOException.class, () -> MrpackInstaller.downloadAll(
                List.of(file("mods/broken.jar", "https://dead/x")), 2,
                (url, target, sha1, sha512) -> {
                    throw new IOException("HTTP 404");
                }));

        assertTrue(failure.getMessage().contains("mods/broken.jar"));
    }
}
