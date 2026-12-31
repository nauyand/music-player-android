package com.nada.music.audio

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine

/**
 * Volume khusus Nautify, terpisah dari volume media HP.
 *
 * Yang terdengar = volume media HP × volume aplikasi. Jadi musik di Nautify bisa dikecilkan
 * tanpa ikut mengecilkan game, video, atau aplikasi lain, dan tombol volume HP tidak mengubahnya.
 */
object AppVolume {
    private const val KEY_LEVEL = "appVolume"

    private var prefs: SharedPreferences? = null

    private val _level = MutableStateFlow(1f)

    /** Posisi slider, 0 (senyap) sampai 1 (sama keras dengan volume media). */
    val level: StateFlow<Float> = _level.asStateFlow()

    private val _duck = MutableStateFlow(1f)

    /**
     * Pengecil sementara (0–1) selama Jarvis bicara atau mendengarkan. Disimpan terpisah dari
     * [level], supaya volume pilihan pengguna tidak ikut berubah.
     */
    var duck: Float
        get() = _duck.value
        set(value) {
            _duck.value = value.coerceIn(0f, 1f)
        }

    /** Penguatan akhir yang dipasang ke pemutar. */
    val gain: Flow<Float> = combine(_level, _duck) { level, duck -> gainFor(level) * duck }

    fun init(context: Context) {
        val p = context.getSharedPreferences("audio_settings", Context.MODE_PRIVATE)
        prefs = p
        _level.value = p.getFloat(KEY_LEVEL, 1f).coerceIn(0f, 1f)
    }

    fun set(value: Float) {
        _level.value = value.coerceIn(0f, 1f)
        prefs?.edit()?.putFloat(KEY_LEVEL, _level.value)?.apply()
    }

    /**
     * Telinga mendengar keras-pelan secara logaritmik. Dengan kurva kuadrat, slider di tengah
     * terdengar kira-kira setengah keras, bukan hampir sama dengan penuh.
     */
    fun gainFor(level: Float): Float = level.coerceIn(0f, 1f).let { it * it }
}
