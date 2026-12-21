package com.syncmate.telemetry;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TelemetryPointRepository extends JpaRepository<TelemetryPoint, Long> {
    List<TelemetryPoint> findByRoom_IdAndUser_IdOrderByRecordedAtAscIdAsc(Long roomId, Long userId);
    List<TelemetryPoint> findByRoom_IdAndUser_IdAndIdGreaterThanOrderByRecordedAtAscIdAsc(Long roomId, Long userId, Long afterId);
}
