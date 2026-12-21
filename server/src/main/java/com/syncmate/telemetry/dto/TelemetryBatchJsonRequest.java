package com.syncmate.telemetry.dto;

import java.util.List;

public record TelemetryBatchJsonRequest(
        Integer schemaVersion,
        List<TelemetryPointJsonDto> points,
        String uploadId
) {}
