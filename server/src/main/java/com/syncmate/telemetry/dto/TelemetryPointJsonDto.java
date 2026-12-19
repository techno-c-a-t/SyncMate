package com.syncmate.telemetry.dto;

public record TelemetryPointJsonDto(
        Double lat,
        Double lon,
        Long timestampMs,
        String timestamp,
        Float speedMps,
        Integer heartRate,
        Float altitudeM,
        Integer steps,
        Float accuracyM
) {}
