package com.nada.music.data.importer

import android.content.Context
import com.nada.music.data.Song
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.io.IOException

/**
 * Mencari lagu Spotify di YouTube (artis + judul, dicocokkan dengan durasi).
 *
 * [find] membedakan "lagunya memang tidak ada" (null) dari "pencariannya gagal" (melempar error).
 */
class TrackFinder(
    private val matches: SongMatches,
    private val retryDelaysMs: List<Long> = listOf(1_000L, 3_000L),
    private val search: suspend (query: String) -> List<Song>,
) {

    suspend fun find(track: SpotifyTrack): Song? {
        val query = listOf(track.artist, track.title).filter { it.isNotBlank() }.joinToString(" ")
        matches[query]?.let { return it }
        return pickBestMatch(searchPatiently(query), track.durationSec)?.also { matches[query] = it }
    }

    /** Internet yang putus sebentar dicoba lagi. Penolakan dari YouTube tidak, karena malah makin lama dibatasi. */
    private suspend fun searchPatiently(query: String): List<Song> {
        for (wait in retryDelaysMs) {
            try {
                return search(query)
            } catch (e: IOException) {
                delay(wait)
            }
        }
        return search(query)
    }
}

/**
 * Lagu yang sudah pernah ditemukan, disimpan di HP. Tanpa ini tangga lagu (50 pencarian) dicari ulang
 * tiap aplikasi dibuka, yang lambat dan bisa membuat YouTube membatasi HP ini.
 */
class SongMatches(context: Context, private val now: () -> Long = System::currentTimeMillis) {

    private val prefs by lazy { context.getSharedPreferences("youtube_matches", Context.MODE_PRIVATE) }

    operator fun get(query: String): Song? = runCatching {
        val saved = JSONObject(prefs.getString(query.lowercase(), null) ?: return null)
        // Videonya bisa saja sudah dihapus: sesekali cari lagi.
        if (now() - saved.getLong("at") > KEEP_MS) return null
        Song(
            id = saved.getString("id"),
            title = saved.getString("title"),
            artist = saved.getString("artist"),
            thumbnailUrl = saved.optString("thumb").ifEmpty { null },
            durationSec = saved.getLong("duration"),
        )
    }.getOrNull()

    operator fun set(query: String, song: Song) {
        val saved = JSONObject()
            .put("at", now())
            .put("id", song.id)
            .put("title", song.title)
            .put("artist", song.artist)
            .put("thumb", song.thumbnailUrl.orEmpty())
            .put("duration", song.durationSec)
        prefs.edit().apply {
            if (prefs.all.size >= MAX_SAVED) clear()
            putString(query.lowercase(), saved.toString())
        }.apply()
    }

    private companion object {
        const val KEEP_MS = 30 * 24 * 60 * 60 * 1000L
        const val MAX_SAVED = 1000
    }
}
