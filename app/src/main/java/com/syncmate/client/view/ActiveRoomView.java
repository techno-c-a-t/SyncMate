package com.syncmate.client.view;

import com.syncmate.client.model.ChatMessageData;
import com.syncmate.client.model.RoomData;
import com.syncmate.client.model.RoomMember;
import com.syncmate.client.model.RoomStatus;
import com.syncmate.client.theme.AvatarBadge;
import com.syncmate.client.theme.ParticipantTelemetryCard;
import com.syncmate.client.theme.RoundedPanel;
import com.syncmate.client.theme.SegmentedControl;
import com.syncmate.client.theme.StatTile;
import com.syncmate.client.theme.StatusBadge;
import com.syncmate.client.theme.ThemeMetrics;
import com.syncmate.client.theme.ThemePalette;
import com.syncmate.client.theme.ThemeTypography;
import com.syncmate.client.theme.UiFactory;
import com.syncmate.client.theme.VectorIcons;
import com.syncmate.telemetry.proto.ParticipantSnapshotProto;
import com.syncmate.telemetry.proto.RoomSnapshotProto;
import net.miginfocom.swing.MigLayout;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Active training room view with Bento metrics, owner controls, moderation, participants, and live room chat.
 */
public class ActiveRoomView extends JPanel {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());
    private static final int[] BROADCAST_INTERVALS = {1, 2, 5, 10};
    private static final int INTERPOLATION_TICK_MS = 80;

    private final RoundedPanel headerCard;
    private final JLabel roomTitleLabel;
    private final StatusBadge statusBadge;
    private final StatusBadge modeBadge;
    private final StatusBadge visibilityBadge;
    private final StatusBadge entryClosedBadge;

    private final StatTile inviteTile;
    private final StatTile membersTile;
    private final StatTile goalTile;
    private final StatTile stopwatchTile;
    private final Timer stopwatchTimer;

    private final StatusBadge wsStatusBadge;
    private final JPanel ownerIntervalPanel;
    private final SegmentedControl intervalControl;
    private final RoundedPanel simulatorBar;
    private final JButton simStartBtn;
    private final JButton simStopBtn;
    private final SegmentedControl simVersionControl;
    private final JButton flashBurstBtn;
    private final JPanel telemetryGridPanel;
    private final Timer interpolationTimer;

    private final JPanel ownerControlsPanel;
    private final JButton startBtn;
    private final JButton finishBtn;
    private final JTextField goalInput;
    private final JButton saveGoalBtn;
    private final JButton toggleEntryBtn;
    private final JTextArea nonOwnerNote;
    private final JPanel personalSectionPanel;
    private final JButton personalPauseBtn;
    private final JButton personalFinishBtn;
    private final JLabel marathonPauseHintLabel;

    private final RoundedPanel participantsCard;
    private final JButton inviteFriendBtn;
    private final JPanel participantsListPanel;

    private final RoundedPanel moderationCard;
    private final JPanel moderationListPanel;

    private final StatusBadge chatCountBadge;
    private final JPanel chatMessagesPanel;
    private final JScrollPane chatScrollPane;
    private final JTextField chatInput;
    private final JButton sendChatBtn;

    private String currentInviteCode = "";
    private boolean currentEntryClosed = false;
    private int currentBroadcastIntervalSec = 2;
    private boolean wsConnected = false;
    private boolean suppressIntervalCallback = false;

    private RoomStatus currentRoomStatus = RoomStatus.WAITING;
    private boolean currentRoomIsMarathon = false;
    private long roomStartedAtMs = 0L;
    private long roomFinishedAtMs = 0L;
    private String currentStopwatchText = "00:00";
    private boolean currentUserPaused = false;
    private boolean currentUserPersonalFinished = false;
    private boolean betaMode = false;

    private RoomSnapshotProto latestSnapshot;
    private Long telemetryCurrentUserId;
    private long snapshotReceivedAtMs;
    private long interpolationDurationMs = 2000L;
    private final Map<Long, ParticipantInterpState> interpStates = new HashMap<>();
    private final Map<Long, ParticipantTelemetryCard> telemetryCards = new LinkedHashMap<>();
    private List<Long> renderedParticipantOrder = List.of();

    private Consumer<String> onCopyCode;
    private Runnable onRefreshRoom;
    private Runnable onLeaveRoom;
    private Runnable onStartWorkout;
    private Runnable onFinishWorkout;
    private Consumer<String> onUpdateGoal;
    private Consumer<Boolean> onToggleEntryClosed;
    private Consumer<Long> onKickUser;
    private Consumer<Long> onBanUser;
    private Consumer<Long> onUnbanUser;
    private Consumer<Long> onTransferOwner;
    private Runnable onOpenInviteFriend;
    private Consumer<String> onSendChatMessage;
    private Consumer<String> onNotImplemented;
    private IntConsumer onChangeBroadcastInterval;
    private Consumer<Boolean> onToggleSimulator;
    private IntConsumer onSimulatorSchemaVersionChanged;
    private Runnable onTriggerFlashBurst;
    private Consumer<Boolean> onTogglePersonalPause;
    private Runnable onPersonalFinish;

    public ActiveRoomView() {
        super(new MigLayout("fillx, wrap 1, insets 24", "[grow, fill, 0::]", "[]16[]16[]16[]"));
        setBackground(ThemePalette.BG_APP);

        this.interpolationTimer = new Timer(INTERPOLATION_TICK_MS, e -> renderInterpolatedFrame());
        this.interpolationTimer.setRepeats(true);

        this.stopwatchTimer = new Timer(1000, e -> updateStopwatchDisplay());
        this.stopwatchTimer.setRepeats(true);

        // 1. Hero Header Card
        headerCard = UiFactory.card(
                new MigLayout("fillx, insets 18 22 18 22", "[grow, fill, 0::]16[]", "[center]"));

        JPanel titleGroup = new JPanel(new MigLayout("insets 0, gap 8, hidemode 3", "[0::][][][][]", "[center]"));
        titleGroup.setOpaque(false);
        roomTitleLabel = UiFactory.titleLabel("Комната тренировки");
        statusBadge = UiFactory.badge("Ожидание", StatusBadge.Variant.WARNING);
        modeBadge = UiFactory.badge("Марафон", StatusBadge.Variant.PURPLE);
        modeBadge.setToolTipText("Режим «Марафон»: личная пауза отключена");
        modeBadge.setVisible(false);
        visibilityBadge = UiFactory.badge("Приватная", StatusBadge.Variant.NEUTRAL);
        entryClosedBadge = UiFactory.badge("Вход закрыт", StatusBadge.Variant.DANGER);
        entryClosedBadge.setVisible(false);
        titleGroup.add(roomTitleLabel, "wmin 0");
        titleGroup.add(statusBadge);
        titleGroup.add(modeBadge, "hidemode 3");
        titleGroup.add(visibilityBadge);
        titleGroup.add(entryClosedBadge, "hidemode 3");

        JPanel headerActions = new JPanel(new MigLayout("insets 0, gap 10", "[][]", "[center]"));
        headerActions.setOpaque(false);
        JButton refreshBtn = UiFactory.iconButton(VectorIcons.Kind.REFRESH, "Обновить комнату");
        refreshBtn.addActionListener(e -> {
            if (onRefreshRoom != null) {
                onRefreshRoom.run();
            }
        });
        JButton leaveBtn = UiFactory.dangerOutlineButton("Выйти");
        leaveBtn.addActionListener(e -> {
            if (onLeaveRoom != null) {
                onLeaveRoom.run();
            }
        });
        headerActions.add(refreshBtn);
        headerActions.add(leaveBtn, "h 36!");

        headerCard.add(titleGroup, "growx, wmin 0");
        headerCard.add(headerActions, "align right");
        add(headerCard, "growx");

        // 2. 4-Column Bento Metrics Strip (with live stopwatch)
        JPanel metricsStrip = new JPanel(new MigLayout(
                "insets 0, fillx",
                "[grow, sg tile, fill, 0::]14[grow, sg tile, fill, 0::]14[grow, sg tile, fill, 0::]14[grow, sg tile, fill, 0::]",
                "[fill]"));
        metricsStrip.setOpaque(false);

        inviteTile = new StatTile(VectorIcons.Kind.KEY, ThemePalette.ACCENT, "Инвайт-код", "—");
        inviteTile.setValueFont(ThemeTypography.MONO_LARGE);
        JButton copyBtn = UiFactory.iconButton(VectorIcons.Kind.COPY, "Копировать код");
        copyBtn.addActionListener(e -> {
            if (onCopyCode != null && !currentInviteCode.isBlank()) {
                onCopyCode.accept(currentInviteCode);
            }
        });
        inviteTile.setActionButton(copyBtn);

        membersTile = new StatTile(VectorIcons.Kind.RUNNER, ThemePalette.INFO, "Участники", "0 чел.");
        goalTile = new StatTile(VectorIcons.Kind.TARGET, ThemePalette.PURPLE, "Цель тренировки", "Не задана");
        stopwatchTile = new StatTile(VectorIcons.Kind.WATCH, ThemePalette.ACCENT, "Время забега", "00:00");
        stopwatchTile.setValueFont(ThemeTypography.MONO_LARGE);

        metricsStrip.add(inviteTile, "grow");
        metricsStrip.add(membersTile, "grow");
        metricsStrip.add(goalTile, "grow");
        metricsStrip.add(stopwatchTile, "grow");
        add(metricsStrip, "growx");

        // 2.5. Main Telemetry Section: Trajectories & Participant Progress
        RoundedPanel telemetryCard = UiFactory.card(
                new MigLayout("fillx, insets 20, wrap 1, gapy 14", "[grow, fill, 0::]", ""));

        JPanel telemetryHeader = new JPanel(new MigLayout("insets 0, fillx, gap 12", "[grow, fill, 0::][]", "[center]"));
        telemetryHeader.setOpaque(false);

        JPanel telemetryTitleGroup = new JPanel(new MigLayout("insets 0, gap 10", "[][]", "[center]"));
        telemetryTitleGroup.setOpaque(false);
        telemetryTitleGroup.add(UiFactory.sectionLabel("Траектории и прогресс участников"));
        wsStatusBadge = UiFactory.badge("Отключён", StatusBadge.Variant.NEUTRAL);
        telemetryTitleGroup.add(wsStatusBadge);

        ownerIntervalPanel = new JPanel(new MigLayout("insets 0, gap 8", "[][220!]", "[center]"));
        ownerIntervalPanel.setOpaque(false);
        ownerIntervalPanel.add(UiFactory.mutedLabel("Тик:"));
        intervalControl = new SegmentedControl(List.of("1с", "2с", "5с", "10с"));
        intervalControl.setSelectedIndex(1);
        intervalControl.setOnSelected(idx -> {
            if (!suppressIntervalCallback && onChangeBroadcastInterval != null
                    && idx >= 0 && idx < BROADCAST_INTERVALS.length) {
                onChangeBroadcastInterval.accept(BROADCAST_INTERVALS[idx]);
            }
        });
        ownerIntervalPanel.add(intervalControl, "growx");
        ownerIntervalPanel.setVisible(false);

        telemetryHeader.add(telemetryTitleGroup, "growx");
        telemetryHeader.add(ownerIntervalPanel, "align right, hidemode 3");
        telemetryCard.add(telemetryHeader, "growx");

        // GPS Simulator Toolbar (hidden in non-beta mode on PC)
        simulatorBar = new RoundedPanel(
                new MigLayout("insets 8 12 8 12, fillx, gap 10", "[][][110!][grow, fill, 0::][]", "[center]"),
                ThemeMetrics.RADIUS_INPUT,
                ThemePalette.BG_SURFACE_ALT,
                ThemePalette.BORDER);

        JLabel simLabel = UiFactory.mutedLabel("Симулятор GPS:");
        simLabel.setFont(ThemeTypography.BODY_BOLD);

        simStartBtn = UiFactory.primaryButton("Запустить симулятор GPS");
        simStartBtn.setIcon(VectorIcons.of(VectorIcons.Kind.PLAY, 14, ThemePalette.BG_APP));
        simStartBtn.setIconTextGap(6);
        simStartBtn.addActionListener(e -> {
            if (onToggleSimulator != null) {
                onToggleSimulator.accept(true);
            }
        });

        simStopBtn = UiFactory.dangerOutlineButton("Стоп");
        simStopBtn.setIcon(VectorIcons.of(VectorIcons.Kind.STOP, 14, ThemePalette.DANGER));
        simStopBtn.setIconTextGap(6);
        simStopBtn.setVisible(false);
        simStopBtn.addActionListener(e -> {
            if (onToggleSimulator != null) {
                onToggleSimulator.accept(false);
            }
        });

        JPanel simBtnWrap = new JPanel(new MigLayout("insets 0, gap 0", "[][]", "[center]"));
        simBtnWrap.setOpaque(false);
        simBtnWrap.add(simStartBtn, "h 34!, hidemode 3");
        simBtnWrap.add(simStopBtn, "h 34!, hidemode 3");

        simVersionControl = new SegmentedControl(List.of("v1", "v2"));
        simVersionControl.setSelectedIndex(1);
        simVersionControl.setOnSelected(idx -> {
            if (onSimulatorSchemaVersionChanged != null) {
                onSimulatorSchemaVersionChanged.accept(idx == 0 ? 1 : 2);
            }
        });

        JPanel simSpacer = new JPanel();
        simSpacer.setOpaque(false);

        flashBurstBtn = UiFactory.dangerOutlineButton("Вброс флеша");
        flashBurstBtn.setToolTipText("Отправить GPS-точку со скачком +500 м для проверки мягкого анти-чита");
        flashBurstBtn.addActionListener(e -> {
            if (onTriggerFlashBurst != null) {
                onTriggerFlashBurst.run();
            }
        });

        simulatorBar.add(simLabel);
        simulatorBar.add(simBtnWrap);
        simulatorBar.add(simVersionControl, "growx");
        simulatorBar.add(simSpacer, "growx");
        simulatorBar.add(flashBurstBtn, "h 34!");
        simulatorBar.setVisible(betaMode);
        telemetryCard.add(simulatorBar, "growx, hidemode 3");

        // 2-Column Telemetry Cards Grid (no % in MigLayout columns)
        telemetryGridPanel = new JPanel(new MigLayout(
                "insets 0, wrap 2, fillx, gapy 14",
                "[grow, sg pcard, fill, 0::]16[grow, sg pcard, fill, 0::]",
                ""));
        telemetryGridPanel.setOpaque(false);
        telemetryGridPanel.add(UiFactory.mutedLabel("Ожидание телеметрии участников..."), "span 2, growx");
        telemetryCard.add(telemetryGridPanel, "growx");

        add(telemetryCard, "growx");

        // 3. 2-Column Content
        JPanel columns = new JPanel(new MigLayout("insets 0, fillx", "[grow 55, fill, 0::]20[grow 45, fill, 0::]", "[]"));
        columns.setOpaque(false);

        // Left Column: Controls + Tools + Moderation
        JPanel leftCol = new JPanel(new MigLayout("insets 0, wrap 1, gapy 16, fillx", "[grow, fill, 0::]", ""));
        leftCol.setOpaque(false);

        RoundedPanel controlsCard = UiFactory.card(
                new MigLayout("fillx, insets 20, wrap 1, gapy 12", "[grow, fill, 0::]", ""));
        controlsCard.add(UiFactory.sectionLabel("Управление тренировкой"));

        ownerControlsPanel = new JPanel(new MigLayout("insets 0, wrap 1, gapy 10, fillx", "[grow, fill, 0::]", ""));
        ownerControlsPanel.setOpaque(false);

        JPanel btnRow = new JPanel(new MigLayout("insets 0, fillx", "[grow, sg btn, fill, 0::]10[grow, sg btn, fill, 0::]", "[]"));
        btnRow.setOpaque(false);
        startBtn = UiFactory.primaryButton("Начать тренировку");
        startBtn.setIcon(VectorIcons.of(VectorIcons.Kind.PLAY, 15, ThemePalette.BG_APP));
        startBtn.setIconTextGap(8);
        startBtn.addActionListener(e -> {
            if (onStartWorkout != null) {
                onStartWorkout.run();
            }
        });

        finishBtn = UiFactory.dangerOutlineButton("Завершить тренировку");
        finishBtn.setIcon(VectorIcons.of(VectorIcons.Kind.STOP, 15, ThemePalette.DANGER));
        finishBtn.setIconTextGap(8);
        finishBtn.addActionListener(e -> {
            if (onFinishWorkout != null) {
                onFinishWorkout.run();
            }
        });
        btnRow.add(startBtn, "h 40!");
        btnRow.add(finishBtn, "h 40!");
        ownerControlsPanel.add(btnRow, "growx");

        JPanel goalEditRow = new JPanel(new MigLayout("insets 0, gap 8, fillx", "[grow][]", "[]"));
        goalEditRow.setOpaque(false);
        goalInput = UiFactory.textField("Новая цель тренировки...");
        saveGoalBtn = UiFactory.secondaryButton("Обновить цель");
        saveGoalBtn.addActionListener(e -> {
            if (onUpdateGoal != null) {
                onUpdateGoal.accept(goalInput.getText() != null ? goalInput.getText().trim() : "");
            }
        });
        goalEditRow.add(goalInput, "growx");
        goalEditRow.add(saveGoalBtn, "h 38!");
        ownerControlsPanel.add(goalEditRow, "growx");

        toggleEntryBtn = UiFactory.secondaryButton("Закрыть вход в комнату");
        toggleEntryBtn.addActionListener(e -> {
            if (onToggleEntryClosed != null) {
                onToggleEntryClosed.accept(!currentEntryClosed);
            }
        });
        ownerControlsPanel.add(toggleEntryBtn, "growx, h 36!");

        nonOwnerNote = UiFactory.wrappedLabel(
                "Режим наблюдателя с ПК. Тренировкой управляет владелец комнаты.",
                ThemeTypography.BODY,
                ThemePalette.TEXT_SECONDARY);
        nonOwnerNote.setVisible(false);

        controlsCard.add(ownerControlsPanel, "growx, hidemode 3");
        controlsCard.add(nonOwnerNote, "growx, hidemode 3");

        personalSectionPanel = new JPanel(new MigLayout("insets 0, wrap 1, gapy 8, fillx", "[grow, fill, 0::]", ""));
        personalSectionPanel.setOpaque(false);
        personalSectionPanel.add(UiFactory.divider(), "growx, gaptop 4, gapbottom 2");

        JLabel personalLabel = UiFactory.mutedLabel("Личное управление забегом");
        personalLabel.setFont(ThemeTypography.BODY_BOLD);
        personalSectionPanel.add(personalLabel, "growx");

        JPanel personalBtnRow = new JPanel(new MigLayout(
                "insets 0, fillx",
                "[grow, sg pbtn, fill, 0::]10[grow, sg pbtn, fill, 0::]",
                "[]"));
        personalBtnRow.setOpaque(false);

        personalPauseBtn = UiFactory.secondaryButton("Пауза");
        personalPauseBtn.setEnabled(false);
        personalPauseBtn.addActionListener(e -> {
            if (onTogglePersonalPause != null) {
                onTogglePersonalPause.accept(!currentUserPaused);
            }
        });

        personalFinishBtn = UiFactory.primaryButton("Личный финиш");
        personalFinishBtn.setIcon(VectorIcons.of(VectorIcons.Kind.CHECK, 15, ThemePalette.BG_APP));
        personalFinishBtn.setIconTextGap(6);
        personalFinishBtn.setEnabled(false);
        personalFinishBtn.addActionListener(e -> {
            if (onPersonalFinish != null) {
                onPersonalFinish.run();
            }
        });

        personalBtnRow.add(personalPauseBtn, "h 38!");
        personalBtnRow.add(personalFinishBtn, "h 38!");
        personalSectionPanel.add(personalBtnRow, "growx");

        marathonPauseHintLabel = UiFactory.mutedLabel("Режим «Марафон»: личная пауза заблокирована.");
        marathonPauseHintLabel.setFont(ThemeTypography.CAPTION);
        marathonPauseHintLabel.setForeground(ThemePalette.PURPLE);
        marathonPauseHintLabel.setVisible(false);
        personalSectionPanel.add(marathonPauseHintLabel, "growx, hidemode 3");

        personalSectionPanel.setVisible(betaMode);
        controlsCard.add(personalSectionPanel, "growx, hidemode 3");

        leftCol.add(controlsCard, "growx");

        // Moderation Card (hidden unless owner & has recentlyLeft or banned)
        moderationCard = UiFactory.card(
                new MigLayout("fillx, insets 20, wrap 1, gapy 10", "[grow, fill, 0::]", ""));
        moderationCard.add(UiFactory.sectionLabel("Модерация комнаты"));
        moderationListPanel = new JPanel(new MigLayout("insets 0, wrap 1, gapy 8, fillx", "[grow, fill, 0::]", ""));
        moderationListPanel.setOpaque(false);
        moderationCard.add(moderationListPanel, "growx");
        moderationCard.setVisible(false);
        leftCol.add(moderationCard, "growx, hidemode 3");

        // Right Column: Participants + Live Chat
        JPanel rightCol = new JPanel(new MigLayout("insets 0, wrap 1, gapy 16, fillx", "[grow, fill, 0::]", ""));
        rightCol.setOpaque(false);

        participantsCard = UiFactory.card(
                new MigLayout("fillx, insets 20, wrap 1, gapy 10", "[grow, fill, 0::]", ""));
        JPanel partHeader = new JPanel(new MigLayout("insets 0, fillx", "[grow, fill, 0::][]", "[center]"));
        partHeader.setOpaque(false);
        partHeader.add(UiFactory.sectionLabel("Участники"), "growx");
        inviteFriendBtn = UiFactory.secondaryButton("Пригласить друга");
        inviteFriendBtn.addActionListener(e -> {
            if (onOpenInviteFriend != null) {
                onOpenInviteFriend.run();
            }
        });
        partHeader.add(inviteFriendBtn, "h 32!");
        participantsCard.add(partHeader, "growx");

        participantsListPanel = new JPanel(new MigLayout("insets 0, wrap 1, gapy 8, fillx", "[grow, fill, 0::]", ""));
        participantsListPanel.setOpaque(false);
        participantsCard.add(participantsListPanel, "growx");
        rightCol.add(participantsCard, "growx");

        // Live Room Chat Card
        RoundedPanel chatCard = UiFactory.card(
                new MigLayout("fillx, insets 20, wrap 1, gapy 10", "[grow, fill, 0::]", ""));
        JPanel chatHeader = new JPanel(new MigLayout("insets 0, fillx", "[grow][]", "[center]"));
        chatHeader.setOpaque(false);
        chatHeader.add(UiFactory.sectionLabel("Чат комнаты"), "growx");
        chatCountBadge = UiFactory.badge("0 сообщ.", StatusBadge.Variant.INFO);
        chatHeader.add(chatCountBadge);
        chatCard.add(chatHeader, "growx");

        chatMessagesPanel = new JPanel(new MigLayout("insets 4, wrap 1, gapy 8, fillx", "[grow, fill, 0::]", ""));
        chatMessagesPanel.setOpaque(false);
        chatMessagesPanel.add(UiFactory.mutedLabel("Сообщений пока нет. Напишите команде!"), "growx");
        chatScrollPane = UiFactory.scrollPane(chatMessagesPanel);
        chatCard.add(chatScrollPane, "growx, h 230!");

        JPanel chatInputRow = new JPanel(new MigLayout("insets 0, gap 8, fillx", "[grow, fill, 0::][]", "[]"));
        chatInputRow.setOpaque(false);
        chatInput = UiFactory.textField("Написать команде...");
        chatInput.addActionListener(e -> submitChat());
        sendChatBtn = UiFactory.primaryButton("Отправить");
        sendChatBtn.addActionListener(e -> submitChat());
        chatInputRow.add(chatInput, "growx");
        chatInputRow.add(sendChatBtn, "h 38!");
        chatCard.add(chatInputRow, "growx");
        rightCol.add(chatCard, "growx");

        columns.add(leftCol, "aligny top");
        columns.add(rightCol, "aligny top");
        add(columns, "growx");
    }

    private void submitChat() {
        String text = chatInput.getText() != null ? chatInput.getText().trim() : "";
        if (!text.isEmpty() && onSendChatMessage != null) {
            chatInput.setText("");
            onSendChatMessage.accept(text);
        }
    }

    private void notifyNotImplemented(String feature) {
        if (onNotImplemented != null) {
            onNotImplemented.accept(feature);
        }
    }

    public void renderRoom(RoomData room, Long currentUserId) {
        if (room == null) {
            stopwatchTimer.stop();
            interpolationTimer.stop();
            currentRoomStatus = RoomStatus.WAITING;
            currentRoomIsMarathon = false;
            roomStartedAtMs = 0L;
            roomFinishedAtMs = 0L;
            currentUserPaused = false;
            currentUserPersonalFinished = false;
            setStopwatchValue("00:00");
            updatePersonalControlStates();
            return;
        }
        String displayTitle = room.title() != null && !room.title().isBlank() ? room.title() : "Комната тренировки";
        roomTitleLabel.setText(displayTitle);
        roomTitleLabel.setToolTipText(displayTitle);
        currentInviteCode = room.inviteCode() != null ? room.inviteCode() : "";
        currentEntryClosed = room.entryClosed();
        inviteTile.setValue(currentInviteCode.isBlank() ? "—" : currentInviteCode);

        RoomStatus st = room.status() != null ? room.status() : RoomStatus.WAITING;
        currentRoomStatus = st;
        switch (st) {
            case WAITING -> statusBadge.setBadge("Ожидание", StatusBadge.Variant.WARNING);
            case TRAINING -> statusBadge.setBadge("Идет тренировка", StatusBadge.Variant.SUCCESS);
            case FINISHED -> statusBadge.setBadge("Завершена", StatusBadge.Variant.NEUTRAL);
        }
        if (st == RoomStatus.FINISHED) {
            if (latestSnapshot != null) {
                renderInterpolatedFrame();
            } else {
                interpolationTimer.stop();
            }
        }

        currentRoomIsMarathon = room.isMarathon();
        modeBadge.setVisible(currentRoomIsMarathon);

        visibilityBadge.setBadge(room.isPublic() ? "Открытая" : "Приватная",
                room.isPublic() ? StatusBadge.Variant.INFO : StatusBadge.Variant.NEUTRAL);
        entryClosedBadge.setVisible(room.entryClosed());

        roomStartedAtMs = room.startedAt() != null ? room.startedAt().toEpochMilli() : 0L;
        roomFinishedAtMs = room.finishedAt() != null ? room.finishedAt().toEpochMilli() : 0L;
        syncStopwatchState();

        boolean isOwner = room.isOwner(currentUserId);
        List<RoomMember> members = room.participants() != null ? room.participants() : List.of();
        membersTile.setValue(members.size() + " чел.");

        goalTile.setValue(formatGoalTileValue(room));
        if (!goalInput.hasFocus()) {
            goalInput.setText(room.goal() != null ? room.goal() : "");
        }

        ownerControlsPanel.setVisible(isOwner);
        nonOwnerNote.setVisible(!isOwner);
        startBtn.setEnabled(st == RoomStatus.WAITING);
        finishBtn.setEnabled(st == RoomStatus.TRAINING);
        toggleEntryBtn.setText(room.entryClosed() ? "Открыть вход в комнату" : "Закрыть вход в комнату");
        inviteFriendBtn.setEnabled(!room.entryClosed());
        updatePersonalControlStates();

        int roomInterval = room.broadcastIntervalSec() > 0 ? room.broadcastIntervalSec() : 2;
        currentBroadcastIntervalSec = roomInterval;
        ownerIntervalPanel.setVisible(isOwner);
        syncIntervalControl(roomInterval);
        updateWsBadgeText();

        participantsListPanel.removeAll();
        for (RoomMember m : members) {
            boolean memberIsOwner = Objects.equals(m.id(), room.ownerId());
            participantsListPanel.add(createMemberRow(m, memberIsOwner, isOwner), "growx");
        }

        renderModeration(room, isOwner);

        headerCard.revalidate();
        headerCard.repaint();
        participantsListPanel.revalidate();
        participantsCard.revalidate();
        revalidate();
        repaint();
    }

    public static String formatGoalTileValue(RoomData room) {
        String textGoal = room.goal() != null ? room.goal().trim() : "";
        String structured = formatStructuredGoal(room.effectiveGoalType(), room.goalValue());
        if (!textGoal.isEmpty() && !structured.isEmpty()) {
            return textGoal + " • " + structured;
        }
        if (!textGoal.isEmpty()) {
            return textGoal;
        }
        if (!structured.isEmpty()) {
            return structured;
        }
        return "Не задана";
    }

    private static String formatStructuredGoal(String goalType, Double goalValue) {
        if (goalType == null || "NONE".equalsIgnoreCase(goalType) || goalValue == null || !Double.isFinite(goalValue) || goalValue <= 0.0) {
            return "";
        }
        return switch (goalType.toUpperCase(Locale.ROOT)) {
            case "DISTANCE_METERS" -> goalValue >= 1000.0
                    ? String.format(Locale.US, "%.2f км", goalValue / 1000.0)
                    : String.format(Locale.US, "%.0f м", goalValue);
            case "DURATION_SEC" -> String.format(Locale.US, "%.0f мин", goalValue / 60.0);
            case "CALORIES" -> String.format(Locale.US, "%.0f ккал", goalValue);
            default -> "";
        };
    }

    private void syncStopwatchState() {
        updateStopwatchDisplay();
        if (currentRoomStatus == RoomStatus.TRAINING) {
            if (!stopwatchTimer.isRunning()) {
                stopwatchTimer.start();
            }
        } else {
            stopwatchTimer.stop();
        }
    }

    private void updateStopwatchDisplay() {
        if (currentRoomStatus == RoomStatus.WAITING) {
            setStopwatchValue("00:00");
        } else if (currentRoomStatus == RoomStatus.TRAINING) {
            long elapsedSec = roomStartedAtMs > 0L
                    ? Math.max(0L, (System.currentTimeMillis() - roomStartedAtMs) / 1000L)
                    : 0L;
            setStopwatchValue(formatStopwatch(elapsedSec));
        } else if (currentRoomStatus == RoomStatus.FINISHED) {
            if (roomStartedAtMs > 0L && roomFinishedAtMs >= roomStartedAtMs) {
                long finalSec = (roomFinishedAtMs - roomStartedAtMs) / 1000L;
                setStopwatchValue(formatStopwatch(finalSec));
            } else {
                setStopwatchValue("00:00");
            }
        }
    }

    private void setStopwatchValue(String text) {
        if (!Objects.equals(currentStopwatchText, text)) {
            currentStopwatchText = text;
            stopwatchTile.setValue(text);
        }
    }

    public static String formatStopwatch(long totalSeconds) {
        long safe = Math.max(0L, totalSeconds);
        long hours = safe / 3600L;
        long mins = (safe % 3600L) / 60L;
        long secs = safe % 60L;
        if (hours > 0) {
            return String.format(Locale.US, "%02d:%02d:%02d", hours, mins, secs);
        }
        return String.format(Locale.US, "%02d:%02d", mins, secs);
    }

    public String getStopwatchText() {
        return currentStopwatchText;
    }

    public boolean isPersonalPauseEnabled() {
        return personalPauseBtn.isEnabled();
    }

    public boolean isPersonalFinishEnabled() {
        return personalFinishBtn.isEnabled();
    }

    public boolean isInterpolationTimerRunning() {
        return interpolationTimer.isRunning();
    }

    public boolean isStopwatchTimerRunning() {
        return stopwatchTimer.isRunning();
    }

    private void updatePersonalControlStates() {
        boolean inTraining = currentRoomStatus == RoomStatus.TRAINING;
        boolean pauseAllowed = inTraining && !currentRoomIsMarathon && !currentUserPersonalFinished;
        boolean finishAllowed = inTraining && !currentUserPersonalFinished;

        personalPauseBtn.setText(currentUserPaused ? "Продолжить" : "Пауза");
        personalPauseBtn.setEnabled(pauseAllowed);
        if (currentRoomIsMarathon) {
            personalPauseBtn.setToolTipText("Личная пауза недоступна в режиме «Марафон»");
        } else if (currentUserPersonalFinished) {
            personalPauseBtn.setToolTipText("Вы уже завершили свой личный забег");
        } else if (!inTraining) {
            personalPauseBtn.setToolTipText("Пауза доступна во время активной тренировки");
        } else if (currentUserPaused) {
            personalPauseBtn.setToolTipText("Продолжить личный трекер и учёт времени");
        } else {
            personalPauseBtn.setToolTipText("Поставить личный трекер на паузу без выхода из комнаты");
        }

        personalFinishBtn.setText(currentUserPersonalFinished ? "Финиш засчитан" : "Личный финиш");
        personalFinishBtn.setEnabled(finishAllowed);
        if (currentUserPersonalFinished) {
            personalFinishBtn.setToolTipText("Ваш личный финиш уже зафиксирован");
        } else if (!inTraining) {
            personalFinishBtn.setToolTipText("Личный финиш доступен во время активной тренировки");
        } else {
            personalFinishBtn.setToolTipText("Зафиксировать личный финиш, оставаясь в комнате");
        }

        marathonPauseHintLabel.setVisible(currentRoomIsMarathon);
    }

    private void renderModeration(RoomData room, boolean isOwner) {
        moderationListPanel.removeAll();
        List<RoomMember> recentlyLeft = room.recentlyLeftUsers() != null ? room.recentlyLeftUsers() : List.of();
        List<RoomMember> banned = room.bannedUsers() != null ? room.bannedUsers() : List.of();

        if (!isOwner || (recentlyLeft.isEmpty() && banned.isEmpty())) {
            moderationCard.setVisible(false);
            return;
        }

        moderationCard.setVisible(true);
        if (!recentlyLeft.isEmpty()) {
            JLabel lbl = UiFactory.mutedLabel("Недавно вышли (можно заблокировать):");
            lbl.setFont(ThemeTypography.CAPTION);
            moderationListPanel.add(lbl, "growx");
            for (RoomMember m : recentlyLeft) {
                RoundedPanel row = createSimpleModRow(m);
                JButton banBtn = UiFactory.dangerOutlineButton("Забанить");
                banBtn.addActionListener(e -> {
                    if (onBanUser != null) {
                        onBanUser.accept(m.id());
                    }
                });
                row.add(banBtn, "h 30!");
                moderationListPanel.add(row, "growx");
            }
        }
        if (!banned.isEmpty()) {
            JLabel lbl = UiFactory.mutedLabel("Заблокированные:");
            lbl.setFont(ThemeTypography.CAPTION);
            moderationListPanel.add(lbl, "growx, gaptop 4");
            for (RoomMember m : banned) {
                RoundedPanel row = createSimpleModRow(m);
                JButton unbanBtn = UiFactory.secondaryButton("Разбанить");
                unbanBtn.addActionListener(e -> {
                    if (onUnbanUser != null) {
                        onUnbanUser.accept(m.id());
                    }
                });
                row.add(unbanBtn, "h 30!");
                moderationListPanel.add(row, "growx");
            }
        }
        moderationListPanel.revalidate();
        moderationCard.revalidate();
    }

    private RoundedPanel createSimpleModRow(RoomMember m) {
        RoundedPanel row = new RoundedPanel(
                new MigLayout("insets 8 12 8 12, gap 8, fillx", "[][grow, fill, 0::][]", "[center]"),
                ThemeMetrics.RADIUS_INPUT,
                ThemePalette.BG_SURFACE_ALT,
                ThemePalette.BORDER);
        AvatarBadge avatar = new AvatarBadge(28);
        avatar.setUsername(m.effectiveName());
        avatar.setAccentColor(m.avatarColor());
        JLabel nameLbl = UiFactory.bodyLabel(m.effectiveName() + " (@" + m.username() + ")");
        row.add(avatar);
        row.add(nameLbl, "growx");
        return row;
    }

    private RoundedPanel createMemberRow(RoomMember member, boolean memberIsOwner, boolean viewerIsOwner) {
        RoundedPanel row = new RoundedPanel(
                new MigLayout("insets 10 12 10 12, gap 8, fillx", "[][grow, fill, 0::][]", "[center]"),
                ThemeMetrics.RADIUS_INPUT,
                ThemePalette.BG_SURFACE_ALT,
                ThemePalette.BORDER);

        String displayName = member.effectiveName();
        AvatarBadge avatar = new AvatarBadge(32);
        avatar.setUsername(displayName);
        avatar.setAccentColor(member.avatarColor());

        JPanel nameCol = new JPanel(new MigLayout("insets 0, wrap 1, gapy 1, fillx", "[grow, fill, 0::]", ""));
        nameCol.setOpaque(false);
        JLabel nameLbl = UiFactory.bodyLabel(displayName);
        nameLbl.setFont(ThemeTypography.BODY_BOLD);
        JLabel userLbl = UiFactory.mutedLabel("@" + member.username());
        userLbl.setFont(ThemeTypography.CAPTION);
        nameCol.add(nameLbl);
        nameCol.add(userLbl);

        row.add(avatar);
        row.add(nameCol, "growx");

        if (memberIsOwner) {
            StatusBadge crownPill = UiFactory.badge("Владелец", StatusBadge.Variant.SUCCESS);
            crownPill.setIcon(VectorIcons.of(VectorIcons.Kind.CROWN, 12, ThemePalette.ACCENT));
            row.add(crownPill);
        } else if (viewerIsOwner) {
            JPanel actions = new JPanel(new MigLayout("insets 0, gap 4", "[][][]", "[center]"));
            actions.setOpaque(false);

            JButton crownBtn = UiFactory.iconButton(VectorIcons.Kind.CROWN, "Передать права владельца");
            crownBtn.addActionListener(e -> {
                if (onTransferOwner != null) {
                    onTransferOwner.accept(member.id());
                }
            });

            JButton kickBtn = UiFactory.iconButton(VectorIcons.Kind.LOGOUT, "Исключить (кик)");
            kickBtn.addActionListener(e -> {
                if (onKickUser != null) {
                    onKickUser.accept(member.id());
                }
            });

            JButton banBtn = UiFactory.iconButton(VectorIcons.Kind.BAN, "Заблокировать (бан)");
            banBtn.addActionListener(e -> {
                if (onBanUser != null) {
                    onBanUser.accept(member.id());
                }
            });

            actions.add(crownBtn);
            actions.add(kickBtn);
            actions.add(banBtn);
            row.add(actions);
        }

        return row;
    }

    public void renderMessages(List<ChatMessageData> messages, boolean scrollToBottom) {
        chatMessagesPanel.removeAll();
        int count = messages != null ? messages.size() : 0;
        chatCountBadge.setBadge(count + " сообщ.", StatusBadge.Variant.INFO);

        if (messages == null || messages.isEmpty()) {
            chatMessagesPanel.add(UiFactory.mutedLabel("Сообщений пока нет. Напишите команде!"), "growx");
        } else {
            for (ChatMessageData m : messages) {
                RoundedPanel bubble = new RoundedPanel(
                        new MigLayout("insets 8 10 8 10, gap 8, fillx", "[][grow, fill, 0::]", "[top]"),
                        ThemeMetrics.RADIUS_INPUT,
                        ThemePalette.BG_SURFACE_ALT,
                        ThemePalette.BORDER);
                AvatarBadge avatar = new AvatarBadge(28);
                avatar.setUsername(m.effectiveSenderName());
                avatar.setAccentColor(m.senderAvatarColor());

                JPanel body = new JPanel(new MigLayout("insets 0, wrap 1, gapy 2, fillx", "[grow, fill, 0::]", ""));
                body.setOpaque(false);
                String timeStr = m.createdAt() != null ? TIME_FMT.format(m.createdAt()) : "";
                JLabel header = UiFactory.mutedLabel(m.effectiveSenderName() + " • " + timeStr);
                header.setFont(ThemeTypography.CAPTION);
                JTextArea msgText = UiFactory.wrappedLabel(m.content(), ThemeTypography.BODY, ThemePalette.TEXT_PRIMARY);
                body.add(header, "growx");
                body.add(msgText, "growx");

                bubble.add(avatar);
                bubble.add(body, "growx");
                chatMessagesPanel.add(bubble, "growx");
            }
        }
        chatMessagesPanel.revalidate();
        chatMessagesPanel.repaint();
        if (scrollToBottom) {
            SwingUtilities.invokeLater(() -> {
                JScrollBar bar = chatScrollPane.getVerticalScrollBar();
                bar.setValue(bar.getMaximum());
            });
        }
    }

    public void setWsConnected(boolean connected, int broadcastIntervalSec) {
        this.wsConnected = connected;
        if (broadcastIntervalSec > 0) {
            this.currentBroadcastIntervalSec = broadcastIntervalSec;
            syncIntervalControl(broadcastIntervalSec);
        }
        updateWsBadgeText();
    }

    private void updateWsBadgeText() {
        if (wsConnected) {
            wsStatusBadge.setBadge("WS • тик " + currentBroadcastIntervalSec + "с", StatusBadge.Variant.SUCCESS);
        } else {
            wsStatusBadge.setBadge("Отключён", StatusBadge.Variant.NEUTRAL);
        }
    }

    private void syncIntervalControl(int intervalSec) {
        int idx = 1;
        for (int i = 0; i < BROADCAST_INTERVALS.length; i++) {
            if (BROADCAST_INTERVALS[i] == intervalSec) {
                idx = i;
                break;
            }
        }
        suppressIntervalCallback = true;
        try {
            intervalControl.setSelectedIndex(idx);
        } finally {
            suppressIntervalCallback = false;
        }
    }

    public void setSimulatorRunning(boolean running) {
        simStartBtn.setVisible(!running);
        simStopBtn.setVisible(running);
        revalidate();
        repaint();
    }

    public boolean isBetaMode() {
        return betaMode;
    }

    public void setBetaMode(boolean betaMode) {
        this.betaMode = betaMode;
        simulatorBar.setVisible(betaMode);
        personalSectionPanel.setVisible(betaMode);
        nonOwnerNote.setText(betaMode
                ? "Тренировкой управляет владелец комнаты. Вы будете автоматически синхронизированы при старте."
                : "Режим наблюдателя с ПК. Тренировкой управляет владелец комнаты.");
        if (latestSnapshot != null) {
            renderInterpolatedFrame();
        }
        revalidate();
        repaint();
    }

    public int getSimulatorSchemaVersion() {
        return simVersionControl.getSelectedIndex() == 0 ? 1 : 2;
    }

    public void applyTelemetrySnapshot(RoomSnapshotProto snapshot, Long currentUserId) {
        if (snapshot == null) {
            return;
        }
        long now = System.currentTimeMillis();
        double prevAlpha = computeAlpha(now);

        if (snapshot.getBroadcastIntervalSec() > 0) {
            currentBroadcastIntervalSec = snapshot.getBroadcastIntervalSec();
            syncIntervalControl(currentBroadcastIntervalSec);
            updateWsBadgeText();
        }
        if (snapshot.getStartedAtMs() > 0L) {
            roomStartedAtMs = snapshot.getStartedAtMs();
        }
        if (snapshot.getFinishedAtMs() > 0L) {
            roomFinishedAtMs = snapshot.getFinishedAtMs();
        }
        if (!snapshot.getRoomMode().isBlank()) {
            currentRoomIsMarathon = "MARATHON".equalsIgnoreCase(snapshot.getRoomMode());
            modeBadge.setVisible(currentRoomIsMarathon);
        }
        if (!snapshot.getRoomStatus().isBlank()) {
            try {
                currentRoomStatus = RoomStatus.valueOf(snapshot.getRoomStatus().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
            }
        }
        syncStopwatchState();

        List<ParticipantSnapshotProto> participants = snapshot.getParticipantsList();
        boolean selfPaused = false;
        boolean selfFinished = false;
        Set<Long> activeIds = new HashSet<>();
        for (ParticipantSnapshotProto p : participants) {
            long uid = p.getUserId();
            if (currentUserId != null && uid == currentUserId) {
                selfPaused = p.getIsPaused();
                selfFinished = p.getPersonalFinished();
            }
            activeIds.add(uid);
            ParticipantInterpState state = interpStates.get(uid);
            if (state == null) {
                state = new ParticipantInterpState();
                state.prevDistance = p.getTotalDistanceMeters();
                state.targetDistance = p.getTotalDistanceMeters();
                state.hasPrevPos = p.getHasPosition();
                state.hasTargetPos = p.getHasPosition();
                state.prevLat = p.getLastLat();
                state.prevLon = p.getLastLon();
                state.targetLat = p.getLastLat();
                state.targetLon = p.getLastLon();
                interpStates.put(uid, state);
            } else {
                double curDist = state.interpolatedDistance(prevAlpha);
                Double curLat = state.interpolatedLat(prevAlpha);
                Double curLon = state.interpolatedLon(prevAlpha);

                state.prevDistance = curDist;
                state.targetDistance = p.getTotalDistanceMeters();

                if (p.getHasPosition()) {
                    long previousFix = state.lastFixMs;
                    boolean newSection = p.getTrackList().stream()
                            .anyMatch(pt -> pt.getBreakBefore() && pt.getTimestampMs() > previousFix);
                    if (!newSection && curLat != null && curLon != null) {
                        state.prevLat = curLat;
                        state.prevLon = curLon;
                        state.hasPrevPos = true;
                    } else {
                        state.prevLat = p.getLastLat();
                        state.prevLon = p.getLastLon();
                        state.hasPrevPos = true;
                    }
                    state.targetLat = p.getLastLat();
                    state.targetLon = p.getLastLon();
                    state.hasTargetPos = true;
                } else {
                    state.hasPrevPos = false;
                    state.hasTargetPos = false;
                }
            }
            state.lastFixMs = p.getLastPointAtMs();
        }
        interpStates.keySet().retainAll(activeIds);

        this.latestSnapshot = snapshot;
        this.telemetryCurrentUserId = currentUserId;
        this.snapshotReceivedAtMs = now;
        this.interpolationDurationMs = Math.max(400L, currentBroadcastIntervalSec * 1000L);
        this.currentUserPaused = selfPaused;
        this.currentUserPersonalFinished = selfFinished;
        updatePersonalControlStates();

        ensureTelemetryGrid(participants);
        renderInterpolatedFrame();

        if (!participants.isEmpty()
                && currentRoomStatus != RoomStatus.FINISHED
                && computeAlpha(System.currentTimeMillis()) < 1.0) {
            if (!interpolationTimer.isRunning()) {
                interpolationTimer.start();
            }
        } else {
            interpolationTimer.stop();
        }
    }

    public void clearTelemetry() {
        interpolationTimer.stop();
        stopwatchTimer.stop();
        latestSnapshot = null;
        telemetryCurrentUserId = null;
        interpStates.clear();
        telemetryCards.clear();
        renderedParticipantOrder = List.of();
        wsConnected = false;
        currentUserPaused = false;
        currentUserPersonalFinished = false;
        updatePersonalControlStates();
        updateWsBadgeText();
        setSimulatorRunning(false);

        telemetryGridPanel.removeAll();
        telemetryGridPanel.add(UiFactory.mutedLabel("Ожидание телеметрии участников..."), "span 2, growx");
        telemetryGridPanel.revalidate();
        telemetryGridPanel.repaint();
    }

    private void ensureTelemetryGrid(List<ParticipantSnapshotProto> participants) {
        List<Long> newOrder = new ArrayList<>(participants.size());
        for (ParticipantSnapshotProto p : participants) {
            newOrder.add(p.getUserId());
        }

        if (newOrder.isEmpty()) {
            if (!renderedParticipantOrder.isEmpty() || telemetryCards.size() > 0) {
                telemetryCards.clear();
                renderedParticipantOrder = List.of();
                telemetryGridPanel.removeAll();
                telemetryGridPanel.add(UiFactory.mutedLabel("Участников с телеметрией пока нет."), "span 2, growx");
                telemetryGridPanel.revalidate();
                telemetryGridPanel.repaint();
            }
            return;
        }

        if (newOrder.equals(renderedParticipantOrder)) {
            return;
        }

        telemetryGridPanel.removeAll();
        Map<Long, ParticipantTelemetryCard> nextCards = new LinkedHashMap<>();
        for (Long uid : newOrder) {
            ParticipantTelemetryCard card = telemetryCards.getOrDefault(uid, new ParticipantTelemetryCard());
            nextCards.put(uid, card);
            telemetryGridPanel.add(card, "growx");
        }
        telemetryCards.clear();
        telemetryCards.putAll(nextCards);
        renderedParticipantOrder = newOrder;
        telemetryGridPanel.revalidate();
        telemetryGridPanel.repaint();
    }

    private double computeAlpha(long nowMs) {
        if (interpolationDurationMs <= 0) {
            return 1.0;
        }
        double raw = (nowMs - snapshotReceivedAtMs) / (double) interpolationDurationMs;
        return Math.max(0.0, Math.min(1.0, raw));
    }

    private void renderInterpolatedFrame() {
        RoomSnapshotProto snapshot = this.latestSnapshot;
        if (snapshot == null || snapshot.getParticipantsCount() == 0) {
            interpolationTimer.stop();
            return;
        }

        long now = System.currentTimeMillis();
        double alpha = (currentRoomStatus == RoomStatus.FINISHED) ? 1.0 : computeAlpha(now);

        double myDistance = 0.0;
        if (telemetryCurrentUserId != null) {
            ParticipantInterpState myState = interpStates.get(telemetryCurrentUserId);
            if (myState != null) {
                myDistance = myState.interpolatedDistance(alpha);
            }
        }

        for (ParticipantSnapshotProto p : snapshot.getParticipantsList()) {
            long uid = p.getUserId();
            ParticipantTelemetryCard card = telemetryCards.get(uid);
            ParticipantInterpState state = interpStates.get(uid);
            if (card == null || state == null) {
                continue;
            }
            double dist = state.interpolatedDistance(alpha);
            Double lat = state.interpolatedLat(alpha);
            Double lon = state.interpolatedLon(alpha);
            boolean isSelf = telemetryCurrentUserId != null && telemetryCurrentUserId == uid;
            double gap = isSelf ? 0.0 : (dist - myDistance);
            card.update(p, isSelf, dist, gap, lat, lon, betaMode);
        }

        if (alpha >= 1.0 || currentRoomStatus == RoomStatus.FINISHED) {
            interpolationTimer.stop();
        }
    }

    private static final class ParticipantInterpState {
        long lastFixMs;
        double prevDistance;
        double targetDistance;
        boolean hasPrevPos;
        boolean hasTargetPos;
        double prevLat;
        double prevLon;
        double targetLat;
        double targetLon;

        double interpolatedDistance(double alpha) {
            return prevDistance + (targetDistance - prevDistance) * alpha;
        }

        Double interpolatedLat(double alpha) {
            if (!hasTargetPos) {
                return null;
            }
            if (!hasPrevPos) {
                return targetLat;
            }
            return prevLat + (targetLat - prevLat) * alpha;
        }

        Double interpolatedLon(double alpha) {
            if (!hasTargetPos) {
                return null;
            }
            if (!hasPrevPos) {
                return targetLon;
            }
            return prevLon + (targetLon - prevLon) * alpha;
        }
    }

    public void setOnCopyCode(Consumer<String> onCopyCode) { this.onCopyCode = onCopyCode; }
    public void setOnRefreshRoom(Runnable onRefreshRoom) { this.onRefreshRoom = onRefreshRoom; }
    public void setOnLeaveRoom(Runnable onLeaveRoom) { this.onLeaveRoom = onLeaveRoom; }
    public void setOnStartWorkout(Runnable onStartWorkout) { this.onStartWorkout = onStartWorkout; }
    public void setOnFinishWorkout(Runnable onFinishWorkout) { this.onFinishWorkout = onFinishWorkout; }
    public void setOnUpdateGoal(Consumer<String> onUpdateGoal) { this.onUpdateGoal = onUpdateGoal; }
    public void setOnToggleEntryClosed(Consumer<Boolean> onToggleEntryClosed) { this.onToggleEntryClosed = onToggleEntryClosed; }
    public void setOnKickUser(Consumer<Long> onKickUser) { this.onKickUser = onKickUser; }
    public void setOnBanUser(Consumer<Long> onBanUser) { this.onBanUser = onBanUser; }
    public void setOnUnbanUser(Consumer<Long> onUnbanUser) { this.onUnbanUser = onUnbanUser; }
    public void setOnTransferOwner(Consumer<Long> onTransferOwner) { this.onTransferOwner = onTransferOwner; }
    public void setOnOpenInviteFriend(Runnable onOpenInviteFriend) { this.onOpenInviteFriend = onOpenInviteFriend; }
    public void setOnSendChatMessage(Consumer<String> onSendChatMessage) { this.onSendChatMessage = onSendChatMessage; }
    public void setOnNotImplemented(Consumer<String> onNotImplemented) { this.onNotImplemented = onNotImplemented; }
    public void setOnChangeBroadcastInterval(IntConsumer onChangeBroadcastInterval) { this.onChangeBroadcastInterval = onChangeBroadcastInterval; }
    public void setOnToggleSimulator(Consumer<Boolean> onToggleSimulator) { this.onToggleSimulator = onToggleSimulator; }
    public void setOnSimulatorSchemaVersionChanged(IntConsumer onSimulatorSchemaVersionChanged) { this.onSimulatorSchemaVersionChanged = onSimulatorSchemaVersionChanged; }
    public void setOnTriggerFlashBurst(Runnable onTriggerFlashBurst) { this.onTriggerFlashBurst = onTriggerFlashBurst; }
    public void setOnTogglePersonalPause(Consumer<Boolean> onTogglePersonalPause) { this.onTogglePersonalPause = onTogglePersonalPause; }
    public void setOnPersonalFinish(Runnable onPersonalFinish) { this.onPersonalFinish = onPersonalFinish; }
}
