package com.syncmate.telemetry;

import com.syncmate.room.RoomService;
import com.syncmate.room.dto.CreateRoomRequest;
import com.syncmate.telemetry.proto.TelemetryAckProto;
import com.syncmate.telemetry.proto.TelemetryBatchProto;
import com.syncmate.telemetry.proto.TelemetryPointProto;
import com.syncmate.user.User;
import com.syncmate.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ActivityTypeTelemetryTest {

    @Autowired RoomService rooms;
    @Autowired TelemetryService telemetry;
    @Autowired UserRepository users;

    private User newUser(String prefix) {
        User u = new User(prefix + "_" + UUID.randomUUID().toString().substring(0, 8), "test");
        u.setWeightKg(70.0);
        return users.save(u);
    }

    private TelemetryPointProto point(long tsMs, double metersNorth, int steps) {
        return TelemetryPointProto.newBuilder()
                .setTimestampMs(tsMs)
                .setLat(55.75 + metersNorth / 111_195.0)
                .setLon(37.61)
                .setAltitudeM(140.0f)
                .setSteps(steps)
                .build();
    }

    @Test
    void walkingRejectsRunningSpeedAndBurnsLessCaloriesThanRunning() {
        User walker = newUser("walk");
        long walkRoomId = rooms.createRoom(new CreateRoomRequest(
                "Morning Walk", walker.getId(), null, false, 2,
                "NORMAL", "WALKING", "NONE", null, null, null
        ), walker.getId()).id();
        rooms.startWorkout(walkRoomId, walker.getId());

        User runner = newUser("run");
        long runRoomId = rooms.createRoom(new CreateRoomRequest(
                "Morning Run", runner.getId(), null, false, 2,
                "NORMAL", "RUNNING", "NONE", null, null, null
        ), runner.getId()).id();
        rooms.startWorkout(runRoomId, runner.getId());

        long baseTs = System.currentTimeMillis() - 30_000L;
        // 1.8 m/s over 10s = 18 m -> accepted for WALKING (max 4.2 m/s) and RUNNING
        TelemetryAckProto walkAck = telemetry.ingestBatch(walkRoomId, walker.getId(),
                TelemetryBatchProto.newBuilder().setSchemaVersion(2)
                        .addAllPoints(List.of(point(baseTs, 0.0, 0), point(baseTs + 10_000L, 18.0, 22)))
                        .build());
        TelemetryAckProto runAck = telemetry.ingestBatch(runRoomId, runner.getId(),
                TelemetryBatchProto.newBuilder().setSchemaVersion(2)
                        .addAllPoints(List.of(point(baseTs, 0.0, 0), point(baseTs + 10_000L, 18.0, 22)))
                        .build());

        assertEquals(2, walkAck.getAcceptedCount());
        assertEquals(0, walkAck.getRejectedCount());
        assertTrue(walkAck.getCaloriesBurned() < runAck.getCaloriesBurned(),
                "Walking calories should be lower than running calories for same distance");

        // 8 m/s over 5s = 40 m -> rejected as too fast for WALKING (> 4.2 m/s)
        TelemetryAckProto tooFastWalk = telemetry.ingestBatch(walkRoomId, walker.getId(),
                TelemetryBatchProto.newBuilder().setSchemaVersion(2)
                        .addPoints(point(baseTs + 15_000L, 58.0, 30))
                        .build());
        assertEquals(0, tooFastWalk.getAcceptedCount());
        assertEquals(1, tooFastWalk.getRejectedCount());
    }

    @Test
    void cyclingAllowsHighSpeedWithoutStepsAndUsesCyclingCalories() {
        User cyclist = newUser("bike");
        long bikeRoomId = rooms.createRoom(new CreateRoomRequest(
                "Evening Ride", cyclist.getId(), null, false, 2,
                "NORMAL", "CYCLING", "NONE", null, null, null
        ), cyclist.getId()).id();
        rooms.startWorkout(bikeRoomId, cyclist.getId());

        long baseTs = System.currentTimeMillis() - 30_000L;
        // 18 m/s (~64.8 km/h) over 5s = 90 m per segment, 0 steps -> must ALL be accepted and NOT flagged suspicious
        TelemetryAckProto bikeAck = telemetry.ingestBatch(bikeRoomId, cyclist.getId(),
                TelemetryBatchProto.newBuilder().setSchemaVersion(2)
                        .addAllPoints(List.of(
                                point(baseTs, 0.0, 0),
                                point(baseTs + 5_000L, 90.0, 0),
                                point(baseTs + 10_000L, 180.0, 0),
                                point(baseTs + 15_000L, 270.0, 0),
                                point(baseTs + 20_000L, 360.0, 0)
                        ))
                        .build());

        assertEquals(5, bikeAck.getAcceptedCount());
        assertEquals(0, bikeAck.getRejectedCount());
        assertEquals(360.0, bikeAck.getTotalDistanceMeters(), 0.5);
        assertEquals(0, bikeAck.getTotalSteps());

        var snap = telemetry.getSnapshotForParticipant(bikeRoomId, cyclist.getId());
        assertEquals("CYCLING", snap.getActivityType());
        assertFalse(snap.getParticipants(0).getSuspiciousActivity(),
                "Cycling with 0 steps at 18 m/s must not be marked suspicious");
        // 0.36 km * 70 kg * 0.42 kcal/kg/km ≈ 10.58 kcal
        assertTrue(bikeAck.getCaloriesBurned() > 8.0 && bikeAck.getCaloriesBurned() < 15.0,
                "Expected ~10.6 kcal for 360m cycling, got " + bikeAck.getCaloriesBurned());
    }
}
