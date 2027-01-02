package app.ramblepodcast.data;

/** The setting applies only to positively finished items not in use by playback. */
final class FinishedDownloads {
    private FinishedDownloads() {}

    static boolean eligible(
            boolean enabled,
            boolean finished,
            String id,
            String syncProtected,
            String downloadProtected) {
        return enabled
                && finished
                && id != null
                && !id.isEmpty()
                && !id.equals(syncProtected)
                && !id.equals(downloadProtected);
    }
}
