package com.syncmate.room;

import com.syncmate.chat.ChatService;
import com.syncmate.friend.FriendService;
import com.syncmate.history.HistoryService;
import com.syncmate.room.dto.CreateRoomRequest;
import com.syncmate.room.exception.InvalidRoomStateException;
import com.syncmate.telemetry.TelemetryService;
import com.syncmate.telemetry.TelemetryUpdatedEvent;
import com.syncmate.telemetry.proto.TelemetryBatchProto;
import com.syncmate.telemetry.proto.TelemetryPointProto;
import com.syncmate.user.User;
import com.syncmate.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@RecordApplicationEvents
class AuditFixesServerTest {

    @Autowired RoomService roomService;
    @Autowired RoomInviteService inviteService;
    @Autowired ChatService chatService;
    @Autowired FriendService friendService;
    @Autowired TelemetryService telemetryService;
    @Autowired HistoryService historyService;
    @Autowired UserRepository userRepository;

    private User createUser(String prefix) {
        return userRepository.save(new User(prefix + "_" + UUID.randomUUID().toString().substring(0, 8), "password123"));
    }

    @Test
    void joiningRoomPublishesTelemetryUpdatedEventForSnapshotSync(ApplicationEvents events) {
        User owner = createUser("own");
        User guest = createUser("gst");
        var room = roomService.createRoom(new CreateRoomRequest(
                "Sync Test", null, "", true, 2, "NORMAL", "NONE", null, null, null
        ), owner.getId());

        roomService.joinRoom(room.inviteCode(), guest.getId());

        long matched = events.stream(TelemetryUpdatedEvent.class)
                .filter(ev -> room.id().equals(ev.roomId()))
                .count();
        assertTrue(matched >= 1, "Joining a room must publish TelemetryUpdatedEvent after commit");

        var snapshot = telemetryService.buildRoomSnapshotProto(room.id());
        assertEquals(2, snapshot.getParticipantsCount());
    }

    @Test
    void cannotRejoinFinishedRoomByCodeOrInviteAndHistoryStaysIntact() {
        User owner = createUser("fin_own");
        User runner = createUser("fin_run");
        User outsider = createUser("fin_out");

        var req1 = friendService.sendRequest(owner.getId(), outsider.getUsername());
        friendService.acceptRequest(outsider.getId(), req1.requestId());

        var room = roomService.createRoom(new CreateRoomRequest(
                "Finished Room", null, "", true, 2, "NORMAL", "NONE", null, null, null
        ), owner.getId());
        roomService.joinRoom(room.inviteCode(), runner.getId());

        var invite = inviteService.sendInvite(room.id(), owner.getId(), outsider.getId());
        assertEquals(1, inviteService.getIncomingInvites(outsider.getId()).size());

        roomService.startWorkout(room.id(), owner.getId());
        long base = System.currentTimeMillis() - 20_000L;
        telemetryService.ingestBatch(room.id(), runner.getId(), TelemetryBatchProto.newBuilder()
                .setSchemaVersion(2)
                .addPoints(TelemetryPointProto.newBuilder().setLat(55.7000).setLon(37.5000).setTimestampMs(base).build())
                .addPoints(TelemetryPointProto.newBuilder().setLat(55.7002).setLon(37.5000).setTimestampMs(base + 5000).build())
                .build());

        roomService.finishWorkout(room.id(), owner.getId());
        roomService.leaveRoom(room.id(), runner.getId());

        // Finished room invites are hidden from incoming list
        assertTrue(inviteService.getIncomingInvites(outsider.getId()).isEmpty());

        // Re-joining finished room by code is rejected with InvalidRoomStateException (409)
        assertThrows(InvalidRoomStateException.class,
                () -> roomService.joinRoom(room.inviteCode(), runner.getId()));

        // Accepting stale invite to finished room is also rejected with 409
        assertThrows(InvalidRoomStateException.class,
                () -> inviteService.acceptInvite(invite.id(), outsider.getId()));

        // Sending new invite to finished room is rejected
        assertThrows(InvalidRoomStateException.class,
                () -> inviteService.sendInvite(room.id(), owner.getId(), outsider.getId()));

        // Runner still has access to workout history and original ranking
        var detail = historyService.getWorkoutDetail(room.id(), runner.getId());
        assertEquals(room.id(), detail.summary().roomId());
        assertTrue(detail.summary().totalDistanceMeters() > 10.0);
    }

