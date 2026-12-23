package dev.itsdropper.vanta.ui.components;

import dev.itsdropper.vanta.launcher.download.DownloadCenterService;
import dev.itsdropper.vanta.ui.LauncherSettings;
import dev.itsdropper.vanta.ui.async.UiExecutor;
import javafx.animation.PauseTransition;
import javafx.animation.FadeTransition;
import javafx.animation.TranslateTransition;
import javafx.animation.ParallelTransition;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.util.List;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

public class NotificationManager {

    private static volatile NotificationManager activeManager;

    private static final double NOTIFICATION_WIDTH = 440;
    private static final double HORIZONTAL_WINDOW_GUTTER = 24;
    private static final double TOP_WINDOW_GUTTER = 72;

    private final StackPane container;
    private final Consumer<List<DownloadCenterService.Task>> downloadListener = this::onDownloadTasks;
    private NotificationView currentNotification;
    private PauseTransition dismissTransition;
    private PauseTransition downloadCompletionTransition;
    private PauseTransition downloadIdleTransition;

    // All state below is mutated on the JavaFX thread.
    private boolean currentProgress;
    private boolean currentConfirmation;
    private boolean progressDismissed;
    private boolean downloadProgressOwned;
    private int lastActiveDownloadCount;
    private final Set<Long> downloadBatchTaskIds = new HashSet<>();

    public NotificationManager(StackPane root) {
        container = new StackPane();
        container.setPrefWidth(NOTIFICATION_WIDTH);
        container.setMinWidth(0);
        container.setMaxHeight(200);
        container.setMinHeight(0);
        container.setPrefHeight(Region.USE_COMPUTED_SIZE);
        container.maxWidthProperty().bind(Bindings.createDoubleBinding(
                () -> Math.max(0, Math.min(
                        NOTIFICATION_WIDTH,
                        root.getWidth() - 2 * HORIZONTAL_WINDOW_GUTTER
                )),
                root.widthProperty()
        ));
        container.setPickOnBounds(false);

        StackPane.setAlignment(container, Pos.TOP_RIGHT);
        StackPane.setMargin(container, new Insets(TOP_WINDOW_GUTTER, HORIZONTAL_WINDOW_GUTTER, 0, HORIZONTAL_WINDOW_GUTTER));

        root.getChildren().add(container);
        activeManager = this;

        // DownloadUtil publishes every real file transfer here. This catches
        // downloads initiated by loaders, mod installs, modpacks, Java setup,
        // repairs and other services without requiring each caller to build UI.
        DownloadCenterService.getInstance().addListener(downloadListener);
    }

    public static NotificationManager getGlobal() {
        return activeManager;
    }

    /**
     * Progress is operational feedback, not an optional toast. Keep it visible
     * even when the user has disabled ordinary success/info notifications.
     */
    public void showProgress(String title, String message) {
        runOnFxThread(() -> {
            cancelDismissTimer();
            progressDismissed = false;
            downloadProgressOwned = false;
            cancelDownloadCompletion();
            cancelDownloadIdleReset();
            downloadBatchTaskIds.clear();
            showProgressInternal(title, message);
        });
    }

    private void showProgressInternal(String title, String message) {
        cancelDismissTimer();
        removeCurrent();
        currentProgress = true;
        currentConfirmation = false;
        currentNotification = new NotificationView(
                title,
                message,
                NotificationView.Type.PROGRESS,
                this::dismiss
        );
        currentNotification.setProgress(-1);
        displayCurrentNotification();
    }

    /** Updates the current operation card, creating it only when no card is visible. */
    public void reportOperationProgress(String title, String message) {
        runOnFxThread(() -> {
            if (currentProgress && currentNotification != null) {
                // A higher-level install phase has taken ownership from the
                // raw download tracker. Do not emit a premature "download done" toast.
                cancelDownloadCompletion();
                downloadProgressOwned = false;
                currentNotification.setMessage(message);
            } else if (!currentConfirmation && !progressDismissed) {
                // A new operation supersedes an old success/error toast.
                downloadProgressOwned = false;
                showProgressInternal(title, message);
            }
        });
    }

    private void displayCurrentNotification() {
        container.getChildren().setAll(currentNotification);
        currentNotification.setOpacity(0);
        currentNotification.setTranslateY(-7);
        FadeTransition fade = new FadeTransition(Duration.millis(170), currentNotification);
        fade.setFromValue(0);
        fade.setToValue(1);
        TranslateTransition slide = new TranslateTransition(Duration.millis(170), currentNotification);
        slide.setFromY(-7);
        slide.setToY(0);
        new ParallelTransition(fade, slide).play();
    }

    public void updateProgress(String message) {
        runOnFxThread(() -> {
            if (currentNotification == null || !currentProgress) return;
            currentNotification.setMessage(message);
        });
    }

    public void setProgress(double progress) {
        runOnFxThread(() -> {
            if (currentNotification == null || !currentProgress) return;
            currentNotification.setProgress(progress);
        });
    }

