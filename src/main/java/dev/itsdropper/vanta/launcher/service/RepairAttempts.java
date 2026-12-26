package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.launcher.model.Instance;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Remembers which releases a version-switch repair already used, so a crash after
 * a switch moves on to the next release instead of going back. Cleared once the game exits cleanly.
 */
public final class RepairAttempts {
    private RepairAttempts() {
    }

    private static Path file(Instance instance) {
        return instance.getDirectory().resolve(".vanta").resolve("repair-attempts");
    }

    /** Tried version IDs per Modrinth project. */
    public static Map<String, Set<String>> load(Instance instance) {
        Map<String, Set<String>> tried = new LinkedHashMap<>();
        if (instance == null || instance.getDirectory() == null) return tried;
        Path file = file(instance);
        if (!Files.isRegularFile(file)) return tried;
        try {
            for (String line : Files.readAllLines(file)) {
                String[] parts = line.trim().split(" ");
                if (parts.length == 2) {
                    tried.computeIfAbsent(parts[0], key -> new LinkedHashSet<>()).add(parts[1]);
                }
            }
        } catch (IOException unreadable) {
            System.err.println("[Vanta Repair] Could not read earlier repair attempts.");
        }
        return tried;
    }

    static void record(Instance instance, String projectId, String... versionIds) throws IOException {
        Map<String, Set<String>> tried = load(instance);
        for (String versionId : versionIds) {
            tried.computeIfAbsent(projectId, key -> new LinkedHashSet<>()).add(versionId);
        }
        StringBuilder text = new StringBuilder();
        tried.forEach((project, versions) -> versions.forEach(
                version -> text.append(project).append(' ').append(version).append('\n')));
        Files.createDirectories(file(instance).getParent());
        Files.writeString(file(instance), text);
    }

    public static void clear(Instance instance) {
        if (instance == null || instance.getDirectory() == null) return;
        try {
            Files.deleteIfExists(file(instance));
        } catch (IOException ignored) {
            // A stale journal only narrows the next repair; it never changes mods.
        }
    }
}
