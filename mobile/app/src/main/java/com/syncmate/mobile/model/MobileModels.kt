package com.syncmate.mobile.model

enum class MobileSection {
    ROOMS,
    HISTORY,
    FRIENDS,
    PROFILE
}

enum class RoomStatus {
    WAITING,
    TRAINING,
    FINISHED
}

enum class RoomMode {
    NORMAL,
    MARATHON
}

enum class ActivityType(
    val labelRu: String,
    val maxSpeedMps: Double,
    val maxSingleJumpMeters: Double,
    val usesSteps: Boolean
) {
    RUNNING("Бег", 12.5, 150.0, true),
    WALKING("Ходьба", 4.2, 80.0, true),
    CYCLING("Вело", 25.0, 300.0, false);

    companion object {
        fun fromRaw(raw: String?): ActivityType =
            runCatching { valueOf((raw ?: "RUNNING").trim().uppercase()) }.getOrDefault(RUNNING)
    }
}

enum class GoalType {
    NONE,
    DISTANCE_METERS,
    DURATION_SEC,
    CALORIES,
    GEO_POINT
}

enum class GeoMode {
    REAL_GPS,
    MOCK_SIMULATOR
}

data class UserSession(
    val accessToken: String,
    val refreshToken: String,
    val tokenType: String = "Bearer",
    val expiresIn: Long = 900L,
    val userId: Long,
    val username: String
)

data class UserProfile(
    val id: Long,
    val username: String,
    val displayName: String? = null,
    val bio: String? = null,
    val avatarColor: String = "#22C55E",
    val favoriteActivity: String = "Бег",
    val weightKg: Double = 70.0,
    val createdAt: String? = null
) {
    fun effectiveName(): String = displayName?.takeIf { it.isNotBlank() } ?: username
}

data class UserSummary(
    val id: Long,
    val username: String,
    val displayName: String? = null,
    val avatarColor: String = "#22C55E"
) {
    fun effectiveName(): String = displayName?.takeIf { it.isNotBlank() } ?: username
}

data class RoomMember(
    val id: Long,
    val username: String,
    val displayName: String? = null,
    val avatarColor: String = "#22C55E"
) {
    fun effectiveName(): String = displayName?.takeIf { it.isNotBlank() } ?: username
}

data class RoomData(
    val id: Long,
    val title: String,
    val inviteCode: String,
    val status: RoomStatus,
    val goal: String? = null,
    val roomMode: RoomMode = RoomMode.NORMAL,
    val activityType: ActivityType = ActivityType.RUNNING,
    val goalType: GoalType = GoalType.NONE,
    val goalValue: Double? = null,
    val goalLat: Double? = null,
    val goalLon: Double? = null,
    val isPublic: Boolean = false,
    val entryClosed: Boolean = false,
    val broadcastIntervalSec: Int = 2,
    val startedAt: String? = null,
    val finishedAt: String? = null,
    val ownerId: Long,
    val ownerUsername: String,
    val participantUsernames: List<String> = emptyList(),
    val participants: List<RoomMember> = emptyList(),
    val bannedUsers: List<RoomMember> = emptyList(),
    val recentlyLeftUsers: List<RoomMember> = emptyList()
) {
    fun isOwner(userId: Long?): Boolean = userId != null && ownerId == userId
    fun hasParticipant(userId: Long?): Boolean = userId != null && participants.any { it.id == userId }
}

data class PublicRoomsPage(
    val inviteCodes: List<String>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int,
    val hasNext: Boolean
)

data class FriendData(
    val userId: Long,
    val username: String,
    val displayName: String? = null,
    val avatarColor: String = "#22C55E",
    val friendsSince: String? = null
) {
    fun effectiveName(): String = displayName?.takeIf { it.isNotBlank() } ?: username
}

data class FriendRequestData(
    val requestId: Long,
    val userId: Long,
    val username: String,
    val displayName: String? = null,
    val avatarColor: String = "#22C55E",
    val status: String = "PENDING",
    val createdAt: String? = null
) {
    fun effectiveName(): String = displayName?.takeIf { it.isNotBlank() } ?: username
}

data class FriendRequestsData(
    val incoming: List<FriendRequestData> = emptyList(),
    val outgoing: List<FriendRequestData> = emptyList()
)

data class RoomInviteData(
    val id: Long,
    val roomId: Long,
    val roomTitle: String,
    val inviteCode: String,
    val isPublic: Boolean,
    val senderId: Long,
    val senderUsername: String,
    val senderDisplayName: String? = null,
    val status: String = "PENDING",
    val createdAt: String? = null
) {
    fun effectiveSenderName(): String = senderDisplayName?.takeIf { it.isNotBlank() } ?: senderUsername
}

data class ChatMessageData(
    val id: Long,
    val roomId: Long,
    val senderId: Long,
    val senderUsername: String,
    val senderDisplayName: String? = null,
    val senderAvatarColor: String = "#22C55E",
    val content: String,
    val clientMessageId: String? = null,
    val createdAt: String? = null
) {
    fun effectiveSenderName(): String = senderDisplayName?.takeIf { it.isNotBlank() } ?: senderUsername
}

data class FailedChatMessage(
    val localId: String,
    val content: String,
    val error: String,
    val retrying: Boolean = false
)

