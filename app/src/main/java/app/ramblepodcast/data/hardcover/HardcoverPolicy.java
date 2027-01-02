package app.ramblepodcast.data.hardcover;

/** Avoid changing the wrong title, an older reading session, or a finished read. */
final class HardcoverPolicy {
    enum Action {
        REMATCH,
        ACKNOWLEDGE,
        UPDATE
    }

    private HardcoverPolicy() {}

    static boolean mayAutoLink(HardcoverApi.Read read, int percent, boolean alreadyLinked) {
        return read != null
                && read.eligible()
                && percent >= 0
                && percent <= 100
                && !alreadyLinked
                && read.percent <= percent;
    }

    static Action action(
            HardcoverApi.Read read,
            int libraryId,
            int readId,
            int percent,
            boolean firstAutomaticWrite) {
        if (read == null
                || read.libraryId != libraryId
                || read.readId != readId
                || percent < 0
                || percent > 100) return Action.REMATCH;
        if (read.finished) return percent == 100 ? Action.ACKNOWLEDGE : Action.REMATCH;
        if (!read.eligible()) return Action.REMATCH;
        // A match from the library list may be stale by the time the live read arrives.
        if (firstAutomaticWrite && read.percent > percent) return Action.REMATCH;
        return read.percent == percent ? Action.ACKNOWLEDGE : Action.UPDATE;
    }
}
