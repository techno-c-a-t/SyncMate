package com.syncmate.client.controller;

import com.syncmate.client.model.AppModel;
import com.syncmate.client.model.AppSection;
import com.syncmate.client.model.ChatMessageData;
import com.syncmate.client.model.PublicRoomsPage;
import com.syncmate.client.model.RoomData;
import com.syncmate.client.model.RoomStatus;
import com.syncmate.client.model.UserSession;
import com.syncmate.client.network.ApiClient;
import com.syncmate.client.network.ApiException;
import com.syncmate.client.network.TelemetryWsClient;
import com.syncmate.client.theme.ToastOverlay;
import com.syncmate.client.view.ActiveRoomView;
import com.syncmate.client.view.MainFrame;
import com.syncmate.client.view.RoomsHubView;
import com.syncmate.telemetry.proto.RoomSnapshotProto;
import com.syncmate.telemetry.proto.TelemetryAckProto;
import com.syncmate.telemetry.proto.TelemetryBatchProto;
import com.syncmate.telemetry.proto.TelemetryPointProto;
import com.syncmate.telemetry.proto.WsErrorProto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;

public class RoomController {

    private static final Logger log = LoggerFactory.getLogger(RoomController.class);
    private static final int POLL_INTERVAL_MS = 3500;
    private static final int PUBLIC_PAGE_SIZE = 10;
    private static final int WS_PING_INTERVAL_MS = 20_000;
    private static final int WS_RECONNECT_DELAY_MS = 3_000;
    private static final int SIMULATOR_INTERVAL_MS = 1_000;
    private static final double METERS_PER_DEG_LAT = 111_320.0;
    private static final double SIM_BASE_LAT = 55.751244;
    private static final double SIM_BASE_LON = 37.618423;
    private static final double SIM_OVAL_RX_METERS = 70.0;
    private static final double SIM_OVAL_RY_METERS = 42.0;
    private static final double SIM_BASE_ALTITUDE_M = 150.0;
    private static final double SIM_HILL_AMPLITUDE_M = 25.0;

    private final AppModel model;
    private final ApiClient apiClient;
    private final MainFrame mainFrame;
    private final ExecutorService executor;
    private final SocialController socialController;
    private final TelemetryWsClient telemetryWsClient;
    private final Timer pollTimer;
    private final Timer wsPingTimer;
    private final Timer wsReconnectTimer;
    private final Timer simulatorTimer;

    private final List<ChatMessageData> chatMessages = new ArrayList<>();
    private Long lastChatRoomId = null;
    private Long lastTelemetryRoomId = null;

    private final java.util.Set<String> telemetryWarnings = new java.util.HashSet<>();
    private boolean simulatorRunning = false;
    private boolean personalPaused = false;
    private int simulatorSchemaVersion = 2;
    private double simTheta = 0.0;
    private double simLastLat = SIM_BASE_LAT;
    private double simLastLon = SIM_BASE_LON;
    private int simTickCount = 0;
    private double simCumulativeSteps = 0.0;

    public RoomController(
            AppModel model,
            ApiClient apiClient,
            MainFrame mainFrame,
            ExecutorService executor,
            SocialController socialController
    ) {
        this.model = model;
        this.apiClient = apiClient;
        this.mainFrame = mainFrame;
        this.executor = executor;
        this.socialController = socialController;
        this.telemetryWsClient = new TelemetryWsClient(model);

        this.pollTimer = new Timer(POLL_INTERVAL_MS, e -> pollCurrentRoomAndChat());
        this.pollTimer.setRepeats(true);

        this.wsPingTimer = new Timer(WS_PING_INTERVAL_MS, e -> telemetryWsClient.sendPing());
        this.wsPingTimer.setRepeats(true);

        this.wsReconnectTimer = new Timer(WS_RECONNECT_DELAY_MS, e -> attemptWsReconnect());
        this.wsReconnectTimer.setRepeats(false);

        this.simulatorTimer = new Timer(SIMULATOR_INTERVAL_MS, e -> sendSimulatedGpsTick());
        this.simulatorTimer.setRepeats(true);

        wireTelemetryWsCallbacks();
        wireViews();
        model.onRoomChanged(room -> SwingUtilities.invokeLater(() -> {
            if (room != null) {
                if (!room.id().equals(lastChatRoomId)) {
                    lastChatRoomId = room.id();
                    chatMessages.clear();
                    mainFrame.getShellView().getActiveRoomView().renderMessages(List.of(), false);
                    loadFullChat(room.id());
                }
                if (!room.id().equals(lastTelemetryRoomId)) {
                    enterRoomTelemetry(room);
                } else if (room.status() == RoomStatus.FINISHED && simulatorRunning) {
                    stopSimulator();
                }
                if (!pollTimer.isRunning()) {
                    pollTimer.start();
                }
            } else {
                lastChatRoomId = null;
                chatMessages.clear();
                pollTimer.stop();
                teardownTelemetry();
            }
        }));
        model.onSessionChanged(session -> SwingUtilities.invokeLater(() -> {
            if (session == null) {
                lastChatRoomId = null;
                chatMessages.clear();
                pollTimer.stop();
                teardownTelemetry();
            }
        }));
        model.onBetaModeChanged(beta -> SwingUtilities.invokeLater(() -> {
            if (!beta && simulatorRunning) {
                stopSimulator();
            }
        }));
    }

