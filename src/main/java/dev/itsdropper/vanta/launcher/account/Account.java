package dev.itsdropper.vanta.launcher.account;

import net.raphimc.minecraftauth.step.java.session.StepFullJavaSession;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** A Minecraft identity backed by Microsoft authentication or a local offline profile. */
public class Account {

    public enum Type {
        MICROSOFT,
        ELY_BY,
        OFFLINE
    }

    private StepFullJavaSession.FullJavaSession session;
    private Type type = Type.MICROSOFT;
    private String offlineUsername;
    private String offlineUuid;
    private ElyBySession elyBySession;

    public Account() {
    }

    public Account(StepFullJavaSession.FullJavaSession session) {
        this.session = session;
        this.type = Type.MICROSOFT;
    }

    private Account(ElyBySession session) {
        this.type = Type.ELY_BY;
        this.elyBySession = session;
    }

    public static Account elyBy(ElyBySession session) {
        if (session == null) throw new IllegalArgumentException("An Ely.by session is required.");
        return new Account(session);
    }

    private Account(String username, String uuid) {
        this.type = Type.OFFLINE;
        this.offlineUsername = username;
        this.offlineUuid = uuid;
    }

    public static Account offline(String username) {
        if (username == null || !username.matches("[A-Za-z0-9_]{3,16}")) {
            throw new IllegalArgumentException(
                    "Offline Minecraft usernames must be 3–16 characters using letters, numbers or underscores.");
        }
        String uuid = UUID.nameUUIDFromBytes(
                ("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8)).toString();
        return new Account(username, uuid);
    }

    public Type getType() {
        return type;
    }

    public boolean isElyBy() {
        return type == Type.ELY_BY;
    }

    public ElyBySession getElyBySession() {
        return elyBySession;
    }

    public boolean isOffline() {
        return type == Type.OFFLINE;
    }

    public boolean isMicrosoft() {
        return type == Type.MICROSOFT;
    }

    public StepFullJavaSession.FullJavaSession getSession() {
        return session;
    }

    public void setSession(StepFullJavaSession.FullJavaSession session) {
        this.session = session;
        if (session != null) {
            this.type = Type.MICROSOFT;
            this.offlineUsername = null;
            this.offlineUuid = null;
        }
    }

    public String getUsername() {
        if (isOffline()) return offlineUsername;
        if (isElyBy()) return elyBySession.username();
        return session == null || session.getMcProfile() == null
                ? null : session.getMcProfile().getName();
    }

    public String getUuid() {
        if (isOffline()) return offlineUuid;
        if (isElyBy()) return elyBySession.uuid();
        return session == null || session.getMcProfile() == null
                || session.getMcProfile().getId() == null
                ? null : session.getMcProfile().getId().toString();
    }

    /** Returns a real Minecraft Services bearer token, or null for offline profiles. */
    public String getAccessToken() {
        if (isOffline()) return null;
        if (isElyBy()) return elyBySession.accessToken();
        if (session == null || session.getMcProfile() == null
                || session.getMcProfile().getMcToken() == null) {
            return null;
        }
        return session.getMcProfile().getMcToken().getAccessToken();
    }

    /** The token value expected by the client launch protocol for this account type. */
    public String getAccessTokenForLaunch() {
        return isOffline() ? "0" : getAccessToken();
    }

    public String getUserType() {
        return isOffline() ? "legacy" : isElyBy() ? "mojang" : "msa";
    }
}
