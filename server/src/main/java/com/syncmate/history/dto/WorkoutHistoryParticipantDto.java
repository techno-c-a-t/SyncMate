package com.syncmate.history.dto;

public record WorkoutHistoryParticipantDto(
        Long userId,
        String username,
        String displayName,
        String avatarColor,
        int rank,
        double totalDistanceMeters,
        long activeDurationSec,
        double avgSpeedMps,
        double elevationGainMeters,
        double caloriesBurned,
        int totalSteps,
        Integer lastHeartRate,
        boolean personalFinished,
        String finishReason,
        boolean suspiciousActivity
) {}
