package com.syncmate.telemetry;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ParticipantTelemetryStateRepository extends JpaRepository<ParticipantTelemetryState, Long> {
    Optional<ParticipantTelemetryState> findByRoom_IdAndUser_Id(Long roomId, Long userId);
    List<ParticipantTelemetryState> findByRoom_IdOrderByTotalDistanceMetersDesc(Long roomId);

    @Query("SELECT s FROM ParticipantTelemetryState s JOIN FETCH s.user " +
           "WHERE s.room.id = :roomId ORDER BY s.totalDistanceMeters DESC, s.id ASC")
    List<ParticipantTelemetryState> findDetailedByRoomId(@Param("roomId") Long roomId);

    @Query(value = "SELECT s FROM ParticipantTelemetryState s JOIN FETCH s.room r " +
           "WHERE s.user.id = :userId AND (" +
           "s.acceptedPointsCount > 0 OR s.totalSteps > 0 OR s.personalFinished = true OR r.status = com.syncmate.room.RoomStatus.FINISHED" +
           ") ORDER BY COALESCE(r.finishedAt, r.startedAt, r.createdAt) DESC, s.id DESC",
           countQuery = "SELECT COUNT(s) FROM ParticipantTelemetryState s JOIN s.room r " +
           "WHERE s.user.id = :userId AND (" +
           "s.acceptedPointsCount > 0 OR s.totalSteps > 0 OR s.personalFinished = true OR r.status = com.syncmate.room.RoomStatus.FINISHED" +
           ")")
    Page<ParticipantTelemetryState> findHistoryByUserId(@Param("userId") Long userId, Pageable pageable);

    @Query("SELECT COUNT(s), COALESCE(SUM(s.totalDistanceMeters), 0), COALESCE(SUM(s.activeDurationSec), 0), COALESCE(SUM(s.caloriesBurned), 0) " +
           "FROM ParticipantTelemetryState s JOIN s.room r " +
           "WHERE s.user.id = :userId AND (" +
           "s.acceptedPointsCount > 0 OR s.totalSteps > 0 OR s.personalFinished = true OR r.status = com.syncmate.room.RoomStatus.FINISHED" +
           ")")
    List<Object[]> summarizeHistoryByUserId(@Param("userId") Long userId);
}
