package com.syncmate.history.dto;

public record HistoryTotalsDto(
        long totalWorkouts,
        double totalDistanceMeters,
        long totalDurationSec,
        double totalCaloriesBurned
) {}
