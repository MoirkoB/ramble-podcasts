@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.player

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.ui.common.EpisodeArtworkTheme
import kotlinx.coroutines.launch

@Composable
internal fun PlayerOverlay(
    store: Store,
    player: PhonePlayback,
    expanded: Feed.Episode,
    expansion: PlayerExpansionState,
    detailTravel: Float,
    docked: Boolean,
    miniProgress: Float?,
    miniSubtitle: String,
    miniRemaining: String,
    commentPickerVisible: Boolean,
    snack: SnackbarHostState,
    scope: kotlinx.coroutines.CoroutineScope,
    onOpenChange: (String?) -> Unit,
    onClose: () -> Unit,
    content: @Composable (Modifier, Modifier, Modifier) -> Unit,
) {
    val density = LocalDensity.current
    val onOpenChanged by rememberUpdatedState(onOpenChange)
    val miniPreview by remember(expansion) { derivedStateOf { expansion.fraction < .23f } }
    val closeTravel = rememberUpdatedState(detailTravel)
    val closeDensity = rememberUpdatedState(density.density)
    val scrollPull =
        remember(expanded.id, expansion) {
            EpisodePullDown(expansion, { closeTravel.value }, { closeDensity.value }) {
                open,
                velocity ->
                onOpenChanged(if (open) expansion.episodeId else null)
                scope.launch { expansion.settle(open, velocity) }
            }
        }
    val closeDrag = rememberDraggableState { delta -> expansion.drag(delta, detailTravel) }
    val playerSwipe =
        Modifier.draggable(
            state = closeDrag,
            orientation = Orientation.Vertical,
            onDragStarted = { expansion.begin(expanded.id) },
            onDragStopped = { velocity ->
                val open =
                    !PlayerDragRule.shouldCollapse(
                        expansion.fraction,
                        velocity,
                        detailTravel,
                        density.density,
                    )
                onOpenChanged(if (open) expansion.episodeId else null)
                expansion.settle(open, -velocity / detailTravel)
            },
        )
    Box(Modifier.fillMaxSize()) {
        Surface(
            modifier =
                Modifier.fillMaxSize()
                    .graphicsLayer { translationY = (1f - expansion.fraction) * detailTravel }
                    .semantics {
                        paneTitle = "Episode player"
                        if (!commentPickerVisible)
                            customActions =
                                listOf(
                                    CustomAccessibilityAction("Close episode") {
                                        onClose()
                                        true
                                    }
                                )
                    },
            color = MaterialTheme.colorScheme.background,
        ) {
            Box(Modifier.fillMaxSize()) {
                key(expanded.id) {
                    EpisodeArtworkTheme(store, expanded) {
                        Scaffold(
                            modifier =
                                Modifier.fillMaxSize().graphicsLayer {
                                    if (docked) alpha = playerDetailAlpha(expansion.fraction)
                                },
                            snackbarHost = { SnackbarHost(snack) },
                            contentWindowInsets = WindowInsets.safeDrawing,
                            containerColor = MaterialTheme.colorScheme.background,
                        ) { padding ->
                            content(
                                Modifier.fillMaxSize().padding(padding),
                                playerSwipe,
                                Modifier.nestedScroll(scrollPull),
                            )
                        }
                    }
                }
                if (docked && miniPreview)
                    MiniPlayerBar(
                        store,
                        player.playing(),
                        expanded,
                        miniProgress,
                        Modifier.fillMaxWidth()
                            .graphicsLayer { alpha = 1f - playerDetailAlpha(expansion.fraction) }
                            .clearAndSetSemantics {},
                        onOpen = null,
                        onToggle = null,
                        subtitle = miniSubtitle,
                        remaining = miniRemaining,
                    )
            }
        }
    }
}

private fun playerDetailAlpha(fraction: Float): Float =
    ((fraction - .025f) / .205f).coerceIn(0f, 1f)
