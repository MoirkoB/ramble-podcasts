package app.ramblepodcast.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import app.ramblepodcast.artwork.ArtworkBitmaps
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// One in-memory hue cache for the library and its parent theme. Requests are
// limited in parallelism and survive page reversals, so decoding never runs
// in the frame-by-frame pager composition.
private class FeedArtworkCache(private val scope: kotlinx.coroutines.CoroutineScope) {
    val hues = mutableStateMapOf<String, Float?>()
    private val pending = mutableSetOf<String>()
    private val workers = Dispatchers.IO.limitedParallelism(2)

    fun request(store: Store, cover: String) {
        if (cover.isBlank() || hues.containsKey(cover) || !pending.add(cover)) return
        scope.launch {
            try {
                val data =
                    withContext(workers) {
                        val bitmap = ArtworkBitmaps.decode(store.artFile(cover), 160)
                        if (bitmap == null) null
                        else
                            try {
                                DecodedHue(ArtworkBitmaps.hue(bitmap))
                            } finally {
                                bitmap.recycle()
                            }
                    }
                // Cache genuine grayscale covers, but allow a failed download to
                // be retried on a later navigation (the disk cache throttles retries).
                if (data != null) hues[cover] = data.hue
            } finally {
                pending.remove(cover)
            }
        }
    }

    private data class DecodedHue(val hue: Float?)
}

private val LocalFeedArtworkCache = staticCompositionLocalOf<FeedArtworkCache?> { null }

private data class FeedPalette(val primary: Color, val base: Color, val tint: Color) {
    fun blend(other: FeedPalette, fraction: Float) =
        FeedPalette(
            lerp(primary, other.primary, fraction),
            lerp(base, other.base, fraction),
            lerp(tint, other.tint, fraction),
        )
}

private fun feedPalette(hue: Float?, dark: Boolean) =
    FeedPalette(
        primary =
            hue?.let { Color.hsv(it, if (dark) .27f else .68f, if (dark) .96f else .37f) }
                ?: if (dark) Color(0xFFFFB691) else Color(0xFF944422),
        base =
            hue?.let { Color.hsv(it, if (dark) .22f else .035f, if (dark) .104f else .976f) }
                ?: if (dark) Color(0xFF181321) else Color(0xFFFFFAF8),
        tint =
            hue?.let { Color.hsv(it, if (dark) .39f else .13f, if (dark) .29f else .94f) }
                ?: if (dark) Color(0xFF463348) else Color(0xFFF4DDD5),
    )

@Composable
internal fun PodcastTheme(store: Store, cover: String, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scope = rememberCoroutineScope()
    val cache = remember(store, scope) { FeedArtworkCache(scope) }
    LaunchedEffect(cache, cover) { cache.request(store, cover) }
    val target = feedPalette(cache.hues[cover], dark)
    val primary by animateColorAsState(target.primary, tween(210), label = "show accent")
    val base by animateColorAsState(target.base, tween(210), label = "show background")
    val tint by animateColorAsState(target.tint, tween(210), label = "show container")
    CompositionLocalProvider(LocalFeedArtworkCache provides cache) {
        MaterialTheme(
            colorScheme = feedScheme(FeedPalette(primary, base, tint), dark),
            content = content,
        )
    }
}

/**
 * Use the exact pager position, not the committed queue selection or a second timed animation. Both
 * adjacent palettes are requested before they enter view. The nearest-page index flipping at
 * halfway does not change the blended result.
 */
@Composable
internal fun PagerPodcastTheme(
    store: Store,
    covers: List<String>,
    currentPage: Int?,
    offset: Float,
    content: @Composable () -> Unit,
) {
    val cache = LocalFeedArtworkCache.current
    val dark = isSystemInDarkTheme()
    val parentScheme = MaterialTheme.colorScheme
    LaunchedEffect(cache, covers, currentPage) {
        if (cache != null && currentPage != null) {
            for (page in listOf(currentPage, currentPage + 1, currentPage - 1)) {
                covers.getOrNull(page)?.let { cache.request(store, it) }
            }
        }
    }
    val scheme =
        if (cache == null || currentPage == null || covers.isEmpty()) parentScheme
        else {
            val position = subscriptionPalettePosition(currentPage, offset, covers.size)
            val left = feedPalette(cache.hues[covers[position.left]], dark)
            val right = feedPalette(cache.hues[covers[position.right]], dark)
            feedScheme(left.blend(right, position.fraction), dark)
        }
    // Keep the same composition boundary when entering and leaving split layout.
    MaterialTheme(colorScheme = scheme, content = content)
}

