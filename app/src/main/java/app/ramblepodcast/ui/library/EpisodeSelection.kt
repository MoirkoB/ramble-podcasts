package app.ramblepodcast.ui.library

import app.ramblepodcast.R
import app.ramblepodcast.data.Feed
import app.ramblepodcast.data.Store
import app.ramblepodcast.ui.player.PlayerAction

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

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
            PlayerAction(
                R.drawable.ic_select_episodes,
                if (allSelected) "Deselect all" else "Select all shown",
                allSelected,
                {
                    onSelectionChanged(if (allSelected) emptySet() else shown.map { it.id }.toSet())
                },
                enabled = shown.isNotEmpty() && !bulkRunning,
            )
            PlayerAction(
                R.drawable.ic_player_download,
                "Queue downloads",
                false,
                { bulk(EpisodeAction.DOWNLOAD) },
                enabled = hasSelection,
            )
            PlayerAction(
                R.drawable.ic_player_played,
                "Mark played",
                false,
                { bulk(EpisodeAction.MARK_PLAYED) },
                enabled = hasSelection,
            )
            PlayerAction(
                R.drawable.ic_player_unplayed,
                "Mark unplayed",
                false,
                { bulk(EpisodeAction.MARK_UNPLAYED) },
                enabled = hasSelection,
            )
        }
    }
}
