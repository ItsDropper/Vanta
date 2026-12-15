package dev.itsdropper.vanta.launcher.instance;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

class InstanceInstallationProgressTest {

    @Test
    void publishesEveryDetailUpdateWithinTheSameStage() throws Exception {
        List<InstanceInstallationProgress.Update> updates = new ArrayList<>();

        InstanceInstallationProgress.withListener(updates::add, () -> {
            InstanceInstallationProgress.report(
                    InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                    "Creating the instance directory.");
            InstanceInstallationProgress.report(
                    InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                    "Writing instance metadata.");
            InstanceInstallationProgress.report(
                    InstanceInstallationProgress.Stage.PREPARING_INSTANCE,
                    "Applying default settings.");
        });

        assertEquals(3, updates.size());
        assertEquals("Creating the instance directory.", updates.get(0).detail());
        assertEquals("Writing instance metadata.", updates.get(1).detail());
        assertEquals("Applying default settings.", updates.get(2).detail());
    }
}
