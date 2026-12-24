package app.ramblepodcast.ui.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity

/** The episode list scrolls first; only its leftover downward touch motion moves the player. */
internal class EpisodePullDown(
    private val player: PlayerExpansionState,
    private val travel: () -> Float,
    private val density: () -> Float,
    private val settle: (open: Boolean, fractionVelocity: Float) -> Unit,
) : NestedScrollConnection {
    private var pulling = false

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.UserInput && pulling && available.y < 0f)
            consume(available.y)
        else Offset.Zero

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
        val used = consume(available.y)
        if (used.y != 0f) pulling = true
        return used
    }

    private fun consume(delta: Float): Offset {
        val distance = travel()
        if (distance <= 0f) return Offset.Zero
        val before = player.fraction
        player.drag(delta, distance)
        // Do not return more than the scrollable provided (including rounding).
        return Offset(
            0f,
            ((before - player.fraction) * distance).coerceIn(minOf(0f, delta), maxOf(0f, delta)),
        )
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (!pulling) return Velocity.Zero
        pulling = false
        val distance = travel()
        val open = !PlayerDragRule.shouldCollapse(player.fraction, available.y, distance, density())
        settle(open, if (distance > 0f) -available.y / distance else 0f)
        return Velocity(0f, available.y)
    }
}
