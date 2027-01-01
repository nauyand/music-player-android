package com.nada.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.imageLoader
import coil.memory.MemoryCache
import coil.request.ImageRequest
import com.nada.music.data.coverVariants

@Composable
fun Artwork(
    url: String?,
    modifier: Modifier = Modifier,
    size: Dp? = 48.dp,
    corner: Dp = 8.dp,
) {
    val base = (if (size != null) modifier.size(size) else modifier)
        .clip(RoundedCornerShape(corner))
        .background(MaterialTheme.colorScheme.surfaceVariant)
    // Bukan SubcomposeAsyncImage: subkomposisi per baris membuat guliran daftar tersendat.
    val context = LocalContext.current
    var loaded by remember(url) { mutableStateOf(false) }
    Box(base, contentAlignment = Alignment.Center) {
        if (!loaded) Placeholder()
        AsyncImage(
            // Versi yang sudah ada di memori tampil dulu selama versi yang lebih tajam dimuat.
            model = remember(url) {
                val memory = context.imageLoader.memoryCache
                val ready = url?.let(::coverVariants)?.firstOrNull { memory?.get(MemoryCache.Key(it)) != null }
                ImageRequest.Builder(context).data(url).placeholderMemoryCacheKey(ready).build()
            },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onState = { loaded = it is AsyncImagePainter.State.Success },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun Placeholder() {
    Icon(
        Icons.Rounded.MusicNote,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
