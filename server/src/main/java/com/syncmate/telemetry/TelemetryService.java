package com.syncmate.telemetry;

import com.syncmate.room.ActivityType;
import com.syncmate.room.GoalType;
import com.syncmate.room.Room;
import com.syncmate.room.RoomMode;
import com.syncmate.room.RoomRepository;
import com.syncmate.room.RoomStatus;
import com.syncmate.room.exception.InvalidRoomStateException;
import com.syncmate.room.exception.RoomAccessDeniedException;
import com.syncmate.room.exception.RoomNotFoundException;
import com.syncmate.telemetry.dto.ParticipantSnapshotDto;
import com.syncmate.telemetry.dto.RoomSnapshotDto;
import com.syncmate.telemetry.dto.TelemetryBatchJsonRequest;
import com.syncmate.telemetry.dto.TelemetryIngestResponse;
import com.syncmate.telemetry.dto.TelemetryPointJsonDto;
import com.syncmate.telemetry.dto.TrackCoordDto;
import com.syncmate.telemetry.external.WeatherElevationService;
import com.syncmate.telemetry.proto.ParticipantSnapshotProto;
import com.syncmate.telemetry.proto.RoomSnapshotProto;
import com.syncmate.telemetry.proto.TelemetryAckProto;
import com.syncmate.telemetry.proto.TelemetryBatchProto;
import com.syncmate.telemetry.proto.TelemetryPointProto;
import com.syncmate.telemetry.proto.TrackCoordProto;
import com.syncmate.user.User;
import com.syncmate.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Service
public class TelemetryService {

    private static final Logger log = LoggerFactory.getLogger(TelemetryService.class);

    public static final int MAX_BATCH_SIZE = 100;
    public static final double MAX_SPEED_MPS = 12.5; // 45 km/h
    public static final double MAX_SINGLE_JUMP_METERS = 150.0;
    public static final double SHORT_JUMP_WINDOW_SEC = 15.0;
    public static final long MAX_FUTURE_SKEW_MS = 30_000L;
    public static final long MIN_START_SKEW_MS = 60_000L;
    public static final int MAX_TRACK_POINTS_IN_SNAPSHOT = 150;
    public static final double ELEVATION_HYSTERESIS_METERS = 2.0;
    public static final double GEO_GOAL_RADIUS_METERS = 30.0;
    public static final double RDP_EPSILON_METERS = 1.8;
    public static final double STEP_KCAL_PER_KG = 0.00045; // ~0.0315 kcal/step at 70 kg (~31.5 kcal per 1000 steps)

    private final RoomRepository roomRepository;
    private final UserRepository userRepository;
    private final TelemetryPointRepository pointRepository;
    private final ParticipantTelemetryStateRepository stateRepository;
    private final WeatherElevationService weatherElevationService;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;
    private final long pauseMinSeconds;
    private final long pauseCooldownSeconds;
    private final ConcurrentHashMap<String, ReentrantLock> participantLocks = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CachedSnapshotTrack> snapshotTrackCache = new ConcurrentHashMap<>();

    private record CachedSnapshotTrack(long lastPointId, int acceptedPoints, Instant lastPointAt, List<TelemetryPoint> simplifiedPoints) {}

    public TelemetryService(
            RoomRepository roomRepository,
            UserRepository userRepository,
            TelemetryPointRepository pointRepository,
            ParticipantTelemetryStateRepository stateRepository,
            WeatherElevationService weatherElevationService,
            ApplicationEventPublisher eventPublisher,
            TransactionTemplate transactionTemplate,
            @Value("${syncmate.telemetry.pause-min-seconds:30}") long pauseMinSeconds,
            @Value("${syncmate.telemetry.pause-cooldown-seconds:120}") long pauseCooldownSeconds
    ) {
        this.roomRepository = roomRepository;
        this.userRepository = userRepository;
        this.pointRepository = pointRepository;
        this.stateRepository = stateRepository;
        this.weatherElevationService = weatherElevationService;
        this.eventPublisher = eventPublisher;
        this.transactionTemplate = transactionTemplate;
        this.pauseMinSeconds = pauseMinSeconds;
        this.pauseCooldownSeconds = pauseCooldownSeconds;
    }

    private <T> T executeSerializedTx(Long roomId, Long userId, Supplier<T> action) {
        String key = roomId + ":" + userId;
        if (participantLocks.size() > 10_000) {
            participantLocks.entrySet().removeIf(e -> !e.getValue().isLocked() && !e.getValue().hasQueuedThreads());
        }
        ReentrantLock lock = participantLocks.computeIfAbsent(key, k -> new ReentrantLock());
        lock.lock();
        try {
            return transactionTemplate.execute(status -> action.get());
        } finally {
            lock.unlock();
        }
    }

    public TelemetryAckProto ingestBatch(Long roomId, Long userId, TelemetryBatchProto batch) {
        return executeSerializedTx(roomId, userId, () -> ingestBatchTx(roomId, userId, batch));
    }

