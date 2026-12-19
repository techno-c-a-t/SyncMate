package com.syncmate.mobile.geo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Battery-friendly hardware step counter wrapper.
 *
 * - Prefers [Sensor.TYPE_STEP_COUNTER] with 5s hardware FIFO batching (`maxReportLatencyUs = 5_000_000`)
 *   so the main CPU can sleep between reports.
 * - Falls back to [Sensor.TYPE_STEP_DETECTOR] if step counter is unavailable.
 * - Computes delta from workout start (`totalSteps`), preserving accumulated steps across pause/resume.
 * - Safely checks `ACTIVITY_RECOGNITION` on API >= 29 (not required on API 26–28) and gracefully
 *   no-ops on devices/emulators without step sensors.
 */
class StepCounterTracker(
    private val context: Context?
) {
    private val lock = Any()
    private var sensorManager: SensorManager? = null
    private var activeListener: SensorEventListener? = null
    private var activeSensorType: Int = -1

    private var baselineCounter: Float? = null
    private var stepsBeforePause: Int = 0

    @Volatile
    private var totalSteps: Int = 0

    private val _stepsFlow = MutableStateFlow(0)
    val stepsFlow: StateFlow<Int> = _stepsFlow.asStateFlow()

    fun hasActivityPermission(): Boolean {
        val ctx = context ?: return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return true
        }
        return ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.ACTIVITY_RECOGNITION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isSensorAvailable(): Boolean {
        val ctx = context ?: return false
        val manager = runCatching {
            ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        }.getOrNull() ?: return false
        return manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null ||
            manager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR) != null
    }

    fun isActive(): Boolean = synchronized(lock) { activeListener != null }

    fun getTotalSteps(): Int = totalSteps

    fun flush(): Boolean {
        val manager: SensorManager?
        val listener: SensorEventListener?
        synchronized(lock) {
            manager = sensorManager
            listener = activeListener
        }
        if (manager == null || listener == null) return false
        return runCatching { manager.flush(listener) }.getOrDefault(false)
    }

    fun reset() {
        synchronized(lock) {
            baselineCounter = null
            stepsBeforePause = 0
            totalSteps = 0
            _stepsFlow.value = 0
        }
    }

    fun start(
        resetCount: Boolean = false,
        onStepsChanged: ((Int) -> Unit)? = null
    ): Boolean {
        stop()
        if (resetCount) {
            reset()
        }

        val ctx = context ?: return false
        if (!hasActivityPermission()) {
            return false
        }

        val manager = runCatching {
            ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        }.getOrNull() ?: return false

        val counterSensor = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        val detectorSensor = if (counterSensor == null) {
            manager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
        } else {
            null
        }
        val targetSensor = counterSensor ?: detectorSensor ?: return false

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                val ev = event ?: return
                if (ev.values.isEmpty()) return
                val updated = synchronized(lock) {
                    when (ev.sensor.type) {
                        Sensor.TYPE_STEP_COUNTER -> {
                            val raw = ev.values[0]
                            val base = baselineCounter
                            if (base == null || raw < base) {
                                baselineCounter = raw
                                totalSteps = stepsBeforePause
                            } else {
                                val delta = (raw - base).toInt().coerceAtLeast(0)
                                totalSteps = stepsBeforePause + delta
                            }
                            totalSteps
                        }
                        Sensor.TYPE_STEP_DETECTOR -> {
                            val inc = ev.values[0].toInt().coerceAtLeast(1)
                            totalSteps += inc
                            stepsBeforePause = totalSteps
                            totalSteps
                        }
                        else -> totalSteps
                    }
                }
                _stepsFlow.value = updated
                onStepsChanged?.invoke(updated)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        synchronized(lock) {
            baselineCounter = null
        }

        val registered = try {
            manager.registerListener(
                listener,
                targetSensor,
                SensorManager.SENSOR_DELAY_NORMAL,
                MAX_REPORT_LATENCY_US.toInt()
            )
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }

        if (!registered) {
            return false
        }

        synchronized(lock) {
            sensorManager = manager
            activeListener = listener
            activeSensorType = targetSensor.type
        }
        return true
    }

    fun stop() {
        val manager: SensorManager?
        val listener: SensorEventListener?
        synchronized(lock) {
            stepsBeforePause = totalSteps
            baselineCounter = null
            manager = sensorManager
            listener = activeListener
            sensorManager = null
            activeListener = null
            activeSensorType = -1
        }
        if (manager != null && listener != null) {
            try {
                manager.unregisterListener(listener)
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        // 2.5 seconds of hardware FIFO batching so CPU sleeps between sensor wakeups without lagging behind batches
        const val MAX_REPORT_LATENCY_US = 2_500_000L
    }
}
