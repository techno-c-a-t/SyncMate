package com.syncmate.client.controller;

import com.syncmate.client.model.AppModel;
import com.syncmate.client.model.FriendData;
import com.syncmate.client.model.FriendRequestsData;
import com.syncmate.client.model.RoomData;
import com.syncmate.client.model.RoomInviteData;
import com.syncmate.client.model.UserProfile;
import com.syncmate.client.model.UserSummary;
import com.syncmate.client.network.ApiClient;
import com.syncmate.client.theme.ToastOverlay;
import com.syncmate.client.view.FriendsView;
import com.syncmate.client.view.MainFrame;
import com.syncmate.client.view.ProfileView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.util.List;
import java.util.concurrent.ExecutorService;

public class SocialController {

    private static final Logger log = LoggerFactory.getLogger(SocialController.class);

    private final AppModel model;
    private final ApiClient apiClient;
    private final MainFrame mainFrame;
    private final ExecutorService executor;

    public SocialController(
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

    private void wireViews() {
        ProfileView profileView = mainFrame.getShellView().getProfileView();
        profileView.setOnSaveProfile(this::handleSaveProfile);

        FriendsView friendsView = mainFrame.getShellView().getFriendsView();
        friendsView.setOnSearchUsers(this::handleSearchUsers);
        friendsView.setOnSendFriendRequest(this::handleSendFriendRequest);
        friendsView.setOnAcceptFriendRequest(this::handleAcceptFriendRequest);
        friendsView.setOnDeclineFriendRequest(this::handleDeclineFriendRequest);
        friendsView.setOnRemoveFriend(this::handleRemoveFriend);
        friendsView.setOnAcceptRoomInvite(this::handleAcceptRoomInvite);
        friendsView.setOnDeclineRoomInvite(this::handleDeclineRoomInvite);
        friendsView.setOnRefresh(this::refreshAll);
    }

    public void refreshProfile() {
        if (!model.isAuthenticated()) {
            return;
        }
        executor.submit(() -> {
            try {
                UserProfile profile = apiClient.getMyProfile();
                SwingUtilities.invokeLater(() -> model.setUserProfile(profile));
            } catch (Exception ex) {
                log.warn("[SOCIAL] Failed to load profile: {}", ex.getMessage());
            }
        });
    }

    public void refreshAll() {
        if (!model.isAuthenticated()) {
            return;
        }
        executor.submit(() -> {
            try {
                List<FriendData> friends = apiClient.getFriends();
                FriendRequestsData requests = apiClient.getFriendRequests();
                List<RoomInviteData> invites = apiClient.getIncomingRoomInvites();
                SwingUtilities.invokeLater(() -> {
                    FriendsView fv = mainFrame.getShellView().getFriendsView();
                    fv.renderFriends(friends);
                    fv.renderFriendRequests(requests);
                    fv.renderRoomInvites(invites);
                    mainFrame.getShellView().getRoomsHubView().renderIncomingInvites(invites);
                });
            } catch (Exception ex) {
                log.warn("[SOCIAL] Failed to refresh social data: {}", ex.getMessage());
            }
        });
    }

    private void handleSaveProfile(ProfileView.ProfileFormData form) {
        Double weightKg = form.weightKg();
        if (weightKg != null && (!Double.isFinite(weightKg) || weightKg < 25.0 || weightKg > 250.0)) {
            mainFrame.showToast(
                    "Некорректный вес",
                    "Укажите вес от 25 до 250 кг",
                    ToastOverlay.Type.WARNING
            );
            return;
        }
        executor.submit(() -> {
            try {
                UserProfile updated = apiClient.updateMyProfile(
                        form.displayName(),
                        form.bio(),
                        form.avatarColor(),
                        form.favoriteActivity(),
                        weightKg
                );
                SwingUtilities.invokeLater(() -> {
                    model.setUserProfile(updated);
                    mainFrame.showToast("Профиль обновлён", "Изменения сохранены", ToastOverlay.Type.SUCCESS);
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Ошибка сохранения профиля", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handleSearchUsers(String query) {
        executor.submit(() -> {
            try {
                List<UserSummary> users = apiClient.searchUsers(query);
                SwingUtilities.invokeLater(() -> mainFrame.getShellView().getFriendsView().renderSearchResults(users));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Ошибка поиска", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handleSendFriendRequest(String username) {
        executor.submit(() -> {
            try {
                apiClient.sendFriendRequest(username);
                SwingUtilities.invokeLater(() -> {
                    mainFrame.showToast("Заявка отправлена", "Пользователь @" + username, ToastOverlay.Type.SUCCESS);
                    refreshAll();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Не удалось отправить заявку", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handleAcceptFriendRequest(Long requestId) {
        executor.submit(() -> {
            try {
                FriendData f = apiClient.acceptFriendRequest(requestId);
                SwingUtilities.invokeLater(() -> {
                    mainFrame.showToast("Заявка принята", f.effectiveName() + " теперь в друзьях", ToastOverlay.Type.SUCCESS);
                    refreshAll();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Ошибка", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handleDeclineFriendRequest(Long requestId) {
        executor.submit(() -> {
            try {
                apiClient.declineFriendRequest(requestId);
                SwingUtilities.invokeLater(() -> {
                    mainFrame.showToast("Заявка отклонена", "Список обновлён", ToastOverlay.Type.INFO);
                    refreshAll();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Ошибка", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    private void handleRemoveFriend(Long friendUserId) {
        executor.submit(() -> {
            try {
                apiClient.removeFriend(friendUserId);
                SwingUtilities.invokeLater(() -> {
                    mainFrame.showToast("Удалено", "Пользователь удалён из друзей", ToastOverlay.Type.INFO);
                    refreshAll();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Ошибка", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    public void handleAcceptRoomInvite(Long inviteId) {
        executor.submit(() -> {
            try {
                RoomData room = apiClient.acceptRoomInvite(inviteId);
                SwingUtilities.invokeLater(() -> {
                    model.setCurrentRoom(room);
                    model.setActiveSection(com.syncmate.client.model.AppSection.ROOMS);
                    mainFrame.showToast("Вы вошли в комнату", room.title(), ToastOverlay.Type.SUCCESS);
                    refreshAll();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Не удалось принять приглашение", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    public void handleDeclineRoomInvite(Long inviteId) {
        executor.submit(() -> {
            try {
                apiClient.declineRoomInvite(inviteId);
                SwingUtilities.invokeLater(() -> {
                    mainFrame.showToast("Приглашение отклонено", "Готово", ToastOverlay.Type.INFO);
                    refreshAll();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Ошибка", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }

    public void showInviteFriendDialog(Long roomId) {
        executor.submit(() -> {
            try {
                List<FriendData> friends = apiClient.getFriends();
                SwingUtilities.invokeLater(() -> {
                    if (friends.isEmpty()) {
                        mainFrame.showToast("Нет друзей", "Сначала добавьте друзей в разделе «Друзья»", ToastOverlay.Type.INFO);
                        return;
                    }
                    String[] options = friends.stream()
                            .map(f -> f.effectiveName() + " (@" + f.username() + ")")
                            .toArray(String[]::new);
                    Object selected = JOptionPane.showInputDialog(
                            mainFrame,
                            "Выберите друга для приглашения в комнату:",
                            "Пригласить друга",
                            JOptionPane.PLAIN_MESSAGE,
                            null,
                            options,
                            options[0]
                    );
                    if (selected != null) {
                        int idx = java.util.Arrays.asList(options).indexOf(selected.toString());
                        if (idx >= 0) {
                            FriendData chosen = friends.get(idx);
                            executor.submit(() -> {
                                try {
                                    apiClient.sendRoomInvite(roomId, chosen.userId());
                                    SwingUtilities.invokeLater(() ->
                                            mainFrame.showToast("Приглашение отправлено", chosen.effectiveName(), ToastOverlay.Type.SUCCESS));
                                } catch (Exception ex) {
                                    SwingUtilities.invokeLater(() ->
                                            mainFrame.showToast("Не удалось пригласить", ex.getMessage(), ToastOverlay.Type.ERROR));
                                }
                            });
                        }
                    }
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        mainFrame.showToast("Ошибка загрузки друзей", ex.getMessage(), ToastOverlay.Type.ERROR));
            }
        });
    }
}
