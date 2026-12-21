package com.syncmate.mobile.network

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.syncmate.mobile.model.ActivityType
import com.syncmate.mobile.model.ChatMessageData
import com.syncmate.mobile.model.FriendData
import com.syncmate.mobile.model.FriendRequestData
import com.syncmate.mobile.model.FriendRequestsData
import com.syncmate.mobile.model.GoalType
import com.syncmate.mobile.model.GoogleAuthConfig
import com.syncmate.mobile.model.HistoryPage
import com.syncmate.mobile.model.HistoryTotals
import com.syncmate.mobile.model.PingStatus
import com.syncmate.mobile.model.PublicRoomsPage
import com.syncmate.mobile.model.RoomData
import com.syncmate.mobile.model.RoomInviteData
import com.syncmate.mobile.model.RoomMember
import com.syncmate.mobile.model.RoomMode
import com.syncmate.mobile.model.RoomStatus
import com.syncmate.mobile.model.TrackPoint
import com.syncmate.mobile.model.UserProfile
import com.syncmate.mobile.model.UserSession
import com.syncmate.mobile.model.UserSummary
import com.syncmate.mobile.model.WorkoutHistoryDetail
import com.syncmate.mobile.model.WorkoutHistoryParticipant
import com.syncmate.mobile.model.WorkoutHistorySummary
import com.syncmate.telemetry.proto.RoomSnapshotProto
import com.syncmate.telemetry.proto.TelemetryAckProto
import com.syncmate.telemetry.proto.TelemetryBatchProto
import com.syncmate.telemetry.proto.TelemetryPointProto
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.lang.reflect.Type
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

class ApiException(
    val statusCode: Int,
    val errorCode: String,
    override val message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)

