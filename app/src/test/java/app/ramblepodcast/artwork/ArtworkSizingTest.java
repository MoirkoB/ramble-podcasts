package app.ramblepodcast.artwork;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class ArtworkSizingTest {
    @Test
    public void rejectsInvalidMetadataAndBoundsLargeImages() {
        assertEquals(0, ArtworkSizing.forEdge(-1, 900, 160));
        assertEquals(0, ArtworkSizing.forEdge(900, 900, 0));
        assertEquals(1 << 30, ArtworkSizing.forEdge(Integer.MAX_VALUE, 1, 1));
        assertEquals(2, ArtworkSizing.previewSample(4000, 4000));
        assertEquals(4, ArtworkSizing.previewSample(9500, 2000));
        assertEquals(0, ArtworkSizing.previewSample(10000, 10000));
        assertEquals(0, ArtworkSizing.previewSample(-1, 720));
        assertEquals(0, ArtworkSizing.thumbnailSample(10000, 10000));
        assertEquals(0, ArtworkSizing.atMostEdge(0, 600, 320));
        assertEquals(1 << 30, ArtworkSizing.atMostEdge(Integer.MAX_VALUE, 1, 1));
    }
}
