package com.example.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.sqrt

/**
 * Battery-conscious hardware accelerometer shake detector for accelerating Polaroid photo development.
 * Uses orientation-independent 3D acceleration magnitude, monotonic timestamps, and strict start/stop guards.
 */
class ShakeDetector(
    context: Context,
    private val lowPowerSampling: Boolean = false,
    private val onShake: (intensity: Float) -> Unit
) : SensorEventListener {

    private val sensorManager = context.applicationContext.getSystemService(SensorManager::class.java)
    private val accelerometer: Sensor? = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var isRegistered: Boolean = false
    private var lastShakeElapsedMs: Long = 0L

    fun start() {
        if (isRegistered) return
        val sensor = accelerometer ?: return
        val delay = if (lowPowerSampling) {
            SensorManager.SENSOR_DELAY_NORMAL
        } else {
            SensorManager.SENSOR_DELAY_UI
        }
        isRegistered = sensorManager?.registerListener(this, sensor, delay) == true
    }

    fun stop() {
        if (!isRegistered) return
        sensorManager?.unregisterListener(this)
        isRegistered = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val gX = event.values[0] / SensorManager.GRAVITY_EARTH
        val gY = event.values[1] / SensorManager.GRAVITY_EARTH
        val gZ = event.values[2] / SensorManager.GRAVITY_EARTH

        // Avoid sqrt unless squared magnitude already exceeds threshold^2
        val gForceSq = gX * gX + gY * gY + gZ * gZ
        if (gForceSq > SHAKE_THRESHOLD_G_SQ) {
            val now = SystemClock.elapsedRealtime()
            if (now - lastShakeElapsedMs >= SHAKE_COOLDOWN_MS) {
                lastShakeElapsedMs = now
                val gForce = sqrt(gForceSq)
                val intensity = ((gForce - SHAKE_THRESHOLD_G) / 1.5f).coerceIn(0.25f, 1.0f)
                onShake(intensity)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        private const val SHAKE_THRESHOLD_G = 1.65f
        private const val SHAKE_THRESHOLD_G_SQ = SHAKE_THRESHOLD_G * SHAKE_THRESHOLD_G
        private const val SHAKE_COOLDOWN_MS = 180L
    }
}
