package com.nada.music.playback

import android.net.Uri
import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.nada.music.data.Song
import com.nada.music.data.local.LocalMusic

/**
 * Setiap lagu diberi URI `nada://song/<videoId>`. URL audio sebenarnya baru dicari
 * saat ExoPlayer mau memutarnya (lihat [StreamResolver]), karena URL googlevideo
 * cepat kedaluwarsa.
 */
object SongUri {
    private const val SCHEME = "nada"
    private const val HOST = "song"

    /** URI untuk diputar: file lokal langsung, lagu YouTube lewat [StreamResolver]. */
    fun of(songId: String): Uri =
        if (LocalMusic.isLocal(songId)) LocalMusic.uriOf(songId) else "$SCHEME://$HOST/$songId".toUri()

    fun videoId(uri: Uri): String? =
        if (uri.scheme == SCHEME && uri.host == HOST) uri.lastPathSegment else null
}

private const val EXTRA_DURATION = "nada.duration"
private const val EXTRA_FILLER = "nada.filler"
private const val EXTRA_UP_NEXT = "nada.upNext"

/**
 * @param filler true untuk lagu yang masuk antrean tanpa dipilih pengguna: tambahan radio, atau hasil
 *   pencarian lain di sekitar lagu yang diketuk. Acak pintar boleh membuang dan menggantinya.
 * @param upNext true untuk lagu dari menu "Putar berikutnya", supaya tetap didahulukan saat acak aktif.
 */
fun Song.toMediaItem(filler: Boolean = false, upNext: Boolean = false): MediaItem =
    MediaItem.Builder()
        .setMediaId(id)
        .setUri(SongUri.of(id))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setArtworkUri(thumbnailUrl?.toUri())
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .setExtras(
                    Bundle().apply {
                        putLong(EXTRA_DURATION, durationSec)
                        putBoolean(EXTRA_FILLER, filler)
                        putBoolean(EXTRA_UP_NEXT, upNext)
                    },
                )
                .build(),
        )
        .build()

val MediaItem.isFiller: Boolean get() = mediaMetadata.extras?.getBoolean(EXTRA_FILLER) == true

val MediaItem.isUpNext: Boolean get() = mediaMetadata.extras?.getBoolean(EXTRA_UP_NEXT) == true

fun MediaItem.toSong(): Song =
    Song(
        id = mediaId,
        title = mediaMetadata.title?.toString().orEmpty(),
        artist = mediaMetadata.artist?.toString().orEmpty(),
        thumbnailUrl = mediaMetadata.artworkUri?.toString(),
        durationSec = mediaMetadata.extras?.getLong(EXTRA_DURATION, -1L) ?: -1L,
    )
