package dev.itsdropper.vanta.launcher.mojang;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Official Minecraft.net promotional key art for Minecraft Java releases.
 *
 * <p>Every supported release resolves to its own asset. Patch versions inherit
 * the art from the game drop they belong to. Release names can also be resolved
 * back to their Java version.</p>
 */
public final class ReleaseKeyArt {
    private static final String FILE_PATH =
            "https://www.minecraft.net/content/dam/minecraftnet/games/minecraft/key-art/";
    private static final int WIDTH = 1280;

    private record Release(String version, String name, String asset, String directUrl) {
        private Release(String version, String name, String asset) {
            this(version, name, asset, null);
        }
    }

    private static final List<Release> RELEASES = List.of(
            new Release("26.4", "Deep Freeze", "Minecraft_DeepFreeze_NetWallpaper_414x414_01.png",
                    "https://www.minecraft.net/content/dam/minecraftnet/games/minecraft/key-art/Minecraft_DeepFreeze_NetWallpaper_414x414_01.png?v=1796143855109"),
            new Release("26.3", "Wilderness Bound", "MCV_SGD-26_DotNet_Wallpaper_414x414.png",
                    "https://www.minecraft.net/content/dam/minecraftnet/games/minecraft/key-art/MCV_SGD-26_DotNet_Wallpaper_414x414.png?v=1788473993356"),
            new Release("26.2", "Chaos Cubed", "MCV_SGD-26_DotNet_Wallpaper_414x414.jpg",
                    "https://www.minecraft.net/content/dam/minecraftnet/games/minecraft/key-art/MCV_SGD-26_DotNet_Wallpaper_414x414.jpg?v=1780489227316"),
            new Release("26.1", "Tiny Takeover", "Minecraft_TinyTakeover_.Net_1080x1080.jpg"),
            new Release("1.21.11", "Mounts of Mayhem", "Minecraft_MountsOfMayhem_.Net_1080x1080.jpg"),
            new Release("1.21.9", "The Copper Age", "Minecraft_TheCopperAge_.Net_1080x1080.jpg"),
            new Release("1.21.6", "Chase the Skies", "Minecraft_ChaseTheSkies_.Net_1080x1080.jpg"),
            new Release("1.21.5", "Spring to Life", "Minecraft_SpringToLife_.Net_1080x1080.jpg"),
            new Release("1.21.4", "The Garden Awakens", "Minecraft_TheGardenAwakens_.Net_1080x1080.jpg"),
            new Release("1.21.2", "Bundles of Bravery", "Minecraft_BundlesOfBravery_.Net_1080x1080.jpg"),
            new Release("1.21", "Tricky Trials", "Minecraft_TrickyTrials_.Net_1080x1080.jpg"),
            new Release("1.20.5", "Armored Paws", "Minecraft_ArmoredPaws_.Net_1080x1080.jpg"),
            new Release("1.20", "Trails & Tales", "Minecraft_TrailsAndTales_.Net_1080x1080.jpg"),
            new Release("1.19", "The Wild Update", "Minecraft_TheWildUpdate_.Net_1080x1080.jpg"),
            new Release("1.18", "Caves & Cliffs Part II", "Minecraft_CavesAndCliffsPartII_.Net_1080x1080.jpg"),
            new Release("1.16", "Nether Update", "Minecraft_NetherUpdate_.Net_1080x1080.jpg")
    );

    private static final Map<String, Release> RELEASES_BY_VERSION = buildVersionIndex();
    private static final Map<String, Release> RELEASES_BY_NAME = buildNameIndex();

    private ReleaseKeyArt() {
    }

    /** Minecraft.net asset filename for a Java release version, or null when unmapped. */
    static String fileFor(String version) {
        Release release = releaseForVersion(version);
        return release == null ? null : release.asset();
    }

