package dev.itsdropper.vanta.launcher.auth;

import net.raphimc.minecraftauth.MinecraftAuth;
import net.raphimc.minecraftauth.step.AbstractStep;
import net.raphimc.minecraftauth.step.java.session.StepFullJavaSession;
import net.raphimc.minecraftauth.step.msa.StepMsaDeviceCode;
import net.raphimc.minecraftauth.responsehandler.exception.MsaRequestException;
import net.lenni0451.commons.httpclient.HttpClient;

import dev.itsdropper.vanta.launcher.account.Account;
import dev.itsdropper.vanta.launcher.account.AccountManager;
import dev.itsdropper.vanta.ui.LoginPopup;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.net.http.HttpTimeoutException;
import java.util.concurrent.TimeoutException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

public class AuthManager {

    public static final class LoginCancelledException extends IOException {
        public LoginCancelledException(Throwable cause) {
            super("Microsoft device-code sign-in was cancelled.", cause);
        }
    }

    private static final AbstractStep<?, StepFullJavaSession.FullJavaSession> LOGIN =
            MinecraftAuth.builder()
                    .withClientId("00000000402b5328")
                    .withScope("service::user.auth.xboxlive.com::MBI_SSL")
                    .deviceCode()
                    .withDeviceToken("Win32")
                    .sisuTitleAuthentication("rp://api.minecraftservices.com/")
                    .buildMinecraftJavaProfileStep(true);

    private static final HttpClient HTTP = MinecraftAuth.createHttpClient();

    private AuthManager() {
    }

    /**
     * Refreshes an existing session without opening an interactive login flow.
     * MinecraftAuth refreshes only expired token-chain steps; the Minecraft
     * profile is revalidated as part of its full-session refresh.
     */
    public static Account refresh(Account account) throws Exception {
        if (account == null || !account.isMicrosoft() || account.getSession() == null) {
            throw new IllegalArgumentException("A saved Minecraft session is required to refresh.");
        }

        StepFullJavaSession.FullJavaSession session =
                LOGIN.refresh(HTTP, account.getSession());
        Account refreshedAccount = new Account(session);
        AccountManager.saveAccount(refreshedAccount);
        return refreshedAccount;
    }

    public static Account login(Account savedAccount) throws Exception {
        if (savedAccount != null && !savedAccount.isMicrosoft()) {
            throw new IllegalArgumentException("Only Microsoft accounts can use the Microsoft authentication flow.");
        }
        if (savedAccount != null) {
            StepFullJavaSession.FullJavaSession refreshedSession;
            try {
                refreshedSession = LOGIN.refresh(HTTP, savedAccount.getSession());
            } catch (Exception refreshFailure) {
                if (isRefreshTokenRejected(refreshFailure)) {
                    // Microsoft explicitly rejected the refresh token. Only this
                    // known OAuth outcome should start a new interactive sign-in.
                    System.err.println("Saved Minecraft refresh token was rejected; interactive sign-in is required.");
                    refreshedSession = null;
                } else if (isTransientFailure(refreshFailure)) {
                    // Keep the saved credential untouched so the user can retry.
                    throw new IOException(
                            "Microsoft authentication is temporarily unavailable. "
                                    + "Check the connection and retry; the saved account was preserved.",
                            refreshFailure
                    );
                } else {
                    // Unknown HTTP/API failures are not proof that the user's
                    // refresh token is invalid. Never prompt for login blindly.
                    throw new IOException(
                            "Vanta could not refresh the saved Minecraft session. "
                                    + "The account was preserved; retry before signing in again.",
                            refreshFailure
                    );
                }
            }

            if (refreshedSession != null) {
                Account refreshedAccount = new Account(refreshedSession);
                // Persistence errors are not authentication failures and must never
                // trigger a second interactive login.
                AccountManager.saveAccount(refreshedAccount);
                System.out.println("Authenticated Minecraft account: " + refreshedAccount.getUsername());
                return refreshedAccount;
            }
        }

        StepFullJavaSession.FullJavaSession session;
        Thread loginThread = Thread.currentThread();
        AtomicBoolean popupClosed = new AtomicBoolean();
        Runnable cancelOnPopupClose = () -> {
            popupClosed.set(true);
            loginThread.interrupt();
        };
        LoginPopup.addOnClosedListener(cancelOnPopupClose);
        try {
            session = LOGIN.getFromInput(
                    HTTP,
                    new StepMsaDeviceCode.MsaDeviceCodeCallback(deviceCode -> {
                        LoginPopup.show(
                                deviceCode.getVerificationUri(),
                                deviceCode.getUserCode()
                        );
                    })
            );
        } catch (Exception failure) {
            if (popupClosed.get()) {
                throw new LoginCancelledException(failure);
            }
            throw failure;
        } finally {
            // Remove the listener before programmatically closing the popup.
            LoginPopup.removeOnClosedListener(cancelOnPopupClose);
            LoginPopup.close();
        }

        Account account = new Account(session);
        AccountManager.saveAccount(account);
        System.out.println("Authenticated Minecraft account: " + account.getUsername());
        return account;
    }

    public static boolean isRefreshTokenRejected(Throwable failure) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable current = failure; current != null && visited.add(current); current = current.getCause()) {
            if (current instanceof MsaRequestException msaFailure
                    && isRefreshTokenRejectedError(msaFailure.getError())) {
                return true;
            }
        }
        return false;
    }

    static boolean isRefreshTokenRejectedError(String error) {
        return "invalid_grant".equalsIgnoreCase(error);
    }

    public static boolean isInterruptedFailure(Throwable failure) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable current = failure; current != null && visited.add(current); current = current.getCause()) {
            if (current instanceof InterruptedException || current instanceof LoginCancelledException) return true;
        }
        return false;
    }

    public static boolean isTransientFailure(Throwable failure) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable current = failure; current != null && visited.add(current); current = current.getCause()) {
            if (current instanceof InterruptedIOException
                    || current instanceof ConnectException
                    || current instanceof SocketException
                    || current instanceof UnknownHostException
                    || current instanceof HttpTimeoutException
                    || current instanceof TimeoutException) {
                return true;
            }
            if (current instanceof MsaRequestException msaFailure) {
                String error = msaFailure.getError();
                if ("temporarily_unavailable".equalsIgnoreCase(error)
                        || "server_error".equalsIgnoreCase(error)
                        || "service_unavailable".equalsIgnoreCase(error)
                        || "request_timeout".equalsIgnoreCase(error)) {
                    return true;
                }
            }
        }
        return false;
    }
}