    private void wireViews() {
        RoomsHubView hubView = mainFrame.getShellView().getRoomsHubView();
        hubView.setOnCreateRoom(this::handleCreateRoom);
        hubView.setOnPreviewRoom(this::handlePreviewRoom);
        hubView.setOnJoinRoom(this::handleJoinRoom);
        hubView.setOnLoadPublicRooms(this::loadPublicRooms);
        hubView.setOnAcceptInvite(socialController::handleAcceptRoomInvite);
        hubView.setOnDeclineInvite(socialController::handleDeclineRoomInvite);
        hubView.setOnOpenFriends(() -> {
            model.setActiveSection(AppSection.FRIENDS);
            socialController.refreshAll();
        });

        ActiveRoomView activeRoomView = mainFrame.getShellView().getActiveRoomView();
        activeRoomView.setOnCopyCode(this::handleCopyCode);
        activeRoomView.setOnRefreshRoom(this::handleRefreshRoom);
        activeRoomView.setOnLeaveRoom(this::handleLeaveRoom);
        activeRoomView.setOnStartWorkout(this::handleStartWorkout);
        activeRoomView.setOnFinishWorkout(this::handleFinishWorkout);
        activeRoomView.setOnUpdateGoal(this::handleUpdateGoal);
        activeRoomView.setOnToggleEntryClosed(this::handleToggleEntryClosed);
        activeRoomView.setOnKickUser(this::handleKickUser);
        activeRoomView.setOnBanUser(this::handleBanUser);
        activeRoomView.setOnUnbanUser(this::handleUnbanUser);
        activeRoomView.setOnTransferOwner(this::handleTransferOwner);
        activeRoomView.setOnOpenInviteFriend(() -> {
            RoomData r = model.getCurrentRoom();
            if (r != null) {
                socialController.showInviteFriendDialog(r.id());
            }
        });
        activeRoomView.setOnSendChatMessage(this::handleSendChatMessage);
        activeRoomView.setOnChangeBroadcastInterval(this::handleChangeBroadcastInterval);
        activeRoomView.setOnToggleSimulator(this::handleToggleSimulator);
        activeRoomView.setOnSimulatorSchemaVersionChanged(v -> this.simulatorSchemaVersion = v);
        activeRoomView.setOnTriggerFlashBurst(this::handleTriggerFlashBurst);
        activeRoomView.setOnTogglePersonalPause(this::handleTogglePersonalPause);
        activeRoomView.setOnPersonalFinish(this::handlePersonalFinish);
    }

    public void refreshHubData() {
        if (!model.isAuthenticated()) {
            return;
        }
        loadPublicRooms(0, "");
    }

    public void reconnectForNewServer() {
        RoomData room = model.getCurrentRoom();
        if (room != null && model.isAuthenticated()) {
            enterRoomTelemetry(room);
        }
    }

    private void loadPublicRooms(int page, String query) {
        if (!model.isAuthenticated()) {
            return;
        }
        executor.submit(() -> {
            try {
                PublicRoomsPage pageResp = apiClient.getPublicRoomCodes(page, PUBLIC_PAGE_SIZE, query);
                List<RoomData> rooms = new ArrayList<>();
                for (String code : pageResp.inviteCodes()) {
                    try {
                        rooms.add(apiClient.getRoomByCode(code));
                    } catch (Exception ex) {
                        log.debug("[ROOM] Skipping unavailable public room {}: {}", code, ex.getMessage());
                    }
                }
                SwingUtilities.invokeLater(() -> mainFrame.getShellView().getRoomsHubView()
                        .renderPublicRooms(rooms, pageResp.page(), pageResp.totalPages(), pageResp.hasNext()));
            } catch (Exception ex) {
                log.warn("[ROOM] Failed to load public rooms: {}", ex.getMessage());
            }
        });
    }

