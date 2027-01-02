package com.nada.music.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class MovementDetectorTest {
    private val detector = MovementDetector()
    private val random = Random(3)

    /** Gravitasi pada HP yang dimiringkan [degrees], ditambah getaran acak sebesar [shake] m/s². */
    private fun hold(degrees: Double, seconds: Int, shake: Float): Boolean {
        val angle = Math.toRadians(degrees)
        fun noise() = (random.nextFloat() * 2 - 1) * shake
        return (1..seconds * 5).map {
            detector.add((9.81 * sin(angle)).toFloat() + noise(), noise(), (9.81 * cos(angle)).toFloat() + noise())
        }.any { it }
    }

    @Test
    fun aStillPhoneWithSpeakerVibrationDoesNotCountAsMoving() {
        assertFalse(hold(0.0, seconds = 3600, shake = 0.3f))
    }

    @Test
    fun tiltingOrPickingUpThePhoneCounts() {
        hold(0.0, seconds = 10, shake = 0.05f)
        assertTrue(hold(4.0, seconds = 3, shake = 0.05f))
        assertFalse(hold(4.0, seconds = 600, shake = 0.05f))
        assertTrue(hold(60.0, seconds = 3, shake = 0.05f))
    }
}
