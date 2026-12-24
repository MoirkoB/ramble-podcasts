package app.ramblepodcast.ui.common

import app.ramblepodcast.artwork.ArtworkBitmaps
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PodcastTheme(store: Store, cover: String, content: @Composable () -> Unit) {
    val isDark = isSystemInDarkTheme()
    val hue by
        produceState<Float?>(null, cover) {
            value = null
            if (cover.isNotEmpty())
                value = withContext(Dispatchers.IO) { artworkHue(store, listOf(cover)) }
        }
    val primary by
        animateColorAsState(
            hue?.let { Color.hsv(it, if (isDark) .27f else .68f, if (isDark) .96f else .37f) }
                ?: if (isDark) Color(0xFFFFB691) else Color(0xFF944422),
            tween(210),
            label = "show accent",
        )
    val base by
        animateColorAsState(
            hue?.let { Color.hsv(it, if (isDark) .22f else .035f, if (isDark) .104f else .976f) }
                ?: if (isDark) Color(0xFF181321) else Color(0xFFFFFAF8),
            tween(210),
            label = "show background",
        )
    val tint by
        animateColorAsState(
            hue?.let { Color.hsv(it, if (isDark) .39f else .13f, if (isDark) .29f else .94f) }
                ?: if (isDark) Color(0xFF463348) else Color(0xFFF4DDD5),
            tween(210),
            label = "show container",
        )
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

    MaterialTheme(colorScheme = color, content = content)
}

@Composable
internal fun EpisodeArtworkTheme(
    store: Store,
    ep: Feed.Episode,
    enabled: Boolean,
    content: @Composable () -> Unit,
) {
    val showScheme = MaterialTheme.colorScheme
    val dark = isSystemInDarkTheme()
    val candidates =
        remember(ep.artwork, ep.artworkUrls, enabled) {
            if (enabled) (listOf(ep.artwork) + ep.artworkUrls).filter { it.isNotBlank() }.distinct()
            else emptyList()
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
        if (!enabled || hue == null) showScheme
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
