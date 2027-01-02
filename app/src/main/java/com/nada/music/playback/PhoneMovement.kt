package com.nada.music.playback

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlin.math.sqrt

/**
 * Mengenali HP yang digeser, dimiringkan, atau diangkat dari sensor akselerometer.
 *
 * Yang dibandingkan adalah arah gravitasi yang sudah dihaluskan, bukan getaran mentahnya: speaker HP
 * yang memutar bass juga menggetarkan sensor, dan itu tidak boleh dianggap HP bergerak.
 */
class MovementDetector {
    private val smooth = FloatArray(3)
    private val rest = FloatArray(3)
    private var samples = 0

    /** Dipanggil ±5 kali per detik dengan percepatan dalam m/s². Benar kalau HP baru saja bergerak. */
    fun add(x: Float, y: Float, z: Float): Boolean {
        if (samples == 0) {
            smooth[0] = x
            smooth[1] = y
            smooth[2] = z
        } else {
            smooth[0] += (x - smooth[0]) * SMOOTHING
            smooth[1] += (y - smooth[1]) * SMOOTHING
            smooth[2] += (z - smooth[2]) * SMOOTHING
        }
        // Beberapa bacaan pertama hanya untuk menentukan posisi diamnya.
        if (samples < WARM_UP) {
            samples++
            smooth.copyInto(rest)
            return false
        }
        val dx = smooth[0] - rest[0]
        val dy = smooth[1] - rest[1]
        val dz = smooth[2] - rest[2]
        if (sqrt(dx * dx + dy * dy + dz * dz) < THRESHOLD) return false
        smooth.copyInto(rest)
        return true
    }

    private companion object {
        const val SMOOTHING = 0.12f
        const val WARM_UP = 20

        /** m/s². Setara dengan miring sekitar 2 derajat. */
        const val THRESHOLD = 0.35f
    }
}

/** Mengirim kejadian tiap kali HP bergerak. Sensornya hanya menyala selama dikumpulkan. */
fun phoneMovements(context: Context): Flow<Unit> = callbackFlow {
    val manager = context.getSystemService(SensorManager::class.java)
    val sensor = manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    val detector = MovementDetector()
    val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (detector.add(event.values[0], event.values[1], event.values[2])) trySend(Unit)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }
    if (sensor != null) manager.registerListener(listener, sensor, SAMPLE_US, BATCH_US)
    awaitClose { manager?.unregisterListener(listener) }
}

fun canSenseMovement(context: Context): Boolean =
    context.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null

private const val SAMPLE_US = 200_000

/** Bacaan boleh dikirim sekaligus tiap detik, supaya hemat baterai. */
private const val BATCH_US = 1_000_000
