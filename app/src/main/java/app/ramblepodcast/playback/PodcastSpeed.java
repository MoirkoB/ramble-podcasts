package app.ramblepodcast.playback;

import java.util.Map;
import java.util.regex.Pattern;

/** Playback preferences follow the stable subscription key, never the active filter or alias. */
public final class PodcastSpeed {
    public static final String LEGACY_KEY = "speed";
    public static final float DEFAULT = 1f;
    private static final float[] PRESETS = {1f, 1.25f, 1.5f, 1.75f, 2f};

    public static float[] presets() {
        return PRESETS.clone();
    }

    private static final Pattern KEY = Pattern.compile("speed:[0-9a-f]{64}");

    private PodcastSpeed() {}

    public static String key(String subscriptionKey) {
        return "speed:" + subscriptionKey;
    }

    public static boolean accepts(String key) {
        return LEGACY_KEY.equals(key) || KEY.matcher(key).matches();
    }

    public static boolean valid(float speed) {
        return Float.isFinite(speed) && speed >= .5f && speed <= 3f;
    }

    public static Float read(Object value) {
        if (!(value instanceof Number)) return null;
        float speed = ((Number) value).floatValue();
        return valid(speed) ? speed : null;
    }

    public static float restored(Map<String, ?> fields, String subscriptionKey) {
        Float own = read(fields.get(key(subscriptionKey)));
        if (own != null) return own;
        Float legacy = read(fields.get(LEGACY_KEY));
        return legacy == null ? DEFAULT : legacy;
    }
}
