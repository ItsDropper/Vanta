package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.launcher.account.Account;
import dev.itsdropper.vanta.launcher.account.ElyBySession;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AccountServiceHealthTest {

    @Test
    void startsWithExplicitNoAccountState() {
        try (AccountService service = new AccountService()) {
            assertEquals(AccountService.SessionHealth.NO_ACCOUNT, service.getSessionHealth());
            assertEquals("No Minecraft account is selected.", service.getSessionHealthMessage());
        }
    }

    @Test
    void explicitRefreshWithoutAnAccountFailsWithoutChangingHealth() {
        try (AccountService service = new AccountService()) {
            assertThrows(IllegalStateException.class, service::refreshSessionNow);
            assertEquals(AccountService.SessionHealth.NO_ACCOUNT, service.getSessionHealth());
        }
    }

    @Test
    void schedulesElyByRefreshOnlyWhenItsJwtIsNearExpiry() {
        long now = System.currentTimeMillis() / 1000L;
        Account expiring = Account.elyBy(new ElyBySession("token",
                "123e4567-e89b-12d3-a456-426614174000", "ElyPlayer",
                "123e4567e89b12d3a456426614174000", now + 120));
        Account valid = Account.elyBy(new ElyBySession("token",
                "123e4567-e89b-12d3-a456-426614174000", "ElyPlayer",
                "123e4567e89b12d3a456426614174000", now + 3600));

        assertTrue(AccountService.isSessionRefreshDue(expiring));
        assertFalse(AccountService.isSessionRefreshDue(valid));
        assertFalse(AccountService.isSessionRefreshDue(Account.offline("LocalPlayer")));
    }

    @Test
    void closingServicePublishesClosedHealth() {
        AccountService service = new AccountService();
        service.close();
        assertEquals(AccountService.SessionHealth.CLOSED, service.getSessionHealth());
    }
}
