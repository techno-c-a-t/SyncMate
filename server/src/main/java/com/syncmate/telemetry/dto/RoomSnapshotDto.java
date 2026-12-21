package com.syncmate.telemetry.dto;

import java.util.List;

public record RoomSnapshotDto(
        Long roomId,
        long serverTimeMs,
        int broadcastIntervalSec,
        String roomStatus,
        String roomMode,
        String activityType,
        String goalType,
        double goalValue,
        long startedAtMs,
        long finishedAtMs,
        List<ParticipantSnapshotDto> participants
) {}
