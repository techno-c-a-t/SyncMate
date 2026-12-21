package com.syncmate.mobile.viewmodel

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.syncmate.mobile.geo.LocationTracker
import com.syncmate.mobile.geo.StepCounterTracker
import com.syncmate.mobile.model.ChatMessageData
import com.syncmate.mobile.model.ActivityType
import com.syncmate.mobile.model.FailedChatMessage
import com.syncmate.mobile.model.FriendRequestsData
import com.syncmate.mobile.model.GeoMode
import com.syncmate.mobile.model.GoalType
import com.syncmate.mobile.model.HistoryTotals
import com.syncmate.mobile.model.MobileSection
import com.syncmate.mobile.model.PingStatus
import com.syncmate.mobile.model.RoomData
import com.syncmate.mobile.model.RoomMode
import com.syncmate.mobile.model.RoomStatus
import com.syncmate.mobile.model.RoomTelemetrySnapshot
import com.syncmate.mobile.model.ToastMessage
import com.syncmate.mobile.model.UserSession
import com.syncmate.mobile.network.ApiException
import com.syncmate.mobile.network.SyncMateApi
import com.syncmate.mobile.network.TelemetryWsClient
import com.syncmate.mobile.network.TelemetryWsListener
import com.syncmate.mobile.network.toModel
import com.syncmate.mobile.service.WorkoutDaemonBridge
import com.syncmate.mobile.service.WorkoutTrackingService
import com.syncmate.mobile.ui.components.formatStructuredGoal
import com.syncmate.telemetry.proto.TelemetryAckProto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext

class SyncMateViewModel(application: Application) : AndroidViewModel(application), SyncMateActions {

    private val appContext = application.applicationContext

    private val _uiState = MutableStateFlow(SyncMateUiState())
    val uiState: StateFlow<SyncMateUiState> = _uiState.asStateFlow()

    private val api: SyncMateApi = run {
        WorkoutDaemonBridge.attachContext(appContext)
        val savedUrl = WorkoutDaemonBridge.loadPersistedBaseUrl(appContext) ?: WorkoutDaemonBridge.lastBaseUrl
        WorkoutDaemonBridge.getOrCreateSharedApi(savedUrl)
    }

    private val wsClient = TelemetryWsClient()
    private val stepCounterTracker = StepCounterTracker(appContext)
    private val locationTracker = LocationTracker(appContext, viewModelScope, stepCounterTracker)

    private var roomPollJob: Job? = null
    private var previewRoomJob: Job? = null
    private var historyTrackJob: Job? = null
    private var finishPersonalJob: Job? = null
    private val telemetryWarnings = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var roomSessionSeq: Long = 0L

    @Volatile
    private var chatCursorId: Long? = null

    @Volatile
    private var previewRoomSeq: Long = 0L

    @Volatile
    private var historyTrackSeq: Long = 0L

    @Volatile
    private var autoStartedRoomId: Long? = null

    @Volatile
    private var pendingStartRealGps: Boolean = false

    @Volatile
    private var pendingGoogleRedirectUri: String? = null

    private fun isRoomSessionActive(roomId: Long, seq: Long): Boolean {
        val state = _uiState.value
        return !state.leavingRoom && roomSessionSeq == seq && state.currentRoom?.id == roomId
    }

    private val daemonAck: (Long, TelemetryAckProto) -> Unit = { roomId, ack ->
        val seq = roomSessionSeq
        if (isRoomSessionActive(roomId, seq)) {
            if (ack.personalFinished) {
                showToast("Личный финиш", formatFinishReason(ack.finishReason))
                fetchInitialTelemetrySnapshot(roomId, seq)
            } else if (ack.rejectedCount > 0 && telemetryWarnings.add("POINT_REJECTED")) {
                showToast("GPS", "Часть точек пропущена. Запись продолжается.")
            } else if (ack.rejectedCount == 0 && ack.acceptedCount > 0) {
                telemetryWarnings.clear()
            }
        }
    }

    private val daemonOutboxDrainedForFinish: (Long) -> Unit = { roomId ->
        val seq = roomSessionSeq
        if (isRoomSessionActive(roomId, seq) &&
            _uiState.value.finishPendingUpload &&
            finishPersonalJob?.isActive != true
        ) {
            finishPersonalJob = viewModelScope.launch {
                executeFinishPersonal(roomId, seq, manualTrigger = false)
            }
        }
    }

    private val sessionUpdatedCallback: (UserSession?) -> Unit = { updatedSession ->
        _uiState.update { it.copy(session = updatedSession) }
    }

    init {
        val hasLocPerm = locationTracker.hasLocationPermission()
        val hasActPerm = stepCounterTracker.hasActivityPermission()
        val hasNotifPerm = hasNotificationPermission()
        val persistedBeta = WorkoutDaemonBridge.loadPersistedBetaMode(appContext)
        val initialDaemon = WorkoutDaemonBridge.state.value
        val restoredSession = api.getSession()
            ?: WorkoutDaemonBridge.lastActiveSession
            ?: WorkoutDaemonBridge.loadPersistedSession(appContext)

        if (restoredSession != null) {
            WorkoutDaemonBridge.lastActiveSession = restoredSession
            if (api.getSession() == null) {
                api.setSession(restoredSession)
            }
        }

        _uiState.update {
            it.copy(
                serverBaseUrl = api.getBaseUrl(),
                session = restoredSession,
                hasLocationPermission = hasLocPerm,
                hasActivityPermission = hasActPerm,
                hasNotificationPermission = hasNotifPerm,
                betaMode = persistedBeta,
                daemonRunning = initialDaemon.running,
                trackingActive = initialDaemon.running && !initialDaemon.paused && !initialDaemon.finishPendingUpload,
                finishPendingUpload = initialDaemon.finishPendingUpload,
                autoStartFailed = initialDaemon.sensorInitFailed,
                localStepsCount = initialDaemon.localSteps,
                geoMode = if (initialDaemon.running) initialDaemon.geoMode else GeoMode.REAL_GPS,
                telemetrySchemaVersion = if (initialDaemon.running) initialDaemon.schemaVersion else 2,
                gpsStatusText = if (initialDaemon.running) initialDaemon.gpsStatusText else if (hasLocPerm) "GPS разрешён" else "Нет разрешения на GPS"
            )
        }

        WorkoutDaemonBridge.onSessionChanged = sessionUpdatedCallback
        WorkoutDaemonBridge.onBatchAck = daemonAck
        WorkoutDaemonBridge.onOutboxDrainedForFinish = daemonOutboxDrainedForFinish

        viewModelScope.launch {
            WorkoutDaemonBridge.state.collect { daemon ->
                _uiState.update { state ->
                    val nextGpsText = if (daemon.running || state.daemonRunning || daemon.sensorInitFailed) {
                        daemon.gpsStatusText
                    } else {
                        state.gpsStatusText
                    }
                    state.copy(
                        daemonRunning = daemon.running,
                        trackingActive = daemon.running && !daemon.paused && !daemon.finishPendingUpload,
                        finishPendingUpload = daemon.finishPendingUpload || (state.finishPendingUpload && daemon.running),
                        autoStartFailed = when {
                            daemon.sensorInitFailed -> true
                            daemon.running -> false
                            else -> state.autoStartFailed
                        },
                        localStepsCount = daemon.localSteps,
                        offlineGpsPoints = daemon.offlinePoints,
                        gpsStatusText = nextGpsText
                    )
                }
            }
        }

        if (restoredSession != null) {
            viewModelScope.launch {
                bootstrapAfterAuth()
            }
        } else {
            viewModelScope.launch {
                refreshServerAndGoogleSilent()
            }
        }
    }

    private suspend fun refreshServerAndGoogleSilent() {
        try {
            val status = withContext(Dispatchers.IO) { api.ping() }
            val gCfg = withContext(Dispatchers.IO) { runCatching { api.getGoogleAuthConfig() }.getOrNull() }
            _uiState.update {
                it.copy(
                    pingStatus = status,
                    googleAuthEnabled = gCfg?.enabled == true && gCfg.hasWebCodeFlow
                )
            }
        } catch (e: Exception) {
            val msg = formatError(e)
            _uiState.update {
                it.copy(
                    pingStatus = PingStatus(
                        reachable = false,
                        authenticated = false,
                        latencyMs = 0L,
                        message = msg
                    )
                )
            }
        }
    }

    // --- Auth & Server ---

