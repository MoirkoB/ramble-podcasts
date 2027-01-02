package app.ramblepodcast.ui.library

import kotlin.math.max
import kotlin.math.min

/** All coordinates in physical window pixels, localized to the padded library row. */
internal data class LibraryBookSplit(val startWidth: Float, val dividerWidth: Float)

internal object BookLibraryLayout {
    // Tall or near-square unfolded windows use the left-pane player; compact
    // and short landscape windows retain the existing full-width bottom dock.
    fun useSidebarDock(widthDp: Float, heightDp: Float): Boolean =
        widthDp >= 600f && heightDp >= 500f && heightDp >= widthDp * .90f

    // Keep room for a scrollable subscription list even at an unusual aspect ratio.
    fun cardSize(sidebarDp: Float, availableHeightDp: Float): Float =
        min((sidebarDp - 16f).coerceAtLeast(0f), (availableHeightDp * .55f).coerceAtLeast(0f))

    fun target(
        hingeLeft: Float,
        hingeTop: Float,
        hingeRight: Float,
        hingeBottom: Float,
        rowLeft: Float,
        rowTop: Float,
        rowWidth: Float,
        rowHeight: Float,
        density: Float,
        rtl: Boolean = false,
    ): LibraryBookSplit? {
        if (
            rowWidth <= 0f ||
                rowHeight <= 0f ||
                density <= 0f ||
                !listOf(
                        hingeLeft,
                        hingeTop,
                        hingeRight,
                        hingeBottom,
                        rowLeft,
                        rowTop,
                        rowWidth,
                        rowHeight,
                        density,
                    )
                    .all { it.isFinite() }
        )
            return null
        // A book fold must cross the actual content row, not merely the activity.
        val sharedHeight = min(hingeBottom, rowTop + rowHeight) - max(hingeTop, rowTop)
        if (sharedHeight < rowHeight * .95f || hingeRight < hingeLeft) return null
        val divider = max(density, hingeRight - hingeLeft)
        val physicalStart = if (rtl) rowLeft + rowWidth - hingeRight else hingeLeft - rowLeft
        val physicalEnd = rowWidth - physicalStart - divider
        // Don't squash either pane when multi-window or an unusually off-centre fold
        // leaves too little room for the original components. Flat layout is the fallback.
        if (physicalStart < 200f * density || physicalEnd < 260f * density) return null
        return LibraryBookSplit(physicalStart, divider)
    }

    fun blend(
        flatWidth: Float,
        flatDivider: Float,
        book: LibraryBookSplit?,
        progress: Float,
    ): LibraryBookSplit {
        if (book == null || !progress.isFinite()) return LibraryBookSplit(flatWidth, flatDivider)
        val t = progress.coerceIn(0f, 1f)
        return LibraryBookSplit(
            flatWidth + (book.startWidth - flatWidth) * t,
            flatDivider + (book.dividerWidth - flatDivider) * t,
        )
    }
}
