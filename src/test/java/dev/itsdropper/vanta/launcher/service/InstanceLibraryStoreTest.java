package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.launcher.model.Instance;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class InstanceLibraryStoreTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void persistsFavoritesAndGroupsAcrossStoreInstances() throws Exception {
        Path file = temporaryDirectory.resolve("instance-library.properties");
        Instance first = instance("instance-one");
        Instance second = instance("instance-two");

        InstanceLibraryStore store = new InstanceLibraryStore(file);
        store.setFavorite(first, true);
        store.setGroup(first, "Survival");
        store.setGroup(second, "Creative");

        InstanceLibraryStore reloaded = new InstanceLibraryStore(file);
        assertTrue(reloaded.isFavorite(first));
        assertFalse(reloaded.isFavorite(second));
        assertEquals("Survival", reloaded.getGroup(first));
        assertEquals("Creative", reloaded.getGroup(second));
        assertEquals(List.of("Creative", "Survival"), reloaded.getGroups(List.of(first, second)));
    }

    @Test
    void blankGroupRemovesAssignmentAndUnfavoritingRemovesStoredFlag() throws Exception {
        Path file = temporaryDirectory.resolve("instance-library.properties");
        Instance instance = instance("instance-one");
        InstanceLibraryStore store = new InstanceLibraryStore(file);

        store.setFavorite(instance, true);
        store.setGroup(instance, "Modded");
        store.setFavorite(instance, false);
        store.setGroup(instance, "  ");

        assertFalse(store.isFavorite(instance));
        assertEquals("", store.getGroup(instance));
        assertTrue(store.getGroups(List.of(instance)).isEmpty());
    }

    @Test
    void rejectsOverlongGroupNamesWithoutWritingThem() throws Exception {
        InstanceLibraryStore store = new InstanceLibraryStore(
                temporaryDirectory.resolve("instance-library.properties"));
        assertThrows(IllegalArgumentException.class,
                () -> store.setGroup(instance("instance-one"), "x".repeat(41)));
    }

    private static Instance instance(String id) {
        return new Instance(id, id, "1.21.1", "Fabric", "0.16.0",
                Path.of("instances", id));
    }
}
