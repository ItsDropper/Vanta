package dev.itsdropper.vanta.launcher.account;

import java.util.UUID;

/** Encrypted, refreshable Yggdrasil session issued by Ely.by. */
public record ElyBySession(
        String accessToken,
        String clientToken,
        String username,
        String uuid,
        long expiresAtEpochSeconds
) {
    public ElyBySession {
        if (accessToken == null || accessToken.isBlank() || accessToken.length() > 16_384) {
            throw new IllegalArgumentException("Ely.by access token is missing or invalid.");
        }
        if (clientToken == null || !clientToken.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            throw new IllegalArgumentException("Ely.by client token is invalid.");
        }
        if (username == null || !username.matches("[A-Za-z0-9_]{3,16}")) {
            throw new IllegalArgumentException("Ely.by returned an invalid Minecraft username.");
        }
        if (uuid == null || !uuid.matches("(?i)[0-9a-f]{32}")) {
            throw new IllegalArgumentException("Ely.by returned an invalid Minecraft profile UUID.");
        }
        uuid = UUID.fromString(uuid.substring(0, 8) + "-" + uuid.substring(8, 12) + "-"
                + uuid.substring(12, 16) + "-" + uuid.substring(16, 20) + "-" + uuid.substring(20)).toString();
        if (expiresAtEpochSeconds < 0) {
            throw new IllegalArgumentException("Ely.by token expiry is invalid.");
        }
    }

    public boolean expiresWithin(long seconds) {
        return expiresAtEpochSeconds > 0
                && expiresAtEpochSeconds <= System.currentTimeMillis() / 1000L + seconds;
    }
}