data class TrackPoint(
    val lat: Double,
    val lon: Double,
    val timestampMs: Long,
    val altitudeM: Float? = null,
    val breakBefore: Boolean = false
)

data class ParticipantTelemetry(
    val userId: Long,
    val username: String,
    val displayName: String? = null,
    val avatarColor: String = "#22C55E",
    val hasPosition: Boolean = false,
    val lastLat: Double = 0.0,
    val lastLon: Double = 0.0,
    val totalDistanceMeters: Double = 0.0,
    val currentSpeedMps: Float = 0f,
    val avgSpeedMps: Float = 0f,
    val lastHeartRate: Int? = null,
    val acceptedPoints: Int = 0,
    val rejectedPoints: Int = 0,
    val lastPointAtMs: Long = 0L,
    val track: List<TrackPoint> = emptyList(),
    val elevationGainMeters: Double = 0.0,
    val elevationLossMeters: Double = 0.0,
    val caloriesBurned: Double = 0.0,
    val totalSteps: Int = 0,
    val cadenceSpm: Int = 0,
    val isPaused: Boolean = false,
    val personalFinished: Boolean = false,
    val personalFinishedAtMs: Long = 0L,
    val activeDurationSec: Long = 0L,
    val finishReason: String = "",
    val weatherTempC: Float? = null,
    val weatherWindMps: Float? = null,
    val weatherCode: Int? = null,
    val weatherSummary: String = "",
    val suspiciousActivity: Boolean = false
) {
    fun effectiveName(): String = displayName?.takeIf { it.isNotBlank() } ?: username
}

data class RoomTelemetrySnapshot(
    val roomId: Long,
    val serverTimeMs: Long,
    val broadcastIntervalSec: Int,
    val roomStatus: String,
    val participants: List<ParticipantTelemetry> = emptyList(),
    val roomMode: RoomMode = RoomMode.NORMAL,
    val activityType: ActivityType = ActivityType.RUNNING,
    val goalType: GoalType = GoalType.NONE,
    val goalValue: Double = 0.0,
    val startedAtMs: Long = 0L,
    val finishedAtMs: Long = 0L
)

data class PingStatus(
    val reachable: Boolean,
    val authenticated: Boolean,
    val latencyMs: Long,
    val message: String
)

data class ToastMessage(
    val id: Long = System.currentTimeMillis(),
    val title: String,
    val body: String,
    val isError: Boolean = false
)

data class GoogleAuthConfig(
    val enabled: Boolean = false,
    val clientId: String = "",
    val hasWebCodeFlow: Boolean = false
)

data class HistoryTotals(
    val totalWorkouts: Long = 0L,
    val totalDistanceMeters: Double = 0.0,
    val totalDurationSec: Long = 0L,
    val totalCaloriesBurned: Double = 0.0
)

data class WorkoutHistorySummary(
    val roomId: Long,
    val title: String,
    val inviteCode: String,
    val roomStatus: String,
    val roomMode: RoomMode = RoomMode.NORMAL,
    val activityType: ActivityType = ActivityType.RUNNING,
    val goalType: GoalType = GoalType.NONE,
    val goalValue: Double? = null,
    val startedAt: String? = null,
    val finishedAt: String? = null,
    val recordedAt: String? = null,
    val totalDistanceMeters: Double = 0.0,
    val activeDurationSec: Long = 0L,
    val avgSpeedMps: Double = 0.0,
    val elevationGainMeters: Double = 0.0,
    val elevationLossMeters: Double = 0.0,
    val caloriesBurned: Double = 0.0,
    val totalSteps: Int = 0,
    val cadenceSpm: Int = 0,
    val lastHeartRate: Int? = null,
    val personalFinished: Boolean = false,
    val finishReason: String = "",
    val weatherTempC: Float? = null,
    val weatherSummary: String = "",
    val suspiciousActivity: Boolean = false,
    val participantCount: Int = 1,
    val myRank: Int = 1
)

data class HistoryPage(
    val content: List<WorkoutHistorySummary> = emptyList(),
    val page: Int = 0,
    val size: Int = 12,
    val totalElements: Long = 0L,
    val totalPages: Int = 1,
    val hasNext: Boolean = false,
    val totals: HistoryTotals = HistoryTotals()
)

data class WorkoutHistoryParticipant(
    val userId: Long,
    val username: String,
    val displayName: String? = null,
    val avatarColor: String = "#22C55E",
    val rank: Int = 1,
    val totalDistanceMeters: Double = 0.0,
    val activeDurationSec: Long = 0L,
    val avgSpeedMps: Double = 0.0,
    val elevationGainMeters: Double = 0.0,
    val caloriesBurned: Double = 0.0,
    val totalSteps: Int = 0,
    val lastHeartRate: Int? = null,
    val personalFinished: Boolean = false,
    val finishReason: String = "",
    val suspiciousActivity: Boolean = false
) {
    fun effectiveName(): String = displayName?.takeIf { it.isNotBlank() } ?: username
}

data class WorkoutHistoryDetail(
    val summary: WorkoutHistorySummary,
    val participants: List<WorkoutHistoryParticipant> = emptyList(),
    val myTrack: List<TrackPoint> = emptyList()
)
