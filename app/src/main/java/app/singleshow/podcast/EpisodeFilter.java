package app.singleshow.podcast;

/** Persisted values used in the list, backups and autoplay. Keep the numbers stable. */
final class EpisodeFilter {
    static final int ALL = 0;
    static final int UNPLAYED = 1;
    static final int PLAYED = 2;
    private static final int LEGACY_IN_PROGRESS = 3;

    private EpisodeFilter() {}

    static int normalize(int status) {
        if (status == LEGACY_IN_PROGRESS) return UNPLAYED;
        return status >= ALL && status <= PLAYED ? status : ALL;
    }
}
