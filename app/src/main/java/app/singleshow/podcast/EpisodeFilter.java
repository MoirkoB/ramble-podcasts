package app.singleshow.podcast;

final class EpisodeFilter {
    private EpisodeFilter() {}

    static int normalize(int status) {
        if (status == 3) return 1; // The former In progress filter is now Unplayed.
        return status >= 0 && status <= 2 ? status : 0;
    }
}
