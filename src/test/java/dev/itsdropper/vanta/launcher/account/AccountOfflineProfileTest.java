package dev.itsdropper.vanta.launcher.account;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class AccountOfflineProfileTest {
    @Test
    void createsTheStandardDeterministicOfflinePlayerUuid() {
        Account account = Account.offline("Dropper_14");
        String expected = UUID.nameUUIDFromBytes(
                "OfflinePlayer:Dropper_14".getBytes(StandardCharsets.UTF_8)).toString();
        assertTrue(account.isOffline());
        assertFalse(account.isMicrosoft());
        assertEquals(expected, account.getUuid());
        assertEquals("Dropper_14", account.getUsername());
    }

    @Test
    void exposesLegacyLaunchCredentialsWithoutPretendingToHaveAMicrosoftToken() {
        Account account = Account.offline("OfflineUser");
        assertNull(account.getSession());
        assertNull(account.getAccessToken());
        assertEquals("0", account.getAccessTokenForLaunch());
        assertEquals("legacy", account.getUserType());
    }

    @Test
    void rejectsInvalidMinecraftUsernames() {
        assertThrows(IllegalArgumentException.class, () -> Account.offline("ab"));
        assertThrows(IllegalArgumentException.class, () -> Account.offline("name with spaces"));
        assertThrows(IllegalArgumentException.class, () -> Account.offline("username-that-is-too-long"));
        assertThrows(IllegalArgumentException.class, () -> Account.offline(null));
    }
}
