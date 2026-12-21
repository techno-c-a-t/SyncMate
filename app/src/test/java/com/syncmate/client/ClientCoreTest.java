package com.syncmate.client;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.syncmate.client.controller.MainController;
import com.syncmate.client.controller.RoomController;
import com.syncmate.client.logging.ClientLogBuffer;
import com.syncmate.client.model.*;
import com.syncmate.client.network.ApiContracts;
import com.syncmate.client.network.TelemetryWsClient;
import com.syncmate.client.theme.ParticipantTelemetryCard;
import com.syncmate.client.theme.ThemeManager;
import com.syncmate.client.theme.ThemePalette;
import com.syncmate.client.theme.TrajectoryCanvas;
import com.syncmate.client.theme.UiFactory;
import com.syncmate.client.view.ActiveRoomView;
import com.syncmate.client.view.ProfileView;
import com.syncmate.client.view.RoomsHubView;
import com.syncmate.telemetry.proto.ParticipantSnapshotProto;
import com.syncmate.telemetry.proto.RoomSnapshotProto;
import com.syncmate.telemetry.proto.TelemetryAckProto;
import com.syncmate.telemetry.proto.TelemetryBatchProto;
import com.syncmate.telemetry.proto.TelemetryPointProto;
import com.syncmate.telemetry.proto.TrackCoordProto;
import com.syncmate.telemetry.proto.WsClientEnvelope;
import com.syncmate.telemetry.proto.WsErrorProto;
import com.syncmate.telemetry.proto.WsServerEnvelope;
import org.junit.jupiter.api.Test;

