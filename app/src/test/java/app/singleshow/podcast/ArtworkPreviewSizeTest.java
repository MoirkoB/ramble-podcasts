package app.singleshow.podcast;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class ArtworkPreviewSizeTest {
    @Test
    public void keepsStandardCoverAtSourceResolution() {
        assertEquals(1, ArtworkPreviewSize.sample(3000, 3000));
        assertEquals(1, ArtworkPreviewSize.sample(4096, 2500));
    }

    @Test
    public void downscalesOversizedImagesAndRejectsBadSizes() {
        assertEquals(2, ArtworkPreviewSize.sample(4000, 4000));
        assertEquals(4, ArtworkPreviewSize.sample(9500, 2000));
        assertEquals(0, ArtworkPreviewSize.sample(10000, 10000));
        assertEquals(0, ArtworkPreviewSize.sample(-1, 720));
    }
}
