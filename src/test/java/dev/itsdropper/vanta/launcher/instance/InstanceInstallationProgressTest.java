package dev.itsdropper.vanta.launcher.instance;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class InstanceInstallationProgressTest {

    @Test
    void publishesChangedDetailsWithinTheSameStageButSuppressesExactDuplicates() throws Exception {
        List<InstanceInstallationProgress.Update> updates = new ArrayList<>();

        InstanceInstallationProgress.withListener(updates::add, () -> {
            InstanceInstallationProgress.report(
                    InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                    "Creating the instance directory.");
            InstanceInstallationProgress.report(
                    InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                    "Writing the initial configuration.");
            InstanceInstallationProgress.report(
                    InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                    "Writing the initial configuration.");
        });

        assertEquals(2, updates.size());
        assertEquals("Creating the instance directory.", updates.get(0).detail());
        assertEquals("Writing the initial configuration.", updates.get(1).detail());
    }
}
