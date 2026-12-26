package dev.itsdropper.vanta.launcher.diagnostics;

import dev.itsdropper.vanta.launcher.diagnostics.BisectEngine.Outcome;
import dev.itsdropper.vanta.launcher.model.Instance;
import dev.itsdropper.vanta.launcher.repair.CrashCaseRepository;
import dev.itsdropper.vanta.launcher.repair.FailureCategory;
import dev.itsdropper.vanta.launcher.repair.RepairDiagnosticEngine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Coordinates crash-only automatic mod isolation using the existing persisted
 * bisect session. Only explicitly Vanta-managed mod files are candidates.
 */
public final class AutomaticModCrashRecovery {

    public enum Result {
        NONE,
        NEXT_TEST,
        CULPRIT_FOUND,
        NOT_A_MOD,
        INCONCLUSIVE,
        CANCELLED
    }

    private static final String MARKER_NAME = "automatic-mod-crash-recovery";
    private static final String LAST_ATTEMPT_NAME = "automatic-mod-crash-recovery-last-fingerprint";
    private static final String SUSPECTS_NAME = "automatic-mod-crash-recovery-suspects";
    private static final ModBisectService BISECT = new ModBisectService();

    private AutomaticModCrashRecovery() {
    }

    /**
     * Checks whether the evidence identifies a mod crash that can be offered
     * for managed-mod isolation. This method does not modify the instance.
     */
    public static boolean isEligibleCrash(Instance instance, String evidence) {
        if (instance == null || instance.getDirectory() == null
                || evidence == null || evidence.isBlank()
                || isActive(instance) || ModBisectService.hasSavedSearch(instance)) {
            return false;
        }
        return RepairDiagnosticEngine.diagnose(evidence).stream()
                .map(diagnosis -> diagnosis.category())
                .anyMatch(category -> category == FailureCategory.MOD_CRASH
                        || category == FailureCategory.MOD_MIXIN_FAILURE
                        || category == FailureCategory.MOD_CONFLICT
                        || category == FailureCategory.DUPLICATE_MOD);
    }

