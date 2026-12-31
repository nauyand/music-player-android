package com.nada.music.playback

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Keterangan untuk pengguna tentang masalah pemutaran, supaya lagu tidak dilewati diam-diam. */
object PlaybackStatus {
    private val _waitingForNetwork = MutableStateFlow(false)

    /** true selama lagu berhenti karena internet putus. Lagu lanjut sendiri setelah tersambung. */
    val waitingForNetwork: StateFlow<Boolean> = _waitingForNetwork.asStateFlow()

    private val _skipped = MutableStateFlow<String?>(null)

    /** Lagu terakhir yang dilewati beserta alasannya, atau null. */
    val skipped: StateFlow<String?> = _skipped.asStateFlow()

    fun setWaitingForNetwork(waiting: Boolean) {
        _waitingForNetwork.value = waiting
    }

    fun setSkipped(message: String?) {
        _skipped.value = message
    }
}
