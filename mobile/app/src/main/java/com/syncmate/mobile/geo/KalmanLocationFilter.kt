package com.syncmate.mobile.geo

import kotlin.math.sqrt
import kotlin.math.cos
import kotlin.math.hypot

data class FilteredCoord(
    val lat: Double,
    val lon: Double,
    val accuracyM: Float,
    val timestampMs: Long
)

/**
 * Lightweight 2D on-device Kalman filter for GPS coordinates.
 *
 * - Minimal CPU footprint (constant-time scalar arithmetic, no matrix allocations).
 * - Rejects noisy fixes with accuracy > [maxAccuracyM] (default 25m) after initialization.
 * - Smooths out lateral GPS zigzag jitter using elapsed time (dt) and reported accuracy.
 */
class KalmanLocationFilter(
    private val qMetersPerSecond: Float = DEFAULT_PROCESS_NOISE_MPS,
    private val maxAccuracyM: Float = MAX_ACCURACY_M,
    @Volatile private var maxSpeedMps: Double = DEFAULT_MAX_SPEED_MPS
) {
    private var lat: Double = 0.0
    private var lon: Double = 0.0
    private var variance: Double = -1.0
    private var lastTimestampMs: Long = 0L

    @Synchronized
    fun setMaxSpeedMps(speedMps: Double) {
        if (speedMps.isFinite() && speedMps > 0.0) {
            maxSpeedMps = speedMps
        }
    }

    @Synchronized
    fun reset() {
        lat = 0.0
        lon = 0.0
        variance = -1.0
        lastTimestampMs = 0L
    }

    @Synchronized
    fun isInitialized(): Boolean = variance >= 0.0

    @Synchronized
    fun process(
        lat: Double,
        lon: Double,
        accuracyM: Float,
        timestampMs: Long
    ): FilteredCoord? {
        if (!lat.isFinite() || !lon.isFinite()) return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        if (!accuracyM.isFinite() || accuracyM < 0f) return null

        val sanitizedAccuracy = if (accuracyM > 0f) {
            accuracyM.toDouble()
        } else {
            MIN_ACCURACY_M.toDouble()
        }

        // First point always initializes the filter even if initial fix has coarse accuracy
        if (variance < 0.0) {
            val effectiveAcc = sanitizedAccuracy.coerceAtLeast(MIN_ACCURACY_M.toDouble())
            this.lat = lat
            this.lon = lon
            this.lastTimestampMs = timestampMs
            this.variance = effectiveAcc * effectiveAcc
            return FilteredCoord(
                lat = this.lat,
                lon = this.lon,
                accuracyM = sqrt(this.variance).toFloat(),
                timestampMs = timestampMs
            )
        }

        // Drop stale or out-of-order GPS fixes
        if (timestampMs <= lastTimestampMs) {
            return null
        }

        // Drop inaccurate subsequent GPS readings
        if (accuracyM > maxAccuracyM) {
            return null
        }

        val effectiveAcc = sanitizedAccuracy.coerceAtLeast(MIN_ACCURACY_M.toDouble())
        val dtMs = timestampMs - lastTimestampMs
        val dtSec = dtMs / 1000.0
        // Do not smooth a large discontinuity into a sequence of fictitious
        // intermediate locations. The server confirms a new segment on the next fix.
        val displacement = 111_320.0 * hypot(lat - this.lat,
            (lon - this.lon) * cos(Math.toRadians(this.lat)))
        if (displacement > maxOf(50.0, maxSpeedMps * dtSec)) {
            this.lat = lat
            this.lon = lon
            this.lastTimestampMs = timestampMs
            variance = effectiveAcc * effectiveAcc
            return FilteredCoord(lat, lon, accuracyM, timestampMs)
        }
        val processNoise = qMetersPerSecond.toDouble()
        variance += dtSec * processNoise * processNoise
        lastTimestampMs = timestampMs

        val measurementVariance = effectiveAcc * effectiveAcc
        val kalmanGain = variance / (variance + measurementVariance)

        this.lat += kalmanGain * (lat - this.lat)
        this.lon += kalmanGain * (lon - this.lon)
        this.variance = (1.0 - kalmanGain) * variance

        return FilteredCoord(
            lat = this.lat,
            lon = this.lon,
            accuracyM = sqrt(this.variance.coerceAtLeast(0.0)).toFloat(),
            timestampMs = timestampMs
        )
    }

    companion object {
        const val MAX_ACCURACY_M = 25f
        const val MIN_ACCURACY_M = 1f
        const val DEFAULT_PROCESS_NOISE_MPS = 3.0f
        const val DEFAULT_MAX_SPEED_MPS = 12.5
    }
}
