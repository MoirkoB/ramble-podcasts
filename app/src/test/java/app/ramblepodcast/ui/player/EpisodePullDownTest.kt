package app.ramblepodcast.ui.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class EpisodePullDownTest {
    @Test
    fun listGetsFirstUseAndFlingCannotStartCollapse() = runBlocking {
        val player = PlayerExpansionState("episode")
        val pull = EpisodePullDown(player, { 900f }, { 1f }) { _, _ -> fail("Should not settle") }
        val touch = NestedScrollSource.UserInput
        assertEquals(Offset.Zero, pull.onPreScroll(Offset(0f, 60f), touch))
        assertEquals(Offset.Zero, pull.onPostScroll(Offset(0f, 60f), Offset.Zero, touch))
        assertEquals(
            Offset.Zero,
            pull.onPostScroll(Offset.Zero, Offset(0f, 100f), NestedScrollSource.SideEffect),
        )
        assertEquals(Velocity.Zero, pull.onPreFling(Velocity(0f, 1200f)))
        assertEquals(1f, player.fraction, 0f)
    }

    @Test
    fun leftoverDragCollapsesAndSendsReleaseVelocityToTheSpring() = runBlocking {
        val player = PlayerExpansionState("episode")
        var result: Pair<Boolean, Float>? = null
        val pull =
            EpisodePullDown(player, { 900f }, { 1f }) { open, velocity ->
                result = open to velocity
            }
        val touch = NestedScrollSource.UserInput
        val used = pull.onPostScroll(Offset(0f, 20f), Offset(5f, 90f), touch)
        assertEquals(0f, used.x, 0f)
        assertEquals(90f, used.y, 0.001f)
        assertEquals(.9f, player.fraction, .0001f)
        assertEquals(Velocity(0f, 900f), pull.onPreFling(Velocity(40f, 900f)))
        assertEquals(false to -1f, result)
    }

    @Test
    fun reversedDragReopensBeforeScrollingTheNotes() = runBlocking {
        val player = PlayerExpansionState("episode")
        var openOnRelease: Boolean? = null
        val pull = EpisodePullDown(player, { 900f }, { 1f }) { open, _ -> openOnRelease = open }
        val touch = NestedScrollSource.UserInput
        pull.onPostScroll(Offset.Zero, Offset(0f, 100f), touch)
        val used = pull.onPreScroll(Offset(0f, -125f), touch)
        assertEquals(-100f, used.y, 0.001f)
        assertEquals(1f, player.fraction, 0f)
        pull.onPreFling(Velocity.Zero)
        assertEquals(true, openOnRelease)
        pull.onPostScroll(Offset.Zero, Offset(0f, 15f), touch)
        pull.onPreFling(Velocity.Zero)
        assertEquals(true, openOnRelease)
    }
}
