package app.ramblepodcast.ui.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal class PlayerExpansionState(restoredEpisodeId: String? = null) {
    var episodeId: String? by mutableStateOf(restoredEpisodeId)
        private set

    var fraction: Float by mutableFloatStateOf(if (restoredEpisodeId == null) 0f else 1f)
        private set

    private var generation = 0L
    private var motion: Job? = null

    fun begin(id: String) {
        interrupt()
        if (episodeId != id) {
            episodeId = id
            fraction = 0f
        }
    }

    fun replaceOpenEpisode(id: String) {
        interrupt()
        episodeId = id
        fraction = 1f
    }

    fun drag(deltaPx: Float, travelPx: Float) {
        if (episodeId == null) return
        if (motion != null) interrupt()
        fraction = PlayerDragRule.advance(fraction, deltaPx, travelPx)
    }

    suspend fun settle(open: Boolean, releaseVelocity: Float = 0f) = coroutineScope {
        if (episodeId == null) return@coroutineScope
        interrupt()
        val stamp = generation
        val initial = fraction
        val target = if (open) 1f else 0f
        val next =
            launch(start = CoroutineStart.LAZY) {
                try {
                    if (initial != target)
                        animate(
                            initialValue = initial,
                            targetValue = target,
                            initialVelocity =
                                releaseVelocity.takeIf { it.isFinite() }?.coerceIn(-7f, 7f) ?: 0f,
                            animationSpec =
                                spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow,
                                    visibilityThreshold = .002f,
                                ),
                        ) { value, _ ->
                            if (stamp == generation) fraction = value.coerceIn(0f, 1f)
                        }
                    if (stamp == generation) {
                        fraction = target
                        if (!open) episodeId = null
                    }
                } finally {
                    if (stamp == generation) motion = null
                }
            }
        motion = next
        next.join()
    }

    private fun interrupt() {
        generation++
        val previous = motion
        motion = null
        previous?.cancel()
    }
}
