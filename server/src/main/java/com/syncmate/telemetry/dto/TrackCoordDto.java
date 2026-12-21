package com.syncmate.telemetry.dto;

public record TrackCoordDto(
        double lat,
        double lon,
        long timestampMs,
        Float altitudeM,
        boolean breakBefore
) {}
