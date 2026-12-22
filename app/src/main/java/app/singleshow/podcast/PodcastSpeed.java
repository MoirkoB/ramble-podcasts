package app.singleshow.podcast;

import java.util.Map;
import java.util.regex.Pattern;

/** Playback preferences follow the stable subscription key, never the active filter or alias. */
final class PodcastSpeed {
    static final String LEGACY_KEY = "speed";
    static final float DEFAULT = 1f;
    private static final Pattern KEY = Pattern.compile("speed:[0-9a-f]{64}");

    private PodcastSpeed() {}

    static String key(String subscriptionKey) {
        return "speed:" + subscriptionKey;
    }

    static boolean accepts(String key) {
        return LEGACY_KEY.equals(key) || KEY.matcher(key).matches();
    }

    static boolean valid(float speed) {
        return Float.isFinite(speed) && speed >= .5f && speed <= 3f;
    }

    static Float read(Object value) {
        if (!(value instanceof Number)) return null;
        float speed = ((Number) value).floatValue();
        return valid(speed) ? speed : null;
    }

    static float restored(Map<String, ?> fields, String subscriptionKey) {
        Float own = read(fields.get(key(subscriptionKey)));
        if (own != null) return own;
        Float legacy = read(fields.get(LEGACY_KEY));
        return legacy == null ? DEFAULT : legacy;
    }
}
