package com.syncmate.telemetry.dto;

import java.util.List;

public record ParticipantSnapshotDto(
        Long userId,
        String username,
        String displayName,
        String avatarColor,
        boolean hasPosition,
        Double lastLat,
        Double lastLon,
        double totalDistanceMeters,
        float currentSpeedMps,
        float avgSpeedMps,
        Integer lastHeartRate,
        int acceptedPoints,
        int rejectedPoints,
        long lastPointAtMs,
        List<TrackCoordDto> track,
        double elevationGainMeters,
        double elevationLossMeters,
        double caloriesBurned,
        int totalSteps,
        int cadenceSpm,
        boolean isPaused,
        boolean personalFinished,
        long personalFinishedAtMs,
        long activeDurationSec,
        String finishReason,
        Float weatherTempC,
        Float weatherWindMps,
        Integer weatherCode,
        String weatherSummary,
        boolean suspiciousActivity
) {}
