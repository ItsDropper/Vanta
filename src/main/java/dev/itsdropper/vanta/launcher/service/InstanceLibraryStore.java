package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.launcher.MinecraftLocator;
import dev.itsdropper.vanta.launcher.model.Instance;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Properties;
import java.util.TreeSet;

/**
 * Persists user-owned library organization separately from instance metadata.
 * Favorites and groups therefore survive imports, repairs, and metadata rewrites.
 */
public final class InstanceLibraryStore {
    private static final String FAVORITE_PREFIX = "favorite.";
    private static final String GROUP_PREFIX = "group.";

    private final Path file;
    private Properties cached;

    private static final class SharedHolder {
        private static final InstanceLibraryStore INSTANCE = new InstanceLibraryStore();
    }

    public static InstanceLibraryStore shared() {
        return SharedHolder.INSTANCE;
    }

    public InstanceLibraryStore() {
        this(MinecraftLocator.getVantaDirectoryPath().resolve("instance-library.properties"));
    }

    InstanceLibraryStore(Path file) {
        this.file = file.toAbsolutePath().normalize();
    }

    public synchronized boolean isFavorite(Instance instance) {
        if (instance == null || instance.getId() == null) return false;
        try {
            return Boolean.parseBoolean(read().getProperty(FAVORITE_PREFIX + encodedId(instance), "false"));
        } catch (IOException failure) {
            System.err.println("[Vanta Library] Could not read favorite state: " + failure.getMessage());
            return false;
        }
    }

    public synchronized String getGroup(Instance instance) {
        if (instance == null || instance.getId() == null) return "";
        try {
            return read().getProperty(GROUP_PREFIX + encodedId(instance), "");
        } catch (IOException failure) {
            System.err.println("[Vanta Library] Could not read group: " + failure.getMessage());
            return "";
        }
    }

    public synchronized void setFavorite(Instance instance, boolean favorite) throws IOException {
        requireInstance(instance);
        Properties properties = copy(read());
        String key = FAVORITE_PREFIX + encodedId(instance);
        if (favorite) properties.setProperty(key, "true");
        else properties.remove(key);
        write(properties);
    }

    /** Blank group names remove the instance from its current group. */
    public synchronized void setGroup(Instance instance, String group) throws IOException {
        requireInstance(instance);
        String normalized = group == null ? "" : group.trim().replaceAll("\\p{Cntrl}", "");
        if (normalized.length() > 40) {
            throw new IllegalArgumentException("Group names must be 40 characters or fewer.");
        }
        Properties properties = copy(read());
        String key = GROUP_PREFIX + encodedId(instance);
        if (normalized.isBlank()) properties.remove(key);
        else properties.setProperty(key, normalized);
        write(properties);
    }

    public synchronized List<String> getGroups(List<Instance> instances) {
        TreeSet<String> groups = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        if (instances != null) {
            for (Instance instance : instances) {
                String group = getGroup(instance);
                if (!group.isBlank()) groups.add(group);
            }
        }
        return List.copyOf(new ArrayList<>(groups));
    }

    private Properties read() throws IOException {
        if (cached != null) return cached;
        Properties properties = new Properties();
        if (Files.isRegularFile(file)) {
            try (InputStream input = Files.newInputStream(file)) {
                properties.load(input);
            }
        }
        cached = properties;
        return cached;
    }

    private static Properties copy(Properties source) {
        Properties copy = new Properties();
        copy.putAll(source);
        return copy;
    }

    private void write(Properties properties) throws IOException {
        Files.createDirectories(file.getParent());
        Path temporary = file.resolveSibling(file.getFileName() + "." + java.util.UUID.randomUUID() + ".tmp");
        try {
            try (OutputStream output = Files.newOutputStream(temporary)) {
                properties.store(output, "Vanta instance library organization");
            }
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        cached = properties;
    }

    private static String encodedId(Instance instance) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(instance.getId().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static void requireInstance(Instance instance) {
        if (instance == null || instance.getId() == null || instance.getId().isBlank()) {
            throw new IllegalArgumentException("A valid instance is required.");
        }
    }
}
