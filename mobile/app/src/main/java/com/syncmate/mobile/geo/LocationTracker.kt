package com.syncmate.mobile.geo

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.syncmate.mobile.model.ActivityType
import com.syncmate.mobile.model.GeoMode
import com.syncmate.telemetry.proto.TelemetryPointProto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class LocationTracker(
    private val context: Context?,
    private val scope: CoroutineScope,
    private val stepCounterTracker: StepCounterTracker? = null,
    private val kalmanFilter: KalmanLocationFilter = KalmanLocationFilter()
) {
    private var mockJob: Job? = null
    private var activeLocationListener: LocationListener? = null
    private var activeLocationManager: LocationManager? = null

    @Volatile
    private var lastLat: Double = BASE_LAT

    @Volatile
    private var lastLon: Double = BASE_LON

    @Volatile
    private var mockStepIndex: Int = 0

    @Volatile
    private var lastReportedSteps: Int = 0

    @Volatile
    private var activityType: ActivityType = ActivityType.RUNNING

    fun setActivityType(type: ActivityType) {
        activityType = type
        kalmanFilter.setMaxSpeedMps(type.maxSpeedMps)
    }

    fun getLastLat(): Double = lastLat
    fun getLastLon(): Double = lastLon
    fun getLastSteps(): Int = lastReportedSteps

    fun resetSession() {
        kalmanFilter.reset()
        mockStepIndex = 0
        lastReportedSteps = 0
        lastLat = BASE_LAT
        lastLon = BASE_LON
    }

    fun hasLocationPermission(): Boolean {
        val ctx = context ?: return false
        val fine = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun start(
        mode: GeoMode,
        schemaVersionProvider: () -> Int,
        onPoint: (TelemetryPointProto) -> Unit,
        onStatusChanged: (String) -> Unit,
        stepCountProvider: (() -> Int?)? = null
    ): Boolean {
        stop()
        return when (mode) {
            GeoMode.REAL_GPS -> startRealGps(schemaVersionProvider, onPoint, onStatusChanged, stepCountProvider)
            GeoMode.MOCK_SIMULATOR -> startMockSimulator(schemaVersionProvider, onPoint, onStatusChanged)
        }
    }

    fun stop() {
        mockJob?.cancel()
        mockJob = null

        val manager = activeLocationManager
        val listener = activeLocationListener
        activeLocationManager = null
        activeLocationListener = null
        if (manager != null && listener != null) {
            try {
                manager.removeUpdates(listener)
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }
    }

    fun createFlashPoint(
        schemaVersion: Int = 2,
        timestampMs: Long = System.currentTimeMillis()
    ): TelemetryPointProto {
        return createFlashPointFrom(lastLat, lastLon, schemaVersion, timestampMs)
    }

    @SuppressLint("MissingPermission")
    fun getLastKnownRealCoordinate(
        maxAgeMs: Long = 10 * 60_000L,
        maxAccuracyM: Float = 150f
    ): Pair<Double, Double>? {
        val ctx = context ?: return null
        if (!hasLocationPermission()) return null
        val manager = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val nowMs = System.currentTimeMillis()
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        var best: Location? = null
        for (provider in providers) {
            val loc = runCatching { manager.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (!loc.latitude.isFinite() || !loc.longitude.isFinite()) continue
            if (loc.latitude !in -90.0..90.0 || loc.longitude !in -180.0..180.0) continue
            if (loc.time > 0L && nowMs - loc.time > maxAgeMs) continue
            if (loc.hasAccuracy() && loc.accuracy > maxAccuracyM) continue
            val currentBest = best
            if (currentBest == null || loc.time > currentBest.time) {
                best = loc
            }
        }
        return best?.let { it.latitude to it.longitude }
    }

    fun createStationaryStepPoint(
        lat: Double,
        lon: Double,
        steps: Int,
        schemaVersion: Int = 2,
        timestampMs: Long = System.currentTimeMillis()
    ): TelemetryPointProto {
        val builder = TelemetryPointProto.newBuilder()
            .setLat(lat)
            .setLon(lon)
            .setTimestampMs(timestampMs)
            .setSteps(steps.coerceAtLeast(0))
        if (schemaVersion >= 2) {
            builder.setSpeedMps(0f)
        }
        return builder.build()
    }

    fun nextMockPoint(
        stepIndex: Int,
        schemaVersion: Int,
        timestampMs: Long = System.currentTimeMillis()
    ): TelemetryPointProto {
        val targetSpeed = when (activityType) {
            ActivityType.WALKING -> 1.5
            ActivityType.CYCLING -> 7.5
            ActivityType.RUNNING -> MOCK_TARGET_SPEED_MPS
        }
        val cadenceSpm = when (activityType) {
            ActivityType.WALKING -> 112.0
            ActivityType.CYCLING -> 0.0
            ActivityType.RUNNING -> MOCK_CADENCE_SPM
        }
        val angularStep = targetSpeed / MOCK_RADIUS_METERS
        val angle = stepIndex * angularStep
        val latOffset = (MOCK_RADIUS_METERS * cos(angle)) / METERS_PER_DEGREE_LAT
        val lonMetersPerDegree = METERS_PER_DEGREE_LAT * cos(Math.toRadians(BASE_LAT))
        val lonOffset = (MOCK_RADIUS_METERS * sin(angle)) / lonMetersPerDegree

        val lat = BASE_LAT + latOffset
        val lon = BASE_LON + lonOffset
        lastLat = lat
        lastLon = lon

        // Smooth +/-25m altitude wave around Moscow base elevation
        val altitudeM = (MOCK_BASE_ALTITUDE_M + MOCK_ALTITUDE_AMPLITUDE_M * sin(stepIndex * 0.15)).toFloat()
        val simulatedSteps = if (cadenceSpm > 0.0) {
            ((stepIndex + 1) * (cadenceSpm / 60.0)).roundToInt()
        } else {
            0
        }
        lastReportedSteps = simulatedSteps

        val builder = TelemetryPointProto.newBuilder()
            .setLat(lat)
            .setLon(lon)
            .setTimestampMs(timestampMs)
            .setAltitudeM(altitudeM)
            .setSteps(simulatedSteps)
            .setAccuracyM(MOCK_ACCURACY_M)

        if (schemaVersion >= 2) {
            val speed = (targetSpeed + 0.15 * sin(stepIndex * 0.25)).toFloat()
            val heartRate = (155.0 + 10.0 * sin(stepIndex * 0.18)).roundToInt().coerceIn(145, 165)
            builder.setSpeedMps(speed)
            builder.setHeartRate(heartRate)
        }

        return builder.build()
    }

    @SuppressLint("MissingPermission")
    private fun startRealGps(
        schemaVersionProvider: () -> Int,
        onPoint: (TelemetryPointProto) -> Unit,
        onStatusChanged: (String) -> Unit,
        stepCountProvider: (() -> Int?)?
    ): Boolean {
        val ctx = context
        if (ctx == null || !hasLocationPermission()) {
            onStatusChanged("Нет разрешения на геолокацию")
            return false
        }

        val manager = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (manager == null) {
            onStatusChanged("LocationManager недоступен")
            return false
        }

        kalmanFilter.reset()

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val timestamp = if (location.time > 0L) location.time else System.currentTimeMillis()
                val rawAccuracy = if (location.hasAccuracy()) location.accuracy else KalmanLocationFilter.MIN_ACCURACY_M
                val filtered = kalmanFilter.process(
                    lat = location.latitude,
                    lon = location.longitude,
                    accuracyM = rawAccuracy,
                    timestampMs = timestamp
                )
                if (filtered == null) {
                    onStatusChanged("GPS: слабый сигнал (${rawAccuracy.roundToInt()} м)")
                    return
                }

                lastLat = filtered.lat
                lastLon = filtered.lon

                val schema = schemaVersionProvider()
                val builder = TelemetryPointProto.newBuilder()
                    .setLat(filtered.lat)
                    .setLon(filtered.lon)
                    .setTimestampMs(filtered.timestampMs)

                if (location.hasAltitude()) {
                    builder.setAltitudeM(location.altitude.toFloat())
                }
                if (location.hasAccuracy()) {
                    builder.setAccuracyM(location.accuracy)
                }

                val steps = if (stepCountProvider != null) {
                    stepCountProvider.invoke()
                } else {
                    stepCounterTracker?.takeIf { it.isActive() }?.getTotalSteps()
                }
                if (steps != null && steps >= 0) {
                    lastReportedSteps = steps
                    builder.setSteps(steps)
                }

                if (schema >= 2 && location.hasSpeed()) {
                    builder.setSpeedMps(location.speed)
                }

                val providerLabel = location.provider ?: "GPS"
                onStatusChanged("GPS активен ($providerLabel, ±${rawAccuracy.roundToInt()} м)")
                onPoint(builder.build())
            }

            override fun onProviderEnabled(provider: String) {
                onStatusChanged("Провайдер $provider включён")
            }

            override fun onProviderDisabled(provider: String) {
                onStatusChanged("Провайдер $provider отключён")
            }

            @Deprecated("Deprecated in Java")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        }

        var subscribedAny = false
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        for (provider in providers) {
            try {
                if (manager.allProviders.contains(provider)) {
                    manager.requestLocationUpdates(
                        provider,
                        REAL_GPS_MIN_TIME_MS,
                        REAL_GPS_MIN_DISTANCE_M,
                        listener,
                        Looper.getMainLooper()
                    )
                    subscribedAny = true
                }
            } catch (_: SecurityException) {
                onStatusChanged("Нет разрешения для $provider")
            } catch (_: IllegalArgumentException) {
            }
        }

        if (!subscribedAny) {
            onStatusChanged("Провайдеры геолокации недоступны")
            return false
        }

        activeLocationManager = manager
        activeLocationListener = listener
        val gpsEnabled = runCatching { manager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
        val netEnabled = runCatching { manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)
        onStatusChanged(
            if (gpsEnabled || netEnabled) "Ожидание GPS-сигнала..." else "Включите геолокацию в настройках"
        )
        return true
    }

    private fun startMockSimulator(
        schemaVersionProvider: () -> Int,
        onPoint: (TelemetryPointProto) -> Unit,
        onStatusChanged: (String) -> Unit
    ): Boolean {
        onStatusChanged(
            when (activityType) {
                ActivityType.WALKING -> "Симулятор ходьбы (~1.5 м/с, ~112 шаг/мин)"
                ActivityType.CYCLING -> "Симулятор вело (~7.5 м/с, 27 км/ч)"
                ActivityType.RUNNING -> "Симулятор бега (~3.2 м/с, ~170 шаг/мин)"
            }
        )
        mockJob = scope.launch {
            while (isActive) {
                val point = nextMockPoint(mockStepIndex++, schemaVersionProvider())
                onPoint(point)
                delay(MOCK_INTERVAL_MS)
            }
        }
        return true
    }

    companion object {
        // Luzhniki / Moscow running track loop center
        const val BASE_LAT = 55.7158
        const val BASE_LON = 37.5537
        const val METERS_PER_DEGREE_LAT = 111_320.0
        const val MOCK_RADIUS_METERS = 120.0
        const val MOCK_TARGET_SPEED_MPS = 3.2
        const val MOCK_ANGULAR_STEP_RAD = MOCK_TARGET_SPEED_MPS / MOCK_RADIUS_METERS
        const val MOCK_CADENCE_SPM = 170.0
        const val MOCK_BASE_ALTITUDE_M = 140.0
        const val MOCK_ALTITUDE_AMPLITUDE_M = 25.0
        const val MOCK_ACCURACY_M = 4.0f
        const val FLASH_JUMP_METERS = 500.0
        const val MOCK_INTERVAL_MS = 1_000L

        // Adaptive low-power GPS params: radio sleeps when runner is stationary
        const val REAL_GPS_MIN_TIME_MS = 2_000L
        const val REAL_GPS_MIN_DISTANCE_M = 3.0f

        fun createFlashPointFrom(
            baseLat: Double,
            baseLon: Double,
            schemaVersion: Int = 2,
            timestampMs: Long = System.currentTimeMillis()
        ): TelemetryPointProto {
            // Anomalous +500m instant northward jump to verify server soft anti-cheat
            val flashLat = baseLat + (FLASH_JUMP_METERS / METERS_PER_DEGREE_LAT)
            val builder = TelemetryPointProto.newBuilder()
                .setLat(flashLat)
                .setLon(baseLon)
                .setTimestampMs(timestampMs)
            if (schemaVersion >= 2) {
                builder.setSpeedMps(500.0f)
                builder.setHeartRate(160)
            }
            return builder.build()
        }
    }
}
