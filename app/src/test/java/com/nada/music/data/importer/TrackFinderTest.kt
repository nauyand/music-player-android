package com.nada.music.data.importer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.nada.music.data.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.net.SocketTimeoutException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class TrackFinderTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val track = SpotifyTrack("Amnesia", "Al-Ghazali", 218)
    private val song = Song("abcdefghijk", "Amnesia", "Al Ghazali", "https://contoh.id/a.jpg", 218)
    private var asked = 0

    private fun finder(now: Long = 0, search: suspend (String) -> List<Song>) =
        TrackFinder(SongMatches(context) { now }, listOf(0L, 0L)) { asked++; search(it) }

    @Test
    fun aShortConnectionDropIsRetried() = runBlocking {
        val finder = finder { if (asked < 3) throw SocketTimeoutException("timeout") else listOf(song) }
        assertEquals(song, finder.find(track))
        assertEquals(3, asked)
    }

    @Test
    fun aFailedSearchIsNotReportedAsMissing() {
        assertThrows(IOException::class.java) {
            runBlocking { finder { throw SocketTimeoutException("timeout") }.find(track) }
        }
        assertEquals(3, asked)
    }

    @Test
    fun youTubeRefusingIsNotRetried() {
        assertThrows(ReCaptchaException::class.java) {
            runBlocking { finder { throw ReCaptchaException("captcha", "") }.find(track) }
        }
        assertEquals(1, asked)
    }

    @Test
    fun aMissingSongIsNull() = runBlocking {
        assertNull(finder { emptyList() }.find(track))
    }

    @Test
    fun foundSongsSurviveARestartForAMonth() = runBlocking {
        val day = 24 * 60 * 60 * 1000L
        finder(now = 0) { listOf(song) }.find(track)
        assertEquals(song, finder(now = 29 * day) { error("tidak perlu mencari lagi") }.find(track))
        assertEquals(1, asked)
        finder(now = 31 * day) { listOf(song) }.find(track)
        assertEquals(2, asked)
    }
}
