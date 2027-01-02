package app.ramblepodcast.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.ramblepodcast.R
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store

internal enum class EpisodeAction {
    DOWNLOAD,
    MARK_PLAYED,
    MARK_UNPLAYED,
}

/** Run on the IO dispatcher. Read the current download state again before enqueueing. */
internal fun applyEpisodeAction(
    store: Store,
    targets: List<Feed.Episode>,
    action: EpisodeAction,
): String {
    if (action != EpisodeAction.DOWNLOAD) {
        val played = action == EpisodeAction.MARK_PLAYED
        targets.forEach { store.setListened(it.id, played) }
        return "${targets.size} marked ${if (played) "played" else "unplayed"}"
    }
    var queued = 0
    var already = 0
    var failed = 0
    targets.forEach { ep ->
        when (store.downloadState(ep.id)) {
            Store.PENDING,
            Store.DOWNLOADED -> already++
            else -> if (store.download(ep)) queued++ else failed++
        }
    }
    return buildList {
            if (queued > 0) add("$queued queued")
            if (already > 0) add("$already already saved or queued")
            if (failed > 0) add("$failed couldn’t be queued")
        }
        .joinToString(" · ")
}

@Composable
internal fun SelectionBar(
    shown: List<Feed.Episode>,
    selection: Set<String>,
    bulkRunning: Boolean,
    onSelectionChanged: (Set<String>) -> Unit,
    bulk: (EpisodeAction) -> Unit,
) {
    Surface(tonalElevation = 4.dp) {
        Row(
            Modifier.fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val allSelected = shown.isNotEmpty() && shown.all { it.id in selection }
            val hasSelection = selection.isNotEmpty() && !bulkRunning
            LabeledSelectionAction(
                R.drawable.ic_select_episodes,
                if (allSelected) "Deselect all" else "Select all",
                allSelected,
                {
                    onSelectionChanged(if (allSelected) emptySet() else shown.map { it.id }.toSet())
                },
                enabled = shown.isNotEmpty() && !bulkRunning,
            )
            LabeledSelectionAction(
                R.drawable.ic_player_download,
                "Download",
                false,
                { bulk(EpisodeAction.DOWNLOAD) },
                enabled = hasSelection,
            )
            LabeledSelectionAction(
                R.drawable.ic_player_played,
                "Played",
                false,
                { bulk(EpisodeAction.MARK_PLAYED) },
                enabled = hasSelection,
            )
            LabeledSelectionAction(
                R.drawable.ic_player_unplayed,
                "Unplayed",
                false,
                { bulk(EpisodeAction.MARK_UNPLAYED) },
                enabled = hasSelection,
            )
        }
    }
}

@Composable
private fun RowScope.LabeledSelectionAction(
    icon: Int,
    label: String,
    active: Boolean,
    action: () -> Unit,
    enabled: Boolean,
) {
    val tint = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else .38f)
    Column(
        Modifier.weight(1f)
            .clickable(enabled = enabled, role = Role.Button, onClick = action)
            .semantics { if (active) stateDescription = "All selected" }
            .heightIn(min = 52.dp)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = tint)
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            color = tint,
        )
    }
}
