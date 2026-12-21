package com.syncmate.history;

import com.syncmate.history.dto.HistoryPageResponse;
import com.syncmate.history.dto.HistoryTotalsDto;
import com.syncmate.history.dto.WorkoutHistoryDetailDto;
import com.syncmate.history.dto.WorkoutHistoryParticipantDto;
import com.syncmate.history.dto.WorkoutHistorySummaryDto;
import com.syncmate.room.Room;
import com.syncmate.room.RoomRepository;
import com.syncmate.room.exception.RoomAccessDeniedException;
import com.syncmate.room.exception.RoomNotFoundException;
import com.syncmate.telemetry.ParticipantTelemetryState;
import com.syncmate.telemetry.ParticipantTelemetryStateRepository;
import com.syncmate.telemetry.TelemetryPointRepository;
import com.syncmate.telemetry.dto.TrackCoordDto;
import com.syncmate.user.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
public class HistoryService {

    private final ParticipantTelemetryStateRepository stateRepository;
    private final TelemetryPointRepository pointRepository;
    private final RoomRepository roomRepository;

    public HistoryService(
            ParticipantTelemetryStateRepository stateRepository,
            TelemetryPointRepository pointRepository,
            RoomRepository roomRepository
    ) {
        this.stateRepository = stateRepository;
        this.pointRepository = pointRepository;
        this.roomRepository = roomRepository;
    }

    @Transactional(readOnly = true)
    public HistoryPageResponse getUserHistory(Long userId, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(50, Math.max(1, size));

        Page<ParticipantTelemetryState> statesPage =
                stateRepository.findHistoryByUserId(userId, PageRequest.of(safePage, safeSize));

        List<WorkoutHistorySummaryDto> items = statesPage.getContent().stream()
                .map(s -> {
                    List<ParticipantTelemetryState> roomStates = stateRepository.findDetailedByRoomId(s.getRoom().getId());
                    int count = Math.max(1, roomStates.size());
                    int rank = 1;
                    for (int i = 0; i < roomStates.size(); i++) {
                        if (Objects.equals(roomStates.get(i).getUser().getId(), userId)) {
                            rank = i + 1;
                            break;
                        }
                    }
                    return toSummaryDto(s, count, rank);
                })
                .toList();

        HistoryTotalsDto totals = computeTotals(userId);
        return new HistoryPageResponse(
                items,
                statesPage.getNumber(),
                statesPage.getSize(),
                statesPage.getTotalElements(),
                statesPage.getTotalPages(),
                statesPage.hasNext(),
                totals
        );
    }

    @Transactional(readOnly = true)
    public WorkoutHistoryDetailDto getWorkoutDetail(Long roomId, Long requesterId) {
        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException("Комната с ID " + roomId + " не найдена"));

        ParticipantTelemetryState myState = stateRepository.findByRoom_IdAndUser_Id(roomId, requesterId)
                .orElse(null);
        boolean isCurrentMember = room.getParticipants().stream().anyMatch(u -> Objects.equals(u.getId(), requesterId));
        if (myState == null && !isCurrentMember) {
            throw new RoomAccessDeniedException("История тренировки доступна только её участникам");
        }

        List<ParticipantTelemetryState> roomStates = stateRepository.findDetailedByRoomId(roomId);
        List<WorkoutHistoryParticipantDto> participants = new ArrayList<>();
        int myRank = 1;
        for (int i = 0; i < roomStates.size(); i++) {
            ParticipantTelemetryState ps = roomStates.get(i);
            int rank = i + 1;
            if (Objects.equals(ps.getUser().getId(), requesterId)) {
                myRank = rank;
            }
            User u = ps.getUser();
            String displayName = (u.getDisplayName() != null && !u.getDisplayName().isBlank())
                    ? u.getDisplayName()
                    : u.getUsername();
            participants.add(new WorkoutHistoryParticipantDto(
                    u.getId(),
                    u.getUsername(),
                    displayName,
                    u.getAvatarColor() != null ? u.getAvatarColor() : "#22C55E",
                    rank,
                    ps.getTotalDistanceMeters(),
                    ps.getActiveDurationSec(),
                    ps.getAvgSpeedMps(),
                    ps.getElevationGainMeters(),
                    ps.getCaloriesBurned(),
                    ps.getTotalSteps(),
                    ps.getLastHeartRate(),
                    ps.isPersonalFinished(),
                    ps.getFinishReason(),
                    ps.isSuspiciousActivity()
            ));
        }

        WorkoutHistorySummaryDto summary = myState != null
                ? toSummaryDto(myState, Math.max(1, participants.size()), myRank)
                : emptySummaryFromRoom(room, Math.max(1, participants.size()));

