package com.nada.music.data

import android.content.Context
import android.os.Looper
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.request.SuccessResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CoverArtTest {

    private val album = "https://lh3.googleusercontent.com/AbC_d-1=w120-h120-l90-rj"
    private val video = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hq720.jpg?sqp=abc&rs=def"

    @Test
    fun asksForASizeThatFitsTheScreen() {
        val base = "https://lh3.googleusercontent.com/AbC_d-1"
        assertEquals("$base=w226-h226-l90-rj", coverUrl(album, 24))
        assertEquals("$base=w226-h226-l90-rj", coverUrl(album, 156))
        assertEquals("$base=w544-h544-l90-rj", coverUrl(album, 420))
        assertEquals("$base=w1080-h1080-l90-rj", coverUrl(album, 1040))
        assertEquals("$base=w1080-h1080-l90-rj", coverUrl(album, 2000))
        assertEquals("https://yt3.ggpht.com/x=s544-c-k", coverUrl("https://yt3.ggpht.com/x=s88-c-k", 500))
        assertEquals("https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg", coverUrl(video, 1040))
        assertEquals(video, coverUrl(video, 156))
    }

    @Test
    fun leavesOtherAddressesAlone() {
        for (url in listOf("content://media/external/audio/albumart/7", "https://contoh.id/a=w120-h120.jpg", "")) {
            assertEquals(url, coverUrl(url, 1040))
            assertEquals(listOf(url), coverVariants(url))
        }
    }

    @Test
    fun fallsBackToTheOriginalWhenTheBigOneIsMissing() {
        val asked = mutableListOf<String>()
        val loader = loader(asked) { "maxres" !in it }
        val context = ApplicationProvider.getApplicationContext<Context>()
        val request = ImageRequest.Builder(context).data(video).size(1040).build()
        assertTrue(loader.load(request) is SuccessResult)
        assertEquals(listOf(coverUrl(video, 1040), video), asked)
    }

    @Test
    fun loadsTheBigOneEvenWhenTheSmallOneIsInMemory() {
        val asked = mutableListOf<String>()
        val loader = loader(asked) { true }
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (px in listOf(156, 1040)) {
            assertTrue(loader.load(ImageRequest.Builder(context).data(album).size(px).build()) is SuccessResult)
        }
        assertEquals(listOf(coverUrl(album, 156), coverUrl(album, 1040)), asked)
    }

    /** Coil kembali ke utas utama di tengah jalan, jadi utas itu harus tetap berputar selama menunggu. */
    private fun ImageLoader.load(request: ImageRequest): ImageResult {
        val result = CoroutineScope(Dispatchers.IO).async { execute(request) }
        val deadline = System.nanoTime() + 20_000_000_000L
        while (!result.isCompleted && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        assertTrue("gambarnya tidak selesai dimuat", result.isCompleted)
        return runBlocking { result.await() }
    }

    private fun loader(asked: MutableList<String>, exists: (String) -> Boolean): ImageLoader {
        val png = Base64.decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==",
            Base64.DEFAULT,
        )
        val http = OkHttpClient.Builder().addInterceptor {
            val url = it.request().url.toString()
            asked += url
            Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1)
                .code(if (exists(url)) 200 else 404).message("")
                .body(png.toResponseBody("image/png".toMediaType())).build()
        }.build()
        return ImageLoader.Builder(ApplicationProvider.getApplicationContext<Context>())
            .okHttpClient(http).diskCache(null).components { add(SharpCovers()) }.build()
    }
}
