package com.syncmate.client.view;

import com.syncmate.client.model.RoomData;
import com.syncmate.client.model.RoomInviteData;
import com.syncmate.client.model.RoomStatus;
import com.syncmate.client.theme.ActionListRow;
import com.syncmate.client.theme.RoundedPanel;
import com.syncmate.client.theme.SegmentedControl;
import com.syncmate.client.theme.StatusBadge;
import com.syncmate.client.theme.ThemeMetrics;
import com.syncmate.client.theme.ThemePalette;
import com.syncmate.client.theme.ThemeTypography;
import com.syncmate.client.theme.UiFactory;
import com.syncmate.client.theme.VectorIcons;
import net.miginfocom.swing.MigLayout;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Rooms hub view for creating a new room (public/private, normal/marathon, structured auto-finish goals),
 * joining by invite code, browsing open rooms, and accepting direct friend invites.
 */
public class RoomsHubView extends JPanel {

    private static final int[] BROADCAST_INTERVALS = {1, 2, 5, 10};
    private static final String[] GOAL_TYPE_LABELS = {
            "Без цели",
            "Дистанция (м)",
            "Время (мин)",
            "Калории"
    };
    private static final String[] GOAL_TYPE_CODES = {
            "NONE",
            "DISTANCE_METERS",
            "DURATION_SEC",
            "CALORIES"
    };

    @FunctionalInterface
    public interface CreateRoomListener {
        void onCreate(
                String title,
                String goal,
                boolean isPublic,
                int broadcastIntervalSec,
                String roomMode,
                String goalType,
                Double goalValue
        );
    }

    private final JTextField titleField;
    private final JTextField goalField;
    private final SegmentedControl roomModeControl;
    private final JLabel roomModeHintLabel;
    private final JComboBox<String> goalTypeCombo;
    private final JPanel goalValuePanel;
    private final JLabel goalValueLabel;
    private final JTextField goalValueField;
    private final SegmentedControl sportControl;
    private final SegmentedControl visibilityControl;
    private final SegmentedControl broadcastIntervalControl;
    private final JButton createBtn;

    private final JTextField codeField;
    private final JButton findBtn;
    private final RoundedPanel previewCard;
    private final JLabel previewTitleLabel;
    private final StatusBadge previewStatusBadge;
    private final JLabel previewMetaLabel;
    private final JButton joinBtn;

    private final RoundedPanel invitesCard;
    private final JPanel invitesListPanel;

    private final JTextField publicSearchField;
    private final JPanel publicRoomsListPanel;
    private final JButton prevPageBtn;
    private final JButton nextPageBtn;
    private final JLabel pageInfoLabel;

    private int currentPage = 0;

    private CreateRoomListener onCreateRoom;
    private Consumer<String> onPreviewRoom;
    private Consumer<String> onJoinRoom;
    private BiConsumer<Integer, String> onLoadPublicRooms;
    private Consumer<Long> onAcceptInvite;
    private Consumer<Long> onDeclineInvite;
    private Runnable onOpenFriends;
    private Consumer<String> onNotImplemented;

