package com.syncmate.client.controller;

import com.syncmate.client.model.AppModel;
import com.syncmate.client.model.AppSection;
import com.syncmate.client.model.PingStatus;
import com.syncmate.client.model.RoomData;
import com.syncmate.client.model.UserSession;
import com.syncmate.client.network.ApiClient;
import com.syncmate.client.network.ApiContracts.AuthPingResponse;
import com.syncmate.client.network.ApiContracts.GoogleAuthUrlResponse;
import com.syncmate.client.network.ApiContracts.GoogleConfigResponse;
import com.syncmate.client.network.ApiContracts.PingResponse;
import com.syncmate.client.theme.ToastOverlay;
import com.syncmate.client.view.AppShellView;
import com.syncmate.client.view.AuthView;
import com.syncmate.client.view.MainFrame;
import com.syncmate.client.view.ProfileView;
import com.sun.net.httpserver.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.SwingUtilities;
import java.awt.Desktop;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final AppModel model;
    private final ApiClient apiClient;
    private final MainFrame mainFrame;
    private final ExecutorService executor;
    private Runnable onAuthenticatedCallback;

    public AuthController(
            AppModel model,
            ApiClient apiClient,
            MainFrame mainFrame,
            ExecutorService executor
    ) {
        this.model = model;
        this.apiClient = apiClient;
        this.mainFrame = mainFrame;
        this.executor = executor;
        wireViews();
    }

    public void setOnAuthenticatedCallback(Runnable onAuthenticatedCallback) {
        this.onAuthenticatedCallback = onAuthenticatedCallback;
    }

    private void wireViews() {
        AuthView authView = mainFrame.getAuthView();
        authView.setOnLogin(this::handleLogin);
        authView.setOnRegister(this::handleRegister);
        authView.setOnPing(this::handlePing);
        authView.setOnGoogleLogin(this::handleGoogleLogin);

        AppShellView shellView = mainFrame.getShellView();
        shellView.setOnLogout(this::handleLogout);
        shellView.setOnRefreshToken(this::handleRefresh);
        shellView.setOnAuthPing(this::handleAuthPing);

        ProfileView profileView = shellView.getProfileView();
        profileView.setOnAuthPing(this::handleAuthPing);
        profileView.setOnPing(() -> handlePing(model.getServerBaseUrl()));
        profileView.setOnRefresh(this::handleRefresh);
        profileView.setOnLogout(this::handleLogout);
        profileView.setOnLogoutAll(this::handleLogoutAll);
        profileView.setOnUpdateServerUrl(this::handleUpdateServerUrlOnTheFly);
        profileView.setOnToggleBetaMode(this::handleToggleBetaMode);
    }

    private void handleUpdateServerUrlOnTheFly(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            mainFrame.showToast("Адрес сервера", "Введите корректный адрес сервера", ToastOverlay.Type.WARNING);
            return;
        }
        model.setServerBaseUrl(rawUrl);
        if (model.isAuthenticated()) {
            handleAuthPing();
        } else {
            handlePing(model.getServerBaseUrl());
        }
    }

    private void handleToggleBetaMode(boolean enabled) {
        model.setBetaMode(enabled);
        mainFrame.showToast(
                enabled ? "Бета-режим включён" : "Обычный режим (ПК: наблюдатель/админ)",
                enabled
                        ? "Доступны симулятор GPS, v1/v2, пульс и «Вброс флеша»"
                        : "Скрыты симулятор локации, шаги/пульс ПК и отладка",
                ToastOverlay.Type.INFO
        );
    }

    public void handlePing() {
        handlePing(mainFrame.getAuthView().getServerUrl());
    }

    public void handlePing(String serverUrl) {
        if (serverUrl != null && !serverUrl.isBlank()) {
            model.setServerBaseUrl(serverUrl.trim());
        }
        executor.submit(() -> {
            long startNanos = System.nanoTime();
            try {
                PingResponse response = apiClient.ping();
                long latencyMs = (System.nanoTime() - startNanos) / 1_000_000L;
                PingStatus status = new PingStatus(true, model.isAuthenticated(), latencyMs, response.status());
                boolean googleOk = false;
                try {
                    GoogleConfigResponse gCfg = apiClient.getGoogleAuthConfig();
                    googleOk = gCfg != null && gCfg.enabled() && gCfg.hasDesktopCodeFlow();
                } catch (Exception ignored) {
                }
                boolean finalGoogleOk = googleOk;
                SwingUtilities.invokeLater(() -> {
                    model.setPingStatus(status);
                    mainFrame.getAuthView().setGoogleAuthAvailable(finalGoogleOk);
                    mainFrame.showToast("Сервер доступен", "Пинг OK (" + latencyMs + " мс)", ToastOverlay.Type.SUCCESS);
                });
                log.info("[AUTH] Ping succeeded in {} ms", latencyMs);
            } catch (Exception ex) {
                long latencyMs = (System.nanoTime() - startNanos) / 1_000_000L;
                PingStatus status = new PingStatus(false, false, latencyMs, ex.getMessage());
                SwingUtilities.invokeLater(() -> {
                    model.setPingStatus(status);
                    mainFrame.showToast("Сервер недоступен", ex.getMessage(), ToastOverlay.Type.ERROR);
                });
                log.warn("[AUTH] Ping failed: {}", ex.getMessage());
            }
        });
    }

    private void handleLogin(String username, String password) {
        model.setServerBaseUrl(mainFrame.getAuthView().getServerUrl());
        mainFrame.getAuthView().setLoading(true);
        executor.submit(() -> {
            try {
                UserSession session = apiClient.login(username, password);
                completeAuthentication(session);
                log.info("[AUTH] Logged in as {}", session.username());
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    mainFrame.getAuthView().setLoading(false);
                    mainFrame.showToast("Ошибка входа", ex.getMessage(), ToastOverlay.Type.ERROR);
                });
                log.warn("[AUTH] Login failed for {}: {}", username, ex.getMessage());
            }
        });
    }

    private void handleRegister(String username, String password) {
        model.setServerBaseUrl(mainFrame.getAuthView().getServerUrl());
        mainFrame.getAuthView().setLoading(true);
        executor.submit(() -> {
            try {
                UserSession session = apiClient.register(username, password);
                completeAuthentication(session);
                log.info("[AUTH] Registered user {}", session.username());
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    mainFrame.getAuthView().setLoading(false);
                    mainFrame.showToast("Ошибка регистрации", ex.getMessage(), ToastOverlay.Type.ERROR);
                });
                log.warn("[AUTH] Registration failed for {}: {}", username, ex.getMessage());
            }
        });
    }

    private void handleGoogleLogin() {
        model.setServerBaseUrl(mainFrame.getAuthView().getServerUrl());
        mainFrame.getAuthView().setLoading(true);
        executor.submit(() -> {
            HttpServer callbackServer = null;
            try {
                callbackServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                int port = callbackServer.getAddress().getPort();
                String redirectUri = "http://127.0.0.1:" + port + "/callback";
                GoogleAuthUrlResponse urlRes = apiClient.getGoogleAuthUrl(redirectUri);

                CompletableFuture<Map<String, String>> codeFuture = new CompletableFuture<>();
                callbackServer.createContext("/callback", exchange -> {
                    Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
                    String html = "<html><body style='font-family:sans-serif;background:#0b101b;color:#f1f5f9;padding:32px'>"
                            + "<h2>SyncMate</h2><p>Авторизация через Google завершена. Можно вернуться в приложение.</p>"
                            + "</body></html>";
                    byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
                    exchange.sendResponseHeaders(200, bytes.length);
                    try (OutputStream os = exchange.getResponseBody()) {
                        os.write(bytes);
                    }
                    codeFuture.complete(params);
                });
                callbackServer.start();

                if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                    throw new IllegalStateException("Системный браузер недоступен для OAuth2");
                }
                Desktop.getDesktop().browse(URI.create(urlRes.authUrl()));

                Map<String, String> callbackParams = codeFuture.get(120, TimeUnit.SECONDS);
                String err = callbackParams.get("error");
                if (err != null && !err.isBlank()) {
                    throw new IllegalStateException("Вход через Google отменён (" + err + ")");
                }
                String code = callbackParams.get("code");
                String state = callbackParams.get("state");
                if (code == null || code.isBlank() || state == null || state.isBlank()) {
                    throw new IllegalStateException("Google не вернул authorization code");
                }

                UserSession session = apiClient.loginWithGoogleCode(code, redirectUri, state);
                completeAuthentication(session);
                log.info("[AUTH] Google login succeeded for {}", session.username());
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    mainFrame.getAuthView().setLoading(false);
                    mainFrame.showToast("Вход через Google", ex.getMessage(), ToastOverlay.Type.ERROR);
                });
                log.warn("[AUTH] Google login failed: {}", ex.getMessage());
            } finally {
                if (callbackServer != null) {
                    callbackServer.stop(0);
                }
            }
        });
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> map = new HashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) {
            return map;
        }
        for (String pair : rawQuery.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String k = URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
                map.put(k, v);
            }
        }
        return map;
    }

    private void completeAuthentication(UserSession session) {
        long startNanos = System.nanoTime();
        PingStatus pingStatus;
        try {
            AuthPingResponse pingResponse = apiClient.authPing();
            long latencyMs = (System.nanoTime() - startNanos) / 1_000_000L;
            pingStatus = new PingStatus(true, true, latencyMs, "Authenticated as " + pingResponse.username());
        } catch (Exception ex) {
            long latencyMs = (System.nanoTime() - startNanos) / 1_000_000L;
            pingStatus = new PingStatus(false, true, latencyMs, ex.getMessage());
        }

        Optional<RoomData> activeRoom = Optional.empty();
        try {
            activeRoom = apiClient.getMyActiveRoom();
        } catch (Exception ex) {
            log.warn("[AUTH] Failed to fetch active room: {}", ex.getMessage());
        }

        try {
            var profile = apiClient.getMyProfile();
            SwingUtilities.invokeLater(() -> model.setUserProfile(profile));
        } catch (Exception ex) {
            log.warn("[AUTH] Failed to fetch user profile: {}", ex.getMessage());
        }

        PingStatus finalPingStatus = pingStatus;
        Optional<RoomData> finalActiveRoom = activeRoom;
        SwingUtilities.invokeLater(() -> {
            mainFrame.getAuthView().setLoading(false);
            model.setPingStatus(finalPingStatus);
            if (onAuthenticatedCallback != null) {
                onAuthenticatedCallback.run();
            }
            if (finalActiveRoom.isPresent()) {
                RoomData room = finalActiveRoom.get();
                model.setCurrentRoom(room);
                model.setActiveSection(AppSection.ROOMS);
                mainFrame.showToast(
                        "С возвращением, " + session.username(),
                        "Открыта активная комната «" + room.title() + "»",
                        ToastOverlay.Type.SUCCESS
                );
            } else {
                mainFrame.showToast(
                        "Добро пожаловать",
                        "Вы вошли как " + session.username(),
                        ToastOverlay.Type.SUCCESS
                );
            }
        });
    }

    private void handleAuthPing() {
        executor.submit(() -> {
            long startNanos = System.nanoTime();
            try {
                AuthPingResponse response = apiClient.authPing();
                long latencyMs = (System.nanoTime() - startNanos) / 1_000_000L;
                PingStatus status = new PingStatus(true, true, latencyMs, "Authenticated as " + response.username());
                SwingUtilities.invokeLater(() -> {
                    model.setPingStatus(status);
                    mainFrame.showToast("Авторизация подтверждена", "Пользователь: " + response.username() + " (" + latencyMs + " мс)", ToastOverlay.Type.SUCCESS);
                });
                log.info("[AUTH] Auth ping succeeded for {}", response.username());
            } catch (Exception ex) {
                long latencyMs = (System.nanoTime() - startNanos) / 1_000_000L;
                PingStatus status = new PingStatus(false, false, latencyMs, ex.getMessage());
                SwingUtilities.invokeLater(() -> {
                    model.setPingStatus(status);
                    mainFrame.showToast("Ошибка проверки авторизации", ex.getMessage(), ToastOverlay.Type.ERROR);
                });
                log.warn("[AUTH] Auth ping failed: {}", ex.getMessage());
            }
        });
    }

    private void handleRefresh() {
        executor.submit(() -> {
            try {
                UserSession updated = apiClient.refresh();
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Токен обновлён", "Сессия продлена для " + updated.username(), ToastOverlay.Type.SUCCESS));
                log.info("[AUTH] Token refreshed for {}", updated.username());
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Ошибка обновления токена", ex.getMessage(), ToastOverlay.Type.ERROR));
                log.warn("[AUTH] Token refresh failed: {}", ex.getMessage());
            }
        });
    }

    private void handleLogout() {
        executor.submit(() -> {
            try {
                apiClient.logout();
            } catch (Exception ex) {
                log.warn("[AUTH] Logout request failed (clearing local session): {}", ex.getMessage());
                model.clearSession();
            }
            SwingUtilities.invokeLater(() -> {
                model.setCurrentRoom(null);
                mainFrame.showToast("Выход выполнен", "Сессия завершена", ToastOverlay.Type.INFO);
            });
            log.info("[AUTH] Logged out");
        });
    }

    private void handleLogoutAll() {
        executor.submit(() -> {
            try {
                apiClient.logoutAll();
                SwingUtilities.invokeLater(() -> {
                    model.setCurrentRoom(null);
                    mainFrame.showToast("Выход со всех устройств", "Все сессии завершены", ToastOverlay.Type.INFO);
                });
                log.info("[AUTH] Logged out from all devices");
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Ошибка выхода со всех устройств", ex.getMessage(), ToastOverlay.Type.ERROR));
                log.warn("[AUTH] Logout all failed: {}", ex.getMessage());
            }
        });
    }
}
