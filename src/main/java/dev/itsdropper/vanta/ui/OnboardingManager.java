package dev.itsdropper.vanta.ui;

/** Coordinates the launcher's first-run onboarding state. */
public final class OnboardingManager {

    private OnboardingManager() {
    }

    public static boolean shouldShow() {
        if (Boolean.getBoolean("vanta.debug.onboarding")) {
            return true;
        }
        return !LauncherSettings.isOnboardingCompleted();
    }

    public static void markCompleted() {
        LauncherSettings.markOnboardingCompleted();
    }
}
