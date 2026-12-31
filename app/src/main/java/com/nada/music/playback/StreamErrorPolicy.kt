package com.nada.music.playback

import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import com.nada.music.data.local.LocalMusic
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.util.concurrent.ConcurrentHashMap

/**
 * Menentukan apa yang dilakukan kalau sebuah lagu gagal dimuat.
 *
 * Percobaan ulang terjadi di dalam pemuat ExoPlayer, jadi pemutar tetap "memuat" (bukan error) dan
 * layanannya tidak dimatikan Android saat layar mati. ExoPlayer juga memuat lagu berikutnya lebih
 * awal, jadi masalahnya sering sudah beres sebelum lagu sekarang habis.
 *
 * - Internet putus: menunggu tanpa batas, lalu lanjut sendiri.
 * - URL ditolak (403) atau data rusak: URL dan/atau cache lagu itu dibuang, lalu diambil ulang.
 * - Lagu memang tidak tersedia: menyerah cepat, supaya bisa dilewati dengan alasan yang jelas.
 */
@UnstableApi
open class StreamErrorPolicy(
    private val isOnline: () -> Boolean,
    private val forgetUrl: (songId: String) -> Unit,
    private val forgetCache: (songId: String) -> Unit,
    private val onWaitingForNetwork: (Boolean) -> Unit = {},
) : DefaultLoadErrorHandlingPolicy() {

    enum class Problem(val maxRetries: Int, val reason: String) {
        UNAVAILABLE(2, "tidak tersedia di YouTube"),
        UNREADABLE(3, "datanya gagal dibaca dari YouTube"),
        REJECTED(4, "ditolak server YouTube"),
        CORRUPT(2, "data audionya rusak"),
        NETWORK(5, "koneksi bermasalah"),
    }

    /** Lagu yang sudah menyerah dimuat. */
    data class Failure(val songId: String, val reason: String)

    private val attempts = ConcurrentHashMap<String, Int>()

    @Volatile
    private var failure: Failure? = null

    /** Kegagalan terakhir, sekali ambil. */
    fun takeFailure(): Failure? = failure.also { failure = null }

    /** Buang URL dan cache lagu ini, supaya percobaan berikutnya mulai dari nol. */
    fun forget(songId: String) {
        forgetUrl(songId)
        forgetCache(songId)
    }

    // Batas percobaan diatur sendiri di getRetryDelayMsFor (C.TIME_UNSET = menyerah).
    override fun getMinimumLoadableRetryCount(dataType: Int): Int = Int.MAX_VALUE

    override fun getRetryDelayMsFor(info: LoadErrorInfo): Long {
        val uri = info.loadEventInfo.dataSpec.uri
        val videoId = SongUri.videoId(uri)
        if (videoId == null) {
            // Musik lokal: aturan bawaan ExoPlayer sudah cukup (file hilang langsung menyerah).
            val delay = if (info.errorCount > LOCAL_RETRIES) C.TIME_UNSET else super.getRetryDelayMsFor(info)
            if (delay == C.TIME_UNSET) failure = Failure(LocalMusic.ID_PREFIX + uri, "filenya tidak bisa dibuka")
            return delay
        }

        val problem = problemOf(info.exception)
        if (problem.canBeOffline && !isOnline()) {
            attempts.remove(videoId)
            onWaitingForNetwork(true)
            return OFFLINE_POLL_MS
        }
        onWaitingForNetwork(false)

        // errorCount kembali ke 1 kalau sejak error terakhir ada data yang berhasil masuk.
        val attempt = if (info.errorCount <= 1) 1 else (attempts[videoId] ?: 0) + 1
        if (attempt > problem.maxRetries) {
            attempts.remove(videoId)
            forgetUrl(videoId)
            failure = Failure(videoId, problem.reason)
            return C.TIME_UNSET
        }
        attempts[videoId] = attempt
        when (problem) {
            Problem.CORRUPT -> forget(videoId)
            // Sekali gangguan jaringan belum tentu URL-nya salah; kalau berulang, ambil URL baru.
            Problem.NETWORK -> if (attempt >= 2) forgetUrl(videoId)
            else -> forgetUrl(videoId)
        }
        return delayFor(problem, attempt)
    }

    private val Problem.canBeOffline get() = this == Problem.NETWORK || this == Problem.UNREADABLE

    companion object {
        private const val LOCAL_RETRIES = 3
        private const val OFFLINE_POLL_MS = 2_000L

        fun delayFor(problem: Problem, attempt: Int): Long = when (problem) {
            // URL baru biasanya langsung berhasil, jadi percobaan pertama tidak perlu ditunda.
            Problem.REJECTED, Problem.CORRUPT -> (attempt - 1) * 1_000L
            else -> (500L shl attempt).coerceAtMost(8_000L)
        }

        fun problemOf(error: Throwable): Problem {
            for (e in generateSequence(error) { it.cause }.take(10)) {
                when {
                    e is ContentNotAvailableException -> return Problem.UNAVAILABLE
                    e is ReCaptchaException -> return Problem.REJECTED
                    e is ExtractionException -> return Problem.UNREADABLE
                    e is HttpDataSource.InvalidResponseCodeException -> return when (e.responseCode) {
                        416 -> Problem.CORRUPT
                        in 400..499 -> Problem.REJECTED
                        else -> Problem.NETWORK
                    }
                    e is ParserException -> return Problem.CORRUPT
                    e is DataSourceException &&
                        e.reason == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE -> return Problem.CORRUPT
                }
            }
            return Problem.NETWORK
        }
    }
}
