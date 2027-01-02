@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.player

import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ColumnScope.EpisodeDetails(
    detailsPager: PagerState,
    notesScroll: List<LazyListState>,
    detailsState: AnchoredDraggableState<DetailsAnchor>,
    chaptersPresent: Boolean,
    enabled: Boolean,
    sliding: Boolean,
    selectTab: (Int) -> Unit,
    onPullFinished: (Boolean) -> Unit,
    description: @Composable () -> Unit,
    chapters: LazyListScope.() -> Unit,
) {
    val notesDensity = LocalDensity.current.density
    SecondaryTabRow(
        selectedTabIndex = detailsPager.currentPage,
        containerColor = Color.Transparent,
    ) {
        Tab(
            selected = detailsPager.currentPage == 0,
            onClick = { selectTab(0) },
            text = { Text("Description") },
        )
        Tab(
            selected = detailsPager.currentPage == 1,
            onClick = { selectTab(1) },
            text = { Text("Chapters") },
        )
    }
    HorizontalPager(
        state = detailsPager,
        userScrollEnabled = enabled,
        modifier =
            Modifier.fillMaxWidth()
                .weight(1f)
                .then(if (enabled) Modifier else Modifier.clearAndSetSemantics {}),
    ) { page ->
        val scroll = notesScroll[page]
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Leave enough scroll room to align even the final chapter at the top. The final row
            // and
            // existing chapter actions occupy at least 160dp; do not extend an empty/error page.
            val bottomSpace =
                if (page == 1 && chaptersPresent) (maxHeight - 160.dp).coerceAtLeast(24.dp)
                else 24.dp
            LazyColumn(
                state = scroll,
                modifier =
                    Modifier.fillMaxSize()
                        .then(
                            if (sliding)
                                Modifier.pullDownFromNotesTop(detailsState, scroll, notesDensity) {
                                    close ->
                                    onPullFinished(close)
                                }
                            else Modifier
                        ),
                contentPadding =
                    PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = bottomSpace),
            ) {
                if (page == 0) item { description() } else chapters()
            }
        }
    }
}

@Composable
internal fun EpisodeDescription(description: AnnotatedString) {
    Text(
        if (description.isBlank()) AnnotatedString("No show notes.") else description,
        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp),
    )
}

internal enum class DetailsAnchor {
    PEEK,
    OPEN,
}

private fun Modifier.pullDownFromNotesTop(
    panel: AnchoredDraggableState<DetailsAnchor>,
    scroll: androidx.compose.foundation.lazy.LazyListState,
    density: Float,
    onFinish: (Boolean) -> Unit,
): Modifier =
    pointerInput(panel, scroll, density) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // Snapshot at touch-down. Hitting the top during an existing scroll never transfers it.
            val open =
                panel.currentValue == DetailsAnchor.OPEN && panel.targetValue == DetailsAnchor.OPEN
            if (
                !NotesPullRule.canStart(
                    scroll.firstVisibleItemIndex,
                    scroll.firstVisibleItemScrollOffset,
                    open,
                )
            ) {
                return@awaitEachGesture
            }
            val slop = viewConfiguration.touchSlop
            var total = Offset.Zero
            var claimed = false
            var released = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (event.changes.count { it.pressed } > 1) break
                    if (!change.pressed) {
                        if (claimed) {
                            change.consume()
                            released = true
                        }
                        break
                    }
                    val movement = change.positionChangeIgnoreConsumed()
                    total += movement
                    if (!claimed) {
                        when (NotesPullRule.classify(total.x, total.y, slop)) {
                            NotesPullRule.WAIT -> continue
                            NotesPullRule.SCROLL -> break
                            else -> {
                                claimed = true
                                panel.dispatchRawDelta((total.y - slop).coerceAtLeast(0f))
                            }
                        }
                    } else {
                        panel.dispatchRawDelta(movement.y)
                    }
                    change.consume()
                }
            } finally {
                if (claimed) onFinish(released && NotesPullRule.shouldClose(total.y, density))
            }
        }
    }
