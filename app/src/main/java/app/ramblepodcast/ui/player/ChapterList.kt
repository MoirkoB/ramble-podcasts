@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package app.ramblepodcast.ui.player

import app.ramblepodcast.R
import app.ramblepodcast.data.Feed

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal fun LazyListScope.chapterList(
    chapterState: ChapterState,
    currentChapter: Int,
    ep: Feed.Episode,
    player: PhonePlayback,
    isCurrent: Boolean,
    enabled: Boolean,
    chapterPicker: ChapterPicker,
    onCommentConverter: (Boolean) -> Unit,
) {
    if (chapterState.chapterLoading || chapterState.chapterError || chapterState.chapters.isEmpty())
        item {
            Text(
                if (chapterState.chapterLoading) "Loading chapters…"
                else if (chapterState.chapterError) "Couldn’t load chapters." else "No chapters.",
                color =
                    if (chapterState.chapterError) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    itemsIndexed(chapterState.chapters) { index, chapter ->
        ChapterRow(
            chapter,
            current = index == currentChapter,
            connected = player.controller != null,
        ) {
            player.jump(ep, chapter.startMs, isCurrent)
        }
    }
    item { ChapterActions(ep.id, chapterState, chapterPicker, enabled, onCommentConverter) }
}

@Composable
private fun ChapterRow(
    chapter: Feed.Chapter,
    current: Boolean,
    connected: Boolean,
    onSeek: () -> Unit,
) {
    val chapterColors = MaterialTheme.colorScheme
    ListItem(
        headlineContent = {
            Text(
                chapter.title,
                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
            )
        },
        leadingContent = {
            Text(
                clock(chapter.startMs),
                color = if (current) chapterColors.onSecondaryContainer else chapterColors.primary,
            )
        },
        trailingContent =
            if (current) {
                {
                    Icon(
                        painterResource(R.drawable.ic_episode_play),
                        null,
                        Modifier.size(18.dp),
                        tint = chapterColors.onSecondaryContainer,
                    )
                }
            } else null,
        colors =
            ListItemDefaults.colors(
                containerColor =
                    if (current) chapterColors.secondaryContainer else Color.Transparent,
                headlineColor =
                    if (current) chapterColors.onSecondaryContainer else chapterColors.onSurface,
            ),
        modifier =
            Modifier.clip(RoundedCornerShape(12.dp))
                .clickable(enabled = connected, onClick = onSeek)
                .then(
                    if (current) Modifier.semantics { stateDescription = "Current chapter" }
                    else Modifier
                ),
    )
}

@Composable
private fun ChapterActions(
    episodeId: String,
    chapterState: ChapterState,
    chapterPicker: ChapterPicker,
    enabled: Boolean,
    onCommentConverter: (Boolean) -> Unit,
) {
    val hasImport = chapterState.usingImportedChapters || chapterState.savedImportUnavailable
    Column(
        Modifier.fillMaxWidth().padding(top = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (hasImport)
            Text(
                if (chapterState.savedImportUnavailable) "Couldn’t read imported chapters."
                else "Imported chapters",
                style = MaterialTheme.typography.labelMedium,
                color =
                    if (chapterState.savedImportUnavailable) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        OutlinedButton(
            onClick = { chapterPicker.choose(episodeId) },
            enabled = enabled && !chapterPicker.editing,
        ) {
            Text("Import JSON file")
        }
        OutlinedButton(
            onClick = { onCommentConverter(true) },
            enabled = enabled && !chapterPicker.editing,
        ) {
            Text("Import from YouTube")
        }
        if (hasImport)
            TextButton(
                enabled = enabled && !chapterPicker.editing,
                onClick = { chapterPicker.remove(episodeId) },
            ) {
                Text("Use episode chapters")
            }
    }
}
