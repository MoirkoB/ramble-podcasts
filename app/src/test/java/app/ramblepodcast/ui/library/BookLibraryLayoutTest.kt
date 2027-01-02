package app.ramblepodcast.ui.library

import org.junit.Assert.*
import org.junit.Test

class BookLibraryLayoutTest {
    @Test
    fun squareDockOnlyOnUnfoldedPortraitAndBookPostures() {
        assertTrue(BookLibraryLayout.useSidebarDock(720f, 780f))
        assertTrue(BookLibraryLayout.useSidebarDock(740f, 720f))
        assertFalse(BookLibraryLayout.useSidebarDock(360f, 800f))
        assertFalse(BookLibraryLayout.useSidebarDock(900f, 500f))
        assertFalse(BookLibraryLayout.useSidebarDock(600f, 480f))
        assertEquals(208f, BookLibraryLayout.cardSize(224f, 780f), 0f)
        assertEquals(344f, BookLibraryLayout.cardSize(360f, 780f), 0f)
        assertEquals(275f, BookLibraryLayout.cardSize(360f, 500f), 0f)
    }

    @Test
    fun verticalCreaseUsesPhysicalBoundsNotHalfScreenGuess() {
        val geometry = BookLibraryLayout.target(915f, 0f, 935f, 2200f, 40f, 80f, 1840f, 2000f, 2.5f)
        assertEquals(LibraryBookSplit(875f, 20f), geometry)
        assertEquals(945f, 1840f - geometry!!.startWidth - geometry.dividerWidth, 0f)
    }

    @Test
    fun zeroWidthCreasePreservesOneDpDividerAndHandlesRtl() {
        val ltr = BookLibraryLayout.target(960f, 0f, 960f, 2200f, 40f, 60f, 1840f, 2000f, 2.5f)
        assertEquals(LibraryBookSplit(920f, 2.5f), ltr)
        val rtl =
            BookLibraryLayout.target(915f, 0f, 935f, 2200f, 40f, 80f, 1840f, 2000f, 2.5f, true)
        assertEquals(LibraryBookSplit(945f, 20f), rtl)
    }

    @Test
    fun ignoresNonIntersectingOrUnusablePostures() {
        assertNull(BookLibraryLayout.target(960f, 0f, 960f, 10f, 0f, 100f, 1920f, 1800f, 2.5f))
        assertNull(BookLibraryLayout.target(100f, 0f, 110f, 2000f, 0f, 0f, 1920f, 1800f, 2.5f))
        assertNull(BookLibraryLayout.target(1800f, 0f, 1810f, 2000f, 0f, 0f, 1920f, 1800f, 2.5f))
        assertNull(BookLibraryLayout.target(960f, 0f, 960f, 2000f, 0f, 0f, 0f, 1800f, 2.5f))
    }

    @Test
    fun entryAndExitShareContinuousReversibleGeometry() {
        val book = LibraryBookSplit(920f, 20f)
        assertEquals(LibraryBookSplit(600f, 2.5f), BookLibraryLayout.blend(600f, 2.5f, book, 0f))
        assertEquals(LibraryBookSplit(760f, 11.25f), BookLibraryLayout.blend(600f, 2.5f, book, .5f))
        assertEquals(book, BookLibraryLayout.blend(600f, 2.5f, book, 1f))
        assertEquals(LibraryBookSplit(600f, 2.5f), BookLibraryLayout.blend(600f, 2.5f, null, 1f))
    }
}
