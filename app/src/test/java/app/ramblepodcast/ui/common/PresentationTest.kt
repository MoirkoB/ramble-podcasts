package app.ramblepodcast.ui.common

import org.junit.Assert.*
import org.junit.Test

class PresentationTest {
    @Test
    fun unknownDurationStaysUnknown() {
        assertEquals("", remainingLabel(0, 1000, true))
        assertEquals("", remainingLabel(-1, 0))
    }

    @Test
    fun bookUsesWholeBookRemaining() {
        assertEquals("1h 12m left in book", remainingLabel(120 * 60_000L, 48 * 60_000L, true))
        assertEquals("0s left in book", remainingLabel(1000, 9000, true))
    }

    @Test
    fun episodesDistinguishDurationAndRemaining() {
        assertEquals("25m", remainingLabel(25 * 60_000L, 0))
        assertEquals("20m left", remainingLabel(25 * 60_000L, 5 * 60_000L))
        assertEquals("25m", remainingLabel(25 * 60_000L, -1000))
        assertEquals("24s", remainingLabel(24_000L, 0))
    }

    @Test
    fun subscriptionPageUsesIdentityAndHandlesRemovedSubscriptions() {
        assertEquals(0, subscriptionPage(listOf(null, "a", "b"), null))
        assertEquals(1, subscriptionPage(listOf(null, "a", "b"), "a"))
        assertEquals(2, subscriptionPage(listOf(null, "b", "a"), "a"))
        assertEquals(0, subscriptionPage(listOf(null, "a"), "b"))
        assertEquals(0, subscriptionPage(listOf(null), "removed"))
    }

    @Test
    fun adaptiveLayoutFallsBackForLargeTextAndNarrowWindows() {
        assertFalse(roomyLayout(360f, 800f, 1f))
        assertTrue(roomyLayout(800f, 360f, 1f))
        assertTrue(roomyLayout(720f, 900f, 1f))
        assertFalse(roomyLayout(720f, 900f, 1.5f))
        assertFalse(roomyLayout(850f, 240f, 1f))
        assertFalse(roomyLayout(500f, 700f, 1f))
    }

    @Test
    fun palettePositionIsContinuousWhenNearestPageChanges() {
        assertEquals(SubscriptionPalettePosition(0, 1, .5f), subscriptionPalettePosition(0, .5f, 4))
        assertEquals(
            SubscriptionPalettePosition(0, 1, .5f),
            subscriptionPalettePosition(1, -.5f, 4),
        )
        assertEquals(
            SubscriptionPalettePosition(1, 2, .75f),
            subscriptionPalettePosition(2, -.25f, 4),
        )
        assertEquals(
            SubscriptionPalettePosition(1, 2, .25f),
            subscriptionPalettePosition(1, .25f, 4),
        )
    }

    @Test
    fun palettePositionClampsAtEndsAndSupportsSinglePage() {
        assertEquals(SubscriptionPalettePosition(0, 1, 0f), subscriptionPalettePosition(0, -.5f, 4))
        assertEquals(SubscriptionPalettePosition(3, 3, 0f), subscriptionPalettePosition(3, .5f, 4))
        assertEquals(SubscriptionPalettePosition(0, 0, 0f), subscriptionPalettePosition(0, .4f, 1))
    }
}
