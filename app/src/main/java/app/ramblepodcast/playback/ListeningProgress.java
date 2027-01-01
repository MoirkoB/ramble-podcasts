package app.ramblepodcast.playback;

public final class ListeningProgress {
    private ListeningProgress() {}

    public static boolean inProgress(long position, boolean finished) {
        return position > 0 && !finished;
    }

    /** Whole-item percentage, or -1 if duration is not known. */
    public static int percentage(long position, long duration, boolean finished) {
        if (finished) return 100;
        if (duration <= 0) return -1;
        if (position >= duration) return 100;
        return Math.min(99, (int) (Math.max(0, position) * 100.0 / duration));
    }

    /** Tenths of a whole-item percentage; -1 when duration is unknown. */
    public static int percentageTenths(long position, long duration, boolean finished) {
        if (finished) return 1000;
        if (duration <= 0) return -1;
        if (position >= duration) return 1000;
        return Math.min(999, (int) (Math.max(0, position) * 1000.0 / duration));
    }

    /** Wall-clock time left at the current speed. Media positions and duration stay unscaled. */
    public static long remainingAtSpeed(long duration, long mediaPosition, float speed) {
        long remaining = Math.max(0, Math.max(0, duration) - Math.max(0, mediaPosition));
        if (!Float.isFinite(speed) || speed <= 0f || speed == 1f) return remaining;
        return Math.round(remaining / (double) speed);
    }

    public static float fraction(long position, long duration, long elapsed, float speed) {
        if (duration <= 0) return 0f;
        double advance =
                Float.isFinite(speed) && speed > 0 ? Math.max(0, elapsed) * (double) speed : 0;
        return (float) Math.max(0, Math.min(1, (Math.max(0, position) + advance) / duration));
    }
}
