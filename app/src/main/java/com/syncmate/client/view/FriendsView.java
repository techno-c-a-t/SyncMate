package com.syncmate.client.view;

import com.syncmate.client.model.FriendData;
import com.syncmate.client.model.FriendRequestData;
import com.syncmate.client.model.FriendRequestsData;
import com.syncmate.client.model.RoomInviteData;
import com.syncmate.client.model.UserSummary;
import com.syncmate.client.theme.AvatarBadge;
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
import javax.swing.JTextField;
import java.util.List;
import java.util.function.Consumer;

/**
 * Friends, runner search, friend requests, and incoming room invites view.
 */
public class FriendsView extends JPanel {

    private final JTextField searchField;
    private final JPanel searchResultsPanel;
    private final JPanel friendsListPanel;
    private final JPanel invitesListPanel;
    private final JPanel requestsListPanel;

    private Consumer<String> onSearchUsers;
    private Consumer<String> onSendFriendRequest;
    private Consumer<Long> onAcceptFriendRequest;
    private Consumer<Long> onDeclineFriendRequest;
    private Consumer<Long> onRemoveFriend;
    private Consumer<Long> onAcceptRoomInvite;
    private Consumer<Long> onDeclineRoomInvite;
    private Runnable onRefresh;

    public FriendsView() {
        super(new MigLayout("fillx, wrap 2, insets 24", "[grow, sg col, fill, 0::]20[grow, sg col, fill, 0::]", "[]20[]"));
        setBackground(ThemePalette.BG_APP);

        // Left Column: Search + Friends List
        JPanel leftCol = new JPanel(new MigLayout("insets 0, wrap 1, gapy 16, fillx", "[grow, fill, 0::]", ""));
        leftCol.setOpaque(false);

        RoundedPanel searchCard = UiFactory.card(
                new MigLayout("fillx, insets 20, wrap 1, gapy 10", "[grow, fill, 0::]", ""));
        searchCard.add(UiFactory.sectionLabel("Найти бегуна"));
        JPanel searchRow = new JPanel(new MigLayout("insets 0, gap 8, fillx", "[grow, fill, 0::][]", "[]"));
        searchRow.setOpaque(false);
        searchField = UiFactory.textField("Никнейм или имя...");
        searchField.addActionListener(e -> triggerSearch());
        JButton searchBtn = UiFactory.primaryButton("Найти");
        searchBtn.addActionListener(e -> triggerSearch());
        searchRow.add(searchField, "growx");
        searchRow.add(searchBtn, "h 38!");
        searchCard.add(searchRow, "growx");

        searchResultsPanel = new JPanel(new MigLayout("insets 0, wrap 1, gapy 8, fillx", "[grow, fill, 0::]", ""));
        searchResultsPanel.setOpaque(false);
        searchResultsPanel.add(UiFactory.mutedLabel("Введите никнейм для поиска участников."), "growx");
        searchCard.add(searchResultsPanel, "growx");
        leftCol.add(searchCard, "growx");

        RoundedPanel friendsCard = UiFactory.card(
                new MigLayout("fillx, insets 20, wrap 1, gapy 10", "[grow, fill, 0::]", ""));
        JPanel friendsHeader = new JPanel(new MigLayout("insets 0, fillx", "[grow, fill, 0::][]", "[center]"));
        friendsHeader.setOpaque(false);
        friendsHeader.add(UiFactory.sectionLabel("Мои друзья"), "growx");
        JButton refreshBtn = UiFactory.iconButton(VectorIcons.Kind.REFRESH, "Обновить");
        refreshBtn.addActionListener(e -> {
            if (onRefresh != null) {
                onRefresh.run();
            }
        });
        friendsHeader.add(refreshBtn);
        friendsCard.add(friendsHeader, "growx");

        friendsListPanel = new JPanel(new MigLayout("insets 0, wrap 1, gapy 8, fillx", "[grow, fill, 0::]", ""));
        friendsListPanel.setOpaque(false);
        friendsCard.add(friendsListPanel, "growx");
        leftCol.add(friendsCard, "growx");

        // Right Column: Room Invites + Friend Requests
        JPanel rightCol = new JPanel(new MigLayout("insets 0, wrap 1, gapy 16, fillx", "[grow, fill, 0::]", ""));
        rightCol.setOpaque(false);

        RoundedPanel invitesCard = UiFactory.card(
                new MigLayout("fillx, insets 20, wrap 1, gapy 10", "[grow, fill, 0::]", ""));
        invitesCard.add(UiFactory.sectionLabel("Приглашения в комнаты"));
        invitesListPanel = new JPanel(new MigLayout("insets 0, wrap 1, gapy 8, fillx", "[grow, fill, 0::]", ""));
        invitesListPanel.setOpaque(false);
        invitesCard.add(invitesListPanel, "growx");
        rightCol.add(invitesCard, "growx");

        RoundedPanel requestsCard = UiFactory.card(
                new MigLayout("fillx, insets 20, wrap 1, gapy 10", "[grow, fill, 0::]", ""));
        requestsCard.add(UiFactory.sectionLabel("Заявки в друзья"));
        requestsListPanel = new JPanel(new MigLayout("insets 0, wrap 1, gapy 8, fillx", "[grow, fill, 0::]", ""));
        requestsListPanel.setOpaque(false);
        requestsCard.add(requestsListPanel, "growx");
        rightCol.add(requestsCard, "growx");

        add(leftCol, "aligny top");
        add(rightCol, "aligny top");
    }