    /**
     * Starts isolation only after the caller's permission policy has authorized it.
     * The session switches only files present in Vanta's install registry.
     */
    public static boolean startForCrash(Instance instance, String evidence) throws IOException {
        if (instance == null || instance.getDirectory() == null
                || evidence == null || evidence.isBlank()) {
            return false;
        }
        String fingerprint = CrashCaseRepository.fingerprint(CrashCaseRepository.sanitize(evidence));
        boolean modCrash = RepairDiagnosticEngine.diagnose(evidence).stream()
                .map(diagnosis -> diagnosis.category())
                .anyMatch(category -> category == FailureCategory.MOD_CRASH
                        || category == FailureCategory.MOD_MIXIN_FAILURE
                        || category == FailureCategory.MOD_CONFLICT
                        || category == FailureCategory.DUPLICATE_MOD);
        Path marker = markerFor(instance);
        Path lastAttempt = lastAttemptFor(instance);
        if (!modCrash || isActive(instance) || ModBisectService.hasSavedSearch(instance)
                || Files.isSymbolicLink(lastAttempt)
                || (Files.isRegularFile(lastAttempt)
                && fingerprint.equals(Files.readString(lastAttempt).trim()))) {
            return false;
        }

        var session = BISECT.startManaged(instance);
        if (session.isEmpty()) {
            return false;
        }

        try {
            Files.createDirectories(marker.getParent());
            Path markerTemporary = marker.resolveSibling(marker.getFileName() + ".tmp");
            Path attemptTemporary = lastAttempt.resolveSibling(lastAttempt.getFileName() + ".tmp");
            Files.writeString(markerTemporary, "Vanta-managed mod crash recovery");
            Files.writeString(attemptTemporary, fingerprint);
            try {
                Files.move(markerTemporary, marker, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(markerTemporary, marker);
            }
            try {
                Files.move(attemptTemporary, lastAttempt, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(attemptTemporary, lastAttempt, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException failure) {
            try {
                session.get().stop();
                Files.deleteIfExists(marker);
            } catch (IOException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        }
    }

    /**
     * Stable client-side signal emitted after Minecraft has initialized its audio engine.
     * It is used only as the start of a stability window, never as immediate proof of success.
     */
    public static boolean isSuccessfulClientStartupLine(String line) {
        return line != null && line.toLowerCase(java.util.Locale.ROOT).contains("sound engine started");
    }

    public static boolean isActive(Instance instance) {
        if (instance == null || instance.getDirectory() == null) {
            return false;
        }
        Path marker = markerFor(instance);
        return !Files.isSymbolicLink(marker) && Files.isRegularFile(marker);
    }

    /**
     * Records the completed test. A non-zero exit means the crash reproduced;
     * a normal exit means this crash did not reproduce in that test.
     */
    public static Result recordExit(Instance instance, int exitCode, boolean intentionalClose,
                                   String diagnosticEvidence) throws IOException {
        return recordExit(instance, exitCode, intentionalClose, diagnosticEvidence, false);
    }

    /**
     * Records a completed test. A verified client startup is a passing test even
     * when Vanta terminates the test process itself after the stability window.
     */
    public static Result recordExit(Instance instance, int exitCode, boolean intentionalClose,
                                   String diagnosticEvidence, boolean successfulStartup) throws IOException {
        if (!isActive(instance)) {
            return Result.NONE;
        }

        var session = BISECT.resume(instance);
        if (session.isEmpty()) {
            throw new IOException("The automatic mod recovery marker exists, but its saved search is missing.");
        }

        if (intentionalClose) {
            session.get().stop();
            Files.deleteIfExists(markerFor(instance));
            return Result.CANCELLED;
        }

        if (exitCode != 0 && !successfulStartup) {
            boolean sameModCrash = diagnosticEvidence != null
                    && RepairDiagnosticEngine.diagnose(diagnosticEvidence).stream()
                    .map(diagnosis -> diagnosis.category())
                    .anyMatch(category -> category == FailureCategory.MOD_CRASH
                            || category == FailureCategory.MOD_MIXIN_FAILURE
                            || category == FailureCategory.MOD_CONFLICT
                            || category == FailureCategory.DUPLICATE_MOD);
            if (!sameModCrash) {
                session.get().stop();
                Files.deleteIfExists(markerFor(instance));
                return Result.INCONCLUSIVE;
            }
        }

        session.get().answer(successfulStartup || exitCode == 0 ? Outcome.FINE : Outcome.PROBLEM);
        if (!session.get().engine().isFinished()) {
            return Result.NEXT_TEST;
        }

        if (session.get().engine().status() == BisectEngine.Status.FOUND) {
            // Every mod goes back on. The repair then tries other releases of the suspects.
            var suspects = session.get().culpritFilenames();
            session.get().stop();
            Files.write(suspectsFor(instance), suspects);
            Files.deleteIfExists(markerFor(instance));
            return Result.CULPRIT_FOUND;
        }

        session.get().stop();
        Files.deleteIfExists(markerFor(instance));
        return Result.NOT_A_MOD;
    }

    /** File names of the mods the last finished search blamed; forgotten once read. */
    public static java.util.List<String> takeSuspects(Instance instance) throws IOException {
        Path file = suspectsFor(instance);
        if (!Files.isRegularFile(file)) return java.util.List.of();
        java.util.List<String> suspects = Files.readAllLines(file);
        Files.delete(file);
        return suspects;
    }

    /** Restores all mods and abandons an interrupted automatic recovery. */
    public static void cancel(Instance instance) throws IOException {
        if (instance == null || instance.getDirectory() == null) {
            return;
        }
        var session = BISECT.resume(instance);
        if (session.isPresent()) {
            session.get().stop();
        }
        Files.deleteIfExists(markerFor(instance));
    }

    private static Path markerFor(Instance instance) {
        return instance.getDirectory().resolve(".vanta").resolve(MARKER_NAME);
    }

    private static Path suspectsFor(Instance instance) {
        return instance.getDirectory().resolve(".vanta").resolve(SUSPECTS_NAME);
    }

    private static Path lastAttemptFor(Instance instance) {
        return instance.getDirectory().resolve(".vanta").resolve(LAST_ATTEMPT_NAME);
    }
}
