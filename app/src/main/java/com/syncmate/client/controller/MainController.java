package com.syncmate.client.controller;

import com.syncmate.client.model.AppModel;
import com.syncmate.client.model.AppSection;
import com.syncmate.client.model.UserSession;
import com.syncmate.client.network.ApiClient;
import com.syncmate.client.network.ApiContracts.HistoryPageResponse;
import com.syncmate.client.network.ApiContracts.TrackCoordDto;
import com.syncmate.client.network.ApiContracts.WorkoutHistoryDetailDto;
import com.syncmate.client.theme.ToastOverlay;
import com.syncmate.client.view.AppShellView;
import com.syncmate.client.view.HistoryView;
import com.syncmate.client.view.LogViewerDialog;
import com.syncmate.client.view.MainFrame;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.SwingUtilities;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainController {

    private static final Logger log = LoggerFactory.getLogger(MainController.class);

    private final AppModel model;
    private final ApiClient apiClient;
    private final MainFrame mainFrame;
    private final ExecutorService executor;
    private final AuthController authController;
    private final SocialController socialController;
    private final RoomController roomController;
    private LogViewerDialog logViewerDialog;

    public MainController(AppModel model, ApiClient apiClient, MainFrame mainFrame) {
        this.model = model;
        this.apiClient = apiClient;
        this.mainFrame = mainFrame;
        this.executor = Executors.newCachedThreadPool(runnable -> {
            Thread t = new Thread(runnable, "syncmate-client-worker");
            t.setDaemon(true);
            return t;
        });

        this.authController = new AuthController(model, apiClient, mainFrame, executor);
        this.socialController = new SocialController(model, apiClient, mainFrame, executor);
        this.roomController = new RoomController(model, apiClient, mainFrame, executor, socialController);

        this.authController.setOnAuthenticatedCallback(() -> {
            roomController.refreshHubData();
            socialController.refreshAll();
        });

        wireModelListeners();
        wireShellNavigation();

        mainFrame.getAuthView().setServerUrl(model.getServerBaseUrl());
        mainFrame.getShellView().getProfileView().renderServerBaseUrl(model.getServerBaseUrl());
        mainFrame.getShellView().getProfileView().renderBetaMode(model.isBetaMode());
        mainFrame.getShellView().getActiveRoomView().setBetaMode(model.isBetaMode());

        authController.handlePing();
    }

    private void wireModelListeners() {
        AppShellView shellView = mainFrame.getShellView();

        model.onServerBaseUrlChanged(url -> SwingUtilities.invokeLater(() -> {
            mainFrame.getAuthView().setServerUrl(url);
            shellView.getProfileView().renderServerBaseUrl(url);
            roomController.reconnectForNewServer();
        }));

        model.onBetaModeChanged(beta -> SwingUtilities.invokeLater(() -> {
            shellView.getProfileView().renderBetaMode(beta);
            shellView.getActiveRoomView().setBetaMode(beta);
        }));

        model.onSessionChanged(session -> SwingUtilities.invokeLater(() -> {
            if (session != null) {
                shellView.renderSession(session);
                shellView.getProfileView().renderSession(session);
                mainFrame.showShell();
            } else {
                shellView.renderSession(null);
                shellView.getProfileView().renderSession(null);
                mainFrame.showAuth();
            }
        }));

        model.onProfileChanged(profile -> SwingUtilities.invokeLater(() -> {
            if (profile != null) {
                shellView.renderProfile(profile);
            }
        }));

        model.onRoomChanged(room -> SwingUtilities.invokeLater(() -> {
            UserSession s = model.getSession();
            shellView.getActiveRoomView().renderRoom(room, s != null ? s.userId() : null);
            shellView.showActiveRoom(room != null);
        }));

        model.onPingChanged(pingStatus -> SwingUtilities.invokeLater(() -> {
            mainFrame.getAuthView().renderPing(pingStatus);
            shellView.renderPing(pingStatus);
        }));

        model.onSectionChanged(section -> SwingUtilities.invokeLater(() ->
                shellView.showSection(section)));
    }

    private void wireShellNavigation() {
        AppShellView shellView = mainFrame.getShellView();
        shellView.setOnSectionSelected(section -> {
            if (section == AppSection.ROOMS) {
                model.setActiveSection(section);
                if (model.getCurrentRoom() == null) {
                    roomController.refreshHubData();
                    socialController.refreshAll();
                }
            } else if (section == AppSection.HISTORY) {
                model.setActiveSection(section);
                shellView.getHistoryView().showList();
                loadHistoryPage(0);
            } else if (section == AppSection.FRIENDS) {
                model.setActiveSection(section);
                socialController.refreshAll();
            } else if (section == AppSection.PROFILE) {
                model.setActiveSection(section);
                socialController.refreshProfile();
            } else {
                handleNotImplemented(formatSectionName(section));
            }
        });

        HistoryView historyView = shellView.getHistoryView();
        historyView.setOnLoadPage(this::loadHistoryPage);
        historyView.setOnOpenDetail(this::loadHistoryDetail);
        historyView.setOnLoadTrack(this::loadHistoryTrack);

        shellView.setOnOpenLogs(() -> SwingUtilities.invokeLater(() -> {
            if (logViewerDialog == null) {
                logViewerDialog = new LogViewerDialog(mainFrame);
            }
            logViewerDialog.setVisible(true);
        }));
    }

    public static String formatSectionName(AppSection section) {
        if (section == null) {
            return "Раздел";
        }
        return switch (section) {
            case ROOMS -> "Комнаты";
            case PROFILE -> "Профиль";
            case HISTORY -> "История тренировок";
            case FRIENDS -> "Друзья";
            case AI_GHOST -> "AI Ghost Runner";
        };
    }

    public void handleNotImplemented(String featureName) {
        log.info("[UI] Not implemented feature clicked: {}", featureName);
        mainFrame.showToast(
                "В разработке",
                "Функция «" + featureName + "» появится в следующих обновлениях",
                ToastOverlay.Type.NOT_IMPLEMENTED
        );
    }

    private void loadHistoryPage(int page) {
        executor.submit(() -> {
            try {
                HistoryPageResponse res = apiClient.getHistory(page, 12);
                SwingUtilities.invokeLater(() -> mainFrame.getShellView().getHistoryView().renderPage(res));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("История", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void loadHistoryDetail(Long roomId) {
        executor.submit(() -> {
            try {
                WorkoutHistoryDetailDto detail = apiClient.getHistoryDetail(roomId);
                UserSession session = model.getSession();
                Long uid = session != null ? session.userId() : null;
                SwingUtilities.invokeLater(() ->
                        mainFrame.getShellView().getHistoryView().renderDetail(detail, uid));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Детали тренировки", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void loadHistoryTrack(Long roomId, Long userId) {
        executor.submit(() -> {
            try {
                List<TrackCoordDto> coords = apiClient.getHistoryTrack(roomId, userId);
                SwingUtilities.invokeLater(() ->
                        mainFrame.getShellView().getHistoryView().renderTrack(coords, userId));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Трек участника", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    public AuthController getAuthController() {
        return authController;
    }

    public RoomController getRoomController() {
        return roomController;
    }
}
