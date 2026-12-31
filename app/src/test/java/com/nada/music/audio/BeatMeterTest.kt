package com.nada.music.audio

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Lagu buatan: tendangan bass 60 Hz tiap 0,5 detik, ditambah nada tinggi yang terus berbunyi. */
class BeatMeterTest {
    private val rate = 48_000
    private var nowMs = 0L
    private val meter = BeatMeter { nowMs * 1_000_000L }

    private var positionMs = 0L
    private var accepts = true
    private var received = 0

    /** Pengganti speaker: posisinya diatur oleh tes. */
    private val speaker = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(AudioSink::class.java)) { _, method, args ->
        when (method.name) {
            "handleBuffer" -> accepts.also { if (it) received += (args[0] as ByteBuffer).remaining() }
            "getCurrentPositionUs" -> positionMs * 1000
            else -> null
        }
    } as AudioSink

    private val sink = BeatAudioSink(speaker, meter).apply {
        val pcm = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_16BIT)
        configure(pcm.setSampleRate(rate).setChannelCount(2).build(), 0, null)
    }

    private fun song(ms: Float): Float {
        val t = ms / 1000
        val sinceKick = t % 0.5f
        val kick = 0.7f * exp(-sinceKick * 14) * sin(2 * PI.toFloat() * 60 * sinceKick)
        return kick + 0.15f * sin(2 * PI.toFloat() * 3_000 * t)
    }

    private fun buffer(fromMs: Long, sample: (Float) -> Float): ByteBuffer {
        val frames = rate / 50
        val out = ByteBuffer.allocateDirect(frames * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val value = (sample(fromMs + i * 1000f / rate) * 32_767).toInt().toShort()
            out.putShort(value).putShort(value)
        }
        out.flip()
        return out
    }

    private fun send(fromMs: Long, toMs: Long, sample: (Float) -> Float = ::song) {
        for (ms in fromMs until toMs step 20) sink.handleBuffer(buffer(ms, sample), ms * 1000, 1)
    }

    /** Memutar [fromMs]..[toMs] dengan 500 ms audio selalu tertahan di buffer. */
    private fun play(fromMs: Long, toMs: Long, sample: (Float) -> Float = ::song): Map<Long, Float> {
        val levels = LinkedHashMap<Long, Float>()
        for (ms in fromMs until toMs step 10) {
            nowMs += 10
            // Pemutar melaporkan posisinya lebih jarang daripada layar digambar.
            if (ms % 50 == 0L) {
                positionMs = ms
                sink.getCurrentPositionUs(false)
            }
            if (ms % 20 == 0L) send(ms + 500, ms + 520, sample)
            levels[ms] = meter.current()
        }
        return levels
    }

    private fun assertBeats(levels: Map<Long, Float>, kicks: Iterable<Long>) {
        for (kick in kicks) {
            val near = (kick..kick + 60 step 10).maxOf { levels.getValue(it) }
            val before = levels.getValue(kick - 40)
            assertTrue("ketukan $kick ms: $near", near > 0.6f)
            assertTrue("sebelum $kick ms: $before", before < 0.25f)
        }
    }

    @Test
    fun `denyut muncul saat ketukan terdengar, bukan saat audionya diproses`() {
        meter.enabled = true
        send(0, 500)
        sink.play()
        assertBeats(play(0, 4_000), 1_000L..3_500L step 500)
    }

    @Test
    fun `tetap pas saat baru dinyalakan di tengah lagu`() {
        send(0, 500)
        sink.play()
        play(0, 2_000)
        meter.enabled = true
        assertBeats(play(2_000, 6_000), 3_500L..5_500L step 500)
    }

    @Test
    fun `tetap pas setelah dijeda dan digeser`() {
        meter.enabled = true
        send(0, 500)
        sink.play()
        play(0, 2_000)
        sink.pause()
        nowMs += 60_000
        sink.play()
        assertBeats(play(2_000, 4_000), 2_500L..3_500L step 500)

        sink.flush()
        assertEquals(0f, meter.current(), 0f)
        send(90_000, 90_500)
        assertBeats(play(90_000, 93_000), 91_000L..92_500L step 500)
    }

    @Test
    fun `nada tinggi tanpa bass tidak berdenyut`() {
        meter.enabled = true
        val tone = { ms: Float -> 0.4f * sin(2 * PI.toFloat() * 3 * ms) }
        send(0, 500, tone)
        sink.play()
        val levels = play(0, 3_000, tone)
        // Nada yang tiba-tiba mulai memang sebuah hentakan; yang diuji adalah sesudahnya.
        val loudest = levels.filterKeys { it >= 200 }.values.max()
        assertTrue("terbesar $loudest di ${levels.maxBy { it.value }}", loudest < 0.1f)
    }

    @Test
    fun `audio diteruskan utuh dan buffer yang dikirim ulang hanya diukur sekali`() {
        meter.enabled = true
        sink.play()
        send(0, 480)
        val kick = buffer(500, ::song)
        received = 0
        accepts = false
        repeat(30) { sink.handleBuffer(kick, 500_000, 1) }
        accepts = true
        sink.handleBuffer(kick, 500_000, 1)
        assertEquals(rate / 50 * 4, received)
        send(520, 600)
        positionMs = 530
        sink.getCurrentPositionUs(false)
        assertTrue("${meter.current()}", meter.current() > 0.6f)
    }
}
