package dev.itsdropper.vanta.launcher.repair;

import dev.itsdropper.vanta.ui.views.RepairView;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepairCoordinatorTest {

    @Test
    void knownInstallationDamageUsesManagedRepair() {
        assertTrue(RepairCoordinator.shouldRepairManagedInstallation(List.of(
                new RepairView.RepairIssue("CORRUPT_LIBRARY", "Corrupt archive", "zip end header not found")
        )));
        assertTrue(RepairCoordinator.shouldRepairManagedInstallation(List.of(
                new RepairView.RepairIssue("MISSING_ASSET", "Asset missing", "asset index not found")
        )));
    }

    @Test
    void unrelatedFailuresDoNotTriggerPointlessReinstall() {
        for (String category : List.of("AUTHENTICATION", "GRAPHICS", "NETWORK",
                "DISK_SPACE", "PERMISSION", "MOD_MIXIN_FAILURE", "MOD_CRASH", "JVM_ARGUMENTS",
                "MOD_DEPENDENCY", "JAVA_RUNTIME", "JAVA_VERSION", "MINECRAFT_VERSION")) {
            assertFalse(RepairCoordinator.shouldRepairManagedInstallation(List.of(
                    new RepairView.RepairIssue(category, category, "Detected " + category)
            )), category);
        }
    }

    @Test
    void unknownFailureGetsNonDestructiveIntegrityPass() {
        assertTrue(RepairCoordinator.shouldRepairManagedInstallation(List.of(
                new RepairView.RepairIssue("GENERAL DIAGNOSTIC", "Unknown launch error", "No signature matched")
        )));
    }

    @Test
    void genericUnknownIssueDoesNotOverrideSpecificNonInstallationCause() {
        assertFalse(RepairCoordinator.shouldRepairManagedInstallation(List.of(
                new RepairView.RepairIssue("MOD_CRASH", "Mod crashed", "A mod failed during initialization"),
                new RepairView.RepairIssue("GENERAL DIAGNOSTIC", "Additional context", "No extra signature matched")
        )));
    }

    @Test
    void installationDamageStillAllowsRepairAlongsideOtherEvidence() {
        assertTrue(RepairCoordinator.shouldRepairManagedInstallation(List.of(
                new RepairView.RepairIssue("MOD_CRASH", "Mod crashed", "A mod failed during initialization"),
                new RepairView.RepairIssue("MISSING_LIBRARY", "Library missing", "A required managed library is absent")
        )));
    }

    @Test
    void automaticRepairPlanRunsMinecraftVersionFirstAndDeduplicatesDependencies() {
        var version = new RepairView.RepairIssue(
                "MINECRAFT_VERSION_CONFLICT", "Minecraft version conflict", "Requires 1.21.1",
                null, List.of(), "1.21.1");
        var dependency = new RepairView.RepairIssue(
                "MISSING DEPENDENCY", "Requires Fabric API", "Requires a compatible version",
                "fabric-api", List.of("0.116.0"));
        var duplicate = new RepairView.RepairIssue(
                "MISSING DEPENDENCY", "Requires Fabric API", "Same required version",
                "fabric-api", List.of("0.116.0"));

        List<RepairView.RepairIssue> plan =
                RepairCoordinator.planAutomaticRepairs(List.of(dependency, version, duplicate));

        assertEquals(2, plan.size());
        assertTrue(plan.get(0).canRepairMinecraftVersion());
        assertEquals("fabric-api", plan.get(1).repairProjectId());
    }

    @Test
    void automaticRepairPlanRejectsConflictingMinecraftTargets() {
        var first = new RepairView.RepairIssue(
                "MINECRAFT_VERSION_CONFLICT", "Requires 1.21.1", "",
                null, List.of(), "1.21.1");
        var second = new RepairView.RepairIssue(
                "MINECRAFT_VERSION_CONFLICT", "Requires 1.21.4", "",
                null, List.of(), "1.21.4");

        assertTrue(RepairCoordinator.planAutomaticRepairs(List.of(first, second)).isEmpty());
    }

    @Test
    void automaticRepairPlanDoesNotApplyConflictingConstraintsToSameProject() {
        var first = new RepairView.RepairIssue(
                "MISSING DEPENDENCY", "Requires API", "", "fabric-api", List.of("0.116.0"));
        var second = new RepairView.RepairIssue(
                "MISSING DEPENDENCY", "Requires API", "", "fabric-api", List.of("0.117.0"));
        var independent = new RepairView.RepairIssue(
                "MISSING DEPENDENCY", "Requires Sodium", "", "sodium", List.of("0.6.0"));

        List<RepairView.RepairIssue> plan =
                RepairCoordinator.planAutomaticRepairs(List.of(first, second, independent));

        assertEquals(1, plan.size());
        assertEquals("sodium", plan.getFirst().repairProjectId());
    }

    @Test
    void explicitUserRequestOverridesNonInstallationDiagnosis() {
        List<RepairView.RepairIssue> issues = List.of(
                new RepairView.RepairIssue("AUTHENTICATION", "Expired session", "Account token expired"),
                new RepairView.RepairIssue("GRAPHICS", "OpenGL failure", "Driver initialization failed")
        );

        assertFalse(RepairCoordinator.shouldRepairManagedInstallation(issues));
        assertTrue(RepairCoordinator.shouldRepairManagedInstallation(issues, true));
    }

    @Test
    void explicitUserRequestAlsoAllowsRepairForUnknownFailures() {
        assertTrue(RepairCoordinator.shouldRepairManagedInstallation(
                List.of(new RepairView.RepairIssue(
                        "UNKNOWN", "Unclassified failure", "No signature matched"
                )),
                true
        ));
    }

    @Test
    void emptyInputCanStillRunBaselineIntegrityPass() {
        assertTrue(RepairCoordinator.shouldRepairManagedInstallation(List.of()));
    }
}
