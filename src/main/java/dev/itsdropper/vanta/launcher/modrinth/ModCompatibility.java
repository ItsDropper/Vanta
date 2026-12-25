package dev.itsdropper.vanta.launcher.modrinth;

import java.util.List;

/** Which Modrinth releases can run on a given Minecraft version and loader. */
public final class ModCompatibility {

    private ModCompatibility() {
    }

    public static boolean supports(ModrinthVersion version, String minecraftVersion, String loader) {
        if (version == null || loader == null || version.getLoaders() == null) return false;
        return supportsGame(version.getGameVersions(), minecraftVersion)
                && (hasLoader(version, ModrinthLoaderIds.normalize(loader))
                || runsFabricMods(loader) && hasLoader(version, "fabric"));
    }

    /**
     * Release before beta/alpha, the instance's own loader before a fallback one, and
     * otherwise newest first (the order Modrinth returns).
     */
    public static List<ModrinthVersion> candidates(List<ModrinthVersion> versions,
                                                   String minecraftVersion, String loader) {
        if (versions == null) return List.of();
        String wanted = ModrinthLoaderIds.normalize(loader);
        return versions.stream()
                .filter(version -> supports(version, minecraftVersion, loader))
                .sorted(java.util.Comparator
                        .<ModrinthVersion, Boolean>comparing(version -> !hasLoader(version, wanted))
                        .thenComparing(version -> !"release".equalsIgnoreCase(version.getVersionType())))
                .toList();
    }

    public static ModrinthVersion newest(List<ModrinthVersion> versions, String minecraftVersion, String loader) {
        List<ModrinthVersion> compatible = candidates(versions, minecraftVersion, loader);
        return compatible.isEmpty() ? null : compatible.get(0);
    }

    /**
     * A 1.x patch release is its own target: a mod for 1.21.4 does not load on 1.21.
     * Year-based releases (26.1, 26.1.2) patch one game drop, so 26.1 accepts 26.1.x.
     */
    public static boolean supportsGame(List<String> gameVersions, String minecraftVersion) {
        if (gameVersions == null || minecraftVersion == null || minecraftVersion.isBlank()) return false;
        if (gameVersions.contains(minecraftVersion)) return true;
        if (!minecraftVersion.matches("(2[6-9]|[3-9]\\d)\\.\\d+")) return false;
        String prefix = minecraftVersion + ".";
        return gameVersions.stream().anyMatch(game -> game != null && game.startsWith(prefix));
    }

    private static boolean runsFabricMods(String loader) {
        return "quilt".equals(ModrinthLoaderIds.normalize(loader));
    }

    private static boolean hasLoader(ModrinthVersion version, String loader) {
        return version.getLoaders().stream().map(ModrinthLoaderIds::normalize).anyMatch(loader::equals);
    }
}
