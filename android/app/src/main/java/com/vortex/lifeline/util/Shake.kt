package com.vortex.lifeline.util

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlin.math.sqrt

/** Fires after three hard shakes within 1.5 s. The UI still asks for confirmation. */
class ShakeDetector(private val onShake: () -> Unit) : SensorEventListener {
    private var last = 0L
    private var first = 0L
    private var count = 0

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) /
            SensorManager.GRAVITY_EARTH
        if (g < 2.7f) return
        val now = SystemClock.elapsedRealtime()
        if (now - last < 150) return
        last = now
        if (now - first > 1500) { first = now; count = 0 }
        if (++count >= 3) { count = 0; onShake() }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