    private void handleCreateRoom(
            String title,
            String goal,
            boolean isPublic,
            int broadcastIntervalSec,
            String roomMode,
            String activityType,
            String goalType,
            Double goalValue
    ) {
        if (goalType != null && !"NONE".equalsIgnoreCase(goalType)) {
            if (goalValue == null || !Double.isFinite(goalValue) || goalValue <= 0.0) {
                mainFrame.showToast(
                        "Некорректное значение цели",
                        "Введите положительное число для выбранного типа цели",
                        ToastOverlay.Type.WARNING
                );
                return;
            }
        }
        executor.submit(() -> {
            try {
                RoomData room = apiClient.createRoom(
                        title, goal, isPublic, broadcastIntervalSec,
                        roomMode, activityType, goalType, goalValue, null, null
                );
                SwingUtilities.invokeLater(() -> {
                    model.setCurrentRoom(room);
                    model.setActiveSection(AppSection.ROOMS);
                    mainFrame.showToast("Комната создана", "Код приглашения: " + room.inviteCode(), ToastOverlay.Type.SUCCESS);
                });
                log.info("[ROOM] Created room {} ({}, mode={}, activity={}, goalType={}, tick={}s)",
                        room.id(), room.inviteCode(), room.effectiveRoomMode(), room.effectiveActivityType(), room.effectiveGoalType(), room.broadcastIntervalSec());
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Не удалось создать комнату", ex.getMessage(), ToastOverlay.Type.ERROR));
                log.warn("[ROOM] Create room failed: {}", ex.getMessage());
            }
        });
    }

    public static String formatRoomStatus(RoomStatus status) {
        if (status == null) {
            return "Неизвестно";
        }
        return switch (status) {
            case WAITING -> "Ожидание";
            case TRAINING -> "Тренировка";
            case FINISHED -> "Завершена";
        };
    }

    private void handlePreviewRoom(String inviteCode) {
        executor.submit(() -> {
            try {
                RoomData preview = apiClient.getRoomByCode(inviteCode);
                SwingUtilities.invokeLater(() -> {
                    mainFrame.getShellView().getRoomsHubView().renderPreview(preview);
                    mainFrame.showToast("Комната найдена", preview.title() + " (" + formatRoomStatus(preview.status()) + ")", ToastOverlay.Type.INFO);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    mainFrame.getShellView().getRoomsHubView().renderPreview(null);
                    mainFrame.showToast("Комната не найдена", ex.getMessage(), ToastOverlay.Type.ERROR);
                });
            }
        });
    }