    @Test
    void incrementalSnapshotTrackCachePreservesBreakBeforeAcrossTicks() {
        User owner = createUser("cache_own");
        var room = roomService.createRoom(new CreateRoomRequest(
                "Cache Test", null, "", false, 1, "NORMAL", "NONE", null, null, null
        ), owner.getId());
        roomService.startWorkout(room.id(), owner.getId());

        long base = System.currentTimeMillis() - 60_000L;
        telemetryService.ingestBatch(room.id(), owner.getId(), TelemetryBatchProto.newBuilder()
                .setSchemaVersion(2)
                .addAllPoints(List.of(
                        TelemetryPointProto.newBuilder().setLat(55.7000).setLon(37.5000).setTimestampMs(base).build(),
                        TelemetryPointProto.newBuilder().setLat(55.70005).setLon(37.5000).setTimestampMs(base + 2000).build()
                )).build());

        var snap1 = telemetryService.buildRoomSnapshotProto(room.id());
        assertEquals(2, snap1.getParticipants(0).getTrackCount());

        // Second call with no new points hits cache and returns identical track
        var snap1Cached = telemetryService.buildRoomSnapshotProto(room.id());
        assertEquals(2, snap1Cached.getParticipants(0).getTrackCount());

        // Jump + recovery across next batches must preserve breakBefore in incremental cache
        telemetryService.ingestBatch(room.id(), owner.getId(), TelemetryBatchProto.newBuilder()
                .setSchemaVersion(2)
                .addPoints(TelemetryPointProto.newBuilder().setLat(55.7300).setLon(37.5000).setTimestampMs(base + 4000).build())
                .build());
        telemetryService.ingestBatch(room.id(), owner.getId(), TelemetryBatchProto.newBuilder()
                .setSchemaVersion(2)
                .addAllPoints(List.of(
                        TelemetryPointProto.newBuilder().setLat(55.73005).setLon(37.5000).setTimestampMs(base + 6000).build(),
                        TelemetryPointProto.newBuilder().setLat(55.73010).setLon(37.5000).setTimestampMs(base + 8000).build()
                )).build());

        var snap2 = telemetryService.buildRoomSnapshotProto(room.id());
        var track = snap2.getParticipants(0).getTrackList();
        assertTrue(track.size() >= 4);
        assertTrue(track.stream().anyMatch(pt -> pt.getBreakBefore()), "breakBefore must survive incremental track caching");
    }

    @Test
    void chatRetryWithSameClientMessageIdIsIdempotentAndDistinctIdsAllowDuplicates() {
        User owner = createUser("chat_own");
        var room = roomService.createRoom(new CreateRoomRequest(
                "Chat Idempotency", null, "", false, 2, "NORMAL", "NONE", null, null, null
        ), owner.getId());

        String retryId = UUID.randomUUID().toString();
        var first = chatService.sendMessage(room.id(), owner.getId(), "Встречаемся у старта", retryId);
        var retry = chatService.sendMessage(room.id(), owner.getId(), "Встречаемся у старта", retryId);

        assertEquals(first.id(), retry.id(), "Retry with same clientMessageId must return original message");
        assertEquals(retryId, first.clientMessageId());
        assertEquals(retryId, retry.clientMessageId());

        // Intentional duplicate text with a fresh clientMessageId must still be persisted as a separate message
        String secondId = UUID.randomUUID().toString();
        var intentionalDup = chatService.sendMessage(room.id(), owner.getId(), "Встречаемся у старта", secondId);
        assertNotEquals(first.id(), intentionalDup.id());
        assertEquals(secondId, intentionalDup.clientMessageId());

        var allMessages = chatService.getMessages(room.id(), owner.getId(), null);
        assertEquals(2, allMessages.size());
    }

    @Test
    void personalActiveDurationFreezesDuringPause() throws Exception {
        User owner = createUser("pause_own");
        var room = roomService.createRoom(new CreateRoomRequest(
                "Pause Clock", null, "", false, 1, "NORMAL", "NONE", null, null, null
        ), owner.getId());
        roomService.startWorkout(room.id(), owner.getId());

        long base = System.currentTimeMillis() - 12_000L;
        telemetryService.ingestBatch(room.id(), owner.getId(), TelemetryBatchProto.newBuilder()
                .setSchemaVersion(2)
                .addAllPoints(List.of(
                        TelemetryPointProto.newBuilder().setLat(55.7000).setLon(37.5000).setTimestampMs(base).build(),
                        TelemetryPointProto.newBuilder().setLat(55.7001).setLon(37.5000).setTimestampMs(base + 5000).build()
                )).build());

        var pausedSnap1 = telemetryService.pausePersonal(room.id(), owner.getId());
        long frozenAtPause = pausedSnap1.getParticipants(0).getActiveDurationSec();
        assertTrue(pausedSnap1.getParticipants(0).getIsPaused());
        assertTrue(frozenAtPause >= 10L, "Expected active duration to capture elapsed time up to pause moment");

        Thread.sleep(2_100L);
        var pausedSnap2 = telemetryService.buildRoomSnapshotProto(room.id());
        assertEquals(frozenAtPause, pausedSnap2.getParticipants(0).getActiveDurationSec(),
                "Personal activeDurationSec must remain completely frozen while paused");
    }
}
