package app.ramblepodcast.playback;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CarPlaybackSpeedTest {
    @Test
    public void presetsAdvanceAndWrap() {
        assertEquals(1f, CarPlaybackSpeed.next(.75f), 0f);
        assertEquals(1.25f, CarPlaybackSpeed.next(1.1f), 0f);
        assertEquals(1.75f, CarPlaybackSpeed.next(1.5f), 0f);
        assertEquals(1f, CarPlaybackSpeed.next(2f), 0f);
        assertArrayEquals(new float[] {1f, 1.25f, 1.5f, 1.75f, 2f}, PodcastSpeed.presets(), 0f);
    }

    @Test
    public void iconAndLabelCoverPhoneSpeedSteps() {
        assertEquals(0, CarPlaybackSpeed.iconIndex(.5f));
        assertEquals(12, CarPlaybackSpeed.iconIndex(1.1f));
        assertEquals(13, CarPlaybackSpeed.iconIndex(1.15f));
        assertEquals(50, CarPlaybackSpeed.iconIndex(3f));
        assertEquals("1×", CarPlaybackSpeed.label(1f));
        assertEquals("1.1×", CarPlaybackSpeed.label(1.1f));
        assertEquals("1.05×", CarPlaybackSpeed.label(1.05f));
        assertEquals("1.75×", CarPlaybackSpeed.label(1.75f));
        assertEquals("1×", CarPlaybackSpeed.label(Float.NaN));
    }
}
