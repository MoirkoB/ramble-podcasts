package app.ramblepodcast.data.update;

/** Minimum foreground-check intervals for the public release endpoint. */
public final class UpdateCheckPolicy {
    private static final long HOUR = 60L * 60 * 1000;

    public enum Frequency {
        HOURLY("Hourly", HOUR),
        DAILY("Daily", 24 * HOUR),
        WEEKLY("Weekly", 7 * 24 * HOUR),
        MONTHLY("Monthly", 30 * 24 * HOUR);

        public final String label;
        public final long intervalMillis;

        Frequency(String label, long intervalMillis) {
            this.label = label;
            this.intervalMillis = intervalMillis;
        }

        public static Frequency fromPreference(String name) {
            if (name != null) {
                try {
                    return valueOf(name);
                } catch (IllegalArgumentException ignored) {
                    // Older or unknown values retain the original daily default.
                }
            }
            return DAILY;
        }
    }

    private UpdateCheckPolicy() {}

    public static boolean shouldCheck(
            boolean manual, boolean automatic, Frequency frequency, long lastCheck, long now) {
        if (manual) return true;
        if (!automatic) return false;
        // An absent timestamp or a clock rollback must not prevent future checks indefinitely.
        return lastCheck <= 0 || now < lastCheck || now - lastCheck >= frequency.intervalMillis;
    }
}
