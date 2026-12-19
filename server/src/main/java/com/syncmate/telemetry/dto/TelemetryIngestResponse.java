package com.syncmate.telemetry.dto;

public record TelemetryIngestResponse(
        int acceptedCount,
        int rejectedCount,
        double totalDistanceMeters,
        float currentSpeedMps,
        float avgSpeedMps,
        Integer lastHeartRate,
        double elevationGainMeters,
        double caloriesBurned,
        int totalSteps,
        boolean personalFinished,
        String finishReason
) {}