    /** Completes a long-running operation without resurrecting a card the user dismissed. */
    public void finishProgress(String title, String message) {
        runOnFxThread(() -> {
            boolean wasDismissed = progressDismissed;
            currentProgress = false;
            downloadProgressOwned = false;
            cancelDownloadCompletion();
            cancelDownloadIdleReset();
            downloadBatchTaskIds.clear();
            lastActiveDownloadCount = 0;
            progressDismissed = false;
            if (wasDismissed || !LauncherSettings.isNotificationsEnabled()) {
                removeCurrent();
                return;
            }
            success(title, message);
        });
    }

    /** Failures remain visible even if the user dismissed the in-flight progress card. */
    public void failProgress(String title, String message) {
        runOnFxThread(() -> {
            progressDismissed = false;
            error(title, message);
        });
    }

    public void success(String title, String message) {
        if (!LauncherSettings.isNotificationsEnabled()) {
            dismiss();
            return;
        }

        runOnFxThread(() -> {
            boolean wasProgressDismissed = progressDismissed && currentNotification == null;
            progressDismissed = false;
            if (wasProgressDismissed) {
                currentProgress = false;
                downloadProgressOwned = false;
                cancelDownloadCompletion();
                cancelDownloadIdleReset();
                downloadBatchTaskIds.clear();
                removeCurrent();
                return;
            }
            cancelDismissTimer();
            downloadProgressOwned = false;
            cancelDownloadCompletion();
            cancelDownloadIdleReset();
            downloadBatchTaskIds.clear();
            currentProgress = false;
            currentConfirmation = false;
            removeCurrent();
            currentNotification = new NotificationView(
                    title,
                    message,
                    NotificationView.Type.SUCCESS,
                    this::dismiss
            );
            displayCurrentNotification();
            scheduleDismiss(LauncherSettings.getNotificationDurationSeconds() * 1000L);
        });
    }

    public void error(String title, String message) {
        if (!LauncherSettings.isNotificationsEnabled()) {
            dismiss();
            return;
        }

        runOnFxThread(() -> {
            cancelDismissTimer();
            progressDismissed = false;
            downloadProgressOwned = false;
            cancelDownloadCompletion();
            cancelDownloadIdleReset();
            downloadBatchTaskIds.clear();
            currentProgress = false;
            currentConfirmation = false;
            removeCurrent();
            currentNotification = new NotificationView(
                    title,
                    message,
                    NotificationView.Type.ERROR,
                    this::dismiss
            );
            displayCurrentNotification();
        });
    }

    /**
     * Shows a persistent approval request. Unlike informational toasts, this
     * prompt remains visible until the user explicitly approves or declines.
     */
    public void confirm(String title, String message, String approveLabel, Runnable onApprove) {
        if (onApprove == null) return;
        runOnFxThread(() -> {
            cancelDismissTimer();
            progressDismissed = false;
            downloadProgressOwned = false;
            cancelDownloadCompletion();
            cancelDownloadIdleReset();
            downloadBatchTaskIds.clear();
            currentProgress = false;
            currentConfirmation = true;
            removeCurrent();
            currentNotification = new NotificationView(
                    title,
                    message,
                    NotificationView.Type.CONFIRM,
                    this::dismiss,
                    approveLabel,
                    () -> {
                        dismiss();
                        onApprove.run();
                    }
            );
            displayCurrentNotification();
        });
    }

    /**
     * A close click hides only the presentation. It deliberately does not
     * cancel, interrupt, or otherwise alter the installation/download task.
     */
    public void dismiss() {
        runOnFxThread(() -> {
            if (currentProgress) progressDismissed = true;
            currentProgress = false;
            downloadProgressOwned = false;
            cancelDownloadCompletion();
            cancelDownloadIdleReset();
            cancelDismissTimer();
            removeCurrent();
        });
    }

    private void onDownloadTasks(List<DownloadCenterService.Task> tasks) {
        runOnFxThread(() -> {
            List<DownloadCenterService.Task> active = tasks.stream()
                    .filter(DownloadCenterService.Task::active)
                    .toList();

            if (active.isEmpty()) {
                if (downloadProgressOwned && currentProgress && !progressDismissed) {
                    scheduleDownloadCompletion(tasks);
                } else if (progressDismissed) {
                    // Keep a dismissed batch suppressed across short gaps between
                    // sequential files. A new transfer cancels this idle reset.
                    scheduleDownloadIdleReset();
                } else {
                    finishDownloadBatchState();
                }
                return;
            }

            cancelDownloadIdleReset();
            cancelDownloadCompletion();
            for (DownloadCenterService.Task task : active) {
                downloadBatchTaskIds.add(task.id());
            }
            lastActiveDownloadCount = Math.max(lastActiveDownloadCount, downloadBatchTaskIds.size());
            if (currentNotification == null) {
                if (progressDismissed) return;
                downloadProgressOwned = true;
                showProgressInternal(
                        active.size() == 1 ? "Downloading " + active.get(0).name()
                                : "Downloading " + active.size() + " files",
                        downloadSummary(active)
                );
            } else if (currentProgress) {
                if (downloadProgressOwned) {
                    currentNotification.setTitle(active.size() == 1
                            ? "Downloading " + active.get(0).name()
                            : "Downloading " + active.size() + " files");
                }
                currentNotification.setMessage(downloadSummary(active));
            } else if (!currentConfirmation) {
                // A new install takes priority over an old success/error toast.
                downloadProgressOwned = true;
                showProgressInternal(
                        active.size() == 1 ? "Downloading " + active.get(0).name()
                                : "Downloading " + active.size() + " files",
                        downloadSummary(active)
                );
            } else {
                // Never cover an approval prompt with background progress.
                return;
            }

            if (currentProgress && currentNotification != null) {
                long received = 0;
                long total = 0;
                boolean unknownTotal = false;
                for (DownloadCenterService.Task task : active) {
                    received += Math.max(0, task.receivedBytes());
                    if (task.totalBytes() > 0) total += task.totalBytes();
                    else unknownTotal = true;
                }
                currentNotification.setProgress(!unknownTotal && total > 0
                        ? (double) received / total : -1);
            }
        });
    }

