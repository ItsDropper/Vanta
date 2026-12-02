package dev.itsdropper.vanta.launcher.service;

import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class ElyByAuthServiceTest {
    @Test
    void acceptsMinecraftVersionsSupportedByAuthlibInjector() {
        assertDoesNotThrow(() -> ElyByAuthService.requireSupportedMinecraftVersion("1.7.2"));
        assertDoesNotThrow(() -> ElyByAuthService.requireSupportedMinecraftVersion("1.21.11"));
        assertDoesNotThrow(() -> ElyByAuthService.requireSupportedMinecraftVersion("26.1.2"));
    }

    @Test
    void classifiesRateLimitsAndServerErrorsAsTransient() {
        assertTrue(ElyByAuthService.isTransientFailure(
                new ElyByAuthService.TransientAuthenticationException(429)));
        assertTrue(ElyByAuthService.isTransientFailure(
                new ElyByAuthService.TransientAuthenticationException(503)));
        assertFalse(ElyByAuthService.isTransientFailure(
                new IOException("Ely.by rejected the credentials.")));
    }

    @Test
    void rejectsVersionsUsingPreAuthlibAuthentication() {
        assertThrows(IOException.class,
                () -> ElyByAuthService.requireSupportedMinecraftVersion("1.7.1"));
        assertThrows(IOException.class,
                () -> ElyByAuthService.requireSupportedMinecraftVersion("1.6.4"));
        assertThrows(IOException.class,
                () -> ElyByAuthService.requireSupportedMinecraftVersion("b1.7.3"));
        assertThrows(IOException.class,
                () -> ElyByAuthService.requireSupportedMinecraftVersion(null));
    }
}
