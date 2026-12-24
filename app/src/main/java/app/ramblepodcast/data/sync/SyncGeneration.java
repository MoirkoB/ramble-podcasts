package app.ramblepodcast.data.sync;

/** Serializes connection changes with the commits of their asynchronous results. */
final class SyncGeneration {
    private volatile long generation;

    synchronized long next() {
        return ++generation;
    }

    long current() {
        return generation;
    }

    boolean isCurrent(long attempt) {
        return generation == attempt;
    }

    synchronized void invalidate(Runnable clear) {
        generation++;
        clear.run();
    }

    synchronized boolean commitIfCurrent(long attempt, Runnable commit) {
        if (!isCurrent(attempt)) return false;
        commit.run();
        return true;
    }
}
