package com.nada.music.audio

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class AppVolumeTest {

    @After
    fun reset() {
        AppVolume.set(1f)
        AppVolume.duck = 1f
    }

    private fun gain() = runBlocking { AppVolume.gain.first() }

    @Test
    fun sliderEndsAreSilentAndFull() {
        AppVolume.set(0f)
        assertEquals(0f, gain(), 0f)
        AppVolume.set(1f)
        assertEquals(1f, gain(), 0f)
        AppVolume.set(3f)
        assertEquals(1f, AppVolume.level.value, 0f)
    }

    @Test
    fun jarvisDuckingDoesNotChangeTheChosenVolume() {
        AppVolume.set(0.5f)
        AppVolume.duck = 0.4f
        assertEquals(0.25f * 0.4f, gain(), 0.0001f)
        assertEquals(0.5f, AppVolume.level.value, 0f)

        AppVolume.duck = 1f
        assertEquals(0.25f, gain(), 0.0001f)
    }
}
