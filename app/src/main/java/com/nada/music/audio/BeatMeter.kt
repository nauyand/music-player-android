package com.nada.music.audio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Mengukur ketukan bass dari audio yang sedang diputar, untuk animasi yang ikut berdenyut.
 *
 * Audio diproses lebih dulu daripada terdengar (tertahan di buffer sampai setengah detik), jadi
 * tiap potongan 10 ms diberi jam kapan akan terdengar. Jam itu hanya berjalan selama lagu berbunyi,
 * sehingga jeda dan buffering tidak menggeser denyutnya.
 */
class BeatMeter(private val nanoTime: () -> Long = System::nanoTime) {

    /** Hanya mengukur selama ada animasi yang memakainya. */
    @Volatile var enabled = false

    /** Kecepatan putar; lagu yang dipercepat ketukannya juga lebih rapat. */
    @Volatile var speed = 1f

    private val heardAt = LongArray(SLOTS)
    private val pulses = FloatArray(SLOTS)
    @Volatile private var written = 0L
    @Volatile private var firstValid = 0L

    // Jam putar.
    @Volatile private var elapsed = 0L
    @Volatile private var runningSince = NOT_RUNNING

    // Keadaan pengukuran; hanya disentuh oleh thread audio.
    private var alpha = 0f
    private var hop = 0
    private var low1 = 0f
    private var low2 = 0f
    private var energy = 0f
    private var count = 0
    private var average = 0f
    private var peak = MIN_PEAK
    private var last = 0f
    private var pulse = 0f
    private var nextHeard = 0L

    fun setPlaying(playing: Boolean) {
        val now = nanoTime()
        val since = runningSince
        if (playing && since == NOT_RUNNING) {
            runningSince = now
        } else if (!playing && since != NOT_RUNNING) {
            elapsed += now - since
            runningSince = NOT_RUNNING
        }
    }

    private fun clock(): Long {
        val since = runningSince
        return if (since == NOT_RUNNING) elapsed else elapsed + nanoTime() - since
    }

    fun configure(sampleRate: Int) {
        hop = sampleRate / 100
        alpha = (1 - exp(-2 * PI * 140 / sampleRate)).toFloat()
        flush()
    }

    /** Audio yang tertahan dibuang (geser posisi, ganti lagu manual). */
    fun flush() {
        firstValid = written
        nextHeard = 0
        low1 = 0f
        low2 = 0f
        energy = 0f
        count = 0
        last = 0f
        pulse = 0f
    }

    /** [sample] mono, -1..1. */
    fun add(sample: Float) {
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

        nextHeard = maxOf(nextHeard + (10_000_000L / speed).toLong(), clock())
        val slot = (written % SLOTS).toInt()
        heardAt[slot] = nextHeard
        pulses[slot] = pulse
        written++
    }

    /** Kuatnya denyut yang sedang terdengar, 0..1. */
    fun current(): Float {
        val now = clock()
        val end = written
        var i = end - 1
        val oldest = maxOf(firstValid, end - SLOTS + 1)
        while (i >= oldest) {
            val slot = (i % SLOTS).toInt()
            if (heardAt[slot] <= now) {
                // Potongan yang sudah lama lewat (audio berhenti mengalir): biarkan meredup.
                val age = (now - heardAt[slot]) / 1e9f
                return pulses[slot] * exp(-age / 0.19f)
            }
            i--
        }
        return 0f
    }

    companion object {
        private const val SLOTS = 512
        private const val NOT_RUNNING = Long.MIN_VALUE
        private const val MIN_PEAK = 0.02f // bass yang lebih pelan dari ini tidak dianggap ketukan
        private const val DECAY = 0.948f // turun ke sepertiga dalam ±0,2 detik

        /** Pengukur untuk lagu yang sedang diputar. */
        val playback = BeatMeter()
    }
}