    private void scheduleDownloadIdleReset() {
        cancelDownloadIdleReset();
        downloadIdleTransition = new PauseTransition(javafx.util.Duration.millis(1500));
        downloadIdleTransition.setOnFinished(event -> {
            if (progressDismissed) finishDownloadBatchState();
        });
        downloadIdleTransition.play();
    }

    private void cancelDownloadIdleReset() {
        if (downloadIdleTransition != null) {
            downloadIdleTransition.stop();
            downloadIdleTransition = null;
        }
    }

    private void scheduleDownloadCompletion(List<DownloadCenterService.Task> snapshot) {
        cancelDownloadCompletion();
        cancelDownloadIdleReset();
        downloadCompletionTransition = new PauseTransition(javafx.util.Duration.millis(1200));
        downloadCompletionTransition.setOnFinished(event -> {
            if (!downloadProgressOwned || !currentProgress || progressDismissed) {
                finishDownloadBatchState();
                return;
            }
            DownloadCenterService.Task failed = snapshot.stream()
                    .filter(task -> downloadBatchTaskIds.contains(task.id()))
                    .filter(task -> task.status() == DownloadCenterService.Status.FAILED)
                    .findFirst()
                    .orElse(null);
            if (failed != null) {
                error("Download failed", failed.error());
            } else {
                success("Downloads complete",
                        "Finished downloading " + lastActiveDownloadCount
                                + (lastActiveDownloadCount == 1 ? " file." : " files."));
            }
            finishDownloadBatchState();
        });
        downloadCompletionTransition.play();
    }

    private void cancelDownloadCompletion() {
        if (downloadCompletionTransition != null) {
            downloadCompletionTransition.stop();
            downloadCompletionTransition = null;
        }
    }

    private void finishDownloadBatchState() {
        downloadProgressOwned = false;
        cancelDownloadIdleReset();
        lastActiveDownloadCount = 0;
        downloadBatchTaskIds.clear();
        progressDismissed = false;
    }

    private static String downloadSummary(List<DownloadCenterService.Task> active) {
        long received = 0;
        long total = 0;
        boolean unknownTotal = false;
        for (DownloadCenterService.Task task : active) {
            received += Math.max(0, task.receivedBytes());
            if (task.totalBytes() > 0) total += task.totalBytes();
            else unknownTotal = true;
        }
        String transfer = formatBytes(received)
                + (unknownTotal || total <= 0 ? " downloaded" : " / " + formatBytes(total));
        return active.size() + (active.size() == 1 ? " file" : " files")
                + " • " + transfer + " • Installation continues in the background";
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024) return String.format(java.util.Locale.ROOT, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) {
            return String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024));
        }
        return String.format(java.util.Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }

    private void removeCurrent() {
        currentNotification = null;
        container.getChildren().clear();
    }

    private void scheduleDismiss(long milliseconds) {
        cancelDismissTimer();
        dismissTransition = new PauseTransition(javafx.util.Duration.millis(milliseconds));
        dismissTransition.setOnFinished(event -> dismiss());
        dismissTransition.play();
    }

    private void cancelDismissTimer() {
        if (dismissTransition != null) {
            dismissTransition.stop();
            dismissTransition = null;
        }
    }

    /** Releases the download subscription and JavaFX timers when the launcher closes. */
    public void close() {
        DownloadCenterService.getInstance().removeListener(downloadListener);
        if (activeManager == this) activeManager = null;
        try {
            runOnFxThread(() -> {
                cancelDismissTimer();
                cancelDownloadCompletion();
                cancelDownloadIdleReset();
                removeCurrent();
            });
        } catch (IllegalStateException toolkitAlreadyStopped) {
            // Shutdown must not fail just because JavaFX no longer accepts runLater.
        }
    }

    private void runOnFxThread(Runnable runnable) {
        try {
            UiExecutor.shared().runOnUiThread(runnable);
        } catch (IllegalStateException toolkitUnavailable) {
            // Notification delivery is best-effort; it must never fail an install
            // or download merely because the launcher window is closing.
        }
    }
}