    private void handleJoinRoom(String inviteCode) {
        executor.submit(() -> {
            try {
                RoomData room = apiClient.joinRoom(inviteCode);
                SwingUtilities.invokeLater(() -> {
                    model.setCurrentRoom(room);
                    model.setActiveSection(AppSection.ROOMS);
                    mainFrame.showToast("Вы вошли в комнату", room.title(), ToastOverlay.Type.SUCCESS);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Не удалось войти в комнату", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handleCopyCode(String code) {
        String target = (code != null && !code.isBlank()) ? code : (model.getCurrentRoom() != null ? model.getCurrentRoom().inviteCode() : null);
        if (target == null) {
            return;
        }
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(target), null);
        mainFrame.showToast("Скопировано", "Код приглашения " + target + " скопирован", ToastOverlay.Type.INFO);
    }

    private void handleRefreshRoom() {
        RoomData room = model.getCurrentRoom();
        if (room == null) {
            return;
        }
        executor.submit(() -> {
            try {
                RoomData updated = apiClient.getRoomById(room.id());
                SwingUtilities.invokeLater(() -> {
                    model.setCurrentRoom(updated);
                    mainFrame.showToast("Комната обновлена", "Статус: " + formatRoomStatus(updated.status()), ToastOverlay.Type.INFO);
                    if (!telemetryWsClient.isConnected() && Objects.equals(lastTelemetryRoomId, updated.id())) {
                        telemetryWsClient.connect(updated.id());
                    }
                });
                pollChatMessages(room.id());
                loadInitialTelemetrySnapshot(room.id());
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Не удалось обновить комнату", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handleLeaveRoom() {
        RoomData room = model.getCurrentRoom();
        if (room == null) {
            return;
        }
        executor.submit(() -> {
            try {
                apiClient.leaveRoom(room.id());
                SwingUtilities.invokeLater(() -> {
                    model.setCurrentRoom(null);
                    mainFrame.showToast("Вы вышли из комнаты", room.title(), ToastOverlay.Type.INFO);
                    refreshHubData();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Не удалось выйти из комнаты", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handleStartWorkout() {
        RoomData room = model.getCurrentRoom();
        if (room == null) return;
        executor.submit(() -> {
            try {
                RoomData updated = apiClient.startWorkout(room.id());
                SwingUtilities.invokeLater(() -> {
                    model.setCurrentRoom(updated);
                    mainFrame.showToast("Тренировка начата", updated.title(), ToastOverlay.Type.SUCCESS);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Не удалось начать тренировку", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handleFinishWorkout() {
        RoomData room = model.getCurrentRoom();
        if (room == null) return;
        executor.submit(() -> {
            try {
                RoomData updated = apiClient.finishWorkout(room.id());
                SwingUtilities.invokeLater(() -> {
                    model.setCurrentRoom(updated);
                    mainFrame.showToast("Тренировка завершена", updated.title(), ToastOverlay.Type.SUCCESS);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Не удалось завершить тренировку", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handleUpdateGoal(String newGoal) {
        RoomData room = model.getCurrentRoom();
        if (room == null) return;
        executor.submit(() -> {
            try {
                RoomData updated = apiClient.updateGoal(room.id(), newGoal);
                SwingUtilities.invokeLater(() -> {
                    model.setCurrentRoom(updated);
                    mainFrame.showToast("Цель обновлена", updated.goal(), ToastOverlay.Type.SUCCESS);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Не удалось обновить цель", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handleToggleEntryClosed(boolean closed) {
        RoomData room = model.getCurrentRoom();
        if (room == null) return;
        executor.submit(() -> {
            try {
                RoomData updated = apiClient.setEntryClosed(room.id(), closed);
                SwingUtilities.invokeLater(() -> {
                    model.setCurrentRoom(updated);
                    mainFrame.showToast(closed ? "Вход закрыт" : "Вход открыт", updated.title(), ToastOverlay.Type.INFO);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Ошибка", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handleKickUser(Long targetUserId) {
        RoomData room = model.getCurrentRoom();
        if (room == null) return;
        executor.submit(() -> {
            try {
                RoomData updated = apiClient.kickUser(room.id(), targetUserId);
                SwingUtilities.invokeLater(() -> {
                    model.setCurrentRoom(updated);
                    mainFrame.showToast("Участник исключён", "Доступ можно вернуть по коду", ToastOverlay.Type.INFO);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Ошибка", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handleBanUser(Long targetUserId) {
        RoomData room = model.getCurrentRoom();
        if (room == null) return;
        executor.submit(() -> {
            try {
                RoomData updated = apiClient.banUser(room.id(), targetUserId);
                SwingUtilities.invokeLater(() -> {
                    model.setCurrentRoom(updated);
                    mainFrame.showToast("Пользователь заблокирован", "Вход в комнату запрещён", ToastOverlay.Type.INFO);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Ошибка", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handleUnbanUser(Long targetUserId) {
        RoomData room = model.getCurrentRoom();
        if (room == null) return;
        executor.submit(() -> {
            try {
                RoomData updated = apiClient.unbanUser(room.id(), targetUserId);
                SwingUtilities.invokeLater(() -> {
                    model.setCurrentRoom(updated);
                    mainFrame.showToast("Блокировка снята", "Пользователь снова может войти", ToastOverlay.Type.SUCCESS);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Ошибка", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handleTransferOwner(Long newOwnerId) {
        RoomData room = model.getCurrentRoom();
        if (room == null) return;
        executor.submit(() -> {
            try {
                RoomData updated = apiClient.transferOwner(room.id(), newOwnerId);
                SwingUtilities.invokeLater(() -> {
                    model.setCurrentRoom(updated);
                    mainFrame.showToast("Права переданы", "Новый владелец: " + updated.ownerUsername(), ToastOverlay.Type.SUCCESS);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Ошибка передачи прав", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void loadFullChat(Long roomId) {
        executor.submit(() -> {
            try {
                List<ChatMessageData> msgs = apiClient.getChatMessages(roomId, null);
                SwingUtilities.invokeLater(() -> {
                    if (model.getCurrentRoom() != null && model.getCurrentRoom().id().equals(roomId)) {
                        chatMessages.clear();
                        chatMessages.addAll(msgs);
                        mainFrame.getShellView().getActiveRoomView().renderMessages(List.copyOf(chatMessages), true);
                    }
                });
            } catch (Exception ex) {
                log.debug("[CHAT] Failed to load chat: {}", ex.getMessage());
            }
        });
    }

    private void pollChatMessages(Long roomId) {
        Long afterId = chatMessages.isEmpty() ? null : chatMessages.get(chatMessages.size() - 1).id();
        try {
            List<ChatMessageData> delta = apiClient.getChatMessages(roomId, afterId);
            if (!delta.isEmpty()) {
                SwingUtilities.invokeLater(() -> {
                    if (model.getCurrentRoom() != null && model.getCurrentRoom().id().equals(roomId)) {
                        chatMessages.addAll(delta);
                        mainFrame.getShellView().getActiveRoomView().renderMessages(List.copyOf(chatMessages), true);
                    }
                });
            }
        } catch (ApiException ex) {
            log.debug("[CHAT] Poll failed: {}", ex.getMessage());
        }
    }

    private void handleSendChatMessage(String content) {
        RoomData room = model.getCurrentRoom();
        if (room == null) return;
        executor.submit(() -> {
            try {
                ChatMessageData created = apiClient.sendChatMessage(room.id(), content);
                SwingUtilities.invokeLater(() -> {
                    if (chatMessages.stream().noneMatch(m -> m.id().equals(created.id()))) {
                        chatMessages.add(created);
                    }
                    mainFrame.getShellView().getActiveRoomView().renderMessages(List.copyOf(chatMessages), true);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Не удалось отправить сообщение", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void pollCurrentRoomAndChat() {
        RoomData room = model.getCurrentRoom();
        UserSession session = model.getSession();
        if (room == null || session == null || !model.isAuthenticated()) {
            pollTimer.stop();
            return;
        }
        executor.submit(() -> {
            try {
                RoomData updated = apiClient.getRoomById(room.id());
                if (!updated.hasParticipant(session.userId())) {
                    SwingUtilities.invokeLater(() -> {
                        model.setCurrentRoom(null);
                        mainFrame.showToast("Вы удалены из комнаты", "Владелец исключил вас или вы вышли", ToastOverlay.Type.WARNING);
                        refreshHubData();
                    });
                    return;
                }
                SwingUtilities.invokeLater(() -> {
                    if (model.getCurrentRoom() != null && model.getCurrentRoom().id().equals(updated.id())) {
                        model.setCurrentRoom(updated);
                    }
                });
                pollChatMessages(room.id());
            } catch (Exception ex) {
                log.debug("[ROOM] Background poll failed: {}", ex.getMessage());
            }
        });
    }

    // --- Live Telemetry WebSocket & GPS Simulator ---

    private void wireTelemetryWsCallbacks() {
        telemetryWsClient.setOnConnected(() -> SwingUtilities.invokeLater(() -> {
            RoomData room = model.getCurrentRoom();
            if (room == null) {
                telemetryWsClient.close();
                return;
            }
            wsReconnectTimer.stop();
            if (!wsPingTimer.isRunning()) {
                wsPingTimer.start();
            }
            mainFrame.getShellView().getActiveRoomView()
                    .setWsConnected(true, room.broadcastIntervalSec());
        }));

        telemetryWsClient.setOnDisconnected(() -> SwingUtilities.invokeLater(() -> {
            wsPingTimer.stop();
            mainFrame.getShellView().getActiveRoomView().setWsConnected(false, 0);
            RoomData room = model.getCurrentRoom();
            if (model.isAuthenticated() && room != null && Objects.equals(room.id(), lastTelemetryRoomId)) {
                wsReconnectTimer.restart();
            }
        }));

        telemetryWsClient.setOnRoomSnapshot(snapshot -> SwingUtilities.invokeLater(() -> {
            RoomData room = model.getCurrentRoom();
            if (room == null || room.id() != snapshot.getRoomId()) {
                return;
            }
            UserSession session = model.getSession();
            Long currentUserId = session != null ? session.userId() : null;
            mainFrame.getShellView().getActiveRoomView().applyTelemetrySnapshot(snapshot, currentUserId);
        }));

        telemetryWsClient.setOnTelemetryAck(ack -> SwingUtilities.invokeLater(() -> {
            log.debug("[TELEMETRY] ACK accepted={}, rejected={}, dist={}m, steps={}, kcal={}, finished={}",
                    ack.getAcceptedCount(), ack.getRejectedCount(), Math.round(ack.getTotalDistanceMeters()),
                    ack.getTotalSteps(), Math.round(ack.getCaloriesBurned()), ack.getPersonalFinished());
            if (ack.getAcceptedCount() > 0 && ack.getRejectedCount() == 0) telemetryWarnings.clear();
            if (ack.getRejectedCount() > 0 && telemetryWarnings.add("POINT_REJECTED")) {
                mainFrame.showToast(
                        "GPS",
                        "Часть точек пропущена. Запись продолжается.",
                        ToastOverlay.Type.WARNING
                );
            }
            if (ack.getPersonalFinished() && simulatorRunning) {
                stopSimulator();
                String reason = ack.getFinishReason();
                boolean byGoal = reason != null && reason.toUpperCase().contains("GOAL");
                mainFrame.showToast(
                        byGoal ? "Цель достигнута!" : "Личный финиш",
                        byGoal ? "Авто-финиш выполнен, симулятор остановлен" : "Ваш забег завершён, симулятор остановлен",
                        ToastOverlay.Type.SUCCESS
                );
                RoomData room = model.getCurrentRoom();
                if (room != null) {
                    loadInitialTelemetrySnapshot(room.id());
                }
            }
        }));

        telemetryWsClient.setOnRoomStatus(statusStr -> SwingUtilities.invokeLater(() -> {
            log.info("[TELEMETRY] Room status update via WS: {}", statusStr);
            if ("FINISHED".equalsIgnoreCase(statusStr)) {
                stopSimulator();
            }
            RoomData room = model.getCurrentRoom();
            if (room != null) {
                executor.submit(() -> {
                    try {
                        RoomData updated = apiClient.getRoomById(room.id());
                        SwingUtilities.invokeLater(() -> {
                            if (model.getCurrentRoom() != null && model.getCurrentRoom().id().equals(updated.id())) {
                                model.setCurrentRoom(updated);
                            }
                        });
                    } catch (Exception ex) {
                        log.debug("[TELEMETRY] Failed to refresh room after WS status: {}", ex.getMessage());
                    }
                });
            }
        }));

        telemetryWsClient.setOnError(err -> SwingUtilities.invokeLater(() -> {
            if (!telemetryWarnings.add(err.getErrorCode())) return;
            if ("INVALID_ROOM_STATE".equals(err.getErrorCode())) stopSimulator();
            log.warn("[TELEMETRY] WS error {}: {}", err.getErrorCode(), err.getMessage());
            mainFrame.showToast("Ошибка телеметрии", err.getMessage(), ToastOverlay.Type.ERROR);
        }));
    }

    private void enterRoomTelemetry(RoomData room) {
        telemetryWarnings.clear();
        stopSimulator();
        personalPaused = false;
        wsReconnectTimer.stop();
        wsPingTimer.stop();
        telemetryWsClient.close();

        lastTelemetryRoomId = room.id();
        simTheta = 0.0;
        simTickCount = 0;
        simCumulativeSteps = 0.0;
        simLastLat = SIM_BASE_LAT;
        simLastLon = SIM_BASE_LON + SIM_OVAL_RX_METERS / (METERS_PER_DEG_LAT * Math.cos(Math.toRadians(SIM_BASE_LAT)));

        ActiveRoomView view = mainFrame.getShellView().getActiveRoomView();
        simulatorSchemaVersion = view.getSimulatorSchemaVersion();
        view.clearTelemetry();
        view.setWsConnected(false, room.broadcastIntervalSec());

        loadInitialTelemetrySnapshot(room.id());
        telemetryWsClient.connect(room.id());
    }

    private void teardownTelemetry() {
        stopSimulator();
        personalPaused = false;
        wsReconnectTimer.stop();
        wsPingTimer.stop();
        lastTelemetryRoomId = null;
        telemetryWsClient.close();
        mainFrame.getShellView().getActiveRoomView().clearTelemetry();
    }

    private void attemptWsReconnect() {
        RoomData room = model.getCurrentRoom();
        if (model.isAuthenticated() && room != null && Objects.equals(room.id(), lastTelemetryRoomId)
                && !telemetryWsClient.isConnected()) {
            log.info("[TELEMETRY] Attempting WS reconnect for room {}", room.id());
            telemetryWsClient.connect(room.id());
        }
    }

    private void loadInitialTelemetrySnapshot(Long roomId) {
        executor.submit(() -> {
            try {
                RoomSnapshotProto snapshot = apiClient.getTelemetrySnapshotProto(roomId);
                SwingUtilities.invokeLater(() -> {
                    RoomData current = model.getCurrentRoom();
                    if (current != null && current.id().equals(roomId)) {
                        UserSession session = model.getSession();
                        Long currentUserId = session != null ? session.userId() : null;
                        mainFrame.getShellView().getActiveRoomView().applyTelemetrySnapshot(snapshot, currentUserId);
                    }
                });
            } catch (Exception ex) {
                log.debug("[TELEMETRY] Initial snapshot load skipped/failed for room {}: {}", roomId, ex.getMessage());
            }
        });
    }

    private void handleChangeBroadcastInterval(int broadcastIntervalSec) {
        RoomData room = model.getCurrentRoom();
        if (room == null) {
            return;
        }
        executor.submit(() -> {
            try {
                RoomData updated = apiClient.updateBroadcastInterval(room.id(), broadcastIntervalSec);
                SwingUtilities.invokeLater(() -> {
                    model.setCurrentRoom(updated);
                    mainFrame.getShellView().getActiveRoomView()
                            .setWsConnected(telemetryWsClient.isConnected(), updated.broadcastIntervalSec());
                    mainFrame.showToast(
                            "Интервал рассылки обновлён",
                            "Тик телеметрии: каждые " + updated.broadcastIntervalSec() + "с",
                            ToastOverlay.Type.SUCCESS
                    );
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Не удалось изменить интервал", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handleToggleSimulator(boolean start) {
        if (!start) {
            stopSimulator();
            mainFrame.showToast("Симулятор GPS остановлен", "Передача тестовых точек прекращена", ToastOverlay.Type.INFO);
            return;
        }
        RoomData room = model.getCurrentRoom();
        if (room == null) {
            return;
        }
        if (room.status() != RoomStatus.TRAINING) {
            mainFrame.showToast(
                    "Тренировка не запущена",
                    "Симулятор отправляет точки только в статусе «Идет тренировка»",
                    ToastOverlay.Type.WARNING
            );
            mainFrame.getShellView().getActiveRoomView().setSimulatorRunning(false);
            return;
        }
        if (!telemetryWsClient.isConnected()) {
            telemetryWsClient.connect(room.id());
        }
        simulatorSchemaVersion = mainFrame.getShellView().getActiveRoomView().getSimulatorSchemaVersion();
        simulatorRunning = true;
        mainFrame.getShellView().getActiveRoomView().setSimulatorRunning(true);
        if (!personalPaused) {
            if (!simulatorTimer.isRunning()) {
                simulatorTimer.start();
            }
            sendSimulatedGpsTick();
        }
        mainFrame.showToast(
                "Симулятор GPS запущен",
                personalPaused
                        ? "Схема v" + simulatorSchemaVersion + " • на паузе до продолжения забега"
                        : "Схема v" + simulatorSchemaVersion + " • ~3.2 м/с, ~170 шаг/мин, рельеф ±25 м",
                ToastOverlay.Type.SUCCESS
        );
    }

    private void handleTogglePersonalPause(boolean pause) {
        RoomData room = model.getCurrentRoom();
        if (room == null) {
            return;
        }
        if (room.isMarathon()) {
            mainFrame.showToast(
                    "Пауза недоступна",
                    "В режиме «Марафон» личная пауза отключена",
                    ToastOverlay.Type.WARNING
            );
            return;
        }
        executor.submit(() -> {
            try {
                if (pause) {
                    apiClient.pausePersonal(room.id());
                } else {
                    apiClient.resumePersonal(room.id());
                }
                SwingUtilities.invokeLater(() -> {
                    personalPaused = pause;
                    if (pause) {
                        if (simulatorTimer.isRunning()) {
                            simulatorTimer.stop();
                        }
                    } else if (simulatorRunning) {
                        RoomData current = model.getCurrentRoom();
                        if (current != null && current.status() == RoomStatus.TRAINING) {
                            if (!simulatorTimer.isRunning()) {
                                simulatorTimer.start();
                            }
                            sendSimulatedGpsTick();
                        }
                    }
                    mainFrame.showToast(
                            pause ? "Личная пауза" : "Тренировка продолжена",
                            pause ? "Учёт времени и телеметрии приостановлен" : "Вы снова в активном забеге",
                            ToastOverlay.Type.INFO
                    );
                });
                loadInitialTelemetrySnapshot(room.id());
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Не удалось изменить паузу", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handlePersonalFinish() {
        RoomData room = model.getCurrentRoom();
        if (room == null) {
            return;
        }
        executor.submit(() -> {
            try {
                apiClient.finishPersonal(room.id());
                SwingUtilities.invokeLater(() -> {
                    personalPaused = false;
                    if (simulatorRunning) {
                        stopSimulator();
                    }
                    mainFrame.showToast(
                            "Личный финиш зафиксирован",
                            "Вы можете наблюдать за остальными участниками до завершения комнаты",
                            ToastOverlay.Type.SUCCESS
                    );
                });
                loadInitialTelemetrySnapshot(room.id());
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Не удалось зафиксировать финиш", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void stopSimulator() {
        simulatorRunning = false;
        simulatorTimer.stop();
        mainFrame.getShellView().getActiveRoomView().setSimulatorRunning(false);
    }

    private void sendSimulatedGpsTick() {
        RoomData room = model.getCurrentRoom();
        if (!simulatorRunning || room == null) {
            stopSimulator();
            return;
        }
        if (personalPaused) {
            return;
        }
        if (room.status() != RoomStatus.TRAINING) {
            if (room.status() == RoomStatus.FINISHED) {
                stopSimulator();
            }
            return;
        }
        if (!telemetryWsClient.isConnected()) {
            return;
        }

        double speedMps = 3.2 + 0.15 * Math.sin(simTickCount * 0.2);
        if (simTickCount > 0) {
            double dsPerRad = Math.hypot(
                    SIM_OVAL_RX_METERS * Math.sin(simTheta),
                    SIM_OVAL_RY_METERS * Math.cos(simTheta));
            double dTheta = speedMps / Math.max(1.0, dsPerRad);
            simTheta = (simTheta + dTheta) % (2.0 * Math.PI);
        }

        double dx = SIM_OVAL_RX_METERS * Math.cos(simTheta);
        double dy = SIM_OVAL_RY_METERS * Math.sin(simTheta);
        double lat = SIM_BASE_LAT + dy / METERS_PER_DEG_LAT;
        double lon = SIM_BASE_LON + dx / (METERS_PER_DEG_LAT * Math.cos(Math.toRadians(SIM_BASE_LAT)));

        simLastLat = lat;
        simLastLon = lon;
        int heartRate = (int) Math.round(155.0 + 9.0 * Math.sin(simTickCount * 0.17));
        double stepsPerSec = (170.0 + 4.0 * Math.sin(simTickCount * 0.23)) / 60.0;
        simCumulativeSteps += stepsPerSec;
        int cumulativeSteps = Math.max(1, (int) Math.round(simCumulativeSteps));
        float altitudeM = (float) (SIM_BASE_ALTITUDE_M + SIM_HILL_AMPLITUDE_M * Math.sin(simTheta));
        simTickCount++;

        TelemetryPointProto.Builder pointBuilder = TelemetryPointProto.newBuilder()
                .setLat(lat)
                .setLon(lon)
                .setTimestampMs(System.currentTimeMillis());

        int schema = simulatorSchemaVersion;
        if (schema == 2) {
            pointBuilder.setSpeedMps((float) speedMps);
            pointBuilder.setHeartRate(heartRate);
            pointBuilder.setAltitudeM(altitudeM);
            pointBuilder.setSteps(cumulativeSteps);
            pointBuilder.setAccuracyM(4.5f);
        }

        TelemetryBatchProto batch = TelemetryBatchProto.newBuilder()
                .setSchemaVersion(schema)
                .addPoints(pointBuilder.build())
                .build();

        telemetryWsClient.sendBatch(batch);
    }

    private void handleTriggerFlashBurst() {
        RoomData room = model.getCurrentRoom();
        if (room == null || room.status() != RoomStatus.TRAINING) {
            mainFrame.showToast(
                    "Тренировка не запущена",
                    "Вброс флеша доступен во время активной тренировки",
                    ToastOverlay.Type.WARNING
            );
            return;
        }
        if (!telemetryWsClient.isConnected()) {
            mainFrame.showToast(
                    "WebSocket отключён",
                    "Дождитесь подключения WS перед отправкой точки",
                    ToastOverlay.Type.WARNING
            );
            return;
        }

        double cheatLat = simLastLat + 500.0 / METERS_PER_DEG_LAT;
        double cheatLon = simLastLon;
        int schema = mainFrame.getShellView().getActiveRoomView().getSimulatorSchemaVersion();

        TelemetryPointProto.Builder pointBuilder = TelemetryPointProto.newBuilder()
                .setLat(cheatLat)
                .setLon(cheatLon)
                .setTimestampMs(System.currentTimeMillis());
        if (schema == 2) {
            pointBuilder.setSpeedMps(500.0f);
            pointBuilder.setHeartRate(165);
        }

        TelemetryBatchProto batch = TelemetryBatchProto.newBuilder()
                .setSchemaVersion(schema)
                .addPoints(pointBuilder.build())
                .build();

        telemetryWsClient.sendBatch(batch);
        mainFrame.showToast(
                "Вброс флеша отправлен",
                "Отправлена точка со скачком +500 м для проверки анти-чита",
                ToastOverlay.Type.INFO
        );
    }
}
