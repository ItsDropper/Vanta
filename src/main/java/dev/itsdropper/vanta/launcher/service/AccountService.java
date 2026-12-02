package dev.itsdropper.vanta.launcher.service;

import dev.itsdropper.vanta.launcher.account.Account;
import dev.itsdropper.vanta.launcher.account.AccountManager;
import dev.itsdropper.vanta.launcher.auth.AuthManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

public class AccountService implements AutoCloseable {


    public enum SessionHealth {
        NO_ACCOUNT, AUTHENTICATING, REFRESHING, READY, OFFLINE_READY, RETRY_WAIT, CANCELLED,
        SIGN_IN_REQUIRED, ERROR, STORAGE_ERROR, CLOSED
    }

    private volatile SessionHealth sessionHealth = SessionHealth.NO_ACCOUNT;
    private volatile String sessionHealthMessage = "No Minecraft account is selected.";
    private volatile long lastSuccessfulRefreshAt;
    private final List<Runnable> sessionHealthListeners = new CopyOnWriteArrayList<>();

    private volatile Account currentAccount;

    private final List<Account> accounts =
            new ArrayList<>();

    private final ReentrantLock accountLock =
            new ReentrantLock();

    private final List<AccountListener> listeners =
            new CopyOnWriteArrayList<>();

