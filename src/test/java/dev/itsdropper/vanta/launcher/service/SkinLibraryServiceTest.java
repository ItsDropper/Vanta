package dev.itsdropper.vanta.launcher.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SkinLibraryServiceTest {
    @TempDir Path temporary;

    @Test
    void importsSkinAndKeepsItAcrossServiceInstances() throws Exception {
        Path source = temporary.resolve("my-skin.png");
        Files.write(source, new byte[]{1, 2, 3, 4, 5});
        Path libraryPath = temporary.resolve("vanta/skins");

        SkinLibraryService first = new SkinLibraryService(libraryPath);
        SkinLibraryService.SkinFile imported = first.importSkin(source, "slim");

        assertTrue(Files.isRegularFile(imported.path()));
        assertEquals("slim", imported.variant());
        assertEquals(5, imported.size());
        Files.delete(source);

        List<SkinLibraryService.SkinFile> reloaded =
                new SkinLibraryService(libraryPath).listSkins();
        assertEquals(1, reloaded.size());
        assertEquals(imported.id(), reloaded.get(0).id());
        assertEquals("My skin", reloaded.get(0).name());
    }

    @Test
    void identicalImportsAreDeduplicatedWithoutLosingTheOriginal() throws Exception {
        Path first = temporary.resolve("first.png");
        Path second = temporary.resolve("second.png");
        byte[] bytes = new byte[]{9, 8, 7, 6};
        Files.write(first, bytes);
        Files.write(second, bytes);
        SkinLibraryService service = new SkinLibraryService(temporary.resolve("skins"));

        SkinLibraryService.SkinFile imported = service.importSkin(first, "classic");
        SkinLibraryService.SkinFile duplicate = service.importSkin(second, "classic");

        assertEquals(imported.id(), duplicate.id());
        assertEquals(1, service.listSkins().size());
    }

    @Test
    void sameTextureCanBeStoredWithDifferentArmModels() throws Exception {
        Path source = temporary.resolve("skin.png");
        Files.write(source, new byte[]{1, 3, 3, 7});
        SkinLibraryService service = new SkinLibraryService(temporary.resolve("skins"));

        service.importSkin(source, "classic");
        service.importSkin(source, "slim");

        assertEquals(2, service.listSkins().size());
    }

    @Test
    void rejectsUnsupportedFilesAndVariants() throws Exception {
        Path source = temporary.resolve("skin.jpg");
        Files.write(source, new byte[]{1});
        SkinLibraryService service = new SkinLibraryService(temporary.resolve("skins"));

        assertThrows(IOException.class, () -> service.importSkin(source, "classic"));
        assertThrows(IllegalArgumentException.class, () -> service.importSkin(source, "wide"));
    }

    @Test
    void rejectsSymbolicLinkImportsAndDoesNotFollowLibraryLinks() throws Exception {
        Path actual = temporary.resolve("actual.png");
        Files.write(actual, new byte[]{1, 2, 3});
        Path link = temporary.resolve("linked.png");
        try {
            Files.createSymbolicLink(link, actual);
        } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
            return;
        }
        SkinLibraryService service = new SkinLibraryService(temporary.resolve("skins"));
        assertThrows(IOException.class, () -> service.importSkin(link, "classic"));

        Path library = temporary.resolve("skins");
        Files.createDirectories(library);
        Files.createSymbolicLink(library.resolve("classic-" + "0".repeat(64) + "-linked.png"), actual);
        assertTrue(service.listSkins().isEmpty());
    }

    @Test
    void deleteOnlyAcceptsAValidatedLibraryEntry() throws Exception {
        Path source = temporary.resolve("skin.png");
        Files.write(source, new byte[]{4, 2});
        SkinLibraryService service = new SkinLibraryService(temporary.resolve("skins"));
        SkinLibraryService.SkinFile imported = service.importSkin(source, "classic");

        assertTrue(service.deleteSkin(imported.id()));
        assertFalse(service.deleteSkin(imported.id()));
        assertThrows(IOException.class, () -> service.deleteSkin("../skin.png"));
    }
}
