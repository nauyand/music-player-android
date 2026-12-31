package com.nada.music.playback

import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache

/** Cache audio di disk supaya lagu yang sering diputar tidak diunduh ulang. */
@UnstableApi
object PlayerCache {
    private const val MAX_BYTES = 512L * 1024 * 1024

    @Volatile
    private var cache: SimpleCache? = null

    fun get(context: Context): SimpleCache =
        cache ?: synchronized(this) {
            cache ?: SimpleCache(
                context.cacheDir.resolve("media"),
                LeastRecentlyUsedCacheEvictor(MAX_BYTES),
                StandaloneDatabaseProvider(context),
            ).also { cache = it }
        }

    fun keyFor(videoId: String, fileId: String) = "$videoId:$fileId"

    /** Menghapus semua audio lagu ini dari cache, misalnya karena isinya ternyata rusak. */
    fun remove(context: Context, videoId: String) {
        val c = get(context)
        c.keys.filter { it.startsWith("$videoId:") }.forEach(c::removeResource)
    }
}
