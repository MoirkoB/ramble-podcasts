package app.ramblepodcast.artwork;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

public final class ArtworkHueTest {
    @Test
    public void vividSubjectWinsOverPaleSkyAndNeutralSurfaces() {
        int[] pixels = new int[320];
        Arrays.fill(pixels, 0, 100, 0xffc81c24);
        Arrays.fill(pixels, 100, 220, 0xff83b1c9);
        Arrays.fill(pixels, 220, 320, 0xffaeaeae);
        Float hue = ArtworkHue.choose(pixels);
        assertNotNull(hue);
        assertTrue(hue <= 20 || hue >= 340);
    }

    @Test
    public void grayscaleOrMissingArtworkHasNoAccent() {
        int[] pixels = new int[128];
        Arrays.fill(pixels, 0, 32, 0xff4b4b4b);
        Arrays.fill(pixels, 32, 64, 0xffdadada);
        Arrays.fill(pixels, 64, 96, 0x00ff0000);
        Arrays.fill(pixels, 96, 128, 0xffffffff);
        assertNull(ArtworkHue.choose(pixels));
        assertNull(ArtworkHue.choose(new int[0]));
    }

    @Test
    public void darkMutedGreenCoverUsesGreenInsteadOfFallback() {
        int[] pixels = new int[1024];
        Arrays.fill(pixels, 0, 900, 0xff181818);
        Arrays.fill(pixels, 900, 996, 0xff344139);
        Arrays.fill(pixels, 996, 1024, 0xff625a66);
        Float hue = ArtworkHue.choose(pixels);
        assertNotNull(hue);
        assertTrue(hue >= 110 && hue <= 165);
    }

    @Test
    public void faintCompressionNoiseDoesNotColourGrayscaleArtwork() {
        int[] pixels = new int[1024];
        Arrays.fill(pixels, 0xff5d5e5c);
        assertNull(ArtworkHue.choose(pixels));
    }
}
