package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.launcher.auth.AuthManager;

public record LaunchFailure(
        String title,
        String description,
        String details
) {
    public static final String SECURITY_BLOCKED_TITLE = "Launch blocked by security policy";
    public static final String OFFLINE_TITLE = "Can't reach the internet";
    public static final String SIGN_IN_CANCELLED_TITLE = "Sign-in was cancelled";

    /**
     * Failures that have a simple cause outside the instance. They are shown as a plain message with a next
     * step instead of the repair flow, because repairing game files cannot fix them.
     */
    public boolean isExternalCause() {
        return SECURITY_BLOCKED_TITLE.equals(title)
                || OFFLINE_TITLE.equals(title)
                || SIGN_IN_CANCELLED_TITLE.equals(title);
    }

    /** A plain-language failure for a launch that stopped before Minecraft started, or null if none applies. */
    public static LaunchFailure classifyPreLaunch(Throwable failure, String details) {
        if (failure == null) return null;
        for (Throwable cause = failure; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof AuthManager.LoginCancelledException) {
                return new LaunchFailure(SIGN_IN_CANCELLED_TITLE,
                        "Minecraft needs you to sign in with Microsoft before it can start. "
                                + "Press Play again to get a new sign-in code.", details);
            }
        }
        if (AuthManager.isTransientFailure(failure)) {
            return new LaunchFailure(OFFLINE_TITLE,
                    "Vanta couldn't reach Mojang or Microsoft. Check your internet connection and press Play "
                            + "again. Your instance and files were not changed.", details);
        }
        return null;
    }
}
