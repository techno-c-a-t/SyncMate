package com.syncmate.history.dto;

import java.time.Instant;

public record WorkoutHistorySummaryDto(
        Long roomId,
        String title,
        String inviteCode,
        String roomStatus,
        String roomMode,
        String activityType,
        String goalType,
        Double goalValue,
        Instant startedAt,
        Instant finishedAt,
        Instant recordedAt,
        double totalDistanceMeters,
        long activeDurationSec,
        double avgSpeedMps,
        double elevationGainMeters,
        double elevationLossMeters,
        double caloriesBurned,
        int totalSteps,
        int cadenceSpm,
        Integer lastHeartRate,
        boolean personalFinished,
        String finishReason,
        Float weatherTempC,
        String weatherSummary,
        boolean suspiciousActivity,
        int participantCount,
        int myRank
) {}
