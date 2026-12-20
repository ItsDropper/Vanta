package dev.itsdropper.vanta.launcher.instance;

import dev.itsdropper.vanta.ui.components.NotificationManager;

import java.util.Objects;
import java.util.function.Consumer;

/** Thread-scoped progress events from the real instance installation pipeline. */
public final class InstanceInstallationProgress {
    public enum Stage {
        RESOLVING_VERSION,
        PREPARING_INSTANCE,
        INSTALLING_GAME_FILES,
        INSTALLING_LOADER,
        FINALIZING
    }

    public record Update(Stage stage, String detail) {}

    @FunctionalInterface
    public interface InstallationAction {
        void run() throws Exception;
    }

    private static final ThreadLocal<Consumer<Update>> LISTENER = new ThreadLocal<>();

    private InstanceInstallationProgress() {}

    public static void withListener(Consumer<Update> listener, InstallationAction action) throws Exception {
        Objects.requireNonNull(action, "action");
        NotificationManager notifications = NotificationManager.getGlobal();
        if (notifications != null) {
            notifications.showProgress("Installing Minecraft", "Preparing the instance...");
        }
        LISTENER.set(listener);
        try {
            action.run();
            if (notifications != null) {
                notifications.finishProgress("Minecraft installed", "The instance is ready to play.");
            }
        } catch (Exception failure) {
            if (notifications != null) {
                String message = failure.getMessage();
                notifications.failProgress("Minecraft installation failed",
                        message == null || message.isBlank()
                                ? "Vanta could not complete the installation."
                                : message);
            }
            throw failure;
        } finally {
            LISTENER.remove();
        }
    }

    public static void report(Stage stage, String detail) {
        if (stage == null) return;
        String message = detail == null || detail.isBlank() ? stageLabel(stage) : detail;
        NotificationManager notifications = NotificationManager.getGlobal();
        if (notifications != null) {
            notifications.reportOperationProgress("Installing Minecraft", message);
        }

        Consumer<Update> listener = LISTENER.get();
        if (listener == null) return;
        try {
            listener.accept(new Update(stage, message));
        } catch (RuntimeException failure) {
            System.err.println("Could not publish instance progress: " + failure.getMessage());
        }
    }

    private static String stageLabel(Stage stage) {
        return switch (stage) {
            case RESOLVING_VERSION -> "Resolving the Minecraft version...";
            case PREPARING_INSTANCE -> "Preparing the instance...";
            case INSTALLING_GAME_FILES -> "Installing Minecraft files...";
            case INSTALLING_LOADER -> "Installing loader components...";
            case FINALIZING -> "Finalizing the instance...";
        };
    }
}