import java.awt.Graphics2D;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.image.BufferedImage;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ClientCoreTest {

    @Test
    void appModelNotifiesListenersAndClearsSession() {
        AppModel model = new AppModel();
        AtomicReference<UserSession> sessionRef = new AtomicReference<>();
        AtomicReference<RoomData> roomRef = new AtomicReference<>();
        AtomicReference<AppSection> sectionRef = new AtomicReference<>();

        model.onSessionChanged(sessionRef::set);
        model.onRoomChanged(roomRef::set);
        model.onSectionChanged(sectionRef::set);

        UserSession session = new UserSession("access", "refresh", "Bearer", 900L, 1L, "alice");
        model.setSession(session);
        assertEquals(session, sessionRef.get());
        assertTrue(model.isAuthenticated());

        RoomData room = new RoomData(
                10L, "Morning Run", "PRV-12345678", RoomStatus.WAITING, "5km",
                false, false, 2, null, null, 1L, "alice", List.of("alice"),
                List.of(new RoomMember(1L, "alice", "Alice", "#22C55E")),
                List.of(), List.of()
        );
        model.setCurrentRoom(room);
        assertEquals(room, roomRef.get());
        assertTrue(room.isOwner(1L));
        assertFalse(room.isOwner(2L));
        assertTrue(room.hasParticipant(1L));
        assertFalse(room.isMarathon());
        assertEquals("NORMAL", room.effectiveRoomMode());
        assertEquals("NONE", room.effectiveGoalType());

        UserProfile legacyProfile = new UserProfile(1L, "alice", "Alice", "Runner", "#22C55E", "Бег", Instant.now());
        assertEquals(70.0, legacyProfile.effectiveWeightKg(), 1e-6);

        UserProfile customProfile = new UserProfile(1L, "alice", "Alice", "Runner", "#22C55E", "Бег", 62.5, Instant.now());
        assertEquals(62.5, customProfile.effectiveWeightKg(), 1e-6);

        model.setActiveSection(AppSection.PROFILE);
        assertEquals(AppSection.PROFILE, sectionRef.get());

        model.clearSession();
        assertNull(sessionRef.get());
        assertNull(roomRef.get());
        assertFalse(model.isAuthenticated());
    }

    @Test
    void clientLogBufferCapsAtMaxAndNotifiesListeners() {
        ClientLogBuffer buffer = ClientLogBuffer.getInstance();
        buffer.clear();

        List<ClientLogBuffer.LogEntry> delivered = new ArrayList<>();
        buffer.addListener(delivered::add);

        for (int i = 0; i < 550; i++) {
            buffer.append(new ClientLogBuffer.LogEntry(Instant.now(), "INFO", "test", "msg-" + i));
        }

        assertEquals(500, buffer.getEntries().size());
        assertEquals("msg-50", buffer.getEntries().get(0).message());
        assertEquals(550, delivered.size());
    }

    @Test
    void apiContractsSerializeAndDeserialize() throws Exception {
        ObjectMapper mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

        Instant startedAt = Instant.parse("2026-12-17T08:00:00Z");
        ApiContracts.RoomResponse roomResp = new ApiContracts.RoomResponse(
                7L,
                "Evening Tempo",
                "PUB-999999",
                RoomStatus.TRAINING,
                "3 км авто-финиш",
                true,
                false,
                5,
                startedAt,
                null,
                3L,
                "bob",
                List.of("bob", "alice"),
                List.of(new ApiContracts.RoomMemberDto(3L, "bob", "Bob", "#22C55E")),
                List.of(),
                List.of(),
                "MARATHON",
                "DISTANCE_METERS",
                3000.0,
                null,
                null
        );

        String json = mapper.writeValueAsString(roomResp);
        ApiContracts.RoomResponse restored = mapper.readValue(json, ApiContracts.RoomResponse.class);
        assertEquals(roomResp, restored);
        assertTrue(restored.isPublic());
        assertEquals(5, restored.broadcastIntervalSec());
        assertEquals(startedAt, restored.startedAt());
        assertEquals("MARATHON", restored.roomMode());
        assertEquals("DISTANCE_METERS", restored.goalType());
        assertEquals(3000.0, restored.goalValue());

        ApiContracts.CreateRoomRequest createReq = new ApiContracts.CreateRoomRequest(
                "Marathon 10K", 3L, "10km", true, 2, "MARATHON", "DISTANCE_METERS", 10000.0, null, null
        );
        ApiContracts.CreateRoomRequest restoredCreate = mapper.readValue(
                mapper.writeValueAsString(createReq), ApiContracts.CreateRoomRequest.class);
        assertEquals(createReq, restoredCreate);

        ApiContracts.UpdateGoalRequest goalReq = new ApiContracts.UpdateGoalRequest(
                "30 мин", "DURATION_SEC", 1800.0, null, null
        );
        ApiContracts.UpdateGoalRequest restoredGoal = mapper.readValue(
                mapper.writeValueAsString(goalReq), ApiContracts.UpdateGoalRequest.class);
        assertEquals(goalReq, restoredGoal);

        Instant now = Instant.parse("2026-12-17T00:00:00Z");
        ApiContracts.UserProfileResponse profileResp = new ApiContracts.UserProfileResponse(
                3L, "bob", "Bob", "Runner", "#38BDF8", "Бег", 78.5, now
        );
        ApiContracts.UserProfileResponse restoredProfile = mapper.readValue(
                mapper.writeValueAsString(profileResp), ApiContracts.UserProfileResponse.class);
        assertEquals(profileResp, restoredProfile);
        assertEquals(78.5, restoredProfile.weightKg());

        ApiContracts.UpdateProfileRequest updateProfileReq = new ApiContracts.UpdateProfileRequest(
                "Bob", "Tempo", "#38BDF8", "Бег", 78.5
        );
        ApiContracts.UpdateProfileRequest restoredUpdateProfile = mapper.readValue(
                mapper.writeValueAsString(updateProfileReq), ApiContracts.UpdateProfileRequest.class);
        assertEquals(updateProfileReq, restoredUpdateProfile);

        ApiContracts.ChatMessageResponse chatMsg = new ApiContracts.ChatMessageResponse(
                1L, 7L, 3L, "bob", "Bob", "#22C55E", "Привет!", now
        );
        ApiContracts.ChatMessageResponse restoredMsg = mapper.readValue(
                mapper.writeValueAsString(chatMsg), ApiContracts.ChatMessageResponse.class);
        assertEquals(chatMsg, restoredMsg);
    }

    @Test
    void themeComponentsInstantiateInHeadlessMode() {
        assertNotNull(ThemePalette.ACCENT);
        assertNotNull(UiFactory.primaryButton("Start"));
        assertNotNull(UiFactory.secondaryButton("Cancel"));
        assertNotNull(UiFactory.card());
        assertNotNull(new RoomsHubView());
        ProfileView profileView = new ProfileView();
        profileView.renderProfile(new UserProfile(1L, "alice", "Alice", "Bio", "#22C55E", "Бег", 64.0, Instant.now()));
    }

    @Test
    void showActiveRoomDoesNotOverrideOtherSections() {
        com.syncmate.client.view.AppShellView shell = new com.syncmate.client.view.AppShellView();
        shell.showSection(AppSection.FRIENDS);
        shell.showActiveRoom(true);
        // After switching back to ROOMS, active room card should be shown without throwing
        shell.showSection(AppSection.ROOMS);
    }

    @Test
    void wsProtobufEnvelopesSerializeAndDeserialize() throws Exception {
        TelemetryPointProto pt = TelemetryPointProto.newBuilder()
                .setLat(55.751244)
                .setLon(37.618423)
                .setTimestampMs(1700000000000L)
                .setSpeedMps(3.25f)
                .setHeartRate(154)
                .setAltitudeM(165.5f)
                .setSteps(420)
                .setAccuracyM(4.2f)
                .build();
        TelemetryBatchProto batch = TelemetryBatchProto.newBuilder()
                .setSchemaVersion(2)
                .addPoints(pt)
                .build();
        WsClientEnvelope clientEnv = WsClientEnvelope.newBuilder()
                .setTelemetryBatch(batch)
                .build();

        WsClientEnvelope parsedClient = WsClientEnvelope.parseFrom(clientEnv.toByteArray());
        assertEquals(WsClientEnvelope.PayloadCase.TELEMETRY_BATCH, parsedClient.getPayloadCase());
        assertEquals(2, parsedClient.getTelemetryBatch().getSchemaVersion());
        assertEquals(1, parsedClient.getTelemetryBatch().getPointsCount());
        TelemetryPointProto parsedPt = parsedClient.getTelemetryBatch().getPoints(0);
        assertEquals(154, parsedPt.getHeartRate());
        assertTrue(parsedPt.hasAltitudeM());
        assertEquals(165.5f, parsedPt.getAltitudeM(), 1e-4f);
        assertTrue(parsedPt.hasSteps());
        assertEquals(420, parsedPt.getSteps());
        assertTrue(parsedPt.hasAccuracyM());

        WsClientEnvelope pingEnv = WsClientEnvelope.newBuilder().setPingMs(123456L).build();
        WsClientEnvelope parsedPing = WsClientEnvelope.parseFrom(pingEnv.toByteArray());
        assertEquals(WsClientEnvelope.PayloadCase.PING_MS, parsedPing.getPayloadCase());
        assertEquals(123456L, parsedPing.getPingMs());

        ParticipantSnapshotProto participant = ParticipantSnapshotProto.newBuilder()
                .setUserId(42L)
                .setUsername("alice")
                .setDisplayName("Alice")
                .setAvatarColor("#22C55E")
                .setHasPosition(true)
                .setLastLat(55.7515)
                .setLastLon(37.6190)
                .setTotalDistanceMeters(1420.5)
                .setCurrentSpeedMps(3.2f)
                .setAvgSpeedMps(3.1f)
                .setLastHeartRate(158)
                .setAcceptedPoints(20)
                .setRejectedPoints(1)
                .setElevationGainMeters(45.0)
                .setElevationLossMeters(20.0)
                .setCaloriesBurned(142.0)
                .setTotalSteps(1850)
                .setCadenceSpm(172)
                .setIsPaused(false)
                .setPersonalFinished(true)
                .setActiveDurationSec(615L)
                .setFinishReason("GOAL_REACHED")
                .setWeatherTempC(6.0f)
                .setWeatherWindMps(3.2f)
                .setWeatherCode(0)
                .setWeatherSummary("Ясно")
                .setSuspiciousActivity(true)
                .addTrack(TrackCoordProto.newBuilder().setLat(55.7512).setLon(37.6184).setTimestampMs(1000L).setAltitudeM(150f).build())
                .addTrack(TrackCoordProto.newBuilder().setLat(55.7515).setLon(37.6190).setTimestampMs(2000L).setAltitudeM(165f).build())
                .build();

        RoomSnapshotProto snapshot = RoomSnapshotProto.newBuilder()
                .setRoomId(7L)
                .setServerTimeMs(1700000005000L)
                .setBroadcastIntervalSec(2)
                .setRoomStatus("TRAINING")
                .setRoomMode("MARATHON")
                .setGoalType("DISTANCE_METERS")
                .setGoalValue(3000.0)
                .setStartedAtMs(1700000000000L)
                .addParticipants(participant)
                .build();
        WsServerEnvelope serverSnap = WsServerEnvelope.newBuilder().setRoomSnapshot(snapshot).build();
        WsServerEnvelope parsedSnap = WsServerEnvelope.parseFrom(serverSnap.toByteArray());
        assertEquals(WsServerEnvelope.PayloadCase.ROOM_SNAPSHOT, parsedSnap.getPayloadCase());
        assertEquals(7L, parsedSnap.getRoomSnapshot().getRoomId());
        assertEquals("MARATHON", parsedSnap.getRoomSnapshot().getRoomMode());
        assertEquals("DISTANCE_METERS", parsedSnap.getRoomSnapshot().getGoalType());
        assertEquals(3000.0, parsedSnap.getRoomSnapshot().getGoalValue(), 1e-6);
        assertEquals(1, parsedSnap.getRoomSnapshot().getParticipantsCount());
        ParticipantSnapshotProto parsedP = parsedSnap.getRoomSnapshot().getParticipants(0);
        assertTrue(parsedP.hasLastHeartRate());
        assertEquals(158, parsedP.getLastHeartRate());
        assertEquals(1850, parsedP.getTotalSteps());
        assertEquals(172, parsedP.getCadenceSpm());
        assertTrue(parsedP.hasWeatherTempC());
        assertEquals("Ясно", parsedP.getWeatherSummary());
        assertTrue(parsedP.getPersonalFinished());
        assertTrue(parsedP.getSuspiciousActivity());

        WsServerEnvelope ackEnv = WsServerEnvelope.newBuilder()
                .setTelemetryAck(TelemetryAckProto.newBuilder()
                        .setAcceptedCount(1)
                        .setRejectedCount(0)
                        .setElevationGainMeters(12.5)
                        .setCaloriesBurned(55.0)
                        .setTotalSteps(600)
                        .setPersonalFinished(true)
                        .setFinishReason("GOAL_REACHED")
                        .build())
                .build();
        WsServerEnvelope parsedAck = WsServerEnvelope.parseFrom(ackEnv.toByteArray());
        assertEquals(WsServerEnvelope.PayloadCase.TELEMETRY_ACK, parsedAck.getPayloadCase());
        assertTrue(parsedAck.getTelemetryAck().getPersonalFinished());

        WsServerEnvelope errEnv = WsServerEnvelope.newBuilder()
                .setError(WsErrorProto.newBuilder().setErrorCode("BAD_BATCH").setMessage("Invalid").build())
                .build();
        assertEquals("BAD_BATCH", WsServerEnvelope.parseFrom(errEnv.toByteArray()).getError().getErrorCode());

        assertEquals(URI.create("ws://localhost:8080/ws/rooms/7"),
                TelemetryWsClient.buildWsUri("http://localhost:8080/api/v1", 7L));
        assertEquals(URI.create("wss://syncmate.example.com/ws/rooms/12"),
                TelemetryWsClient.buildWsUri("https://syncmate.example.com/api/v1/", 12L));
    }

    @Test
    void gpsBreakStartsANewPathWithoutConnectingTheGap() {
        TrajectoryCanvas canvas = new TrajectoryCanvas();
        canvas.setSize(300, 155);
        canvas.setTrack(List.of(
                TrackCoordProto.newBuilder().setLat(55).build(),
                TrackCoordProto.newBuilder().setLat(55.0001).build(),
                TrackCoordProto.newBuilder().setLat(55.01).setBreakBefore(true).build(),
                TrackCoordProto.newBuilder().setLat(55.0101).build()
        ), null, null, "#38BDF8");
        Graphics2D g = new BufferedImage(300, 155, BufferedImage.TYPE_INT_ARGB).createGraphics();
        canvas.paint(g);
        g.dispose();
        int moves = 0, curves = 0;
        for (PathIterator it = canvas.getCachedPath().getPathIterator(null); !it.isDone(); it.next()) {
            int type = it.currentSegment(new double[6]);
            if (type == PathIterator.SEG_MOVETO) moves++;
            if (type == PathIterator.SEG_CUBICTO) curves++;
        }
        assertEquals(2, moves);
        assertEquals(2, curves);
    }

    @Test
    void telemetryCanvasBuildsCachedCatmullRomBezierAndCardPaintsV2Metrics() {
        List<TrackCoordProto> track = List.of(
                TrackCoordProto.newBuilder().setLat(55.7512).setLon(37.6184).setTimestampMs(1000L).build(),
                TrackCoordProto.newBuilder().setLat(55.7515).setLon(37.6189).setTimestampMs(2000L).build(),
                TrackCoordProto.newBuilder().setLat(55.7518).setLon(37.6186).setTimestampMs(3000L).build(),
                TrackCoordProto.newBuilder().setLat(55.7520).setLon(37.6192).setTimestampMs(4000L).build()
        );

        TrajectoryCanvas canvas = new TrajectoryCanvas();
        canvas.setSize(300, 155);
        canvas.setTrack(track, 55.7521, 37.6194, "#38BDF8");

        BufferedImage img = new BufferedImage(300, 155, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = img.createGraphics();
        canvas.paint(g2);
        Path2D firstPath = canvas.getCachedPath();
        assertNotNull(firstPath);

        // Verify path uses smooth cubic Bezier curves (SEG_CUBICTO)
        int cubicCount = 0;
        double[] coords = new double[6];
        for (PathIterator it = firstPath.getPathIterator(null); !it.isDone(); it.next()) {
            if (it.currentSegment(coords) == PathIterator.SEG_CUBICTO) {
                cubicCount++;
            }
        }
        assertTrue(cubicCount >= 3, "Expected Catmull-Rom cubic Bezier segments");

        // Repaint with unchanged track & size reuses cached Path2D instance
        canvas.paint(g2);
        assertSame(firstPath, canvas.getCachedPath());

        // Resize invalidates cache and rebuilds Path2D
        canvas.setSize(360, 180);
        canvas.paint(g2);
        Path2D resizedPath = canvas.getCachedPath();
        assertNotNull(resizedPath);
        assertNotSame(firstPath, resizedPath);
        g2.dispose();

        ParticipantSnapshotProto participant = ParticipantSnapshotProto.newBuilder()
                .setUserId(1L)
                .setUsername("alice")
                .setDisplayName("Alice")
                .setAvatarColor("#22C55E")
                .setHasPosition(true)
                .setLastLat(55.7520)
                .setLastLon(37.6192)
                .setTotalDistanceMeters(1420.0)
                .setCurrentSpeedMps(3.3f)
                .setLastHeartRate(152)
                .setRejectedPoints(2)
                .setElevationGainMeters(45.0)
                .setElevationLossMeters(20.0)
                .setCaloriesBurned(142.0)
                .setTotalSteps(1850)
                .setCadenceSpm(172)
                .setIsPaused(true)
                .setPersonalFinished(true)
                .setActiveDurationSec(754L)
                .setFinishReason("GOAL_REACHED")
                .setWeatherTempC(6.0f)
                .setWeatherWindMps(3.2f)
                .setWeatherSummary("Ясно")
                .setSuspiciousActivity(true)
                .addAllTrack(track)
                .build();

        assertEquals("+6°C • 3.2 м/с • Ясно", ParticipantTelemetryCard.formatWeather(participant));
        assertEquals("↗ +45м ↘ -20м  •  142 ккал  •  1850 ш (172/мин)", ParticipantTelemetryCard.formatMetricsStrip(participant));
        assertEquals("Финиш 12:34 (Цель!)", ParticipantTelemetryCard.formatPersonalFinish(participant));

        ParticipantTelemetryCard card = new ParticipantTelemetryCard();
        card.update(participant, false, 1420.0, 240.0, 55.7521, 37.6194);
        card.update(participant, true, 1420.0, 0.0, 55.7521, 37.6194);
        assertNotNull(card.getPreferredSize());
    }

    @Test
    void activeRoomViewHandlesStopwatchAndMarathonControls() {
        ActiveRoomView view = new ActiveRoomView();
        assertEquals("00:00", ActiveRoomView.formatStopwatch(0L));
        assertEquals("05:09", ActiveRoomView.formatStopwatch(309L));
        assertEquals("01:02:03", ActiveRoomView.formatStopwatch(3723L));

        Instant started = Instant.parse("2026-12-17T08:00:00Z");
        Instant finished = Instant.parse("2026-12-17T08:25:42Z");

        RoomData normalTraining = new RoomData(
                1L, "Run", "PRV-11111111", RoomStatus.TRAINING, "3 км",
                false, false, 2, started, null, 1L, "alice", List.of("alice"),
                List.of(new RoomMember(1L, "alice", "Alice", "#22C55E")),
                List.of(), List.of(), "NORMAL", "DISTANCE_METERS", 3000.0, null, null
        );
        view.renderRoom(normalTraining, 1L);
        assertTrue(view.isPersonalPauseEnabled());
        assertTrue(view.isPersonalFinishEnabled());

        RoomData marathonTraining = new RoomData(
                2L, "Marathon", "PUB-222222", RoomStatus.TRAINING, "10 км",
                true, false, 2, started, null, 1L, "alice", List.of("alice"),
                List.of(new RoomMember(1L, "alice", "Alice", "#22C55E")),
                List.of(), List.of(), "MARATHON", "DISTANCE_METERS", 10000.0, null, null
        );
        view.renderRoom(marathonTraining, 1L);
        assertFalse(view.isPersonalPauseEnabled());
        assertTrue(view.isPersonalFinishEnabled());

        RoomData finishedRoom = new RoomData(
                2L, "Marathon", "PUB-222222", RoomStatus.FINISHED, "10 км",
                true, false, 2, started, finished, 1L, "alice", List.of("alice"),
                List.of(new RoomMember(1L, "alice", "Alice", "#22C55E")),
                List.of(), List.of(), "MARATHON", "DISTANCE_METERS", 10000.0, null, null
        );
        view.renderRoom(finishedRoom, 1L);
        assertEquals("25:42", view.getStopwatchText());
        assertFalse(view.isPersonalPauseEnabled());
        assertFalse(view.isPersonalFinishEnabled());
        assertFalse(view.isStopwatchTimerRunning());
        assertFalse(view.isInterpolationTimerRunning());
    }

    @Test
    void qaFixesCoverLocalizationGoalsTimersComboBoxAndNonFiniteTrackPoints() {
        // Russian localization helpers
        assertEquals("История тренировок", MainController.formatSectionName(AppSection.HISTORY));
        assertEquals("AI Ghost Runner", MainController.formatSectionName(AppSection.AI_GHOST));
        assertEquals("Ожидание", RoomController.formatRoomStatus(RoomStatus.WAITING));
        assertEquals("Тренировка", RoomController.formatRoomStatus(RoomStatus.TRAINING));
        assertEquals("Завершена", RoomController.formatRoomStatus(RoomStatus.FINISHED));
        assertEquals("Цель достигнута", ParticipantTelemetryCard.formatFinishReason("GOAL_REACHED"));
        assertEquals("Досрочный финиш", ParticipantTelemetryCard.formatFinishReason("MANUAL_FINISH"));

        // Combined goal formatting
        RoomData bothGoals = new RoomData(
                1L, "Run", "PRV-11111111", RoomStatus.WAITING, "Темп 5:00/км",
                false, false, 2, null, null, 1L, "alice", List.of("alice"),
                List.of(new RoomMember(1L, "alice", "Alice", "#22C55E")),
                List.of(), List.of(), "NORMAL", "DISTANCE_METERS", 5000.0, null, null
        );
        assertEquals("Темп 5:00/км • 5.00 км", ActiveRoomView.formatGoalTileValue(bothGoals));

        RoomData onlyStructured = new RoomData(
                2L, "Run", "PRV-11111112", RoomStatus.WAITING, "",
                false, false, 2, null, null, 1L, "alice", List.of("alice"),
                List.of(new RoomMember(1L, "alice", "Alice", "#22C55E")),
                List.of(), List.of(), "NORMAL", "DURATION_SEC", 1800.0, null, null
        );
        assertEquals("30 мин", ActiveRoomView.formatGoalTileValue(onlyStructured));

        // UiFactory.comboBox styling
        ThemeManager.apply();
        var combo = UiFactory.comboBox(new String[]{"Без цели", "Дистанция (м)"});
        assertNotNull(combo);
        Object style = combo.getClientProperty("FlatLaf.style");
        assertNotNull(style);
        assertTrue(style.toString().contains("arc: 10"));

        // Timer stops on FINISHED and clearTelemetry()
        ActiveRoomView view = new ActiveRoomView();
        Instant started = Instant.now().minusSeconds(30);
        RoomData activeRoom = new RoomData(
                3L, "Very Long Room Title That Should Truncate Cleanly Without Pushing Badges Offscreen",
                "PUB-333333", RoomStatus.TRAINING, "5 км",
                true, true, 2, started, null, 1L, "alice", List.of("alice"),
                List.of(new RoomMember(1L, "alice", "Alice", "#22C55E")),
                List.of(), List.of(), "MARATHON", "DISTANCE_METERS", 5000.0, null, null
        );
        view.renderRoom(activeRoom, 1L);
        assertTrue(view.isStopwatchTimerRunning());

        ParticipantSnapshotProto p = ParticipantSnapshotProto.newBuilder()
                .setUserId(1L)
                .setUsername("alice")
                .setHasPosition(true)
                .setLastLat(55.7512)
                .setLastLon(37.6184)
                .setTotalDistanceMeters(500.0)
                .build();
        RoomSnapshotProto runningSnap = RoomSnapshotProto.newBuilder()
                .setRoomId(3L)
                .setBroadcastIntervalSec(2)
                .setRoomStatus("TRAINING")
                .addParticipants(p)
                .build();
        view.applyTelemetrySnapshot(runningSnap, 1L);
        assertTrue(view.isInterpolationTimerRunning());

        view.clearTelemetry();
        assertFalse(view.isInterpolationTimerRunning());
        assertFalse(view.isStopwatchTimerRunning());

        RoomSnapshotProto finishedSnap = RoomSnapshotProto.newBuilder()
                .setRoomId(3L)
                .setBroadcastIntervalSec(2)
                .setRoomStatus("FINISHED")
                .addParticipants(p)
                .build();
        view.applyTelemetrySnapshot(finishedSnap, 1L);
        assertFalse(view.isInterpolationTimerRunning());

        // TrajectoryCanvas ignores NaN / Infinity points
        List<TrackCoordProto> dirtyTrack = List.of(
                TrackCoordProto.newBuilder().setLat(Double.NaN).setLon(37.6184).setTimestampMs(1000L).build(),
                TrackCoordProto.newBuilder().setLat(55.7512).setLon(37.6184).setTimestampMs(2000L).build(),
                TrackCoordProto.newBuilder().setLat(55.7515).setLon(Double.POSITIVE_INFINITY).setTimestampMs(3000L).build(),
                TrackCoordProto.newBuilder().setLat(55.7518).setLon(37.6190).setTimestampMs(4000L).build()
        );
        TrajectoryCanvas canvas = new TrajectoryCanvas();
        canvas.setSize(300, 155);
        canvas.setTrack(dirtyTrack, Double.NaN, Double.NEGATIVE_INFINITY, "#22C55E");
        BufferedImage img = new BufferedImage(300, 155, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = img.createGraphics();
        canvas.paint(g2);
        assertNotNull(canvas.getCachedPath());

        List<TrackCoordProto> allInvalid = List.of(
                TrackCoordProto.newBuilder().setLat(Double.NaN).setLon(Double.NaN).setTimestampMs(1000L).build(),
                TrackCoordProto.newBuilder().setLat(Double.POSITIVE_INFINITY).setLon(37.0).setTimestampMs(2000L).build()
        );
        canvas.setTrack(allInvalid, Double.NaN, Double.NaN, "#22C55E");
        canvas.paint(g2);
        assertNull(canvas.getCachedPath());
        g2.dispose();
    }
}
