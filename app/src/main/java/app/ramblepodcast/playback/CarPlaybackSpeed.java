package app.ramblepodcast.playback;

/** Preset cycle and display shared by the Android Auto action and its resource strip. */
final class CarPlaybackSpeed {
    private static final float[] PRESETS = {0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
    private static final int LOWEST = 50;
    private static final int STEP = 5;

    private CarPlaybackSpeed() {}

    static float next(float current) {
        for (float preset : PRESETS) {
            if (preset > current + 0.001f) return preset;
        }
        return PRESETS[0];
    }

    static int iconIndex(float speed) {
        return (displayHundredths(speed) - LOWEST) / STEP;
    }

    static String label(float speed) {
        int value = displayHundredths(speed);
        int decimal = value % 100;
        String suffix =
                decimal == 0
                        ? ""
                        : "."
                                + (decimal % 10 == 0
                                        ? Integer.toString(decimal / 10)
                                        : (decimal < 10 ? "0" : "") + decimal);
        return (value / 100) + suffix + "×";
    }

    private static int displayHundredths(float speed) {
        float safe = PodcastSpeed.valid(speed) ? speed : PodcastSpeed.DEFAULT;
        return Math.round(safe * (100 / STEP)) * STEP;
    }
}
