package app.ramblepodcast.data.abs;

/**
 * Progress conflict policy: keep a pending local write if the server is unchanged or older. A newer
 * server event wins, including backwards seeks and explicit completion resets.
 */
public final class AbsProgress {
    private AbsProgress() {}

    public static boolean localWins(long localChangedAt, long seenServerUpdate, long serverUpdate) {
        return localChangedAt > 0
                && (serverUpdate <= seenServerUpdate || localChangedAt >= serverUpdate);
    }
}
