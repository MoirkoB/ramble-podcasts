package app.ramblepodcast.ui.player;

public final class PlayerDragRule {
    private PlayerDragRule() {}

    static float advance(float fraction, float deltaPx, float travelPx) {
        if (!Float.isFinite(fraction)) return 0f;
        if (!Float.isFinite(deltaPx) || !Float.isFinite(travelPx) || travelPx <= 0f)
            return fraction;
        return Math.max(0f, Math.min(1f, fraction - deltaPx / travelPx));
    }

    public static boolean shouldOpen(
            float fraction, float velocity, float travelPx, float density) {
        if (!Float.isFinite(fraction)
                || !Float.isFinite(travelPx)
                || travelPx <= 0f
                || !Float.isFinite(density)
                || density <= 0f) return false;
        float distance = Math.max(0f, Math.min(1f, fraction)) * travelPx;
        float fling = 700f * density;
        if (velocity >= fling) return false;
        if (velocity <= -fling && distance >= Math.min(14f * density, travelPx * .25f)) return true;
        return distance >= Math.min(44f * density, travelPx * .5f);
    }

    static boolean shouldCollapse(float fraction, float velocity, float travelPx, float density) {
        return shouldOpen(1f - fraction, -velocity, travelPx, density);
    }
}
