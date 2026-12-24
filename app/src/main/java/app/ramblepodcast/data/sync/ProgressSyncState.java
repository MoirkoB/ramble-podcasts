package app.ramblepodcast.data.sync;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Versioned listening records only. Never serialize feed URLs, titles, downloads or app settings.
 */
public final class ProgressSyncState {
    static final int MAX_ROWS = 8000, MAX_BYTES = 2 * 1024 * 1024;
    private static final Pattern EPISODE = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern DEVICE = Pattern.compile("[0-9a-f]{32}");

    public static final class Entry {
        public final String device;
        public final long time, position, duration;
        public final boolean played;

        public Entry(String device, long time, long position, long duration, boolean played) {
            this.device = device;
            this.time = time;
            this.position = position;
            this.duration = duration;
            this.played = played;
        }

        public boolean newerThan(Entry old) {
            if (old == null) return true;
            if (time != old.time) return time > old.time;
            // Keep established history on first connection before either phone makes a fresh edit.
            if (time == 0) {
                if (played != old.played) return played;
                if (position != old.position) return position > old.position;
            }
            return device.compareTo(old.device) > 0;
        }

        public boolean sameProgress(long position, long duration, boolean played) {
            return this.position == position && this.duration == duration && this.played == played;
        }
    }

    private ProgressSyncState() {}

    public static boolean validDevice(String device) {
        return device != null && DEVICE.matcher(device).matches();
    }

    static void merge(Map<String, Entry> into, Map<String, Entry> from) {
        from.forEach(
                (key, value) -> {
                    if (value.newerThan(into.get(key))) into.put(key, value);
                });
    }

    public static Map<String, Entry> bounded(Map<String, Entry> entries) {
        if (entries.size() <= MAX_ROWS) return new HashMap<>(entries);
        ArrayList<Map.Entry<String, Entry>> order = new ArrayList<>(entries.entrySet());
        order.sort(
                Comparator.<Map.Entry<String, Entry>>comparingLong(pair -> pair.getValue().time)
                        .reversed()
                        .thenComparing(Map.Entry::getKey));
        Map<String, Entry> result = new LinkedHashMap<>();
        for (int i = 0; i < MAX_ROWS; i++)
            result.put(order.get(i).getKey(), order.get(i).getValue());
        return result;
    }

    static byte[] encode(String device, Map<String, Entry> entries) throws IOException {
        if (!validDevice(device)) throw new IOException("Invalid sync device");
        try {
            JSONArray rows = new JSONArray();
            ArrayList<String> keys = new ArrayList<>(bounded(entries).keySet());
            Collections.sort(keys);
            for (String key : keys) {
                Entry entry = Objects.requireNonNull(entries.get(key));
                if (!EPISODE.matcher(key).matches() || !device.equals(entry.device))
                    throw new IOException("Invalid sync row");
                rows.put(
                        new JSONArray()
                                .put(key)
                                .put(entry.time)
                                .put(entry.position)
                                .put(entry.duration)
                                .put(entry.played));
            }
            byte[] data =
                    new JSONObject()
                            .put("version", 1)
                            .put("device", device)
                            .put("rows", rows)
                            .toString()
                            .getBytes(StandardCharsets.UTF_8);
            if (data.length > MAX_BYTES) throw new IOException("Sync state too large");
            return data;
        } catch (JSONException bad) {
            throw new IOException("Invalid sync state", bad);
        }
    }

    static Map<String, Entry> decode(String device, byte[] data, long now) throws IOException {
        if (!validDevice(device) || data.length > MAX_BYTES)
            throw new IOException("Invalid sync file");
        try {
            JSONObject envelope = new JSONObject(new String(data, StandardCharsets.UTF_8));
            if (envelope.getInt("version") != 1 || !device.equals(envelope.getString("device")))
                throw new IOException("Unknown sync format");
            JSONArray rows = envelope.getJSONArray("rows");
            if (rows.length() > MAX_ROWS) throw new IOException("Too many sync entries");
            Map<String, Entry> result = new HashMap<>();
            for (int i = 0; i < rows.length(); i++) {
                JSONArray row = rows.getJSONArray(i);
                String key = row.getString(0);
                if (row.length() != 5 || !EPISODE.matcher(key).matches() || result.containsKey(key))
                    throw new IOException("Invalid sync row");
                long time = row.getLong(1), pos = row.getLong(2), duration = row.getLong(3);
                if (time < 0
                        || time > now + 86400000L
                        || pos < 0
                        || pos > Integer.MAX_VALUE
                        || duration < 0
                        || duration > Integer.MAX_VALUE)
                    throw new IOException("Invalid sync range");
                result.put(key, new Entry(device, time, pos, duration, row.getBoolean(4)));
            }
            return result;
        } catch (JSONException bad) {
            throw new IOException("Invalid sync state", bad);
        }
    }
}
