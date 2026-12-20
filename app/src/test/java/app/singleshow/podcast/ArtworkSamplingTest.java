package app.singleshow.podcast;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class ArtworkSamplingTest {
    @Test
    public void downsamplesForSmallRowsWithoutUndersizingTheCover() {
        assertEquals(4, ArtworkSampling.forEdge(720, 720, 156));
        assertEquals(2, ArtworkSampling.forEdge(340, 720, 250));
        assertEquals(1, ArtworkSampling.forEdge(720, 720, 720));
        assertEquals(1, ArtworkSampling.forEdge(120, 130, 156));
    }

    @Test
    public void rejectsInvalidMetadataAndProtectsIntegerArithmetic() {
        assertEquals(0, ArtworkSampling.forEdge(-1, 900, 160));
        assertEquals(0, ArtworkSampling.forEdge(900, 900, 0));
        assertEquals(1 << 30, ArtworkSampling.forEdge(Integer.MAX_VALUE, 1, 1));
    }
}
