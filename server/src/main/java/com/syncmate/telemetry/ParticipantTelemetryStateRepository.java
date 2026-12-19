package com.syncmate.telemetry;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ParticipantTelemetryStateRepository extends JpaRepository<ParticipantTelemetryState, Long> {
    Optional<ParticipantTelemetryState> findByRoom_IdAndUser_Id(Long roomId, Long userId);
    List<ParticipantTelemetryState> findByRoom_IdOrderByTotalDistanceMetersDesc(Long roomId);
}
