package dev.itsdropper.vanta.launcher.service;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.itsdropper.vanta.launcher.MinecraftLocator;
import dev.itsdropper.vanta.launcher.account.Account;
import dev.itsdropper.vanta.launcher.account.ElyBySession;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;
import java.util.Base64;

/** Ely.by Yggdrasil authentication and verified authlib-injector provisioning. */
public final class ElyByAuthService {
    private static final String AUTH_SERVER = "https://authserver.ely.by";
    private static final String AGENT_URL =
            "https://github.com/yushijinhun/authlib-injector/releases/download/v1.2.8/authlib-injector-1.2.8.jar";
    private static final String AGENT_SHA256 =
            "9c7f4343e6c82034958ffb48c14a2cb0c85928be7283103ce17da00c6d5a7b10";
    private static final int AGENT_SIZE = 349_681;
    private static final HttpClient AUTH_HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final HttpClient DOWNLOAD_HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private ElyByAuthService() { }

    public static final class TransientAuthenticationException extends IOException {
        private final int statusCode;

        public TransientAuthenticationException(int statusCode) {
            super("Ely.by is temporarily unavailable (HTTP " + statusCode + ").");
            this.statusCode = statusCode;
        }

        public int statusCode() {
            return statusCode;
        }
    }

    public static boolean isTransientFailure(Throwable failure) {
        for (Throwable cause = failure; cause != null && cause.getCause() != cause; cause = cause.getCause()) {
            if (cause instanceof TransientAuthenticationException
                    || cause instanceof java.net.ConnectException
                    || cause instanceof java.net.UnknownHostException
                    || cause instanceof java.net.http.HttpTimeoutException
                    || cause instanceof java.io.InterruptedIOException) {
                return true;
            }
        }
        return false;
    }

    public static Account authenticate(String username, String password, String totp) throws Exception {
        if (username == null || username.isBlank() || username.length() > 320
                || password == null || password.isEmpty() || password.length() > 1024) {
            throw new IllegalArgumentException("Enter your Ely.by username/email and password.");
        }
        if (totp != null && !totp.isBlank() && !totp.matches("[0-9]{6,8}")) {
            throw new IllegalArgumentException("The Ely.by authenticator code must contain 6–8 digits.");
        }
        String clientToken = UUID.randomUUID().toString();
        JsonObject request = new JsonObject();
        request.addProperty("username", username.trim());
        request.addProperty("password", password + (totp == null || totp.isBlank() ? "" : ":" + totp.trim()));
        request.addProperty("clientToken", clientToken);
        request.addProperty("requestUser", true);
        return accountFromResponse(post("/auth/authenticate", request), clientToken);
    }

    public static Account refresh(Account account) throws Exception {
        if (account == null || !account.isElyBy() || account.getElyBySession() == null) {
            throw new IllegalArgumentException("A saved Ely.by session is required to refresh.");
        }
        JsonObject request = new JsonObject();
        request.addProperty("accessToken", account.getAccessToken());
        request.addProperty("clientToken", account.getElyBySession().clientToken());
        request.addProperty("requestUser", true);
        return accountFromResponse(post("/auth/refresh", request), account.getElyBySession().clientToken());
    }

