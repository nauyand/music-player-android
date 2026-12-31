package com.nada.music.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Lagu buatan: tendangan bass 60 Hz tiap 0,5 detik, ditambah nada tinggi yang terus berbunyi. */
class BeatMeterTest {
    private val rate = 48_000
    private var now = 0L
    private val meter = BeatMeter { now }.apply { configure(rate) }

    private fun kickSample(i: Int): Float {
        val t = i / rate.toFloat()
        val sinceKick = t % 0.5f
        val kick = 0.8f * exp(-sinceKick * 14) * sin(2 * PI.toFloat() * 60 * sinceKick)
        return kick + 0.15f * sin(2 * PI.toFloat() * 3_000 * t)
    }

    private fun feed(fromMs: Int, toMs: Int, sample: (Int) -> Float = ::kickSample) {
        for (i in fromMs * (rate / 1000) until toMs * (rate / 1000)) meter.add(sample(i))
    }

    /** Pemutar mengisi buffer 500 ms lebih awal, lalu menambah 20 ms tiap 20 ms. */
    private fun play(untilMs: Int, sample: (Int) -> Float = ::kickSample): List<Float> {
        feed(0, 500, sample)
        meter.setPlaying(true)
        return (0 until untilMs step 20).map { ms ->
            now = ms * 1_000_000L
            val level = meter.current()
            feed(500 + ms, 520 + ms, sample)
            level
        }
    }

    @Test
    fun `denyut muncul saat ketukan terdengar, bukan saat audionya diproses`() {
        val levels = play(4_000)
        for (kickMs in 1_000..3_500 step 500) {
            val near = levels.subList(kickMs / 20, kickMs / 20 + 4).max()
            val before = levels[kickMs / 20 - 2]
            assertTrue("ketukan $kickMs ms: $near", near > 0.6f)
            assertTrue("sebelum $kickMs ms: $before", before < 0.25f)
        }
    }

    @Test
    fun `nada tinggi tanpa bass tidak berdenyut`() {
        val levels = play(3_000) { 0.4f * sin(2 * PI.toFloat() * 3_000 * it / rate) }
        assertTrue("terbesar ${levels.drop(10).max()}", levels.drop(10).max() < 0.1f)
    }

    @Test
    fun `jeda tidak menggeser denyut berikutnya`() {
        feed(0, 1_600)
        meter.setPlaying(true)
        now = 700_000_000L
        meter.setPlaying(false)
        now += 60_000_000_000L // dijeda satu menit
        meter.setPlaying(true)
        now += 330_000_000L // tepat setelah ketukan di detik 1,0
        assertTrue(meter.current() > 0.5f)
    }

    @Test
    fun `setelah digeser, denyut dari posisi lama dibuang`() {
        feed(0, 1_000)
        meter.setPlaying(true)
        meter.flush()
        now = 520_000_000L
        assertEquals(0f, meter.current(), 0f)
    }
}
