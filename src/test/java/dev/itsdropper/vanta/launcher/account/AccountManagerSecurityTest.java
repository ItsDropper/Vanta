package dev.itsdropper.vanta.launcher.account;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class AccountManagerSecurityTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void acceptsCanonicalMinecraftUuidAndNormalizesCase() {
        assertEquals(
                "123e4567-e89b-12d3-a456-426614174000",
                AccountManager.normalizeAccountId("123E4567-E89B-12D3-A456-426614174000")
        );
    }

    @Test
    void rejectsPathTraversalAndNonCanonicalIdentifiers() {
        assertThrows(IllegalArgumentException.class,
                () -> AccountManager.normalizeAccountId("../../outside"));
        assertThrows(IllegalArgumentException.class,
                () -> AccountManager.normalizeAccountId("123e4567e89b12d3a456426614174000"));
        assertThrows(IllegalArgumentException.class,
                () -> AccountManager.normalizeAccountId(null));
    }

    @Test
    void activeAccountSetterRejectsInvalidIdentifierBeforeWriting() {
        assertThrows(IllegalArgumentException.class,
                () -> AccountManager.setActiveAccount("../account"));
    }
    @Test
    void loadsOfflineAccountMetadataWithoutCredentialVaultEntries() throws Exception {
        Account expected = Account.offline("LocalPlayer");
        Path file = temporaryDirectory.resolve(expected.getUuid() + ".json");
        Files.writeString(file, """
                {
                  "version": 2,
                  "type": "offline",
                  "username": "LocalPlayer",
                  "uuid": "%s"
                }
                """.formatted(expected.getUuid()));

        Account loaded = AccountManager.loadAccountFile(file);
        assertTrue(loaded.isOffline());
        assertEquals(expected.getUuid(), loaded.getUuid());
        assertEquals(expected.getUsername(), loaded.getUsername());
        assertNull(loaded.getAccessToken());
    }

    @Test
    void rejectsOfflineAccountMetadataWithMismatchedUuid() throws Exception {
        Path file = temporaryDirectory.resolve("offline.json");
        Files.writeString(file, """
                {
                  "version": 2,
                  "type": "offline",
                  "username": "LocalPlayer",
                  "uuid": "123e4567-e89b-12d3-a456-426614174000"
                }
                """);

        assertThrows(java.io.IOException.class, () -> AccountManager.loadAccountFile(file));
    }

}