    override fun onUpdateServerUrl(url: String) {
        val normalized = api.setBaseUrl(url)
        WorkoutDaemonBridge.persistBaseUrl(appContext, normalized)
        val currentRoomId = _uiState.value.currentRoom?.id
        _uiState.update { it.copy(serverBaseUrl = normalized, pingStatus = null, wsConnected = false) }
        if (currentRoomId != null && _uiState.value.session != null) {
            val seq = roomSessionSeq
            wsClient.disconnect()
            connectWebSocket(currentRoomId, seq)
            fetchInitialTelemetrySnapshot(currentRoomId, seq)
        }
        if (_uiState.value.session != null) {
            onAuthPing()
        } else {
            onPing()
        }
    }

    override fun onToggleBetaMode(enabled: Boolean) {
        WorkoutDaemonBridge.persistBetaMode(appContext, enabled)
        if (!enabled) {
            val daemon = WorkoutDaemonBridge.state.value
            _uiState.update { state ->
                val nextStatus = if (!daemon.running) {
                    if (state.hasLocationPermission) "GPS разрешён" else "Нет разрешения на GPS"
                } else {
                    state.gpsStatusText
                }
                state.copy(
                    betaMode = false,
                    geoMode = GeoMode.REAL_GPS,
                    telemetrySchemaVersion = 2,
                    gpsStatusText = nextStatus
                )
            }
            if (daemon.running) {
                if (!locationTracker.hasLocationPermission()) {
                    pendingStartRealGps = true
                    stopTrackingInternal()
                } else {
                    WorkoutTrackingService.updateConfig(
                        context = appContext,
                        geoMode = GeoMode.REAL_GPS,
                        schemaVersion = 2
                    )
                }
            }
            showToast("Обычный режим", "Скрыты инструменты бета-тестирования")
        } else {
            _uiState.update { it.copy(betaMode = true) }
            showToast("Бета-режим включён", "Доступны симулятор GPS, v1/v2, датчик пульса и вброс флеша")
        }
    }

    override fun onPing() {
        runAction(showLoading = true) {
            try {
                val status = withContext(Dispatchers.IO) { api.ping() }
                val gCfg = withContext(Dispatchers.IO) { runCatching { api.getGoogleAuthConfig() }.getOrNull() }
                _uiState.update {
                    it.copy(
                        pingStatus = status,
                        googleAuthEnabled = gCfg?.enabled == true && gCfg.hasWebCodeFlow
                    )
                }
            } catch (e: Exception) {
                val msg = formatError(e)
                _uiState.update {
                    it.copy(
                        pingStatus = PingStatus(
                            reachable = false,
                            authenticated = false,
                            latencyMs = 0L,
                            message = msg
                        )
                    )
                }
                showToast("Сервер недоступен", msg, isError = true)
            }
        }
    }

    override fun onAuthPing() {
        runAction(showLoading = true) {
            try {
                val status = withContext(Dispatchers.IO) { api.authPing() }
                _uiState.update { it.copy(pingStatus = status) }
            } catch (e: Exception) {
                val msg = formatError(e)
                _uiState.update {
                    it.copy(
                        pingStatus = PingStatus(
                            reachable = false,
                            authenticated = false,
                            latencyMs = 0L,
                            message = msg
                        )
                    )
                }
                showToast("Ошибка проверки сессии", msg, isError = true)
            }
        }
    }

    override fun onLogin(username: String, password: String) {
        val cleanUser = username.trim()
        if (cleanUser.isEmpty() || password.isEmpty()) {
            showToast("Вход", "Введите имя пользователя и пароль", isError = true)
            return
        }
        runAction(showLoading = true) {
            val session = withContext(Dispatchers.IO) { api.login(cleanUser, password) }
            _uiState.update { it.copy(session = session) }
            showToast("Добро пожаловать", "Вход выполнен как ${session.username}")
            bootstrapAfterAuth()
        }
    }

    override fun onRegister(username: String, password: String) {
        val cleanUser = username.trim()
        if (cleanUser.isEmpty() || password.isEmpty()) {
            showToast("Регистрация", "Введите имя пользователя и пароль", isError = true)
            return
        }
        runAction(showLoading = true) {
            val session = withContext(Dispatchers.IO) { api.register(cleanUser, password) }
            _uiState.update { it.copy(session = session) }
            showToast("Аккаунт создан", "Добро пожаловать, ${session.username}")
            bootstrapAfterAuth()
        }
    }

