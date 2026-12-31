package com.nada.music.playback

import android.content.Context
import com.nada.music.data.Song
import com.nada.music.data.local.LocalMusic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.random.Random

/**
 * "Acak pintar": saat antrean hampir habis, lagu berikutnya tidak hanya lagu terkait dari lagu
 * yang sedang diputar (yang sering isinya versi lain dari lagu yang sama), tapi campuran dari
 * riwayat dengar, lagu yang sering diputar, lagu favorit, dan lagu terkait dari lagu-lagu itu.
 */
object SmartShuffle {

    private const val PREFS = "radio"
    private const val KEY_SMART = "smart_shuffle"

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun load(context: Context) {
        _enabled.value = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SMART, false)
    }

    fun set(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_SMART, value).apply()
        _enabled.value = value
    }

    /** Kata yang tidak membedakan lagu: "Laut Kidul (Official Video)" = "Laut Kidul Lirik". */
    private val NOISE_WORDS = setOf(
        "official", "video", "music", "musik", "audio", "lirik", "lyric", "lyrics", "cover", "remix", "live",
        "version", "versi", "ft", "feat", "featuring", "mv", "hd", "full", "album", "akustik", "acoustic", "slowed",
        "reverb", "sped", "up", "dj", "koplo", "karaoke", "instrumental", "the", "a",
    )

    /**
     * Kunci judul untuk mengenali "lagu yang sama / mirip": dua kata pertama yang berarti,
     * tanpa isi kurung dan kata seperti "official", "lirik", "cover".
     */
    fun titleKey(title: String): String {
        val words = title.lowercase()
            .replace(Regex("[(\\[{【].*?[)\\]}】]"), " ")
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 && it !in NOISE_WORDS }
        return if (words.isEmpty()) title.lowercase().trim() else words.take(2).joinToString(" ")
    }

    private val ARTIST_SEPARATOR = Regex("\\s*[,&/]\\s*|\\s+(?:feat|ft|featuring|dan|and|x)\\.?\\s+")
    private val ARTIST_NOISE = Regex("\\b(official|vevo|topic|channel|music)\\b|[^\\p{L}\\p{N}]+")

    /** Penyanyi utama, supaya "Tulus", "Tulus - Topic", dan "Tulus feat. X" dianggap orang yang sama. */
    fun artistKey(song: Song): String =
        song.artist.lowercase().trim().split(ARTIST_SEPARATOR).first().replace(ARTIST_NOISE, "")

    /**
     * Memilih lagu "benih": lagu lain yang lagu terkaitnya dipakai untuk mengisi antrean. Penyanyinya
     * diusahakan beda dari [current] dan beda satu sama lain, supaya hasilnya tidak berputar di
     * penyanyi atau pencarian yang sama.
     */
    fun pickSeeds(current: Song, pool: List<Song>, count: Int, random: Random = Random.Default): List<Song> {
        val currentKey = titleKey(current.title)
        val seenArtists = hashSetOf(artistKey(current))
        val (varied, rest) = pool
            .filter { !LocalMusic.isLocal(it.id) && it.id != current.id && titleKey(it.title) != currentKey }
            .shuffled(random)
            .partition { seenArtists.add(artistKey(it)) }
        return (varied + rest).take(count)
    }

    /**
     * Menyusun [count] lagu berikutnya. Setiap penyanyi dibatasi [MAX_PER_ARTIST] lagu (penyanyi lagu
     * sekarang: satu), dan lagu yang terkait langsung dengan [current] dibatasi [MAX_FROM_CURRENT].
     * Hasilnya bisa kurang dari [count]: lebih baik sedikit tapi beragam, karena antrean ditambah lagi
     * saat hampir habis.
     *
     * @param current lagu yang sedang diputar.
     * @param relatedNow lagu terkait dari [current] (dipakai sedikit saja).
     * @param relatedSeeds lagu terkait dari lagu lain yang pernah didengar.
     * @param personal riwayat + sering diputar + favorit.
     * @param queue lagu yang sudah ada di antrean (tidak diulang).
     */
    fun mix(
        current: Song,
        relatedNow: List<Song>,
        relatedSeeds: List<Song>,
        personal: List<Song>,
        queue: List<Song>,
        count: Int = 10,
        random: Random = Random.Default,
    ): List<Song> {
        val usedIds = HashSet<String>().apply {
            add(current.id)
            queue.forEach { add(it.id) }
        }
        // Lagu yang mirip dengan lagu sekarang atau beberapa lagu terakhir tidak dipakai.
        val usedKeys = HashSet<String>().apply {
            add(titleKey(current.title))
            queue.takeLast(RECENT_KEYS).forEach { add(titleKey(it.title)) }
        }
        val currentArtist = artistKey(current)
        val perArtist = HashMap<String, Int>()
        val result = ArrayList<Song>(count)

        fun isNew(s: Song) = s.id !in usedIds && titleKey(s.title) !in usedKeys
        fun artistHasRoom(s: Song): Boolean {
            val artist = artistKey(s)
            if (artist.isEmpty()) return true
            val limit = if (artist == currentArtist) 1 else MAX_PER_ARTIST
            return (perArtist[artist] ?: 0) < limit
        }
        fun add(s: Song) {
            result += s
            usedIds += s.id
            usedKeys += titleKey(s.title)
            perArtist.merge(artistKey(s), 1, Int::plus)
        }

        val pools = listOf(
            personal.shuffled(random),
            relatedSeeds.shuffled(random),
            relatedNow.shuffled(random),
        )
        // Urutan bergiliran: riwayat, terkait-lain, terkait-sekarang, riwayat, terkait-lain, ...
        val pattern = intArrayOf(0, 1, 2, 0, 1)
        var fromCurrent = 0
        var lastArtist = currentArtist
        var step = 0
        var misses = 0
        while (result.size < count && misses < pattern.size) {
            val poolIndex = pattern[step++ % pattern.size]
            val candidates = if (poolIndex == 2 && fromCurrent >= MAX_FROM_CURRENT) {
                emptyList()
            } else {
                pools[poolIndex].filter { isNew(it) && artistHasRoom(it) }
            }
            // Usahakan penyanyinya beda dengan lagu sebelumnya.
            val pick = candidates.firstOrNull { artistKey(it) != lastArtist } ?: candidates.firstOrNull()
            if (pick == null) {
                misses++
                continue
            }
            misses = 0
            add(pick)
            lastArtist = artistKey(pick)
            if (poolIndex == 2) fromCurrent++
        }
        // Riwayat masih sedikit: isi sisanya tanpa batas penyanyi, tetap tanpa versi lain dari lagu
        // yang sama. Lagu yang terkait langsung dengan lagu sekarang dipakai paling akhir.
        if (result.size - fromCurrent < MIN_VARIED) {
            for (s in pools.flatten()) {
                if (result.size >= count) break
                if (isNew(s)) add(s)
            }
        }
        return result
    }

    private const val RECENT_KEYS = 6

    /** Paling banyak lagu terkait langsung dari lagu sekarang per tambahan antrean. */
    private const val MAX_FROM_CURRENT = 2

    private const val MAX_PER_ARTIST = 2

    /** Kalau lagu di luar seputar lagu sekarang kurang dari ini, batas-batas di atas dilonggarkan. */
    private const val MIN_VARIED = 5
}