    /** Official Minecraft.net image URL for a Java release version, or null. */
    public static String urlFor(String version) {
        Release release = releaseForVersion(version);
        if (release == null) {
            return null;
        }
        return release.directUrl() != null ? release.directUrl() : url(release.asset());
    }

    /** Resolves a release name to its Java version. Matching ignores case, spaces and punctuation. */
    public static String versionForReleaseName(String releaseName) {
        if (releaseName == null || releaseName.isBlank()) {
            return null;
        }
        Release release = RELEASES_BY_NAME.get(normalize(releaseName));
        return release == null ? null : release.version();
    }

    /** Resolves a Java version to its human-readable game-drop name, or null. */
    public static String releaseNameForVersion(String version) {
        Release release = releaseForVersion(version);
        return release == null ? null : release.name();
    }

    /** The newest release that has key art, for places that need a default image. */
    public static String newestUrl() {
        return urlFor("26.4");
    }

    /** Every distinct official image URL this class can return, for diagnostics. */
    public static List<String> allUrls() {
        Set<String> urls = new LinkedHashSet<>();
        for (Release release : RELEASES) {
            urls.add(urlFor(release.version()));
        }
        return new ArrayList<>(urls);
    }

    static String url(String file) {
        String name = URLEncoder.encode(file, StandardCharsets.UTF_8).replace("+", "%20");
        return FILE_PATH + name + "?width=" + WIDTH;
    }

    private static Release releaseForVersion(String version) {
        int[] parts = parse(version);
        if (parts == null) {
            return null;
        }
        int major = parts[0];
        int minor = parts[1];
        int patch = parts[2];

        if (major == 26) {
            return RELEASES_BY_VERSION.get("26." + minor);
        }
        if (major != 1) {
            return null;
        }
        if (minor == 21) {
            if (patch >= 11) return RELEASES_BY_VERSION.get("1.21.11");
            if (patch >= 9) return RELEASES_BY_VERSION.get("1.21.9");
            if (patch >= 6) return RELEASES_BY_VERSION.get("1.21.6");
            if (patch == 5) return RELEASES_BY_VERSION.get("1.21.5");
            if (patch == 4) return RELEASES_BY_VERSION.get("1.21.4");
            if (patch >= 2) return RELEASES_BY_VERSION.get("1.21.2");
            return RELEASES_BY_VERSION.get("1.21");
        }
        if (minor == 20) {
            return patch >= 5 ? RELEASES_BY_VERSION.get("1.20.5") : RELEASES_BY_VERSION.get("1.20");
        }
        return RELEASES_BY_VERSION.get("1." + minor);
    }

    private static Map<String, Release> buildVersionIndex() {
        Map<String, Release> result = new LinkedHashMap<>();
        for (Release release : RELEASES) {
            result.put(release.version(), release);
        }
        return Map.copyOf(result);
    }

    private static Map<String, Release> buildNameIndex() {
        Map<String, Release> result = new LinkedHashMap<>();
        for (Release release : RELEASES) {
            result.put(normalize(release.name()), release);
        }
        result.put(normalize("WildernessBound"), RELEASES_BY_VERSION.get("26.3"));
        result.put(normalize("The Wild"), RELEASES_BY_VERSION.get("1.19"));
        result.put(normalize("Caves and Cliffs Part 2"), RELEASES_BY_VERSION.get("1.18"));
        return Map.copyOf(result);
    }

    private static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** Parses major.minor[.patch]; snapshots and other text return null. */
    private static int[] parse(String version) {
        if (version == null) {
            return null;
        }
        String[] pieces = version.trim().split("\\.");
        if (pieces.length < 2 || pieces.length > 3) {
            return null;
        }
        try {
            int major = Integer.parseInt(pieces[0]);
            int minor = Integer.parseInt(pieces[1]);
            int patch = pieces.length == 3 ? Integer.parseInt(pieces[2]) : 0;
            return new int[]{major, minor, patch};
        } catch (NumberFormatException notARelease) {
            return null;
        }
    }
}