    public RoomsHubView() {
        super(new MigLayout("fillx, wrap 2, insets 24", "[grow, sg col, fill, 0::]20[grow, sg col, fill, 0::]", "[]16[]16[]16[]"));
        setBackground(ThemePalette.BG_APP);

        // Left Card: Create Room
        RoundedPanel createCard = UiFactory.card(
                new MigLayout("fillx, insets 22, wrap 1, gapy 10", "[grow, fill, 0::]", ""));

        createCard.add(UiFactory.sectionLabel("Создать комнату"));
        createCard.add(UiFactory.wrappedLabel(
                "Запустите новую тренировку: открытую для всех или приватную по инвайт-коду.",
                ThemeTypography.CAPTION,
                ThemePalette.TEXT_SECONDARY), "growx, gapbottom 4");

        createCard.add(UiFactory.mutedLabel("Название тренировки"));
        titleField = UiFactory.textField("Утренний забег 5 км");
        createCard.add(titleField, "growx");

        createCard.add(UiFactory.mutedLabel("Описание цели (необязательно)"));
        goalField = UiFactory.textField("5 км • темп 5:15/км");
        createCard.add(goalField, "growx");

        createCard.add(UiFactory.mutedLabel("Режим комнаты"));
        roomModeControl = new SegmentedControl(List.of("Обычный", "Марафон"));
        roomModeControl.setSelectedIndex(0);
        roomModeHintLabel = UiFactory.mutedLabel("В режиме «Марафон» личная пауза отключена для честного зачёта.");
        roomModeHintLabel.setFont(ThemeTypography.CAPTION);
        roomModeHintLabel.setForeground(ThemePalette.PURPLE);
        roomModeHintLabel.setVisible(false);
        roomModeControl.setOnSelected(idx -> {
            roomModeHintLabel.setVisible(idx == 1);
            createCard.revalidate();
            createCard.repaint();
        });
        createCard.add(roomModeControl, "growx");
        createCard.add(roomModeHintLabel, "growx, hidemode 3");

        createCard.add(UiFactory.mutedLabel("Тип цели (авто-финиш)"));
        goalTypeCombo = UiFactory.comboBox(GOAL_TYPE_LABELS);
        goalTypeCombo.addActionListener(e -> updateGoalValueVisibility());
        createCard.add(goalTypeCombo, "growx, h 38!");

        goalValuePanel = new JPanel(new MigLayout("insets 0, wrap 1, gapy 4, fillx", "[grow, fill, 0::]", ""));
        goalValuePanel.setOpaque(false);
        goalValueLabel = UiFactory.mutedLabel("Значение цели");
        goalValueField = UiFactory.textField("Например: 3000");
        goalValuePanel.add(goalValueLabel, "growx");
        goalValuePanel.add(goalValueField, "growx");
        goalValuePanel.setVisible(false);
        createCard.add(goalValuePanel, "growx, hidemode 3");

        createCard.add(UiFactory.mutedLabel("Тип активности"));
        sportControl = new SegmentedControl(List.of("Бег", "Ходьба", "Велосипед"));
        sportControl.setSoonIndex(1, true);
        sportControl.setSoonIndex(2, true);
        sportControl.setOnSelected(idx -> {
            if (idx == 1) {
                sportControl.setSelectedIndex(0);
                notifyNotImplemented("Режим «Ходьба»");
            } else if (idx == 2) {
                sportControl.setSelectedIndex(0);
                notifyNotImplemented("Режим «Велосипед»");
            }
        });
        createCard.add(sportControl, "growx");

        createCard.add(UiFactory.mutedLabel("Доступ"));
        visibilityControl = new SegmentedControl(List.of("Приватная", "Открытая"));
        visibilityControl.setSelectedIndex(0);
        createCard.add(visibilityControl, "growx");

        createCard.add(UiFactory.mutedLabel("Период тика рассылки"));
        broadcastIntervalControl = new SegmentedControl(List.of("1с", "2с", "5с", "10с"));
        broadcastIntervalControl.setSelectedIndex(1);
        createCard.add(broadcastIntervalControl, "growx");

        createBtn = UiFactory.primaryButton("Создать комнату");
        createBtn.setIcon(VectorIcons.of(VectorIcons.Kind.PLUS, 16, ThemePalette.BG_APP));
        createBtn.setIconTextGap(8);
        createBtn.addActionListener(e -> {
            if (onCreateRoom != null) {
                String title = titleField.getText() != null ? titleField.getText().trim() : "";
                String goal = goalField.getText() != null ? goalField.getText().trim() : "";
                boolean isPublic = visibilityControl.getSelectedIndex() == 1;
                int intervalIdx = broadcastIntervalControl.getSelectedIndex();
                int broadcastIntervalSec = (intervalIdx >= 0 && intervalIdx < BROADCAST_INTERVALS.length)
                        ? BROADCAST_INTERVALS[intervalIdx]
                        : 2;
                String roomMode = roomModeControl.getSelectedIndex() == 1 ? "MARATHON" : "NORMAL";
                int goalIdx = goalTypeCombo.getSelectedIndex();
                String goalType = (goalIdx >= 0 && goalIdx < GOAL_TYPE_CODES.length)
                        ? GOAL_TYPE_CODES[goalIdx]
                        : "NONE";
                Double goalValue = parseGoalValue(goalType);
                onCreateRoom.onCreate(title, goal, isPublic, broadcastIntervalSec, roomMode, goalType, goalValue);
            }
        });
        createCard.add(createBtn, "growx, h 42!, gaptop 6");

        add(createCard, "aligny top");

        // Right Card: Join by Invite Code
        RoundedPanel joinCard = UiFactory.card(
                new MigLayout("fillx, insets 22, wrap 1, gapy 10", "[grow, fill, 0::]", ""));

        joinCard.add(UiFactory.sectionLabel("Войти по инвайт-коду"));
        joinCard.add(UiFactory.wrappedLabel(
                "Введите код формата PRV-XXXXXXXX или PUB-XXXXXX, чтобы проверить комнату и войти.",
                ThemeTypography.CAPTION,
                ThemePalette.TEXT_SECONDARY), "growx, gapbottom 4");

        joinCard.add(UiFactory.mutedLabel("Инвайт-код"));
        JPanel codeRow = new JPanel(new MigLayout("insets 0, gap 8, fillx", "[grow, fill, 0::][]", "[]"));
        codeRow.setOpaque(false);
        codeField = UiFactory.textField("PRV-XXXXXXXX");
        codeField.setFont(ThemeTypography.MONO_BODY);
        codeField.addActionListener(e -> triggerPreview());

        findBtn = UiFactory.secondaryButton("Найти");
        findBtn.addActionListener(e -> triggerPreview());

        codeRow.add(codeField, "growx");
        codeRow.add(findBtn, "h 38!");
        joinCard.add(codeRow, "growx");

        previewCard = new RoundedPanel(
                new MigLayout("fillx, insets 14, wrap 1, gapy 6", "[grow, fill]", ""),
                ThemeMetrics.RADIUS_INPUT,
                ThemePalette.BG_SURFACE_ALT,
                ThemePalette.BORDER);
        previewCard.setVisible(false);

        JPanel previewHeader = new JPanel(new MigLayout("insets 0, fillx", "[grow][]", "[]"));
        previewHeader.setOpaque(false);
        previewTitleLabel = UiFactory.bodyLabel("—");
        previewTitleLabel.setFont(ThemeTypography.BODY_BOLD);
        previewStatusBadge = UiFactory.badge("Ожидание", StatusBadge.Variant.WARNING);
        previewHeader.add(previewTitleLabel, "growx");
        previewHeader.add(previewStatusBadge);

        previewMetaLabel = UiFactory.mutedLabel("");
        previewCard.add(previewHeader, "growx");
        previewCard.add(previewMetaLabel, "growx");
        joinCard.add(previewCard, "growx, hidemode 3");

        joinBtn = UiFactory.primaryButton("Войти в комнату");
        joinBtn.setIcon(VectorIcons.of(VectorIcons.Kind.KEY, 16, ThemePalette.BG_APP));
        joinBtn.setIconTextGap(8);
        joinBtn.addActionListener(e -> {
            if (onJoinRoom != null) {
                String code = codeField.getText() != null ? codeField.getText().trim() : "";
                onJoinRoom.accept(code);
            }
        });
        joinCard.add(joinBtn, "growx, h 42!, gaptop 6");

        add(joinCard, "aligny top");

        // Incoming Invites Card (hidden when empty)
        invitesCard = UiFactory.card(
                new MigLayout("fillx, insets 20, wrap 1, gapy 10", "[grow, fill, 0::]", ""));
        invitesCard.add(UiFactory.sectionLabel("Входящие приглашения от друзей"));
        invitesListPanel = new JPanel(new MigLayout("insets 0, wrap 1, gapy 8, fillx", "[grow, fill, 0::]", ""));
        invitesListPanel.setOpaque(false);
        invitesCard.add(invitesListPanel, "growx");
        invitesCard.setVisible(false);
        add(invitesCard, "span 2, growx, hidemode 3");

        // Open Rooms Browser Card (span 2)
        RoundedPanel publicCard = UiFactory.card(
                new MigLayout("fillx, insets 22, wrap 1, gapy 12", "[grow, fill, 0::]", ""));

        JPanel publicHeader = new JPanel(new MigLayout("insets 0, fillx", "[grow, fill, 0::]12[220!, fill][][]", "[center]"));
        publicHeader.setOpaque(false);
        publicHeader.add(UiFactory.sectionLabel("Открытые комнаты"), "growx");
        publicSearchField = UiFactory.textField("Поиск по названию...");
        publicSearchField.addActionListener(e -> triggerPublicLoad(0));
        JButton publicSearchBtn = UiFactory.secondaryButton("Найти");
        publicSearchBtn.addActionListener(e -> triggerPublicLoad(0));
        JButton publicRefreshBtn = UiFactory.iconButton(VectorIcons.Kind.REFRESH, "Обновить список");
        publicRefreshBtn.addActionListener(e -> triggerPublicLoad(currentPage));
        publicHeader.add(publicSearchField);
        publicHeader.add(publicSearchBtn, "h 36!");
        publicHeader.add(publicRefreshBtn);
        publicCard.add(publicHeader, "growx");

        publicRoomsListPanel = new JPanel(new MigLayout("insets 0, wrap 1, gapy 8, fillx", "[grow, fill, 0::]", ""));
        publicRoomsListPanel.setOpaque(false);
        publicRoomsListPanel.add(UiFactory.mutedLabel("Загрузка открытых комнат..."), "growx");
        publicCard.add(publicRoomsListPanel, "growx");

        JPanel paginationRow = new JPanel(new MigLayout("insets 4 0 0 0, fillx", "[][grow][]", "[center]"));
        paginationRow.setOpaque(false);
        prevPageBtn = UiFactory.secondaryButton("← Назад");
        prevPageBtn.setEnabled(false);
        prevPageBtn.addActionListener(e -> triggerPublicLoad(Math.max(0, currentPage - 1)));
        pageInfoLabel = UiFactory.mutedLabel("Стр. 1");
        pageInfoLabel.setHorizontalAlignment(JLabel.CENTER);
        nextPageBtn = UiFactory.secondaryButton("Далее →");
        nextPageBtn.setEnabled(false);
        nextPageBtn.addActionListener(e -> triggerPublicLoad(currentPage + 1));
        paginationRow.add(prevPageBtn, "h 32!");
        paginationRow.add(pageInfoLabel, "growx");
        paginationRow.add(nextPageBtn, "h 32!");
        publicCard.add(paginationRow, "growx");

        add(publicCard, "span 2, growx");

        // Bottom Bento Strip
        ActionListRow ghostRow = new ActionListRow(
                VectorIcons.Kind.SPARK,
                ThemePalette.PURPLE,
                "AI Ghost Runner",
                "Тренируйтесь с виртуальным пейсмейкером на заданный темп",
                "Скоро",
                StatusBadge.Variant.PURPLE,
                () -> notifyNotImplemented("AI Ghost Runner"));

        ActionListRow friendsRow = new ActionListRow(
                VectorIcons.Kind.FRIENDS,
                ThemePalette.INFO,
                "Друзья и приглашения",
                "Перейдите в раздел «Друзья», чтобы найти бегунов и управлять заявками",
                "Открыть",
                StatusBadge.Variant.INFO,
                () -> {
                    if (onOpenFriends != null) {
                        onOpenFriends.run();
                    }
                });

        add(ghostRow, "growx");
        add(friendsRow, "growx");
    }

