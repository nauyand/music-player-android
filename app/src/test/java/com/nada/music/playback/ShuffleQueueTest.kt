package com.nada.music.playback

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class ShuffleQueueTest {

    @Test
    fun unplayedSongsBeforeTheCurrentOneAreMovedAfterIt() {
        val order = intArrayOf(4, 1, 3, 0, 2)
        val fixed = ShuffleQueue.repair(order, current = 3, random = Random(1)) { it == 1 }
        assertEquals(listOf(1, 3), fixed.take(2))
        assertEquals(setOf(0, 2, 4), fixed.drop(2).toSet())
    }

    @Test
    fun orderIsKeptWhenNothingIsMissed() {
        val order = intArrayOf(3, 1, 0, 2)
        assertArrayEquals(order, ShuffleQueue.repair(order, current = 1) { it == 3 })
        // Diperbaiki sekali saja: hasilnya tidak berubah kalau diperiksa lagi.
        val once = ShuffleQueue.repair(order, current = 2) { false }
        assertArrayEquals(once, ShuffleQueue.repair(once, current = 2) { false })
    }

    @Test
    fun upNextSongsComeRightAfterTheCurrentOne() {
        val order = intArrayOf(5, 0, 1, 2, 3, 4)
        val fixed = ShuffleQueue.repair(order, current = 0, isUpNext = { it == 4 || it == 5 }) { false }
        assertEquals(listOf(0, 4, 5), fixed.take(3))
    }
}
