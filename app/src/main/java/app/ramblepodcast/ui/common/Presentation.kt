package app.ramblepodcast.ui.common

import kotlin.math.floor
import kotlin.math.roundToLong

/** Presentation rules shared by list and dock; unknown times stay unknown. */
internal fun remainingLabel(duration: Long, position: Long, book: Boolean = false): String {
    if (duration <= 0L) return ""
    val remaining = duration - position.coerceIn(0L, duration)
    val minutes = (remaining / 60000.0).roundToLong().coerceAtLeast(0)
    val time =
        when {
            remaining < 60_000 -> "${(remaining + 999) / 1000}s"
            minutes >= 60 -> "${minutes / 60}h ${minutes % 60}m"
            else -> "${minutes}m"
        }
    return when {
        book -> "$time left in book"
        position > 0L -> "$time left"
        else -> time
    }
}

/** Restore or synchronise by feed identity, never by a stale page index. */
internal fun subscriptionPage(keys: List<String?>, selected: String?): Int =
    keys.indexOf(selected).coerceAtLeast(0)

internal fun roomyLayout(width: Float, height: Float, fontScale: Float): Boolean =
    width >= 600f * fontScale.coerceAtLeast(1f) && height >= 260f

/** Continuous physical page position. Nearest-page changes at ±0.5 are seamless. */
internal data class SubscriptionPalettePosition(val left: Int, val right: Int, val fraction: Float)

internal fun subscriptionPalettePosition(
    page: Int,
    offset: Float,
    count: Int,
): SubscriptionPalettePosition {
    if (count <= 1) return SubscriptionPalettePosition(0, 0, 0f)
    val position = (page + offset).coerceIn(0f, (count - 1).toFloat())
    val left = floor(position).toInt()
    val right = (left + 1).coerceAtMost(count - 1)
    return SubscriptionPalettePosition(left, right, if (left == right) 0f else position - left)
}