class SyncMateApi(
    initialBaseUrl: String = DEFAULT_BASE_URL,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val onSessionUpdated: ((UserSession?) -> Unit)? = null
) {
    private val gson = Gson()
    private val refreshLock = Any()

    @Volatile
    private var baseUrl: String = normalizeBaseUrl(initialBaseUrl)

    @Volatile
    private var session: UserSession? = null

    fun getBaseUrl(): String = baseUrl

    fun setBaseUrl(rawUrl: String): String {
        val normalized = normalizeBaseUrl(rawUrl)
        baseUrl = normalized
        return normalized
    }

    fun getSession(): UserSession? = session

    fun setSession(newSession: UserSession?) {
        session = newSession
        onSessionUpdated?.invoke(newSession)
    }

    fun clearSession() {
        setSession(null)
    }

    // --- Ping & Auth ---

    fun ping(): PingStatus {
        val startNanos = System.nanoTime()
        val resp = sendJson("GET", "/ping", null, authenticated = false, PingResponseDto::class.java)
        val latencyMs = (System.nanoTime() - startNanos) / 1_000_000L
        return PingStatus(
            reachable = true,
            authenticated = false,
            latencyMs = latencyMs,
            message = resp?.message ?: resp?.status ?: "OK"
        )
    }

    fun authPing(): PingStatus {
        val startNanos = System.nanoTime()
        val resp = sendJson("GET", "/auth_ping", null, authenticated = true, AuthPingResponseDto::class.java)
        val latencyMs = (System.nanoTime() - startNanos) / 1_000_000L
        val userPart = resp?.username?.let { " ($it)" } ?: ""
        return PingStatus(
            reachable = true,
            authenticated = true,
            latencyMs = latencyMs,
            message = (resp?.message ?: resp?.status ?: "OK") + userPart
        )
    }

    fun register(username: String, password: String): UserSession {
        val dto = sendJson(
            "POST",
            "/auth/register",
            RegisterRequestDto(username, password),
            authenticated = false,
            AuthResponseDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при регистрации")
        val newSession = dto.toModel()
        setSession(newSession)
        return newSession
    }

    fun login(username: String, password: String): UserSession {
        val dto = sendJson(
            "POST",
            "/auth/login",
            LoginRequestDto(username, password),
            authenticated = false,
            AuthResponseDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при входе")
        val newSession = dto.toModel()
        setSession(newSession)
        return newSession
    }

    fun getGoogleAuthConfig(): GoogleAuthConfig {
        val dto = sendJson("GET", "/auth/google/config", null, authenticated = false, GoogleConfigResponseDto::class.java)
        return GoogleAuthConfig(
            enabled = dto?.enabled ?: false,
            clientId = dto?.clientId ?: "",
            hasWebCodeFlow = dto?.hasWebCodeFlow ?: false
        )
    }

    fun getGoogleAuthUrl(redirectUri: String, platform: String = "mobile"): Pair<String, String> {
        val dto = sendJson(
            "GET",
            "/auth/google/url?platform=${encodeQuery(platform)}&redirectUri=${encodeQuery(redirectUri)}",
            null,
            authenticated = false,
            GoogleAuthUrlResponseDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при получении Google OAuth URL")
        return (dto.authUrl ?: "") to (dto.state ?: "")
    }

    fun loginWithGoogleCode(code: String, redirectUri: String, state: String): UserSession {
        val dto = sendJson(
            "POST",
            "/auth/google/code",
            GoogleCodeLoginRequestDto(code, redirectUri, state),
            authenticated = false,
            AuthResponseDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при входе через Google")
        val newSession = dto.toModel()
        setSession(newSession)
        return newSession
    }

    fun getHistory(page: Int = 0, size: Int = 12): HistoryPage {
        val dto = sendJson(
            "GET",
            "/history?page=$page&size=$size",
            null,
            authenticated = true,
            HistoryPageResponseDto::class.java
        ) ?: return HistoryPage()
        return dto.toModel()
    }

    fun getHistoryDetail(roomId: Long): WorkoutHistoryDetail {
        val dto = sendJson(
            "GET",
            "/history/$roomId",
            null,
            authenticated = true,
            WorkoutHistoryDetailDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ деталей тренировки")
        return dto.toModel()
    }

    fun getHistoryTrack(roomId: Long, userId: Long? = null): List<TrackPoint> {
        val suffix = userId?.let { "?userId=$it" } ?: ""
        val arr = sendJson(
            "GET",
            "/history/$roomId/track$suffix",
            null,
            authenticated = true,
            Array<TrackCoordDto>::class.java
        ) ?: emptyArray()
        return arr.map { TrackPoint(it.lat ?: 0.0, it.lon ?: 0.0, it.timestampMs ?: 0L, it.altitudeM, it.breakBefore) }
    }

    fun refresh(): UserSession {
        synchronized(refreshLock) {
            val current = session
            if (current == null || current.refreshToken.isBlank()) {
                throw ApiException(401, "NO_REFRESH_TOKEN", "Нет токена обновления сессии")
            }
            val dto = sendJson(
                "POST",
                "/auth/refresh",
                RefreshRequestDto(current.refreshToken),
                authenticated = false,
                AuthResponseDto::class.java
            ) ?: throw ApiException(401, "REFRESH_FAILED", "Пустой ответ при обновлении сессии")
            val updated = dto.toModel()
            setSession(updated)
            return updated
        }
    }

    fun logout() {
        val current = session
        try {
            if (current != null && current.refreshToken.isNotBlank()) {
                executeBytes("POST", "/auth/logout", LogoutRequestDto(current.refreshToken), authenticated = false)
            }
        } finally {
            clearSession()
        }
    }

    fun logoutAll() {
        try {
            executeBytes("POST", "/auth/logout-all", null, authenticated = true)
        } finally {
            clearSession()
        }
    }

    // --- Profile & Users ---

    fun getMyProfile(): UserProfile {
        val dto = sendJson("GET", "/users/me", null, authenticated = true, UserProfileResponseDto::class.java)
            ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при загрузке профиля")
        return dto.toModel()
    }

    fun updateMyProfile(
        displayName: String,
        bio: String,
        avatarColor: String,
        favoriteActivity: String,
        weightKg: Double = 70.0
    ): UserProfile {
        val safeWeight = weightKg.coerceIn(25.0, 250.0)
        val dto = sendJson(
            "PUT",
            "/users/me",
            UpdateProfileRequestDto(displayName, bio, avatarColor, favoriteActivity, safeWeight),
            authenticated = true,
            UserProfileResponseDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при обновлении профиля")
        return dto.toModel()
    }

    fun searchUsers(query: String): List<UserSummary> {
        val encoded = encodeQuery(query)
        val type = object : TypeToken<List<UserSummaryDto>>() {}.type
        val list: List<UserSummaryDto> = sendJsonType("GET", "/users/search?q=$encoded", null, authenticated = true, type)
            ?: emptyList()
        return list.map { it.toModel() }
    }

    // --- Friends ---

    fun getFriends(): List<FriendData> {
        val type = object : TypeToken<List<FriendDto>>() {}.type
        val list: List<FriendDto> = sendJsonType("GET", "/friends", null, authenticated = true, type)
            ?: emptyList()
        return list.map { it.toModel() }
    }

    fun getFriendRequests(): FriendRequestsData {
        val dto = sendJson("GET", "/friends/requests", null, authenticated = true, FriendRequestsResponseDto::class.java)
        return FriendRequestsData(
            incoming = dto?.incoming?.map { it.toModel() } ?: emptyList(),
            outgoing = dto?.outgoing?.map { it.toModel() } ?: emptyList()
        )
    }

    fun sendFriendRequest(username: String): FriendRequestData {
        val encoded = encodePathSegment(username)
        val dto = sendJson("POST", "/friends/request/$encoded", null, authenticated = true, FriendRequestDto::class.java)
            ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при отправке заявки в друзья")
        return dto.toModel()
    }

    fun acceptFriendRequest(requestId: Long): FriendData {
        val dto = sendJson(
            "POST",
            "/friends/requests/$requestId/accept",
            null,
            authenticated = true,
            FriendDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при принятии заявки в друзья")
        return dto.toModel()
    }

    fun declineFriendRequest(requestId: Long) {
        executeBytes("POST", "/friends/requests/$requestId/decline", null, authenticated = true)
    }

    fun removeFriend(friendUserId: Long) {
        executeBytes("DELETE", "/friends/$friendUserId", null, authenticated = true)
    }

    // --- Rooms, Public Hub, Invites & Moderation ---

    fun createRoom(
        title: String,
        goal: String?,
        isPublic: Boolean,
        broadcastIntervalSec: Int = 2,
        roomMode: RoomMode = RoomMode.NORMAL,
        activityType: ActivityType = ActivityType.RUNNING,
        goalType: GoalType = GoalType.NONE,
        goalValue: Double? = null,
        goalLat: Double? = null,
        goalLon: Double? = null
    ): RoomData {
        val validInterval = validateBroadcastInterval(broadcastIntervalSec)
        val ownerId = session?.userId
        val dto = sendJson(
            "POST",
            "/rooms",
            CreateRoomRequestDto(
                title = title,
                ownerId = ownerId,
                goal = goal?.takeIf { it.isNotBlank() },
                isPublic = isPublic,
                broadcastIntervalSec = validInterval,
                roomMode = roomMode.name,
                activityType = activityType.name,
                goalType = goalType.name,
                goalValue = goalValue,
                goalLat = goalLat,
                goalLon = goalLon
            ),
            authenticated = true,
            RoomResponseDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при создании комнаты")
        return dto.toModel()
    }

    fun getPublicRoomCodes(page: Int, size: Int, query: String): PublicRoomsPage {
        val encodedQ = encodeQuery(query)
        val dto = sendJson(
            "GET",
            "/rooms/public?page=$page&size=$size&q=$encodedQ",
            null,
            authenticated = true,
            PublicRoomsPageResponseDto::class.java
        )
        return PublicRoomsPage(
            inviteCodes = dto?.inviteCodes ?: emptyList(),
            page = dto?.page ?: page,
            size = dto?.size ?: size,
            totalElements = dto?.totalElements ?: 0L,
            totalPages = dto?.totalPages ?: 1,
            hasNext = dto?.hasNext ?: false
        )
    }

    fun getMyActiveRoom(): RoomData? {
        val dto = sendJson("GET", "/rooms/my", null, authenticated = true, RoomResponseDto::class.java)
        return dto?.toModel()
    }

    fun getRoomById(roomId: Long): RoomData {
        val dto = sendJson("GET", "/rooms/$roomId", null, authenticated = true, RoomResponseDto::class.java)
            ?: throw ApiException(404, "ROOM_NOT_FOUND", "Комната #$roomId не найдена")
        return dto.toModel()
    }

    fun getRoomByCode(inviteCode: String): RoomData {
        val encoded = encodePathSegment(inviteCode.trim())
        val dto = sendJson("GET", "/rooms/join/$encoded", null, authenticated = true, RoomResponseDto::class.java)
            ?: throw ApiException(404, "ROOM_NOT_FOUND", "Комната по коду $inviteCode не найдена")
        return dto.toModel()
    }

    fun joinRoom(inviteCode: String): RoomData {
        val encoded = encodePathSegment(inviteCode.trim())
        val dto = sendJson("POST", "/rooms/join/$encoded", null, authenticated = true, RoomResponseDto::class.java)
            ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при входе в комнату")
        return dto.toModel()
    }

    fun leaveRoom(roomId: Long): RoomData {
        val dto = sendJson("POST", "/rooms/$roomId/leave", null, authenticated = true, RoomResponseDto::class.java)
            ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при выходе из комнаты")
        return dto.toModel()
    }

    fun startWorkout(roomId: Long): RoomData {
        val dto = sendJson("POST", "/rooms/$roomId/start", null, authenticated = true, RoomResponseDto::class.java)
            ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при старте тренировки")
        return dto.toModel()
    }

    fun finishWorkout(roomId: Long): RoomData {
        val dto = sendJson("POST", "/rooms/$roomId/finish", null, authenticated = true, RoomResponseDto::class.java)
            ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при завершении тренировки")
        return dto.toModel()
    }

    fun updateGoal(
        roomId: Long,
        goal: String,
        goalType: GoalType = GoalType.NONE,
        goalValue: Double? = null,
        goalLat: Double? = null,
        goalLon: Double? = null
    ): RoomData {
        val dto = sendJson(
            "PUT",
            "/rooms/$roomId/goal",
            UpdateGoalRequestDto(
                goal = goal,
                goalType = goalType.name,
                goalValue = goalValue,
                goalLat = goalLat,
                goalLon = goalLon
            ),
            authenticated = true,
            RoomResponseDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при обновлении цели")
        return dto.toModel()
    }

    fun updateBroadcastInterval(roomId: Long, broadcastIntervalSec: Int): RoomData {
        val validInterval = validateBroadcastInterval(broadcastIntervalSec)
        val dto = sendJson(
            "PUT",
            "/rooms/$roomId/broadcast-interval",
            UpdateBroadcastIntervalRequestDto(validInterval),
            authenticated = true,
            RoomResponseDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при обновлении интервала рассылки")
        return dto.toModel()
    }

    fun kickUser(roomId: Long, targetUserId: Long): RoomData {
        val dto = sendJson(
            "POST",
            "/rooms/$roomId/kick/$targetUserId",
            null,
            authenticated = true,
            RoomResponseDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при исключении участника")
        return dto.toModel()
    }

    fun banUser(roomId: Long, targetUserId: Long): RoomData {
        val dto = sendJson(
            "POST",
            "/rooms/$roomId/ban/$targetUserId",
            null,
            authenticated = true,
            RoomResponseDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при блокировке участника")
        return dto.toModel()
    }

    fun unbanUser(roomId: Long, targetUserId: Long): RoomData {
        val dto = sendJson(
            "DELETE",
            "/rooms/$roomId/ban/$targetUserId",
            null,
            authenticated = true,
            RoomResponseDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при разблокировке участника")
        return dto.toModel()
    }

    fun transferOwner(roomId: Long, newOwnerId: Long): RoomData {
        val dto = sendJson(
            "POST",
            "/rooms/$roomId/transfer-owner/$newOwnerId",
            null,
            authenticated = true,
            RoomResponseDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при передаче прав владельца")
        return dto.toModel()
    }

    fun setEntryClosed(roomId: Long, entryClosed: Boolean): RoomData {
        val dto = sendJson(
            "PUT",
            "/rooms/$roomId/entry",
            UpdateEntryRequestDto(entryClosed),
            authenticated = true,
            RoomResponseDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при изменении доступа к комнате")
        return dto.toModel()
    }

    fun sendRoomInvite(roomId: Long, friendUserId: Long): RoomInviteData {
        val dto = sendJson(
            "POST",
            "/rooms/$roomId/invites/$friendUserId",
            null,
            authenticated = true,
            RoomInviteResponseDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при отправке приглашения")
        return dto.toModel()
    }

    fun getIncomingRoomInvites(): List<RoomInviteData> {
        val type = object : TypeToken<List<RoomInviteResponseDto>>() {}.type
        val list: List<RoomInviteResponseDto> = sendJsonType(
            "GET",
            "/rooms/invites/incoming",
            null,
            authenticated = true,
            type
        ) ?: emptyList()
        return list.map { it.toModel() }
    }

    fun acceptRoomInvite(inviteId: Long): RoomData {
        val dto = sendJson(
            "POST",
            "/rooms/invites/$inviteId/accept",
            null,
            authenticated = true,
            RoomResponseDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при принятии приглашения")
        return dto.toModel()
    }

    fun declineRoomInvite(inviteId: Long) {
        executeBytes("POST", "/rooms/invites/$inviteId/decline", null, authenticated = true)
    }

    // --- Chat ---

    fun getChatMessages(roomId: Long, afterId: Long? = null): List<ChatMessageData> {
        val suffix = if (afterId != null && afterId > 0) "?afterId=$afterId" else ""
        val type = object : TypeToken<List<ChatMessageResponseDto>>() {}.type
        val list: List<ChatMessageResponseDto> = sendJsonType(
            "GET",
            "/rooms/$roomId/messages$suffix",
            null,
            authenticated = true,
            type
        ) ?: emptyList()
        return list.map { it.toModel() }
    }

    fun sendChatMessage(roomId: Long, content: String, clientMessageId: String? = null): ChatMessageData {
        val dto = sendJson(
            "POST",
            "/rooms/$roomId/messages",
            SendMessageRequestDto(content, clientMessageId),
            authenticated = true,
            ChatMessageResponseDto::class.java
        ) ?: throw ApiException(500, "EMPTY_RESPONSE", "Пустой ответ при отправке сообщения")
        return dto.toModel()
    }

    // --- Telemetry Protobuf Snapshot & Personal Lifecycle ---

    fun getTelemetrySnapshotProto(roomId: Long): RoomSnapshotProto {
        val bytes = executeBytes(
            method = "GET",
            path = "/rooms/$roomId/telemetry/snapshot",
            body = null,
            authenticated = true,
            acceptHeader = PROTOBUF_MIME
        )
        return try {
            RoomSnapshotProto.parseFrom(bytes)
        } catch (e: Exception) {
            throw ApiException(200, "PROTO_PARSE_ERROR", "Не удалось разобрать снимок телеметрии", e)
        }
    }

    fun pausePersonal(roomId: Long) {
        executeBytes(
            method = "POST",
            path = "/rooms/$roomId/telemetry/pause",
            body = null,
            authenticated = true
        )
    }

    fun resumePersonal(roomId: Long) {
        executeBytes(
            method = "POST",
            path = "/rooms/$roomId/telemetry/resume",
            body = null,
            authenticated = true
        )
    }

    fun finishPersonal(roomId: Long) {
        executeBytes(
            method = "POST",
            path = "/rooms/$roomId/telemetry/finish-personal",
            body = null,
            authenticated = true
        )
    }

    fun ingestTelemetryBatchProto(
        roomId: Long,
        schemaVersion: Int,
        points: List<TelemetryPointProto>,
        uploadId: String = ""
    ): TelemetryAckProto {
        val batch = TelemetryBatchProto.newBuilder()
            .setSchemaVersion(schemaVersion.coerceIn(1, 2))
            .setUploadId(uploadId)
            .addAllPoints(points)
            .build()
        val rawBody = batch.toByteArray().toRequestBody(PROTOBUF_MEDIA_TYPE)
        val bytes = executeRawBytes(
            method = "POST",
            path = "/rooms/$roomId/telemetry",
            requestBody = rawBody,
            authenticated = true,
            acceptHeader = PROTOBUF_MIME
        )
        return try {
            TelemetryAckProto.parseFrom(bytes)
        } catch (e: Exception) {
            throw ApiException(200, "PROTO_PARSE_ERROR", "Не удалось разобрать подтверждение телеметрии", e)
        }
    }

    // --- HTTP Core ---

    private fun <T> sendJson(
        method: String,
        path: String,
        body: Any?,
        authenticated: Boolean,
        responseClass: Class<T>
    ): T? {
        val bytes = executeBytes(method, path, body, authenticated, JSON_MIME)
        if (bytes.isEmpty()) return null
        val raw = bytes.toString(StandardCharsets.UTF_8)
        if (raw.isBlank()) return null
        return try {
            gson.fromJson(raw, responseClass)
        } catch (e: Exception) {
            throw ApiException(200, "DESERIALIZATION_ERROR", "Не удалось разобрать JSON-ответ сервера", e)
        }
    }

    private fun <T> sendJsonType(
        method: String,
        path: String,
        body: Any?,
        authenticated: Boolean,
        responseType: Type
    ): T? {
        val bytes = executeBytes(method, path, body, authenticated, JSON_MIME)
        if (bytes.isEmpty()) return null
        val raw = bytes.toString(StandardCharsets.UTF_8)
        if (raw.isBlank()) return null
        return try {
            gson.fromJson(raw, responseType)
        } catch (e: Exception) {
            throw ApiException(200, "DESERIALIZATION_ERROR", "Не удалось разобрать список JSON от сервера", e)
        }
    }

    private fun executeBytes(
        method: String,
        path: String,
        body: Any?,
        authenticated: Boolean,
        acceptHeader: String = JSON_MIME,
        allowRefreshRetry: Boolean = true
    ): ByteArray {
        val requestBody: RequestBody? = when {
            body != null -> gson.toJson(body).toRequestBody(JSON_MEDIA_TYPE)
            method == "POST" || method == "PUT" || method == "PATCH" -> EMPTY_BODY
            else -> null
        }
        return executeRawBytes(method, path, requestBody, authenticated, acceptHeader, allowRefreshRetry)
    }

    private fun executeRawBytes(
        method: String,
        path: String,
        requestBody: RequestBody?,
        authenticated: Boolean,
        acceptHeader: String = JSON_MIME,
        allowRefreshRetry: Boolean = true
    ): ByteArray {
        val url = baseUrl + path
        val usedAccessToken = session?.accessToken

        val requestBuilder = Request.Builder()
            .url(url)
            .header("Accept", acceptHeader)

        if (authenticated) {
            val currentSession = session
            if (currentSession != null && currentSession.accessToken.isNotBlank()) {
                val tokenType = currentSession.tokenType.ifBlank { "Bearer" }
                requestBuilder.header("Authorization", "$tokenType ${currentSession.accessToken}")
            }
        }

        requestBuilder.method(method, requestBody)

        val response = try {
            httpClient.newCall(requestBuilder.build()).execute()
        } catch (e: IOException) {
            throw ApiException(0, "NETWORK_ERROR", "Ошибка сети: ${e.message ?: "сервер недоступен"}", e)
        }

        response.use { resp ->
            val status = resp.code
            val responseBytes = resp.body?.bytes() ?: ByteArray(0)

            if (status == 401 && authenticated && allowRefreshRetry) {
                val refreshed = tryRefreshIfNeeded(usedAccessToken)
                if (refreshed) {
                    return executeRawBytes(method, path, requestBody, authenticated = true, acceptHeader = acceptHeader, allowRefreshRetry = false)
                }
            }

            if (status in 200..299) {
                return responseBytes
            }

            throw parseError(status, responseBytes.toString(StandardCharsets.UTF_8))
        }
    }

    private fun tryRefreshIfNeeded(failedAccessToken: String?): Boolean {
        synchronized(refreshLock) {
            val current = session ?: return false
            if (current.refreshToken.isBlank()) return false
            if (failedAccessToken != null && current.accessToken != failedAccessToken) {
                return true
            }
            return try {
                refresh()
                true
            } catch (e: ApiException) {
                if (e.statusCode !in listOf(400, 401, 403)) throw e
                false
            }
        }
    }

    private fun parseError(status: Int, body: String): ApiException {
        if (body.isNotBlank()) {
            try {
                val err = gson.fromJson(body, ErrorResponseDto::class.java)
                if (err != null && !err.message.isNullOrBlank()) {
                    return ApiException(
                        statusCode = status,
                        errorCode = err.errorCode ?: "HTTP_$status",
                        message = err.message
                    )
                }
            } catch (_: Exception) {
            }
        }
        return ApiException(status, "HTTP_$status", "HTTP запрос завершился с кодом $status")
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://syncmate.technocat.cc/api/v1"
        val ALLOWED_BROADCAST_INTERVALS: Set<Int> = setOf(1, 2, 5, 10)
        private const val JSON_MIME = "application/json"
        private const val PROTOBUF_MIME = "application/x-protobuf"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val PROTOBUF_MEDIA_TYPE = PROTOBUF_MIME.toMediaType()
        private val EMPTY_BODY = ByteArray(0).toRequestBody(null)

        fun validateBroadcastInterval(intervalSec: Int): Int {
            require(intervalSec in ALLOWED_BROADCAST_INTERVALS) {
                "Допустимые интервалы рассылки: 1, 2, 5 или 10 секунд (получено: $intervalSec)"
            }
            return intervalSec
        }

        fun normalizeBroadcastInterval(intervalSec: Int): Int {
            if (intervalSec in ALLOWED_BROADCAST_INTERVALS) return intervalSec
            return ALLOWED_BROADCAST_INTERVALS.minByOrNull { kotlin.math.abs(it - intervalSec) } ?: 2
        }

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()

        fun normalizeBaseUrl(rawUrl: String): String {
            var cleaned = rawUrl.trim()
            if (cleaned.isEmpty()) {
                return DEFAULT_BASE_URL
            }
            if (!cleaned.startsWith("http://", ignoreCase = true) &&
                !cleaned.startsWith("https://", ignoreCase = true)
            ) {
                cleaned = "http://$cleaned"
            }
            cleaned = cleaned.trimEnd('/')
            cleaned = if (cleaned.endsWith("/api/v1", ignoreCase = true)) {
                cleaned.dropLast("/api/v1".length) + "/api/v1"
            } else {
                "$cleaned/api/v1"
            }
            return cleaned
        }

        fun buildWsRoomUrl(baseUrl: String, roomId: Long): String {
            var normalized = normalizeBaseUrl(baseUrl)
            normalized = when {
                normalized.startsWith("https://", ignoreCase = true) ->
                    "wss://" + normalized.substring("https://".length)
                normalized.startsWith("http://", ignoreCase = true) ->
                    "ws://" + normalized.substring("http://".length)
                else -> "ws://$normalized"
            }
            if (normalized.endsWith("/api/v1", ignoreCase = true)) {
                normalized = normalized.dropLast("/api/v1".length)
            }
            normalized = normalized.trimEnd('/')
            return "$normalized/ws/rooms/$roomId"
        }

        private fun encodeQuery(value: String): String =
            URLEncoder.encode(value, StandardCharsets.UTF_8.name())

        private fun encodePathSegment(value: String): String =
            URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
    }

    // --- Internal JSON DTOs ---

    private data class RegisterRequestDto(val username: String, val password: String)
    private data class LoginRequestDto(val username: String, val password: String)
    private data class RefreshRequestDto(val refreshToken: String)
    private data class LogoutRequestDto(val refreshToken: String)

    private data class AuthResponseDto(
        val accessToken: String?,
        val refreshToken: String?,
        val tokenType: String?,
        val expiresIn: Long?,
        val userId: Long?,
        val username: String?
    ) {
        fun toModel() = UserSession(
            accessToken = accessToken ?: "",
            refreshToken = refreshToken ?: "",
            tokenType = tokenType ?: "Bearer",
            expiresIn = expiresIn ?: 900L,
            userId = userId ?: 0L,
            username = username ?: ""
        )
    }

    private data class PingResponseDto(val status: String?, val message: String?, val timestamp: String?)

    private data class AuthPingResponseDto(
        val status: String?,
        val message: String?,
        val userId: Long?,
        val username: String?,
        val timestamp: String?
    )

    private data class UserProfileResponseDto(
        val id: Long?,
        val username: String?,
        val displayName: String?,
        val bio: String?,
        val avatarColor: String?,
        val favoriteActivity: String?,
        val weightKg: Double? = null,
        val createdAt: String?
    ) {
        fun toModel() = UserProfile(
            id = id ?: 0L,
            username = username ?: "",
            displayName = displayName,
            bio = bio,
            avatarColor = avatarColor?.takeIf { it.isNotBlank() } ?: "#22C55E",
            favoriteActivity = favoriteActivity?.takeIf { it.isNotBlank() } ?: "Бег",
            weightKg = weightKg?.takeIf { it.isFinite() && it > 0.0 } ?: 70.0,
            createdAt = createdAt
        )
    }

    private data class UpdateProfileRequestDto(
        val displayName: String,
        val bio: String,
        val avatarColor: String,
        val favoriteActivity: String,
        val weightKg: Double = 70.0
    )

    private data class UserSummaryDto(
        val id: Long?,
        val username: String?,
        val displayName: String?,
        val avatarColor: String?
    ) {
        fun toModel() = UserSummary(
            id = id ?: 0L,
            username = username ?: "",
            displayName = displayName,
            avatarColor = avatarColor?.takeIf { it.isNotBlank() } ?: "#22C55E"
        )
    }

    private data class FriendDto(
        val userId: Long?,
        val username: String?,
        val displayName: String?,
        val avatarColor: String?,
        val friendsSince: String?
    ) {
        fun toModel() = FriendData(
            userId = userId ?: 0L,
            username = username ?: "",
            displayName = displayName,
            avatarColor = avatarColor?.takeIf { it.isNotBlank() } ?: "#22C55E",
            friendsSince = friendsSince
        )
    }

    private data class FriendRequestDto(
        val requestId: Long?,
        val userId: Long?,
        val username: String?,
        val displayName: String?,
        val avatarColor: String?,
        val status: String?,
        val createdAt: String?
    ) {
        fun toModel() = FriendRequestData(
            requestId = requestId ?: 0L,
            userId = userId ?: 0L,
            username = username ?: "",
            displayName = displayName,
            avatarColor = avatarColor?.takeIf { it.isNotBlank() } ?: "#22C55E",
            status = status ?: "PENDING",
            createdAt = createdAt
        )
    }

    private data class FriendRequestsResponseDto(
        val incoming: List<FriendRequestDto>?,
        val outgoing: List<FriendRequestDto>?
    )

    private data class CreateRoomRequestDto(
        val title: String,
        val ownerId: Long?,
        val goal: String?,
        val isPublic: Boolean,
        val broadcastIntervalSec: Int,
        val roomMode: String = RoomMode.NORMAL.name,
        val activityType: String = ActivityType.RUNNING.name,
        val goalType: String = GoalType.NONE.name,
        val goalValue: Double? = null,
        val goalLat: Double? = null,
        val goalLon: Double? = null
    )

    private data class UpdateGoalRequestDto(
        val goal: String,
        val goalType: String? = null,
        val goalValue: Double? = null,
        val goalLat: Double? = null,
        val goalLon: Double? = null
    )
    private data class UpdateEntryRequestDto(val entryClosed: Boolean)
    private data class UpdateBroadcastIntervalRequestDto(val broadcastIntervalSec: Int)

    private data class RoomMemberDto(
        val id: Long?,
        val username: String?,
        val displayName: String?,
        val avatarColor: String?
    ) {
        fun toModel() = RoomMember(
            id = id ?: 0L,
            username = username ?: "",
            displayName = displayName,
            avatarColor = avatarColor?.takeIf { it.isNotBlank() } ?: "#22C55E"
        )
    }

    private data class RoomResponseDto(
        val id: Long?,
        val title: String?,
        val inviteCode: String?,
        val status: String?,
        val goal: String?,
        val roomMode: String? = null,
        val activityType: String? = null,
        val goalType: String? = null,
        val goalValue: Double? = null,
        val goalLat: Double? = null,
        val goalLon: Double? = null,
        val isPublic: Boolean?,
        val entryClosed: Boolean?,
        val broadcastIntervalSec: Int?,
        val startedAt: String?,
        val finishedAt: String?,
        val ownerId: Long?,
        val ownerUsername: String?,
        val participantUsernames: List<String>?,
        val participants: List<RoomMemberDto>?,
        val bannedUsers: List<RoomMemberDto>?,
        val recentlyLeftUsers: List<RoomMemberDto>?
    ) {
        fun toModel() = RoomData(
            id = id ?: 0L,
            title = title ?: "",
            inviteCode = inviteCode ?: "",
            status = parseRoomStatus(status),
            goal = goal,
            roomMode = parseRoomMode(roomMode),
            activityType = ActivityType.fromRaw(activityType),
            goalType = parseGoalType(goalType),
            goalValue = goalValue,
            goalLat = goalLat,
            goalLon = goalLon,
            isPublic = isPublic ?: false,
            entryClosed = entryClosed ?: false,
            broadcastIntervalSec = broadcastIntervalSec?.takeIf { it in ALLOWED_BROADCAST_INTERVALS }
                ?: normalizeBroadcastInterval(broadcastIntervalSec ?: 2),
            startedAt = startedAt,
            finishedAt = finishedAt,
            ownerId = ownerId ?: 0L,
            ownerUsername = ownerUsername ?: "",
            participantUsernames = participantUsernames ?: emptyList(),
            participants = participants?.map { it.toModel() } ?: emptyList(),
            bannedUsers = bannedUsers?.map { it.toModel() } ?: emptyList(),
            recentlyLeftUsers = recentlyLeftUsers?.map { it.toModel() } ?: emptyList()
        )

        private fun parseRoomStatus(raw: String?): RoomStatus =
            runCatching { RoomStatus.valueOf(raw ?: "WAITING") }.getOrDefault(RoomStatus.WAITING)

        private fun parseRoomMode(raw: String?): RoomMode =
            runCatching { RoomMode.valueOf(raw ?: "NORMAL") }.getOrDefault(RoomMode.NORMAL)

        private fun parseGoalType(raw: String?): GoalType =
            runCatching { GoalType.valueOf(raw ?: "NONE") }.getOrDefault(GoalType.NONE)
    }

    private data class PublicRoomsPageResponseDto(
        val inviteCodes: List<String>?,
        val page: Int?,
        val size: Int?,
        val totalElements: Long?,
        val totalPages: Int?,
        val hasNext: Boolean?
    )

    private data class RoomInviteResponseDto(
        val id: Long?,
        val roomId: Long?,
        val roomTitle: String?,
        val inviteCode: String?,
        val isPublic: Boolean?,
        val senderId: Long?,
        val senderUsername: String?,
        val senderDisplayName: String?,
        val status: String?,
        val createdAt: String?
    ) {
        fun toModel() = RoomInviteData(
            id = id ?: 0L,
            roomId = roomId ?: 0L,
            roomTitle = roomTitle ?: "",
            inviteCode = inviteCode ?: "",
            isPublic = isPublic ?: false,
            senderId = senderId ?: 0L,
            senderUsername = senderUsername ?: "",
            senderDisplayName = senderDisplayName,
            status = status ?: "PENDING",
            createdAt = createdAt
        )
    }

    private data class SendMessageRequestDto(
        val content: String,
        val clientMessageId: String? = null
    )

    private data class ChatMessageResponseDto(
        val id: Long?,
        val roomId: Long?,
        val senderId: Long?,
        val senderUsername: String?,
        val senderDisplayName: String?,
        val senderAvatarColor: String?,
        val content: String?,
        val clientMessageId: String?,
        val createdAt: String?
    ) {
        fun toModel() = ChatMessageData(
            id = id ?: 0L,
            roomId = roomId ?: 0L,
            senderId = senderId ?: 0L,
            senderUsername = senderUsername ?: "",
            senderDisplayName = senderDisplayName,
            senderAvatarColor = senderAvatarColor?.takeIf { it.isNotBlank() } ?: "#22C55E",
            content = content ?: "",
            clientMessageId = clientMessageId?.takeIf { it.isNotBlank() },
            createdAt = createdAt
        )
    }

    private data class ErrorResponseDto(
        val errorCode: String?,
        val message: String?,
        val timestamp: String?
    )

    private data class GoogleConfigResponseDto(val enabled: Boolean?, val clientId: String?, val hasWebCodeFlow: Boolean?)
    private data class GoogleAuthUrlResponseDto(val authUrl: String?, val state: String?)
    private data class GoogleCodeLoginRequestDto(val code: String, val redirectUri: String, val state: String)
    private data class TrackCoordDto(val lat: Double?, val lon: Double?, val timestampMs: Long?, val altitudeM: Float?, val breakBefore: Boolean)

    private data class HistoryTotalsDto(
        val totalWorkouts: Long?,
        val totalDistanceMeters: Double?,
        val totalDurationSec: Long?,
        val totalCaloriesBurned: Double?
    ) {
        fun toModel() = HistoryTotals(
            totalWorkouts = totalWorkouts ?: 0L,
            totalDistanceMeters = totalDistanceMeters ?: 0.0,
            totalDurationSec = totalDurationSec ?: 0L,
            totalCaloriesBurned = totalCaloriesBurned ?: 0.0
        )
    }

    private data class WorkoutHistorySummaryDto(
        val roomId: Long?,
        val title: String?,
        val inviteCode: String?,
        val roomStatus: String?,
        val roomMode: String?,
        val activityType: String? = null,
        val goalType: String?,
        val goalValue: Double?,
        val startedAt: String?,
        val finishedAt: String?,
        val recordedAt: String?,
        val totalDistanceMeters: Double?,
        val activeDurationSec: Long?,
        val avgSpeedMps: Double?,
        val elevationGainMeters: Double?,
        val elevationLossMeters: Double?,
        val caloriesBurned: Double?,
        val totalSteps: Int?,
        val cadenceSpm: Int?,
        val lastHeartRate: Int?,
        val personalFinished: Boolean?,
        val finishReason: String?,
        val weatherTempC: Float?,
        val weatherSummary: String?,
        val suspiciousActivity: Boolean?,
        val participantCount: Int?,
        val myRank: Int?
    ) {
        fun toModel() = WorkoutHistorySummary(
            roomId = roomId ?: 0L,
            title = title ?: "",
            inviteCode = inviteCode ?: "",
            roomStatus = roomStatus ?: "FINISHED",
            roomMode = runCatching { RoomMode.valueOf(roomMode ?: "NORMAL") }.getOrDefault(RoomMode.NORMAL),
            activityType = ActivityType.fromRaw(activityType),
            goalType = runCatching { GoalType.valueOf(goalType ?: "NONE") }.getOrDefault(GoalType.NONE),
            goalValue = goalValue,
            startedAt = startedAt,
            finishedAt = finishedAt,
            recordedAt = recordedAt,
            totalDistanceMeters = totalDistanceMeters ?: 0.0,
            activeDurationSec = activeDurationSec ?: 0L,
            avgSpeedMps = avgSpeedMps ?: 0.0,
            elevationGainMeters = elevationGainMeters ?: 0.0,
            elevationLossMeters = elevationLossMeters ?: 0.0,
            caloriesBurned = caloriesBurned ?: 0.0,
            totalSteps = totalSteps ?: 0,
            cadenceSpm = cadenceSpm ?: 0,
            lastHeartRate = lastHeartRate,
            personalFinished = personalFinished ?: false,
            finishReason = finishReason ?: "",
            weatherTempC = weatherTempC,
            weatherSummary = weatherSummary ?: "",
            suspiciousActivity = suspiciousActivity ?: false,
            participantCount = participantCount ?: 1,
            myRank = myRank ?: 1
        )
    }

    private data class HistoryPageResponseDto(
        val content: List<WorkoutHistorySummaryDto>?,
        val page: Int?,
        val size: Int?,
        val totalElements: Long?,
        val totalPages: Int?,
        val hasNext: Boolean?,
        val totals: HistoryTotalsDto?
    ) {
        fun toModel() = HistoryPage(
            content = content?.map { it.toModel() } ?: emptyList(),
            page = page ?: 0,
            size = size ?: 12,
            totalElements = totalElements ?: 0L,
            totalPages = totalPages ?: 1,
            hasNext = hasNext ?: false,
            totals = totals?.toModel() ?: HistoryTotals()
        )
    }

    private data class WorkoutHistoryParticipantDto(
        val userId: Long?,
        val username: String?,
        val displayName: String?,
        val avatarColor: String?,
        val rank: Int?,
        val totalDistanceMeters: Double?,
        val activeDurationSec: Long?,
        val avgSpeedMps: Double?,
        val elevationGainMeters: Double?,
        val caloriesBurned: Double?,
        val totalSteps: Int?,
        val lastHeartRate: Int?,
        val personalFinished: Boolean?,
        val finishReason: String?,
        val suspiciousActivity: Boolean?
    ) {
        fun toModel() = WorkoutHistoryParticipant(
            userId = userId ?: 0L,
            username = username ?: "",
            displayName = displayName,
            avatarColor = avatarColor?.takeIf { it.isNotBlank() } ?: "#22C55E",
            rank = rank ?: 1,
            totalDistanceMeters = totalDistanceMeters ?: 0.0,
            activeDurationSec = activeDurationSec ?: 0L,
            avgSpeedMps = avgSpeedMps ?: 0.0,
            elevationGainMeters = elevationGainMeters ?: 0.0,
            caloriesBurned = caloriesBurned ?: 0.0,
            totalSteps = totalSteps ?: 0,
            lastHeartRate = lastHeartRate,
            personalFinished = personalFinished ?: false,
            finishReason = finishReason ?: "",
            suspiciousActivity = suspiciousActivity ?: false
        )
    }

    private data class WorkoutHistoryDetailDto(
        val summary: WorkoutHistorySummaryDto?,
        val participants: List<WorkoutHistoryParticipantDto>?,
        val myTrack: List<TrackCoordDto>?
    ) {
        fun toModel() = WorkoutHistoryDetail(
            summary = summary?.toModel() ?: WorkoutHistorySummary(0L, "", "", "FINISHED"),
            participants = participants?.map { it.toModel() } ?: emptyList(),
            myTrack = myTrack?.map { TrackPoint(it.lat ?: 0.0, it.lon ?: 0.0, it.timestampMs ?: 0L, it.altitudeM, it.breakBefore) } ?: emptyList()
        )
    }
}
