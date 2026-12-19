package com.syncmate.mobile.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.syncmate.mobile.geo.LocationTracker
import com.syncmate.mobile.geo.StepCounterTracker
import com.syncmate.mobile.model.GeoMode
import com.syncmate.mobile.model.UserSession
import com.syncmate.mobile.network.ApiException
import com.syncmate.mobile.network.SyncMateApi
import com.syncmate.telemetry.proto.TelemetryPointProto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class DaemonState(
    val running: Boolean = false,
    val paused: Boolean = false,
    val roomId: Long? = null,
    val geoMode: GeoMode = GeoMode.MOCK_SIMULATOR,
    val schemaVersion: Int = 2,
    val broadcastIntervalSec: Int = 2,
    val localSteps: Int = 0,
    val distanceMeters: Double = 0.0,
    val gpsStatusText: String = "Отключён",
    val lastLat: Double = LocationTracker.BASE_LAT,
    val lastLon: Double = LocationTracker.BASE_LON
)

/**
 * Static singleton bridge between [WorkoutTrackingService] and [com.syncmate.mobile.viewmodel.SyncMateViewModel].
 * Allows the UI to minimize, rotate, or close completely and later re-attach to the running daemon.
 */
object WorkoutDaemonBridge {
    private const val PREFS_NAME = "syncmate_session_prefs"
    private const val KEY_ACCESS_TOKEN = "access_token"
    private const val KEY_REFRESH_TOKEN = "refresh_token"
    private const val KEY_TOKEN_TYPE = "token_type"
    private const val KEY_EXPIRES_IN = "expires_in"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_USERNAME = "username"
    private const val KEY_BASE_URL = "base_url"
    private const val KEY_BETA_MODE = "beta_mode"

    private val apiLock = Any()
    private val _state = MutableStateFlow(DaemonState())
    val state: StateFlow<DaemonState> = _state.asStateFlow()

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    var sharedApi: SyncMateApi? = null

    @Volatile
    var lastActiveSession: UserSession? = null

    @Volatile
    var lastBaseUrl: String = SyncMateApi.DEFAULT_BASE_URL

    @Volatile
    var onSessionChanged: ((UserSession?) -> Unit)? = null

    @Volatile
    var batchSender: ((roomId: Long, schemaVersion: Int, points: List<TelemetryPointProto>) -> Boolean)? = null

    @Volatile
    var onPersonalFinishedFromServer: ((roomId: Long, finishReason: String) -> Unit)? = null

    @Volatile
    internal var serverDistanceMeters: Double = 0.0

    fun attachContext(context: Context) {
        appContextRef = context.applicationContext
    }

    fun getOrCreateSharedApi(initialBaseUrl: String = lastBaseUrl): SyncMateApi {
        return synchronized(apiLock) {
            sharedApi ?: SyncMateApi(
                initialBaseUrl = initialBaseUrl,
                onSessionUpdated = { updatedSession ->
                    lastActiveSession = updatedSession
                    appContextRef?.let { persistSession(it, updatedSession) }
                    onSessionChanged?.invoke(updatedSession)
                }
            ).also { created ->
                sharedApi = created
                lastBaseUrl = created.getBaseUrl()
            }
        }
    }

