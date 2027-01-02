package com.nada.music.playback

import android.app.PendingIntent
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.nada.music.audio.AppVolume
import com.nada.music.audio.AudioSettingsStore
import com.nada.music.audio.BeatAudioSink
import com.nada.music.audio.EffectsAudioProcessor
import android.content.Context
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.nada.music.MainActivity
import com.nada.music.NadaApp
import com.nada.music.R
import com.nada.music.data.youtube.YouTubeMusic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import com.nada.music.data.Song

/**
 * Service pemutar musik. Berjalan di background, menampilkan notifikasi media,
 * dan bisa dikontrol dari lockscreen, headset Bluetooth, atau Android Auto.
 */
@UnstableApi
class PlaybackService : MediaSessionService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var mediaSession: MediaSession? = null
    private lateinit var player: ExoPlayer

    private lateinit var queue: QueueEngine
    private lateinit var sleepTimer: SleepTimerEngine
    private val effects = EffectsAudioProcessor()

    override fun onCreate() {
        super.onCreate()
        val app = application as NadaApp

        val httpFactory = OkHttpDataSource.Factory(app.okHttpClient)
        val cacheFactory = CacheDataSource.Factory()
            .setCache(PlayerCache.get(this))
            .setUpstreamDataSourceFactory(httpFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        // DefaultDataSource: content:// & file:// (musik lokal) dibaca langsung,
        // http(s) (YouTube) lewat cache + OkHttp.
        val routingFactory = DefaultDataSource.Factory(this, cacheFactory)
        val dataSourceFactory = ResolvingDataSource.Factory(routingFactory, StreamResolver())

        // Sisipkan prosesor efek (vokal, EQ, reverb) ke pipeline audio ExoPlayer.
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink =
                BeatAudioSink(
                    DefaultAudioSink.Builder(context)
                        .setAudioProcessorChain(DefaultAudioSink.DefaultAudioProcessorChain(effects))
                        .build(),
                )
        }

        val errorPolicy = StreamErrorPolicy(
            isOnline = ::isOnline,
            forgetUrl = YouTubeMusic::invalidate,
            forgetCache = { PlayerCache.remove(this, it) },
            onWaitingForNetwork = PlaybackStatus::setWaitingForNetwork,
        )
        player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(dataSourceFactory).setLoadErrorHandlingPolicy(errorPolicy),
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        queue = QueueEngine(player, scope, RepositoryLibrary(), errorPolicy)
        queue.start()
        sleepTimer = SleepTimerEngine(player, scope, phoneMovements(this))
        sleepTimer.start()

        // Volume aplikasi: terpisah dari volume media HP.
        scope.launch { AppVolume.gain.collect { player.volume = it } }

        // Terapkan pengaturan audio setiap kali diubah dari layar Efek Audio.
        scope.launch {
            AudioSettingsStore.settings.collect { settings ->
                effects.apply(settings)
                player.playbackParameters = PlaybackParameters(settings.speed, settings.pitchFactor)
            }
        }

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        mediaSession = MediaSession.Builder(this, player)
            .setCallback(SessionCallback())
            .setSessionActivity(openApp)
            .setBitmapLoader(CacheBitmapLoader(SharpBitmapLoader(DataSourceBitmapLoader(this))))
            .build()

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply {
                setSmallIcon(R.drawable.ic_notification)
            },
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        sleepTimer.release()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private inner class SessionCallback : MediaSession.Callback {
        /**
         * MediaController tidak mengirim URI ke session, jadi URI dibangun ulang
         * dari mediaId di sini.
         */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(
                mediaItems.map { item ->
                    item.buildUpon()
                        .setUri(SongUri.of(item.mediaId))
                        .build()
                }.toMutableList(),
            )

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            queue.onQueueReplaced()
            return super.onSetMediaItems(mediaSession, controller, mediaItems, startIndex, startPositionMs)
        }
    }

    /** Data untuk radio otomatis dan acak pintar, dari repository aplikasi. */
    private inner class RepositoryLibrary : QueueEngine.Library {
        private val repo get() = (application as NadaApp).repository

        override suspend fun related(songId: String): List<Song> = repo.related(songId)

        override suspend fun personal(): List<Song> =
            repo.history.first() + repo.mostPlayed.first() + repo.likedSongs.first()

        override suspend fun popular(count: Int): List<Song> = coroutineScope {
            repo.topSongsIndonesia().shuffled().take(count)
                .map { track ->
                    async {
                        // Satu lagu yang gagal dicari tidak boleh membatalkan yang lain.
                        try {
                            repo.findOnYouTube(track)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            null
                        }
                    }
                }
                .awaitAll()
                .filterNotNull()
        }

        override suspend fun recordPlay(song: Song) = repo.recordPlay(song)
    }

    /** true kalau HP punya jaringan yang benar-benar tersambung ke internet. */
    private fun isOnline(): Boolean {
        val manager = getSystemService(ConnectivityManager::class.java) ?: return true
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork ?: return false) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
