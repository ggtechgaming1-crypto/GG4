package com.ggtech.pgps4

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/** Uses gravity-inclusive acceleration so the guest sees tilt even after rotation stops. */
internal class PhoneMotionInput(
    context: Context,
    private val rotation: () -> Int
) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val gyroscope = manager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val accelerometer = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyro = FloatArray(3)
    private val accel = FloatArray(3)
    private var lastGyro = 0L
    private var lastAccel = 0L
    private var lastSent = 0L
    private var active = false

    fun start(): Boolean {
        if (active) return true
        val sm = manager ?: return false
        val g = gyroscope ?: return false
        val a = accelerometer ?: return false
        active = sm.registerListener(this, g, 16667) && sm.registerListener(this, a, 16667)
        if (!active) sm.unregisterListener(this)
        return active
    }

    fun stop() {
        if (!active) return
        active = false
        manager?.unregisterListener(this)
        lastGyro = 0L
        lastAccel = 0L
        lastSent = 0L
        BachataControlServer.clearPhoneMotion()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!active || event.values.size < 3) return
        val timestamp = event.timestamp
        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                event.values.copyInto(gyro, endIndex = 3)
                lastGyro = timestamp
            }
            Sensor.TYPE_ACCELEROMETER -> {
                event.values.copyInto(accel, endIndex = 3)
                lastAccel = timestamp
            }
            else -> return
        }
        val now = maxOf(lastGyro, lastAccel)
        if (lastGyro == 0L || lastAccel == 0L || now - minOf(lastGyro, lastAccel) > 125_000_000L ||
            now - lastSent < 15_000_000L) return
        val sample = PhoneMotionSample.fromDevice(gyro, accel, rotation()) ?: return
        lastSent = now
        BachataControlServer.updatePhoneMotion(sample)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
