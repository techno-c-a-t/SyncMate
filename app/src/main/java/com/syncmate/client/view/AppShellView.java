package com.syncmate.client.view;

import com.syncmate.client.model.AppSection;
import com.syncmate.client.model.PingStatus;
import com.syncmate.client.model.UserProfile;
import com.syncmate.client.model.UserSession;
import com.syncmate.client.theme.AvatarBadge;
import com.syncmate.client.theme.BrandLogo;
import com.syncmate.client.theme.RoundedPanel;
import com.syncmate.client.theme.StatusBadge;
import com.syncmate.client.theme.ThemeMetrics;
import com.syncmate.client.theme.ThemePalette;
import com.syncmate.client.theme.ThemeTypography;
import com.syncmate.client.theme.UiFactory;
import com.syncmate.client.theme.VectorIcons;
import net.miginfocom.swing.MigLayout;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.CardLayout;
import java.awt.Cursor;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Main authenticated application shell with sidebar, topbar, and section cards.
 */
public class AppShellView extends JPanel {

    private static final String CARD_ROOMS_HUB = "ROOMS_HUB";
    private static final String CARD_ACTIVE_ROOM = "ACTIVE_ROOM";
    private static final String CARD_PROFILE = "PROFILE";
    private static final String CARD_HISTORY = "HISTORY";
    private static final String CARD_FRIENDS = "FRIENDS";
    private static final String CARD_AI_GHOST = "AI_GHOST";

    private final Map<AppSection, JButton> navButtons = new EnumMap<>(AppSection.class);
    private final AvatarBadge userAvatar;
    private final JLabel userNameLabel;
    private final JLabel userIdLabel;

    private final JPanel topBar;
    private final JLabel pageTitleLabel;
    private final JLabel pageSubtitleLabel;
    private final StatusBadge pingBadge;

    private final CardLayout contentLayout;
    private final JPanel contentPanel;

    private final RoomsHubView roomsHubView;
    private final ActiveRoomView activeRoomView;
    private final ProfileView profileView;
    private final PlaceholderView historyPlaceholder;
    private final FriendsView friendsView;
    private final PlaceholderView aiGhostPlaceholder;

    private boolean inActiveRoom = false;
    private AppSection currentSection = AppSection.ROOMS;
    private Consumer<AppSection> onSectionSelected;
    private Runnable onLogout;
    private Runnable onRefreshToken;
    private Runnable onAuthPing;
    private Runnable onOpenLogs;
    private Consumer<String> onNotImplemented;

