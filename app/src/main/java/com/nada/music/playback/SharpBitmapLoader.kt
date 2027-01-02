package com.nada.music.playback

import android.graphics.Bitmap
import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import com.nada.music.data.coverUrl

/** Sampul tajam untuk notifikasi dan layar kunci. Kalau versi itu gagal dimuat, dipakai alamat aslinya. */
@UnstableApi
class SharpBitmapLoader(private val loader: BitmapLoader) : BitmapLoader by loader {

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        val sharp = coverUrl(uri.toString(), LOCK_SCREEN_PX).toUri()
        if (sharp == uri) return loader.loadBitmap(uri)
        return Futures.catchingAsync(
            loader.loadBitmap(sharp), Exception::class.java, { loader.loadBitmap(uri) }, MoreExecutors.directExecutor(),
        )
    }

    private companion object {
        const val LOCK_SCREEN_PX = 544
    }
}
