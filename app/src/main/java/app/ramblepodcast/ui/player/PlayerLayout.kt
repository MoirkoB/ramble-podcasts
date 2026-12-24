package app.ramblepodcast.ui.player

import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.ui.common.Art
import app.ramblepodcast.ui.library.EpisodeMeta

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun FullEpisodePlayer(
    store: Store,
    modifier: Modifier,
    swipe: Modifier,
    scrollSwipe: Modifier,
    ep: Feed.Episode,
    status: Int,
    duration: Long,
    warning: String,
    chapterTitle: String,
    artClick: Modifier,
    forceStacked: Boolean = false,
    controls: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier) {
        val sideBySide = !forceStacked && maxWidth > maxHeight && maxWidth >= 480.dp
        val compact = maxHeight < 355.dp
        val details: @Composable () -> Unit = {
            Column(
                Modifier.fillMaxWidth().widthIn(max = 530.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (chapterTitle.isNotBlank()) {
                    Surface(
                        modifier =
                            Modifier.widthIn(max = 320.dp).clearAndSetSemantics {
                                contentDescription = "Current chapter: $chapterTitle"
                            },
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Text(
                            chapterTitle,
                            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(if (compact) 7.dp else 12.dp))
                }
                Text(
                    ep.title,
                    style =
                        if (compact) MaterialTheme.typography.titleMedium
                        else MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!compact && status != Store.NONE) {
                    Spacer(Modifier.height(5.dp))
                    EpisodeMeta(
                        store,
                        ep,
                        status,
                        played = false,
                        progress = 0,
                        length = duration,
                        showStatus = false,
                    )
                }
                controls()
                if (warning.isNotBlank())
                    Text(
                        warning,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
            }
        }
        if (sideBySide) {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                PlayerCover(store, ep, Modifier.weight(1f).fillMaxHeight().then(swipe), artClick)
                Box(
                    Modifier.weight(1.12f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center,
                ) {
                    details()
                }
            }
        } else if (compact) {
            Column(
                Modifier.fillMaxSize()
                    .then(scrollSwipe)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PlayerCover(store, ep, Modifier.fillMaxWidth().height(104.dp), artClick)
                Spacer(Modifier.height(6.dp))
                details()
            }
        } else {
            Column(
                Modifier.fillMaxSize().then(swipe).padding(horizontal = 18.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PlayerCover(store, ep, Modifier.fillMaxWidth().weight(1f), artClick)
                Spacer(Modifier.height(14.dp))
                details()
            }
        }
    }
}

@Composable
private fun PlayerCover(store: Store, ep: Feed.Episode, modifier: Modifier, artClick: Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val size = minOf(maxWidth, maxHeight, 480.dp)
        if (size > 0.dp)
            Art(store, ep.artwork, Modifier.size(size).then(artClick), ep.artworkUrls, large = true)
    }
}

@Composable
internal fun CompactEpisodeHeader(
    store: Store,
    ep: Feed.Episode,
    playingNow: Boolean,
    progress: Float?,
    onToggle: () -> Unit,
    onCollapse: () -> Unit,
    onCollapsePlayer: () -> Unit,
) {
    Surface(Modifier.fillMaxWidth().height(62.dp), color = MaterialTheme.colorScheme.background) {
        Row(
            Modifier.fillMaxSize().padding(start = 6.dp, end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CollapsePlayerButton(onCollapsePlayer)
            Row(
                Modifier.weight(1f)
                    .clickable(onClickLabel = "Collapse details", onClick = onCollapse),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Art(store, ep.artwork, Modifier.size(42.dp), ep.artworkUrls)
                Text(
                    ep.title,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PlayerRingButton(playingNow, progress, onToggle)
        }
    }
}
