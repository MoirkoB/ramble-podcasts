@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.player

import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.ui.common.Art
import app.ramblepodcast.ui.common.SettingsBackButton

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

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
    ringButton: @Composable () -> Unit,
    notes: @Composable ColumnScope.() -> Unit,
    header: @Composable RowScope.() -> Unit,
    controls: @Composable () -> Unit,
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
            notes()
        }
    } else {
        Column(modifier) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                header()
            }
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
                        if (currentChapterTitle.isNotBlank()) {
                            Text(
                                currentChapterTitle,
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            ep.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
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
