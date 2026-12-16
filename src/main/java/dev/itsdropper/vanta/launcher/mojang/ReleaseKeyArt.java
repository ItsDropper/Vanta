package dev.itsdropper.vanta.launcher.mojang;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Promotional key art for each Minecraft game drop, the picture Mojang uses to announce it.
 *
 * <p>Mojang's launcher feed only carries one in-game screenshot per patch, so it cannot
 * supply this. The artwork is hosted on the Minecraft Wiki as files named after the drop
 * ("The Garden Awakens Key Art.png"); {@code Special:FilePath} serves any of them at a
 * requested width. A patch release uses the art of the drop it belongs to, so 1.21.7
 * shows Chase the Skies. Versions Mojang never announced with key art resolve to
 * {@code null} and keep the generated cover.</p>
 */
public final class ReleaseKeyArt {
    private static final String FILE_PATH = "https://minecraft.wiki/w/Special:FilePath/";
    private static final int WIDTH = 1280;

    private ReleaseKeyArt() {
    }

    /** Wiki file name of the key art for a release such as "1.21.7", or null when there is none. */
    static String fileFor(String version) {
        int[] parts = parse(version);
        if (parts == null) {
            return null;
        }
        int major = parts[0];
        int minor = parts[1];
        int patch = parts[2];
        if (major == 26) {
            return switch (minor) {
                case 1 -> "Tiny Takeover Key Art.png";
                case 2 -> "Chaos Cubed Key Art.png";
                case 3 -> "Wilderness Bound Key Art.png";
                case 4 -> "Deep Freeze Key Art.png";
                default -> null;
            };
        }
        if (major != 1) {
            return null;
        }
        return switch (minor) {
            case 21 -> patch >= 11 ? "Mounts of Mayhem Key Art.png"
                    : patch >= 9 ? "The Copper Age Key Art.png"
                    : patch >= 6 ? "Chase the Skies Key Art.jpg"
                    : patch == 5 ? "Spring to Life Key Art.jpg"
                    : patch == 4 ? "The Garden Awakens Key Art.png"
                    : patch >= 2 ? "Bundles of Bravery Key Art.png"
                    : "Tricky Trials Key Art.png";
            case 20 -> patch >= 5 ? "Armored Paws Key Art.jpg" : "Trails & Tales key art.jpg";
            case 19 -> "Wild key art.png";
            case 18 -> "Caves & Cliffs (Part II) Artwork.jpg";
            case 16 -> "Nether update Key Art 2048x2048.png";
            default -> null;
        };
    }

    /** Picture URL for a release, or null. */
    public static String urlFor(String version) {
        String file = fileFor(version);
        return file == null ? null : url(file);
    }

    /** The newest release that has key art, for places that need some picture. */
    public static String newestUrl() {
        return urlFor("26.4");
    }

    /** Every distinct picture URL this class can return, for diagnostics. */
    public static List<String> allUrls() {
        Set<String> urls = new LinkedHashSet<>();
        for (String version : new String[]{"26.1", "26.2", "26.3", "26.4", "1.21.11", "1.21.9", "1.21.6", "1.21.5",
                "1.21.4", "1.21.2", "1.21", "1.20.5", "1.20", "1.19", "1.18", "1.16"}) {
            String url = urlFor(version);
            if (url != null) {
                urls.add(url);
            }
        }
        return new ArrayList<>(urls);
    }

    static String url(String file) {
        String name = URLEncoder.encode(file.replace(' ', '_'), StandardCharsets.UTF_8).replace("+", "%20");
        return FILE_PATH + name + "?width=" + WIDTH;
    }

    /** Parses "major.minor[.patch]"; snapshots and other text return null. */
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
