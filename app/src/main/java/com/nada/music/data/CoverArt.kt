package com.nada.music.data

import coil.intercept.Interceptor
import coil.request.ImageResult
import coil.request.SuccessResult
import coil.size.Dimension

/** Ukuran sampul yang diminta ke server, dari yang terkecil. Sedikit saja, supaya unduhannya bisa dipakai ulang. */
private val COVER_SIZES = listOf(226, 544, 1080)

private val GOOGLE_SIZE = Regex("=(?:w\\d+-h\\d+|s\\d+)")
private val VIDEO_THUMBNAIL = Regex("^https?://i\\d*\\.ytimg\\.com/vi(?:_webp)?/([\\w-]{11})/")

/**
 * Alamat sampul yang cukup tajam untuk ditampilkan selebar [px] piksel.
 *
 * Hasil pencarian YouTube Music hanya memberi alamat gambar 120 piksel. Ukurannya tertulis di alamat
 * itu, jadi bisa diganti. Alamat lain (foto album di HP, misalnya) dikembalikan apa adanya.
 */
fun coverUrl(url: String, px: Int): String {
    // Gambar yang sedikit lebih kecil dari tempatnya masih terlihat tajam.
    val size = COVER_SIZES.firstOrNull { it * 1.15f >= px } ?: COVER_SIZES.last()
    if ("googleusercontent.com/" in url || "ggpht.com/" in url) {
        return GOOGLE_SIZE.replace(url) { if (it.value.startsWith("=w")) "=w$size-h$size" else "=s$size" }
    }
    val video = VIDEO_THUMBNAIL.find(url)?.groupValues?.get(1)
    return if (video != null && size == COVER_SIZES.last()) "https://i.ytimg.com/vi/$video/maxresdefault.jpg" else url
}

/** Semua alamat yang mungkin sudah dimuat untuk sampul ini, dari yang paling tajam. */
fun coverVariants(url: String): List<String> =
    (COVER_SIZES.reversed().map { coverUrl(url, it) } + url).distinct()

/**
 * Meminta sampul sesuai ukuran tampilnya. Kalau versi itu tidak ada (tidak semua video punya gambar besar)
 * atau sedang tanpa internet, dipakai alamat aslinya.
 */
class SharpCovers : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val url = chain.request.data as? String ?: return chain.proceed(chain.request)
        val px = listOf(chain.size.width, chain.size.height)
            .maxOf { (it as? Dimension.Pixels)?.px ?: COVER_SIZES.last() }
        val sharp = coverUrl(url, px)
        if (sharp != url) {
            val result = chain.proceed(chain.request.newBuilder().data(sharp).build())
            if (result is SuccessResult) return result
        }
        return chain.proceed(chain.request)
    }
}