    private final ScheduledExecutorService sessionMaintenance =
            Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "Vanta-Session-Maintenance");
                thread.setDaemon(true);
                return thread;
            });

    private ScheduledFuture<?> maintenanceTask;
    private String maintenancePausedAccountId;
    private volatile boolean closed;
    private long maintenanceRetryAfterMillis;
    // =============================================================
    // ACCOUNT LOADING
    // =============================================================

    public Account loadAccount() throws Exception {

        accountLock.lock();

        try {

            List<Account> loadedAccounts;
            try {
                loadedAccounts = AccountManager.loadAccounts();
            } catch (IOException failure) {
                setSessionHealth(SessionHealth.STORAGE_ERROR,
                        "Saved account storage could not be read. Existing account data was preserved.");
                throw failure;
            }
            accounts.clear();
            accounts.addAll(loadedAccounts);

            if (accounts.isEmpty()) {

                setCurrentAccount(null);
                setSessionHealth(SessionHealth.NO_ACCOUNT, "No Minecraft account is saved.");

                return null;
            }

            String activeId;
            try {
                activeId = AccountManager.getActiveAccountId();
            } catch (IOException failure) {
                setSessionHealth(SessionHealth.STORAGE_ERROR,
                        "The active-account selection could not be read. Saved accounts were preserved.");
                throw failure;
            }

            Account activeAccount = null;

            if (activeId != null) {

                for (Account account : accounts) {

                    if (account.getUuid()
                            .equals(activeId)) {

                        activeAccount = account;
                        break;
                    }
                }
            }

            /*
             * If there is no valid active account,
             * use the first available account.
             */
            if (activeAccount == null) {

                activeAccount =
                        accounts.get(0);

                try {
                    AccountManager.setActiveAccount(activeAccount.getUuid());
                } catch (IOException failure) {
                    setSessionHealth(SessionHealth.STORAGE_ERROR,
                            "The active-account selection could not be saved. Saved accounts were preserved.");
                    throw failure;
                }
            }

            /*
             * Keep the saved account selected even when Microsoft is temporarily
             * unreachable. Background maintenance can retry without losing UI state.
             */
            setCurrentAccount(activeAccount);
            if (activeAccount.isOffline()) {
                maintenancePausedAccountId = null;
                maintenanceRetryAfterMillis = 0L;
                lastSuccessfulRefreshAt = 0L;
                setSessionHealth(SessionHealth.OFFLINE_READY,
                        "Offline profile is ready. Online-mode servers require an authenticated account.");
                return activeAccount;
            }
            if (activeAccount.isElyBy()) {
                startSessionMaintenance();
                try {
                    Account refreshed = ElyByAuthService.refresh(activeAccount);
                    AccountManager.saveElyByAccount(refreshed);
                    replaceAccount(refreshed);
                    maintenancePausedAccountId = null;
                    maintenanceRetryAfterMillis = 0L;
                    setCurrentAccount(refreshed);
                    lastSuccessfulRefreshAt = System.currentTimeMillis();
                    setSessionHealth(SessionHealth.READY, "Ely.by session is ready.");
                    return refreshed;
                } catch (Exception failure) {
                    updateElyByHealthForFailure(failure, activeAccount.getUuid());
                    return activeAccount;
                }
            }
            startSessionMaintenance();
            setSessionHealth(SessionHealth.REFRESHING, "Refreshing the saved Microsoft session.");
            Account refreshedAccount;
            try {
                refreshedAccount = AuthManager.login(activeAccount);
            } catch (Exception failure) {
                updateHealthForFailure(failure);
                throw failure;
            }

            replaceAccount(
                    refreshedAccount
            );

            maintenancePausedAccountId = null;
            maintenanceRetryAfterMillis = 0L;
            setCurrentAccount(
                    refreshedAccount
            );
            lastSuccessfulRefreshAt = System.currentTimeMillis();
            setSessionHealth(SessionHealth.READY, "Minecraft session is ready.");
            startSessionMaintenance();

            return refreshedAccount;

        } finally {

            accountLock.unlock();
        }
    }

    // =============================================================
    // LOGIN / ADD ACCOUNT
    // =============================================================

    public Account login() throws Exception {

        accountLock.lock();

        try {

            /*
             * AuthManager.login(null) starts
             * Microsoft device-code authentication.
             */
            setSessionHealth(SessionHealth.AUTHENTICATING, "Waiting for Microsoft sign-in.");
            Account account;
            try {
                account = AuthManager.login(null);
            } catch (Exception failure) {
                updateHealthForFailure(failure);
                throw failure;
            }

            /*
             * Persist the active selection before publishing it in memory.
             */
            replaceAccount(account);
            try {
                AccountManager.setActiveAccount(account.getUuid());
            } catch (IOException failure) {
                setSessionHealth(SessionHealth.STORAGE_ERROR,
                        "The new account was saved, but its active selection could not be persisted.");
                throw failure;
            }

            maintenancePausedAccountId = null;
            maintenanceRetryAfterMillis = 0L;
            setCurrentAccount(account);
            lastSuccessfulRefreshAt = System.currentTimeMillis();
            setSessionHealth(SessionHealth.READY, "Minecraft session is ready.");
            startSessionMaintenance();

            return account;

        } finally {

            accountLock.unlock();
        }
    }

    /** Authenticates an Ely.by account and persists only its encrypted refreshable session. */
    public Account loginElyBy(String username, String password, String totp) throws Exception {
        accountLock.lock();
        try {
            setSessionHealth(SessionHealth.AUTHENTICATING, "Signing in to Ely.by.");
            final Account account;
            try {
                account = ElyByAuthService.authenticate(username, password, totp);
                AccountManager.saveElyByAccount(account);
            } catch (Exception failure) {
                updateElyByHealthForFailure(failure, null);
                throw failure;
            }
            replaceAccount(account);
            try {
                AccountManager.setActiveAccount(account.getUuid());
            } catch (IOException failure) {
                setSessionHealth(SessionHealth.STORAGE_ERROR,
                        "The Ely.by account was saved, but its active selection could not be persisted.");
                throw failure;
            }
            maintenancePausedAccountId = null;
            maintenanceRetryAfterMillis = 0L;
            lastSuccessfulRefreshAt = System.currentTimeMillis();
            setCurrentAccount(account);
            setSessionHealth(SessionHealth.READY, "Ely.by session is ready.");
            startSessionMaintenance();
            return account;
        } finally {
            accountLock.unlock();
        }
    }

    /** Adds or selects a local offline profile without contacting an authentication service. */
    public Account loginOffline(String username) throws IOException {
        accountLock.lock();
        try {
            Account offline = Account.offline(username);
            String requestedUsername = offline.getUsername();
            Account existing = accounts.stream()
                    .filter(Account::isOffline)
                    .filter(account -> account.getUsername().equalsIgnoreCase(requestedUsername))
                    .findFirst().orElse(null);
            if (existing != null) {
                offline = existing;
            }
            AccountManager.saveOfflineAccount(offline);
            if (existing == null) accounts.add(offline);

            try {
                AccountManager.setActiveAccount(offline.getUuid());
            } catch (IOException failure) {
                setSessionHealth(SessionHealth.STORAGE_ERROR,
                        "The offline profile was saved, but its active selection could not be persisted.");
                throw failure;
            }
            maintenancePausedAccountId = null;
            maintenanceRetryAfterMillis = 0L;
            lastSuccessfulRefreshAt = 0L;
            setCurrentAccount(offline);
            setSessionHealth(SessionHealth.OFFLINE_READY,
                    "Offline profile is ready. It can join only servers that allow offline-mode authentication.");
            return offline;
        } finally {
            accountLock.unlock();
        }
    }

    // =============================================================
    // SWITCH ACCOUNT
    // =============================================================

    public void switchAccount(
            String uuid
    ) throws Exception {

        accountLock.lock();

        try {

            Account account =
                    findAccount(uuid);

            if (account == null) {

                throw new IllegalArgumentException(
                        "Account not found: "
                                + uuid
                );
            }

            if (account.isOffline()) {
                try {
                    AccountManager.setActiveAccount(account.getUuid());
                } catch (IOException failure) {
                    setSessionHealth(SessionHealth.STORAGE_ERROR,
                            "The offline profile could not be selected. The previous account remains active.");
                    throw failure;
                }
                maintenancePausedAccountId = null;
                maintenanceRetryAfterMillis = 0L;
                lastSuccessfulRefreshAt = 0L;
                setCurrentAccount(account);
                setSessionHealth(SessionHealth.OFFLINE_READY,
                        "Offline profile is ready. Online-mode servers require Microsoft authentication.");
                return;
            }

            if (account.isElyBy()) {
                setSessionHealth(SessionHealth.REFRESHING, "Refreshing the selected Ely.by account.");
                try {
                    Account refreshed = ElyByAuthService.refresh(account);
                    AccountManager.saveElyByAccount(refreshed);
                    AccountManager.setActiveAccount(refreshed.getUuid());
                    replaceAccount(refreshed);
                    maintenancePausedAccountId = null;
                    maintenanceRetryAfterMillis = 0L;
                    setCurrentAccount(refreshed);
                    lastSuccessfulRefreshAt = System.currentTimeMillis();
                    setSessionHealth(SessionHealth.READY, "Ely.by session is ready.");
                    startSessionMaintenance();
                    return;
                } catch (Exception failure) {
                    updateElyByHealthForFailure(failure, account.getUuid());
                    throw failure;
                }
            }

            /*
             * Authenticate first.
             *
             * Only make the account active after
             * authentication succeeds.
             */
            setSessionHealth(SessionHealth.REFRESHING, "Refreshing the selected Microsoft account.");
            Account refreshedAccount;
            try {
                refreshedAccount = AuthManager.login(account);
            } catch (Exception failure) {
                updateHealthForFailure(failure, account.getUuid());
                throw failure;
            }

            replaceAccount(refreshedAccount);
            try {
                AccountManager.setActiveAccount(refreshedAccount.getUuid());
            } catch (IOException failure) {
                setSessionHealth(SessionHealth.STORAGE_ERROR,
                        "The account was refreshed, but its active selection could not be saved. The previous account remains active.");
                throw failure;
            }
            maintenancePausedAccountId = null;
            maintenanceRetryAfterMillis = 0L;
            setCurrentAccount(
                    refreshedAccount
            );
            lastSuccessfulRefreshAt = System.currentTimeMillis();
            setSessionHealth(SessionHealth.READY, "Minecraft session is ready.");
            startSessionMaintenance();

        } finally {

            accountLock.unlock();
        }
    }

    // =============================================================
    // ACCOUNTS
    // =============================================================

    public List<Account> getAccounts() {

        accountLock.lock();

        try {

            return List.copyOf(
                    accounts
            );

        } finally {

            accountLock.unlock();
        }
    }

    public Account getCurrentAccount() {
        accountLock.lock();
        try {
            return currentAccount;
        } finally {
            accountLock.unlock();
        }
    }

    /**
     * Ensures the selected account is still active and its complete Minecraft
     * token chain is valid immediately before the game process is created.
     * A refresh request is made only when MinecraftAuth reports an expired
     * token in the chain.
     */
    public Account ensureFreshSession(String expectedAccountId) throws Exception {
        accountLock.lock();
        try {
            Account account = currentAccount;
            if (account == null) {
                throw new IllegalStateException("No active Minecraft account is available.");
            }
            if (!account.getUuid().equals(expectedAccountId)) {
                throw new IllegalStateException(
                        "The active Minecraft account changed while the instance was being prepared. Launch again."
                );
            }
            if (account.isOffline()) {
                setSessionHealth(SessionHealth.OFFLINE_READY,
                        "Offline profile is ready. Online-mode servers require an authenticated account.");
                return account;
            }
            if (account.isElyBy()) {
                long tokenExpiry = account.getElyBySession().expiresAtEpochSeconds();
                if (tokenExpiry > 0 && !account.getElyBySession().expiresWithin(300)) {
                    setSessionHealth(SessionHealth.READY, "Ely.by session is valid.");
                    return account;
                }
                setSessionHealth(SessionHealth.REFRESHING, "Refreshing Ely.by credentials before launch.");
                try {
                    Account refreshed = ElyByAuthService.refresh(account);
                    AccountManager.saveElyByAccount(refreshed);
                    replaceAccount(refreshed);
                    currentAccount = refreshed;
                    maintenancePausedAccountId = null;
                    maintenanceRetryAfterMillis = 0L;
                    lastSuccessfulRefreshAt = System.currentTimeMillis();
                    setSessionHealth(SessionHealth.READY, "Ely.by session refreshed successfully.");
                    return refreshed;
                } catch (Exception failure) {
                    updateElyByHealthForFailure(failure, account.getUuid());
                    throw failure;
                }
            }
            if (!isSessionRefreshDue(account)) {
                setSessionHealth(SessionHealth.READY, "Minecraft session is valid.");
                return account;
            }

            maintenancePausedAccountId = null;
            setSessionHealth(SessionHealth.REFRESHING, "Refreshing Minecraft credentials before launch.");
            try {
                Account refreshed = AuthManager.login(account);
                replaceAccount(refreshed);
                maintenanceRetryAfterMillis = 0L;
                lastSuccessfulRefreshAt = System.currentTimeMillis();
                setCurrentAccount(refreshed);
                setSessionHealth(SessionHealth.READY, "Minecraft session refreshed successfully.");
                return refreshed;
            } catch (Exception failure) {
                updateHealthForFailure(failure);
                throw failure;
            }
        } finally {
            accountLock.unlock();
        }
    }

    private void startSessionMaintenance() {
        if (closed || (maintenanceTask != null && !maintenanceTask.isDone() && !maintenanceTask.isCancelled())) {
            return;
        }
        maintenanceTask = sessionMaintenance.scheduleWithFixedDelay(
                this::refreshSessionIfExpired, 30, 30, TimeUnit.SECONDS
        );
    }

    private void refreshSessionIfExpired() {
        if (closed || !accountLock.tryLock()) {
            return;
        }
        try {
            Account account = currentAccount;
            if (account == null
                    || account.getUuid().equals(maintenancePausedAccountId)
                    || System.currentTimeMillis() < maintenanceRetryAfterMillis
                    || !isSessionRefreshDue(account)) {
                return;
            }
            setSessionHealth(SessionHealth.REFRESHING, "Refreshing the active Minecraft session.");
            try {
                Account refreshed = account.isElyBy()
                        ? ElyByAuthService.refresh(account) : AuthManager.refresh(account);
                if (refreshed.isElyBy()) AccountManager.saveElyByAccount(refreshed);
                replaceAccount(refreshed);
                maintenancePausedAccountId = null;
                maintenanceRetryAfterMillis = 0L;
                // Token rotation preserves account identity. Do not notify UI
                // listeners from the background maintenance thread.
                currentAccount = refreshed;
                lastSuccessfulRefreshAt = System.currentTimeMillis();
                setSessionHealth(SessionHealth.READY, "Minecraft session refreshed successfully.");
                System.out.println("[Vanta Auth] Active Minecraft session refreshed.");
            } catch (Exception failure) {
                // Avoid repeated requests after a rejected refresh. A launch
                // or explicit refresh is the next retry point.
                if (account.isElyBy()) updateElyByHealthForFailure(failure, account.getUuid());
                else updateHealthForFailure(failure);
                System.err.println("[Vanta Auth] Background refresh failed: "
                        + failure.getClass().getSimpleName());
            }
        } finally {
            accountLock.unlock();
        }
    }

    static boolean isSessionRefreshDue(Account account) {
        if (account == null) return false;
        if (account.isElyBy()) {
            return account.getElyBySession() != null && account.getElyBySession().expiresWithin(300);
        }
        return account.isMicrosoft() && account.getSession() != null && account.getSession().isExpired();
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (maintenanceTask != null) {
            maintenanceTask.cancel(true);
        }
        sessionMaintenance.shutdownNow();
        setSessionHealth(SessionHealth.CLOSED, "Authentication maintenance has stopped.");
    }


    public SessionHealth getSessionHealth() {
        return sessionHealth;
    }

    public String getSessionHealthMessage() {
        return sessionHealthMessage;
    }

    public long getLastSuccessfulRefreshAt() {
        return lastSuccessfulRefreshAt;
    }

    public void addSessionHealthListener(Runnable listener) {
        if (listener == null) return;
        sessionHealthListeners.add(listener);
        listener.run();
    }

    public void removeSessionHealthListener(Runnable listener) {
        sessionHealthListeners.remove(listener);
    }

    public Account refreshSessionNow() throws Exception {
        accountLock.lock();
        try {
            if (closed) throw new IllegalStateException("Account service is closed.");
            Account account = currentAccount;
            if (account == null) throw new IllegalStateException("No active Minecraft account is available.");
            if (account.isOffline()) {
                throw new IllegalStateException("Offline profiles do not have online credentials to refresh.");
            }
            setSessionHealth(SessionHealth.REFRESHING, "Refreshing Minecraft credentials on request.");
            try {
                Account refreshed = account.isElyBy()
                        ? ElyByAuthService.refresh(account) : AuthManager.refresh(account);
                if (refreshed.isElyBy()) AccountManager.saveElyByAccount(refreshed);
                replaceAccount(refreshed);
                currentAccount = refreshed;
                maintenancePausedAccountId = null;
                maintenanceRetryAfterMillis = 0L;
                lastSuccessfulRefreshAt = System.currentTimeMillis();
                setSessionHealth(SessionHealth.READY, "Minecraft session refreshed successfully.");
                return refreshed;
            } catch (Exception failure) {
                if (account.isElyBy()) updateElyByHealthForFailure(failure, account.getUuid());
                else updateHealthForFailure(failure);
                throw failure;
            }
        } finally {
            accountLock.unlock();
        }
    }

    private void updateElyByHealthForFailure(Throwable failure, String affectedAccountId) {
        if (closed) {
            setSessionHealth(SessionHealth.CLOSED, "Authentication maintenance has stopped.");
            return;
        }
        String message = failure == null || failure.getMessage() == null
                ? "" : failure.getMessage().toLowerCase(java.util.Locale.ROOT);
        if (message.contains("rejected") || message.contains("expired")
                || message.contains("invalid credentials") || message.contains("token")) {
            maintenancePausedAccountId = affectedAccountId;
            setSessionHealth(SessionHealth.SIGN_IN_REQUIRED,
                    "Ely.by rejected the saved session. Sign in again to restore this account.");
        } else if (failure instanceof java.net.ConnectException
                || failure instanceof java.net.UnknownHostException
                || failure instanceof java.net.http.HttpTimeoutException
                || failure instanceof java.io.InterruptedIOException) {
            maintenanceRetryAfterMillis = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(5);
            setSessionHealth(SessionHealth.RETRY_WAIT,
                    "Ely.by is temporarily unavailable. The saved account was preserved.");
        } else {
            maintenanceRetryAfterMillis = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(5);
            setSessionHealth(SessionHealth.ERROR,
                    "Vanta could not refresh the Ely.by session. The saved account was preserved.");
        }
    }

    private void updateHealthForFailure(Throwable failure) {
        Account account = currentAccount;
        updateHealthForFailure(failure, account == null ? null : account.getUuid());
    }

    private void updateHealthForFailure(Throwable failure, String affectedAccountId) {
        if (closed) {
            setSessionHealth(SessionHealth.CLOSED, "Authentication maintenance has stopped.");
            return;
        }
        if (Thread.currentThread().isInterrupted() || AuthManager.isInterruptedFailure(failure)) {
            Thread.currentThread().interrupt();
            setSessionHealth(SessionHealth.CANCELLED, "Microsoft sign-in was cancelled. The saved account was preserved.");
            return;
        }
        if (AuthManager.isRefreshTokenRejected(failure)) {
            maintenancePausedAccountId = affectedAccountId;
            setSessionHealth(SessionHealth.SIGN_IN_REQUIRED,
                    "Microsoft rejected the saved refresh token. Sign in to restore this account.");
        } else if (AuthManager.isTransientFailure(failure)) {
            maintenanceRetryAfterMillis = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(5);
            setSessionHealth(SessionHealth.RETRY_WAIT,
                    "Microsoft authentication is temporarily unavailable. Vanta will retry automatically.");
        } else {
            maintenanceRetryAfterMillis = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(5);
            setSessionHealth(SessionHealth.ERROR,
                    "Vanta could not refresh this session. The saved account was preserved.");
        }
    }

    private void setSessionHealth(SessionHealth health, String message) {
        if (closed && health != SessionHealth.CLOSED) return;
        sessionHealth = health;
        sessionHealthMessage = message;
        for (Runnable listener : sessionHealthListeners) {
            try {
                listener.run();
            } catch (RuntimeException failure) {
                System.err.println("[Vanta Auth] Session status listener failed: "
                        + failure.getClass().getSimpleName());
            }
        }
    }

    // =============================================================
    // CURRENT ACCOUNT
    // =============================================================

    private void setCurrentAccount(
            Account account
    ) {

        currentAccount = account;

        notifyListeners();
    }

    // =============================================================
    // LOGOUT / REMOVE ACCOUNT
    // =============================================================

    public void logout() throws IOException {

        accountLock.lock();

        try {

            if (currentAccount == null) {

                return;
            }

            String uuid =
                    currentAccount.getUuid();

            /*
             * Remove the current account completely.
             */
            try {
                AccountManager.deleteAccount(uuid);
            } catch (IOException failure) {
                setSessionHealth(SessionHealth.STORAGE_ERROR,
                        "The account could not be removed safely. Its saved entry was preserved.");
                throw failure;
            }

            accounts.removeIf(
                    account ->
                            account.getUuid()
                                    .equals(uuid)
            );

            /*
             * Choose another account if one exists.
             */
            if (!accounts.isEmpty()) {

                Account nextAccount =
                        accounts.get(0);

                try {
                    AccountManager.setActiveAccount(nextAccount.getUuid());
                } catch (IOException failure) {
                    // The previous account has already been removed. Keep the
                    // remaining account usable in memory; startup will select
                    // the first saved account if the preference remains absent.
                    setCurrentAccount(nextAccount);
                    maintenancePausedAccountId = null;
                    maintenanceRetryAfterMillis = 0L;
                    setSessionHealth(SessionHealth.STORAGE_ERROR,
                            "The account was removed, but the new selection could not be saved. The remaining account stays active for this session.");
                    startSessionMaintenance();
                    return;
                }

                setCurrentAccount(
                        nextAccount
                );
                maintenancePausedAccountId = null;
                maintenanceRetryAfterMillis = 0L;
                setSessionHealth(nextAccount.isOffline() ? SessionHealth.OFFLINE_READY : SessionHealth.READY,
                        nextAccount.isOffline()
                                ? "Offline profile is ready. Online-mode servers require Microsoft authentication."
                                : "Another saved account is selected; freshness is checked before launch.");
                startSessionMaintenance();

            } else {

                setCurrentAccount(null);
                setSessionHealth(SessionHealth.NO_ACCOUNT, "No Minecraft account is selected.");
            }

        } finally {

            accountLock.unlock();
        }
    }

    // =============================================================
    // INTERNAL ACCOUNT MANAGEMENT
    // =============================================================

    private Account findAccount(
            String uuid
    ) {

        for (Account account : accounts) {

            if (account.getUuid()
                    .equals(uuid)) {

                return account;
            }
        }

        return null;
    }

    private void replaceAccount(
            Account account
    ) {

        accounts.removeIf(
                existing ->
                        existing.getUuid()
                                .equals(account.getUuid())
        );

        accounts.add(account);
    }

    // =============================================================
    // LISTENERS
    // =============================================================

    public void addListener(
            AccountListener listener
    ) {

        if (listener == null) {
            throw new IllegalArgumentException("Account listener cannot be null.");
        }
        listeners.add(listener);

        listener.onAccountChanged(
                currentAccount
        );
    }

    public void removeListener(
            AccountListener listener
    ) {

        listeners.remove(listener);
    }

    private void notifyListeners() {

        for (AccountListener listener : listeners) {
            try {
                listener.onAccountChanged(currentAccount);
            } catch (RuntimeException failure) {
                System.err.println("[Vanta Auth] An account-state listener failed: "
                        + failure.getClass().getSimpleName());
            }
        }
    }

    // =============================================================
    // LISTENER INTERFACE
    // =============================================================

    public interface AccountListener {

        void onAccountChanged(
                Account account
        );
    }
}