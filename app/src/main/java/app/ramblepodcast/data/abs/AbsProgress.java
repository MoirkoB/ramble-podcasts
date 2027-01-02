package app.ramblepodcast.data.abs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

/** Resume-marker synchronization. No invented playback sessions or listening statistics. */
public final class AbsProgress {
    private AbsProgress() {}

    private static final long POSITION_TOLERANCE_MS = 100;

    public static boolean localWins(long localChangedAt, long seenServerUpdate, long serverUpdate) {
        return localWins(localChangedAt, seenServerUpdate, 0, serverUpdate);
    }

    /** A recorded in-flight timestamp is our own write, not a newer event on another device. */
    public static boolean localWins(
            long localChangedAt, long seenServerUpdate, long attempt, long serverUpdate) {
        return localChangedAt > 0
                && (serverUpdate <= seenServerUpdate
                        || localChangedAt >= serverUpdate
                        || (attempt > 0 && serverUpdate == attempt));
    }

    public static long writeTime(long localChangedAt, long serverUpdate, long previousAttempt) {
        long prior = Math.max(serverUpdate, previousAttempt);
        return Math.max(localChangedAt, prior == Long.MAX_VALUE ? prior : prior + 1);
    }

    public static long duration(long measured, long catalog) {
        return measured > 0 ? measured : Math.max(0, catalog);
    }

    public static long position(long position, long duration) {
        return Math.max(0, duration > 0 ? Math.min(position, duration) : position);
    }

    public static boolean startsReplay(
            boolean audiobook, boolean finished, long position, long duration) {
        return audiobook && finished && duration > 0 && position >= 0 && position < duration;
    }

    private static double fraction(long position, long duration) {
        return duration > 0 ? Math.min(1d, (double) position / duration) : 0d;
    }

    /**
     * ABS treats isFinished as an explicit completion/reset operation. Omit it for normal progress.
     */
    public static JSONObject payload(
            long position, long duration, boolean finished, JSONObject remote, long writeTime)
            throws Exception {
        position = position(position, duration);
        double fraction = fraction(position, duration);
        JSONObject body =
                new JSONObject()
                        .put("currentTime", position / 1000d)
                        .put("duration", duration / 1000d)
                        .put("progress", finished ? 1d : fraction);
        if (finished) body.put("isFinished", true);
        else if (position == 0 && remote.optBoolean("isFinished", false))
            body.put("isFinished", false);
        else if (remote.has("progress")
                && !fractionMatches(remote, position, duration)
                && Double.isFinite(remote.optDouble("currentTime", Double.NaN))
                && Math.abs(remote.optDouble("currentTime") - position / 1000d) < 0.000001
                && Math.abs(remote.optDouble("duration", -1) - duration / 1000d) < 0.000001) {
            // ABS 2.30+ compares incoming fraction against the computed currentTime/duration,
            // not the old serialized fraction. If a previous client left its cached fraction stale,
            // the next representable number forces a cache refresh without changing the position.
            double repair = fraction >= 1d ? Math.nextDown(1d) : Math.nextUp(fraction);
            body.put("progress", repair);
        }
        if (writeTime > 0) body.put("lastUpdate", writeTime);
        return body;
    }

    private static boolean fractionMatches(JSONObject remote, long position, long duration) {
        double got = remote.optDouble("progress", Double.NaN);
        return Double.isFinite(got)
                && got >= 0d
                && got <= 1d
                && Math.abs(got - fraction(position, duration))
                        <= Math.max(
                                1e-6,
                                duration > 0 ? (double) POSITION_TOLERANCE_MS / duration : 1e-6);
    }

    /** Only remove a pending write after the actual remote state confirms it. */
    public static boolean acknowledged(
            JSONObject remote, long position, long duration, boolean finished) {
        if (!validRemote(remote) || remote.length() == 0) return false;
        if (finished) return remote.optBoolean("isFinished", false);
        position = position(position, duration);
        double remoteSeconds = remote.optDouble("currentTime", Double.NaN);
        if (Math.abs(remoteSeconds * 1000d - position) > POSITION_TOLERANCE_MS) return false;
        if (remote.optBoolean("isFinished", false)) {
            // The server may mark the last 10 seconds as finished automatically.
            return duration > 0 && position > 0 && duration - position < 10000;
        }
        return fractionMatches(remote, position, duration);
    }

    /**
     * Index one account response. A missing book means no progress only when all rows can be
     * identified. Keep usable rows from partial snapshots and skip ambiguous duplicates.
     */
    public static final class Snapshot {
        private final Map<String, JSONObject> books = new HashMap<>();
        private final JSONObject missing = new JSONObject();
        private boolean complete = true;

        public Snapshot(JSONArray progress) {
            for (int i = 0; i < progress.length(); i++) {
                JSONObject row = progress.optJSONObject(i);
                if (row != null && !row.isNull("episodeId")) continue;
                Object key = row == null ? null : row.opt("libraryItemId");
                if (!(key instanceof String) || !AbsClient.validId((String) key)) {
                    complete = false;
                    continue;
                }
                String id = (String) key;
                books.put(id, books.containsKey(id) ? null : row);
            }
        }

        /** Read-only. Null preserves the local marker, an empty object confirms no marker. */
        public JSONObject forBook(String id) {
            return books.getOrDefault(id, complete ? missing : null);
        }
    }

    private static boolean validCompletionFlag(Object flag) {
        if (flag instanceof Boolean) return true;
        if (!(flag instanceof String)) return false;
        String value = (String) flag;
        return "true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value);
    }

    /**
     * Validate incoming position so a malformed response cannot reset existing listening history.
     */
    public static boolean validRemote(JSONObject remote) {
        if (remote == null) return false;
        if (remote.length() == 0) return true; // confirmed no media-progress entry
        double time = remote.optDouble("currentTime", Double.NaN);
        return Double.isFinite(time)
                && time >= 0
                && time < 315360000
                && validCompletionFlag(remote.opt("isFinished"));
    }
}