private fun feedScheme(palette: FeedPalette, isDark: Boolean): ColorScheme {
    val (primary, base, tint) = palette
    val color =
        if (isDark)
            darkColorScheme(
                primary = primary,
                onPrimary = Color(0xFF20161C),
                secondaryContainer = tint,
                onSecondaryContainer = Color(0xFFF1F2F1),
                background = base,
                surface = base,
                surfaceVariant = tint,
            )
        else
            lightColorScheme(
                primary = primary,
                onPrimary = Color.White,
                secondaryContainer = tint,
                onSecondaryContainer = Color(0xFF271916),
                background = base,
                surface = base,
                surfaceVariant = tint,
            )
    val ink = color.onSurface
    return color.copy(
        onBackground = color.onBackground,
        onSurface = ink,
        onSurfaceVariant = color.onSurfaceVariant,
        surfaceContainerLowest = base,
        surfaceContainerLow = lerp(base, tint, .24f),
        surfaceContainer = lerp(base, tint, .43f),
        surfaceContainerHigh = lerp(base, tint, .60f),
        surfaceContainerHighest = lerp(base, tint, .78f),
        surfaceTint = primary,
        outlineVariant = lerp(base, ink, .18f),
        primaryContainer = tint,
        onPrimaryContainer = ink,
        secondary = primary,
        onSecondary = color.onPrimary,
    )
}

@Composable
internal fun EpisodeArtworkTheme(store: Store, ep: Feed.Episode, content: @Composable () -> Unit) {
    val showScheme = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    val candidates =
        remember(ep.artwork, ep.artworkUrls) {
            (listOf(ep.artwork) + ep.artworkUrls).filter { it.isNotBlank() }.distinct()
        }
    val hue by
        produceState<Float?>(null, candidates) {
            value = null
            if (candidates.isNotEmpty())
                value =
                    withContext(Dispatchers.IO) {
                        // Stop at the first drawable cover, as the artwork viewer does. A grayscale
                        // cover intentionally leaves the existing show palette in place.
                        artworkHue(store, candidates)
                    }
        }
    val targetPrimary =
        hue?.let { Color.hsv(it, if (dark) .39f else .78f, if (dark) .98f else .45f) }
            ?: showScheme.primary
    val targetBackground =
        hue?.let { Color.hsv(it, if (dark) .42f else .065f, if (dark) .13f else .985f) }
            ?: showScheme.background
    val primary by animateColorAsState(targetPrimary, tween(220), label = "episode accent")
    val background by
        animateColorAsState(targetBackground, tween(220), label = "episode background")
    val tint by
        animateColorAsState(
            hue?.let { Color.hsv(it, if (dark) .49f else .18f, if (dark) .32f else .94f) }
                ?: showScheme.secondaryContainer,
            tween(220),
            label = "episode control tint",
        )
    val sheet by
        animateColorAsState(
            if (hue == null) showScheme.surfaceContainer
            else lerp(targetBackground, targetPrimary, if (dark) .10f else .075f),
            tween(220),
            label = "episode details background",
        )
    val scheme =
        if (hue == null) showScheme
        else
            showScheme.copy(
                primary = primary,
                background = background,
                surface = background,
                secondaryContainer = tint,
                surfaceVariant = tint,
                surfaceContainer = sheet,
                surfaceTint = primary,
            )
    MaterialTheme(
        colorScheme = scheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
        content = content,
    )
}

private fun artworkHue(store: Store, candidates: List<String>): Float? {
    for (url in candidates) {
        val bitmap = ArtworkBitmaps.decode(store.artFile(url), 160) ?: continue
        try {
            return ArtworkBitmaps.hue(bitmap)
        } finally {
            bitmap.recycle()
        }
    }
    return null
}
