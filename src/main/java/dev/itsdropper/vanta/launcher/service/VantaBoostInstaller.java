package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.json.JsonNode;
import dev.itsdropper.vanta.json.ObjectMapper;
import dev.itsdropper.vanta.launcher.model.Instance;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;

/** Installs VantaBoost from its latest GitHub release, verified against the digest GitHub publishes. */
public final class VantaBoostInstaller {
    private static final String LATEST = "https://api.github.com/repos/ItsDropper/VantaBoost/releases/latest";
    private static final long MAX_BYTES = 64L * 1024L * 1024L;

    record Asset(String name, String url, String sha256) {
    }

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public Path installLatest(Instance instance, String minecraftVersion) throws Exception {
        HttpResponse<String> release = http.send(request(LATEST), HttpResponse.BodyHandlers.ofString());
        if (release.statusCode() != 200) {
            throw new IOException("GitHub release lookup failed (HTTP " + release.statusCode() + ").");
        }
        Asset asset = select(new ObjectMapper().readTree(release.body()), minecraftVersion);
        HttpResponse<byte[]> download = http.send(request(asset.url()), HttpResponse.BodyHandlers.ofByteArray());
        byte[] jar = download.body();
        if (download.statusCode() != 200 || jar.length == 0 || jar.length > MAX_BYTES) {
            throw new IOException("The VantaBoost download failed (HTTP " + download.statusCode() + ").");
        }
        String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(jar));
        if (!actual.equalsIgnoreCase(asset.sha256())) {
            throw new IOException("The downloaded VantaBoost file failed SHA-256 verification.");
        }
        Path mods = instance.getDirectory().resolve("mods");
        Files.createDirectories(mods);
        Path part = Files.createTempFile(mods, ".vantaboost-", ".part");
        try {
            Files.write(part, jar);
            return Files.move(part, mods.resolve(asset.name()), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    /**
     * The jar for a Minecraft version. Releases name one jar per version line
     * ({@code vantaboost-0.1.0+mc26.4.jar}), which also covers its patch releases such as 26.4.1.
     */
    static Asset select(JsonNode release, String minecraftVersion) throws IOException {
        Asset patchMatch = null;
        for (JsonNode node : release.path("assets")) {
            String name = node.path("name").asText("");
            String url = node.path("browser_download_url").asText("");
            String digest = node.path("digest").asText("");
            if (!name.matches("vantaboost-[0-9A-Za-z.\\-]+\\+mc[0-9.]+\\.jar")
                    || !url.startsWith("https://") || !digest.startsWith("sha256:")) {
                continue;
            }
            String built = name.substring(name.indexOf("+mc") + 3, name.length() - ".jar".length());
            Asset asset = new Asset(name, url, digest.substring("sha256:".length()));
            if (built.equals(minecraftVersion)) return asset;
            // Only the year-based versions (26.x) share a jar across patches.
            if (built.matches("[2-9]\\d\\.\\d+") && minecraftVersion.startsWith(built + ".")) patchMatch = asset;
        }
        if (patchMatch != null) return patchMatch;
        throw new IOException("The latest VantaBoost release has no build for Minecraft " + minecraftVersion + ".");
    }

    private static HttpRequest request(String url) {
        return HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMinutes(2))
                .header("User-Agent", "VantaLauncher").GET().build();
    }
}