    private static JsonObject post(String endpoint, JsonObject payload) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(AUTH_SERVER + endpoint))
                .timeout(Duration.ofSeconds(25))
                .header("Accept", "application/json")
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString()))
                .build();
        HttpResponse<String> response = AUTH_HTTP.send(request, HttpResponse.BodyHandlers.ofString());
        String body = response.body() == null ? "" : response.body();
        if (body.length() > 1_048_576) {
            throw new IOException("Ely.by returned an unexpectedly large authentication response.");
        }
        JsonObject json = null;
        try {
            if (!body.isBlank()) json = JsonParser.parseString(body).getAsJsonObject();
        } catch (RuntimeException malformed) {
            throw new IOException("Ely.by returned an invalid authentication response.", malformed);
        }
        if (response.statusCode() != 200) {
            if (response.statusCode() == 408 || response.statusCode() == 425
                    || response.statusCode() == 429 || response.statusCode() >= 500) {
                throw new TransientAuthenticationException(response.statusCode());
            }
            String message = json != null && json.has("errorMessage")
                    ? json.get("errorMessage").getAsString() : "HTTP " + response.statusCode();
            if (response.statusCode() == 401 && message.toLowerCase(java.util.Locale.ROOT).contains("two factor")) {
                throw new IOException("This Ely.by account requires two-factor authentication. Enter the current authenticator code and retry.");
            }
            if (response.statusCode() == 401 || response.statusCode() == 403) {
                throw new IOException("Ely.by rejected the credentials. Check the username, password and authenticator code.");
            }
            throw new IOException("Ely.by authentication failed: " + message);
        }
        if (json == null) throw new IOException("Ely.by returned an empty authentication response.");
        return json;
    }

    private static Account accountFromResponse(JsonObject response, String expectedClientToken) throws IOException {
        try {
            String accessToken = requiredString(response, "accessToken");
            String clientToken = requiredString(response, "clientToken");
            if (!expectedClientToken.equals(clientToken)) {
                throw new IOException("Ely.by returned a different client token than the one sent.");
            }
            JsonObject profile = response.has("selectedProfile") && response.get("selectedProfile").isJsonObject()
                    ? response.getAsJsonObject("selectedProfile") : null;
            if (profile == null) throw new IOException("Ely.by did not return a selected Minecraft profile.");
            String uuid = requiredString(profile, "id");
            String username = requiredString(profile, "name");
            long expiresAt = tokenExpiry(accessToken);
            return Account.elyBy(new ElyBySession(accessToken, clientToken, username, uuid, expiresAt));
        } catch (IllegalArgumentException | IllegalStateException malformed) {
            throw new IOException("Ely.by returned invalid Minecraft profile data.", malformed);
        }
    }

    private static String requiredString(JsonObject json, String key) throws IOException {
        if (!json.has(key) || json.get(key).isJsonNull() || !json.get(key).isJsonPrimitive()) {
            throw new IOException("Ely.by response is missing " + key + ".");
        }
        String value = json.get(key).getAsString();
        if (value.isBlank()) throw new IOException("Ely.by response contains an empty " + key + ".");
        return value;
    }

    private static long tokenExpiry(String token) {
        try {
            String[] parts = token.split("\\.");
            if (parts.length != 3) return 0L;
            JsonObject claims = JsonParser.parseString(new String(
                    Base64.getUrlDecoder().decode(parts[1]),
                    java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
            return claims.has("exp") ? claims.get("exp").getAsLong() : 0L;
        } catch (RuntimeException ignored) {
            return 0L;
        }
    }

    /** authlib-injector supports modern Authlib clients from Minecraft 1.7.2 onward. */
    public static void requireSupportedMinecraftVersion(String minecraftVersion) throws IOException {
        if (minecraftVersion == null) {
            throw new IOException("Ely.by authentication requires Minecraft 1.7.2 or newer.");
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("^(\\d+)\\.(\\d+)(?:\\.(\\d+))?")
                .matcher(minecraftVersion);
        if (!matcher.find()) {
            throw new IOException("Vanta cannot verify authlib-injector compatibility for Minecraft "
                    + minecraftVersion + ".");
        }
        try {
            int major = Integer.parseInt(matcher.group(1));
            int minor = Integer.parseInt(matcher.group(2));
            int patch = matcher.group(3) == null ? 0 : Integer.parseInt(matcher.group(3));
            if (major < 1 || (major == 1 && (minor < 7 || (minor == 7 && patch < 2)))) {
                throw new IOException("Ely.by authentication requires Minecraft 1.7.2 or newer. "
                        + "This version uses pre-Authlib authentication.");
            }
        } catch (NumberFormatException invalid) {
            throw new IOException("Vanta cannot verify authlib-injector compatibility for Minecraft "
                    + minecraftVersion + ".", invalid);
        }
    }

    /** Downloads the pinned upstream Java agent and verifies its release digest before use. */
    public static Path ensureAuthlibInjector() throws IOException, InterruptedException {
        Path vantaDirectory = MinecraftLocator.getVantaDirectory();
        Path runtimeDirectory = vantaDirectory.resolve("runtime");
        Files.createDirectories(runtimeDirectory);
        if (Files.isSymbolicLink(runtimeDirectory)
                || !Files.isDirectory(runtimeDirectory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Vanta runtime cache is not a regular directory.");
        }
        Path directory = runtimeDirectory.resolve("authlib-injector");
        Files.createDirectories(directory);
        if (Files.isSymbolicLink(directory) || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Authlib-injector cache is not a regular directory.");
        }
        Path target = directory.resolve("authlib-injector-1.2.8.jar");
        if (Files.isSymbolicLink(target)) throw new IOException("Authlib-injector cache file must not be a symbolic link.");
        if (Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) && hasExpectedDigest(target)) return target;
        Files.deleteIfExists(target);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(AGENT_URL))
                .timeout(Duration.ofSeconds(45))
                .header("Accept", "application/octet-stream")
                .GET().build();
        HttpResponse<byte[]> response = DOWNLOAD_HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
        byte[] bytes = response.body();
        if (response.statusCode() != 200 || bytes == null || bytes.length != AGENT_SIZE) {
            throw new IOException("Could not download the pinned authlib-injector 1.2.8 release.");
        }
        String digest = HexFormat.of().formatHex(sha256(bytes));
        if (!AGENT_SHA256.equals(digest)) {
            throw new IOException("The downloaded authlib-injector failed SHA-256 verification.");
        }

        Path temporary = directory.resolve(target.getFileName() + "." + UUID.randomUUID() + ".tmp");
        boolean moved = false;
        try {
            Files.write(temporary, bytes);
            if (!hasExpectedDigest(temporary)) throw new IOException("Staged authlib-injector failed verification.");
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        } finally {
            if (!moved) Files.deleteIfExists(temporary);
        }
        return target;
    }

    private static boolean hasExpectedDigest(Path file) throws IOException {
        if (Files.size(file) != AGENT_SIZE) return false;
        try (var input = Files.newInputStream(file)) {
            MessageDigest digest = sha256Digest();
            byte[] buffer = new byte[32 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
            return AGENT_SHA256.equals(HexFormat.of().formatHex(digest.digest()));
        }
    }

    private static byte[] sha256(byte[] bytes) {
        return sha256Digest().digest(bytes);
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable.", impossible);
        }
    }
}
