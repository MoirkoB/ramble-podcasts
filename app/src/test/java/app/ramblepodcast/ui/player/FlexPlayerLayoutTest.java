package app.ramblepodcast.ui.player;

import static org.junit.Assert.*;

import org.junit.Test;

public final class FlexPlayerLayoutTest {
    @Test
    public void actualWindowFeatureNotHalfTheScreen() {
        // Non-zero safe-area origin and off-centre crease, including a zero-height fold.
        assertTrue(FlexPlayerLayout.intersects(0, 960, 868, 960, 0, 24, 868, 1980));
        assertTrue(FlexPlayerLayout.intersects(0, 926, 2048, 934, 0, 36, 2048, 1800));
        assertFalse(FlexPlayerLayout.intersects(434, 0, 434, 2048, 0, 0, 868, 2048));
        assertFalse(FlexPlayerLayout.intersects(0, 25, 868, 25, 0, 25, 868, 1900));
        assertFalse(FlexPlayerLayout.intersects(50, 900, 600, 900, 0, 24, 868, 1980));
        assertFalse(FlexPlayerLayout.intersects(0, 900, 868, 890, 0, 24, 868, 1980));
        assertFalse(
                FlexPlayerLayout.intersects(0, 900, 868, 900, 0, 24, 868, Float.POSITIVE_INFINITY));
    }

    @Test
    public void portraitFlexEndpointsAndIntermediateFrames() {
        for (int h : new int[] {600, 720, 840, 922, 1800}) {
            int upper = h * 42 / 100, lower = h * 47 / 100, gap = 14;
            int previous = h;
            for (int i = 0; i <= 100; i++) {
                float t = i / 100f;
                int content = Math.min(200, h - FlexPlayerLayout.animatedLowerStart(h, lower, t));
                FlexPlayerLayout.Plan p = FlexPlayerLayout.plan(h, content, gap, upper, lower, t);
                assertTrue(p.coverHeight >= 0);
                assertTrue(p.detailsY + content <= h);
                assertTrue(p.coverHeight <= p.detailsY);
                assertTrue(p.coverHeight <= previous + 1);
                previous = p.coverHeight;
                if (i == 0) {
                    assertEquals(h - content - gap, p.coverHeight);
                    assertEquals(h - content, p.detailsY);
                }
                if (i == 100) {
                    assertTrue(p.coverHeight <= upper);
                    assertTrue(p.detailsY >= lower);
                }
            }
        }
    }

    @Test
    public void unfoldedWidePortraitRemainsOriginalInBothOrders() {
        for (boolean swapped : new boolean[] {false, true}) {
            FlexPlayerLayout.Regions r =
                    FlexPlayerLayout.regions(674, 720, 12, 672, 340, 672, swapped, 0);
            assertEquals(331, r.playerWidth);
            assertEquals(331, r.notesWidth);
            assertEquals(720, r.playerHeight);
            assertEquals(720, r.notesHeight);
            assertEquals(0, r.notesY);
            assertEquals(swapped ? 343 : 0, r.playerX);
            assertEquals(swapped ? 0 : 343, r.notesX);
        }
    }

    @Test
    public void wideTabletopAndNotesStayOnCorrectSides() {
        int w = 740, h = 650, upper = 260, lower = 285;
        for (int i = 0; i <= 100; i++) {
            float t = i / 100f;
            FlexPlayerLayout.Regions r =
                    FlexPlayerLayout.regions(w, 720, 12, 672, 363, 672, false, t);
            assertTrue(r.playerWidth + r.playerX <= w);
            assertTrue(r.notesWidth + r.notesX <= w);
            assertTrue(r.playerHeight <= 720);
            assertTrue(r.notesY <= 720);
            int mw = Math.round(w * (1 - .46f * FlexPlayerLayout.wideHorizontal(t))),
                    cw = Math.round(w + (530 - w) * t);
            FlexPlayerLayout.WideContent p =
                    FlexPlayerLayout.wideContent(w, h, mw, 110, cw, 125, 14, upper, lower, t);
            assertTrue(p.coverHeight >= 0 && p.coverHeight <= h);
            assertTrue(p.metaX + mw <= w);
            assertTrue(p.controlY + 125 <= h);
            assertTrue(p.metaY + 110 <= h);
            if (p.coverWidth > p.metaX) assertTrue(p.coverHeight <= p.metaY);
            if (p.metaX < p.controlX + cw && p.metaX + mw > p.controlX)
                assertTrue(p.metaY + 110 <= p.controlY);
            if (i == 100) {
                assertTrue(p.coverHeight <= upper);
                assertTrue(p.coverWidth <= p.metaX);
                assertTrue(p.metaY + 110 <= upper);
                assertTrue(p.controlY >= lower);
                assertEquals(w, r.playerWidth);
                assertEquals(672, r.playerHeight);
                assertEquals(w, r.notesWidth);
                assertEquals(672, r.notesY);
            }
        }
        FlexPlayerLayout.Regions open =
                FlexPlayerLayout.regions(w, 720, 12, 672, 363, 363, true, 1);
        assertEquals(363, open.notesY);
        assertEquals(357, open.notesHeight);
    }

    @Test
    public void compactCoverSplitDoesNotChangeNormalPhoneOrUnfoldedFold() {
        assertTrue(PlayerWindowLayout.useCoverSplit(374, 360));
        assertTrue(PlayerWindowLayout.useCoverSplit(320, 300));
        assertFalse(PlayerWindowLayout.useCoverSplit(320, 700));
        assertFalse(PlayerWindowLayout.useCoverSplit(280, 280));
        assertFalse(PlayerWindowLayout.useCoverSplit(674, 720));
        assertFalse(PlayerWindowLayout.useCoverSplit(720, 674));
        assertFalse(PlayerWindowLayout.useCoverSplit(820, 240));
    }
}