    public AppShellView() {
        super(new MigLayout("fill, insets 0, gap 0", "[240!, fill][grow, fill, 0::]", "[grow, fill]"));
        setBackground(ThemePalette.BG_APP);

        // Sidebar (240px)
        JPanel sidebar = new JPanel(new MigLayout("fill, insets 20 14 16 14, wrap 1", "[grow, fill, 0::]", "[]24[]8[]18[]8[]push[]"));
        sidebar.setBackground(ThemePalette.BG_SIDEBAR);

        sidebar.add(new BrandLogo(), "align left");

        JLabel trainGroup = UiFactory.mutedLabel("ТРЕНИРОВКИ");
        trainGroup.setFont(ThemeTypography.CAPTION);
        sidebar.add(trainGroup, "gapleft 10");

        JPanel trainNav = new JPanel(new MigLayout("insets 0, wrap 1, gapy 4, fillx", "[grow, fill]", ""));
        trainNav.setOpaque(false);
        addNavItem(trainNav, AppSection.ROOMS, VectorIcons.Kind.RUNNER, "Комнаты", true);
        addNavItem(trainNav, AppSection.HISTORY, VectorIcons.Kind.HISTORY, "История", false);
        addNavItem(trainNav, AppSection.AI_GHOST, VectorIcons.Kind.SPARK, "AI Ghost Runner", false);
        sidebar.add(trainNav, "growx");

        JLabel socialGroup = UiFactory.mutedLabel("СООБЩЕСТВО");
        socialGroup.setFont(ThemeTypography.CAPTION);
        sidebar.add(socialGroup, "gapleft 10");

        JPanel socialNav = new JPanel(new MigLayout("insets 0, wrap 1, gapy 4, fillx", "[grow, fill]", ""));
        socialNav.setOpaque(false);
        addNavItem(socialNav, AppSection.FRIENDS, VectorIcons.Kind.FRIENDS, "Друзья", true);
        addNavItem(socialNav, AppSection.PROFILE, VectorIcons.Kind.USER, "Профиль", true);
        sidebar.add(socialNav, "growx");

        // Bottom user bar
        RoundedPanel userCard = new RoundedPanel(
                new MigLayout("insets 10 12 10 10, gap 10, fillx", "[][grow][]", "[]"),
                ThemeMetrics.RADIUS_INPUT,
                ThemePalette.BG_SURFACE,
                ThemePalette.BORDER);
        userAvatar = new AvatarBadge(36);
        JPanel userMeta = new JPanel(new MigLayout("insets 0, gap 2, wrap 1, fillx", "[grow, fill]", ""));
        userMeta.setOpaque(false);
        userNameLabel = UiFactory.bodyLabel("Бегун");
        userNameLabel.setFont(ThemeTypography.BODY_BOLD);
        userIdLabel = UiFactory.mutedLabel("ID #—");
        userIdLabel.setFont(ThemeTypography.CAPTION);
        userMeta.add(userNameLabel);
        userMeta.add(userIdLabel);

        JButton logoutIconBtn = UiFactory.iconButton(VectorIcons.Kind.LOGOUT, "Выйти");
        logoutIconBtn.addActionListener(e -> {
            if (onLogout != null) {
                onLogout.run();
            }
        });

        userCard.add(userAvatar, "aligny center");
        userCard.add(userMeta, "growx, aligny center");
        userCard.add(logoutIconBtn, "aligny center");
        sidebar.add(userCard, "growx");

        add(sidebar, "growy");

        // Main area (TopBar + Content)
        JPanel mainArea = new JPanel(new MigLayout("fill, insets 0, gap 0, wrap 1", "[grow, fill, 0::]", "[64!, fill][grow, fill]"));
        mainArea.setBackground(ThemePalette.BG_APP);

        // TopBar (64px)
        topBar = new JPanel(new MigLayout("fill, insets 0 24 0 24", "[grow, fill, 0::]16[]", "[center]"));
        topBar.setBackground(ThemePalette.BG_APP);
        topBar.setBorder(javax.swing.BorderFactory.createMatteBorder(0, 0, 1, 0, ThemePalette.BORDER));

        JPanel titleCol = new JPanel(new MigLayout("insets 0, gap 2, wrap 1, fillx", "[grow, fill, 0::]", ""));
        titleCol.setOpaque(false);
        pageTitleLabel = UiFactory.titleLabel("Комнаты");
        pageTitleLabel.setFont(ThemeTypography.H2);
        pageSubtitleLabel = UiFactory.mutedLabel("Создайте забег или присоединитесь по инвайт-коду");
        titleCol.add(pageTitleLabel);
        titleCol.add(pageSubtitleLabel);

        JPanel rightActions = new JPanel(new MigLayout("insets 0, gap 10", "[][]", "[center]"));
        rightActions.setOpaque(false);
        pingBadge = UiFactory.badge("Онлайн", StatusBadge.Variant.SUCCESS);
        pingBadge.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        pingBadge.setToolTipText("Нажмите, чтобы проверить соединение");
        pingBadge.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (onAuthPing != null) {
                    onAuthPing.run();
                }
            }
        });

        JButton logsBtn = UiFactory.iconButton(VectorIcons.Kind.TERMINAL, "Логи приложения");
        logsBtn.addActionListener(e -> {
            if (onOpenLogs != null) {
                onOpenLogs.run();
            }
        });

        rightActions.add(pingBadge);
        rightActions.add(logsBtn);

        topBar.add(titleCol, "growx");
        topBar.add(rightActions, "align right");
        mainArea.add(topBar, "growx");

        // Content CardLayout
        contentLayout = new CardLayout();
        contentPanel = new JPanel(contentLayout);
        contentPanel.setBackground(ThemePalette.BG_APP);

        roomsHubView = new RoomsHubView();
        activeRoomView = new ActiveRoomView();
        profileView = new ProfileView();

        historyPlaceholder = new PlaceholderView(
                "История тренировок",
                "Здесь появится журнал завершённых забегов, темп по километрам, пульс и сравнение с друзьями.",
                List.of("Экспорт в GPX / TCX", "График прогресса по неделям", "Повтор маршрута с AI Ghost"));
        friendsView = new FriendsView();
        aiGhostPlaceholder = new PlaceholderView(
                "AI Ghost Runner",
                "Виртуальный пейсмейкер на базе ваших прошлых тренировок или целевого темпа на 5K/10K/полумарафон.",
                List.of("Выбор целевого темпа", "Голосовые подсказки отставания", "Адаптивный финишный спурт"));

        contentPanel.add(UiFactory.scrollPane(roomsHubView), CARD_ROOMS_HUB);
        contentPanel.add(UiFactory.scrollPane(activeRoomView), CARD_ACTIVE_ROOM);
        contentPanel.add(UiFactory.scrollPane(profileView), CARD_PROFILE);
        contentPanel.add(UiFactory.scrollPane(historyPlaceholder), CARD_HISTORY);
        contentPanel.add(UiFactory.scrollPane(friendsView), CARD_FRIENDS);
        contentPanel.add(UiFactory.scrollPane(aiGhostPlaceholder), CARD_AI_GHOST);

        mainArea.add(contentPanel, "grow");
        add(mainArea, "grow");

        showSection(AppSection.ROOMS);
    }

    private void addNavItem(JPanel container, AppSection section, VectorIcons.Kind icon, String label, boolean implemented) {
        JButton btn = UiFactory.navButton(icon, label, implemented);
        btn.addActionListener(e -> {
            if (onSectionSelected != null) {
                onSectionSelected.accept(section);
            }
        });
        navButtons.put(section, btn);
        container.add(btn, "growx");
    }

    public RoomsHubView getRoomsHubView() {
        return roomsHubView;
    }

    public ActiveRoomView getActiveRoomView() {
        return activeRoomView;
    }

    public ProfileView getProfileView() {
        return profileView;
    }

    public FriendsView getFriendsView() {
        return friendsView;
    }

    public void showSection(AppSection section) {
        this.currentSection = section;
        for (Map.Entry<AppSection, JButton> entry : navButtons.entrySet()) {
            UiFactory.setNavActive(entry.getValue(), entry.getKey() == section);
        }

        switch (section) {
            case ROOMS -> {
                pageTitleLabel.setText(inActiveRoom ? "Активная комната" : "Комнаты");
                pageSubtitleLabel.setText(inActiveRoom
                        ? "Синхронная тренировка в реальном времени"
                        : "Создайте забег или присоединитесь по инвайт-коду");
                contentLayout.show(contentPanel, inActiveRoom ? CARD_ACTIVE_ROOM : CARD_ROOMS_HUB);
            }
            case PROFILE -> {
                pageTitleLabel.setText("Профиль");
                pageSubtitleLabel.setText("Управление аккаунтом, сессией и интеграциями");
                contentLayout.show(contentPanel, CARD_PROFILE);
            }
            case HISTORY -> {
                pageTitleLabel.setText("История");
                pageSubtitleLabel.setText("Функция в разработке");
                contentLayout.show(contentPanel, CARD_HISTORY);
            }
            case FRIENDS -> {
                pageTitleLabel.setText("Друзья");
                pageSubtitleLabel.setText("Поиск бегунов, заявки в друзья и приглашения в комнаты");
                contentLayout.show(contentPanel, CARD_FRIENDS);
            }
            case AI_GHOST -> {
                pageTitleLabel.setText("AI Ghost Runner");
                pageSubtitleLabel.setText("Функция в разработке");
                contentLayout.show(contentPanel, CARD_AI_GHOST);
            }
        }
        topBar.revalidate();
        topBar.repaint();
    }

    public void showActiveRoom(boolean active) {
        this.inActiveRoom = active;
        if (this.currentSection == AppSection.ROOMS) {
            showSection(AppSection.ROOMS);
        }
    }

    public void renderSession(UserSession session) {
        if (session == null) {
            return;
        }
        String name = session.username() != null && !session.username().isBlank() ? session.username() : "Бегун";
        userAvatar.setUsername(name);
        userNameLabel.setText(name);
        userIdLabel.setText(session.userId() != null ? "ID #" + session.userId() : "Участник");
        profileView.renderSession(session);
        revalidate();
        repaint();
    }

    public void renderProfile(UserProfile profile) {
        if (profile == null) {
            return;
        }
        String name = profile.effectiveName();
        userAvatar.setUsername(name);
        userAvatar.setAccentColor(profile.avatarColor());
        userNameLabel.setText(name);
        profileView.renderProfile(profile);
        revalidate();
        repaint();
    }

    public void renderPing(PingStatus status) {
        if (status != null && status.reachable()) {
            pingBadge.setBadge("Онлайн • " + status.latencyMs() + " мс", StatusBadge.Variant.SUCCESS);
        } else {
            pingBadge.setBadge("Нет связи", StatusBadge.Variant.DANGER);
        }
        topBar.revalidate();
        topBar.repaint();
    }

    public void setOnSectionSelected(Consumer<AppSection> onSectionSelected) {
        this.onSectionSelected = onSectionSelected;
    }

    public void setOnLogout(Runnable onLogout) {
        this.onLogout = onLogout;
    }

    public void setOnRefreshToken(Runnable onRefreshToken) {
        this.onRefreshToken = onRefreshToken;
    }

    public void setOnAuthPing(Runnable onAuthPing) {
        this.onAuthPing = onAuthPing;
    }

    public void setOnOpenLogs(Runnable onOpenLogs) {
        this.onOpenLogs = onOpenLogs;
    }

    public void setOnNotImplemented(Consumer<String> onNotImplemented) {
        this.onNotImplemented = onNotImplemented;
        roomsHubView.setOnNotImplemented(onNotImplemented);
        activeRoomView.setOnNotImplemented(onNotImplemented);
        profileView.setOnNotImplemented(onNotImplemented);
        historyPlaceholder.setOnNotImplemented(onNotImplemented);
        aiGhostPlaceholder.setOnNotImplemented(onNotImplemented);
    }
}