    private void triggerSearch() {
        if (onSearchUsers != null) {
            onSearchUsers.accept(searchField.getText() != null ? searchField.getText().trim() : "");
        }
    }

    public void renderSearchResults(List<UserSummary> users) {
        searchResultsPanel.removeAll();
        if (users == null || users.isEmpty()) {
            searchResultsPanel.add(UiFactory.mutedLabel("Пользователи не найдены."), "growx");
        } else {
            for (UserSummary user : users) {
                RoundedPanel row = createUserRow(user.effectiveName(), "@" + user.username(), user.avatarColor());
                JButton addBtn = UiFactory.secondaryButton("Добавить");
                addBtn.addActionListener(e -> {
                    if (onSendFriendRequest != null) {
                        onSendFriendRequest.accept(user.username());
                    }
                });
                row.add(addBtn, "h 32!");
                searchResultsPanel.add(row, "growx");
            }
        }
        searchResultsPanel.revalidate();
        searchResultsPanel.repaint();
        revalidate();
    }

    public void renderFriends(List<FriendData> friends) {
        friendsListPanel.removeAll();
        if (friends == null || friends.isEmpty()) {
            friendsListPanel.add(UiFactory.mutedLabel("У вас пока нет друзей. Найдите бегуна выше!"), "growx");
        } else {
            for (FriendData f : friends) {
                RoundedPanel row = createUserRow(f.effectiveName(), "@" + f.username(), f.avatarColor());
                JButton removeBtn = UiFactory.dangerOutlineButton("Удалить");
                removeBtn.addActionListener(e -> {
                    if (onRemoveFriend != null) {
                        onRemoveFriend.accept(f.userId());
                    }
                });
                row.add(removeBtn, "h 32!");
                friendsListPanel.add(row, "growx");
            }
        }
        friendsListPanel.revalidate();
        friendsListPanel.repaint();
        revalidate();
    }

    public void renderFriendRequests(FriendRequestsData requests) {
        requestsListPanel.removeAll();
        List<FriendRequestData> incoming = requests != null && requests.incoming() != null ? requests.incoming() : List.of();
        List<FriendRequestData> outgoing = requests != null && requests.outgoing() != null ? requests.outgoing() : List.of();

        if (incoming.isEmpty() && outgoing.isEmpty()) {
            requestsListPanel.add(UiFactory.mutedLabel("Нет активных заявок в друзья."), "growx");
        } else {
            if (!incoming.isEmpty()) {
                JLabel inTitle = UiFactory.mutedLabel("Входящие");
                inTitle.setFont(ThemeTypography.CAPTION);
                requestsListPanel.add(inTitle, "growx");
                for (FriendRequestData r : incoming) {
                    RoundedPanel row = createUserRow(r.effectiveName(), "@" + r.username(), r.avatarColor());
                    JPanel btns = new JPanel(new MigLayout("insets 0, gap 6", "[][]", "[]"));
                    btns.setOpaque(false);
                    JButton acceptBtn = UiFactory.primaryButton("Принять");
                    acceptBtn.addActionListener(e -> {
                        if (onAcceptFriendRequest != null) {
                            onAcceptFriendRequest.accept(r.requestId());
                        }
                    });
                    JButton declineBtn = UiFactory.dangerOutlineButton("Откл.");
                    declineBtn.addActionListener(e -> {
                        if (onDeclineFriendRequest != null) {
                            onDeclineFriendRequest.accept(r.requestId());
                        }
                    });
                    btns.add(acceptBtn, "h 32!");
                    btns.add(declineBtn, "h 32!");
                    row.add(btns);
                    requestsListPanel.add(row, "growx");
                }
            }
            if (!outgoing.isEmpty()) {
                JLabel outTitle = UiFactory.mutedLabel("Исходящие");
                outTitle.setFont(ThemeTypography.CAPTION);
                requestsListPanel.add(outTitle, "growx, gaptop 4");
                for (FriendRequestData r : outgoing) {
                    RoundedPanel row = createUserRow(r.effectiveName(), "@" + r.username(), r.avatarColor());
                    JButton cancelBtn = UiFactory.secondaryButton("Отменить");
                    cancelBtn.addActionListener(e -> {
                        if (onDeclineFriendRequest != null) {
                            onDeclineFriendRequest.accept(r.requestId());
                        }
                    });
                    row.add(cancelBtn, "h 32!");
                    requestsListPanel.add(row, "growx");
                }
            }
        }
        requestsListPanel.revalidate();
        requestsListPanel.repaint();
        revalidate();
    }

