package com.syncmate.mobile

import com.syncmate.mobile.geo.LocationTracker
import com.syncmate.mobile.model.GeoMode
import com.syncmate.mobile.model.GoalType
import com.syncmate.mobile.model.RoomMode
import com.syncmate.mobile.model.RoomStatus
import com.syncmate.mobile.model.RoomTelemetrySnapshot
import com.syncmate.mobile.network.ApiException
import com.syncmate.mobile.network.SyncMateApi
import com.syncmate.mobile.network.TelemetryWsClient
import com.syncmate.mobile.network.TelemetryWsListener
import com.syncmate.telemetry.proto.TelemetryAckProto
import com.syncmate.telemetry.proto.TelemetryPointProto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class MobileLiveIntegrationTest {

    private lateinit var baseUrl: String

    @Before
    fun checkLiveFlag() {
        assumeTrue(
            "Skipping live integration test (pass -DrunLiveIntegration=true to enable)",
            System.getProperty("runLiveIntegration").equals("true", ignoreCase = true)
        )
        baseUrl = System.getProperty("liveBaseUrl")
            ?.takeIf { it.isNotBlank() }
            ?: System.getenv("SYNCMATE_TEST_URL")
                ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_LIVE_BASE_URL
    }

    @Test
    fun fullLiveMobileClientIntegration() {
        val uniqueSuffix = "${System.currentTimeMillis() % 10_000_000L}_${(100..999).random()}"
        val username1 = "mob1_$uniqueSuffix"
        val username2 = "mob2_$uniqueSuffix"
        val password = "MobPass123!"

        val api1 = SyncMateApi(initialBaseUrl = baseUrl)
        val api2 = SyncMateApi(initialBaseUrl = baseUrl)

        val ws1 = TelemetryWsClient()
        val ws2 = TelemetryWsClient()
        val trackerScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val tracker1 = LocationTracker(context = null, scope = trackerScope)
        val tracker2 = LocationTracker(context = null, scope = trackerScope)

        var createdRoomId: Long? = null

        try {
            // ================================================================
            // 1. Ping, Auth (register x2), AuthPing, Profile, Search
            // ================================================================
            val ping = api1.ping()
            assertTrue("Expected ping reachable", ping.reachable)
            assertFalse("Public ping should not be marked authenticated", ping.authenticated)
            assertTrue("Expected non-blank ping message", ping.message.isNotBlank())

            val session1 = api1.register(username1, password)
            val session2 = api2.register(username2, password)
            assertTrue("session1 userId > 0", session1.userId > 0L)
            assertTrue("session2 userId > 0", session2.userId > 0L)
            assertEquals(username1, session1.username)
            assertEquals(username2, session2.username)
            assertTrue("session1 accessToken non-blank", session1.accessToken.isNotBlank())
            assertTrue("session1 refreshToken non-blank", session1.refreshToken.isNotBlank())
            assertTrue("session2 accessToken non-blank", session2.accessToken.isNotBlank())

            val authPing1 = api1.authPing()
            assertTrue("authPing1 reachable", authPing1.reachable)
            assertTrue("authPing1 authenticated", authPing1.authenticated)
            assertTrue("authPing1 message should mention $username1, got '${authPing1.message}'", authPing1.message.contains(username1))

            val authPing2 = api2.authPing()
            assertTrue("authPing2 authenticated", authPing2.authenticated)
            assertTrue("authPing2 message should mention $username2", authPing2.message.contains(username2))

            val profile1Initial = api1.getMyProfile()
            assertEquals(session1.userId, profile1Initial.id)
            assertEquals(username1, profile1Initial.username)

            val profile1Updated = api1.updateMyProfile(
                displayName = "Бегун Первый",
                bio = "Тест мобильной интеграции",
                avatarColor = "#3B82F6",
                favoriteActivity = "Бег",
                weightKg = 76.5
            )
            assertEquals("Бегун Первый", profile1Updated.displayName)
            assertEquals("Тест мобильной интеграции", profile1Updated.bio)
            assertEquals("#3B82F6", profile1Updated.avatarColor)
            assertEquals("Бег", profile1Updated.favoriteActivity)
            assertEquals(76.5, profile1Updated.weightKg, 1e-3)

            val profile1Reloaded = api1.getMyProfile()
            assertEquals("Бегун Первый", profile1Reloaded.displayName)
            assertEquals("#3B82F6", profile1Reloaded.avatarColor)
            assertEquals(76.5, profile1Reloaded.weightKg, 1e-3)

            val profile2Updated = api2.updateMyProfile(
                displayName = "Бегун Второй",
                bio = "Проверка v2 телеметрии",
                avatarColor = "#F97316",
                favoriteActivity = "Велосипед",
                weightKg = 68.0
            )
            assertEquals("Бегун Второй", profile2Updated.displayName)
            assertEquals(68.0, profile2Updated.weightKg, 1e-3)

            val searchResults = api1.searchUsers(username2)
            val foundUser2 = searchResults.find { it.id == session2.userId }
            assertNotNull("searchUsers should find $username2", foundUser2)
            assertEquals(username2, foundUser2!!.username)
            assertEquals("Бегун Второй", foundUser2.displayName)

            // No active room yet (checks 204 No Content handling)
            assertNull("User1 should have no active room initially", api1.getMyActiveRoom())

            // ================================================================
            // 2. Friends: sendFriendRequest -> getFriendRequests -> acceptFriendRequest -> getFriends
            // ================================================================
            val friendReq = api1.sendFriendRequest(username2)
            assertTrue("friendReq.requestId > 0", friendReq.requestId > 0L)
            assertEquals(username2, friendReq.username)
            assertEquals("PENDING", friendReq.status)

            val reqs1 = api1.getFriendRequests()
            assertTrue(
                "User1 outgoing requests should contain requestId=${friendReq.requestId}",
                reqs1.outgoing.any { it.requestId == friendReq.requestId && it.username == username2 }
            )

            val reqs2 = api2.getFriendRequests()
            assertTrue(
                "User2 incoming requests should contain requestId=${friendReq.requestId}",
                reqs2.incoming.any { it.requestId == friendReq.requestId && it.username == username1 }
            )

            val acceptedFriend = api2.acceptFriendRequest(friendReq.requestId)
            assertEquals(session1.userId, acceptedFriend.userId)
            assertEquals(username1, acceptedFriend.username)

            val friends1 = api1.getFriends()
            val friends2 = api2.getFriends()
            assertTrue("User1 friends should include user2", friends1.any { it.userId == session2.userId })
            assertTrue("User2 friends should include user1", friends2.any { it.userId == session1.userId })

            // ================================================================
            // 3. Public room, public room codes, room invite, accept invite, 409 conflict
            // ================================================================
            val room = api1.createRoom(
                title = "Мобильный забег",
                goal = "5 км",
                isPublic = true,
                broadcastIntervalSec = 1,
                roomMode = RoomMode.NORMAL,
                goalType = GoalType.DISTANCE_METERS,
                goalValue = 5000.0
            )
            createdRoomId = room.id
            assertTrue("room.id > 0", room.id > 0L)
            assertEquals("Мобильный забег", room.title)
            assertEquals("5 км", room.goal)
            assertEquals(RoomMode.NORMAL, room.roomMode)
            assertEquals(GoalType.DISTANCE_METERS, room.goalType)
            assertTrue("Room should be public", room.isPublic)
            assertEquals(1, room.broadcastIntervalSec)
            assertEquals(RoomStatus.WAITING, room.status)
            assertTrue("Public inviteCode should start with PUB-, got ${room.inviteCode}", room.inviteCode.startsWith("PUB-"))
            assertEquals(session1.userId, room.ownerId)
            assertTrue(room.hasParticipant(session1.userId))

            val publicPage = api2.getPublicRoomCodes(page = 0, size = 20, query = "Мобильный забег")
            assertTrue(
                "Public room codes should contain ${room.inviteCode}, got ${publicPage.inviteCodes}",
                publicPage.inviteCodes.contains(room.inviteCode)
            )
            assertTrue("totalElements >= 1", publicPage.totalElements >= 1L)

            val preview = api2.getRoomByCode(room.inviteCode)
            assertEquals(room.id, preview.id)

            val roomInvite = api1.sendRoomInvite(room.id, session2.userId)
            assertTrue("roomInvite.id > 0", roomInvite.id > 0L)
            assertEquals(room.id, roomInvite.roomId)
            assertEquals(room.inviteCode, roomInvite.inviteCode)
            assertEquals(session1.userId, roomInvite.senderId)

            val incomingInvites = api2.getIncomingRoomInvites()
            assertTrue(
                "User2 incoming room invites should include invite ${roomInvite.id}",
                incomingInvites.any { it.id == roomInvite.id && it.roomId == room.id }
            )

            val joinedRoom = api2.acceptRoomInvite(roomInvite.id)
            assertEquals(room.id, joinedRoom.id)
            assertEquals(2, joinedRoom.participants.size)
            assertTrue(joinedRoom.hasParticipant(session1.userId))
            assertTrue(joinedRoom.hasParticipant(session2.userId))

            // Attempting to create a second room while already in a room must throw ApiException(409)
            try {
                api1.createRoom("Вторая комната", "10 км", false, 2)
                fail("Expected ApiException(409) when creating a second room while already participating in one")
            } catch (ex: ApiException) {
                assertEquals("Expected HTTP 409 Conflict, got ${ex.statusCode} (${ex.errorCode}: ${ex.message})", 409, ex.statusCode)
            }

            // ================================================================
            // 4. Chat: sendChatMessage & getChatMessages(roomId, afterId)
            // ================================================================
            val msg1 = api1.sendChatMessage(room.id, "Привет, готов к пробежке!")
            assertTrue("msg1.id > 0", msg1.id > 0L)
            assertEquals(room.id, msg1.roomId)
            assertEquals(session1.userId, msg1.senderId)
            assertEquals("Привет, готов к пробежке!", msg1.content)

            val msg2 = api2.sendChatMessage(room.id, "Да, бежим 5 км!")
            assertTrue("msg2.id > msg1.id", msg2.id > msg1.id)
            assertEquals(session2.userId, msg2.senderId)
            assertEquals("Да, бежим 5 км!", msg2.content)

            val allMessages = api1.getChatMessages(room.id, afterId = null)
            assertEquals(2, allMessages.size)
            assertEquals(msg1.id, allMessages[0].id)
            assertEquals(msg2.id, allMessages[1].id)

            val deltaMessages = api1.getChatMessages(room.id, afterId = msg1.id)
            assertEquals("getChatMessages(afterId=msg1.id) should return only msg2", 1, deltaMessages.size)
            assertEquals(msg2.id, deltaMessages[0].id)
            assertEquals("Да, бежим 5 км!", deltaMessages[0].content)

            // ================================================================
            // 5. Workout + OkHttp Binary Protobuf WebSocket + LocationTracker
            // ================================================================
            val startedRoom = api1.startWorkout(room.id)
            assertEquals(RoomStatus.TRAINING, startedRoom.status)
            assertNotNull("startedAt should be set", startedRoom.startedAt)

            val collector1 = WsCollector("user1")
            val collector2 = WsCollector("user2")

            ws1.connect(baseUrl, room.id, session1.accessToken, collector1)
            ws2.connect(baseUrl, room.id, session2.accessToken, collector2)

            assertTrue("ws1 should connect within 5s (errors=${collector1.errors})", collector1.connectedLatch.await(5, TimeUnit.SECONDS))
            assertTrue("ws2 should connect within 5s (errors=${collector2.errors})", collector2.connectedLatch.await(5, TimeUnit.SECONDS))
            assertTrue("ws1.isConnected()", ws1.isConnected())
            assertTrue("ws2.isConnected()", ws2.isConnected())

            // Initial RoomTelemetrySnapshot upon WS connect
            val initialSnap1 = collector1.pollSnapshot(5, TimeUnit.SECONDS)
            val initialSnap2 = collector2.pollSnapshot(5, TimeUnit.SECONDS)
            assertNotNull("ws1 should receive initial RoomTelemetrySnapshot", initialSnap1)
            assertNotNull("ws2 should receive initial RoomTelemetrySnapshot", initialSnap2)
            assertEquals(room.id, initialSnap1!!.roomId)
            assertEquals("TRAINING", initialSnap1.roomStatus)
            assertEquals(2, initialSnap1.participants.size)
            assertEquals(room.id, initialSnap2!!.roomId)
            assertEquals(2, initialSnap2.participants.size)

            // Verify WS ping/pong as well
            assertTrue("ws1.sendPing() should succeed", ws1.sendPing())
            val pongMs = collector1.pongs.poll(3, TimeUnit.SECONDS)
            assertNotNull("ws1 should receive pong", pongMs)
            assertTrue("pongMs > 0", pongMs!! > 0L)

            // Generate & send live mock points via real LocationTracker (GeoMode.MOCK_SIMULATOR):
            // user1 -> schema v1 (no speed/HR), user2 -> schema v2 (speed + HR)
            val targetPointsPerUser = 3
            val pointsSent1 = CountDownLatch(targetPointsPerUser)
            val pointsSent2 = CountDownLatch(targetPointsPerUser)
            val emitted1 = CopyOnWriteArrayList<TelemetryPointProto>()
            val emitted2 = CopyOnWriteArrayList<TelemetryPointProto>()
            val count1 = AtomicInteger(0)
            val count2 = AtomicInteger(0)

            val startedTracker1 = tracker1.start(
                mode = GeoMode.MOCK_SIMULATOR,
                schemaVersionProvider = { 1 },
                onPoint = { pt ->
                    if (count1.incrementAndGet() <= targetPointsPerUser) {
                        emitted1.add(pt)
                        val ok = ws1.sendTelemetryBatch(1, listOf(pt))
                        assertTrue("ws1.sendTelemetryBatch(v1) failed", ok)
                        pointsSent1.countDown()
                    }
                },
                onStatusChanged = {}
            )
            val startedTracker2 = tracker2.start(
                mode = GeoMode.MOCK_SIMULATOR,
                schemaVersionProvider = { 2 },
                onPoint = { pt ->
                    if (count2.incrementAndGet() <= targetPointsPerUser) {
                        emitted2.add(pt)
                        val ok = ws2.sendTelemetryBatch(2, listOf(pt))
                        assertTrue("ws2.sendTelemetryBatch(v2) failed", ok)
                        pointsSent2.countDown()
                    }
                },
                onStatusChanged = {}
            )
            assertTrue("tracker1 MOCK_SIMULATOR should start", startedTracker1)
            assertTrue("tracker2 MOCK_SIMULATOR should start", startedTracker2)

            assertTrue("tracker1 should emit $targetPointsPerUser points within 6s", pointsSent1.await(6, TimeUnit.SECONDS))
            assertTrue("tracker2 should emit $targetPointsPerUser points within 6s", pointsSent2.await(6, TimeUnit.SECONDS))
            tracker1.stop()
            tracker2.stop()

            // Verify schema v1 vs v2 point fields generated by LocationTracker
            assertEquals(targetPointsPerUser, emitted1.size)
            assertEquals(targetPointsPerUser, emitted2.size)
            emitted1.forEach { pt ->
                assertFalse("v1 point must not have speedMps", pt.hasSpeedMps())
                assertFalse("v1 point must not have heartRate", pt.hasHeartRate())
            }
            emitted2.forEach { pt ->
                assertTrue("v2 point must have speedMps", pt.hasSpeedMps())
                assertTrue("v2 point must have heartRate", pt.hasHeartRate())
                assertTrue("v2 heartRate should be in 145..165, got ${pt.heartRate}", pt.heartRate in 145..165)
            }

            // Collect TelemetryAckProto for all 3 valid batches for both users
            val validAcks1 = collector1.collectAcks(targetPointsPerUser, 5, TimeUnit.SECONDS)
            val validAcks2 = collector2.collectAcks(targetPointsPerUser, 5, TimeUnit.SECONDS)
            assertEquals("Expected $targetPointsPerUser valid acks for user1", targetPointsPerUser, validAcks1.size)
            assertEquals("Expected $targetPointsPerUser valid acks for user2", targetPointsPerUser, validAcks2.size)

            assertTrue("user1 acks acceptedCount > 0", validAcks1.all { it.acceptedCount > 0 && it.rejectedCount == 0 })
            assertTrue("user2 acks acceptedCount > 0", validAcks2.all { it.acceptedCount > 0 && it.rejectedCount == 0 })
            val lastValidAck1 = validAcks1.last()
            val lastValidAck2 = validAcks2.last()
            assertTrue("user1 totalDistanceMeters > 0, got ${lastValidAck1.totalDistanceMeters}", lastValidAck1.totalDistanceMeters > 0.0)
            assertTrue("user2 totalDistanceMeters > 0, got ${lastValidAck2.totalDistanceMeters}", lastValidAck2.totalDistanceMeters > 0.0)
            assertTrue("user2 ack should report lastHeartRate", lastValidAck2.hasLastHeartRate())
            assertTrue("user2 ack lastHeartRate in 145..165", lastValidAck2.lastHeartRate in 145..165)

            // Test createFlashPoint() soft anti-cheat on both v1 and v2
            val flashTs1 = emitted1.last().timestampMs + 500L
            val flashTs2 = emitted2.last().timestampMs + 500L
            val flashPoint1 = tracker1.createFlashPoint(schemaVersion = 1, timestampMs = flashTs1)
            val flashPoint2 = tracker2.createFlashPoint(schemaVersion = 2, timestampMs = flashTs2)

            assertTrue("ws1 send flashPoint1", ws1.sendTelemetryBatch(1, listOf(flashPoint1)))
            assertTrue("ws2 send flashPoint2", ws2.sendTelemetryBatch(2, listOf(flashPoint2)))

            val flashAck1 = collector1.acks.poll(5, TimeUnit.SECONDS)
            val flashAck2 = collector2.acks.poll(5, TimeUnit.SECONDS)
            assertNotNull("ws1 should receive ack for flash point", flashAck1)
            assertNotNull("ws2 should receive ack for flash point", flashAck2)
            assertEquals("v1 flash point must be rejected (rejectedCount == 1)", 1, flashAck1!!.rejectedCount)
            assertEquals("v1 flash point acceptedCount must be 0", 0, flashAck1.acceptedCount)
            assertEquals("v2 flash point must be rejected (rejectedCount == 1)", 1, flashAck2!!.rejectedCount)
            assertEquals("v2 flash point acceptedCount must be 0", 0, flashAck2.acceptedCount)

            // Wait for tick RoomTelemetrySnapshot (~1.5–2.5s since broadcastIntervalSec == 1) on BOTH clients
            val tickSnap1 = collector1.awaitSnapshotMatching(timeoutMs = 5_000L) { snap ->
                val p1 = snap.participants.find { it.userId == session1.userId }
                val p2 = snap.participants.find { it.userId == session2.userId }
                snap.participants.size == 2 &&
                    p1 != null && p1.track.isNotEmpty() && p1.totalDistanceMeters > 0.0 && p1.rejectedPoints >= 1 &&
                    p2 != null && p2.track.isNotEmpty() && p2.totalDistanceMeters > 0.0 && p2.rejectedPoints >= 1 && p2.lastHeartRate != null
            }
            val tickSnap2 = collector2.awaitSnapshotMatching(timeoutMs = 5_000L) { snap ->
                val p1 = snap.participants.find { it.userId == session1.userId }
                val p2 = snap.participants.find { it.userId == session2.userId }
                snap.participants.size == 2 &&
                    p1 != null && p1.track.isNotEmpty() && p1.totalDistanceMeters > 0.0 && p1.rejectedPoints >= 1 &&
                    p2 != null && p2.track.isNotEmpty() && p2.totalDistanceMeters > 0.0 && p2.rejectedPoints >= 1 && p2.lastHeartRate != null
            }

            assertNotNull("ws1 should receive tick snapshot with both participants' tracks and metrics", tickSnap1)
            assertNotNull("ws2 should receive tick snapshot with both participants' tracks and metrics", tickSnap2)

            for (snap in listOf(tickSnap1!!, tickSnap2!!)) {
                assertEquals(2, snap.participants.size)
                val p1 = snap.participants.first { it.userId == session1.userId }
                val p2 = snap.participants.first { it.userId == session2.userId }

                assertTrue("p1 hasPosition", p1.hasPosition)
                assertTrue("p1 track non-empty", p1.track.isNotEmpty())
                assertTrue("p1 totalDistanceMeters > 0", p1.totalDistanceMeters > 0.0)
                assertEquals("p1 acceptedPoints == 3", targetPointsPerUser, p1.acceptedPoints)
                assertEquals("p1 rejectedPoints == 1", 1, p1.rejectedPoints)
                assertNull("p1 (schema v1) should not have lastHeartRate", p1.lastHeartRate)

                assertTrue("p2 hasPosition", p2.hasPosition)
                assertTrue("p2 track non-empty", p2.track.isNotEmpty())
                assertTrue("p2 totalDistanceMeters > 0", p2.totalDistanceMeters > 0.0)
                assertEquals("p2 acceptedPoints == 3", targetPointsPerUser, p2.acceptedPoints)
                assertEquals("p2 rejectedPoints == 1", 1, p2.rejectedPoints)
                assertNotNull("p2 (schema v2) should have lastHeartRate", p2.lastHeartRate)
                assertTrue("p2 lastHeartRate in 145..165", p2.lastHeartRate!! in 145..165)
            }

            // Finish workout -> verify onRoomStatus("FINISHED") on both WS clients + REST Protobuf snapshot
            val finishedRoom = api1.finishWorkout(room.id)
            assertEquals(RoomStatus.FINISHED, finishedRoom.status)
            assertNotNull("finishedAt should be set", finishedRoom.finishedAt)

            assertTrue("ws1 should receive onRoomStatus(FINISHED)", collector1.awaitRoomStatus("FINISHED", 4_000L))
            assertTrue("ws2 should receive onRoomStatus(FINISHED)", collector2.awaitRoomStatus("FINISHED", 4_000L))

            val restSnapshotProto = api1.getTelemetrySnapshotProto(room.id)
            assertEquals(room.id, restSnapshotProto.roomId)
            assertEquals("FINISHED", restSnapshotProto.roomStatus)
            assertEquals(2, restSnapshotProto.participantsCount)
            val restP1 = restSnapshotProto.participantsList.first { it.userId == session1.userId }
            val restP2 = restSnapshotProto.participantsList.first { it.userId == session2.userId }
            assertTrue("REST proto p1 distance > 0", restP1.totalDistanceMeters > 0.0)
            assertTrue("REST proto p1 trackCount > 0", restP1.trackCount > 0)
            assertTrue("REST proto p2 distance > 0", restP2.totalDistanceMeters > 0.0)
            assertTrue("REST proto p2 trackCount > 0", restP2.trackCount > 0)
            assertTrue("REST proto p2 hasLastHeartRate", restP2.hasLastHeartRate())
            assertTrue("REST proto p2 lastHeartRate in 145..165", restP2.lastHeartRate in 145..165)

            assertTrue("ws1 should have no unexpected WS errors: ${collector1.errors}", collector1.errors.isEmpty())
            assertTrue("ws2 should have no unexpected WS errors: ${collector2.errors}", collector2.errors.isEmpty())

            ws1.disconnect()
            ws2.disconnect()

            // ================================================================
            // 6. S1: Finished room blocks re-entry (409); Moderation on active room
            // ================================================================
            val afterLeaveFinished2 = api2.leaveRoom(room.id)
            assertFalse("user2 should not be participant after leaving finished room", afterLeaveFinished2.hasParticipant(session2.userId))
            try {
                api2.joinRoom(room.inviteCode)
                fail("Expected ApiException(409) when re-joining a FINISHED room")
            } catch (ex: ApiException) {
                assertEquals("Expected HTTP 409 for FINISHED room, got ${ex.statusCode}", 409, ex.statusCode)
            }
            val afterLeaveFinished1 = api1.leaveRoom(room.id)
            assertFalse("user1 should not be participant after leaving finished room", afterLeaveFinished1.hasParticipant(session1.userId))
            createdRoomId = null

            val modRoom = api1.createRoom(
                title = "Mod Room $uniqueSuffix",
                goal = "Moderation test",
                isPublic = false,
                broadcastIntervalSec = 2
            )
            createdRoomId = modRoom.id
            api2.joinRoom(modRoom.inviteCode)

            val afterKick = api1.kickUser(modRoom.id, session2.userId)
            assertFalse("user2 should be kicked from participants", afterKick.hasParticipant(session2.userId))
            assertTrue("user2 should appear in recentlyLeftUsers", afterKick.recentlyLeftUsers.any { it.id == session2.userId })

            val afterEntryClosed = api1.setEntryClosed(modRoom.id, true)
            assertTrue("entryClosed should be true", afterEntryClosed.entryClosed)
            try {
                api2.joinRoom(modRoom.inviteCode)
                fail("Expected ApiException when joining a room with entryClosed=true")
            } catch (ex: ApiException) {
                assertEquals("Expected HTTP 409 when room entry is closed, got ${ex.statusCode}", 409, ex.statusCode)
            }

            val afterEntryReopened = api1.setEntryClosed(modRoom.id, false)
            assertFalse("entryClosed should be false", afterEntryReopened.entryClosed)

            val rejoinedAfterKick = api2.joinRoom(modRoom.inviteCode)
            assertTrue("user2 should be able to rejoin after entry reopened", rejoinedAfterKick.hasParticipant(session2.userId))

            val afterBan = api1.banUser(modRoom.id, session2.userId)
            assertFalse("user2 should be removed from participants on ban", afterBan.hasParticipant(session2.userId))
            assertTrue("user2 should be in bannedUsers", afterBan.bannedUsers.any { it.id == session2.userId })

            try {
                api2.joinRoom(modRoom.inviteCode)
                fail("Expected ApiException(403) when banned user tries to join")
            } catch (ex: ApiException) {
                assertEquals("Expected HTTP 403 for banned user, got ${ex.statusCode}", 403, ex.statusCode)
            }

            val afterUnban = api1.unbanUser(modRoom.id, session2.userId)
            assertTrue("user2 should no longer be in bannedUsers", afterUnban.bannedUsers.none { it.id == session2.userId })

            val rejoinedAfterUnban = api2.joinRoom(modRoom.inviteCode)
            assertTrue("user2 should rejoin after unban", rejoinedAfterUnban.hasParticipant(session2.userId))

            // Cleanup via leaveRoom
            val afterLeave2 = api2.leaveRoom(modRoom.id)
            assertFalse("user2 should not be participant after leaveRoom", afterLeave2.hasParticipant(session2.userId))
            val afterLeave1 = api1.leaveRoom(modRoom.id)
            assertFalse("user1 should not be participant after leaveRoom", afterLeave1.hasParticipant(session1.userId))
            createdRoomId = null

            assertNull("user1 should have no active room after cleanup", api1.getMyActiveRoom())
            assertNull("user2 should have no active room after cleanup", api2.getMyActiveRoom())
        } finally {
            tracker1.stop()
            tracker2.stop()
            trackerScope.cancel()
            ws1.disconnect()
            ws2.disconnect()
            createdRoomId?.let { rid ->
                runCatching { api2.leaveRoom(rid) }
                runCatching { api1.leaveRoom(rid) }
            }
        }
    }

    private class WsCollector(private val label: String) : TelemetryWsListener {
        val connectedLatch = CountDownLatch(1)
        val snapshots = LinkedBlockingQueue<RoomTelemetrySnapshot>()
        val acks = LinkedBlockingQueue<TelemetryAckProto>()
        val statuses = LinkedBlockingQueue<String>()
        val pongs = LinkedBlockingQueue<Long>()
        val errors = CopyOnWriteArrayList<String>()

        override fun onConnected() {
            connectedLatch.countDown()
        }

        override fun onSnapshot(snapshot: RoomTelemetrySnapshot) {
            snapshots.offer(snapshot)
        }

        override fun onAck(ack: TelemetryAckProto) {
            acks.offer(ack)
        }

        override fun onRoomStatus(status: String) {
            statuses.offer(status)
        }

        override fun onPong(pongMs: Long) {
            pongs.offer(pongMs)
        }

        override fun onError(errorCode: String, message: String) {
            errors.add("[$label] $errorCode: $message")
        }

        fun pollSnapshot(timeout: Long, unit: TimeUnit): RoomTelemetrySnapshot? =
            snapshots.poll(timeout, unit)

        fun collectAcks(count: Int, timeout: Long, unit: TimeUnit): List<TelemetryAckProto> {
            val result = ArrayList<TelemetryAckProto>(count)
            val deadline = System.nanoTime() + unit.toNanos(timeout)
            while (result.size < count) {
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0L) break
                val ack = acks.poll(remaining, TimeUnit.NANOSECONDS) ?: break
                result.add(ack)
            }
            return result
        }

        fun awaitSnapshotMatching(
            timeoutMs: Long,
            predicate: (RoomTelemetrySnapshot) -> Boolean
        ): RoomTelemetrySnapshot? {
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
            while (true) {
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0L) return null
                val snap = snapshots.poll(remaining, TimeUnit.NANOSECONDS) ?: return null
                if (predicate(snap)) {
                    return snap
                }
            }
        }

        fun awaitRoomStatus(expectedStatus: String, timeoutMs: Long): Boolean {
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
            while (true) {
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0L) return false
                val status = statuses.poll(remaining, TimeUnit.NANOSECONDS) ?: return false
                if (status == expectedStatus) return true
            }
        }
    }

    companion object {
        private const val DEFAULT_LIVE_BASE_URL = "http://localhost:18080/api/v1"
    }
}
