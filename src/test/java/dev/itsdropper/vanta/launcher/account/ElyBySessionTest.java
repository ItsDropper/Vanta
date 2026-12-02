package dev.itsdropper.vanta.launcher.account;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ElyBySessionTest {
    @Test
    void normalizesYggdrasilProfileUuidAndExposesLaunchIdentity() {
        ElyBySession session = new ElyBySession(
                "opaque-access-token",
                "123e4567-e89b-12d3-a456-426614174000",
                "ElyPlayer",
                "123e4567e89b12d3a456426614174000",
                4_000_000_000L);
        Account account = Account.elyBy(session);

        assertTrue(account.isElyBy());
        assertFalse(account.isMicrosoft());
        assertFalse(account.isOffline());
        assertNull(account.getSession());
        assertEquals("ElyPlayer", account.getUsername());
        assertEquals("123e4567-e89b-12d3-a456-426614174000", account.getUuid());
        assertEquals("opaque-access-token", account.getAccessToken());
        assertEquals("mojang", account.getUserType());
    }

    @Test
    void rejectsMalformedProfileAndClientIdentity() {
        assertThrows(IllegalArgumentException.class, () -> new ElyBySession(
                "token", "not-a-uuid", "ElyPlayer", "123e4567e89b12d3a456426614174000", 0));
        assertThrows(IllegalArgumentException.class, () -> new ElyBySession(
                "token", "123e4567-e89b-12d3-a456-426614174000", "invalid name",
                "123e4567e89b12d3a456426614174000", 0));
        assertThrows(IllegalArgumentException.class, () -> new ElyBySession(
                "token", "123e4567-e89b-12d3-a456-426614174000", "ElyPlayer",
                "not-a-profile-uuid", 0));
        assertThrows(IllegalArgumentException.class, () -> new ElyBySession(
                "", "123e4567-e89b-12d3-a456-426614174000", "ElyPlayer",
                "123e4567e89b12d3a456426614174000", 0));
    }

    @Test
    void detectsTokensApproachingTheirJwtExpiry() {
        long now = System.currentTimeMillis() / 1000L;
        ElyBySession soon = new ElyBySession("token",
                "123e4567-e89b-12d3-a456-426614174000", "ElyPlayer",
                "123e4567e89b12d3a456426614174000", now + 120);
        ElyBySession later = new ElyBySession("token",
                "123e4567-e89b-12d3-a456-426614174000", "ElyPlayer",
                "123e4567e89b12d3a456426614174000", now + 3600);
        ElyBySession unknown = new ElyBySession("token",
                "123e4567-e89b-12d3-a456-426614174000", "ElyPlayer",
                "123e4567e89b12d3a456426614174000", 0);

        assertTrue(soon.expiresWithin(300));
        assertFalse(later.expiresWithin(300));
        assertFalse(unknown.expiresWithin(300));
    }
}
