package com.nada.music.audio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Mengukur ketukan bass dari audio yang sedang diputar, untuk animasi yang ikut berdenyut.
 *
 * Audio diolah lebih dulu daripada terdengar (tertahan di buffer sampai setengah detik), jadi tiap
 * potongan 10 ms disimpan bersama waktunya di dalam lagu. Yang dikembalikan [current] adalah potongan
 * di posisi yang sedang terdengar menurut [setPosition].
 */
class BeatMeter(private val nanoTime: () -> Long = System::nanoTime) {

    /** Hanya mengukur selama ada animasi yang memakainya. */
    @Volatile var enabled = false

    private val times = LongArray(SLOTS)
    private val pulses = FloatArray(SLOTS)
    @Volatile private var written = 0L
    @Volatile private var firstValid = 0L

    // Posisi yang sedang terdengar.
    @Volatile private var positionUs = 0L
    @Volatile private var positionAt = 0L
    @Volatile private var running = false

    // Keadaan pengukuran; hanya disentuh oleh thread audio.
    private var sampleRate = 48_000
    private var hop = 480
    private var alpha = 0f
    private var bufferUs = 0L
    private var bufferSamples = 0
    private var low1 = 0f
    private var low2 = 0f
    private var energy = 0f
    private var count = 0
    private var average = 0f
    private var peak = MIN_PEAK
    private var last = 0f
    private var pulse = 0f

    fun configure(sampleRate: Int) {
        this.sampleRate = sampleRate
        hop = sampleRate / 100
        alpha = (1 - exp(-2 * PI * 140 / sampleRate)).toFloat()
    }

    /** Audio yang tertahan dibuang, misalnya karena posisinya digeser. */
    fun flush() {
        firstValid = written
        low1 = 0f
        low2 = 0f
        energy = 0f
        count = 0
        last = 0f
        pulse = 0f
    }

    /** Posisi yang sedang terdengar sekarang, dalam satuan waktu yang sama dengan [startBuffer]. */
    fun setPosition(us: Long) {
        positionUs = us
        positionAt = nanoTime()
    }

    fun setPlaying(playing: Boolean) {
        positionUs = heardUs()
        positionAt = nanoTime()
        running = playing
    }

    /** Di antara dua laporan posisi, waktunya diperkirakan supaya denyutnya mulus di tiap bingkai. */
    private fun heardUs(): Long =
        if (running) positionUs + ((nanoTime() - positionAt) / 1000).coerceAtMost(MAX_GUESS_US) else positionUs

    /** Panggil sebelum [add] untuk tiap buffer: [timeUs] adalah waktu sampel pertamanya. */
    fun startBuffer(timeUs: Long) {
        bufferUs = timeUs
        bufferSamples = 0
    }

    /** [sample] mono, -1..1. */
    fun add(sample: Float) {
        bufferSamples++
        low1 += alpha * (sample - low1)
        low2 += alpha * (low1 - low2)
        energy += low2 * low2
        if (++count < hop) return

        val level = sqrt(energy / hop)
        energy = 0f
        count = 0
        average += (level - average) * 0.012f
        peak = maxOf(level, peak * 0.9985f, MIN_PEAK)
        // Ketukan = bass yang naik mendadak di atas rata-ratanya, relatif terhadap puncak lagu ini.
        val rise = if (level > last) ((level - average * 1.15f) / (peak - average * 0.7f).coerceAtLeast(MIN_PEAK)) else 0f
        last = level
        pulse = maxOf(pulse * DECAY, rise.coerceIn(0f, 1f))

        val slot = (written % SLOTS).toInt()
        times[slot] = bufferUs + bufferSamples * 1_000_000L / sampleRate
        pulses[slot] = pulse
        written++
    }

    /** Kuatnya denyut yang sedang terdengar, 0..1. */
    fun current(): Float {
        val now = heardUs()
        val end = written
        val oldest = maxOf(firstValid, end - SLOTS + 1)
        var i = end - 1
        while (i >= oldest) {
            val slot = (i % SLOTS).toInt()
            if (times[slot] <= now) {
                // Potongan yang sudah lama lewat (audio berhenti mengalir): biarkan meredup.
                return pulses[slot] * exp(-(now - times[slot]) / 190_000f)
            }
            i--
        }
        return 0f
    }

    companion object {
        private const val SLOTS = 512 // ±5 detik, jauh di atas isi buffer pemutar
        private const val MAX_GUESS_US = 200_000L
        private const val MIN_PEAK = 0.02f // bass yang lebih pelan dari ini tidak dianggap ketukan
        private const val DECAY = 0.948f // turun ke sepertiga dalam ±0,2 detik

        /** Pengukur untuk lagu yang sedang diputar. */
        val playback = BeatMeter()
    }
}
