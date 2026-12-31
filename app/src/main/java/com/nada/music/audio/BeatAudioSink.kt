package com.nada.music.audio

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Menyadap audio yang lewat menuju speaker untuk [BeatMeter], tanpa mengubahnya.
 *
 * Disadap di sini, bukan di AudioProcessor, karena hanya di sini diketahui waktu tiap buffer dan posisi
 * yang benar-benar sedang terdengar. Denyutnya jadi tetap pas saat lagu digeser, dipercepat, berganti
 * tanpa jeda, atau saat pengukurannya baru dinyalakan di tengah lagu.
 */
@UnstableApi
class BeatAudioSink(sink: AudioSink, private val beat: BeatMeter = BeatMeter.playback) : ForwardingAudioSink(sink) {
    private var channels = 0
    private var pending: ByteBuffer? = null

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
        channels = if (inputFormat.pcmEncoding == C.ENCODING_PCM_16BIT) inputFormat.channelCount else 0
        if (channels > 0) beat.configure(inputFormat.sampleRate)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        // Buffer yang belum habis dikirim ulang; cukup diukur sekali.
        if (beat.enabled && channels > 0 && buffer !== pending) measure(buffer, presentationTimeUs)
        val handled = super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        pending = if (handled) null else buffer
        return handled
    }

    private fun measure(buffer: ByteBuffer, timeUs: Long) {
        val input = buffer.duplicate().order(ByteOrder.nativeOrder())
        val scale = 1f / (32768f * channels)
        beat.startBuffer(timeUs)
        while (input.remaining() >= 2 * channels) {
            var sum = 0
            repeat(channels) { sum += input.short }
            beat.add(sum * scale)
        }
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long =
        super.getCurrentPositionUs(sourceEnded).also { if (it != AudioSink.CURRENT_POSITION_NOT_SET) beat.setPosition(it) }

    override fun play() {
        super.play()
        beat.setPlaying(true)
    }

    override fun pause() {
        super.pause()
        beat.setPlaying(false)
    }

    override fun flush() {
        super.flush()
        pending = null
        beat.flush()
    }

    override fun reset() {
        super.reset()
        pending = null
        beat.flush()
    }
}
