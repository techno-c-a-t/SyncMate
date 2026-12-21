package com.syncmate.mobile.viewmodel

import com.syncmate.mobile.model.*

data class SyncMateUiState(
    val serverBaseUrl: String = "https://syncmate.technocat.cc/api/v1",
    val pingStatus: PingStatus? = null,
    val isLoading: Boolean = false,
    val session: UserSession? = null,
    val profile: UserProfile? = null,
    val activeSection: MobileSection = MobileSection.ROOMS,

    // Rooms Hub
    val currentRoom: RoomData? = null,
    val previewRoom: RoomData? = null,
    val previewQueryCode: String? = null,
    val publicRooms: List<RoomData> = emptyList(),
    val publicRoomsPage: Int = 0,
    val publicRoomsTotalPages: Int = 1,
    val publicRoomsHasNext: Boolean = false,
    val publicSearchQuery: String = "",

    // Active Room: Chat, Telemetry & Foreground Daemon
    val leavingRoom: Boolean = false,
    val chatMessages: List<ChatMessageData> = emptyList(),
    val failedChatMessages: List<FailedChatMessage> = emptyList(),
    val wsConnected: Boolean = false,
    val daemonRunning: Boolean = false,
    val telemetrySnapshot: RoomTelemetrySnapshot? = null,
    val betaMode: Boolean = false,
    val geoMode: GeoMode = GeoMode.REAL_GPS,
    val trackingActive: Boolean = false,
    val autoStartFailed: Boolean = false,
    val manualTrackingStopped: Boolean = false,
    val finishPendingUpload: Boolean = false,
    val personalFinishFailed: Boolean = false,
    val offlineGpsPoints: Int = 0,
    val telemetrySchemaVersion: Int = 2,
    val hasLocationPermission: Boolean = false,
    val hasActivityPermission: Boolean = false,
    val hasNotificationPermission: Boolean = false,
    val localStepsCount: Int = 0,
    val gpsStatusText: String = "Отключён",

    // Friends & Invites
    val friends: List<FriendData> = emptyList(),
    val friendRequests: FriendRequestsData = FriendRequestsData(),
    val searchResults: List<UserSummary> = emptyList(),
    val incomingInvites: List<RoomInviteData> = emptyList(),

    // History & Google OAuth2
    val googleAuthEnabled: Boolean = false,
    val historyItems: List<WorkoutHistorySummary> = emptyList(),
    val historyPage: Int = 0,
    val historyTotalPages: Int = 1,
    val historyHasNext: Boolean = false,
    val historyTotals: HistoryTotals = HistoryTotals(),
    val historyDetail: WorkoutHistoryDetail? = null,
    val historySelectedUserId: Long? = null,
    val historyTrack: List<TrackPoint> = emptyList(),

    // Feedback
    val toast: ToastMessage? = null
)

interface SyncMateActions {
    // Auth & Server
    fun onUpdateServerUrl(url: String)
    fun onToggleBetaMode(enabled: Boolean)
    fun onPing()
    fun onAuthPing()
    fun onLogin(username: String, password: String)
    fun onRegister(username: String, password: String)
    fun onStartGoogleLogin()
    fun onRefreshSession()
    fun onLogout()
    fun onLogoutAll()

    // Navigation & Toast
    fun onSelectSection(section: MobileSection)
    fun onDismissToast()

    // Rooms Hub
    fun onCreateRoom(
        title: String,
        goal: String,
        isPublic: Boolean,
        broadcastIntervalSec: Int,
        roomMode: RoomMode = RoomMode.NORMAL,
        activityType: ActivityType = ActivityType.RUNNING,
        goalType: GoalType = GoalType.NONE,
        goalValue: Double? = null
    )
    fun onPreviewRoom(inviteCode: String)
    fun onClearRoomPreview()
    fun onJoinRoom(inviteCode: String)
    fun onLoadPublicRooms(page: Int, query: String)

    // Active Room & Moderation
    fun onRefreshRoom()
    fun onLeaveRoom()
    fun onStartWorkout()
    fun onFinishWorkout()
    fun onUpdateGoal(goal: String, goalType: GoalType = GoalType.NONE, goalValue: Double? = null)
    fun onUpdateBroadcastInterval(intervalSec: Int)
    fun onToggleEntryClosed(entryClosed: Boolean)
    fun onKickUser(targetUserId: Long)
    fun onBanUser(targetUserId: Long)
    fun onUnbanUser(targetUserId: Long)
    fun onTransferOwner(newOwnerId: Long)
    fun onInviteFriendToRoom(friendUserId: Long)
    fun onSendChatMessage(content: String)
    fun onRetryChatMessage(localId: String)
    fun onDismissFailedChatMessage(localId: String)

    // Telemetry, Pause, Personal Finish & Geo Daemon
    fun onSelectGeoMode(mode: GeoMode)
    fun onSelectSchemaVersion(version: Int)
    fun onToggleTracking(enable: Boolean)
    fun onAutoStartTracking()
    fun onPausePersonal()
    fun onResumePersonal()
    fun onFinishPersonal()
    fun onSendFlashCheatTest()
    fun onLocationPermissionResult(granted: Boolean)
    fun onActivityPermissionResult(granted: Boolean)
    fun onNotificationPermissionResult(granted: Boolean)

    // Friends & Profile
    fun onRefreshSocial()
    fun onSearchUsers(query: String)
    fun onSendFriendRequest(username: String)
    fun onAcceptFriendRequest(requestId: Long)
    fun onDeclineFriendRequest(requestId: Long)
    fun onRemoveFriend(friendUserId: Long)
    fun onAcceptRoomInvite(inviteId: Long)
    fun onDeclineRoomInvite(inviteId: Long)
    fun onSaveProfile(
        displayName: String,
        bio: String,
        avatarColor: String,
        favoriteActivity: String,
        weightKg: Double = 70.0
    )

    // History
    fun onLoadHistory(page: Int = 0)
    fun onOpenHistoryDetail(roomId: Long)
    fun onCloseHistoryDetail()
    fun onSelectHistoryTrack(roomId: Long, userId: Long)
}
