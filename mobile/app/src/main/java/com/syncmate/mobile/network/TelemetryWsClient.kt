package com.syncmate.mobile.network

import com.syncmate.mobile.model.ActivityType
import com.syncmate.mobile.model.GoalType
import com.syncmate.mobile.model.ParticipantTelemetry
import com.syncmate.mobile.model.RoomMode
import com.syncmate.mobile.model.RoomTelemetrySnapshot
import com.syncmate.mobile.model.TrackPoint
import com.syncmate.telemetry.proto.ParticipantSnapshotProto
import com.syncmate.telemetry.proto.RoomSnapshotProto
import com.syncmate.telemetry.proto.TelemetryAckProto
import com.syncmate.telemetry.proto.TelemetryBatchProto
import com.syncmate.telemetry.proto.TelemetryPointProto
import com.syncmate.telemetry.proto.WsClientEnvelope
import com.syncmate.telemetry.proto.WsServerEnvelope
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.util.concurrent.TimeUnit

interface TelemetryWsListener {
    fun onConnected() {}
    fun onDisconnected(reason: String) {}
    fun onSnapshot(snapshot: RoomTelemetrySnapshot) {}
    fun onAck(ack: TelemetryAckProto) {}
    fun onRoomStatus(status: String) {}
    fun onPong(pongMs: Long) {}
    fun onError(errorCode: String, message: String) {}
}

class TelemetryWsClient(
    private val httpClient: OkHttpClient = defaultWsClient()
) {
    private val lock = Any()

    @Volatile
    private var activeSocket: WebSocket? = null

    @Volatile
    private var connected: Boolean = false

    fun isConnected(): Boolean = connected

    fun connect(
        baseUrl: String,
        roomId: Long,
        accessToken: String,
        listener: TelemetryWsListener
    ) {
        disconnect()

        val wsUrl = SyncMateApi.buildWsRoomUrl(baseUrl, roomId)
        val request = Request.Builder()
            .url(wsUrl)
            .header("Authorization", "Bearer $accessToken")
            .build()

        val wsListener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val isCurrent = synchronized(lock) {
                    if (activeSocket !== webSocket) {
                        false
                    } else {
                        connected = true
                        true
                    }
                }
                if (!isCurrent) {
                    webSocket.close(1000, "Superseded")
                    return
                }
                listener.onConnected()
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val isCurrent = synchronized(lock) { activeSocket === webSocket }
                if (!isCurrent) return
                try {
                    val envelope = WsServerEnvelope.parseFrom(bytes.toByteArray())
                    handleServerEnvelope(envelope, listener)
                } catch (e: Exception) {
                    listener.onError("PROTO_DECODE_ERROR", e.message ?: "Failed to decode WS frame")
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                val isCurrent = synchronized(lock) {
                    if (activeSocket !== webSocket) {
                        false
                    } else {
                        connected = false
                        activeSocket = null
                        true
                    }
                }
                if (!isCurrent) return
                listener.onDisconnected(reason.ifBlank { "Closed ($code)" })
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val isCurrent = synchronized(lock) {
                    if (activeSocket !== webSocket) {
                        false
                    } else {
                        connected = false
                        activeSocket = null
                        true
                    }
                }
                if (!isCurrent) return
                val detail = response?.let { "HTTP ${it.code}: ${t.message}" } ?: (t.message ?: "WebSocket failure")
                listener.onError("WS_FAILURE", detail)
                listener.onDisconnected(detail)
            }
        }

        synchronized(lock) {
            activeSocket = httpClient.newWebSocket(request, wsListener)
        }
    }

    fun disconnect() {
        val socketToClose: WebSocket?
        synchronized(lock) {
            socketToClose = activeSocket
            activeSocket = null
            connected = false
        }
        socketToClose?.close(1000, "Client disconnect")
    }

    fun sendTelemetryBatch(schemaVersion: Int, points: List<TelemetryPointProto>): Boolean {
        if (points.isEmpty()) return false
        val batch = TelemetryBatchProto.newBuilder()
            .setSchemaVersion(schemaVersion.coerceIn(1, 2))
            .addAllPoints(points)
            .build()
        val envelope = WsClientEnvelope.newBuilder()
            .setTelemetryBatch(batch)
            .build()
        return sendEnvelope(envelope)
    }

    fun sendPing(timestampMs: Long = System.currentTimeMillis()): Boolean {
        val envelope = WsClientEnvelope.newBuilder()
            .setPingMs(timestampMs)
            .build()
        return sendEnvelope(envelope)
    }

    fun sendEnvelope(envelope: WsClientEnvelope): Boolean {
        val socket = activeSocket ?: return false
        if (!connected) return false
        val bytes = envelope.toByteArray()
        return socket.send(ByteString.of(*bytes))
    }

    private fun handleServerEnvelope(envelope: WsServerEnvelope, listener: TelemetryWsListener) {
        when (envelope.payloadCase) {
            WsServerEnvelope.PayloadCase.ROOM_SNAPSHOT -> {
                listener.onSnapshot(envelope.roomSnapshot.toModel())
            }
            WsServerEnvelope.PayloadCase.TELEMETRY_ACK -> {
                listener.onAck(envelope.telemetryAck)
            }
            WsServerEnvelope.PayloadCase.ERROR -> {
                val err = envelope.error
                listener.onError(err.errorCode, err.message)
            }
            WsServerEnvelope.PayloadCase.PONG_MS -> {
                listener.onPong(envelope.pongMs)
            }
            WsServerEnvelope.PayloadCase.ROOM_STATUS -> {
                listener.onRoomStatus(envelope.roomStatus)
            }
            WsServerEnvelope.PayloadCase.PAYLOAD_NOT_SET, null -> Unit
        }
    }

    companion object {
        fun defaultWsClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }
}

