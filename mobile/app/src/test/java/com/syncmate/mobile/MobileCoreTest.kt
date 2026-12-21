package com.syncmate.mobile

import com.syncmate.mobile.geo.KalmanLocationFilter
import com.syncmate.mobile.geo.LocationTracker
import com.syncmate.mobile.geo.StepCounterTracker
import com.syncmate.mobile.model.ActivityType
import com.syncmate.mobile.model.GoalType
import com.syncmate.mobile.model.ParticipantTelemetry
import com.syncmate.mobile.model.RoomMode
import com.syncmate.mobile.model.RoomStatus
import com.syncmate.mobile.model.UserSession
import com.syncmate.mobile.network.SyncMateApi
import com.syncmate.mobile.network.toModel
import com.syncmate.mobile.service.DaemonState
import com.syncmate.mobile.service.WorkoutDaemonBridge
import com.syncmate.mobile.ui.components.computePersonalElapsedSec
import com.syncmate.mobile.ui.components.formatPaceValue
import com.syncmate.telemetry.proto.ParticipantSnapshotProto
import com.syncmate.telemetry.proto.RoomSnapshotProto
import com.syncmate.telemetry.proto.TelemetryAckProto
import com.syncmate.telemetry.proto.TelemetryBatchProto
import com.syncmate.telemetry.proto.TelemetryPointProto
import com.syncmate.telemetry.proto.TrackCoordProto
import com.syncmate.telemetry.proto.WsClientEnvelope
import com.syncmate.telemetry.proto.WsServerEnvelope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class MobileCoreTest {
    @Test
    fun largeGpsJumpDoesNotProduceIntermediatePositions() {
        val filter = KalmanLocationFilter()
        filter.process(55.0, 37.0, 4f, 1000)
        val jump = filter.process(55.1, 37.0, 4f, 2000)!!
        assertEquals(55.1, jump.lat, 1e-8)
        val next = filter.process(55.10003, 37.0, 4f, 3000)!!
        assertTrue(next.lat in 55.1..55.10003)
        assertEquals(55.0, filter.process(55.0, 37.0, 4f, 4000)!!.lat, 1e-8)
    }


    @Test
    fun normalizeBaseUrl_handlesSchemesSlashesAndApiPrefix() {
        assertEquals("https://syncmate.technocat.cc/api/v1", SyncMateApi.normalizeBaseUrl(""))
        assertEquals("https://syncmate.technocat.cc/api/v1", SyncMateApi.normalizeBaseUrl("   "))
        assertEquals("http://192.168.1.10:8080/api/v1", SyncMateApi.normalizeBaseUrl("192.168.1.10:8080"))
        assertEquals("http://192.168.1.10:8080/api/v1", SyncMateApi.normalizeBaseUrl("http://192.168.1.10:8080/"))
        assertEquals("https://syncmate.app/api/v1", SyncMateApi.normalizeBaseUrl("https://syncmate.app/api/v1/"))
        assertEquals("https://syncmate.app/api/v1", SyncMateApi.normalizeBaseUrl("https://syncmate.app"))
        assertEquals("http://127.0.0.1:18080/api/v1", SyncMateApi.normalizeBaseUrl("http://127.0.0.1:18080/API/V1/"))
    }

    @Test
    fun buildWsRoomUrl_convertsHttpAndHttpsProperly() {
        assertEquals(
            "ws://10.0.2.2:8080/ws/rooms/42",
            SyncMateApi.buildWsRoomUrl("http://10.0.2.2:8080/api/v1", 42L)
        )
        assertEquals(
            "wss://syncmate.app/ws/rooms/7",
            SyncMateApi.buildWsRoomUrl("https://syncmate.app/api/v1/", 7L)
        )
        assertEquals(
            "ws://192.168.0.5:8080/ws/rooms/99",
            SyncMateApi.buildWsRoomUrl("192.168.0.5:8080", 99L)
        )
    }

    @Test
    fun broadcastIntervalValidation_allowsOnly1_2_5_10() {
        for (valid in listOf(1, 2, 5, 10)) {
            assertEquals(valid, SyncMateApi.validateBroadcastInterval(valid))
        }
        for (invalid in listOf(0, -1, 3, 4, 6, 15, 30)) {
            try {
                SyncMateApi.validateBroadcastInterval(invalid)
                fail("Expected IllegalArgumentException for interval=$invalid")
            } catch (_: IllegalArgumentException) {
            }
        }
        assertEquals(2, SyncMateApi.normalizeBroadcastInterval(3))
        assertEquals(5, SyncMateApi.normalizeBroadcastInterval(4))
        assertEquals(10, SyncMateApi.normalizeBroadcastInterval(30))
        assertEquals(1, SyncMateApi.normalizeBroadcastInterval(0))
    }

    @Test
    fun kalmanLocationFilter_rejectsHighAccuracyAfterFirstPointAndSmoothsZigzag() {
        val filter = KalmanLocationFilter()
        assertFalse(filter.isInitialized())

        // 1. First point accepted even with accuracy > 25m
        val first = filter.process(55.7158, 37.5537, accuracyM = 40f, timestampMs = 1_000L)
        assertNotNull("First point must initialize filter even with coarse accuracy", first)
        assertTrue(filter.isInitialized())
        assertEquals(55.7158, first!!.lat, 1e-6)
        assertEquals(37.5537, first.lon, 1e-6)

        // 2. Subsequent points with accuracy > 25m must be rejected
        val noisy = filter.process(55.7165, 37.5550, accuracyM = 25.1f, timestampMs = 2_000L)
        assertNull("Point with accuracy > 25m must be rejected", noisy)

        val noisy2 = filter.process(55.7170, 37.5560, accuracyM = 60f, timestampMs = 3_000L)
        assertNull("Point with accuracy 60m must be rejected", noisy2)

        // 2b. Invalid accuracy (negative/NaN/Infinite) and stale timestamps must be rejected
        assertNull(filter.process(55.7160, 37.5540, accuracyM = -1f, timestampMs = 2_000L))
        assertNull(filter.process(55.7160, 37.5540, accuracyM = Float.NaN, timestampMs = 2_000L))
        assertNull(filter.process(55.7160, 37.5540, accuracyM = Float.POSITIVE_INFINITY, timestampMs = 2_000L))
        assertNull("Duplicate timestamp must be rejected", filter.process(55.7160, 37.5540, accuracyM = 5f, timestampMs = 1_000L))
        assertNull("Out-of-order timestamp must be rejected", filter.process(55.7160, 37.5540, accuracyM = 5f, timestampMs = 500L))

        // 3. Reset clears state
        filter.reset()
        assertFalse(filter.isInitialized())

        // 4. Zigzag smoothing along a straight northward path (true lon = 37.5537)
        val trueLon = 37.5537
        val zigzagOffsetDeg = 0.00012 // ~7.5m lateral jitter
        var rawLateralErrorSum = 0.0
        var filteredLateralErrorSum = 0.0
        val steps = 20

        for (i in 0 until steps) {
            val trueLat = 55.7158 + i * (3.2 / LocationTracker.METERS_PER_DEGREE_LAT)
            val sign = if (i % 2 == 0) 1.0 else -1.0
            val noisyLon = trueLon + sign * zigzagOffsetDeg
            val filtered = filter.process(
                lat = trueLat,
                lon = noisyLon,
                accuracyM = 12f,
                timestampMs = 10_000L + i * 1_000L
            )
            assertNotNull(filtered)
            if (i >= 3) {
                rawLateralErrorSum += abs(noisyLon - trueLon)
                filteredLateralErrorSum += abs(filtered!!.lon - trueLon)
            }
        }

        assertTrue(
            "Expected Kalman filter to significantly reduce zigzag error (raw=$rawLateralErrorSum, filtered=$filteredLateralErrorSum)",
            filteredLateralErrorSum < rawLateralErrorSum * 0.65
        )
    }

    @Test
    fun stepCounterTracker_handlesNullContextSafely() {
        val tracker = StepCounterTracker(context = null)
        assertFalse(tracker.hasActivityPermission())
        assertFalse(tracker.isSensorAvailable())
        assertFalse(tracker.isActive())
        assertFalse(tracker.start())
        assertFalse(tracker.isActive())
        assertFalse(tracker.flush())
        assertEquals(2_500_000L, StepCounterTracker.MAX_REPORT_LATENCY_US)
        assertEquals(0, tracker.getTotalSteps())
        tracker.stop()
        tracker.reset()
    }

    @Test
    fun workoutDaemonBridge_sharesSingleApiInstanceAndSession() {
        WorkoutDaemonBridge.sharedApi = null
        WorkoutDaemonBridge.lastActiveSession = null
        WorkoutDaemonBridge.onSessionChanged = null

        val apiA = WorkoutDaemonBridge.getOrCreateSharedApi("http://127.0.0.1:8080/api/v1")
        val apiB = WorkoutDaemonBridge.getOrCreateSharedApi("http://10.0.2.2:8080/api/v1")
        assertTrue("Expected shared SyncMateApi singleton", apiA === apiB)

        val session = UserSession(
            accessToken = "acc-1",
            refreshToken = "ref-1",
            userId = 42L,
            username = "runner42"
        )
        var notified: UserSession? = null
        WorkoutDaemonBridge.onSessionChanged = { notified = it }
        apiA.setSession(session)

        assertEquals(session, WorkoutDaemonBridge.lastActiveSession)
        assertEquals(session, notified)
        assertEquals(session, apiB.getSession())

        apiB.clearSession()
        assertNull(WorkoutDaemonBridge.lastActiveSession)
        assertNull(notified)
        WorkoutDaemonBridge.onSessionChanged = null
        WorkoutDaemonBridge.sharedApi = null
    }

    @Test
    fun protobuf_wsClientAndServerEnvelopes_v3RoundTrip() {
        val point = TelemetryPointProto.newBuilder()
            .setLat(55.7158)
            .setLon(37.5537)
            .setTimestampMs(1_700_000_000_000L)
            .setSpeedMps(3.25f)
            .setHeartRate(156)
            .setAltitudeM(148.5f)
            .setSteps(420)
            .setAccuracyM(4.5f)
            .build()

        val clientEnvelope = WsClientEnvelope.newBuilder()
            .setTelemetryBatch(
                TelemetryBatchProto.newBuilder()
                    .setSchemaVersion(2)
                    .addPoints(point)
                    .build()
            )
            .build()

        val decodedClient = WsClientEnvelope.parseFrom(clientEnvelope.toByteArray())
        assertEquals(WsClientEnvelope.PayloadCase.TELEMETRY_BATCH, decodedClient.payloadCase)
        assertEquals(2, decodedClient.telemetryBatch.schemaVersion)
        assertEquals(1, decodedClient.telemetryBatch.pointsCount)
        val decodedPt = decodedClient.telemetryBatch.getPoints(0)
        assertEquals(55.7158, decodedPt.lat, 1e-6)
        assertEquals(3.25f, decodedPt.speedMps, 1e-4f)
        assertEquals(156, decodedPt.heartRate)
        assertTrue(decodedPt.hasAltitudeM())
        assertEquals(148.5f, decodedPt.altitudeM, 1e-3f)
        assertTrue(decodedPt.hasSteps())
        assertEquals(420, decodedPt.steps)
        assertTrue(decodedPt.hasAccuracyM())
        assertEquals(4.5f, decodedPt.accuracyM, 1e-3f)

        val snapshotProto = RoomSnapshotProto.newBuilder()
            .setRoomId(12L)
            .setServerTimeMs(1_700_000_005_000L)
            .setBroadcastIntervalSec(5)
            .setRoomStatus("TRAINING")
            .setRoomMode("MARATHON")
            .setGoalType("DISTANCE_METERS")
            .setGoalValue(5000.0)
            .setStartedAtMs(1_700_000_000_000L)
            .setFinishedAtMs(0L)
            .addParticipants(
                ParticipantSnapshotProto.newBuilder()
                    .setUserId(101L)
                    .setUsername("runner1")
                    .setDisplayName("Алексей")
                    .setAvatarColor("#22C55E")
                    .setHasPosition(true)
                    .setLastLat(55.7160)
                    .setLastLon(37.5540)
                    .setTotalDistanceMeters(1250.5)
                    .setCurrentSpeedMps(3.3f)
                    .setAvgSpeedMps(3.1f)
                    .setLastHeartRate(158)
                    .setAcceptedPoints(20)
                    .setRejectedPoints(1)
                    .setLastPointAtMs(1_700_000_004_000L)
                    .addTrack(
                        TrackCoordProto.newBuilder().setBreakBefore(true)
                            .setLat(55.7158)
                            .setLon(37.5537)
                            .setTimestampMs(1_700_000_000_000L)
                            .setAltitudeM(142.0f)
                            .build()
                    )
                    .setElevationGainMeters(32.4)
                    .setElevationLossMeters(14.2)
                    .setCaloriesBurned(98.6)
                    .setTotalSteps(1500)
                    .setCadenceSpm(172)
                    .setIsPaused(true)
                    .setPersonalFinished(true)
                    .setPersonalFinishedAtMs(1_700_000_004_500L)
                    .setActiveDurationSec(380L)
                    .setFinishReason("GOAL_REACHED")
                    .setWeatherTempC(18.5f)
                    .setWeatherWindMps(3.4f)
                    .setWeatherCode(2)
                    .setWeatherSummary("Переменная облачность")
                    .setSuspiciousActivity(true)
                    .build()
            )
            .build()

        val serverEnvelope = WsServerEnvelope.newBuilder()
            .setRoomSnapshot(snapshotProto)
            .build()

        val decodedServer = WsServerEnvelope.parseFrom(serverEnvelope.toByteArray())
        assertEquals(WsServerEnvelope.PayloadCase.ROOM_SNAPSHOT, decodedServer.payloadCase)

        val model = decodedServer.roomSnapshot.toModel()
        assertEquals(12L, model.roomId)
        assertEquals(5, model.broadcastIntervalSec)
        assertEquals("TRAINING", model.roomStatus)
        assertEquals(RoomMode.MARATHON, model.roomMode)
        assertEquals(GoalType.DISTANCE_METERS, model.goalType)
        assertEquals(5000.0, model.goalValue, 1e-4)
        assertEquals(1_700_000_000_000L, model.startedAtMs)
        assertEquals(0L, model.finishedAtMs)
        assertEquals(1, model.participants.size)

        val p = model.participants.first()
        assertEquals(101L, p.userId)
        assertEquals("Алексей", p.effectiveName())
        assertEquals(1250.5, p.totalDistanceMeters, 1e-4)
        assertEquals(158, p.lastHeartRate)
        assertEquals(1, p.rejectedPoints)
        assertEquals(1, p.track.size)
        assertTrue(p.track.first().breakBefore)
        assertEquals(142.0f, p.track.first().altitudeM!!, 1e-3f)
        assertEquals(32.4, p.elevationGainMeters, 1e-4)
        assertEquals(14.2, p.elevationLossMeters, 1e-4)
        assertEquals(98.6, p.caloriesBurned, 1e-4)
        assertEquals(1500, p.totalSteps)
        assertEquals(172, p.cadenceSpm)
        assertTrue(p.isPaused)
        assertTrue(p.personalFinished)
        assertEquals(1_700_000_004_500L, p.personalFinishedAtMs)
        assertEquals(380L, p.activeDurationSec)
        assertEquals("GOAL_REACHED", p.finishReason)
        assertEquals(18.5f, p.weatherTempC!!, 1e-3f)
        assertEquals(3.4f, p.weatherWindMps!!, 1e-3f)
        assertEquals(2, p.weatherCode)
        assertEquals("Переменная облачность", p.weatherSummary)
        assertTrue(p.suspiciousActivity)

        val ackEnvelope = WsServerEnvelope.newBuilder()
            .setTelemetryAck(
                TelemetryAckProto.newBuilder()
                    .setAcceptedCount(2)
                    .setRejectedCount(1)
                    .setTotalDistanceMeters(1250.5)
                    .setCurrentSpeedMps(3.2f)
                    .setAvgSpeedMps(3.1f)
                    .setElevationGainMeters(32.4)
                    .setCaloriesBurned(98.6)
                    .setTotalSteps(1500)
                    .setPersonalFinished(true)
                    .setFinishReason("GOAL_REACHED")
                    .build()
            )
            .build()
        val decodedAck = WsServerEnvelope.parseFrom(ackEnvelope.toByteArray())
        assertEquals(WsServerEnvelope.PayloadCase.TELEMETRY_ACK, decodedAck.payloadCase)
        assertEquals(1, decodedAck.telemetryAck.rejectedCount)
        assertEquals(32.4, decodedAck.telemetryAck.elevationGainMeters, 1e-4)
        assertEquals(98.6, decodedAck.telemetryAck.caloriesBurned, 1e-4)
        assertEquals(1500, decodedAck.telemetryAck.totalSteps)
        assertTrue(decodedAck.telemetryAck.personalFinished)
        assertEquals("GOAL_REACHED", decodedAck.telemetryAck.finishReason)
    }

    @Test
    fun syncMateApi_updatedSignaturesAndPersonalLifecycleEndpoints() {
        val server = MockWebServer()
        server.start()
        try {
            val api = SyncMateApi(initialBaseUrl = server.url("/api/v1").toString())
            api.setSession(
                UserSession(
                    accessToken = "tok-123",
                    refreshToken = "ref-456",
                    userId = 7L,
                    username = "runner7"
                )
            )

            // 1. updateMyProfile with weightKg
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """{"id":7,"username":"runner7","displayName":"Макс","bio":"Марафонец","avatarColor":"#22C55E","favoriteActivity":"Бег","weightKg":78.5}"""
                    )
            )
            val profile = api.updateMyProfile("Макс", "Марафонец", "#22C55E", "Бег", weightKg = 78.5)
            assertEquals(78.5, profile.weightKg, 1e-4)
            val profileReq = server.takeRequest()
            assertEquals("PUT", profileReq.method)
            assertEquals("/api/v1/users/me", profileReq.path)
            assertTrue(profileReq.body.readUtf8().contains("\"weightKg\":78.5"))

            // 2. createRoom with roomMode, goalType, goalValue, goalLat, goalLon
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """{"id":55,"title":"Марафон","inviteCode":"PUB-1234","status":"WAITING","goal":"5 км","roomMode":"MARATHON","goalType":"DISTANCE_METERS","goalValue":5000.0,"goalLat":55.71,"goalLon":37.55,"isPublic":true,"entryClosed":false,"broadcastIntervalSec":5,"ownerId":7,"ownerUsername":"runner7"}"""
                    )
            )
            val room = api.createRoom(
                title = "Марафон",
                goal = "5 км",
                isPublic = true,
                broadcastIntervalSec = 5,
                roomMode = RoomMode.MARATHON,
                goalType = GoalType.DISTANCE_METERS,
                goalValue = 5000.0,
                goalLat = 55.71,
                goalLon = 37.55
            )
            assertEquals(RoomMode.MARATHON, room.roomMode)
            assertEquals(GoalType.DISTANCE_METERS, room.goalType)
            assertEquals(5000.0, room.goalValue!!, 1e-4)
            assertEquals(55.71, room.goalLat!!, 1e-4)
            assertEquals(37.55, room.goalLon!!, 1e-4)
            assertEquals(5, room.broadcastIntervalSec)
            val createReq = server.takeRequest()
            val createBody = createReq.body.readUtf8()
            assertTrue(createBody.contains("\"roomMode\":\"MARATHON\""))
            assertTrue(createBody.contains("\"goalType\":\"DISTANCE_METERS\""))
            assertTrue(createBody.contains("\"goalValue\":5000.0"))

            // 3. updateGoal with goalType & goalValue
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody(
                        """{"id":55,"title":"Марафон","inviteCode":"PUB-1234","status":"WAITING","goal":"400 ккал","roomMode":"MARATHON","goalType":"CALORIES","goalValue":400.0,"isPublic":true,"entryClosed":false,"broadcastIntervalSec":5,"ownerId":7,"ownerUsername":"runner7"}"""
                    )
            )
            val updatedGoalRoom = api.updateGoal(55L, "400 ккал", GoalType.CALORIES, 400.0)
            assertEquals(GoalType.CALORIES, updatedGoalRoom.goalType)
            assertEquals(400.0, updatedGoalRoom.goalValue!!, 1e-4)
            val goalReq = server.takeRequest()
            assertEquals("PUT", goalReq.method)
            assertEquals("/api/v1/rooms/55/goal", goalReq.path)

            // 4. pausePersonal / resumePersonal / finishPersonal
            server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
            server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
            server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))

            api.pausePersonal(55L)
            api.resumePersonal(55L)
            api.finishPersonal(55L)

            val pauseReq = server.takeRequest()
            assertEquals("POST", pauseReq.method)
            assertEquals("/api/v1/rooms/55/telemetry/pause", pauseReq.path)

            val resumeReq = server.takeRequest()
            assertEquals("POST", resumeReq.method)
            assertEquals("/api/v1/rooms/55/telemetry/resume", resumeReq.path)

            val finishReq = server.takeRequest()
            assertEquals("POST", finishReq.method)
            assertEquals("/api/v1/rooms/55/telemetry/finish-personal", finishReq.path)

            // 5. sendChatMessage sends & parses clientMessageId (idempotent retry support)
            server.enqueue(
                MockResponse()
                    .setResponseCode(201)
                    .setBody(
                        """{"id":901,"roomId":55,"senderId":7,"senderUsername":"runner7","content":"Привет","clientMessageId":"cid-abc-123","createdAt":"2026-12-21T12:00:00Z"}"""
                    )
            )
            val sentMsg = api.sendChatMessage(55L, "Привет", "cid-abc-123")
            assertEquals(901L, sentMsg.id)
            assertEquals("cid-abc-123", sentMsg.clientMessageId)
            val chatReq = server.takeRequest()
            assertEquals("POST", chatReq.method)
            assertEquals("/api/v1/rooms/55/messages", chatReq.path)
            assertTrue(chatReq.body.readUtf8().contains("\"clientMessageId\":\"cid-abc-123\""))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun personalClockFreezesOnPauseAndPaceHasNoInlineUnits() {
        val t0 = 1_700_000_000_000L
        val pausedZero = ParticipantTelemetry(userId = 1L, username = "u", acceptedPoints = 0, activeDurationSec = 0L, isPaused = true)
        assertEquals(0L, computePersonalElapsedSec(RoomStatus.TRAINING, pausedZero, t0, t0 + 15_000L))

        val pausedAt40 = ParticipantTelemetry(userId = 1L, username = "u", acceptedPoints = 5, activeDurationSec = 40L, isPaused = true)
        assertEquals(40L, computePersonalElapsedSec(RoomStatus.TRAINING, pausedAt40, t0, t0 + 20_000L))

        val running = ParticipantTelemetry(userId = 1L, username = "u", acceptedPoints = 5, activeDurationSec = 40L, isPaused = false)
        assertEquals(45L, computePersonalElapsedSec(RoomStatus.TRAINING, running, t0, t0 + 5_000L))

        val finished = ParticipantTelemetry(userId = 1L, username = "u", acceptedPoints = 5, activeDurationSec = 45L, personalFinished = true)
        assertEquals(45L, computePersonalElapsedSec(RoomStatus.TRAINING, finished, t0, t0 + 60_000L))

        assertEquals("—", formatPaceValue(0f))
        assertEquals("10:30", formatPaceValue((1000.0 / 630.0).toFloat()))
    }

    @Test
    fun daemonStateExposesFinishPendingUploadAndSensorInitFailed() {
        val pending = DaemonState(running = true, finishPendingUpload = true, offlinePoints = 4)
        assertTrue(pending.running)
        assertTrue(pending.finishPendingUpload)
        assertEquals(4, pending.offlinePoints)

        val failed = DaemonState(running = false, sensorInitFailed = true)
        assertFalse(failed.running)
        assertTrue(failed.sensorInitFailed)
    }

    @Test
    fun locationTracker_mockGeneratorAndFlashPoint_behaveCorrectly() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val tracker = LocationTracker(context = null, scope = scope)
            assertFalse(tracker.hasLocationPermission())

            // Schema v1: no speed/heartRate, includes altitude/steps/accuracy
            val p1v1 = tracker.nextMockPoint(stepIndex = 0, schemaVersion = 1, timestampMs = 1000L)
            assertFalse(p1v1.hasSpeedMps())
            assertFalse(p1v1.hasHeartRate())
            assertTrue(p1v1.hasAltitudeM())
            assertTrue(p1v1.hasSteps())
            assertTrue(p1v1.hasAccuracyM())
            assertEquals(4.0f, p1v1.accuracyM, 1e-3f)

            // Schema v2: includes speed (~3.2 m/s), HR (145..165), steps (~170 spm), smooth altitude (+/-25m)
            val p0 = tracker.nextMockPoint(stepIndex = 0, schemaVersion = 2, timestampMs = 1000L)
            val p1 = tracker.nextMockPoint(stepIndex = 1, schemaVersion = 2, timestampMs = 2000L)
            val p60 = tracker.nextMockPoint(stepIndex = 59, schemaVersion = 2, timestampMs = 60_000L)
            assertTrue(p1.hasSpeedMps())
            assertTrue(p1.hasHeartRate())
            assertTrue("Expected speed ~3.2 m/s, got ${p1.speedMps}", p1.speedMps in 2.8f..3.6f)
            assertTrue("Expected HR 145..165, got ${p1.heartRate}", p1.heartRate in 145..165)
            assertEquals(170, p60.steps)
            assertTrue("Expected altitude within 115..165m, got ${p60.altitudeM}", p60.altitudeM in 115f..165f)

            val stepDistMeters = haversineMeters(p0.lat, p0.lon, p1.lat, p1.lon)
            assertTrue("Expected ~3.2m per 1s step, got $stepDistMeters", stepDistMeters in 2.5..4.0)

            // Flash point should jump ~500m from last point (p60)
            val flash = tracker.createFlashPoint(schemaVersion = 2, timestampMs = 60_500L)
            assertNotNull(flash)
            val flashDistMeters = haversineMeters(p60.lat, p60.lon, flash.lat, flash.lon)
            assertTrue("Expected ~500m flash jump, got $flashDistMeters", flashDistMeters in 480.0..520.0)

            // Schema v1 flash point omits speed & heart rate
            val flashV1 = tracker.createFlashPoint(schemaVersion = 1, timestampMs = 60_600L)
            assertFalse(flashV1.hasSpeedMps())
            assertFalse(flashV1.hasHeartRate())

            // Participant without optional fields maps to null
            val noHrModel = ParticipantSnapshotProto.newBuilder()
                .setUserId(5L)
                .setUsername("u5")
                .build()
                .toModel()
            assertNull(noHrModel.lastHeartRate)
            assertNull(noHrModel.weatherTempC)
            assertNull(noHrModel.weatherWindMps)
            assertNull(noHrModel.weatherCode)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun locationTracker_activityTypeAdaptsMockAndSnapshot() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val tracker = LocationTracker(context = null, scope = scope)
            tracker.setActivityType(ActivityType.WALKING)
            val walkPt = tracker.nextMockPoint(stepIndex = 5, schemaVersion = 2, timestampMs = 5_000L)
            assertTrue("Expected walking speed ~1.5 m/s, got ${walkPt.speedMps}", walkPt.speedMps in 1.2f..1.8f)
            assertTrue("Expected walking steps > 0", walkPt.steps > 0)

            tracker.setActivityType(ActivityType.CYCLING)
            val bikePt = tracker.nextMockPoint(stepIndex = 5, schemaVersion = 2, timestampMs = 10_000L)
            assertTrue("Expected cycling speed ~7.5 m/s, got ${bikePt.speedMps}", bikePt.speedMps in 7.0f..8.0f)
            assertEquals(0, bikePt.steps)

            val snap = RoomSnapshotProto.newBuilder()
                .setRoomId(9L)
                .setRoomStatus("TRAINING")
                .setRoomMode("NORMAL")
                .setActivityType("CYCLING")
                .build()
                .toModel()
            assertEquals(ActivityType.CYCLING, snap.activityType)
        } finally {
            scope.cancel()
        }
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }
}
