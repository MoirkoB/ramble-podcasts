package app.ramblepodcast.ui.player

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowLayoutInfo

/** Physical window pixels, not a guessed half of the device height. */
internal data class TabletopFold(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    companion object {
        fun from(info: WindowLayoutInfo): TabletopFold? =
            info.displayFeatures
                .filterIsInstance<FoldingFeature>()
                .firstOrNull {
                    it.state == FoldingFeature.State.HALF_OPENED &&
                        it.orientation == FoldingFeature.Orientation.HORIZONTAL
                }
                ?.bounds
                ?.let { TabletopFold(it.left, it.top, it.right, it.bottom) }
    }
}

internal val LocalTabletopFold = staticCompositionLocalOf<TabletopFold?> { null }

/**
 * Player-local crease bounds; progress is animated without replacing the mounted art or controls.
 */
internal data class PlayerFlexSplit(val topPx: Float, val bottomPx: Float, val progress: Float)

/** Book posture is the vertical, half-open fold; it does not affect the player. */
internal data class BookFold(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    companion object {
        fun from(info: WindowLayoutInfo): BookFold? =
            info.displayFeatures
                .filterIsInstance<FoldingFeature>()
                .firstOrNull {
                    it.state == FoldingFeature.State.HALF_OPENED &&
                        it.orientation == FoldingFeature.Orientation.VERTICAL
                }
                ?.bounds
                ?.let { BookFold(it.left, it.top, it.right, it.bottom) }
    }
}

internal val LocalBookFold = staticCompositionLocalOf<BookFold?> { null }
