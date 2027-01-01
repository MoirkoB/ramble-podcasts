package app.ramblepodcast.ui.common

import app.ramblepodcast.R
import app.ramblepodcast.artwork.ArtworkBitmaps
import app.ramblepodcast.data.Store

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ArtworkViewer(
    store: Store,
    url: String,
    alternates: List<String>,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF080B0A)) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                ArtworkZoom(
                    store,
                    url,
                    alternates,
                    Modifier.fillMaxSize().padding(top = 48.dp, bottom = 12.dp),
                )
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.TopEnd),
                    colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
                ) {
                    Text("Close")
                }
            }
        }
    }
}

@Composable
private fun ArtworkZoom(store: Store, url: String, alternates: List<String>, modifier: Modifier) {
    val cached = loadArtwork(store, url, alternates, 720)
    val candidates =
        remember(url, alternates) {
            (listOf(url) + alternates).filter { it.isNotBlank() }.distinct()
        }
    val sharper by
        produceState<ImageBitmap?>(null, candidates) {
            value = null
            value =
                withContext(Dispatchers.IO) {
                    candidates.firstNotNullOfOrNull {
                        store.openArtworkPreview(it)?.asImageBitmap()
                    }
                }
        }
    val bitmap = sharper ?: cached
    val gestureBitmap = rememberUpdatedState(bitmap)
    var zoom by remember(candidates) { mutableFloatStateOf(1f) }
    var pan by remember(candidates) { mutableStateOf(Offset.Zero) }
    Box(
        modifier.clipToBounds().pointerInput(candidates) {
            detectTransformGestures { centroid, movement, scale, _ ->
                val next = (zoom * scale).coerceIn(1f, 6f)
                val center = Offset(size.width / 2f, size.height / 2f)
                val ratio = next / zoom
                val proposed = centroid - center + (pan - (centroid - center)) * ratio + movement
                val w = gestureBitmap.value?.width?.toFloat() ?: 1f
                val h = gestureBitmap.value?.height?.toFloat() ?: 1f
                val fit = minOf(size.width / w, size.height / h)
                val maxX = ((w * fit * next - size.width) / 2f).coerceAtLeast(0f)
                val maxY = ((h * fit * next - size.height) / 2f).coerceAtLeast(0f)
                pan = Offset(proposed.x.coerceIn(-maxX, maxX), proposed.y.coerceIn(-maxY, maxY))
                zoom = next
            }
        }
    ) {
        val image =
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom
                scaleY = zoom
                translationX = pan.x
                translationY = pan.y
            }
        if (bitmap != null) Image(bitmap, "Artwork", image, contentScale = ContentScale.Fit)
        else
            Image(
                painterResource(R.drawable.ic_show),
                "Artwork",
                image,
                contentScale = ContentScale.Fit,
            )
    }
}

@Composable
private fun loadArtwork(
    store: Store,
    url: String,
    alternates: List<String>,
    requestedEdge: Int,
): ImageBitmap? {
    val candidates =
        remember(url, alternates) {
            (listOf(url) + alternates).filter { it.isNotBlank() }.distinct()
        }
    val bitmap by
        produceState<ImageBitmap?>(null, candidates, requestedEdge) {
            value = null
            if (candidates.isNotEmpty()) {
                value =
                    withContext(Dispatchers.IO) {
                        candidates.firstNotNullOfOrNull { candidate ->
                            ArtworkBitmaps.decode(store.artFile(candidate), requestedEdge)
                                ?.asImageBitmap()
                        }
                    }
            }
        }
    return bitmap
}

@Composable
internal fun Art(
    store: Store,
    url: String,
    modifier: Modifier,
    alternates: List<String> = emptyList(),
    large: Boolean = false,
    fit: Boolean = false,
) {
    // List rows are up to 60dp. Decode near their actual pixel size; the full player keeps
    // the cached image and the zoom viewer can still fetch a higher-resolution original.
    val requestedEdge = if (large) 720 else with(LocalDensity.current) { 60.dp.roundToPx() }
    val bitmap = loadArtwork(store, url, alternates, requestedEdge)
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        val artworkAlpha by
            animateFloatAsState(if (bitmap == null) 0f else 1f, tween(180), label = "artwork fade")
        if (artworkAlpha < 1f) {
            Image(
                painterResource(R.drawable.ic_show),
                null,
                Modifier.fillMaxSize(),
                contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
            )
        }
        if (bitmap != null) {
            Image(
                bitmap,
                null,
                Modifier.fillMaxSize().alpha(artworkAlpha),
                contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
            )
        }
    }
}