    override fun onStartGoogleLogin() {
        runAction(showLoading = true) {
            val redirectUri = computeGoogleCallbackUri()
            pendingGoogleRedirectUri = redirectUri
            val (authUrl, _) = withContext(Dispatchers.IO) {
                api.getGoogleAuthUrl(redirectUri, platform = "mobile")
            }
            withContext(Dispatchers.Main) {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(authUrl))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                appContext.startActivity(intent)
            }
        }
    }

    fun handleGoogleOAuthRedirect(uri: Uri) {
        val error = uri.getQueryParameter("error")
        if (!error.isNullOrBlank()) {
            showToast("Вход через Google", "Авторизация отменена ($error)", isError = true)
            return
        }
        val code = uri.getQueryParameter("code")
        val state = uri.getQueryParameter("state")
        if (code.isNullOrBlank() || state.isNullOrBlank()) {
            showToast("Вход через Google", "Отсутствуют параметры авторизации", isError = true)
            return
        }
        val redirectUri = pendingGoogleRedirectUri ?: computeGoogleCallbackUri()
        pendingGoogleRedirectUri = null
        runAction(showLoading = true) {
            val session = withContext(Dispatchers.IO) {
                api.loginWithGoogleCode(code, redirectUri, state)
            }
            _uiState.update { it.copy(session = session) }
            showToast("Вход через Google", "Добро пожаловать, ${session.username}")
            bootstrapAfterAuth()
        }
    }

    private fun computeGoogleCallbackUri(): String {
        val raw = api.getBaseUrl().trimEnd('/')
        val root = if (raw.endsWith("/api/v1")) raw.dropLast("/api/v1".length) else raw
        return "$root/oauth/google/callback"
    }

    override fun onRefreshSession() {
        runAction(showLoading = true) {
            val refreshed = withContext(Dispatchers.IO) { api.refresh() }
            _uiState.update { it.copy(session = refreshed) }
            showToast("Сессия обновлена", "Токен успешно продлён")
        }
    }

    override fun onLogout() {
        runAction(showLoading = true) {
            exitRoomLocal(stopDaemon = true)
            withContext(Dispatchers.IO) {
                runCatching { api.logout() }
            }
            resetSignedOutState()
            showToast("Выход", "Вы вышли из аккаунта")
        }
    }

    override fun onLogoutAll() {
        runAction(showLoading = true) {
            exitRoomLocal(stopDaemon = true)
            withContext(Dispatchers.IO) {
                runCatching { api.logoutAll() }
            }
            resetSignedOutState()
            showToast("Выход со всех устройств", "Все активные сессии завершены")
        }
    }

    // --- Navigation & Toast ---

    override fun onSelectSection(section: MobileSection) {
        _uiState.update { it.copy(activeSection = section) }
        if (_uiState.value.session == null) return
        when (section) {
            MobileSection.FRIENDS -> onRefreshSocial()
            MobileSection.HISTORY -> {
                _uiState.update { it.copy(historyDetail = null) }
                onLoadHistory(0)
            }
            MobileSection.ROOMS -> {
                if (_uiState.value.currentRoom == null) {
                    onLoadPublicRooms(_uiState.value.publicRoomsPage, _uiState.value.publicSearchQuery)
                }
            }
            MobileSection.PROFILE -> {
                viewModelScope.launch {
                    runCatching { withContext(Dispatchers.IO) { api.getMyProfile() } }
                        .onSuccess { profile -> _uiState.update { it.copy(profile = profile) } }
                }
            }
        }
    }

    override fun onDismissToast() {
        _uiState.update { it.copy(toast = null) }
    }

    // --- Rooms Hub ---

    override fun onCreateRoom(
        title: String,
        goal: String,
        isPublic: Boolean,
        broadcastIntervalSec: Int,
        roomMode: RoomMode,
        activityType: ActivityType,
        goalType: GoalType,
        goalValue: Double?
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            showToast("Создание комнаты", "Введите название комнаты", isError = true)
            return
        }
        val validInterval = SyncMateApi.normalizeBroadcastInterval(broadcastIntervalSec)
        runAction(showLoading = true) {
            val room = withContext(Dispatchers.IO) {
                api.createRoom(
                    title = cleanTitle,
                    goal = goal.trim().ifBlank { null },
                    isPublic = isPublic,
                    broadcastIntervalSec = validInterval,
                    roomMode = roomMode,
                    activityType = activityType,
                    goalType = goalType,
                    goalValue = goalValue
                )
            }
            enterRoom(room)
            showToast("Комната создана", "Код приглашения: ${room.inviteCode}")
        }
    }

    override fun onPreviewRoom(inviteCode: String) {
        val code = inviteCode.trim().uppercase()
        if (code.isEmpty()) {
            onClearRoomPreview()
            showToast("Поиск комнаты", "Введите инвайт-код", isError = true)
            return
        }
        previewRoomJob?.cancel()
        val seq = ++previewRoomSeq
        _uiState.update { it.copy(previewRoom = null, previewQueryCode = code, isLoading = true) }
        previewRoomJob = viewModelScope.launch {
            try {
                val room = withContext(Dispatchers.IO) { api.getRoomByCode(code) }
                if (seq != previewRoomSeq) return@launch
                _uiState.update { it.copy(previewRoom = room, previewQueryCode = code) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (seq != previewRoomSeq) return@launch
                _uiState.update { it.copy(previewRoom = null, previewQueryCode = null) }
                showToast("Поиск комнаты", formatError(e), isError = true)
            } finally {
                if (seq == previewRoomSeq) {
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
    }

    override fun onClearRoomPreview() {
        previewRoomJob?.cancel()
        previewRoomJob = null
        previewRoomSeq++
        _uiState.update { it.copy(previewRoom = null, previewQueryCode = null) }
    }

    override fun onJoinRoom(inviteCode: String) {
        val code = inviteCode.trim().uppercase()
        if (code.isEmpty()) {
            showToast("Вход в комнату", "Введите инвайт-код", isError = true)
            return
        }
        onClearRoomPreview()
        runAction(showLoading = true) {
            val room = withContext(Dispatchers.IO) { api.joinRoom(code) }
            enterRoom(room)
            showToast("В комнате", "Вы присоединились к «${room.title}»")
        }
    }

    override fun onLoadPublicRooms(page: Int, query: String) {
        val targetPage = page.coerceAtLeast(0)
        val cleanQuery = query.trim()
        viewModelScope.launch {
            if (_uiState.value.session == null) return@launch
            _uiState.update { it.copy(publicSearchQuery = cleanQuery) }
            try {
                val (pageMeta, resolvedRooms) = withContext(Dispatchers.IO) {
                    val codesPage = api.getPublicRoomCodes(targetPage, PUBLIC_ROOMS_PAGE_SIZE, cleanQuery)
                    val rooms = supervisorScope {
                        codesPage.inviteCodes.map { code ->
                            async { runCatching { api.getRoomByCode(code) }.getOrNull() }
                        }.awaitAll().filterNotNull()
                    }
                    codesPage to rooms
                }
                _uiState.update {
                    it.copy(
                        publicRooms = resolvedRooms,
                        publicRoomsPage = pageMeta.page,
                        publicRoomsTotalPages = pageMeta.totalPages.coerceAtLeast(1),
                        publicRoomsHasNext = pageMeta.hasNext
                    )
                }
            } catch (e: Exception) {
                showToast("Открытые комнаты", formatError(e), isError = true)
            }
        }
    }

    // --- Active Room & Moderation ---

    override fun onRefreshRoom() {
        val roomId = _uiState.value.currentRoom?.id ?: return
        val seq = roomSessionSeq
        runAction(showLoading = false) {
            syncRoomState(roomId, seq, silent = false)
            fetchInitialTelemetrySnapshot(roomId, seq)
        }
    }

    private suspend fun flushBeforeAction(roomId: Long, seq: Long) {
        check(WorkoutDaemonBridge.flushBeforeAction?.invoke(roomId) != false) {
            "Дождитесь отправки точек GPS и повторите действие."
        }
        check(isRoomSessionActive(roomId, seq)) { "Комната изменилась" }
    }

    override fun onLeaveRoom() {
        val roomId = _uiState.value.currentRoom?.id ?: return
        if (_uiState.value.leavingRoom) return
        val startSeq = roomSessionSeq
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            try {
                flushBeforeAction(roomId, startSeq)
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false) }
                showToast("Выход из комнаты", formatError(e), isError = true)
                return@launch
            }

            // Enter explicit "leaving" state: stop GPS immediately, cancel polling and WS, invalidate older responses
            val leavingSeq = ++roomSessionSeq
            roomPollJob?.cancel()
            roomPollJob = null
            wsClient.disconnect()
            stopTrackingInternal()
            _uiState.update { it.copy(leavingRoom = true, wsConnected = false) }

            try {
                withContext(Dispatchers.IO) { api.leaveRoom(roomId) }
                if (roomSessionSeq != leavingSeq) return@launch
                exitRoomLocal(stopDaemon = true)
                showToast("Выход из комнаты", "Вы покинули комнату")
                onLoadPublicRooms(_uiState.value.publicRoomsPage, _uiState.value.publicSearchQuery)
            } catch (e: Exception) {
                if (roomSessionSeq != leavingSeq) return@launch
                // Reconcile uncertain network result against /rooms/my
                val activeAfter = withContext(Dispatchers.IO) {
                    runCatching { api.getMyActiveRoom() }.getOrNull()
                }
                if (roomSessionSeq != leavingSeq) return@launch
                val confirmedLeft = activeAfter == null && e is ApiException && e.statusCode in setOf(403, 404)
                if (confirmedLeft || (activeAfter != null && activeAfter.id != roomId)) {
                    if (activeAfter != null) {
                        enterRoom(activeAfter)
                    } else {
                        exitRoomLocal(stopDaemon = true)
                        onLoadPublicRooms(_uiState.value.publicRoomsPage, _uiState.value.publicSearchQuery)
                    }
                    return@launch
                }
                // Still in room or network down: restore polling/WS so user can retry safely
                val resumeSeq = ++roomSessionSeq
                _uiState.update { it.copy(leavingRoom = false, manualTrackingStopped = true) }
                connectWebSocket(roomId, resumeSeq)
                startRoomPolling(roomId, resumeSeq)
                showToast(
                    "Выход не подтверждён",
                    "Запись GPS остановлена. Проверьте соединение и повторите выход.",
                    isError = true
                )
            } finally {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    override fun onStartWorkout() {
        val roomId = _uiState.value.currentRoom?.id ?: return
        val seq = roomSessionSeq
        runAction(showLoading = true) {
            val updated = withContext(Dispatchers.IO) { api.startWorkout(roomId) }
            if (!isRoomSessionActive(roomId, seq)) return@runAction
            _uiState.update { it.copy(currentRoom = updated) }
            showToast("Тренировка началась", "Можно включать передачу GPS-трека")
        }
    }

    override fun onFinishWorkout() {
        val roomId = _uiState.value.currentRoom?.id ?: return
        val seq = roomSessionSeq
        runAction(showLoading = true) {
            flushBeforeAction(roomId, seq)
            val updated = withContext(Dispatchers.IO) { api.finishWorkout(roomId) }
            if (!isRoomSessionActive(roomId, seq)) return@runAction
            stopTrackingInternal()
            _uiState.update { it.copy(currentRoom = updated) }
            fetchInitialTelemetrySnapshot(roomId, seq)
            showToast("Тренировка завершена", "Итоги сохранены")
        }
    }

    override fun onUpdateGoal(goal: String, goalType: GoalType, goalValue: Double?) {
        val roomId = _uiState.value.currentRoom?.id ?: return
        val seq = roomSessionSeq
        runAction(showLoading = true) {
            val updated = withContext(Dispatchers.IO) {
                api.updateGoal(
                    roomId = roomId,
                    goal = goal.trim(),
                    goalType = goalType,
                    goalValue = goalValue
                )
            }
            if (!isRoomSessionActive(roomId, seq)) return@runAction
            _uiState.update { it.copy(currentRoom = updated) }
            val goalText = updated.goal?.takeIf { it.isNotBlank() }
                ?: formatStructuredGoal(updated.goalType, updated.goalValue)
                ?: "Без цели"
            showToast("Цель обновлена", goalText)
        }
    }

    override fun onUpdateBroadcastInterval(intervalSec: Int) {
        val roomId = _uiState.value.currentRoom?.id ?: return
        val seq = roomSessionSeq
        val validated = SyncMateApi.normalizeBroadcastInterval(intervalSec)
        runAction(showLoading = true) {
            val updated = withContext(Dispatchers.IO) { api.updateBroadcastInterval(roomId, validated) }
            if (!isRoomSessionActive(roomId, seq)) return@runAction
            _uiState.update { it.copy(currentRoom = updated) }
            if (WorkoutDaemonBridge.state.value.running) {
                WorkoutTrackingService.updateConfig(
                    context = appContext,
                    broadcastIntervalSec = updated.broadcastIntervalSec
                )
            }
            showToast("Интервал обновлён", "Рассылка каждые ${updated.broadcastIntervalSec} сек")
        }
    }

    override fun onToggleEntryClosed(entryClosed: Boolean) {
        val roomId = _uiState.value.currentRoom?.id ?: return
        val seq = roomSessionSeq
        runAction(showLoading = true) {
            val updated = withContext(Dispatchers.IO) { api.setEntryClosed(roomId, entryClosed) }
            if (!isRoomSessionActive(roomId, seq)) return@runAction
            _uiState.update { it.copy(currentRoom = updated) }
            showToast("Вход в комнату", if (updated.entryClosed) "Вход закрыт" else "Вход открыт")
        }
    }

    override fun onKickUser(targetUserId: Long) {
        val roomId = _uiState.value.currentRoom?.id ?: return
        val seq = roomSessionSeq
        runAction(showLoading = true) {
            val updated = withContext(Dispatchers.IO) { api.kickUser(roomId, targetUserId) }
            if (!isRoomSessionActive(roomId, seq)) return@runAction
            _uiState.update { it.copy(currentRoom = updated) }
            showToast("Модерация", "Участник исключён")
        }
    }

    override fun onBanUser(targetUserId: Long) {
        val roomId = _uiState.value.currentRoom?.id ?: return
        val seq = roomSessionSeq
        runAction(showLoading = true) {
            val updated = withContext(Dispatchers.IO) { api.banUser(roomId, targetUserId) }
            if (!isRoomSessionActive(roomId, seq)) return@runAction
            _uiState.update { it.copy(currentRoom = updated) }
            showToast("Модерация", "Участник заблокирован")
        }
    }

    override fun onUnbanUser(targetUserId: Long) {
        val roomId = _uiState.value.currentRoom?.id ?: return
        val seq = roomSessionSeq
        runAction(showLoading = true) {
            val updated = withContext(Dispatchers.IO) { api.unbanUser(roomId, targetUserId) }
            if (!isRoomSessionActive(roomId, seq)) return@runAction
            _uiState.update { it.copy(currentRoom = updated) }
            showToast("Модерация", "Блокировка снята")
        }
    }

    override fun onTransferOwner(newOwnerId: Long) {
        val roomId = _uiState.value.currentRoom?.id ?: return
        val seq = roomSessionSeq
        runAction(showLoading = true) {
            val updated = withContext(Dispatchers.IO) { api.transferOwner(roomId, newOwnerId) }
            if (!isRoomSessionActive(roomId, seq)) return@runAction
            _uiState.update { it.copy(currentRoom = updated) }
            showToast("Владелец изменён", "Новый владелец: ${updated.ownerUsername}")
        }
    }

    override fun onInviteFriendToRoom(friendUserId: Long) {
        val roomId = _uiState.value.currentRoom?.id ?: return
        runAction(showLoading = false) {
            withContext(Dispatchers.IO) { api.sendRoomInvite(roomId, friendUserId) }
            showToast("Приглашение отправлено", "Друг получил приглашение в комнату")
        }
    }

    override fun onSendChatMessage(content: String) {
        val roomId = _uiState.value.currentRoom?.id ?: return
        val clean = content.trim()
        if (clean.isEmpty() || _uiState.value.leavingRoom) return
        sendChatInternal(roomId, roomSessionSeq, clean, retryLocalId = null)
    }

    override fun onRetryChatMessage(localId: String) {
        val roomId = _uiState.value.currentRoom?.id ?: return
        val item = _uiState.value.failedChatMessages.firstOrNull { it.localId == localId } ?: return
        if (item.retrying || _uiState.value.leavingRoom) return
        _uiState.update { state ->
            state.copy(
                failedChatMessages = state.failedChatMessages.map {
                    if (it.localId == localId) it.copy(retrying = true) else it
                }
            )
        }
        sendChatInternal(roomId, roomSessionSeq, item.content, retryLocalId = localId)
    }

    override fun onDismissFailedChatMessage(localId: String) {
        _uiState.update { state ->
            state.copy(failedChatMessages = state.failedChatMessages.filterNot { it.localId == localId })
        }
    }

    private fun sendChatInternal(roomId: Long, seq: Long, clean: String, retryLocalId: String?) {
        val clientMessageId = retryLocalId ?: java.util.UUID.randomUUID().toString()
        viewModelScope.launch {
            try {
                val sent = withContext(Dispatchers.IO) {
                    api.sendChatMessage(roomId, clean, clientMessageId)
                }
                if (!isRoomSessionActive(roomId, seq)) return@launch
                // Merge POST response by ID without advancing chatCursorId so earlier messages from peers are never skipped
                _uiState.update { state ->
                    val nextFailed = state.failedChatMessages.filterNot { it.localId == clientMessageId }
                    state.copy(
                        chatMessages = mergeMessages(state.chatMessages, listOf(sent)),
                        failedChatMessages = nextFailed
                    )
                }
            } catch (e: Exception) {
                if (!isRoomSessionActive(roomId, seq)) return@launch
                val errText = formatError(e)
                _uiState.update { state ->
                    val nextFailed = if (retryLocalId != null) {
                        state.failedChatMessages.map {
                            if (it.localId == retryLocalId) it.copy(error = errText, retrying = false) else it
                        }
                    } else {
                        state.failedChatMessages + FailedChatMessage(
                            localId = clientMessageId,
                            content = clean,
                            error = errText
                        )
                    }
                    state.copy(failedChatMessages = nextFailed)
                }
                showToast("Чат", errText, isError = true)
            }
        }
    }

    // --- Telemetry, Pause, Personal Finish & Geo Daemon ---

    override fun onSelectGeoMode(mode: GeoMode) {
        val daemon = WorkoutDaemonBridge.state.value
        val wasRunning = daemon.running
        _uiState.update { state ->
            val nextStatus = if (!wasRunning) {
                when {
                    mode == GeoMode.MOCK_SIMULATOR -> "Мок-GPS готов"
                    state.hasLocationPermission -> "GPS разрешён"
                    else -> "Нет разрешения на GPS"
                }
            } else {
                state.gpsStatusText
            }
            state.copy(geoMode = mode, gpsStatusText = nextStatus)
        }
        if (wasRunning) {
            if (mode == GeoMode.REAL_GPS && !locationTracker.hasLocationPermission()) {
                pendingStartRealGps = true
                stopTrackingInternal()
            } else {
                WorkoutTrackingService.updateConfig(context = appContext, geoMode = mode)
            }
        }
    }

    override fun onSelectSchemaVersion(version: Int) {
        val normalized = if (version <= 1) 1 else 2
        _uiState.update { it.copy(telemetrySchemaVersion = normalized) }
        if (WorkoutDaemonBridge.state.value.running) {
            WorkoutTrackingService.updateConfig(context = appContext, schemaVersion = normalized)
        }
    }

    override fun onToggleTracking(enable: Boolean) {
        if (!enable) {
            pendingStartRealGps = false
            _uiState.update { it.copy(manualTrackingStopped = true, autoStartFailed = false) }
            stopTrackingInternal()
            return
        }
        val room = _uiState.value.currentRoom
        if (room == null) {
            showToast("Телеметрия", "Сначала войдите в комнату", isError = true)
            return
        }
        if (room.status != RoomStatus.TRAINING) {
            showToast("Телеметрия", "GPS-трекинг доступен только во время активной тренировки", isError = true)
            return
        }
        if (_uiState.value.finishPendingUpload) {
            showToast("Личный финиш", "Финиш ожидает выгрузки точек GPS", isError = true)
            return
        }
        val myParticipant = findMyParticipant(_uiState.value.telemetrySnapshot)
        if (myParticipant?.personalFinished == true) {
            showToast("Телеметрия", "Вы уже завершили личную дистанцию в этой комнате", isError = true)
            return
        }
        if (myParticipant?.isPaused == true) {
            showToast("Телеметрия", "Тренировка на паузе — сначала нажмите «Продолжить»", isError = true)
            return
        }
        if (_uiState.value.geoMode == GeoMode.REAL_GPS && !locationTracker.hasLocationPermission()) {
            pendingStartRealGps = true
            showToast("Геолокация", "Выдайте разрешение на доступ к GPS", isError = true)
            return
        }
        _uiState.update { it.copy(manualTrackingStopped = false, autoStartFailed = false, personalFinishFailed = false) }
        if (!wsClient.isConnected()) {
            connectWebSocket(room.id, roomSessionSeq)
        }
        startTrackingInternal(_uiState.value.geoMode)
    }

    override fun onAutoStartTracking() {
        val state = _uiState.value
        val room = state.currentRoom ?: return
        if (state.betaMode || state.leavingRoom || state.manualTrackingStopped || state.finishPendingUpload) return
        if (room.status != RoomStatus.TRAINING || state.trackingActive || !state.hasLocationPermission) return
        val myParticipant = findMyParticipant(state.telemetrySnapshot)
        if (myParticipant?.isPaused == true || myParticipant?.personalFinished == true) return
        if (autoStartedRoomId == room.id) return

        autoStartedRoomId = room.id
        if (state.geoMode != GeoMode.REAL_GPS) {
            onSelectGeoMode(GeoMode.REAL_GPS)
        }
        val started = startTrackingInternal(GeoMode.REAL_GPS)
        if (!started) {
            _uiState.update { it.copy(autoStartFailed = true) }
        }
    }

    override fun onPausePersonal() {
        val room = _uiState.value.currentRoom ?: return
        val seq = roomSessionSeq
        if (_uiState.value.finishPendingUpload) return
        if (room.status != RoomStatus.TRAINING) {
            showToast("Пауза", "Доступно только во время активной тренировки", isError = true)
            return
        }
        runAction(showLoading = false) {
            flushBeforeAction(room.id, seq)
            withContext(Dispatchers.IO) { api.pausePersonal(room.id) }
            if (!isRoomSessionActive(room.id, seq)) return@runAction
            if (WorkoutDaemonBridge.state.value.running) {
                WorkoutTrackingService.sendAction(appContext, WorkoutTrackingService.ACTION_PAUSE)
            }
            _uiState.update { it.copy(personalFinishFailed = false) }
            fetchInitialTelemetrySnapshot(room.id, seq)
            showToast("Пауза", "Тренировка на паузе, GPS отключён для экономии батареи")
        }
    }

    override fun onResumePersonal() {
        val room = _uiState.value.currentRoom ?: return
        val seq = roomSessionSeq
        if (room.status != RoomStatus.TRAINING) {
            showToast("Возобновление", "Доступно только во время активной тренировки", isError = true)
            return
        }
        runAction(showLoading = false) {
            withContext(Dispatchers.IO) { api.resumePersonal(room.id) }
            if (!isRoomSessionActive(room.id, seq)) return@runAction
            _uiState.update { it.copy(manualTrackingStopped = false, autoStartFailed = false, personalFinishFailed = false) }
            val daemon = WorkoutDaemonBridge.state.value
            if (daemon.running && daemon.paused) {
                WorkoutTrackingService.sendAction(appContext, WorkoutTrackingService.ACTION_RESUME)
            } else if (!daemon.running) {
                startTrackingInternal(_uiState.value.geoMode)
            }
            fetchInitialTelemetrySnapshot(room.id, seq)
            showToast("Тренировка продолжена", "GPS-трекинг возобновлён")
        }
    }

    override fun onFinishPersonal() {
        val room = _uiState.value.currentRoom ?: return
        val seq = roomSessionSeq
        if (_uiState.value.leavingRoom) return
        if (finishPersonalJob?.isActive == true) return
        finishPersonalJob = viewModelScope.launch {
            executeFinishPersonal(room.id, seq, manualTrigger = true)
        }
    }

    private suspend fun executeFinishPersonal(roomId: Long, seq: Long, manualTrigger: Boolean) {
        _uiState.update { it.copy(isLoading = manualTrigger) }
        try {
            // Freeze GPS collection immediately at press time while KEEPING the service, outbox, and uploadId alive
            val daemon = WorkoutDaemonBridge.state.value
            if (daemon.running && daemon.roomId == roomId && !daemon.finishPendingUpload) {
                val directFreeze = WorkoutDaemonBridge.freezeForFinish
                if (directFreeze != null) {
                    directFreeze(roomId)
                } else {
                    WorkoutTrackingService.sendAction(appContext, WorkoutTrackingService.ACTION_FREEZE_FOR_FINISH)
                }
                _uiState.update {
                    it.copy(
                        trackingActive = false,
                        finishPendingUpload = true,
                        manualTrackingStopped = true,
                        personalFinishFailed = false
                    )
                }
            }

            // Stage 1: Drain GPS outbox BEFORE calling finish-personal.
            // If offline, NEVER call stopTrackingInternal() — preserve outbox + uploadId for automatic/manual retry!
            val flushed = try {
                flushBeforeAction(roomId, seq)
                true
            } catch (e: Exception) {
                if (isRoomSessionActive(roomId, seq)) {
                    val queued = WorkoutDaemonBridge.state.value.offlinePoints
                    _uiState.update {
                        it.copy(
                            finishPendingUpload = true,
                            personalFinishFailed = false,
                            trackingActive = false,
                            manualTrackingStopped = true
                        )
                    }
                    if (manualTrigger) {
                        val queueNote = if (queued > 0) "в очереди $queued точек" else "ожидание выгрузки точек"
                        showToast(
                            "Финиш ожидает отправки",
                            "Запись GPS остановлена ($queueNote). Финиш отправится автоматически при появлении сети.",
                            isError = true
                        )
                    }
                }
                false
            }
            if (!flushed || !isRoomSessionActive(roomId, seq)) return

            // Stage 2: Outbox is confirmed empty — now invoke POST /finish-personal
            try {
                withContext(Dispatchers.IO) { api.finishPersonal(roomId) }
                if (!isRoomSessionActive(roomId, seq)) return
                stopTrackingInternal()
                _uiState.update { it.copy(finishPendingUpload = false, personalFinishFailed = false) }
                syncRoomState(roomId, seq, silent = true)
                fetchInitialTelemetrySnapshot(roomId, seq)
                showToast("Личный финиш", "Ваши результаты зафиксированы, GPS остановлен")
            } catch (e: Exception) {
                if (isRoomSessionActive(roomId, seq)) {
                    // Safe to stop daemon here because outbox is already empty & confirmed
                    stopTrackingInternal()
                    _uiState.update {
                        it.copy(
                            finishPendingUpload = false,
                            personalFinishFailed = true,
                            manualTrackingStopped = true
                        )
                    }
                    showToast(
                        "Личный финиш не подтверждён",
                        "${formatError(e)}. Точки отправлены, запись остановлена — повторите финиш.",
                        isError = true
                    )
                }
            }
        } finally {
            _uiState.update { it.copy(isLoading = false) }
        }
    }

    override fun onSendFlashCheatTest() {
        val room = _uiState.value.currentRoom
        if (room == null) {
            showToast("Вброс флеша", "Войдите в комнату для проверки анти-чита", isError = true)
            return
        }
        if (room.status != RoomStatus.TRAINING) {
            showToast("Вброс флеша", "Доступно только во время активной тренировки", isError = true)
            return
        }
        if (!wsClient.isConnected()) {
            connectWebSocket(room.id, roomSessionSeq)
            showToast("WebSocket", "Переподключение WS, повторите вброс через секунду", isError = true)
            return
        }
        val schemaVersion = _uiState.value.telemetrySchemaVersion
        val daemonState = WorkoutDaemonBridge.state.value
        val flashPoint = if (daemonState.running) {
            LocationTracker.createFlashPointFrom(
                baseLat = daemonState.lastLat,
                baseLon = daemonState.lastLon,
                schemaVersion = schemaVersion
            )
        } else {
            locationTracker.createFlashPoint(schemaVersion)
        }
        val sent = wsClient.sendTelemetryBatch(schemaVersion, listOf(flashPoint))
        if (sent) {
            showToast("Вброс флеша (+500м)", "Аномальная точка отправлена — проверяем мягкий анти-чит")
        } else {
            showToast("Вброс флеша", "Не удалось отправить пакет по WebSocket", isError = true)
        }
    }

    override fun onLocationPermissionResult(granted: Boolean) {
        val actual = granted || locationTracker.hasLocationPermission()
        _uiState.update { state ->
            val nextStatus = when {
                actual && state.geoMode == GeoMode.REAL_GPS && !state.trackingActive -> "GPS разрешён"
                !actual && state.geoMode == GeoMode.REAL_GPS -> "Нет разрешения на GPS"
                else -> state.gpsStatusText
            }
            state.copy(hasLocationPermission = actual, gpsStatusText = nextStatus)
        }
        if (actual && pendingStartRealGps) {
            pendingStartRealGps = false
            if (_uiState.value.currentRoom?.status == RoomStatus.TRAINING) {
                onToggleTracking(true)
            }
        } else if (!actual) {
            pendingStartRealGps = false
            if (_uiState.value.geoMode == GeoMode.REAL_GPS && _uiState.value.daemonRunning) {
                stopTrackingInternal()
            }
            showToast("Геолокация", "Разрешение на GPS не выдано. Включите в настройках или выберите Мок-GPS.", isError = true)
        }
    }

    override fun onActivityPermissionResult(granted: Boolean) {
        val actual = granted || stepCounterTracker.hasActivityPermission()
        _uiState.update { it.copy(hasActivityPermission = actual) }
        if (actual && WorkoutDaemonBridge.state.value.running) {
            WorkoutTrackingService.updateConfig(context = appContext)
        }
    }

    override fun onNotificationPermissionResult(granted: Boolean) {
        val actual = granted || hasNotificationPermission()
        _uiState.update { it.copy(hasNotificationPermission = actual) }
    }

    fun refreshPermissions() {
        val hasLoc = locationTracker.hasLocationPermission()
        val hasAct = stepCounterTracker.hasActivityPermission()
        val hasNotif = hasNotificationPermission()
        _uiState.update { state ->
            val nextStatus = when {
                state.daemonRunning -> state.gpsStatusText
                state.geoMode == GeoMode.REAL_GPS && hasLoc -> "GPS разрешён"
                state.geoMode == GeoMode.REAL_GPS && !hasLoc -> "Нет разрешения на GPS"
                else -> state.gpsStatusText
            }
            state.copy(
                hasLocationPermission = hasLoc,
                hasActivityPermission = hasAct,
                hasNotificationPermission = hasNotif,
                gpsStatusText = nextStatus
            )
        }
        if (hasAct && WorkoutDaemonBridge.state.value.running) {
            WorkoutTrackingService.updateConfig(context = appContext)
        }
    }

    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    // --- Friends & Profile ---

    override fun onRefreshSocial() {
        if (_uiState.value.session == null) return
        viewModelScope.launch {
            try {
                val triple = withContext(Dispatchers.IO) {
                    supervisorScope {
                        val friendsDef = async { runCatching { api.getFriends() }.getOrElse { _uiState.value.friends } }
                        val reqsDef = async { runCatching { api.getFriendRequests() }.getOrElse { _uiState.value.friendRequests } }
                        val invitesDef = async { runCatching { api.getIncomingRoomInvites() }.getOrElse { _uiState.value.incomingInvites } }
                        Triple(friendsDef.await(), reqsDef.await(), invitesDef.await())
                    }
                }
                _uiState.update {
                    it.copy(
                        friends = triple.first,
                        friendRequests = triple.second,
                        incomingInvites = triple.third
                    )
                }
            } catch (e: Exception) {
                showToast("Друзья", formatError(e), isError = true)
            }
        }
    }

    override fun onSearchUsers(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) {
            _uiState.update { it.copy(searchResults = emptyList()) }
            return
        }
        viewModelScope.launch {
            try {
                val results = withContext(Dispatchers.IO) { api.searchUsers(clean) }
                _uiState.update { it.copy(searchResults = results) }
            } catch (e: Exception) {
                showToast("Поиск пользователей", formatError(e), isError = true)
            }
        }
    }

    override fun onSendFriendRequest(username: String) {
        val clean = username.trim()
        if (clean.isEmpty()) return
        runAction(showLoading = false) {
            withContext(Dispatchers.IO) { api.sendFriendRequest(clean) }
            showToast("Заявка отправлена", "Запрос дружбы пользователю $clean")
            onRefreshSocial()
        }
    }

    override fun onAcceptFriendRequest(requestId: Long) {
        runAction(showLoading = false) {
            val friend = withContext(Dispatchers.IO) { api.acceptFriendRequest(requestId) }
            showToast("Новый друг", "${friend.effectiveName()} добавлен(а) в друзья")
            onRefreshSocial()
        }
    }

    override fun onDeclineFriendRequest(requestId: Long) {
        runAction(showLoading = false) {
            withContext(Dispatchers.IO) { api.declineFriendRequest(requestId) }
            onRefreshSocial()
        }
    }

    override fun onRemoveFriend(friendUserId: Long) {
        runAction(showLoading = false) {
            withContext(Dispatchers.IO) { api.removeFriend(friendUserId) }
            showToast("Друзья", "Пользователь удалён из друзей")
            onRefreshSocial()
        }
    }

    override fun onAcceptRoomInvite(inviteId: Long) {
        runAction(showLoading = true) {
            val room = withContext(Dispatchers.IO) { api.acceptRoomInvite(inviteId) }
            enterRoom(room)
            _uiState.update { it.copy(activeSection = MobileSection.ROOMS) }
            showToast("Приглашение принято", "Вы вошли в «${room.title}»")
            onRefreshSocial()
        }
    }

    override fun onDeclineRoomInvite(inviteId: Long) {
        runAction(showLoading = false) {
            withContext(Dispatchers.IO) { api.declineRoomInvite(inviteId) }
            onRefreshSocial()
        }
    }

    override fun onSaveProfile(
        displayName: String,
        bio: String,
        avatarColor: String,
        favoriteActivity: String,
        weightKg: Double
    ) {
        runAction(showLoading = true) {
            val updated = withContext(Dispatchers.IO) {
                api.updateMyProfile(
                    displayName = displayName.trim(),
                    bio = bio.trim(),
                    avatarColor = avatarColor.trim().ifBlank { "#22C55E" },
                    favoriteActivity = favoriteActivity.trim().ifBlank { "Бег" },
                    weightKg = weightKg.coerceIn(25.0, 250.0)
                )
            }
            _uiState.update { it.copy(profile = updated) }
            showToast("Профиль сохранён", "Изменения применены")
        }
    }

    // --- History ---

    private fun cancelHistoryTrackRequest() {
        historyTrackSeq++
        historyTrackJob?.cancel()
        historyTrackJob = null
    }

    override fun onLoadHistory(page: Int) {
        if (_uiState.value.session == null) return
        cancelHistoryTrackRequest()
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) { api.getHistory(page.coerceAtLeast(0), 12) }
                _uiState.update {
                    it.copy(
                        historyItems = res.content,
                        historyPage = res.page,
                        historyTotalPages = res.totalPages.coerceAtLeast(1),
                        historyHasNext = res.hasNext,
                        historyTotals = res.totals,
                        historyDetail = null
                    )
                }
            } catch (e: Exception) {
                showToast("История", formatError(e), isError = true)
            }
        }
    }

    override fun onOpenHistoryDetail(roomId: Long) {
        cancelHistoryTrackRequest()
        val seq = historyTrackSeq
        runAction(showLoading = true) {
            val detail = withContext(Dispatchers.IO) { api.getHistoryDetail(roomId) }
            if (seq != historyTrackSeq) return@runAction
            val myId = _uiState.value.session?.userId
            _uiState.update {
                it.copy(
                    historyDetail = detail,
                    historySelectedUserId = myId,
                    historyTrack = detail.myTrack
                )
            }
        }
    }

    override fun onCloseHistoryDetail() {
        cancelHistoryTrackRequest()
        _uiState.update { it.copy(historyDetail = null, historyTrack = emptyList()) }
    }

    override fun onSelectHistoryTrack(roomId: Long, userId: Long) {
        cancelHistoryTrackRequest()
        val seq = historyTrackSeq
        historyTrackJob = viewModelScope.launch {
            try {
                val pts = withContext(Dispatchers.IO) { api.getHistoryTrack(roomId, userId) }
                if (seq != historyTrackSeq || _uiState.value.historyDetail?.summary?.roomId != roomId) return@launch
                _uiState.update { it.copy(historySelectedUserId = userId, historyTrack = pts) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (seq != historyTrackSeq) return@launch
                showToast("Трек", formatError(e), isError = true)
            }
        }
    }

    // --- Internal Lifecycle & Coordination ---

    private suspend fun bootstrapAfterAuth() {
        val profile = withContext(Dispatchers.IO) {
            runCatching { api.getMyProfile() }.getOrNull()
        }
        if (profile != null) {
            _uiState.update { it.copy(profile = profile) }
        }

        val activeRoom = withContext(Dispatchers.IO) {
            runCatching { api.getMyActiveRoom() }.getOrNull()
        }
        if (activeRoom != null) {
            enterRoom(activeRoom)
        } else {
            if (WorkoutDaemonBridge.state.value.running) {
                stopTrackingInternal()
            }
            onLoadPublicRooms(0, "")
        }

        onRefreshSocial()
    }

    private fun enterRoom(room: RoomData) {
        telemetryWarnings.clear()
        val seq = ++roomSessionSeq
        chatCursorId = null
        autoStartedRoomId = null
        val daemon = WorkoutDaemonBridge.state.value
        val keepRunningDaemon = daemon.running && daemon.roomId == room.id && room.status == RoomStatus.TRAINING
        if (!keepRunningDaemon) {
            stopTrackingInternal()
        }

        roomPollJob?.cancel()
        wsClient.disconnect()

        _uiState.update {
            it.copy(
                currentRoom = room,
                previewRoom = null,
                previewQueryCode = null,
                leavingRoom = false,
                chatMessages = emptyList(),
                failedChatMessages = emptyList(),
                telemetrySnapshot = null,
                wsConnected = false,
                daemonRunning = keepRunningDaemon,
                trackingActive = keepRunningDaemon && !daemon.paused,
                autoStartFailed = false,
                manualTrackingStopped = false,
                personalFinishFailed = false,
                offlineGpsPoints = if (keepRunningDaemon) daemon.offlinePoints else 0,
                localStepsCount = if (keepRunningDaemon) daemon.localSteps else 0,
                gpsStatusText = if (keepRunningDaemon) daemon.gpsStatusText else "Отключён"
            )
        }

        connectWebSocket(room.id, seq)
        startRoomPolling(room.id, seq)

        viewModelScope.launch {
            syncRoomState(room.id, seq, silent = true)
            fetchInitialTelemetrySnapshot(room.id, seq)
        }
    }

    private fun exitRoomLocal(stopDaemon: Boolean) {
        roomSessionSeq++
        chatCursorId = null
        autoStartedRoomId = null
        finishPersonalJob?.cancel()
        finishPersonalJob = null
        if (stopDaemon) {
            stopTrackingInternal()
        }
        roomPollJob?.cancel()
        roomPollJob = null
        wsClient.disconnect()
        _uiState.update {
            it.copy(
                currentRoom = null,
                leavingRoom = false,
                chatMessages = emptyList(),
                failedChatMessages = emptyList(),
                telemetrySnapshot = null,
                wsConnected = false,
                autoStartFailed = false,
                manualTrackingStopped = false,
                finishPendingUpload = false,
                personalFinishFailed = false,
                offlineGpsPoints = if (stopDaemon) 0 else it.offlineGpsPoints,
                daemonRunning = if (stopDaemon) false else it.daemonRunning,
                trackingActive = if (stopDaemon) false else it.trackingActive,
                localStepsCount = if (stopDaemon) 0 else it.localStepsCount,
                gpsStatusText = if (stopDaemon) "Отключён" else it.gpsStatusText
            )
        }
    }

    private fun resetSignedOutState() {
        WorkoutDaemonBridge.clearPersistedSession(appContext)
        val currentUrl = _uiState.value.serverBaseUrl
        val currentPing = _uiState.value.pingStatus
        val googleEnabled = _uiState.value.googleAuthEnabled
        val hasLocPerm = _uiState.value.hasLocationPermission
        val hasActPerm = _uiState.value.hasActivityPermission
        val hasNotifPerm = _uiState.value.hasNotificationPermission
        val betaEnabled = _uiState.value.betaMode
        _uiState.value = SyncMateUiState(
            serverBaseUrl = currentUrl,
            pingStatus = currentPing,
            googleAuthEnabled = googleEnabled,
            betaMode = betaEnabled,
            hasLocationPermission = hasLocPerm,
            hasActivityPermission = hasActPerm,
            hasNotificationPermission = hasNotifPerm,
            friendRequests = FriendRequestsData()
        )
    }

    private fun startRoomPolling(roomId: Long, seq: Long) {
        roomPollJob?.cancel()
        roomPollJob = viewModelScope.launch {
            while (isActive) {
                delay(ROOM_POLL_INTERVAL_MS)
                val state = _uiState.value
                if (state.session == null || !isRoomSessionActive(roomId, seq)) break
                // Note: polling NEVER changes activeSection (user stays on Friends/Profile freely)
                syncRoomState(roomId, seq, silent = true)
                if (!wsClient.isConnected() && isRoomSessionActive(roomId, seq)) {
                    fetchInitialTelemetrySnapshot(roomId, seq)
                    connectWebSocket(roomId, seq)
                }
            }
        }
    }

    private suspend fun syncRoomState(roomId: Long, seq: Long, silent: Boolean) {
        val myUserId = _uiState.value.session?.userId ?: return
        if (!isRoomSessionActive(roomId, seq)) return
        val cursor = chatCursorId

        try {
            val (updatedRoom, newMessages) = withContext(Dispatchers.IO) {
                val room = api.getRoomById(roomId)
                val msgs = runCatching { api.getChatMessages(roomId, cursor) }.getOrDefault(emptyList())
                room to msgs
            }

            if (!isRoomSessionActive(roomId, seq)) return

            if (!updatedRoom.hasParticipant(myUserId)) {
                exitRoomLocal(stopDaemon = true)
                showToast("Комната", "Вы больше не являетесь участником комнаты «${updatedRoom.title}»", isError = true)
                onLoadPublicRooms(_uiState.value.publicRoomsPage, _uiState.value.publicSearchQuery)
                return
            }

            val maxFetchedId = newMessages.maxOfOrNull { it.id }
            if (maxFetchedId != null) {
                val prev = chatCursorId
                if (prev == null || maxFetchedId > prev) {
                    chatCursorId = maxFetchedId
                }
            }

            val daemon = WorkoutDaemonBridge.state.value
            if (updatedRoom.status == RoomStatus.FINISHED && daemon.running) {
                stopTrackingInternal()
            } else if (daemon.running && daemon.broadcastIntervalSec != updatedRoom.broadcastIntervalSec) {
                WorkoutTrackingService.updateConfig(
                    context = appContext,
                    broadcastIntervalSec = updatedRoom.broadcastIntervalSec
                )
            }

            _uiState.update { state ->
                val mergedMessages = mergeMessages(state.chatMessages, newMessages)
                val deliveredClientIds = newMessages.mapNotNull { it.clientMessageId }.toSet()
                val reconciledFailed = if (deliveredClientIds.isEmpty()) {
                    state.failedChatMessages
                } else {
                    state.failedChatMessages.filterNot { it.localId in deliveredClientIds }
                }
                state.copy(
                    currentRoom = updatedRoom,
                    chatMessages = mergedMessages,
                    failedChatMessages = reconciledFailed
                )
            }
        } catch (e: ApiException) {
            if (!isRoomSessionActive(roomId, seq)) return
            if (e.statusCode == 403 || e.statusCode == 404) {
                exitRoomLocal(stopDaemon = true)
                showToast("Комната недоступна", e.message, isError = true)
            } else if (!silent) {
                showToast("Ошибка обновления", e.message, isError = true)
            }
        } catch (e: Exception) {
            if (!isRoomSessionActive(roomId, seq)) return
            if (!silent) {
                showToast("Ошибка обновления", formatError(e), isError = true)
            }
        }
    }

    private fun fetchInitialTelemetrySnapshot(roomId: Long, seq: Long = roomSessionSeq) {
        if (!isRoomSessionActive(roomId, seq)) return
        viewModelScope.launch {
            val snapshot: RoomTelemetrySnapshot? = withContext(Dispatchers.IO) {
                runCatching { api.getTelemetrySnapshotProto(roomId).toModel() }.getOrNull()
            }
            if (snapshot != null && isRoomSessionActive(roomId, seq)) {
                applyIncomingSnapshot(snapshot)
            }
        }
    }

    private fun applyIncomingSnapshot(snapshot: RoomTelemetrySnapshot) {
        _uiState.update { it.copy(telemetrySnapshot = snapshot) }

        val me = findMyParticipant(snapshot)
        val daemon = WorkoutDaemonBridge.state.value
        if (me != null) {
            if (me.totalDistanceMeters > 0.0) {
                WorkoutDaemonBridge.updateServerDistance(me.totalDistanceMeters)
            }
            if (me.personalFinished && daemon.running) {
                stopTrackingInternal()
                showToast("Личный финиш", formatFinishReason(me.finishReason, defaultText = "Личная дистанция завершена"))
            } else if (me.isPaused && daemon.running && !daemon.paused) {
                WorkoutTrackingService.sendAction(appContext, WorkoutTrackingService.ACTION_PAUSE)
            }
        }

        val currentDaemon = WorkoutDaemonBridge.state.value
        if (currentDaemon.running && snapshot.broadcastIntervalSec in SyncMateApi.ALLOWED_BROADCAST_INTERVALS &&
            currentDaemon.broadcastIntervalSec != snapshot.broadcastIntervalSec
        ) {
            WorkoutTrackingService.updateConfig(
                context = appContext,
                broadcastIntervalSec = snapshot.broadcastIntervalSec
            )
        }
    }

    private fun findMyParticipant(snapshot: RoomTelemetrySnapshot?) =
        snapshot?.participants?.firstOrNull { it.userId == _uiState.value.session?.userId }

    private fun connectWebSocket(roomId: Long, seq: Long = roomSessionSeq) {
        if (!isRoomSessionActive(roomId, seq)) return
        val currentSession = api.getSession() ?: _uiState.value.session ?: return
        wsClient.connect(
            baseUrl = api.getBaseUrl(),
            roomId = roomId,
            accessToken = currentSession.accessToken,
            listener = object : TelemetryWsListener {
                override fun onConnected() {
                    if (!isRoomSessionActive(roomId, seq)) return
                    _uiState.update { it.copy(wsConnected = true) }
                }

                override fun onDisconnected(reason: String) {
                    if (roomSessionSeq != seq) return
                    _uiState.update { it.copy(wsConnected = false) }
                }

                override fun onSnapshot(snapshot: RoomTelemetrySnapshot) {
                    if (!isRoomSessionActive(roomId, seq)) return
                    applyIncomingSnapshot(snapshot)
                }

                override fun onAck(ack: TelemetryAckProto) {
                    if (!isRoomSessionActive(roomId, seq)) return
                    if (ack.acceptedCount > 0 && ack.rejectedCount == 0) telemetryWarnings.clear()
                    if (ack.totalDistanceMeters > 0.0) {
                        WorkoutDaemonBridge.updateServerDistance(ack.totalDistanceMeters)
                    }
                    if (ack.personalFinished && WorkoutDaemonBridge.state.value.running) {
                        stopTrackingInternal()
                        showToast("Личный финиш", formatFinishReason(ack.finishReason))
                    } else if (ack.rejectedCount > 0 && telemetryWarnings.add("POINT_REJECTED")) {
                        showToast(
                            "GPS",
                            "Часть точек пропущена. Запись продолжается.",
                            isError = false
                        )
                    }
                }

                override fun onRoomStatus(status: String) {
                    if (!isRoomSessionActive(roomId, seq)) return
                    val parsed = runCatching { RoomStatus.valueOf(status) }.getOrNull() ?: return
                    _uiState.update { state ->
                        val room = state.currentRoom
                        if (room != null && room.id == roomId) {
                            state.copy(currentRoom = room.copy(status = parsed))
                        } else {
                            state
                        }
                    }
                    if (parsed == RoomStatus.FINISHED && WorkoutDaemonBridge.state.value.running) {
                        viewModelScope.launch { stopTrackingInternal() }
                    }
                }

                override fun onError(errorCode: String, message: String) {
                    if (errorCode != "WS_FAILURE" && isRoomSessionActive(roomId, seq) &&
                        telemetryWarnings.add(errorCode)) {
                        if (errorCode in setOf("INVALID_ROOM_STATE", "ACCESS_DENIED", "ROOM_NOT_FOUND")) {
                            onRefreshRoom()
                        }
                        showToast("Телеметрия ($errorCode)", message, isError = true)
                    }
                }
            }
        )
    }

    private fun startTrackingInternal(mode: GeoMode): Boolean {
        val room = _uiState.value.currentRoom ?: return false
        val hasPerm = locationTracker.hasLocationPermission()
        val hasActPerm = stepCounterTracker.hasActivityPermission()
        val hasNotifPerm = hasNotificationPermission()
        _uiState.update {
            it.copy(
                hasLocationPermission = hasPerm,
                hasActivityPermission = hasActPerm,
                hasNotificationPermission = hasNotifPerm
            )
        }

        if (mode == GeoMode.REAL_GPS && !hasPerm) {
            _uiState.update {
                it.copy(
                    trackingActive = false,
                    gpsStatusText = "Требуется разрешение GPS"
                )
            }
            showToast("Геолокация", "Выдайте разрешение на доступ к геолокации", isError = true)
            return false
        }

        return try {
            WorkoutTrackingService.startService(
                context = appContext,
                roomId = room.id,
                geoMode = mode,
                schemaVersion = _uiState.value.telemetrySchemaVersion,
                broadcastIntervalSec = room.broadcastIntervalSec,
                baseUrl = api.getBaseUrl(),
                session = api.getSession() ?: _uiState.value.session,
                hasLocationPermission = hasPerm,
                activityType = room.activityType
            )

            _uiState.update {
                it.copy(
                    daemonRunning = true,
                    trackingActive = true,
                    autoStartFailed = false,
                    gpsStatusText = if (mode == GeoMode.MOCK_SIMULATOR) {
                        "Запуск симулятора..."
                    } else {
                        "Запуск GPS-демона..."
                    }
                )
            }
            true
        } catch (e: Exception) {
            _uiState.update {
                it.copy(
                    daemonRunning = false,
                    trackingActive = false,
                    autoStartFailed = true,
                    gpsStatusText = "Не удалось запустить запись GPS"
                )
            }
            showToast("Геолокация", formatError(e), isError = true)
            false
        }
    }

    private fun stopTrackingInternal() {
        locationTracker.stop()
        stepCounterTracker.stop()
        WorkoutTrackingService.stop(appContext)
        _uiState.update {
            it.copy(
                daemonRunning = false,
                trackingActive = false,
                gpsStatusText = "Отключён"
            )
        }
    }

    private fun mergeMessages(
        existing: List<ChatMessageData>,
        incoming: List<ChatMessageData>
    ): List<ChatMessageData> {
        if (incoming.isEmpty()) return existing
        val byId = LinkedHashMap<Long, ChatMessageData>(existing.size + incoming.size)
        for (m in existing) byId[m.id] = m
        for (m in incoming) byId[m.id] = m
        return byId.values.sortedBy { it.id }
    }

    private fun runAction(showLoading: Boolean, block: suspend () -> Unit) {
        viewModelScope.launch {
            if (showLoading) {
                _uiState.update { it.copy(isLoading = true) }
            }
            try {
                block()
            } catch (e: Exception) {
                showToast("Ошибка", formatError(e), isError = true)
            } finally {
                if (showLoading) {
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
    }

    private fun showToast(title: String, body: String, isError: Boolean = false) {
        _uiState.update {
            it.copy(
                toast = ToastMessage(
                    id = System.nanoTime(),
                    title = title,
                    body = body,
                    isError = isError
                )
            )
        }
    }

    private fun formatFinishReason(reason: String, defaultText: String = "Цель достигнута!"): String =
        when (reason.trim().uppercase()) {
            "GOAL_REACHED" -> "Цель достигнута!"
            "MANUAL_FINISH" -> "Личный финиш зафиксирован"
            "" -> defaultText
            else -> reason
        }

    private fun formatError(e: Throwable): String = when (e) {
        is ApiException -> e.message
        else -> e.message?.takeIf { it.isNotBlank() } ?: "Неизвестная ошибка"
    }

    override fun onCleared() {
        super.onCleared()
        // Keep WorkoutTrackingService running if workout daemon is active so background tracking survives UI closure
        if (WorkoutDaemonBridge.onBatchAck === daemonAck) WorkoutDaemonBridge.onBatchAck = null
        if (WorkoutDaemonBridge.onOutboxDrainedForFinish === daemonOutboxDrainedForFinish) {
            WorkoutDaemonBridge.onOutboxDrainedForFinish = null
        }
        if (WorkoutDaemonBridge.onSessionChanged === sessionUpdatedCallback) {
            WorkoutDaemonBridge.onSessionChanged = null
        }
        finishPersonalJob?.cancel()
        locationTracker.stop()
        stepCounterTracker.stop()
        roomPollJob?.cancel()
        previewRoomJob?.cancel()
        historyTrackJob?.cancel()
        wsClient.disconnect()
    }

    companion object {
        private const val ROOM_POLL_INTERVAL_MS = 3_500L
        private const val PUBLIC_ROOMS_PAGE_SIZE = 10
    }
}