    private void updateGoalValueVisibility() {
        int idx = goalTypeCombo.getSelectedIndex();
        if (idx <= 0) {
            goalValuePanel.setVisible(false);
        } else {
            switch (idx) {
                case 1 -> {
                    goalValueLabel.setText("Дистанция цели (м) — авто-финиш");
                    goalValueField.putClientProperty("JTextField.placeholderText", "Например: 3000");
                }
                case 2 -> {
                    goalValueLabel.setText("Время цели (мин) — авто-финиш");
                    goalValueField.putClientProperty("JTextField.placeholderText", "Например: 30");
                }
                case 3 -> {
                    goalValueLabel.setText("Калории цели (ккал) — авто-финиш");
                    goalValueField.putClientProperty("JTextField.placeholderText", "Например: 300");
                }
                default -> {
                    goalValueLabel.setText("Значение цели");
                    goalValueField.putClientProperty("JTextField.placeholderText", "Введите число");
                }
            }
            goalValuePanel.setVisible(true);
        }
        goalValuePanel.revalidate();
        revalidate();
        repaint();
    }

    private Double parseGoalValue(String goalType) {
        if (goalType == null || "NONE".equalsIgnoreCase(goalType)) {
            return null;
        }
        String raw = goalValueField.getText() != null ? goalValueField.getText().trim().replace(',', '.') : "";
        if (raw.isEmpty()) {
            return Double.NaN;
        }
        try {
            double parsed = Double.parseDouble(raw);
            if (!Double.isFinite(parsed) || parsed <= 0.0) {
                return Double.NaN;
            }
            if ("DURATION_SEC".equalsIgnoreCase(goalType)) {
                return parsed * 60.0;
            }
            return parsed;
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }

    private static String formatRoomGoalSummary(RoomData room) {
        if (room.goal() != null && !room.goal().isBlank()) {
            return room.goal();
        }
        String type = room.effectiveGoalType();
        Double val = room.goalValue();
        if (val == null || val <= 0.0 || "NONE".equalsIgnoreCase(type)) {
            return "Без цели";
        }
        return switch (type.toUpperCase(Locale.ROOT)) {
            case "DISTANCE_METERS" -> val >= 1000.0
                    ? String.format(Locale.US, "%.2f км", val / 1000.0)
                    : String.format(Locale.US, "%.0f м", val);
            case "DURATION_SEC" -> String.format(Locale.US, "%.0f мин", val / 60.0);
            case "CALORIES" -> String.format(Locale.US, "%.0f ккал", val);
            default -> "Цель задана";
        };
    }

    private void triggerPreview() {
        if (onPreviewRoom != null) {
            String code = codeField.getText() != null ? codeField.getText().trim() : "";
            onPreviewRoom.accept(code);
        }
    }

    private void triggerPublicLoad(int page) {
        if (onLoadPublicRooms != null) {
            String q = publicSearchField.getText() != null ? publicSearchField.getText().trim() : "";
            onLoadPublicRooms.accept(page, q);
        }
    }

    private void notifyNotImplemented(String feature) {
        if (onNotImplemented != null) {
            onNotImplemented.accept(feature);
        }
    }

    public void renderPreview(RoomData room) {
        if (room == null) {
            previewCard.setVisible(false);
        } else {
            previewTitleLabel.setText(room.title() != null ? room.title() : "Комната");
            RoomStatus st = room.status() != null ? room.status() : RoomStatus.WAITING;
            switch (st) {
                case WAITING -> previewStatusBadge.setBadge("Ожидание", StatusBadge.Variant.WARNING);
                case TRAINING -> previewStatusBadge.setBadge("Идет тренировка", StatusBadge.Variant.SUCCESS);
                case FINISHED -> previewStatusBadge.setBadge("Завершена", StatusBadge.Variant.NEUTRAL);
            }
            int count = room.participantUsernames() != null ? room.participantUsernames().size() : 0;
            String goal = formatRoomGoalSummary(room);
            String modeSuffix = room.isMarathon() ? " • Марафон" : "";
            previewMetaLabel.setText("Участников: " + count + " • Цель: " + goal + modeSuffix);
            previewCard.setVisible(true);
        }
        revalidate();
        repaint();
    }

    public void renderIncomingInvites(List<RoomInviteData> invites) {
        invitesListPanel.removeAll();
        if (invites == null || invites.isEmpty()) {
            invitesCard.setVisible(false);
        } else {
            invitesCard.setVisible(true);
            for (RoomInviteData inv : invites) {
                RoundedPanel row = new RoundedPanel(
                        new MigLayout("insets 10 14 10 14, gap 10, fillx", "[grow, fill, 0::][][]", "[center]"),
                        ThemeMetrics.RADIUS_INPUT,
                        ThemePalette.BG_SURFACE_ALT,
                        ThemePalette.BORDER);
                JPanel info = new JPanel(new MigLayout("insets 0, wrap 1, gapy 2, fillx", "[grow, fill, 0::]", ""));
                info.setOpaque(false);
                JLabel titleLbl = UiFactory.bodyLabel(inv.roomTitle() + " (" + inv.inviteCode() + ")");
                titleLbl.setFont(ThemeTypography.BODY_BOLD);
                JLabel fromLbl = UiFactory.mutedLabel("Пригласил: " + inv.effectiveSenderName());
                fromLbl.setFont(ThemeTypography.CAPTION);
                info.add(titleLbl);
                info.add(fromLbl);

                JButton acceptBtn = UiFactory.primaryButton("Принять");
                acceptBtn.addActionListener(e -> {
                    if (onAcceptInvite != null) {
                        onAcceptInvite.accept(inv.id());
                    }
                });
                JButton declineBtn = UiFactory.dangerOutlineButton("Отклонить");
                declineBtn.addActionListener(e -> {
                    if (onDeclineInvite != null) {
                        onDeclineInvite.accept(inv.id());
                    }
                });

                row.add(info, "growx");
                row.add(acceptBtn, "h 32!");
                row.add(declineBtn, "h 32!");
                invitesListPanel.add(row, "growx");
            }
        }
        invitesListPanel.revalidate();
        invitesCard.revalidate();
        revalidate();
        repaint();
    }

    public void renderPublicRooms(List<RoomData> rooms, int page, int totalPages, boolean hasNext) {
        this.currentPage = page;
        publicRoomsListPanel.removeAll();
        if (rooms == null || rooms.isEmpty()) {
            publicRoomsListPanel.add(UiFactory.mutedLabel("Открытых комнат пока нет. Создайте первую выше!"), "growx");
        } else {
            for (RoomData r : rooms) {
                RoundedPanel row = new RoundedPanel(
                        new MigLayout("insets 12 14 12 14, gap 12, fillx", "[grow, fill, 0::][][]", "[center]"),
                        ThemeMetrics.RADIUS_INPUT,
                        ThemePalette.BG_SURFACE_ALT,
                        ThemePalette.BORDER);

                JPanel info = new JPanel(new MigLayout("insets 0, wrap 1, gapy 2, fillx", "[grow, fill, 0::]", ""));
                info.setOpaque(false);
                JLabel titleLbl = UiFactory.bodyLabel(r.title() != null ? r.title() : "Комната");
                titleLbl.setFont(ThemeTypography.BODY_BOLD);
                int count = r.participantUsernames() != null ? r.participantUsernames().size() : 0;
                String goal = formatRoomGoalSummary(r);
                String modeSuffix = r.isMarathon() ? " • Марафон" : "";
                JLabel metaLbl = UiFactory.mutedLabel("Участников: " + count + " • Цель: " + goal + modeSuffix);
                metaLbl.setFont(ThemeTypography.CAPTION);
                info.add(titleLbl);
                info.add(metaLbl);

                StatusBadge codeBadge = UiFactory.badge(r.inviteCode(), StatusBadge.Variant.INFO);
                JButton enterBtn = UiFactory.primaryButton("Войти");
                enterBtn.addActionListener(e -> {
                    if (onJoinRoom != null) {
                        onJoinRoom.accept(r.inviteCode());
                    }
                });

                row.add(info, "growx");
                row.add(codeBadge);
                row.add(enterBtn, "h 32!");
                publicRoomsListPanel.add(row, "growx");
            }
        }
        int safeTotalPages = Math.max(1, totalPages);
        pageInfoLabel.setText("Стр. " + (page + 1) + " из " + safeTotalPages);
        prevPageBtn.setEnabled(page > 0);
        nextPageBtn.setEnabled(hasNext);

        publicRoomsListPanel.revalidate();
        publicRoomsListPanel.repaint();
        revalidate();
        repaint();
    }

    public void setLoading(boolean loading) {
        createBtn.setEnabled(!loading);
        joinBtn.setEnabled(!loading);
        findBtn.setEnabled(!loading);
    }

    public void setOnCreateRoom(CreateRoomListener onCreateRoom) { this.onCreateRoom = onCreateRoom; }
    public void setOnPreviewRoom(Consumer<String> onPreviewRoom) { this.onPreviewRoom = onPreviewRoom; }
    public void setOnJoinRoom(Consumer<String> onJoinRoom) { this.onJoinRoom = onJoinRoom; }
    public void setOnLoadPublicRooms(BiConsumer<Integer, String> onLoadPublicRooms) { this.onLoadPublicRooms = onLoadPublicRooms; }
    public void setOnAcceptInvite(Consumer<Long> onAcceptInvite) { this.onAcceptInvite = onAcceptInvite; }
    public void setOnDeclineInvite(Consumer<Long> onDeclineInvite) { this.onDeclineInvite = onDeclineInvite; }
    public void setOnOpenFriends(Runnable onOpenFriends) { this.onOpenFriends = onOpenFriends; }
    public void setOnNotImplemented(Consumer<String> onNotImplemented) { this.onNotImplemented = onNotImplemented; }
}
