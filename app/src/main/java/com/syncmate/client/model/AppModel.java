package com.syncmate.client.model;

import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.prefs.Preferences;

public class AppModel {

    public static final String DEFAULT_SERVER_BASE_URL = "https://syncmate.technocat.cc/api/v1";
    private static final String PREF_NODE = "com.syncmate.client";
    private static final String PREF_SERVER_URL = "server_base_url";
    private static final String PREF_BETA_MODE = "beta_mode";

    private volatile String serverBaseUrl = DEFAULT_SERVER_BASE_URL;
    private volatile boolean betaMode = false;
    private volatile boolean preferencesPersistence = false;
    private volatile UserSession session;
    private volatile UserProfile userProfile;
    private volatile RoomData currentRoom;
    private volatile PingStatus pingStatus;
    private volatile AppSection activeSection = AppSection.ROOMS;

    private final CopyOnWriteArrayList<Consumer<String>> serverUrlListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<Boolean>> betaModeListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<UserSession>> sessionListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<UserProfile>> profileListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<RoomData>> roomListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<PingStatus>> pingListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<AppSection>> sectionListeners = new CopyOnWriteArrayList<>();

    public void enableAndLoadPreferences() {
        this.preferencesPersistence = true;
        try {
            Preferences prefs = Preferences.userRoot().node(PREF_NODE);
            String savedUrl = prefs.get(PREF_SERVER_URL, null);
            if (savedUrl != null && !savedUrl.isBlank()) {
                this.serverBaseUrl = normalizeServerUrl(savedUrl);
            }
            this.betaMode = prefs.getBoolean(PREF_BETA_MODE, false);
        } catch (Exception ignored) {
        }
    }

    public String getServerBaseUrl() {
        return serverBaseUrl;
    }

    public void setServerBaseUrl(String serverBaseUrl) {
        if (serverBaseUrl != null && !serverBaseUrl.isBlank()) {
            String normalized = normalizeServerUrl(serverBaseUrl);
            this.serverBaseUrl = normalized;
            if (preferencesPersistence) {
                try {
                    Preferences.userRoot().node(PREF_NODE).put(PREF_SERVER_URL, normalized);
                } catch (Exception ignored) {
                }
            }
            for (Consumer<String> listener : serverUrlListeners) {
                listener.accept(normalized);
            }
        }
    }

    public static String normalizeServerUrl(String rawUrl) {
        String normalized = rawUrl.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (!normalized.endsWith("/api/v1")) {
            normalized = normalized + "/api/v1";
        }
        return normalized;
    }

    public boolean isBetaMode() {
        return betaMode;
    }

    public void setBetaMode(boolean betaMode) {
        this.betaMode = betaMode;
        if (preferencesPersistence) {
            try {
                Preferences.userRoot().node(PREF_NODE).putBoolean(PREF_BETA_MODE, betaMode);
            } catch (Exception ignored) {
            }
        }
        for (Consumer<Boolean> listener : betaModeListeners) {
            listener.accept(betaMode);
        }
    }

    public void onServerBaseUrlChanged(Consumer<String> listener) {
        if (listener != null) {
            serverUrlListeners.addIfAbsent(listener);
        }
    }

    public void onBetaModeChanged(Consumer<Boolean> listener) {
        if (listener != null) {
            betaModeListeners.addIfAbsent(listener);
        }
    }

    public UserSession getSession() {
        return session;
    }

    public void setSession(UserSession session) {
        this.session = session;
        for (Consumer<UserSession> listener : sessionListeners) {
            listener.accept(session);
        }
    }

    public void clearSession() {
        setSession(null);
        setUserProfile(null);
        setCurrentRoom(null);
    }

    public UserProfile getUserProfile() {
        return userProfile;
    }

    public void setUserProfile(UserProfile userProfile) {
        this.userProfile = userProfile;
        for (Consumer<UserProfile> listener : profileListeners) {
            listener.accept(userProfile);
        }
    }

    public void onProfileChanged(Consumer<UserProfile> listener) {
        if (listener != null) {
            profileListeners.addIfAbsent(listener);
        }
    }

    public boolean isAuthenticated() {
        UserSession current = this.session;
        return current != null && current.accessToken() != null && !current.accessToken().isBlank();
    }

    public RoomData getCurrentRoom() {
        return currentRoom;
    }

    public void setCurrentRoom(RoomData currentRoom) {
        this.currentRoom = currentRoom;
        for (Consumer<RoomData> listener : roomListeners) {
            listener.accept(currentRoom);
        }
    }

    public PingStatus getPingStatus() {
        return pingStatus;
    }

    public void setPingStatus(PingStatus pingStatus) {
        this.pingStatus = pingStatus;
        for (Consumer<PingStatus> listener : pingListeners) {
            listener.accept(pingStatus);
        }
    }

    public AppSection getActiveSection() {
        return activeSection;
    }

    public void setActiveSection(AppSection activeSection) {
        if (activeSection == null) {
            return;
        }
        this.activeSection = activeSection;
        for (Consumer<AppSection> listener : sectionListeners) {
            listener.accept(activeSection);
        }
    }

    public void onSessionChanged(Consumer<UserSession> listener) {
        if (listener != null) {
            sessionListeners.addIfAbsent(listener);
        }
    }

    public void onRoomChanged(Consumer<RoomData> listener) {
        if (listener != null) {
            roomListeners.addIfAbsent(listener);
        }
    }

    public void onPingChanged(Consumer<PingStatus> listener) {
        if (listener != null) {
            pingListeners.addIfAbsent(listener);
        }
    }

    public void onSectionChanged(Consumer<AppSection> listener) {
        if (listener != null) {
            sectionListeners.addIfAbsent(listener);
        }
    }
}
