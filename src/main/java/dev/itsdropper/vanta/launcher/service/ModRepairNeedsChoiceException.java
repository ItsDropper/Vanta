package dev.itsdropper.vanta.launcher.service;

import java.io.IOException;

/** The repair can only go ahead if the player agrees to turn a mod off. */
public final class ModRepairNeedsChoiceException extends IOException {
    private final String projectId;
    private final String blockingProjectId;

    ModRepairNeedsChoiceException(String projectId, String blockingProjectId, Throwable cause) {
        super("No version of every mod works together while " + blockingProjectId + " is enabled.", cause);
        this.projectId = projectId;
        this.blockingProjectId = blockingProjectId;
    }

    public String projectId() {
        return projectId;
    }

    public String blockingProjectId() {
        return blockingProjectId;
    }
}
