package com.syncmate.telemetry;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
record PendingFix(
        @Column(name = "pending_lat") Double lat,
        @Column(name = "pending_lon") Double lon,
        @Column(name = "pending_time_ms") Long timeMs,
        @Column(name = "pending_altitude_m") Double altitude
) {}
