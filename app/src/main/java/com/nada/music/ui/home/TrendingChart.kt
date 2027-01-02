package com.nada.music.ui.home

import com.nada.music.data.MusicRepository
import com.nada.music.data.Song
import com.nada.music.data.importer.SpotifyTrack
import com.nada.music.ui.components.friendlyError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException

enum class ChartSearch {
    Waiting,

    /** Pencarian selesai. Kalau lagunya kosong, berarti memang tidak ada di YouTube. */
    Done,

    /** Pencariannya gagal (internet atau YouTube), jadi belum tahu lagunya ada atau tidak. */
    Failed,
}

/** Satu baris tangga lagu. [song] terisi setelah lagunya ketemu di YouTube. */
data class ChartEntry(
    val rank: Int,
    val track: SpotifyTrack,
    val song: Song? = null,
    val search: ChartSearch = ChartSearch.Waiting,
)

sealed interface TrendingState {
    data object Loading : TrendingState
    data class Failed(val message: String) : TrendingState

    /** [problem] menjelaskan kenapa ada lagu yang gagal dicari. */
    data class Ready(val entries: List<ChartEntry>, val problem: String? = null) : TrendingState
}

/** Tangga lagu Top 50 Indonesia. Setiap lagu dicari di YouTube di latar belakang. */
class TrendingChart(
    private val scope: CoroutineScope,
    private val loadTracks: suspend (forceRefresh: Boolean) -> List<SpotifyTrack>,
    private val find: suspend (SpotifyTrack) -> Song?,
) {
    private val _state = MutableStateFlow<TrendingState>(TrendingState.Loading)
    val state: StateFlow<TrendingState> = _state

    private var job: Job? = null

    private val entries get() = (_state.value as? TrendingState.Ready)?.entries.orEmpty()

    fun load(forceRefresh: Boolean = false) {
        job?.cancel()
        job = scope.launch {
            _state.value = TrendingState.Loading
            val tracks = try {
                loadTracks(forceRefresh)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = TrendingState.Failed("Tangga lagu tidak bisa dimuat. ${friendlyError(e)}")
                return@launch
            }
            _state.value = TrendingState.Ready(tracks.mapIndexed { i, t -> ChartEntry(rank = i + 1, track = t) })
            searchAll()
        }
    }

    /** Mencari lagi lagu yang tadi gagal. */
    fun retryFailed() {
        job?.cancel()
        _state.update { state ->
            if (state !is TrendingState.Ready) return@update state
            TrendingState.Ready(
                state.entries.map { if (it.search == ChartSearch.Failed) it.copy(search = ChartSearch.Waiting) else it },
            )
        }
        job = scope.launch { searchAll() }
    }

    /** Cari dari peringkat teratas dulu, beberapa sekaligus. */
    private suspend fun searchAll() = coroutineScope {
        val gate = Semaphore(MusicRepository.SEARCH_PARALLELISM)
        var failures = 0
        entries.filter { it.search == ChartSearch.Waiting }.forEach { entry ->
            launch {
                gate.withPermit {
                    if (failures >= MAX_FAILURES) {
                        // Internet mati atau YouTube menolak: jangan habiskan waktu mencoba sisanya.
                        update(entry, null, ChartSearch.Failed)
                        return@withPermit
                    }
                    val error = search(entry)
                    if (error is ReCaptchaException) failures = MAX_FAILURES else if (error != null) failures++
                }
            }
        }
    }

    /** @return error kalau pencariannya gagal. */
    private suspend fun search(entry: ChartEntry): Exception? = try {
        update(entry, find(entry.track), ChartSearch.Done)
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        update(entry, null, ChartSearch.Failed, friendlyError(e))
        e
    }

    private fun update(entry: ChartEntry, song: Song?, search: ChartSearch, problem: String? = null) {
        _state.update { state ->
            if (state !is TrendingState.Ready) return@update state
            val entries = state.entries.map {
                if (it.rank == entry.rank && it.track == entry.track) it.copy(song = song, search = search) else it
            }
            val failed = entries.any { it.search == ChartSearch.Failed }
            TrendingState.Ready(entries, (problem ?: state.problem).takeIf { failed })
        }
    }

    /** Memastikan lagu di peringkat [rank] sudah dicari. Yang tadi gagal dicari lagi. */
    private suspend fun resolve(rank: Int): Song? {
        val entry = entries.getOrNull(rank - 1) ?: return null
        if (entry.search != ChartSearch.Done) search(entry)
        return entries.getOrNull(rank - 1)?.song
    }

    /** Lagu yang sudah ketemu, sesuai urutan peringkat. */
    private fun found(): List<Song> = entries.mapNotNull { it.song }.distinctBy { it.id }

    /** Memutar tangga lagu mulai dari [rank]. Kalau lagu itu tidak bisa dicari, tidak memutar lagu lain. */
    fun playFrom(rank: Int, play: (songs: List<Song>, startIndex: Int) -> Unit) {
        scope.launch {
            val target = resolve(rank) ?: return@launch
            val songs = found()
            play(songs, songs.indexOfFirst { it.id == target.id }.coerceAtLeast(0))
        }
    }

    fun playAll(play: (songs: List<Song>) -> Unit) {
        scope.launch {
            // Mulai dari peringkat 1, tapi jangan menunggunya kalau tadi sudah gagal dan lagu lain siap.
            if (found().isEmpty() || entries.firstOrNull()?.search == ChartSearch.Waiting) resolve(1)
            found().takeIf { it.isNotEmpty() }?.let(play)
        }
    }

    private companion object {
        const val MAX_FAILURES = 4
    }
}
