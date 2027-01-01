package com.nada.music.ui.home

import com.nada.music.data.Song
import com.nada.music.data.importer.SpotifyTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.net.SocketTimeoutException

class TrendingChartTest {

    private val tracks = (1..50).map { SpotifyTrack("Lagu $it", "Artis", 200) }
    private val asked = mutableListOf<String>()

    private fun songOf(track: SpotifyTrack) = Song("id-${track.title}", track.title, track.artist, null, 200)

    private fun chart(scope: CoroutineScope, find: suspend (SpotifyTrack) -> Song?) =
        TrendingChart(scope, { tracks }) { asked += it.title; find(it) }

    private suspend fun CoroutineScope.settle() = coroutineContext.job.children.toList().forEach { it.join() }

    private val TrendingChart.ready get() = state.value as TrendingState.Ready
    private fun TrendingChart.count(search: ChartSearch) = ready.entries.count { it.search == search }

    @Test
    fun aMissingSongIsNotAFailure() = runBlocking {
        val chart = chart(this) { if (it.title == "Lagu 3") null else songOf(it) }
        chart.load()
        settle()
        assertEquals(50, chart.count(ChartSearch.Done))
        assertNull(chart.ready.entries[2].song)
        assertNull(chart.ready.problem)
    }

    @Test
    fun withoutInternetItStopsEarlyAndCanBeRetried() = runBlocking {
        var online = false
        val chart = chart(this) { if (online) songOf(it) else throw SocketTimeoutException("timeout") }
        chart.load()
        settle()
        assertTrue("terlalu banyak mencoba: ${asked.size}", asked.size <= 8)
        assertEquals(50, chart.count(ChartSearch.Failed))
        assertEquals("Internetnya terlalu lambat, YouTube tidak menjawab.", chart.ready.problem)

        online = true
        chart.retryFailed()
        settle()
        assertEquals(50, chart.ready.entries.count { it.song != null })
        assertNull(chart.ready.problem)
    }

    @Test
    fun aCaptchaStopsTheSearchAtOnce() = runBlocking {
        val chart = chart(this) { throw ReCaptchaException("captcha", "") }
        chart.load()
        settle()
        assertTrue("terlalu banyak mencoba: ${asked.size}", asked.size <= 4)
        assertNotNull(chart.ready.problem)
    }

    @Test
    fun tappingAFailedSongSearchesItAgain() = runBlocking {
        var online = false
        val chart = chart(this) { if (online) songOf(it) else throw SocketTimeoutException("timeout") }
        chart.load()
        settle()
        val played = mutableListOf<String>()
        chart.playFrom(7) { songs, index -> played += songs[index].title }
        settle()
        assertEquals("lagu lain tidak boleh ikut diputar", emptyList<String>(), played)
        online = true
        chart.playFrom(7) { songs, index -> played += songs[index].title }
        settle()
        assertEquals(listOf("Lagu 7"), played)
    }

    @Test
    fun playAllSkipsTheSongsThatFailed() = runBlocking {
        val chart = chart(this) { if (it.title == "Lagu 1") throw SocketTimeoutException("timeout") else songOf(it) }
        chart.load()
        settle()
        var played = emptyList<Song>()
        chart.playAll { played = it }
        settle()
        assertEquals("Lagu 2", played.first().title)
        assertEquals(49, played.size)
    }
}