    fun persistBaseUrl(context: Context, baseUrl: String) {
        lastBaseUrl = baseUrl
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit {
                    putString(KEY_BASE_URL, baseUrl)
                }
        }
    }

    fun loadPersistedBaseUrl(context: Context): String? {
        return runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_BASE_URL, null)
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun persistBetaMode(context: Context, enabled: Boolean) {
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit {
                    putBoolean(KEY_BETA_MODE, enabled)
                }
        }
    }

    fun loadPersistedBetaMode(context: Context): Boolean {
        return runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_BETA_MODE, false)
        }.getOrDefault(false)
    }

    fun persistSession(context: Context, session: UserSession?) {
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit {
                if (session == null || session.accessToken.isBlank()) {
                    remove(KEY_ACCESS_TOKEN)
                    remove(KEY_REFRESH_TOKEN)
                    remove(KEY_TOKEN_TYPE)
                    remove(KEY_EXPIRES_IN)
                    remove(KEY_USER_ID)
                    remove(KEY_USERNAME)
                } else {
                    putString(KEY_ACCESS_TOKEN, session.accessToken)
                    putString(KEY_REFRESH_TOKEN, session.refreshToken)
                    putString(KEY_TOKEN_TYPE, session.tokenType)
                    putLong(KEY_EXPIRES_IN, session.expiresIn)
                    putLong(KEY_USER_ID, session.userId)
                    putString(KEY_USERNAME, session.username)
                }
            }
        }
    }

    fun loadPersistedSession(context: Context): UserSession? {
        return runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val accessToken = prefs.getString(KEY_ACCESS_TOKEN, null)?.takeIf { it.isNotBlank() } ?: return@runCatching null
            val refreshToken = prefs.getString(KEY_REFRESH_TOKEN, null) ?: ""
            val tokenType = prefs.getString(KEY_TOKEN_TYPE, "Bearer") ?: "Bearer"
            val expiresIn = prefs.getLong(KEY_EXPIRES_IN, 900L)
            val userId = prefs.getLong(KEY_USER_ID, 0L)
            val username = prefs.getString(KEY_USERNAME, "") ?: ""
            UserSession(
                accessToken = accessToken,
                refreshToken = refreshToken,
                tokenType = tokenType,
                expiresIn = expiresIn,
                userId = userId,
                username = username
            )
        }.getOrNull()
    }

    fun clearPersistedSession(context: Context) {
        lastActiveSession = null
        persistSession(context, null)
    }

    internal fun updateState(transform: (DaemonState) -> DaemonState) {
        _state.update(transform)
    }

    fun updateServerDistance(distanceMeters: Double) {
        if (!distanceMeters.isFinite() || distanceMeters < 0.0) return
        serverDistanceMeters = distanceMeters
        _state.update { current ->
            if (current.running) {
                current.copy(distanceMeters = maxOf(current.distanceMeters, distanceMeters))
            } else {
                current
            }
        }
    }

    internal fun resetServerDistance() {
        serverDistanceMeters = 0.0
    }

    fun dispatchBatch(roomId: Long, schemaVersion: Int, points: List<TelemetryPointProto>): Boolean {
        val sender = batchSender ?: return false
        return runCatching { sender.invoke(roomId, schemaVersion, points) }.getOrDefault(false)
    }
}

/**
 * Battery-conscious Android Foreground Service ("daemon") for workout telemetry tracking.
 *
 * - Runs WITHOUT WakeLock and WITHOUT active busy-loops.
 * - Uses NotificationChannel `syncmate_workout` with `IMPORTANCE_LOW` (silent, no vibration).
 * - Buffers incoming GPS points and flushes them in sync with `broadcastIntervalSec` so the cellular
 *   modem wakes up at most once per broadcast tick.
 * - Completely unsubscribes GPS (`LocationManager.removeUpdates`) and step counter on pause or stop.
 */
class WorkoutTrackingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var stepCounterTracker: StepCounterTracker
    private lateinit var locationTracker: LocationTracker

    private val bufferLock = Any()
    private val pointBuffer = ArrayList<TelemetryPointProto>(32)

    private var flushJob: Job? = null
    private var fallbackApi: SyncMateApi? = null

    @Volatile
    private var activeRoomId: Long? = null

    @Volatile
    private var activeGeoMode: GeoMode = GeoMode.MOCK_SIMULATOR

    @Volatile
    private var activeSchemaVersion: Int = 2

    @Volatile
    private var activeBroadcastIntervalSec: Int = 2

    @Volatile
    private var isPaused: Boolean = false

    @Volatile
    private var isRunning: Boolean = false

    @Volatile
    private var stopStatusOverride: String? = null

    // Guarded by bufferLock
    private var localDistanceMeters: Double = 0.0
    private var lastPointLat: Double? = null
    private var lastPointLon: Double? = null
    private var lastFlushedSteps: Int = 0

    override fun onCreate() {
        super.onCreate()
        WorkoutDaemonBridge.attachContext(applicationContext)
        stepCounterTracker = StepCounterTracker(applicationContext)
        locationTracker = LocationTracker(
            context = applicationContext,
            scope = serviceScope,
            stepCounterTracker = stepCounterTracker
        )
        ensureNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val startedForeground = intent?.getBooleanExtra(EXTRA_STARTED_FOREGROUND, false) == true
        if (startedForeground) {
            startForegroundSafely(buildNotification())
        }

        val action = intent?.action
        when (action) {
            ACTION_START -> handleStart(intent, startedForeground)
            ACTION_PAUSE -> handlePause()
            ACTION_RESUME -> handleResume()
            ACTION_UPDATE_CONFIG -> handleUpdateConfig(intent)
            ACTION_STOP -> handleStop()
            else -> {
                if (!isRunning) {
                    if (startedForeground) {
                        runCatching {
                            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        }
                    }
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun handleStart(intent: Intent, startedForeground: Boolean) {
        val roomId = intent.getLongExtra(EXTRA_ROOM_ID, -1L)
        if (roomId <= 0L) {
            if (startedForeground) {
                runCatching {
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                }
            }
            stopSelf()
            return
        }

        val geoMode = runCatching {
            GeoMode.valueOf(intent.getStringExtra(EXTRA_GEO_MODE) ?: GeoMode.MOCK_SIMULATOR.name)
        }.getOrDefault(GeoMode.MOCK_SIMULATOR)
        val schemaVersion = if (intent.getIntExtra(EXTRA_SCHEMA_VERSION, 2) <= 1) 1 else 2
        val intervalSec = SyncMateApi.normalizeBroadcastInterval(
            intent.getIntExtra(EXTRA_BROADCAST_INTERVAL_SEC, 2)
        )

        configureFallbackApi(intent)

        val isFreshSession = !isRunning || activeRoomId != roomId
        activeRoomId = roomId
        activeGeoMode = geoMode
        activeSchemaVersion = schemaVersion
        activeBroadcastIntervalSec = intervalSec
        isPaused = false
        isRunning = true
        stopStatusOverride = null

        val currentLocalDist = synchronized(bufferLock) {
            if (isFreshSession) {
                pointBuffer.clear()
                localDistanceMeters = 0.0
                lastPointLat = null
                lastPointLon = null
                lastFlushedSteps = 0
            }
            localDistanceMeters
        }
        if (isFreshSession) {
            WorkoutDaemonBridge.resetServerDistance()
            locationTracker.resetSession()
            stepCounterTracker.reset()
        }

        startForegroundSafely(buildNotification())

        val started = startSensors(resetSteps = isFreshSession)
        if (!started) {
            handleStop(statusOverride = WorkoutDaemonBridge.state.value.gpsStatusText)
            return
        }

        startBatchFlushLoop()

        WorkoutDaemonBridge.updateState { prev ->
            prev.copy(
                running = true,
                paused = false,
                roomId = roomId,
                geoMode = geoMode,
                schemaVersion = schemaVersion,
                broadcastIntervalSec = intervalSec,
                localSteps = if (isFreshSession) 0 else prev.localSteps,
                distanceMeters = if (isFreshSession) 0.0 else maxOf(currentLocalDist, WorkoutDaemonBridge.serverDistanceMeters)
            )
        }
        updateNotification()
    }

    private fun handlePause() {
        if (!isRunning || isPaused) return
        isPaused = true

        flushJob?.cancel()
        flushJob = null

        // Completely unsubscribe GPS (removeUpdates) and step counter to save battery while paused
        locationTracker.stop()
        stepCounterTracker.stop()
        clearBuffer()

        WorkoutDaemonBridge.updateState {
            it.copy(
                running = true,
                paused = true,
                gpsStatusText = "Пауза (GPS отключён)"
            )
        }
        updateNotification()
    }

    private fun handleResume() {
        if (!isRunning || !isPaused) return
        isPaused = false

        val started = startSensors(resetSteps = false)
        if (!started) {
            isPaused = true
            WorkoutDaemonBridge.updateState {
                it.copy(paused = true)
            }
            updateNotification()
            return
        }

        startBatchFlushLoop()

        WorkoutDaemonBridge.updateState {
            it.copy(
                running = true,
                paused = false
            )
        }
        updateNotification()
    }

    private fun handleUpdateConfig(intent: Intent) {
        if (!isRunning) return

        val previousMode = activeGeoMode
        val previousIntervalSec = activeBroadcastIntervalSec
        if (intent.hasExtra(EXTRA_GEO_MODE)) {
            activeGeoMode = runCatching {
                GeoMode.valueOf(intent.getStringExtra(EXTRA_GEO_MODE) ?: activeGeoMode.name)
            }.getOrDefault(activeGeoMode)
        }
        if (intent.hasExtra(EXTRA_SCHEMA_VERSION)) {
            activeSchemaVersion = if (intent.getIntExtra(EXTRA_SCHEMA_VERSION, activeSchemaVersion) <= 1) 1 else 2
        }
        if (intent.hasExtra(EXTRA_BROADCAST_INTERVAL_SEC)) {
            activeBroadcastIntervalSec = SyncMateApi.normalizeBroadcastInterval(
                intent.getIntExtra(EXTRA_BROADCAST_INTERVAL_SEC, activeBroadcastIntervalSec)
            )
        }
        if (intent.hasExtra(EXTRA_DISTANCE_METERS)) {
            val serverDist = intent.getDoubleExtra(EXTRA_DISTANCE_METERS, -1.0)
            if (serverDist >= 0.0) {
                WorkoutDaemonBridge.updateServerDistance(serverDist)
            }
        }
        configureFallbackApi(intent)

        if (!isPaused) {
            if (previousMode != activeGeoMode) {
                startSensors(resetSteps = false)
            } else if (activeGeoMode == GeoMode.REAL_GPS &&
                stepCounterTracker.hasActivityPermission() &&
                !stepCounterTracker.isActive()
            ) {
                // Re-attach hardware step counter if permission was just granted
                stepCounterTracker.start(resetCount = false) { steps ->
                    WorkoutDaemonBridge.updateState { it.copy(localSteps = steps) }
                }
            }
            if (previousIntervalSec != activeBroadcastIntervalSec) {
                startBatchFlushLoop()
            }
        }

        WorkoutDaemonBridge.updateState {
            it.copy(
                geoMode = activeGeoMode,
                schemaVersion = activeSchemaVersion,
                broadcastIntervalSec = activeBroadcastIntervalSec
            )
        }
        updateNotification()
    }

    private fun handleStop(statusOverride: String = "Отключён") {
        stopStatusOverride = statusOverride
        isRunning = false
        isPaused = false
        flushJob?.cancel()
        flushJob = null

        // Guarantee full GPS and hardware sensor release
        locationTracker.stop()
        stepCounterTracker.stop()
        synchronized(bufferLock) {
            pointBuffer.clear()
            localDistanceMeters = 0.0
            lastPointLat = null
            lastPointLon = null
            lastFlushedSteps = 0
        }

        activeRoomId = null

        WorkoutDaemonBridge.updateState {
            DaemonState(
                running = false,
                paused = false,
                roomId = null,
                geoMode = activeGeoMode,
                schemaVersion = activeSchemaVersion,
                broadcastIntervalSec = activeBroadcastIntervalSec,
                localSteps = 0,
                distanceMeters = 0.0,
                gpsStatusText = statusOverride,
                lastLat = locationTracker.getLastLat(),
                lastLon = locationTracker.getLastLon()
            )
        }

        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    private fun startSensors(resetSteps: Boolean): Boolean {
        if (activeGeoMode == GeoMode.REAL_GPS) {
            stepCounterTracker.start(resetCount = resetSteps) { steps ->
                WorkoutDaemonBridge.updateState { it.copy(localSteps = steps) }
            }
        } else {
            stepCounterTracker.stop()
        }

        return locationTracker.start(
            mode = activeGeoMode,
            schemaVersionProvider = { activeSchemaVersion },
            onPoint = { point -> onPointCollected(point) },
            onStatusChanged = { status ->
                WorkoutDaemonBridge.updateState { it.copy(gpsStatusText = status) }
            },
            stepCountProvider = {
                if (activeGeoMode == GeoMode.REAL_GPS) {
                    if (stepCounterTracker.isActive()) stepCounterTracker.getTotalSteps() else null
                } else {
                    locationTracker.getLastSteps()
                }
            }
        )
    }

    private fun onPointCollected(point: TelemetryPointProto) {
        val currentLocalDist = synchronized(bufferLock) {
            val prevLat = lastPointLat
            val prevLon = lastPointLon
            if (prevLat != null && prevLon != null) {
                val delta = haversineMeters(prevLat, prevLon, point.lat, point.lon)
                if (delta.isFinite() && delta in 0.0..150.0) {
                    localDistanceMeters += delta
                }
            }
            lastPointLat = point.lat
            lastPointLon = point.lon
            if (pointBuffer.size >= MAX_BUFFERED_POINTS) {
                pointBuffer.removeAt(0)
            }
            pointBuffer.add(point)
            localDistanceMeters
        }

        val currentSteps = if (point.hasSteps()) point.steps else locationTracker.getLastSteps()
        val effectiveDist = maxOf(currentLocalDist, WorkoutDaemonBridge.serverDistanceMeters)

        WorkoutDaemonBridge.updateState {
            it.copy(
                localSteps = maxOf(it.localSteps, currentSteps),
                distanceMeters = effectiveDist,
                lastLat = point.lat,
                lastLon = point.lon
            )
        }
    }

    /**
     * Flushes buffered points once per `broadcastIntervalSec` so the modem wakes up synchronously
     * with the room's broadcast tick instead of on every individual GPS fix.
     */
    private fun startBatchFlushLoop() {
        flushJob?.cancel()
        flushJob = serviceScope.launch {
            while (isActive && isRunning && !isPaused) {
                val intervalMs = (activeBroadcastIntervalSec.coerceAtLeast(1) * 1000L)
                delay(intervalMs)
                if (!isRunning || isPaused) break

                if (activeGeoMode == GeoMode.REAL_GPS && stepCounterTracker.isActive()) {
                    stepCounterTracker.flush()
                }

                val batch = drainBuffer().toMutableList()
                val roomId = activeRoomId
                if (batch.isNotEmpty()) {
                    val maxStepsInBatch = batch.maxOfOrNull { if (it.hasSteps()) it.steps else 0 } ?: 0
                    synchronized(bufferLock) {
                        lastFlushedSteps = maxOf(lastFlushedSteps, maxStepsInBatch)
                    }
                } else if (activeGeoMode == GeoMode.REAL_GPS && stepCounterTracker.isActive()) {
                    val currentSteps = stepCounterTracker.getTotalSteps()
                    val shouldFlushSteps = synchronized(bufferLock) { currentSteps > lastFlushedSteps }
                    if (shouldFlushSteps) {
                        val coord = synchronized(bufferLock) {
                            val lat = lastPointLat
                            val lon = lastPointLon
                            if (lat != null && lon != null) lat to lon else null
                        } ?: locationTracker.getLastKnownRealCoordinate()
                        if (coord != null) {
                            batch.add(
                                locationTracker.createStationaryStepPoint(
                                    lat = coord.first,
                                    lon = coord.second,
                                    steps = currentSteps,
                                    schemaVersion = activeSchemaVersion
                                )
                            )
                            synchronized(bufferLock) {
                                lastFlushedSteps = maxOf(lastFlushedSteps, currentSteps)
                            }
                        }
                    }
                }
                if (batch.isNotEmpty() && roomId != null) {
                    sendBatchWithFallback(roomId, activeSchemaVersion, batch)
                }
                if (!isRunning || isPaused) break
                updateNotification()
            }
        }
    }

    private suspend fun sendBatchWithFallback(
        roomId: Long,
        schemaVersion: Int,
        batch: List<TelemetryPointProto>
    ) {
        // Primary path: ViewModel's live WebSocket connection
        val sentViaWs = WorkoutDaemonBridge.dispatchBatch(roomId, schemaVersion, batch)
        if (sentViaWs) return

        // Background fallback: when UI/ViewModel is closed, send Protobuf batch via HTTP POST
        val api = WorkoutDaemonBridge.sharedApi ?: fallbackApi ?: return
        try {
            val ack = withContext(Dispatchers.IO) {
                api.ingestTelemetryBatchProto(roomId, schemaVersion, batch)
            }
            if (ack.totalDistanceMeters > 0.0) {
                WorkoutDaemonBridge.updateServerDistance(ack.totalDistanceMeters)
            }
            if (ack.personalFinished) {
                val reason = ack.finishReason
                WorkoutDaemonBridge.onPersonalFinishedFromServer?.invoke(roomId, reason)
                handleStop(statusOverride = "Личный финиш")
            }
        } catch (e: ApiException) {
            when (e.statusCode) {
                401 -> handleStop(statusOverride = "Сессия истекла")
                403, 404 -> handleStop(statusOverride = "Комната недоступна")
                409 -> {
                    if (e.message.contains("пауз", ignoreCase = true)) {
                        handlePause()
                    } else {
                        handleStop(statusOverride = "Тренировка завершена")
                    }
                }
            }
        } catch (_: Exception) {
            // Transient network error: retry on the next tick
        }
    }

    private fun drainBuffer(): List<TelemetryPointProto> = synchronized(bufferLock) {
        if (pointBuffer.isEmpty()) {
            emptyList()
        } else {
            val copy = ArrayList(pointBuffer)
            pointBuffer.clear()
            copy
        }
    }

    private fun clearBuffer() {
        synchronized(bufferLock) {
            pointBuffer.clear()
        }
    }

    private fun configureFallbackApi(intent: Intent) {
        WorkoutDaemonBridge.attachContext(applicationContext)
        val baseUrl = intent.getStringExtra(EXTRA_BASE_URL)
        val accessToken = intent.getStringExtra(EXTRA_ACCESS_TOKEN)
        val existingShared = WorkoutDaemonBridge.sharedApi
        if (existingShared != null) {
            fallbackApi = existingShared
            if (existingShared.getSession() == null && !accessToken.isNullOrBlank()) {
                val refreshToken = intent.getStringExtra(EXTRA_REFRESH_TOKEN) ?: ""
                val userId = intent.getLongExtra(EXTRA_USER_ID, 0L)
                val username = intent.getStringExtra(EXTRA_USERNAME) ?: ""
                if (!baseUrl.isNullOrBlank()) {
                    existingShared.setBaseUrl(baseUrl)
                }
                existingShared.setSession(
                    UserSession(
                        accessToken = accessToken,
                        refreshToken = refreshToken,
                        userId = userId,
                        username = username
                    )
                )
            }
            return
        }

        if (baseUrl.isNullOrBlank() || accessToken.isNullOrBlank()) return

        val refreshToken = intent.getStringExtra(EXTRA_REFRESH_TOKEN) ?: ""
        val userId = intent.getLongExtra(EXTRA_USER_ID, 0L)
        val username = intent.getStringExtra(EXTRA_USERNAME) ?: ""

        val api = WorkoutDaemonBridge.getOrCreateSharedApi(baseUrl)
        api.setBaseUrl(baseUrl)
        api.setSession(
            UserSession(
                accessToken = accessToken,
                refreshToken = refreshToken,
                userId = userId,
                username = username
            )
        )
        fallbackApi = api
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "SyncMate Тренировка",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Постоянное уведомление активного GPS-трекинга SyncMate"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val state = WorkoutDaemonBridge.state.value
        val currentLocalDist = synchronized(bufferLock) { localDistanceMeters }
        val distMeters = maxOf(state.distanceMeters, currentLocalDist, WorkoutDaemonBridge.serverDistanceMeters)
        val kmFormatted = String.format(Locale.US, "%.2f", distMeters / 1000.0)
        val steps = state.localSteps
        val label = if (isPaused) "Пауза" else "Тренировка"
        val text = "SyncMate • $label • $kmFormatted км • Шаги: $steps"

        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = if (launchIntent != null) {
            PendingIntent.getActivity(
                this,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            null
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("SyncMate • $label")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .apply {
                if (pendingIntent != null) {
                    setContentIntent(pendingIntent)
                }
            }
            .build()
    }

    private fun updateNotification() {
        if (!isRunning) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            manager.notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun startForegroundSafely(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: SecurityException) {
            // On Android 14+ (API 34+), FOREGROUND_SERVICE_TYPE_LOCATION requires runtime location permission.
            // In MOCK_SIMULATOR mode without location permission, keep running without crashing the app.
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        isRunning = false
        isPaused = false
        flushJob?.cancel()
        flushJob = null
        locationTracker.stop()
        stepCounterTracker.stop()
        synchronized(bufferLock) {
            pointBuffer.clear()
            localDistanceMeters = 0.0
            lastPointLat = null
            lastPointLon = null
            lastFlushedSteps = 0
        }
        activeRoomId = null
        serviceScope.cancel()
        try {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        val finalStatus = stopStatusOverride ?: "Отключён"
        WorkoutDaemonBridge.updateState {
            DaemonState(
                running = false,
                paused = false,
                roomId = null,
                geoMode = activeGeoMode,
                schemaVersion = activeSchemaVersion,
                broadcastIntervalSec = activeBroadcastIntervalSec,
                localSteps = 0,
                distanceMeters = 0.0,
                gpsStatusText = finalStatus,
                lastLat = locationTracker.getLastLat(),
                lastLon = locationTracker.getLastLon()
            )
        }
        super.onDestroy()
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
    }

    companion object {
        const val CHANNEL_ID = "syncmate_workout"
        const val NOTIFICATION_ID = 4102

        const val ACTION_START = "com.syncmate.mobile.service.ACTION_START"
        const val ACTION_PAUSE = "com.syncmate.mobile.service.ACTION_PAUSE"
        const val ACTION_RESUME = "com.syncmate.mobile.service.ACTION_RESUME"
        const val ACTION_UPDATE_CONFIG = "com.syncmate.mobile.service.ACTION_UPDATE_CONFIG"
        const val ACTION_STOP = "com.syncmate.mobile.service.ACTION_STOP"

        const val EXTRA_ROOM_ID = "extra_room_id"
        const val EXTRA_GEO_MODE = "extra_geo_mode"
        const val EXTRA_SCHEMA_VERSION = "extra_schema_version"
        const val EXTRA_BROADCAST_INTERVAL_SEC = "extra_broadcast_interval_sec"
        const val EXTRA_DISTANCE_METERS = "extra_distance_meters"
        const val EXTRA_BASE_URL = "extra_base_url"
        const val EXTRA_ACCESS_TOKEN = "extra_access_token"
        const val EXTRA_REFRESH_TOKEN = "extra_refresh_token"
        const val EXTRA_USER_ID = "extra_user_id"
        const val EXTRA_USERNAME = "extra_username"
        const val EXTRA_STARTED_FOREGROUND = "extra_started_foreground"

        private const val MAX_BUFFERED_POINTS = 100

        fun startService(
            context: Context,
            roomId: Long,
            geoMode: GeoMode,
            schemaVersion: Int,
            broadcastIntervalSec: Int,
            baseUrl: String,
            session: UserSession?,
            hasLocationPermission: Boolean
        ) {
            val useForeground = hasLocationPermission || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            val intent = Intent(context, WorkoutTrackingService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_ROOM_ID, roomId)
                putExtra(EXTRA_GEO_MODE, geoMode.name)
                putExtra(EXTRA_SCHEMA_VERSION, schemaVersion)
                putExtra(EXTRA_BROADCAST_INTERVAL_SEC, broadcastIntervalSec)
                putExtra(EXTRA_BASE_URL, baseUrl)
                putExtra(EXTRA_STARTED_FOREGROUND, useForeground)
                if (session != null) {
                    putExtra(EXTRA_ACCESS_TOKEN, session.accessToken)
                    putExtra(EXTRA_REFRESH_TOKEN, session.refreshToken)
                    putExtra(EXTRA_USER_ID, session.userId)
                    putExtra(EXTRA_USERNAME, session.username)
                }
            }
            try {
                if (useForeground) {
                    ContextCompat.startForegroundService(context, intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
                intent.putExtra(EXTRA_STARTED_FOREGROUND, false)
                runCatching { context.startService(intent) }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, WorkoutTrackingService::class.java)
            runCatching { context.stopService(intent) }
        }

        fun sendAction(context: Context, action: String) {
            if (action == ACTION_STOP) {
                stop(context)
                return
            }
            val intent = Intent(context, WorkoutTrackingService::class.java).apply {
                this.action = action
            }
            runCatching { context.startService(intent) }
        }

        fun updateConfig(
            context: Context,
            geoMode: GeoMode? = null,
            schemaVersion: Int? = null,
            broadcastIntervalSec: Int? = null,
            distanceMeters: Double? = null
        ) {
            val intent = Intent(context, WorkoutTrackingService::class.java).apply {
                action = ACTION_UPDATE_CONFIG
                if (geoMode != null) putExtra(EXTRA_GEO_MODE, geoMode.name)
                if (schemaVersion != null) putExtra(EXTRA_SCHEMA_VERSION, schemaVersion)
                if (broadcastIntervalSec != null) putExtra(EXTRA_BROADCAST_INTERVAL_SEC, broadcastIntervalSec)
                if (distanceMeters != null) putExtra(EXTRA_DISTANCE_METERS, distanceMeters)
            }
            runCatching { context.startService(intent) }
        }
    }
}
