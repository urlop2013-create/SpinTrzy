package dev.spinshot.capture

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import dev.spinshot.core.YawIntegrator

class RotationSensor(context: Context) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)

    // Game rotation vector (gyro + accelerometer) ignores magnetic disturbances.
    private val sensor: Sensor? =
        manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)

    private val integrator = YawIntegrator()
    private val matrix = FloatArray(9)

    val isAvailable get() = sensor != null

    /** Read from the camera analysis thread. */
    @Volatile
    var yawDegrees = 0f
        private set

    fun start() {
        sensor?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }

    fun stop() {
        manager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(matrix, event.values)
        yawDegrees = integrator.update(matrix)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
