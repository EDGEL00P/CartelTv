package com.carteltv.tv.ui.components
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.size.Scale

/**
 * Warms Coil's cache with art a row is about to show, decoded at the tile's own pixel size and fill scale so the
 * later [CardArtwork] request is served from memory.
 */
@Composable
fun PrefetchArt(urls: List<String>, width: Dp, height: Dp) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val w = with(density) { width.roundToPx() }
    val h = with(density) { height.roundToPx() }
    LaunchedEffect(urls, w, h) {
        val loader = SingletonImageLoader.get(context)
        urls.forEach { loader.enqueue(ImageRequest.Builder(context).data(it).size(w, h).scale(Scale.FILL).build()) }
    }
}
