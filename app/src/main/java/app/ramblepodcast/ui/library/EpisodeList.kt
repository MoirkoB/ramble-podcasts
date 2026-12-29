@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.library

import app.ramblepodcast.R
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.playback.ListeningProgress
import app.ramblepodcast.ui.common.Art
import app.ramblepodcast.ui.player.clock

import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun PodcastSelector(
    store: Store,
    activePodcasts: List<Store.Subscription>,
    selectedPodcast: Store.Subscription?,
    podcastMenu: Boolean,
    onMenuChanged: (Boolean) -> Unit,
    choosePodcast: (String?) -> Unit,
) {
    val selectedPodcastKey = selectedPodcast?.key
    Box {
        val header = selectedPodcast?.displayName ?: stringResource(R.string.app_name)
        val choice =
            if (activePodcasts.isEmpty()) Modifier
            else
                Modifier.clickable(role = Role.Button, onClickLabel = "Choose subscription") {
                    onMenuChanged(true)
                }
        Row(
            modifier = choice.padding(end = 8.dp).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            PodcastSelectorArt(store, selectedPodcast?.artwork, 31.dp, selectedPodcast?.audiobook == true)
            Text(
                header,
                Modifier.weight(1f, fill = false),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (activePodcasts.isNotEmpty())
                Text(
                    "▾",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
        }
        DropdownMenu(
            expanded = podcastMenu && activePodcasts.isNotEmpty(),
            onDismissRequest = { onMenuChanged(false) },
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            DropdownMenuItem(
                text = { Text("All subscriptions") },
                onClick = { choosePodcast(null) },
                leadingIcon = { PodcastSelectorArt(store, null, 32.dp) },
                trailingIcon = {
                    if (selectedPodcastKey == null)
                        Text("✓", Modifier.semantics { contentDescription = "Selected" })
                },
            )
            HorizontalDivider()
            activePodcasts.forEach { subscription ->
                DropdownMenuItem(
                    text = {
                        Text(
                            subscription.displayName,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    onClick = { choosePodcast(subscription.key) },
                    leadingIcon = { PodcastSelectorArt(store, subscription.artwork, 32.dp, subscription.audiobook) },
                    trailingIcon = {
                        if (selectedPodcastKey == subscription.key)
                            Text("✓", Modifier.semantics { contentDescription = "Selected" })
                    },
                )
            }
        }
    }
}

@Composable
private fun PodcastSelectorArt(store: Store, artwork: String?, size: androidx.compose.ui.unit.Dp, audiobook: Boolean = false) {
    if (audiobook) {
        Image(
            painterResource(R.drawable.ic_subscription_audiobook),
            "Audiobookshelf",
            Modifier.size(size).clip(RoundedCornerShape(7.dp)),
        )
    } else if (artwork.isNullOrBlank()) {
        Image(
            painterResource(R.drawable.ic_show),
            null,
            Modifier.size(size).clip(RoundedCornerShape(7.dp)),
        )
    } else Art(store, artwork, Modifier.size(size))
}

@Composable
internal fun NoActivePodcasts(modifier: Modifier, onManage: () -> Unit) {
    Box(modifier.padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("No podcasts on this phone", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Enable a podcast in the phone column.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onManage) { Text("Manage Subscriptions") }
        }
    }
}

@Composable
internal fun EpisodeList(
    store: Store,
    modifier: Modifier,
    listState: LazyListState,
    episodes: List<Feed.Episode>,
    downloadStates: Map<String, Int>,
    refreshing: Boolean,
    error: String,
    selecting: Boolean,
    selection: Set<String>,
    showSource: Boolean,
    emptyMessage: String,
    open: (String) -> Unit,
    hold: (String) -> Unit,
) {
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = { if (!refreshing && !selecting) store.refresh() },
        modifier =
            modifier.semantics {
                if (!refreshing && !selecting)
                    customActions =
                        listOf(
                            CustomAccessibilityAction("Refresh episodes") {
                                store.refresh()
                                true
                            }
                        )
            },
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (error.isNotEmpty())
                item(key = "refresh-error") {
                    Text(
                        error,
                        Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            if (episodes.isEmpty() && !refreshing && error.isEmpty())
                item {
                    Box(
                        Modifier.fillParentMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            emptyMessage,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            items(episodes, key = { it.id }) { ep ->
                EpisodeRow(
                    store,
                    ep,
                    downloadStates[ep.id] ?: Store.NONE,
                    selecting = selecting,
                    selected = ep.id in selection,
                    source = if (showSource) store.episodeShowName(ep.id) else "",
                    open = { open(ep.id) },
                    hold = { hold(ep.id) },
                )
            }
        }
    }
}

@Composable
private fun EpisodeRow(
    store: Store,
    ep: Feed.Episode,
    status: Int,
    selecting: Boolean,
    selected: Boolean,
    source: String,
    open: () -> Unit,
    hold: () -> Unit,
) {
    val progress = store.position(ep.id)
    val played = store.listened(ep.id)
    val duration = store.duration(ep.id).takeIf { it > 0 } ?: ep.durationMs
    Card(
        modifier =
            Modifier.combinedClickable(
                onClick = open,
                onLongClick = hold,
                onLongClickLabel = "Select episode",
            ),
        colors =
            CardDefaults.cardColors(
                containerColor =
                    if (selected) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surface
            ),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Art(store, ep.artwork, Modifier.size(52.dp), ep.artworkUrls)
                Column(
                    Modifier.weight(1f).padding(horizontal = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        ep.title,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    val subtitle = if (ep.author.isNotBlank()) ep.author else source
                    if (subtitle.isNotBlank())
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    EpisodeMeta(store, ep, status, played, progress, duration, showBookProgress = true)
                }
                if (selecting) Checkbox(checked = selected, onCheckedChange = { open() })
            }
            if (progress > 0 && duration > 0 && !played)
                LinearProgressIndicator(
                    progress = { (progress.toFloat() / duration).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                )
        }
    }
}

@Composable
internal fun EpisodeMeta(
    store: Store,
    ep: Feed.Episode,
    status: Int,
    played: Boolean,
    progress: Long,
    length: Long,
    showStatus: Boolean = true,
    showBookProgress: Boolean = false,
) {
    val context = LocalContext.current
    val bytes =
        if (status == Store.DOWNLOADED) store.localBytes(ep.id).takeIf { it >= 0 } ?: ep.lengthBytes
        else ep.lengthBytes
    val labels = buildList {
        if (showBookProgress && Store.isAudiobook(ep.id)) {
            val percent = ListeningProgress.percentage(progress, length, played)
            if (percent >= 0) add("$percent%")
        }
        if (length > 0)
            add(
                if (progress > 0 && !played) "${clock(progress)} / ${clock(length)}"
                else clock(length)
            )
        else if (progress > 0 && !played) add(clock(progress))
        if (bytes >= 0) add(Formatter.formatShortFileSize(context, bytes))
        if (showStatus) {
            when (status) {
                Store.PENDING -> add("Downloading")
                Store.FAILED -> add("Download failed")
            }
        }
    }
    val downloaded = showStatus && status == Store.DOWNLOADED
    if (labels.isNotEmpty() || downloaded) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (downloaded)
                Icon(
                    painterResource(R.drawable.ic_player_downloaded),
                    contentDescription = "Downloaded",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            if (labels.isNotEmpty())
                Text(
                    labels.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
        }
    }
}
