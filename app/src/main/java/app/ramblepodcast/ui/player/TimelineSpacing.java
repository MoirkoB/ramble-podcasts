package app.ramblepodcast.ui.player;

final class TimelineSpacing {
    private TimelineSpacing() {}

    // Spend at most 12% of the average chapter width on each separator, down to one pixel.
    static float gap(float width, float density, int markers) {
        if (markers <= 0 || width <= 0) return 0f;
        return Math.max(1f, Math.min(3f * density, .12f * width / (markers + 1f)));
    }
}
