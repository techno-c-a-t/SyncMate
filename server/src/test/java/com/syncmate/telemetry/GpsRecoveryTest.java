package com.syncmate.telemetry;

import com.syncmate.history.HistoryService;
import com.syncmate.room.RoomService;
import com.syncmate.room.dto.CreateRoomRequest;
import com.syncmate.telemetry.proto.TelemetryAckProto;
import com.syncmate.telemetry.proto.TelemetryBatchProto;
import com.syncmate.telemetry.proto.TelemetryPointProto;
import com.syncmate.user.User;
import com.syncmate.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class GpsRecoveryTest {
    @Autowired RoomService rooms;
    @Autowired TelemetryService telemetry;
    @Autowired HistoryService history;
    @Autowired UserRepository users;
    long roomId, userId, start;

    @BeforeEach
    void startWorkout() {
        userId = users.save(new User("gps_" + UUID.randomUUID().toString().substring(0, 10), "test")).getId();
        roomId = rooms.createRoom(new CreateRoomRequest("GPS", null, "", false, 1,
                "NORMAL", "DISTANCE_METERS", 100.0, null, null), userId).id();
        rooms.startWorkout(roomId, userId);
        start = System.currentTimeMillis() - 30_000;
    }

    private TelemetryPointProto fix(int seconds, double meters) {
        return TelemetryPointProto.newBuilder().setTimestampMs(start + seconds * 1000L)
                .setLat(55 + meters / 111_195).setLon(37)
                .setAltitudeM(meters > 500 ? 300 : 40).build();
    }

    private TelemetryAckProto send(TelemetryPointProto... points) {
        return telemetry.ingestBatch(roomId, userId, TelemetryBatchProto.newBuilder()
                .setSchemaVersion(2).addAllPoints(List.of(points)).build());
    }

    @Test
    void recoversAcrossBatchesWithoutCreditingGapOrAltitude() {
        send(fix(0, 0), fix(1, 3));
        var pending = send(fix(2, 3000));
        assertEquals(1, pending.getRejectedCount());
        assertEquals(3, pending.getTotalDistanceMeters(), 0.01);
        assertEquals(2, telemetry.getUserTrack(roomId, userId, null).size());
        var ack = send(fix(3, 3003), fix(4, 3006), fix(5, 3009), fix(6, 3012));
        assertEquals(4, ack.getAcceptedCount());
        assertEquals(15, ack.getTotalDistanceMeters(), 0.02);
        assertEquals(0, ack.getElevationGainMeters());
        assertTrue(ack.getCaloriesBurned() < 2);
        assertFalse(ack.getPersonalFinished());
        var snap = telemetry.getSnapshotForParticipant(roomId, userId);
        assertTrue(snap.getParticipants(0).getTrack(2).getBreakBefore());
        assertTrue(telemetry.toSnapshotDto(snap).participants().get(0).track().get(2).breakBefore());
        rooms.finishWorkout(roomId, userId);
        var track = history.getWorkoutTrack(roomId, userId, null);
        assertEquals(7, track.size());
        assertTrue(track.get(2).breakBefore());
        assertFalse(track.get(3).breakBefore());
    }

    @Test
    void loneSpikeDoesNotMoveAnchorOrCreateBreak() {
        var ack = send(fix(0, 0), fix(1, 1000), fix(2, 6));
        assertEquals(1, ack.getRejectedCount());
        assertEquals(6, ack.getTotalDistanceMeters(), 0.01);
        var track = telemetry.getUserTrack(roomId, userId, null);
        assertEquals(2, track.size());
        assertFalse(track.get(1).breakBefore());
    }

    @Test
    void badInitialPositionRecoversWithoutDuplicateOrInvalidConfirmation() {
        var ack = send(fix(0, 3000), fix(1, 0), fix(1, 0),
                fix(2, 1).toBuilder().setSpeedMps(500).build(), fix(3, 6));
        assertEquals(3, ack.getRejectedCount());
        assertEquals(6, ack.getTotalDistanceMeters(), 0.01);
        assertTrue(telemetry.getUserTrack(roomId, userId, null).get(1).breakBefore());
    }

    @Test
    void longSilenceDoesNotTurnARejectedGapIntoDistance() {
        var ack = send(fix(0, 0), fix(1, 200), fix(20, 201), fix(21, 204));
        assertEquals(3, ack.getTotalDistanceMeters(), 0.01);
        assertFalse(ack.getPersonalFinished());
    }

    @Test
    void inconsistentJumpsStayUncreditedUntilAStablePairArrives() {
        var ack = send(fix(0, 0), fix(1, 1000), fix(2, 2000), fix(3, 3000));
        assertEquals(0, ack.getTotalDistanceMeters());
        assertEquals(3, ack.getRejectedCount());
        assertEquals(3, send(fix(4, 3003)).getTotalDistanceMeters(), 0.01);
    }

    @Test
    void replayAfterLostAcknowledgementLeavesCountersAndRecoveryIntact() {
        var batch = TelemetryBatchProto.newBuilder().setSchemaVersion(2).setUploadId("retry-1")
                .addPoints(fix(0, 0)).addPoints(fix(1, 3)).addPoints(fix(2, 1000)).build();
        var original = telemetry.ingestBatch(roomId, userId, batch);
        assertEquals(original, telemetry.ingestBatch(roomId, userId, batch));
        var after = telemetry.getSnapshotForParticipant(roomId, userId).getParticipants(0);
        assertEquals(2, after.getAcceptedPoints());
        assertEquals(1, after.getRejectedPoints());
        assertEquals(6, send(fix(3, 1003)).getTotalDistanceMeters(), 0.01);
        assertEquals(4, telemetry.getUserTrack(roomId, userId, null).size());
    }
}
