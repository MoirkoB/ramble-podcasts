@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.library

import android.text.format.Formatter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ramblepodcast.R
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.playback.ListeningProgress
import app.ramblepodcast.ui.common.Art
import app.ramblepodcast.ui.common.remainingLabel
import app.ramblepodcast.ui.player.clock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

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
            PodcastSelectorArt(
                store,
                selectedPodcast?.artwork,
                32.dp,
                selectedPodcast?.audiobook == true,
            )
            Text(
                header,
                Modifier.weight(1f, fill = false),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (activePodcasts.isNotEmpty())
                Icon(painterResource(R.drawable.ic_library_down), null, Modifier.size(20.dp))
        }
        DropdownMenu(
            expanded = podcastMenu && activePodcasts.isNotEmpty(),
            onDismissRequest = { onMenuChanged(false) },
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.app_name)) },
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
                    leadingIcon = {
                        PodcastSelectorArt(
                            store,
                            subscription.artwork,
                            32.dp,
                            subscription.audiobook,
                        )
                    },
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
internal fun PodcastSelectorArt(
    store: Store,
    artwork: String?,
    size: androidx.compose.ui.unit.Dp,
    audiobook: Boolean = false,
) {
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
            Icon(
                painterResource(R.drawable.ic_library_empty),
                null,
                Modifier.size(72.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text("No podcasts enabled", style = MaterialTheme.typography.headlineSmall)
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
    activeId: String?,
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
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (error.isNotEmpty())
                item(key = "refresh-error") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                error,
                                Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(
                                onClick = { store.refresh() },
                                enabled = !refreshing && !selecting,
                            ) {
                                Text("Retry")
                            }
                        }
                    }
                }
            if (episodes.isEmpty() && !refreshing && error.isEmpty())
                item {
                    Box(
                        Modifier.fillParentMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_library_empty),
                                null,
                                Modifier.size(64.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                emptyMessage,
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
                }
            items(episodes, key = { it.id }) { ep ->
                EpisodeRow(
                    store,
                    ep,
                    downloadStates[ep.id] ?: Store.NONE,
                    selecting = selecting,
                    selected = ep.id in selection,
                    active = ep.id == activeId,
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
    active: Boolean,
    source: String,
    open: () -> Unit,
    hold: () -> Unit,
) {
    val progress = store.position(ep.id)
    val played = store.listened(ep.id)
    val duration = store.duration(ep.id).takeIf { it > 0 } ?: ep.durationMs
    val isBook = Store.isAudiobook(ep.id)
    val remaining = remainingLabel(duration, if (played) 0 else progress, isBook)
    val percent = ListeningProgress.percentage(progress, duration, played)
    val metadataPrefix =
        if (isBook) percent.takeIf { it >= 0 }?.let { "$it%" }.orEmpty() else source
    Surface(
        modifier =
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .combinedClickable(
                    onClick = open,
                    onLongClick = hold,
                    onLongClickLabel = "Select episode",
                )
                .semantics {
                    if (active) stateDescription = "Current episode"
                    if (selected) stateDescription = "Selected"
                },
        shape = RoundedCornerShape(12.dp),
        color =
            if (selected) MaterialTheme.colorScheme.secondaryContainer
            else androidx.compose.ui.graphics.Color.Transparent,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.width(56.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Art(store, ep.artwork, Modifier.size(56.dp), ep.artworkUrls)
                    if (progress > 0 && duration > 0 && !played)
                        LinearProgressIndicator(
                            progress = { (progress.toFloat() / duration).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                            trackColor = MaterialTheme.colorScheme.primary.copy(alpha = .22f),
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                        )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        ep.title.ifBlank { "Untitled" },
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.titleMedium,
                        color =
                            if (active) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                    )
                    if (isBook && ep.author.isNotBlank())
                        Text(
                            ep.author,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    if (
                        metadataPrefix.isNotBlank() ||
                            remaining.isNotBlank() ||
                            status == Store.DOWNLOADED ||
                            status == Store.PENDING
                    ) {
                        // The variable show name yields space to the fixed remaining time.
                        val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (metadataPrefix.isNotBlank())
                                Text(
                                    metadataPrefix,
                                    Modifier.weight(1f, fill = false),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = labelColor,
                                )
                            if (metadataPrefix.isNotBlank() && remaining.isNotBlank())
                                Text(
                                    " · ",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = labelColor,
                                )
                            if (remaining.isNotBlank())
                                Text(
                                    if (isBook) remaining.removeSuffix(" in book") else remaining,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = labelColor,
                                )
                            if (status == Store.DOWNLOADED) {
                                if (metadataPrefix.isNotBlank() || remaining.isNotBlank())
                                    Spacer(Modifier.width(6.dp))
                                Icon(
                                    painterResource(R.drawable.ic_player_downloaded),
                                    contentDescription = "Downloaded",
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            } else if (status == Store.PENDING) {
                                if (metadataPrefix.isNotBlank() || remaining.isNotBlank())
                                    Spacer(Modifier.width(6.dp))
                                InlineDownloadProgress(store, ep.id)
                            }
                        }
                    }
                }
                if (selecting) Checkbox(checked = selected, onCheckedChange = { open() })
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
        }
    }
}

/** Same determinate/indeterminate progress as the player, as an inline status only. */
@Composable
private fun InlineDownloadProgress(store: Store, id: String) {
    val progress by
        produceState<Float?>(null, store, id) {
            while (true) {
                value = withContext(Dispatchers.IO) { store.downloadProgress(id) }
                delay(750)
            }
        }
    val colors = MaterialTheme.colorScheme
    val ring = Modifier.size(16.dp)
    val fraction = progress
    if (fraction == null) {
        CircularProgressIndicator(
            modifier = ring.semantics { contentDescription = "Downloading" },
            color = colors.primary,
            strokeWidth = 2.dp,
            trackColor = colors.onSurfaceVariant.copy(alpha = .2f),
        )
    } else {
        val target = fraction.coerceIn(0f, 1f)
        val animated by animateFloatAsState(target, tween(220), label = "download progress")
        CircularProgressIndicator(
            progress = { animated },
            modifier =
                ring.semantics { contentDescription = "${(target * 100).toInt()}% downloaded" },
            color = colors.primary,
            strokeWidth = 2.dp,
            trackColor = colors.onSurfaceVariant.copy(alpha = .2f),
        )
    }
}

@Composable
internal fun SubscriptionSidebar(
    store: Store,
    subscriptions: List<Store.Subscription>,
    selected: String?,
    onChoose: (String?) -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier,
    short: Boolean,
    enabled: Boolean,
) {
    Column(modifier.padding(8.dp).selectableGroup()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Subscriptions",
                Modifier.weight(1f).padding(start = 8.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            if (short)
                IconButton(onClick = onSettings, enabled = enabled) {
                    Icon(painterResource(R.drawable.ic_settings_cog), "Settings")
                }
        }
        SubscriptionSidebarRow(store, null, selected == null, enabled, { onChoose(null) })
        HorizontalDivider(
            Modifier.padding(vertical = 4.dp),
            color = MaterialTheme.colorScheme.outlineVariant,
        )
        LazyColumn(Modifier.weight(1f)) {
            items(subscriptions, key = { it.key }) { sub ->
                SubscriptionSidebarRow(
                    store,
                    sub,
                    selected == sub.key,
                    enabled,
                    { onChoose(sub.key) },
                )
            }
        }
    }
}

@Composable
private fun SubscriptionSidebarRow(
    store: Store,
    sub: Store.Subscription?,
    selected: Boolean,
    enabled: Boolean,
    click: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.secondaryContainer
                else androidx.compose.ui.graphics.Color.Transparent
            )
            .selectable(selected, enabled = enabled, onClick = click, role = Role.Tab)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        PodcastSelectorArt(store, sub?.artwork, 32.dp, sub?.audiobook == true)
        Text(
            sub?.displayName ?: stringResource(R.string.app_name),
            Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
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