fun RoomSnapshotProto.toModel(): RoomTelemetrySnapshot = RoomTelemetrySnapshot(
    roomId = roomId,
    serverTimeMs = serverTimeMs,
    broadcastIntervalSec = broadcastIntervalSec,
    roomStatus = roomStatus,
    participants = participantsList.map { it.toModel() },
    roomMode = runCatching { RoomMode.valueOf(roomMode) }.getOrDefault(RoomMode.NORMAL),
    activityType = ActivityType.fromRaw(activityType),
    goalType = runCatching { GoalType.valueOf(goalType) }.getOrDefault(GoalType.NONE),
    goalValue = goalValue,
    startedAtMs = startedAtMs,
    finishedAtMs = finishedAtMs
)

fun ParticipantSnapshotProto.toModel(): ParticipantTelemetry = ParticipantTelemetry(
    userId = userId,
    username = username,
    displayName = displayName.takeIf { it.isNotBlank() },
    avatarColor = avatarColor.takeIf { it.isNotBlank() } ?: "#22C55E",
    hasPosition = hasPosition,
    lastLat = lastLat,
    lastLon = lastLon,
    totalDistanceMeters = totalDistanceMeters,
    currentSpeedMps = currentSpeedMps,
    avgSpeedMps = avgSpeedMps,
    lastHeartRate = if (hasLastHeartRate()) lastHeartRate else null,
    acceptedPoints = acceptedPoints,
    rejectedPoints = rejectedPoints,
    lastPointAtMs = lastPointAtMs,
    track = trackList.map {
        TrackPoint(
            lat = it.lat,
            lon = it.lon,
            timestampMs = it.timestampMs,
            altitudeM = if (it.hasAltitudeM()) it.altitudeM else null,
            breakBefore = it.breakBefore
        )
    },
    elevationGainMeters = elevationGainMeters,
    elevationLossMeters = elevationLossMeters,
    caloriesBurned = caloriesBurned,
    totalSteps = totalSteps,
    cadenceSpm = cadenceSpm,
    isPaused = isPaused,
    personalFinished = personalFinished,
    personalFinishedAtMs = personalFinishedAtMs,
    activeDurationSec = activeDurationSec,
    finishReason = finishReason,
    weatherTempC = if (hasWeatherTempC()) weatherTempC else null,
    weatherWindMps = if (hasWeatherWindMps()) weatherWindMps else null,
    weatherCode = if (hasWeatherCode()) weatherCode else null,
    weatherSummary = weatherSummary,
    suspiciousActivity = suspiciousActivity
)
