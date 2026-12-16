package dev.itsdropper.vanta.ui.views;

import dev.itsdropper.vanta.launcher.ClasspathBuilder;
import dev.itsdropper.vanta.launcher.account.Account;
import dev.itsdropper.vanta.launcher.service.AccountService;
import dev.itsdropper.vanta.launcher.service.LaunchPerformanceTracker;
import dev.itsdropper.vanta.launcher.social.VantaSocialClient;
import dev.itsdropper.vanta.ui.LauncherSettings;
import dev.itsdropper.vanta.ui.LauncherViewLifecycle;
import dev.itsdropper.vanta.ui.Localization;
import dev.itsdropper.vanta.ui.async.UiExecutor;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public final class ExperimentalView extends VBox implements LauncherViewLifecycle {

    private final AccountService accountService;
    private final Runnable onReviewCrashCases;
    private final Label authState = new Label();
    private final Label authDetails = new Label();
    private final Label lastRefresh = new Label();
    private final Label socialStatus = new Label(Localization.text("experimental.social.ready"));
    private final Button testSocialLogin = secondaryButton(Localization.text("experimental.social.test"));
    private final Label cacheStats = new Label();
    private final Label measuredInstance = new Label();
    private final Label baselineStats = new Label();
    private final Label optimizedStats = new Label();
    private final Label vanillaStats = new Label();
    private final Label comparisonStats = new Label();
    private final Label processStartupStats = new Label();
    private final CheckBox cacheEnabled = new CheckBox(Localization.text("experimental.performance.enableCache"));
    private final Button refreshSession = secondaryButton(Localization.text("experimental.auth.refresh"));
    private final Runnable healthListener = () -> UiExecutor.shared().dispatchToUi(this::refreshStatus);
    private final Timeline ticker = new Timeline(new KeyFrame(Duration.seconds(1), event -> refreshMetrics()));

    private boolean socialTestInProgress;
    private String socialLoginSucceededAccountId;

    public ExperimentalView(AccountService accountService) {
        this(accountService, null);
    }

    public ExperimentalView(AccountService accountService, Runnable onReviewCrashCases) {
        this.accountService = accountService;
        this.onReviewCrashCases = onReviewCrashCases;
        getStyleClass().add("experimental-view");
        setFillWidth(true);

        Label eyebrow = new Label(Localization.text("experimental.eyebrow"));
        eyebrow.getStyleClass().add("page-eyebrow");
        Label title = new Label(Localization.text("experimental.title"));
        title.getStyleClass().add("page-title");
        Label intro = new Label(Localization.text("experimental.intro"));
        intro.setWrapText(true);
        intro.getStyleClass().add("page-subtitle");
        VBox header = new VBox(4, eyebrow, title, intro);

        VBox authCard = new VBox(10);
        authCard.getStyleClass().add("settings-card");
        Label authTitle = new Label(Localization.text("experimental.auth.title"));
        authTitle.getStyleClass().add("section-title");
        authState.getStyleClass().add("experimental-status");
        authDetails.setWrapText(true);
        lastRefresh.getStyleClass().add("muted");
        refreshSession.setOnAction(event -> refreshSession());
        authCard.getChildren().addAll(authTitle, authState, authDetails, lastRefresh, refreshSession);

        VBox socialCard = new VBox(10);
        socialCard.getStyleClass().add("settings-card");
        Label socialTitle = new Label(Localization.text("experimental.social.title"));
        socialTitle.getStyleClass().add("section-title");
        Label socialDescription = new Label(Localization.text("experimental.social.description"));
        socialDescription.setWrapText(true);
        socialStatus.setWrapText(true);
        socialStatus.getStyleClass().add("muted");
        testSocialLogin.setOnAction(event -> testSocialLogin());
        socialCard.getChildren().addAll(socialTitle, socialDescription, socialStatus, testSocialLogin);

        VBox performanceCard = new VBox(12);
        performanceCard.getStyleClass().add("settings-card");
        Label performanceTitle = new Label(Localization.text("experimental.performance.title"));
        performanceTitle.getStyleClass().add("section-title");
        Label explanation = new Label(
                Localization.text("experimental.performance.description")
        );
        explanation.setWrapText(true);
        cacheEnabled.setSelected(LauncherSettings.isExperimentalLaunchCacheEnabled());
        cacheEnabled.setOnAction(event -> {
            LauncherSettings.setExperimentalLaunchCacheEnabled(cacheEnabled.isSelected());
            ClasspathBuilder.clearCache();
            refreshMetrics();
        });
        Label benchmarkMethod = new Label(Localization.text("experimental.performance.benchmarkMethod"));
        benchmarkMethod.setWrapText(true);
        Button clearCache = secondaryButton(Localization.text("experimental.performance.clearCache"));
        clearCache.setOnAction(event -> {
            ClasspathBuilder.clearCache();
            refreshMetrics();
        });
        Button resetSamples = secondaryButton(Localization.text("experimental.performance.resetSamples"));
        resetSamples.setOnAction(event -> {
            LaunchPerformanceTracker.clear();
            refreshMetrics();
        });
        cacheStats.getStyleClass().add("muted");
        measuredInstance.setWrapText(true);
        baselineStats.setWrapText(true);
        optimizedStats.setWrapText(true);
        vanillaStats.setWrapText(true);
        comparisonStats.setWrapText(true);
        processStartupStats.setWrapText(true);
        VBox measurements = new VBox(8, cacheStats, measuredInstance, baselineStats, optimizedStats,
                comparisonStats, processStartupStats, vanillaStats);
        measurements.getStyleClass().add("vanta-surface-inset");
        measurements.setPadding(new javafx.geometry.Insets(14, 16, 14, 16));
        javafx.scene.layout.HBox perfActions = new javafx.scene.layout.HBox(8, clearCache, resetSamples);
        benchmarkMethod.getStyleClass().add("muted");
        explanation.getStyleClass().add("muted");
        performanceCard.getChildren().addAll(
                performanceTitle, explanation, benchmarkMethod, cacheEnabled, measurements, perfActions
        );

        VBox crashCasesCard = new VBox(10);
        crashCasesCard.getStyleClass().add("settings-card");
        Label crashCasesTitle = new Label(Localization.text("crashCases.title"));
        crashCasesTitle.getStyleClass().add("section-title");
        Label crashCasesDescription = new Label(Localization.text("crashCases.description"));
        crashCasesDescription.setWrapText(true);
        Label crashCasesPrivacy = new Label(Localization.text("crashCases.localOnly"));
        crashCasesPrivacy.setWrapText(true);
        crashCasesPrivacy.getStyleClass().add("muted");
        Button reviewCrashCases = new Button(Localization.text("crashCases.review"));
        reviewCrashCases.getStyleClass().add("secondary-button");
        reviewCrashCases.setDisable(onReviewCrashCases == null);
        reviewCrashCases.setOnAction(event -> {
            if (onReviewCrashCases != null) onReviewCrashCases.run();
        });
        crashCasesCard.getChildren().addAll(
                crashCasesTitle, crashCasesDescription, crashCasesPrivacy, reviewCrashCases);

        VBox pageContent = new VBox(16, header, authCard, socialCard, performanceCard, crashCasesCard);
        pageContent.setFillWidth(true);
        dev.itsdropper.vanta.ui.ResponsiveLayout.bindPagePadding(pageContent);

        ScrollPane scroll = new ScrollPane(pageContent);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.getStyleClass().add("experimental-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().add(scroll);
        refreshStatus();
        refreshMetrics();
        ticker.setCycleCount(Timeline.INDEFINITE);
    }

    private static Button secondaryButton(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("secondary-button");
        return button;
    }

    private void refreshSession() {
        refreshSession.setDisable(true);
        authDetails.setText(Localization.text("experimental.auth.refreshing"));
        UiExecutor.shared().execute(() -> {
            try {
                accountService.refreshSessionNow();
            } catch (Exception failure) {
                // AccountService publishes a typed, localized health state.
            }
            UiExecutor.shared().dispatchToUi(this::refreshStatus);
        });
    }

    private void testSocialLogin() {
        Account account = accountService.getCurrentAccount();
        if (account == null) {
            socialStatus.setText(Localization.text("experimental.social.noAccount"));
            refreshSocialControls();
            return;
        }

        socialTestInProgress = true;
        socialStatus.setText(Localization.text("experimental.social.testing"));
        refreshSocialControls();

        UiExecutor.shared().execute(() -> {
            VantaSocialClient.LoginStatus result;
            try {
                result = VantaSocialClient.testMinecraftLogin(account);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                result = null;
            } catch (IOException failure) {
                result = null;
            }

            VantaSocialClient.LoginStatus finalResult = result;
            UiExecutor.shared().dispatchToUi(() -> {
                socialTestInProgress = false;
                if (finalResult == VantaSocialClient.LoginStatus.SUCCESS) {
                    socialLoginSucceededAccountId = account.getUuid();
                }
                socialStatus.setText(socialResultMessage(finalResult, account));
                refreshSocialControls();
            });
        });
    }

    private String socialResultMessage(VantaSocialClient.LoginStatus result, Account account) {
        if (result == null) {
            return Localization.text("experimental.social.connectionError");
        }
        return switch (result) {
            case SUCCESS -> Localization.text("experimental.social.success").formatted(account.getUsername());
            case MINECRAFT_AUTH_REJECTED -> Localization.text("experimental.social.minecraftRejected");
            case RATE_LIMITED -> Localization.text("experimental.social.rateLimited");
            case API_ERROR -> Localization.text("experimental.social.apiError");
            case UNEXPECTED_RESPONSE -> Localization.text("experimental.social.unexpectedResponse");
        };
    }

    private void refreshSocialControls() {
        Account currentAccount = accountService.getCurrentAccount();
        if (!socialTestInProgress && socialLoginSucceededAccountId != null
                && (currentAccount == null || !currentAccount.getUuid().equals(socialLoginSucceededAccountId))) {
            socialLoginSucceededAccountId = null;
            socialStatus.setText(currentAccount == null
                    ? Localization.text("experimental.social.noAccount")
                    : Localization.text("experimental.social.ready"));
        }

        if (currentAccount != null && !currentAccount.isMicrosoft()) {
            socialLoginSucceededAccountId = null;
            socialStatus.setText(Localization.text("experimental.social.microsoftRequired"));
        }
        boolean currentAccountVerified = currentAccount != null && currentAccount.isMicrosoft()
                && currentAccount.getUuid().equals(socialLoginSucceededAccountId);
        testSocialLogin.setDisable(currentAccount == null || !currentAccount.isMicrosoft()
                || socialTestInProgress || currentAccountVerified);
    }

    private void refreshStatus() {
        AccountService.SessionHealth health = accountService.getSessionHealth();
        String healthKey = health.name().toLowerCase(Locale.ROOT);
        authState.setText(Localization.text("experimental.auth.health." + healthKey));
        authDetails.setText(Localization.text("experimental.auth.details." + healthKey));
        long refreshedAt = accountService.getLastSuccessfulRefreshAt();
        lastRefresh.setText(refreshedAt <= 0 ? Localization.text("experimental.auth.noRefresh")
                : Localization.text("experimental.auth.lastRefresh").formatted(
                        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                                .withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(refreshedAt))));
        refreshSession.setDisable(accountService.getCurrentAccount() == null
                || accountService.getCurrentAccount().isOffline()
                || health == AccountService.SessionHealth.CLOSED
                || health == AccountService.SessionHealth.AUTHENTICATING
                || health == AccountService.SessionHealth.REFRESHING);
        refreshSocialControls();
    }

    private void refreshMetrics() {
        ClasspathBuilder.CacheStats stats = ClasspathBuilder.getCacheStats();
        cacheStats.setText(Localization.text("experimental.performance.cacheStats")
                .formatted(stats.hits(), stats.misses(), stats.entries()));
        LaunchPerformanceTracker.Summary modded = LaunchPerformanceTracker.summaryForMostRecent(true);
        LaunchPerformanceTracker.Summary vanilla = LaunchPerformanceTracker.summaryForMostRecent(false);
        measuredInstance.setText(modded.instanceName() == null ? "" : Localization.text("experimental.performance.instance")
                .formatted(modded.instanceName(), modded.loader()));
        baselineStats.setText(Localization.text("experimental.performance.baseline")
                .formatted(format(modded.baselineMedianMillis(), modded.baselineSamples())));
        optimizedStats.setText(Localization.text("experimental.performance.optimized")
                .formatted(format(modded.optimizedMedianMillis(), modded.optimizedSamples())));
        comparisonStats.setText(compare(modded));
        processStartupStats.setText(Localization.text("experimental.performance.processStartup")
                .formatted(format(modded.baselineStartupMedianMillis(), modded.baselineStartupSamples()),
                        format(modded.optimizedStartupMedianMillis(), modded.optimizedStartupSamples())));
        vanillaStats.setText(Localization.text("experimental.performance.vanilla")
                .formatted(format(vanilla.baselineMedianMillis(), vanilla.baselineSamples()),
                        format(vanilla.optimizedMedianMillis(), vanilla.optimizedSamples())));
    }

    private String format(long medianMillis, int samples) {
        return samples == 0 ? Localization.text("experimental.performance.notMeasured")
                : Localization.text("experimental.performance.median").formatted(medianMillis, samples);
    }

    private String compare(LaunchPerformanceTracker.Summary summary) {
        if (summary.baselineSamples() < 3 || summary.optimizedSamples() < 3
                || summary.baselineMedianMillis() <= 0) {
            return Localization.text("experimental.performance.comparison.insufficient");
        }
        double change = (summary.baselineMedianMillis() - summary.optimizedMedianMillis())
                * 100.0 / summary.baselineMedianMillis();
        if (change > 1.0) {
            return Localization.text("experimental.performance.comparison.faster").formatted(change);
        }
        if (change < -1.0) {
            return Localization.text("experimental.performance.comparison.slower").formatted(Math.abs(change));
        }
        return Localization.text("experimental.performance.comparison.similar");
    }

    @Override
    public void onShown() {
        accountService.addSessionHealthListener(healthListener);
        refreshStatus();
        ticker.play();
    }

    @Override
    public void onHidden() {
        accountService.removeSessionHealthListener(healthListener);
        ticker.stop();
    }
}
