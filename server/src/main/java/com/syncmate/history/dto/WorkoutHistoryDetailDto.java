package com.syncmate.history.dto;

import com.syncmate.telemetry.dto.TrackCoordDto;

import java.util.List;

public record WorkoutHistoryDetailDto(
        WorkoutHistorySummaryDto summary,
        List<WorkoutHistoryParticipantDto> participants,
        List<TrackCoordDto> myTrack
) {}
