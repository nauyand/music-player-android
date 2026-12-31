package com.nada.music.playback

import kotlin.random.Random

/**
 * Menjaga supaya "acak antrean" tidak melewatkan lagu.
 *
 * ExoPlayer mengacak seluruh antrean tanpa memperhatikan lagu yang sedang diputar. Kalau lagu itu
 * kebetulan ada di tengah urutan acak, semua lagu sebelum posisinya tidak pernah diputar. Hal yang
 * sama terjadi pada lagu yang ditambahkan belakangan: letaknya acak, bisa jatuh di belakang.
 */
object ShuffleQueue {

    /**
     * Memperbaiki urutan acak: lagu yang belum diputar tapi letaknya sebelum [current] dipindah ke
     * sesudahnya, dan lagu "putar berikutnya" ditaruh tepat setelah [current].
     *
     * @param order urutan putar sekarang, berisi indeks antrean.
     * @param isPlayed true kalau lagu di indeks itu sudah pernah diputar di antrean ini.
     * @param isUpNext true kalau lagu itu dipilih lewat "Putar berikutnya" dan belum diputar.
     * @return urutan baru. Sama persis dengan [order] kalau tidak ada yang perlu diperbaiki.
     */
    fun repair(
        order: IntArray,
        current: Int,
        random: Random = Random.Default,
        isUpNext: (Int) -> Boolean = { false },
        isPlayed: (Int) -> Boolean,
    ): IntArray {
        val at = order.indexOf(current)
        if (at < 0) return order
        val (played, missed) = order.take(at).partition(isPlayed)
        val (upNext, later) = order.drop(at + 1).partition { isUpNext(it) && !isPlayed(it) }
        val (missedUpNext, missedLater) = missed.partition(isUpNext)

        val rest = later.toMutableList()
        missedLater.forEach { rest.add(random.nextInt(rest.size + 1), it) }
        return (played + current + (upNext + missedUpNext).sorted() + rest).toIntArray()
    }
}
