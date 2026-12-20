package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.launcher.auth.AuthManager;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.UnknownHostException;

import static org.junit.jupiter.api.Assertions.*;

class LaunchFailureTest {
    @Test
    void networkFailureIsReportedAsOfflineAndNotRepaired() {
        Exception failure = new IOException("download failed", new UnknownHostException("piston-meta.mojang.com"));
        LaunchFailure result = LaunchFailure.classifyPreLaunch(failure, "details");
        assertNotNull(result);
        assertEquals(LaunchFailure.OFFLINE_TITLE, result.title());
        assertTrue(result.isExternalCause());
    }

    @Test
    void cancelledSignInIsReportedAsCancelled() {
        LaunchFailure result = LaunchFailure.classifyPreLaunch(
                new AuthManager.LoginCancelledException(new InterruptedException()), "details");
        assertNotNull(result);
        assertEquals(LaunchFailure.SIGN_IN_CANCELLED_TITLE, result.title());
        assertTrue(result.isExternalCause());
    }

    @Test
    void otherFailuresStayOnTheRepairPath() {
        assertNull(LaunchFailure.classifyPreLaunch(new IOException("corrupt library"), "details"));
        assertFalse(new LaunchFailure("Minecraft could not be started", "x", "y").isExternalCause());
    }
}
