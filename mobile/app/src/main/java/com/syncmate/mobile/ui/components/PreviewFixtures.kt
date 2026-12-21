package com.syncmate.mobile.ui.components

import com.syncmate.mobile.model.GeoMode
import com.syncmate.mobile.model.GoalType
import com.syncmate.mobile.model.MobileSection
import com.syncmate.mobile.model.ActivityType
import com.syncmate.mobile.model.RoomMode
import com.syncmate.mobile.viewmodel.SyncMateActions

internal object PreviewNoOpActions : SyncMateActions {
    override fun onUpdateServerUrl(url: String) = Unit
    override fun onToggleBetaMode(enabled: Boolean) = Unit
    override fun onPing() = Unit
    override fun onAuthPing() = Unit
    override fun onLogin(username: String, password: String) = Unit
    override fun onRegister(username: String, password: String) = Unit
    override fun onStartGoogleLogin() = Unit
    override fun onRefreshSession() = Unit
    override fun onLogout() = Unit
    override fun onLogoutAll() = Unit
    override fun onSelectSection(section: MobileSection) = Unit
    override fun onDismissToast() = Unit
    override fun onCreateRoom(
        title: String,
        goal: String,
        isPublic: Boolean,
        broadcastIntervalSec: Int,
        roomMode: RoomMode,
        activityType: ActivityType,
        goalType: GoalType,
        goalValue: Double?
    ) = Unit
    override fun onPreviewRoom(inviteCode: String) = Unit
    override fun onClearRoomPreview() = Unit
    override fun onJoinRoom(inviteCode: String) = Unit
    override fun onLoadPublicRooms(page: Int, query: String) = Unit
    override fun onRefreshRoom() = Unit
    override fun onLeaveRoom() = Unit
    override fun onStartWorkout() = Unit
    override fun onFinishWorkout() = Unit
    override fun onUpdateGoal(goal: String, goalType: GoalType, goalValue: Double?) = Unit
    override fun onUpdateBroadcastInterval(intervalSec: Int) = Unit
    override fun onToggleEntryClosed(entryClosed: Boolean) = Unit
    override fun onKickUser(targetUserId: Long) = Unit
    override fun onBanUser(targetUserId: Long) = Unit
    override fun onUnbanUser(targetUserId: Long) = Unit
    override fun onTransferOwner(newOwnerId: Long) = Unit
    override fun onInviteFriendToRoom(friendUserId: Long) = Unit
    override fun onSendChatMessage(content: String) = Unit
    override fun onRetryChatMessage(localId: String) = Unit
    override fun onDismissFailedChatMessage(localId: String) = Unit
    override fun onSelectGeoMode(mode: GeoMode) = Unit
    override fun onSelectSchemaVersion(version: Int) = Unit
    override fun onToggleTracking(enable: Boolean) = Unit
    override fun onAutoStartTracking() = Unit
    override fun onPausePersonal() = Unit
    override fun onResumePersonal() = Unit
    override fun onFinishPersonal() = Unit
    override fun onSendFlashCheatTest() = Unit
    override fun onLocationPermissionResult(granted: Boolean) = Unit
    override fun onActivityPermissionResult(granted: Boolean) = Unit
    override fun onNotificationPermissionResult(granted: Boolean) = Unit
    override fun onRefreshSocial() = Unit
    override fun onSearchUsers(query: String) = Unit
    override fun onSendFriendRequest(username: String) = Unit
    override fun onAcceptFriendRequest(requestId: Long) = Unit
    override fun onDeclineFriendRequest(requestId: Long) = Unit
    override fun onRemoveFriend(friendUserId: Long) = Unit
    override fun onAcceptRoomInvite(inviteId: Long) = Unit
    override fun onDeclineRoomInvite(inviteId: Long) = Unit
    override fun onSaveProfile(
        displayName: String,
        bio: String,
        avatarColor: String,
        favoriteActivity: String,
        weightKg: Double
    ) = Unit
    override fun onLoadHistory(page: Int) = Unit
    override fun onOpenHistoryDetail(roomId: Long) = Unit
    override fun onCloseHistoryDetail() = Unit
    override fun onSelectHistoryTrack(roomId: Long, userId: Long) = Unit
}