        List<TrackCoordDto> myTrack = loadTrack(roomId, requesterId);
        return new WorkoutHistoryDetailDto(summary, participants, myTrack);
    }

    @Transactional(readOnly = true)
    public List<TrackCoordDto> getWorkoutTrack(Long roomId, Long requesterId, Long targetUserId) {
        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> new RoomNotFoundException("Комната с ID " + roomId + " не найдена"));

        boolean requesterAllowed = stateRepository.findByRoom_IdAndUser_Id(roomId, requesterId).isPresent()
                || room.getParticipants().stream().anyMatch(u -> Objects.equals(u.getId(), requesterId));
        if (!requesterAllowed) {
            throw new RoomAccessDeniedException("Трек истории доступен только участникам тренировки");
        }

        Long effectiveTarget = targetUserId != null ? targetUserId : requesterId;
        boolean targetValid = stateRepository.findByRoom_IdAndUser_Id(roomId, effectiveTarget).isPresent()
                || room.getParticipants().stream().anyMatch(u -> Objects.equals(u.getId(), effectiveTarget));
        if (!targetValid) {
            throw new RoomNotFoundException("Участник не найден в этой тренировке");
        }

        return loadTrack(roomId, effectiveTarget);
    }

    private List<TrackCoordDto> loadTrack(Long roomId, Long userId) {
        return pointRepository.findByRoom_IdAndUser_IdOrderByRecordedAtAscIdAsc(roomId, userId)
                .stream()
                .map(p -> new TrackCoordDto(
                        p.getLat(),
                        p.getLon(),
                        p.getRecordedAt().toEpochMilli(),
                        p.getAltitudeM() != null ? p.getAltitudeM().floatValue() : null,
                        p.isBreakBefore()
                ))
                .toList();
    }

    private HistoryTotalsDto computeTotals(Long userId) {
        List<Object[]> rows = stateRepository.summarizeHistoryByUserId(userId);
        if (rows == null || rows.isEmpty()) {
            return new HistoryTotalsDto(0L, 0.0, 0L, 0.0);
        }
        Object[] row = rows.get(0);
        long count = row[0] instanceof Number n ? n.longValue() : 0L;
        double dist = row[1] instanceof Number n ? n.doubleValue() : 0.0;
        long dur = row[2] instanceof Number n ? n.longValue() : 0L;
        double cal = row[3] instanceof Number n ? n.doubleValue() : 0.0;
        return new HistoryTotalsDto(count, dist, dur, cal);
    }

    private WorkoutHistorySummaryDto toSummaryDto(ParticipantTelemetryState s, int participantCount, int myRank) {
        Room r = s.getRoom();
        Instant recordedAt = r.getFinishedAt() != null ? r.getFinishedAt()
                : (s.getLastPointAt() != null ? s.getLastPointAt()
                : (r.getStartedAt() != null ? r.getStartedAt() : r.getCreatedAt()));
        return new WorkoutHistorySummaryDto(
                r.getId(),
                r.getTitle(),
                r.getInviteCode(),
                r.getStatus().name(),
                r.getRoomMode().name(),
                r.getActivityType().name(),
                r.getGoalType().name(),
                r.getGoalValue(),
                r.getStartedAt(),
                r.getFinishedAt(),
                recordedAt,
                s.getTotalDistanceMeters(),
                s.getActiveDurationSec(),
                s.getAvgSpeedMps(),
                s.getElevationGainMeters(),
                s.getElevationLossMeters(),
                s.getCaloriesBurned(),
                s.getTotalSteps(),
                s.getCadenceSpm(),
                s.getLastHeartRate(),
                s.isPersonalFinished(),
                s.getFinishReason(),
                s.getWeatherTempC(),
                s.getWeatherSummary(),
                s.isSuspiciousActivity(),
                participantCount,
                myRank
        );
    }

    private WorkoutHistorySummaryDto emptySummaryFromRoom(Room r, int participantCount) {
        Instant recordedAt = r.getFinishedAt() != null ? r.getFinishedAt()
                : (r.getStartedAt() != null ? r.getStartedAt() : r.getCreatedAt());
        return new WorkoutHistorySummaryDto(
                r.getId(),
                r.getTitle(),
                r.getInviteCode(),
                r.getStatus().name(),
                r.getRoomMode().name(),
                r.getActivityType().name(),
                r.getGoalType().name(),
                r.getGoalValue(),
                r.getStartedAt(),
                r.getFinishedAt(),
                recordedAt,
                0.0,
                0L,
                0.0,
                0.0,
                0.0,
                0.0,
                0,
                0,
                null,
                false,
                "",
                null,
                "",
                false,
                participantCount,
                participantCount
        );
    }
}
