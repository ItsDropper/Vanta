package dev.itsdropper.vanta.launcher.instance;

import dev.itsdropper.vanta.json.ObjectMapper;
import dev.itsdropper.vanta.json.TypeReference;
import dev.itsdropper.vanta.launcher.model.Instance;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Modrinth projects Vanta switched off because they had no build for the instance's
 * Minecraft version. Kept apart from mods the user disabled, so only these come back.
 */
public final class WaitingMods {
    private static final String FILE_NAME = "vanta-waiting-mods.json";

    private WaitingMods() { }

    public static Set<String> load(Instance instance) {
        Path file = instance.getDirectory().resolve(FILE_NAME);
        if (!Files.isRegularFile(file)) return new LinkedHashSet<>();
        try {
            List<String> ids = new ObjectMapper().readValue(file.toFile(), new TypeReference<List<String>>() {});
            return new LinkedHashSet<>(ids);
        } catch (IOException | RuntimeException unreadable) {
            return new LinkedHashSet<>();
        }
    }

    public static void add(Instance instance, String projectId) throws IOException {
        Set<String> ids = load(instance);
        if (ids.add(projectId)) save(instance, ids);
    }

    public static void remove(Instance instance, String projectId) throws IOException {
        Set<String> ids = load(instance);
        if (ids.remove(projectId)) save(instance, ids);
    }

    private static void save(Instance instance, Collection<String> ids) throws IOException {
        Path file = instance.getDirectory().resolve(FILE_NAME);
        if (ids.isEmpty()) {
            Files.deleteIfExists(file);
        } else {
            new ObjectMapper().writeValue(file.toFile(), new java.util.ArrayList<>(ids));
        }
    }
}
