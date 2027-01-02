@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ramblepodcast.R
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.ui.common.Art
import app.ramblepodcast.ui.common.SettingsBackButton
import app.ramblepodcast.ui.library.EpisodeMeta

/** On a short display the notes replace the controls until the listener goes back. */
@Composable
internal fun CompactPlayer(
    store: Store,
    ep: Feed.Episode,
    compactNotesOpen: Boolean,
    closeNotes: () -> Unit,
    openNotes: (Int) -> Unit,
    modifier: Modifier,
    scrollSwipe: Modifier,
    artClick: Modifier,
    currentChapterTitle: String,
    warning: String,
    status: Int,
    duration: Long,
    ringButton: @Composable () -> Unit,
    notes: @Composable ColumnScope.() -> Unit,
    coverStyle: Boolean,
    header: @Composable () -> Unit,
    controls: @Composable (Boolean) -> Unit,
    coverControls: @Composable () -> Unit,
) {
    BackHandler(compactNotesOpen) { closeNotes() }
    if (compactNotesOpen) {
        Column(modifier.semantics { paneTitle = "Episode details" }) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingsBackButton(onClick = { closeNotes() })
                Text(
                    ep.title,
                    Modifier.weight(1f).padding(horizontal = 6.dp),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                ringButton()
            }
            // Detailed metadata stays reachable without occupying the thumb panel.
            if (coverStyle && status != Store.NONE)
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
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
            if (coverStyle && warning.isNotBlank())
                Text(
                    warning,
                    Modifier.padding(horizontal = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            notes()
        }
    } else if (coverStyle) {
        ThumbCoverPlayer(
            store,
            ep,
            modifier,
            scrollSwipe,
            artClick,
            currentChapterTitle,
            warning,
            header,
            coverControls,
            openNotes,
        )
    } else {
        Column(modifier.fillMaxSize()) {
            header()
            Column(
                Modifier.weight(1f)
                    .fillMaxWidth()
                    .then(scrollSwipe)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Art(store, ep.artwork, Modifier.size(50.dp).then(artClick), ep.artworkUrls)
                    Column(Modifier.weight(1f)) {
                        if (currentChapterTitle.isNotBlank())
                            Text(
                                currentChapterTitle,
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        Text(
                            ep.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                controls(false)
                if (warning.isNotBlank())
                    Text(
                        warning,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
                listOf("Description", "Chapters").forEachIndexed { page, label ->
                    TextButton(
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        onClick = { openNotes(page) },
                    ) {
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Approved F layout: a single, fully visible square cover above a fixed thumb panel. */
@Composable
private fun ThumbCoverPlayer(
    store: Store,
    ep: Feed.Episode,
    modifier: Modifier,
    scrollSwipe: Modifier,
    artClick: Modifier,
    currentChapterTitle: String,
    warning: String,
    header: @Composable () -> Unit,
    controls: @Composable () -> Unit,
    openNotes: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val panelColor = lerp(colors.background, colors.secondaryContainer, .65f)
    Column(
        modifier.fillMaxSize().drawBehind {
            // Color-only atmosphere: never draw a second or cropped copy of the artwork.
            drawRect(
                Brush.radialGradient(
                    colors = listOf(colors.primary.copy(alpha = .14f), colors.background),
                    center = Offset(size.width * .23f, size.height * .25f),
                    radius = size.width * .8f,
                )
            )
        }
    ) {
        header()
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp, vertical = 3.dp)
        ) {
            val available = maxHeight
            val artSize = PlayerWindowLayout.coverArtSize(maxWidth.value, available.value).dp
            // Long titles and unusually large fonts can scroll this upper region only.
            // The seek bar and transport hit targets stay anchored at the bottom.
            Row(
                Modifier.fillMaxWidth()
                    .heightIn(min = available)
                    .then(scrollSwipe)
                    .verticalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (artSize > 0.dp)
                    Art(
                        store,
                        ep.artwork,
                        Modifier.size(artSize).then(artClick),
                        ep.artworkUrls,
                        large = true,
                        fit = true,
                    )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        ep.title,
                        fontSize = 18.sp,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (currentChapterTitle.isNotBlank())
                        Text(
                            currentChapterTitle,
                            color = colors.primary,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    if (warning.isNotBlank())
                        Text(
                            warning,
                            color = colors.error,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                }
            }
        }
        Surface(
            modifier =
                Modifier.fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, bottom = 10.dp, top = 4.dp),
            color = panelColor,
            contentColor = colors.onSurface,
            shape = RoundedCornerShape(18.dp),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)) {
                // Shared PlayerPanel: actual chapter seek, progress, speed, and transport
                // callbacks.
                controls()
                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = colors.outlineVariant)
                Row(Modifier.fillMaxWidth()) {
                    listOf("Description", "Chapters").forEachIndexed { page, label ->
                        TextButton(
                            onClick = { openNotes(page) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            colors =
                                ButtonDefaults.textButtonColors(contentColor = colors.onSurface),
                            contentPadding = PaddingValues(horizontal = 4.dp),
                        ) {
                            Icon(
                                painterResource(
                                    if (page == 0) R.drawable.ic_cover_description
                                    else R.drawable.ic_cover_chapters
                                ),
                                null,
                                Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}
