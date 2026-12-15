package dev.itsdropper.vanta.launcher.mojang;

import dev.itsdropper.vanta.json.JsonNode;
import dev.itsdropper.vanta.json.VantaJson;

import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Release artwork from Mojang's own launcher feed. The same public patch-notes
 * file the official launcher reads lists the picture Mojang published for each
 * Java release; looking it up needs no account, key or extra permission.
 *
 * <p>The feed is fetched once per run. Every failure resolves to an empty
 * result so callers simply keep their generated cover.</p>
 */
public final class MojangReleaseArt {
    static final String FEED = "https://launchercontent.mojang.com/v2/javaPatchNotes.json";
    static final String CDN = "https://launchercontent.mojang.com";

    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    private static volatile CompletableFuture<Map<String, String>> feed;
    private static volatile String status = "feed not requested";

    /** Outcome of the feed request in plain words, for diagnostics. */
    public static String diagnostic() {
        return status;
    }

    private MojangReleaseArt() {
    }

    /** Picture URL for a Minecraft version such as "1.21.11", or null when Mojang published none. */
    public static CompletableFuture<String> imageFor(String minecraftVersion) {
        return all().thenApply(map -> minecraftVersion == null ? null : map.get(minecraftVersion.trim()));
    }

    /** Picture of the newest release in the feed, or null. */
    public static CompletableFuture<String> newestImage() {
        return all().thenApply(map -> map.isEmpty() ? null : map.values().iterator().next());
    }

    /** Version to picture URL, newest first. */
    public static CompletableFuture<Map<String, String>> all() {
        CompletableFuture<Map<String, String>> current = feed;
        if (current == null) {
            synchronized (MojangReleaseArt.class) {
                current = feed;
                if (current == null) {
                    current = CompletableFuture.supplyAsync(MojangReleaseArt::download);
                    feed = current;
                }
            }
        }
        return current;
    }

    private static Map<String, String> download() {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(FEED))
                    .timeout(Duration.ofSeconds(12))
                    .header("User-Agent", "VantaLauncher")
                    .GET().build();
            HttpResponse<InputStream> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                response.body().close();
                status = "feed HTTP " + response.statusCode();
                return Map.of();
            }
            try (InputStream body = response.body()) {
                Map<String, String> parsed = parse(VantaJson.mapper().readTree(body));
                status = "feed ok, " + parsed.size() + " versions with art";
                return parsed;
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            status = "feed interrupted";
            return Map.of();
        } catch (Exception failure) {
            status = "feed failed: " + failure;
            return Map.of();
        }
    }

    static Map<String, String> parse(JsonNode root) {
        Map<String, String> result = new LinkedHashMap<>();
        JsonNode entries = root == null ? null : root.get("entries");
        if (entries == null || !entries.isArray()) {
            return result;
        }
        for (JsonNode entry : entries) {
            String version = entry.path("version").asText("").trim();
            String url = resolve(entry.path("image").path("url").asText(""));
            if (!version.isEmpty() && url != null) {
                result.putIfAbsent(version, url);
            }
        }
        return result;
    }

    /** Image paths in the feed are relative to Mojang's content CDN. */
    static String resolve(String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        String value = path.trim();
        if (value.startsWith("https://")) {
            return value;
        }
        if (value.startsWith("http://") || value.contains("..")) {
            return null;
        }
        return CDN + (value.startsWith("/") ? "" : "/") + value;
    }
}