    public void renderRoomInvites(List<RoomInviteData> invites) {
        invitesListPanel.removeAll();
        if (invites == null || invites.isEmpty()) {
            invitesListPanel.add(UiFactory.mutedLabel("Нет входящих приглашений в комнаты."), "growx");
        } else {
            for (RoomInviteData inv : invites) {
                RoundedPanel row = new RoundedPanel(
                        new MigLayout("insets 10 12 10 12, gap 8, fillx, wrap 1", "[grow, fill, 0::]", ""),
                        ThemeMetrics.RADIUS_INPUT,
                        ThemePalette.BG_SURFACE_ALT,
                        ThemePalette.BORDER);

                JPanel top = new JPanel(new MigLayout("insets 0, fillx", "[grow, fill, 0::][]", "[center]"));
                top.setOpaque(false);
                JLabel titleLbl = UiFactory.bodyLabel(inv.roomTitle() != null ? inv.roomTitle() : "Комната");
                titleLbl.setFont(ThemeTypography.BODY_BOLD);
                StatusBadge codeBadge = UiFactory.badge(inv.inviteCode(), inv.isPublic() ? StatusBadge.Variant.INFO : StatusBadge.Variant.NEUTRAL);
                top.add(titleLbl, "growx");
                top.add(codeBadge);
                row.add(top, "growx");

                row.add(UiFactory.mutedLabel("От: " + inv.effectiveSenderName()), "growx");

                JPanel actions = new JPanel(new MigLayout("insets 0, gap 8", "[][]", "[]"));
                actions.setOpaque(false);
                JButton acceptBtn = UiFactory.primaryButton("Принять");
                acceptBtn.addActionListener(e -> {
                    if (onAcceptRoomInvite != null) {
                        onAcceptRoomInvite.accept(inv.id());
                    }
                });
                JButton declineBtn = UiFactory.dangerOutlineButton("Отклонить");
                declineBtn.addActionListener(e -> {
                    if (onDeclineRoomInvite != null) {
                        onDeclineRoomInvite.accept(inv.id());
                    }
                });
                actions.add(acceptBtn, "h 32!");
                actions.add(declineBtn, "h 32!");
                row.add(actions);

                invitesListPanel.add(row, "growx");
            }
        }
        invitesListPanel.revalidate();
        invitesListPanel.repaint();
        revalidate();
    }

    private static RoundedPanel createUserRow(String title, String subtitle, String avatarColor) {
        RoundedPanel row = new RoundedPanel(
                new MigLayout("insets 10 12 10 12, gap 10, fillx", "[][grow, fill, 0::][]", "[center]"),
                ThemeMetrics.RADIUS_INPUT,
                ThemePalette.BG_SURFACE_ALT,
                ThemePalette.BORDER);
        AvatarBadge avatar = new AvatarBadge(32);
        avatar.setUsername(title);
        avatar.setAccentColor(avatarColor);

        JPanel meta = new JPanel(new MigLayout("insets 0, wrap 1, gapy 2, fillx", "[grow, fill, 0::]", ""));
        meta.setOpaque(false);
        JLabel nameLbl = UiFactory.bodyLabel(title);
        nameLbl.setFont(ThemeTypography.BODY_BOLD);
        JLabel subLbl = UiFactory.mutedLabel(subtitle);
        subLbl.setFont(ThemeTypography.CAPTION);
        meta.add(nameLbl);
        meta.add(subLbl);

        row.add(avatar);
        row.add(meta, "growx");
        return row;
    }

    public void setOnSearchUsers(Consumer<String> onSearchUsers) { this.onSearchUsers = onSearchUsers; }
    public void setOnSendFriendRequest(Consumer<String> onSendFriendRequest) { this.onSendFriendRequest = onSendFriendRequest; }
    public void setOnAcceptFriendRequest(Consumer<Long> onAcceptFriendRequest) { this.onAcceptFriendRequest = onAcceptFriendRequest; }
    public void setOnDeclineFriendRequest(Consumer<Long> onDeclineFriendRequest) { this.onDeclineFriendRequest = onDeclineFriendRequest; }
    public void setOnRemoveFriend(Consumer<Long> onRemoveFriend) { this.onRemoveFriend = onRemoveFriend; }
    public void setOnAcceptRoomInvite(Consumer<Long> onAcceptRoomInvite) { this.onAcceptRoomInvite = onAcceptRoomInvite; }
    public void setOnDeclineRoomInvite(Consumer<Long> onDeclineRoomInvite) { this.onDeclineRoomInvite = onDeclineRoomInvite; }
    public void setOnRefresh(Runnable onRefresh) { this.onRefresh = onRefresh; }
}
