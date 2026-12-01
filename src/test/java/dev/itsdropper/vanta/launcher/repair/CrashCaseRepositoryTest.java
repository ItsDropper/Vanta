package dev.itsdropper.vanta.launcher.repair;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CrashCaseRepositoryTest {
    @TempDir Path temporaryDirectory;

    @Test
    void storesOnlySanitizedCasesAndGroupsDuplicates() throws Exception {
        Path store = temporaryDirectory.resolve("cases.json");
        CrashCaseRepository repository = new CrashCaseRepository(store);
        String log = "java.lang.RuntimeException: failed for user.name=Alice "
                + "at C:\\Users\\Alice\\AppData\\Vanta\\launcher.log "
                + "access_token=secret-value from 192.168.1.22";

        var first = repository.recordForReview(log, FailureCategory.MOD_CRASH);
        var duplicate = repository.recordForReview(log, FailureCategory.MOD_CRASH);

        assertEquals(first.id(), duplicate.id());
        assertEquals(2, duplicate.occurrences());
        assertFalse(duplicate.sanitizedLog().contains("Alice"));
        assertFalse(duplicate.sanitizedLog().contains("secret-value"));
        assertFalse(duplicate.sanitizedLog().contains("192.168.1.22"));
        assertEquals(1, repository.pendingCount());
        assertTrue(Files.exists(store));
    }

    @Test
    void onlyConfirmedCasesAreExportedAsTrainingRows() throws Exception {
        CrashCaseRepository repository = new CrashCaseRepository(temporaryDirectory.resolve("cases.json"));
        var pending = repository.recordForReview(
                "org.spongepowered.asm.mixin.transformer.throwables.MixinApplyError target method missing",
                FailureCategory.MOD_CRASH);
        var rejected = repository.recordForReview(
                "java.lang.IllegalStateException: unrelated application text",
                FailureCategory.UNKNOWN);
        repository.confirm(pending.id(), FailureCategory.MOD_MIXIN_FAILURE, "Update the incompatible mixin mod and verify the target method exists.");
        repository.reject(rejected.id());

        Path export = temporaryDirectory.resolve("reviewed-cases.tsv");
        assertEquals(1, repository.exportConfirmedCorpus(export));
        String content = Files.readString(export);
        assertTrue(content.startsWith("# Reviewed Vanta crash cases"));
        assertTrue(content.contains("MOD_MIXIN_FAILURE\t"));
        assertFalse(content.contains("UNKNOWN\t"));
    }

    @Test
    void verifiedFixesAreSanitizedAndExportedSeparately() throws Exception {
        CrashCaseRepository repository = new CrashCaseRepository(temporaryDirectory.resolve("cases.json"));
        var item = repository.recordForReview(
                "java.lang.IllegalStateException: mod startup failure for user.name=Alice", null);
        var confirmed = repository.confirm(item.id(), FailureCategory.MOD_CRASH,
                "Removed the incompatible mod from C:\\Users\\Alice\\AppData\\Vanta\\instances.");
        assertFalse(confirmed.verifiedFix().contains("Alice"));
        Path export = temporaryDirectory.resolve("verified-fixes.json");
        assertEquals(1, repository.exportVerifiedFixes(export));
        String json = Files.readString(export);
        assertTrue(json.contains("MOD_CRASH"));
        assertTrue(json.contains("Removed the incompatible mod"));
        assertFalse(json.contains("Alice"));
    }

    @Test
    void confirmedLabelsCanBeCorrectedAndRejectedCasesCanBeReopened() throws Exception {
        CrashCaseRepository repository = new CrashCaseRepository(temporaryDirectory.resolve("cases.json"));
        var confirmed = repository.recordForReview("java.lang.IllegalStateException: wrong cause", null);
        repository.confirm(confirmed.id(), FailureCategory.MOD_CRASH, "Initial fix note.");
        var corrected = repository.correctConfirmed(
                confirmed.id(), FailureCategory.MOD_DEPENDENCY, "Corrected dependency resolution steps.");
        assertEquals(FailureCategory.MOD_DEPENDENCY, corrected.confirmedCategory());
        assertEquals("Corrected dependency resolution steps.", corrected.verifiedFix());

        var rejected = repository.recordForReview("java.lang.IllegalArgumentException: second case", null);
        repository.reject(rejected.id());
        var reopened = repository.reopenRejected(rejected.id());
        assertEquals(CrashCaseRepository.ReviewStatus.PENDING, reopened.status());
        assertNull(reopened.confirmedCategory());
        assertThrows(IllegalStateException.class,
                () -> repository.reopenRejected(reopened.id()));
        assertThrows(IllegalStateException.class,
                () -> repository.correctConfirmed(reopened.id(), FailureCategory.MOD_CRASH, ""));
    }

    @Test
    void confirmedCasesMatchOnlyTheSameSanitizedCrashFingerprint() throws Exception {
        CrashCaseRepository repository = new CrashCaseRepository(temporaryDirectory.resolve("cases.json"));
        String log = "java.lang.IllegalStateException: renderer initialization failed";
        var pending = repository.recordForReview(log, FailureCategory.UNKNOWN);

        assertNull(repository.findConfirmedCase(log));
        repository.confirm(pending.id(), FailureCategory.GRAPHICS,
                "Update the graphics driver and verify the selected renderer.");

        var matched = repository.findConfirmedCase(log);
        assertNotNull(matched);
        assertEquals(FailureCategory.GRAPHICS, matched.confirmedCategory());
        assertEquals("Update the graphics driver and verify the selected renderer.", matched.verifiedFix());
        assertNull(repository.findConfirmedCase(log + "\nCaused by: different root cause"));
    }

    @Test
    void verifiedFixLookupIsCategoryScopedAndBounded() throws Exception {
        CrashCaseRepository repository = new CrashCaseRepository(temporaryDirectory.resolve("cases.json"));
        var modCrash = repository.recordForReview("java.lang.IllegalStateException: mod startup crash", null);
        var mixin = repository.recordForReview("org.spongepowered.asm.mixin.MixinApplyError: target mismatch", null);
        repository.confirm(modCrash.id(), FailureCategory.MOD_CRASH, "Remove the incompatible mod.");
        repository.confirm(mixin.id(), FailureCategory.MOD_MIXIN_FAILURE, "Update the mod targeting the changed method.");

        var results = repository.findVerifiedFixes(FailureCategory.MOD_CRASH, 100);
        assertEquals(1, results.size());
        assertEquals(FailureCategory.MOD_CRASH, results.getFirst().category());
        assertEquals("Remove the incompatible mod.", results.getFirst().verifiedFix());
        assertTrue(repository.findVerifiedFixes(FailureCategory.UNKNOWN, 10).isEmpty());
        assertTrue(repository.findVerifiedFixes(FailureCategory.MOD_CRASH, 0).isEmpty());
    }

    @Test
    void readsPreviousStoreSchemaAndUpgradesOnNextWrite() throws Exception {
        Path store = temporaryDirectory.resolve("cases.json");
        String legacy = """
                {"schemaVersion":1,"cases":[{
                  "id":"legacy-case","createdAtEpochMillis":1,
                  "fingerprint":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                  "status":"PENDING","proposedCategory":null,"confirmedCategory":null,
                  "occurrences":1,"sanitizedLog":"java.lang.IllegalStateException: legacy"
                }]}
                """;
        Files.writeString(store, legacy);
        CrashCaseRepository repository = new CrashCaseRepository(store);
        var item = repository.listCases().getFirst();
        assertEquals("", item.verifiedFix());
        repository.confirm(item.id(), FailureCategory.MOD_CRASH, "Verified safe fix.");
        assertTrue(Files.readString(store).contains("\"schemaVersion\" : 2"));
    }

    @Test
    void rejectsInvalidTransitionsAndUnknownLabels() throws Exception {
        CrashCaseRepository repository = new CrashCaseRepository(temporaryDirectory.resolve("cases.json"));
        var item = repository.recordForReview("java.lang.IllegalStateException: broken startup", null);
        assertThrows(IllegalArgumentException.class,
                () -> repository.confirm(item.id(), FailureCategory.UNKNOWN));
        repository.reject(item.id());
        assertThrows(IllegalStateException.class,
                () -> repository.confirm(item.id(), FailureCategory.MOD_CRASH));
        assertThrows(IllegalArgumentException.class,
                () -> repository.reject("missing"));
    }

    @Test
    void rejectsOversizedImportsAndCorruptStores() throws Exception {
        CrashCaseRepository repository = new CrashCaseRepository(temporaryDirectory.resolve("cases.json"));
        Path oversized = temporaryDirectory.resolve("large.log");
        Files.write(oversized, new byte[2 * 1024 * 1024 + 1]);
        assertThrows(IOException.class, () -> repository.importLog(oversized));

        Path corrupt = temporaryDirectory.resolve("corrupt.json");
        Files.writeString(corrupt, "{not-json");
        assertThrows(IOException.class, () -> new CrashCaseRepository(corrupt).listCases());
    }

    @Test
    void concurrentRepositoryInstancesDoNotLoseUpdates() throws Exception {
        Path store = temporaryDirectory.resolve("concurrent.json");
        var workers = java.util.concurrent.Executors.newFixedThreadPool(8);
        try {
            List<java.util.concurrent.Future<?>> writes = new java.util.ArrayList<>();
            for (int i = 0; i < 48; i++) {
                int index = i;
                writes.add(workers.submit(() -> {
                    try {
                        new CrashCaseRepository(store).recordForReview(
                                "java.lang.IllegalStateException: distinct failure case " + index, null);
                    } catch (IOException failure) {
                        throw new java.util.concurrent.CompletionException(failure);
                    }
                }));
            }
            for (var write : writes) write.get();
            assertEquals(48, new CrashCaseRepository(store).listCases().size());
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void localStoreUsesOwnerOnlyPosixPermissionsWhereSupported() throws Exception {
        Path store = temporaryDirectory.resolve("private-review").resolve("cases.json");
        new CrashCaseRepository(store).recordForReview("java.lang.IllegalStateException: private case", null);
        try {
            assertEquals(java.util.Set.of(
                            java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                            java.nio.file.attribute.PosixFilePermission.OWNER_WRITE),
                    Files.getPosixFilePermissions(store));
            assertEquals(java.util.Set.of(
                            java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                            java.nio.file.attribute.PosixFilePermission.OWNER_WRITE,
                            java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE),
                    Files.getPosixFilePermissions(store.getParent()));
        } catch (UnsupportedOperationException unsupported) {
            // Windows uses inherited NTFS ACLs rather than POSIX mode bits.
        }
    }

    @Test
    void exportCannotOverwriteItsOwnReviewDatabase() throws Exception {
        Path store = temporaryDirectory.resolve("cases.json");
        CrashCaseRepository repository = new CrashCaseRepository(store);
        var item = repository.recordForReview("java.lang.IllegalStateException: broken", null);
        repository.confirm(item.id(), FailureCategory.MOD_CRASH);
        assertThrows(IOException.class, () -> repository.exportConfirmedCorpus(store));
        assertEquals(1, repository.listCases().size());
    }

    @Test
    void fingerprintIgnoresTimestampNoiseButPreservesDifferentCauses() {
        String a = CrashCaseRepository.sanitize("2026-11-11 10:00:00 java.lang.IllegalStateException: broken");
        String b = CrashCaseRepository.sanitize("2026-11-12 11:30:00 java.lang.IllegalStateException: broken");
        String c = CrashCaseRepository.sanitize("2026-11-12 11:30:00 java.lang.IllegalArgumentException: broken");
        assertEquals(CrashCaseRepository.fingerprint(a), CrashCaseRepository.fingerprint(b));
        assertNotEquals(CrashCaseRepository.fingerprint(a), CrashCaseRepository.fingerprint(c));
    }

    @Test
    void largeLogsRetainBothBeginningAndRootCauseTail() {
        String source = "HEADER_MARKER\n".repeat(12_000)
                + "Caused by: TailRootCauseMarker";
        String sanitized = CrashCaseRepository.sanitize(source);
        assertTrue(sanitized.length() <= 96 * 1024);
        assertTrue(sanitized.contains("HEADER_MARKER"));
        assertTrue(sanitized.contains("TailRootCauseMarker"));
        assertTrue(sanitized.contains("\n"));
    }

    @Test
    void importNeverMutatesTheSourceCrashLog() throws Exception {
        Path source = temporaryDirectory.resolve("latest.log");
        String original = "java.lang.IllegalStateException: user.name=Alice failed";
        Files.writeString(source, original);
        new CrashCaseRepository(temporaryDirectory.resolve("cases.json")).importLog(source);
        assertEquals(original, Files.readString(source));
    }

    @Test
    void sanitizerRedactsTokensIpsUuidsPathsAndEmailAddresses() {
        String sanitized = CrashCaseRepository.sanitize(
                "token=abc123 uuid=123e4567-e89b-12d3-a456-426614174000 "
                        + "192.168.0.1 dev@example.com 2001:db8:85a3::8a2e:370:7334 "
                        + "00:1A:2B:3C:4D:5E /home/alice/.minecraft/logs/latest.log");
        assertFalse(sanitized.contains("abc123"));
        assertFalse(sanitized.contains("123e4567"));
        assertFalse(sanitized.contains("192.168.0.1"));
        assertFalse(sanitized.contains("dev@example.com"));
        assertFalse(sanitized.contains("/home/alice"));
        assertFalse(sanitized.contains("2001:db8"));
        assertFalse(sanitized.contains("00:1A:2B:3C:4D:5E"));
    }
}