    private TelemetryAckProto ingestBatchTx(Long roomId, Long userId, TelemetryBatchProto batch) {
        if (batch == null || batch.getPointsCount() == 0) {
            throw new IllegalArgumentException("Батч телеметрии не может быть пустым");
        }
        if (batch.getPointsCount() > MAX_BATCH_SIZE) {
            throw new IllegalArgumentException("Превышен максимальный размер батча (" + MAX_BATCH_SIZE + " точек)");
        }

        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException("Комната с ID " + roomId + " не найдена"));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));

        if (!room.getParticipants().contains(user)) {
            throw new RoomAccessDeniedException("Телеметрию могут отправлять только участники комнаты");
        }
        if (room.getStatus() != RoomStatus.TRAINING) {
            throw new InvalidRoomStateException("Телеметрия принимается только во время активной тренировки (TRAINING)");
        }

        ParticipantTelemetryState state = stateRepository.findByRoom_IdAndUser_Id(roomId, userId)
                .orElseGet(() -> new ParticipantTelemetryState(room, user));

        // Each recorder has only one outstanding batch. A lost HTTP response must not
        // change distance, rejection counts or a pending recovery fix on replay.
        String uploadId = batch.getUploadId();
        if (uploadId.length() > 64) throw new IllegalArgumentException("Слишком длинный ID пакета");
        if (!uploadId.isBlank() && uploadId.equals(state.getLastUploadId())) {
            int accepted = state.getLastUploadAccepted();
            return acknowledgement(state, accepted, batch.getPointsCount() - accepted);
        }
        if (state.isPersonalFinished()) {
            throw new InvalidRoomStateException("Вы уже завершили тренировку (" + state.getFinishReason() + ")");
        }
        if (state.isPaused()) {
            throw new InvalidRoomStateException("Тренировка на персональной паузе — снимите паузу для продолжения");
        }

        int schemaVersion = batch.getSchemaVersion() >= 2 ? 2 : 1;
        long nowMs = System.currentTimeMillis();
        Long minAllowedMs = room.getStartedAt() != null
                ? room.getStartedAt().toEpochMilli() - MIN_START_SKEW_MS
                : null;

        List<TelemetryPointProto> sorted = new ArrayList<>(batch.getPointsList());
        sorted.sort(Comparator.comparingLong(TelemetryPointProto::getTimestampMs));

        // Update personal weather once per batch using first valid point coordinates (cached 15 min / ~2km)
        for (TelemetryPointProto p : sorted) {
            if (Double.isFinite(p.getLat()) && Double.isFinite(p.getLon())
                    && p.getLat() >= -90.0 && p.getLat() <= 90.0
                    && p.getLon() >= -180.0 && p.getLon() <= 180.0) {
                Optional<WeatherElevationService.WeatherInfo> wOpt =
                        weatherElevationService.getCurrentWeather(p.getLat(), p.getLon());
                if (wOpt.isPresent()) {
                    WeatherElevationService.WeatherInfo w = wOpt.get();
                    state.setWeatherTempC(w.tempC());
                    state.setWeatherWindMps(w.windMps());
                    state.setWeatherCode(w.weatherCode());
                    state.setWeatherSummary(w.summary());
                }
                break;
            }
        }

        double weightKg = user.getWeightKg();
        ActivityType activity = room.getActivityType();
        double weatherMult = WeatherElevationService.weatherCalorieMultiplier(
                state.getWeatherTempC(), state.getWeatherWindMps());

        int accepted = 0;
        int rejected = 0;
        List<TelemetryPoint> toSave = new ArrayList<>();

        for (TelemetryPointProto p : sorted) {
            if (state.isPersonalFinished()) {
                rejected++;
                continue;
            }

            double lat = p.getLat();
            double lon = p.getLon();
            long tsMs = p.getTimestampMs();

            // 1. Anti-slop: finite coordinates, range, timestamp sanity, accuracy sanity
            if (!Double.isFinite(lat) || !Double.isFinite(lon)
                    || lat < -90.0 || lat > 90.0
                    || lon < -180.0 || lon > 180.0) {
                rejected++;
                continue;
            }
            if (p.hasAccuracyM()) {
                float acc = p.getAccuracyM();
                if (!Float.isFinite(acc) || acc < 0f || acc > 10_000f) {
                    rejected++;
                    continue;
                }
            }
            if (tsMs <= 0L || tsMs > nowMs + MAX_FUTURE_SKEW_MS) {
                rejected++;
                continue;
            }
            if (minAllowedMs != null && tsMs < minAllowedMs) {
                rejected++;
                continue;
            }
            if (state.getLastPointAt() != null && tsMs <= state.getLastPointAt().toEpochMilli()) {
                rejected++;
                continue;
            }

            // 2. v2 optional fields validation
            Double reportedSpeed = null;
            if (p.hasSpeedMps()) {
                float sp = p.getSpeedMps();
                if (!Float.isFinite(sp) || sp < 0f || sp > activity.getMaxSpeedMps()) {
                    rejected++;
                    continue;
                }
                reportedSpeed = (double) sp;
            }

            Integer heartRate = null;
            if (p.hasHeartRate()) {
                int hr = p.getHeartRate();
                if (hr < 30 || hr > 240) {
                    rejected++;
                    continue;
                }
                heartRate = hr;
            }

            Integer steps = null;
            if (p.hasSteps()) {
                int st = p.getSteps();
                if (st < 0 || st > 500_000) {
                    rejected++;
                    continue;
                }
                steps = st;
            }

            // Keep the last accepted fix until a second fix confirms the new segment.
            // A lone spike followed by a return to the original route never moves the anchor.
            double segmentDist = 0.0;
            double computedSpeed = 0.0;
            boolean afterPause = state.getLastPointAt() != null && state.getLastLat() == null;
            if (state.getLastLat() != null && state.getLastLon() != null && state.getLastPointAt() != null) {
                segmentDist = haversineMeters(state.getLastLat(), state.getLastLon(), lat, lon);
                double dtSec = (tsMs - state.getLastPointAt().toEpochMilli()) / 1000.0;
                PendingFix candidate = state.getPendingFix();
                if (candidate != null && tsMs <= candidate.timeMs()) {
                    rejected++;
                    continue;
                }

                boolean jump = !plausibleSegment(segmentDist, dtSec, activity);
                if (candidate != null) {
                    double nextDist = haversineMeters(candidate.lat(), candidate.lon(), lat, lon);
                    double nextSec = (tsMs - candidate.timeMs()) / 1000.0;
                    // Do not credit the original jump just because enough time has now elapsed.
                    if (nextSec > SHORT_JUMP_WINDOW_SEC) {
                        // A stale candidate cannot confirm recovery. Start a fresh pair instead.
                        jump = jump || nextDist < segmentDist;
                    } else if (plausibleSegment(nextDist, nextSec, activity) && (jump || nextDist < segmentDist)) {
                        TelemetryPoint anchor = new TelemetryPoint(room, user, schemaVersion,
                                candidate.lat(), candidate.lon(), null, 0.0, null,
                                Instant.ofEpochMilli(candidate.timeMs()));
                        anchor.setBreakBefore(true);
                        anchor.setAltitudeM(weatherElevationService.getElevationMeters(candidate.lat(), candidate.lon())
                                .orElse(candidate.altitude()));
                        toSave.add(anchor);
                        state.setLastAltitudeM(anchor.getAltitudeM());
                        state.setHighSpeedNoStepsStreak(0);
                        segmentDist = nextDist;
                        dtSec = nextSec;
                        jump = false;
                    }
                }
                if (jump) {
                    // Count the rejected transition once. The provisional fix cannot earn
                    // distance, elevation or goals on its own.
                    state.setPendingFix(new PendingFix(lat, lon, tsMs, deviceAltitude(p)));
                    rejected++;
                    continue;
                }
                computedSpeed = segmentDist / dtSec;
            }
            state.setPendingFix(null);

            // 4. Elevation. Never compare heights on opposite sides of a break.
            Double resolvedAlt = weatherElevationService.getElevationMeters(lat, lon)
                    .orElseGet(() -> deviceAltitude(p));
            double segGain = 0.0;
            double segLoss = 0.0;
            if (resolvedAlt != null) {
                if (state.getLastAltitudeM() != null) {
                    double deltaAlt = resolvedAlt - state.getLastAltitudeM();
                    if (deltaAlt >= ELEVATION_HYSTERESIS_METERS) {
                        segGain = deltaAlt;
                        state.setElevationGainMeters(state.getElevationGainMeters() + segGain);
                        state.setLastAltitudeM(resolvedAlt);
                    } else if (deltaAlt <= -ELEVATION_HYSTERESIS_METERS) {
                        segLoss = -deltaAlt;
                        state.setElevationLossMeters(state.getElevationLossMeters() + segLoss);
                        state.setLastAltitudeM(resolvedAlt);
                    }
                } else {
                    state.setLastAltitudeM(resolvedAlt);
                }
            }

            // 5. Step counter & anti-scooter heuristic (disabled for non-step activities like CYCLING)
            int deltaSteps = 0;
            if (activity.usesSteps() && steps != null) {
                int prevSteps = state.getTotalSteps();
                if (steps >= prevSteps) {
                    deltaSteps = steps - prevSteps;
                    state.setTotalSteps(steps);
                }
                if (computedSpeed > activity.getNoStepsSpeedThresholdMps() && segmentDist > 10.0 && deltaSteps == 0) {
                    state.setHighSpeedNoStepsStreak(state.getHighSpeedNoStepsStreak() + 1);
                    if (state.getHighSpeedNoStepsStreak() >= 3) {
                        state.setSuspiciousActivity(true);
                    }
                } else if (deltaSteps > 0) {
                    state.setHighSpeedNoStepsStreak(0);
                }
            }

            // 6. Calories: activity-specific step energy, displacement/incline energy, and weather surcharge
            double stepCalories = (activity.usesSteps() && deltaSteps > 0)
                    ? activity.getStepKcalPerKg() * weightKg * deltaSteps
                    : 0.0;

            double moveCalories = 0.0;
            if (segmentDist > 0.0) {
                double eFlat = activity.getFlatKcalPerKgPerKm() * weightKg * (segmentDist / 1000.0);
                double eElev = 0.012 * weightKg * segGain - 0.003 * weightKg * segLoss;
                moveCalories = Math.max(0.7 * eFlat, eFlat + eElev);
            }

            double baseCalories = stepCalories + moveCalories;
            double weatherCalories = baseCalories * Math.max(0.0, weatherMult - 1.0);
            double segCalories = baseCalories + weatherCalories;
            if (segCalories > 0.0) {
                state.setCaloriesBurned(state.getCaloriesBurned() + segCalories);
            }

            Instant recordedAt = Instant.ofEpochMilli(tsMs);
            int pointVersion = (schemaVersion >= 2 || reportedSpeed != null || heartRate != null) ? 2 : 1;

            TelemetryPoint entity = new TelemetryPoint(
                    room, user, pointVersion, lat, lon, reportedSpeed, computedSpeed, heartRate, recordedAt
            );
            entity.setBreakBefore(afterPause);
            entity.setAltitudeM(resolvedAlt);
            entity.setSteps(steps);
            toSave.add(entity);

            if (state.getFirstPointAt() == null) {
                state.setFirstPointAt(recordedAt);
            }
            state.setTotalDistanceMeters(state.getTotalDistanceMeters() + segmentDist);
            state.setLastLat(lat);
            state.setLastLon(lon);
            state.setLastPointAt(recordedAt);
            double effectiveSpeed = (reportedSpeed != null && segmentDist == 0.0) ? reportedSpeed : computedSpeed;
            state.setLastSpeedMps(effectiveSpeed);
            if (heartRate != null) {
                state.setLastHeartRate(heartRate);
            }
            long rawElapsed = Math.max(0L, (tsMs - state.getFirstPointAt().toEpochMilli()) / 1000L);
            long activeSec = Math.max(0L, rawElapsed - state.getTotalPausedSec());
            state.setActiveDurationSec(activeSec);
            state.setAvgSpeedMps(activeSec > 0L ? state.getTotalDistanceMeters() / activeSec : effectiveSpeed);
            if (activeSec > 0L && state.getTotalSteps() > 0) {
                state.setCadenceSpm((int) Math.round(state.getTotalSteps() * 60.0 / activeSec));
            }

            accepted++;

            // 7. Auto-finish check against structured room goal
            if (isGoalReached(room, state, lat, lon)) {
                state.setPersonalFinished(true);
                state.setPersonalFinishedAt(recordedAt);
                state.setFinishReason("GOAL_REACHED");
                log.info("Participant reached room goal: roomId={}, userId={}, goalType={}, dist={}m, cal={}",
                        roomId, userId, room.getGoalType(),
                        Math.round(state.getTotalDistanceMeters()), Math.round(state.getCaloriesBurned()));
            }
        }

        if (!toSave.isEmpty()) {
            pointRepository.saveAll(toSave);
        }

        if (!uploadId.isBlank()) state.rememberUpload(uploadId, accepted);
        state.setAcceptedPointsCount(state.getAcceptedPointsCount() + accepted);
        state.setRejectedPointsCount(state.getRejectedPointsCount() + rejected);
        stateRepository.save(state);

        if (accepted > 0 || rejected > 0) {
            eventPublisher.publishEvent(new TelemetryUpdatedEvent(roomId));
        }

        return acknowledgement(state, accepted, rejected);
    }

    private static TelemetryAckProto acknowledgement(ParticipantTelemetryState state, int accepted, int rejected) {
        TelemetryAckProto.Builder ack = TelemetryAckProto.newBuilder()
                .setAcceptedCount(accepted)
                .setRejectedCount(rejected)
                .setTotalDistanceMeters(state.getTotalDistanceMeters())
                .setCurrentSpeedMps((float) state.getLastSpeedMps())
                .setAvgSpeedMps((float) state.getAvgSpeedMps())
                .setElevationGainMeters(state.getElevationGainMeters())
                .setCaloriesBurned(state.getCaloriesBurned())
                .setTotalSteps(state.getTotalSteps())
                .setPersonalFinished(state.isPersonalFinished())
                .setFinishReason(state.getFinishReason());
        if (state.getLastHeartRate() != null) {
            ack.setLastHeartRate(state.getLastHeartRate());
        }
        return ack.build();
    }

    public RoomSnapshotProto pausePersonal(Long roomId, Long userId) {
        return executeSerializedTx(roomId, userId, () -> pausePersonalTx(roomId, userId));
    }

    private RoomSnapshotProto pausePersonalTx(Long roomId, Long userId) {
        Room room = requireParticipantInTraining(roomId, userId);
        if (room.getRoomMode() == RoomMode.MARATHON) {
            throw new InvalidRoomStateException("В режиме марафона паузы запрещены — доступно только досрочное завершение");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        ParticipantTelemetryState state = stateRepository.findByRoom_IdAndUser_Id(roomId, userId)
                .orElseGet(() -> new ParticipantTelemetryState(room, user));

        if (state.isPersonalFinished()) {
            throw new InvalidRoomStateException("Тренировка уже завершена");
        }
        if (state.isPaused()) {
            return buildRoomSnapshotProto(roomId);
        }

        Instant now = Instant.now();
        if (state.getLastResumedAt() != null) {
            long sinceResume = now.getEpochSecond() - state.getLastResumedAt().getEpochSecond();
            if (sinceResume < pauseCooldownSeconds) {
                long left = pauseCooldownSeconds - sinceResume;
                throw new InvalidRoomStateException(
                        "Повторная пауза доступна через " + left + " сек. (защита от злоупотребления паузой)");
            }
        }

        if (state.getFirstPointAt() != null) {
            long rawElapsed = Math.max(0L, now.getEpochSecond() - state.getFirstPointAt().getEpochSecond());
            long activeSec = Math.max(0L, rawElapsed - state.getTotalPausedSec());
            state.setActiveDurationSec(Math.max(state.getActiveDurationSec(), activeSec));
        }
        state.setPendingFix(null);
        state.setPaused(true);
        state.setPausedAt(now);
        stateRepository.save(state);
        eventPublisher.publishEvent(new TelemetryUpdatedEvent(roomId));
        log.info("Participant paused: roomId={}, userId={}", roomId, userId);
        return buildRoomSnapshotProto(roomId);
    }

    public RoomSnapshotProto resumePersonal(Long roomId, Long userId) {
        return executeSerializedTx(roomId, userId, () -> resumePersonalTx(roomId, userId));
    }

    private RoomSnapshotProto resumePersonalTx(Long roomId, Long userId) {
        Room room = requireParticipantInTraining(roomId, userId);
        ParticipantTelemetryState state = stateRepository.findByRoom_IdAndUser_Id(roomId, userId)
                .orElseThrow(() -> new InvalidRoomStateException("Вы не находитесь на паузе"));

        if (!state.isPaused()) {
            return buildRoomSnapshotProto(roomId);
        }

        Instant now = Instant.now();
        long pausedSec = state.getPausedAt() != null
                ? Math.max(0L, now.getEpochSecond() - state.getPausedAt().getEpochSecond())
                : pauseMinSeconds;
        if (pausedSec < pauseMinSeconds) {
            long left = pauseMinSeconds - pausedSec;
            throw new InvalidRoomStateException(
                    "Минимальная длительность паузы " + pauseMinSeconds + " сек. (осталось " + left + " сек.)");
        }

        if (state.getFirstPointAt() != null) {
            state.setTotalPausedSec(state.getTotalPausedSec() + pausedSec);
        }
        state.setPaused(false);
        state.setPausedAt(null);
        state.setLastResumedAt(now);
        // Break segment continuity so movement during pause is NOT counted as distance/calories
        state.setLastLat(null);
        state.setLastLon(null);
        state.setLastAltitudeM(null);
        stateRepository.save(state);
        eventPublisher.publishEvent(new TelemetryUpdatedEvent(roomId));
        log.info("Participant resumed: roomId={}, userId={}, pausedSec={}", roomId, userId, pausedSec);
        return buildRoomSnapshotProto(roomId);
    }

    public RoomSnapshotProto finishPersonal(Long roomId, Long userId) {
        return executeSerializedTx(roomId, userId, () -> finishPersonalTx(roomId, userId));
    }

    private RoomSnapshotProto finishPersonalTx(Long roomId, Long userId) {
        Room room = requireParticipantInTraining(roomId, userId);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        ParticipantTelemetryState state = stateRepository.findByRoom_IdAndUser_Id(roomId, userId)
                .orElseGet(() -> new ParticipantTelemetryState(room, user));

        if (state.isPersonalFinished()) {
            return buildRoomSnapshotProto(roomId);
        }

        Instant now = Instant.now();
        if (state.isPaused() && state.getPausedAt() != null) {
            long pausedSec = Math.max(0L, now.getEpochSecond() - state.getPausedAt().getEpochSecond());
            if (state.getFirstPointAt() != null) {
                state.setTotalPausedSec(state.getTotalPausedSec() + pausedSec);
            }
            state.setPaused(false);
            state.setPausedAt(null);
        }
        state.setPersonalFinished(true);
        state.setPendingFix(null);
        state.setPersonalFinishedAt(now);
        state.setFinishReason("MANUAL_FINISH");
        Instant startRef = state.getFirstPointAt() != null ? state.getFirstPointAt() : room.getStartedAt();
        if (startRef != null) {
            long elapsed = Math.max(0L, now.getEpochSecond() - startRef.getEpochSecond() - state.getTotalPausedSec());
            state.setActiveDurationSec(Math.max(state.getActiveDurationSec(), elapsed));
        }
        stateRepository.save(state);
        eventPublisher.publishEvent(new TelemetryUpdatedEvent(roomId));
        log.info("Participant finished personally: roomId={}, userId={}", roomId, userId);
        return buildRoomSnapshotProto(roomId);
    }

    private Room requireParticipantInTraining(Long roomId, Long userId) {
        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException("Комната с ID " + roomId + " не найдена"));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        if (!room.getParticipants().contains(user)) {
            throw new RoomAccessDeniedException("Доступно только участникам комнаты");
        }
        if (room.getStatus() != RoomStatus.TRAINING) {
            throw new InvalidRoomStateException("Доступно только во время активной тренировки (TRAINING)");
        }
        return room;
    }

    private static boolean isGoalReached(Room room, ParticipantTelemetryState state, double lat, double lon) {
        GoalType gt = room.getGoalType();
        if (gt == null || gt == GoalType.NONE) {
            return false;
        }
        Double gv = room.getGoalValue();
        return switch (gt) {
            case DISTANCE_METERS -> gv != null && gv > 0 && state.getTotalDistanceMeters() >= gv;
            case DURATION_SEC -> gv != null && gv > 0 && state.getActiveDurationSec() >= gv;
            case CALORIES -> gv != null && gv > 0 && state.getCaloriesBurned() >= gv;
            case GEO_POINT -> room.getGoalLat() != null && room.getGoalLon() != null
                    && haversineMeters(lat, lon, room.getGoalLat(), room.getGoalLon()) <= GEO_GOAL_RADIUS_METERS;
            case NONE -> false;
        };
    }

    public TelemetryIngestResponse ingestJsonBatch(Long roomId, Long userId, TelemetryBatchJsonRequest request) {
        if (request == null || request.points() == null || request.points().isEmpty()) {
            throw new IllegalArgumentException("Батч телеметрии не может быть пустым");
        }
        TelemetryBatchProto.Builder protoBuilder = TelemetryBatchProto.newBuilder()
                .setSchemaVersion(request.schemaVersion() != null ? request.schemaVersion() : 1);

        if (request.uploadId() != null) protoBuilder.setUploadId(request.uploadId());
        for (TelemetryPointJsonDto p : request.points()) {
            if (p == null) {
                protoBuilder.addPoints(TelemetryPointProto.newBuilder().setLat(Double.NaN).setLon(Double.NaN).setTimestampMs(0L));
                continue;
            }
            double lat = p.lat() != null ? p.lat() : Double.NaN;
            double lon = p.lon() != null ? p.lon() : Double.NaN;
            long tsMs = resolveTimestampMs(p);
            TelemetryPointProto.Builder pt = TelemetryPointProto.newBuilder()
                    .setLat(lat)
                    .setLon(lon)
                    .setTimestampMs(tsMs);
            if (p.speedMps() != null) {
                pt.setSpeedMps(p.speedMps());
            }
            if (p.heartRate() != null) {
                pt.setHeartRate(p.heartRate());
            }
            if (p.altitudeM() != null) {
                pt.setAltitudeM(p.altitudeM());
            }
            if (p.steps() != null) {
                pt.setSteps(p.steps());
            }
            if (p.accuracyM() != null) {
                pt.setAccuracyM(p.accuracyM());
            }
            protoBuilder.addPoints(pt);
        }

        TelemetryAckProto ack = ingestBatch(roomId, userId, protoBuilder.build());
        return new TelemetryIngestResponse(
                ack.getAcceptedCount(),
                ack.getRejectedCount(),
                ack.getTotalDistanceMeters(),
                ack.getCurrentSpeedMps(),
                ack.getAvgSpeedMps(),
                ack.hasLastHeartRate() ? ack.getLastHeartRate() : null,
                ack.getElevationGainMeters(),
                ack.getCaloriesBurned(),
                ack.getTotalSteps(),
                ack.getPersonalFinished(),
                ack.getFinishReason()
        );
    }

    @Transactional(readOnly = true)
    public RoomSnapshotProto buildRoomSnapshotProto(Long roomId) {
        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException("Комната с ID " + roomId + " не найдена"));

        Map<Long, ParticipantTelemetryState> stateByUserId = stateRepository
                .findByRoom_IdOrderByTotalDistanceMetersDesc(roomId)
                .stream()
                .collect(Collectors.toMap(s -> s.getUser().getId(), Function.identity(), (a, b) -> a));

        List<User> participants = room.getParticipants().stream()
                .sorted(Comparator
                        .<User>comparingDouble(u -> {
                            ParticipantTelemetryState st = stateByUserId.get(u.getId());
                            return st != null ? -st.getTotalDistanceMeters() : 0.0;
                        })
                        .thenComparing(User::getId))
                .toList();

        long snapshotNowMs = System.currentTimeMillis();
        RoomSnapshotProto.Builder snapshot = RoomSnapshotProto.newBuilder()
                .setRoomId(room.getId())
                .setServerTimeMs(snapshotNowMs)
                .setBroadcastIntervalSec(room.getBroadcastIntervalSec())
                .setRoomStatus(room.getStatus().name())
                .setRoomMode(room.getRoomMode().name())
                .setActivityType(room.getActivityType().name())
                .setGoalType(room.getGoalType().name())
                .setGoalValue(room.getGoalValue() != null ? room.getGoalValue() : 0.0)
                .setStartedAtMs(room.getStartedAt() != null ? room.getStartedAt().toEpochMilli() : 0L)
                .setFinishedAtMs(room.getFinishedAt() != null ? room.getFinishedAt().toEpochMilli() : 0L);

        for (User u : participants) {
            ParticipantTelemetryState st = stateByUserId.get(u.getId());
            List<TelemetryPoint> sampled = resolveSimplifiedTrack(roomId, u.getId(), st);

            ParticipantSnapshotProto.Builder pb = ParticipantSnapshotProto.newBuilder()
                    .setUserId(u.getId())
                    .setUsername(u.getUsername())
                    .setDisplayName(u.getDisplayName() != null ? u.getDisplayName() : "")
                    .setAvatarColor(u.getAvatarColor() != null ? u.getAvatarColor() : "#22C55E");

            if (st != null) {
                boolean hasPos = st.getLastLat() != null && st.getLastLon() != null;
                pb.setHasPosition(hasPos);
                if (hasPos) {
                    pb.setLastLat(st.getLastLat());
                    pb.setLastLon(st.getLastLon());
                }
                long liveActiveDurationSec = st.getActiveDurationSec();
                if (room.getStatus() == RoomStatus.TRAINING
                        && !st.isPaused()
                        && !st.isPersonalFinished()
                        && st.getFirstPointAt() != null) {
                    long rawElapsed = Math.max(0L, (snapshotNowMs - st.getFirstPointAt().toEpochMilli()) / 1000L);
                    long computedActive = Math.max(0L, rawElapsed - st.getTotalPausedSec());
                    liveActiveDurationSec = Math.max(liveActiveDurationSec, computedActive);
                }
                pb.setTotalDistanceMeters(st.getTotalDistanceMeters())
                        .setCurrentSpeedMps((float) st.getLastSpeedMps())
                        .setAvgSpeedMps((float) st.getAvgSpeedMps())
                        .setAcceptedPoints(st.getAcceptedPointsCount())
                        .setRejectedPoints(st.getRejectedPointsCount())
                        .setLastPointAtMs(st.getLastPointAt() != null ? st.getLastPointAt().toEpochMilli() : 0L)
                        .setElevationGainMeters(st.getElevationGainMeters())
                        .setElevationLossMeters(st.getElevationLossMeters())
                        .setCaloriesBurned(st.getCaloriesBurned())
                        .setTotalSteps(st.getTotalSteps())
                        .setCadenceSpm(st.getCadenceSpm())
                        .setIsPaused(st.isPaused())
                        .setPersonalFinished(st.isPersonalFinished())
                        .setPersonalFinishedAtMs(st.getPersonalFinishedAt() != null ? st.getPersonalFinishedAt().toEpochMilli() : 0L)
                        .setActiveDurationSec(liveActiveDurationSec)
                        .setFinishReason(st.getFinishReason())
                        .setWeatherSummary(st.getWeatherSummary())
                        .setSuspiciousActivity(st.isSuspiciousActivity());
                if (st.getLastHeartRate() != null) {
                    pb.setLastHeartRate(st.getLastHeartRate());
                }
                if (st.getWeatherTempC() != null) {
                    pb.setWeatherTempC(st.getWeatherTempC());
                }
                if (st.getWeatherWindMps() != null) {
                    pb.setWeatherWindMps(st.getWeatherWindMps());
                }
                if (st.getWeatherCode() != null) {
                    pb.setWeatherCode(st.getWeatherCode());
                }
            } else {
                pb.setHasPosition(false);
            }

            for (TelemetryPoint pt : sampled) {
                TrackCoordProto.Builder tb = TrackCoordProto.newBuilder()
                        .setBreakBefore(pt.isBreakBefore())
                        .setLat(pt.getLat())
                        .setLon(pt.getLon())
                        .setTimestampMs(pt.getRecordedAt().toEpochMilli());
                if (pt.getAltitudeM() != null) {
                    tb.setAltitudeM(pt.getAltitudeM().floatValue());
                }
                pb.addTrack(tb);
            }
            snapshot.addParticipants(pb);
        }

        return snapshot.build();
    }

    private List<TelemetryPoint> resolveSimplifiedTrack(Long roomId, Long userId, ParticipantTelemetryState st) {
        if (st == null || st.getAcceptedPointsCount() <= 0) {
            return List.of();
        }
        String key = roomId + ":" + userId;
        int accepted = st.getAcceptedPointsCount();
        Instant lastAt = st.getLastPointAt();
        CachedSnapshotTrack cached = snapshotTrackCache.get(key);
        if (cached != null && cached.acceptedPoints() == accepted && Objects.equals(cached.lastPointAt(), lastAt)) {
            return cached.simplifiedPoints();
        }

        List<TelemetryPoint> sampled;
        long maxId;
        if (cached != null && accepted > cached.acceptedPoints() && cached.lastPointId() > 0L) {
            List<TelemetryPoint> delta = pointRepository.findByRoom_IdAndUser_IdAndIdGreaterThanOrderByRecordedAtAscIdAsc(
                    roomId, userId, cached.lastPointId());
            if (delta.isEmpty()) {
                return cached.simplifiedPoints();
            }
            List<TelemetryPoint> combined = new ArrayList<>(cached.simplifiedPoints().size() + delta.size());
            combined.addAll(cached.simplifiedPoints());
            combined.addAll(delta);
            sampled = simplifyForSnapshot(combined, MAX_TRACK_POINTS_IN_SNAPSHOT);
            maxId = delta.get(delta.size() - 1).getId();
        } else {
            List<TelemetryPoint> rawTrack = pointRepository.findByRoom_IdAndUser_IdOrderByRecordedAtAscIdAsc(roomId, userId);
            if (rawTrack.isEmpty()) {
                return List.of();
            }
            sampled = simplifyForSnapshot(rawTrack, MAX_TRACK_POINTS_IN_SNAPSHOT);
            maxId = rawTrack.get(rawTrack.size() - 1).getId();
        }

        if (snapshotTrackCache.size() > 4096) {
            snapshotTrackCache.clear();
        }
        List<TelemetryPoint> immutable = List.copyOf(sampled);
        snapshotTrackCache.put(key, new CachedSnapshotTrack(maxId, accepted, lastAt, immutable));
        return immutable;
    }

    @Transactional(readOnly = true)
    public RoomSnapshotProto getSnapshotForParticipant(Long roomId, Long userId) {
        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException("Комната с ID " + roomId + " не найдена"));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        if (!room.getParticipants().contains(user)) {
            throw new RoomAccessDeniedException("Телеметрия доступна только участникам комнаты");
        }
        return buildRoomSnapshotProto(roomId);
    }

    @Transactional(readOnly = true)
    public RoomSnapshotDto toSnapshotDto(RoomSnapshotProto proto) {
        List<ParticipantSnapshotDto> parts = proto.getParticipantsList().stream()
                .map(p -> new ParticipantSnapshotDto(
                        p.getUserId(),
                        p.getUsername(),
                        p.getDisplayName().isBlank() ? null : p.getDisplayName(),
                        p.getAvatarColor(),
                        p.getHasPosition(),
                        p.getHasPosition() ? p.getLastLat() : null,
                        p.getHasPosition() ? p.getLastLon() : null,
                        p.getTotalDistanceMeters(),
                        p.getCurrentSpeedMps(),
                        p.getAvgSpeedMps(),
                        p.hasLastHeartRate() ? p.getLastHeartRate() : null,
                        p.getAcceptedPoints(),
                        p.getRejectedPoints(),
                        p.getLastPointAtMs(),
                        p.getTrackList().stream()
                                .map(t -> new TrackCoordDto(t.getLat(), t.getLon(), t.getTimestampMs(),
                                        t.hasAltitudeM() ? t.getAltitudeM() : null, t.getBreakBefore()))
                                .toList(),
                        p.getElevationGainMeters(),
                        p.getElevationLossMeters(),
                        p.getCaloriesBurned(),
                        p.getTotalSteps(),
                        p.getCadenceSpm(),
                        p.getIsPaused(),
                        p.getPersonalFinished(),
                        p.getPersonalFinishedAtMs(),
                        p.getActiveDurationSec(),
                        p.getFinishReason(),
                        p.hasWeatherTempC() ? p.getWeatherTempC() : null,
                        p.hasWeatherWindMps() ? p.getWeatherWindMps() : null,
                        p.hasWeatherCode() ? p.getWeatherCode() : null,
                        p.getWeatherSummary(),
                        p.getSuspiciousActivity()
                ))
                .toList();
        return new RoomSnapshotDto(
                proto.getRoomId(),
                proto.getServerTimeMs(),
                proto.getBroadcastIntervalSec(),
                proto.getRoomStatus(),
                proto.getRoomMode(),
                proto.getActivityType().isBlank() ? ActivityType.RUNNING.name() : proto.getActivityType(),
                proto.getGoalType(),
                proto.getGoalValue(),
                proto.getStartedAtMs(),
                proto.getFinishedAtMs(),
                parts
        );
    }

    @Transactional(readOnly = true)
    public List<TrackCoordDto> getUserTrack(Long roomId, Long requesterId, Long targetUserId) {
        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException("Комната с ID " + roomId + " не найдена"));
        User requester = userRepository.findById(requesterId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));
        if (!room.getParticipants().contains(requester)) {
            throw new RoomAccessDeniedException("Трек доступен только участникам комнаты");
        }
        Long effectiveTarget = targetUserId != null ? targetUserId : requesterId;
        return pointRepository.findByRoom_IdAndUser_IdOrderByRecordedAtAscIdAsc(roomId, effectiveTarget)
                .stream()
                .map(p -> new TrackCoordDto(p.getLat(), p.getLon(), p.getRecordedAt().toEpochMilli(),
                        p.getAltitudeM() != null ? p.getAltitudeM().floatValue() : null, p.isBreakBefore()))
                .toList();
    }

    @Transactional(readOnly = true)
    public int getBroadcastIntervalSec(Long roomId) {
        return roomRepository.findById(roomId)
                .map(Room::getBroadcastIntervalSec)
                .orElse(2);
    }

    private static boolean plausibleSegment(double meters, double seconds, ActivityType activity) {
        return seconds > 0 && meters <= activity.getMaxSpeedMps() * seconds
                && (meters <= activity.getMaxSingleJumpMeters() || seconds >= SHORT_JUMP_WINDOW_SEC);
    }

    private static Double deviceAltitude(TelemetryPointProto point) {
        return point.hasAltitudeM() && point.getAltitudeM() > -500f && point.getAltitudeM() < 9000f
                ? (double) point.getAltitudeM() : null;
    }

    private static long resolveTimestampMs(TelemetryPointJsonDto p) {
        if (p.timestampMs() != null) {
            return p.timestampMs();
        }
        if (p.timestamp() != null && !p.timestamp().isBlank()) {
            try {
                return Instant.parse(p.timestamp().trim()).toEpochMilli();
            } catch (Exception ignored) {
                return 0L;
            }
        }
        return 0L;
    }

    /**
     * Prepares a clean, alias-free track for snapshot cards (<= maxPoints):
     * - Preserves full route shape via adaptive RDP on long linear routes.
     * - On multi-lap / looping tracks (stadium, park loops, simulator), avoids uniform index skipping
     *   across laps (which creates chord-aliasing spirographs) by keeping the most recent crisp window.
     */
    static List<TelemetryPoint> simplifyForSnapshot(List<TelemetryPoint> rawTrack, int maxPoints) {
        if (rawTrack == null || rawTrack.isEmpty() || maxPoints <= 0) return List.of();
        // Simplify each continuous path separately. Keep the newest sections first
        // when there is not enough room in the live snapshot for the full history.
        Deque<TelemetryPoint> result = new ArrayDeque<>();
        int end = rawTrack.size();
        for (int i = end - 1; i >= 0 && result.size() < maxPoints; i--) {
            if (i != 0 && !rawTrack.get(i).isBreakBefore()) continue;
            List<TelemetryPoint> section = simplifySection(rawTrack.subList(i, end), maxPoints);
            for (int j = section.size() - 1; j >= 0 && result.size() < maxPoints; j--) {
                result.addFirst(section.get(j));
            }
            end = i;
        }
        return new ArrayList<>(result);
    }

    private static List<TelemetryPoint> simplifySection(List<TelemetryPoint> rawTrack, int maxPoints) {
        if (rawTrack.size() <= 4 || maxPoints < 2) {
            return rawTrack;
        }

        double originLat = rawTrack.get(0).getLat();
        double originLon = rawTrack.get(0).getLon();
        double cosLat = Math.max(1e-6, Math.cos(Math.toRadians(originLat)));

        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
        double pathLen = 0.0;
        double prevX = 0.0, prevY = 0.0;

        for (int i = 0; i < rawTrack.size(); i++) {
            double x = (rawTrack.get(i).getLon() - originLon) * cosLat * 111_320.0;
            double y = (rawTrack.get(i).getLat() - originLat) * 111_320.0;
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
            if (i > 0) {
                pathLen += Math.hypot(x - prevX, y - prevY);
            }
            prevX = x;
            prevY = y;
        }
        double diag = Math.hypot(maxX - minX, maxY - minY);

        List<TelemetryPoint> simplified = simplifyRdp(rawTrack, RDP_EPSILON_METERS);
        if (simplified.size() <= maxPoints) {
            return simplified;
        }

        boolean isLoopingTrack = diag > 1.0 && (pathLen / diag) >= 3.5;
        if (!isLoopingTrack && diag > 10.0) {
            double eps = RDP_EPSILON_METERS;
            double maxEps = Math.max(RDP_EPSILON_METERS, diag * 0.03);
            for (int iter = 0; iter < 5 && simplified.size() > maxPoints && eps < maxEps; iter++) {
                eps = Math.min(maxEps, eps * 2.0);
                simplified = simplifyRdp(rawTrack, eps);
            }
            if (simplified.size() <= maxPoints) {
                return simplified;
            }
        }

        // Tail window of the most recent crisp vertices — zero chord-aliasing across laps!
        int fromIdx = Math.max(0, simplified.size() - maxPoints);
        return new ArrayList<>(simplified.subList(fromIdx, simplified.size()));
    }

    /**
     * Ramer-Douglas-Peucker simplification in local metric space (reduces redundant collinear points while keeping curves).
     */
    static List<TelemetryPoint> simplifyRdp(List<TelemetryPoint> points, double epsilonMeters) {
        if (points.size() <= 4 || epsilonMeters <= 0.0) {
            return points;
        }
        double originLat = points.get(0).getLat();
        double originLon = points.get(0).getLon();
        double cosLat = Math.max(1e-6, Math.cos(Math.toRadians(originLat)));

        double[] xs = new double[points.size()];
        double[] ys = new double[points.size()];
        for (int i = 0; i < points.size(); i++) {
            xs[i] = (points.get(i).getLon() - originLon) * cosLat * 111_320.0;
            ys[i] = (points.get(i).getLat() - originLat) * 111_320.0;
        }
        boolean[] keep = new boolean[points.size()];
        keep[0] = true;
        keep[points.size() - 1] = true;
        rdpRecurse(xs, ys, 0, points.size() - 1, epsilonMeters, keep);

        List<TelemetryPoint> out = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            if (keep[i]) {
                out.add(points.get(i));
            }
        }
        return out;
    }

    private static void rdpRecurse(double[] xs, double[] ys, int startIdx, int endIdx, double eps, boolean[] keep) {
        Deque<int[]> stack = new ArrayDeque<>();
        stack.push(new int[]{startIdx, endIdx});
        while (!stack.isEmpty()) {
            int[] seg = stack.pop();
            int start = seg[0];
            int end = seg[1];
            if (end <= start + 1) {
                continue;
            }
            double maxDist = -1.0;
            int maxIdx = -1;
            double x1 = xs[start], y1 = ys[start];
            double x2 = xs[end], y2 = ys[end];
            double dx = x2 - x1;
            double dy = y2 - y1;
            double lenSq = dx * dx + dy * dy;

            for (int i = start + 1; i < end; i++) {
                double dist;
                if (lenSq < 1e-9) {
                    dist = Math.hypot(xs[i] - x1, ys[i] - y1);
                } else {
                    double t = Math.max(0.0, Math.min(1.0, ((xs[i] - x1) * dx + (ys[i] - y1) * dy) / lenSq));
                    dist = Math.hypot(xs[i] - (x1 + t * dx), ys[i] - (y1 + t * dy));
                }
                if (dist > maxDist) {
                    maxDist = dist;
                    maxIdx = i;
                }
            }

            if (maxDist > eps && maxIdx > start) {
                keep[maxIdx] = true;
                stack.push(new int[]{maxIdx, end});
                stack.push(new int[]{start, maxIdx});
            }
        }
    }

    public static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        final double R = 6_371_000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return R * c;
    }
}
