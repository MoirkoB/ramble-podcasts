package app.ramblepodcast.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;

import app.ramblepodcast.data.abs.AbsClient;
import app.ramblepodcast.data.abs.OfflineBook;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/**
 * Persistent audiobook bundle queue. No bearer credentials pass to Android DownloadManager or disk.
 */
final class AbsDownloads {
    private static final Pattern BOOK_ID = Pattern.compile("abs:[0-9a-f]{64}");
    private static final Pattern GENERATION = Pattern.compile("[0-9a-f-]{36}");

    private final Store store;
    private final Context app;
    private final SharedPreferences records;
    private final File root;
    private final Object workerLock = new Object();
    private final java.util.concurrent.ExecutorService deletes =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    AbsDownloads(Store store, Context app) {
        this.store = store;
        this.app = app;
        records = app.getSharedPreferences("abs_downloads", Context.MODE_PRIVATE);
        File external = app.getExternalFilesDir(null);
        root = new File(external == null ? app.getFilesDir() : external, "audiobooks");
    }

    private JSONObject row(String id) {
        try {
            return new JSONObject(records.getString(id, ""));
        } catch (Exception invalid) {
            return null;
        }
    }

    private List<JSONObject> rows() {
        List<JSONObject> result = new ArrayList<>();
        for (String id : records.getAll().keySet()) {
            JSONObject row = row(id);
            if (row != null) result.add(row);
        }
        return result;
    }

    private File directory(JSONObject row) {
        String id = row.optString("id"), generation = row.optString("generation");
        if (!BOOK_ID.matcher(id).matches() || !GENERATION.matcher(generation).matches())
            throw new IllegalArgumentException();
        return new File(root, id.substring(4) + "-" + generation);
    }

    private boolean same(JSONObject row) {
        JSONObject current = row(row.optString("id"));
        return current != null
                && current.optString("generation").equals(row.optString("generation"))
                && current.optInt("state") == Store.PENDING;
    }

    synchronized boolean hasPending() {
        for (JSONObject row : rows()) if (row.optInt("state") == Store.PENDING) return true;
        return false;
    }

    synchronized boolean enqueue(Feed.Episode ep, String owner) {
        if (owner.isEmpty()) return false;
        int state = state(ep.id);
        if (state == Store.PENDING || state == Store.DOWNLOADED) return true;
        try {
            JSONObject previous = row(ep.id);
            String generation =
                    previous == null
                            ? UUID.randomUUID().toString()
                            : previous.getString("generation");
            JSONObject entry =
                    new JSONObject()
                            .put("id", ep.id)
                            .put("source", owner)
                            .put("remote", ep.originalId)
                            .put("title", ep.title)
                            .put("author", ep.author)
                            .put("date", ep.date)
                            .put("seriesName", ep.seriesName)
                            .put("seriesSequence", ep.seriesSequence)
                            .put("description", ep.description)
                            .put("artwork", ep.artwork)
                            .put("duration", ep.durationMs)
                            .put("size", ep.lengthBytes)
                            .put("generation", generation)
                            .put("state", Store.PENDING)
                            .put("failures", 0);
            if (!records.edit().putString(ep.id, entry.toString()).commit()) return false;
            if (!AbsDownloadJob.schedule(app, store.wifiOnly())) {
                entry.put("state", Store.FAILED)
                        .put("warning", "Couldn’t schedule audiobook download.");
                records.edit().putString(ep.id, entry.toString()).apply();
                return false;
            }
            store.changed(true);
            return true;
        } catch (Exception failure) {
            return false;
        }
    }

    private void update(JSONObject row, int state, String warning, int failures) {
        synchronized (this) {
            if (!same(row)) return; // a cancelled job must not resurrect its record
            try {
                row.put("state", state).put("warning", warning).put("failures", failures);
                records.edit().putString(row.getString("id"), row.toString()).commit();
            } catch (Exception ignored) {
            }
        }
        store.changed(true);
    }

    synchronized OfflineBook book(String id) {
        return readBook(row(id));
    }

    private OfflineBook readBook(JSONObject row) {
        if (row == null) return null;
        try {
            return OfflineBook.read(directory(row));
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    synchronized int state(String id) {
        return stateOf(row(id));
    }

    private int stateOf(JSONObject row) {
        if (row == null) return Store.NONE;
        if (readBook(row) != null) return Store.DOWNLOADED;
        return row.optInt("state") == Store.PENDING ? Store.PENDING : Store.FAILED;
    }

    synchronized long bytes(String id) {
        return bytesOf(row(id));
    }

    private long bytesOf(JSONObject row) {
        OfflineBook book = readBook(row);
        if (book != null) return book.bytes;
        if (row == null) return -1;
        try {
            File[] files = directory(row).listFiles();
            long sum = 0;
            if (files != null)
                for (File file : files) {
                    if (file.isFile()
                            && (file.getName().endsWith(".audio")
                                    || file.getName().endsWith(".part"))) sum += file.length();
                }
            return sum;
        } catch (RuntimeException invalid) {
            return -1;
        }
    }

    synchronized Float downloadProgress(String id) {
        JSONObject row = row(id);
        if (row == null || row.optInt("state") != Store.PENDING) return null;
        return DownloadProgress.fraction(bytesOf(row), row.optLong("audioBytes", -1));
    }

    synchronized String warning(String id) {
        JSONObject row = row(id);
        if (row == null) return "";
        if (row.optInt("state") == Store.DOWNLOADED && readBook(row) == null)
            return "Audiobook files are missing. Tap to download again.";
        return row.optString("warning", "");
    }

    synchronized Map<String, Integer> states() {
        Map<String, Integer> result = new HashMap<>();
        for (JSONObject row : rows()) result.put(row.optString("id"), stateOf(row));
        return result;
    }

    // Snapshot while under the downloads monitor; call Store only after releasing it.
    List<Store.SavedEpisode> saved() {
        List<Store.SavedEpisode> result = new ArrayList<>();
        for (JSONObject row : rows()) {
            String id = row.optString("id");
            int state = state(id);
            if (state == Store.NONE) continue;
            String detail = warning(id);
            if (detail.isEmpty() && state == Store.PENDING)
                detail = "Downloading or waiting for Wi-Fi";
            if (detail.isEmpty() && state == Store.FAILED)
                detail = "Download incomplete. Retry from the audiobook.";
            result.add(
                    new Store.SavedEpisode(
                            id,
                            row.optString("title"),
                            store.subscriptionName(row.optString("source")),
                            bytes(id),
                            detail));
        }
        return result;
    }

    synchronized Feed withDownloads(Feed live, String source) {
        List<Feed.Episode> episodes = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (live != null) {
            episodes.addAll(live.episodes);
            for (Feed.Episode ep : live.episodes) seen.add(ep.id);
        }
        for (JSONObject row : rows()) {
            String id = row.optString("id");
            if (!row.optString("source").equals(source)
                    || seen.contains(id)
                    || stateOf(row) != Store.DOWNLOADED) continue;
            try {
                String art = row.optString("artwork");
                episodes.add(
                        new Feed.Episode(
                                id,
                                row.optString("title"),
                                row.optString("description"),
                                art,
                                "",
                                "",
                                row.optString("date", ""),
                                row.getLong("duration"),
                                row.optLong("size", -1),
                                Collections.emptyList(),
                                Collections.singletonList(art),
                                row.getString("remote"),
                                row.optString("author"),
                                row.optString("seriesName", ""),
                                row.optString("seriesSequence", "")));
            } catch (Exception ignored) {
            }
        }
        return episodes.isEmpty() && live == null
                ? null
                : new Feed(live == null ? "Audiobookshelf" : live.title, "", episodes);
    }

    /** Cancel/remove only this app-owned generation. No server media is deleted. */
    void remove(String id) {
        JSONObject previous;
        synchronized (this) {
            previous = row(id);
            if (previous == null || !records.edit().remove(id).commit()) return;
        }
        deletes.execute(
                () -> {
                    try {
                        deleteTree(directory(previous));
                    } catch (RuntimeException ignored) {
                    }
                });
        store.refreshDownloadCatalog();
    }

    void cancelSource(String source) {
        for (JSONObject row : rows()) {
            if (row.optString("source").equals(source)
                    && state(row.optString("id")) != Store.DOWNLOADED) remove(row.optString("id"));
        }
    }

    private static void deleteTree(File directory) {
        if (java.nio.file.Files.isSymbolicLink(directory.toPath())) {
            directory.delete();
            return;
        }
        File[] children = directory.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        directory.delete();
    }

    private boolean networkAllowed() {
        ConnectivityManager manager = app.getSystemService(ConnectivityManager.class);
        return manager != null
                && manager.getActiveNetwork() != null
                && (!store.wifiOnly() || !manager.isActiveNetworkMetered());
    }

    boolean run(BooleanSupplier jobActive) {
        synchronized (
                workerLock) { // a stopped Android job and its replacement cannot write concurrently
            for (JSONObject entry : rows()) {
                if (!jobActive.getAsBoolean() || !networkAllowed()) return hasPending();
                if (entry.optInt("state") != Store.PENDING || !same(entry)) continue;
                String id = entry.optString("id");
                // Android's job constraint stops the token on network changes. Recheck
                // the network and generation at most 100 ms apart during a transfer;
                // doing binder calls and parsing the record on every socket read is costly.
                DownloadGate active =
                        new DownloadGate(jobActive, () -> networkAllowed() && same(entry));
                File directory;
                try {
                    directory = directory(entry);
                } catch (RuntimeException invalid) {
                    update(entry, Store.FAILED, "Invalid audiobook download record.", 3);
                    continue;
                }
                try {
                    if (book(id) == null) {
                        AbsClient client = store.absDownloadClient(entry.getString("source"));
                        if (!client.canDownload()) {
                            update(
                                    entry,
                                    Store.FAILED,
                                    "Your Audiobookshelf account cannot download books.",
                                    0);
                            continue;
                        }
                        if (!active.checkNow()) continue;
                        JSONObject media = client.detail(entry.getString("remote"));
                        List<AbsClient.Track> tracks = client.tracks(media);
                        if (!active.checkNow()) continue;
                        JSONObject plan = OfflineBook.plan(tracks);
                        File previousPlan = new File(directory, "plan.json");
                        String expected = plan.toString();
                        if (!previousPlan.isFile()
                                || previousPlan.length() > 8L * 1024 * 1024
                                || !expected.equals(
                                        new String(
                                                Files.readAllBytes(previousPlan.toPath()),
                                                StandardCharsets.UTF_8))) {
                            deleteTree(directory);
                        }
                        if (!active.checkNow()) continue;
                        if (!directory.isDirectory() && !directory.mkdirs())
                            throw new IOException("Cannot create audiobook folder.");
                        OfflineBook.atomicJson(previousPlan, plan);
                        // Use the verified audio-track plan, not the library item's size
                        // (which may include non-audio files).
                        long totalAudioBytes = 0;
                        for (AbsClient.Track track : tracks) {
                            if (track.size <= 0 || Long.MAX_VALUE - totalAudioBytes < track.size) {
                                totalAudioBytes = -1;
                                break;
                            }
                            totalAudioBytes += track.size;
                        }
                        synchronized (this) {
                            if (!same(entry)) continue;
                            entry.put("audioBytes", totalAudioBytes);
                            records.edit().putString(id, entry.toString()).apply();
                        }

                        long remaining = 0;
                        for (int i = 0; i < tracks.size(); i++) {
                            File complete = OfflineBook.trackFile(directory, i);
                            long size = tracks.get(i).size;
                            if (!complete.isFile()
                                    && size > 0
                                    && Long.MAX_VALUE - remaining >= size)
                                remaining +=
                                        Math.max(
                                                0,
                                                size
                                                        - new File(complete.getPath() + ".part")
                                                                .length());
                        }
                        long free = directory.getUsableSpace();
                        if (free > 0 && remaining > free) {
                            update(
                                    entry,
                                    Store.FAILED,
                                    "Not enough storage for this audiobook.",
                                    0);
                            continue;
                        }
                        File cover = new File(directory, "cover");
                        // Cover retrieval is best-effort and happens before audio so losing
                        // connectivity immediately after the final file cannot block offline
                        // playback.
                        try {
                            if (!cover.isFile()) {
                                byte[] image = client.cover(entry.getString("remote"));
                                android.graphics.BitmapFactory.Options bounds =
                                        new android.graphics.BitmapFactory.Options();
                                bounds.inJustDecodeBounds = true;
                                android.graphics.BitmapFactory.decodeByteArray(
                                        image, 0, image.length, bounds);
                                if (bounds.outWidth > 0 && bounds.outHeight > 0)
                                    Files.write(cover.toPath(), image);
                            }
                        } catch (Exception ignored) {
                            // A missing cover does not invalidate audio.
                        }
                        for (int i = 0; i < tracks.size(); i++) {
                            if (!active.checkNow())
                                throw new InterruptedIOException("Download paused.");
                            File file = OfflineBook.trackFile(directory, i);
                            client.downloadTrack(
                                    tracks.get(i),
                                    new File(file.getPath() + ".part"),
                                    file,
                                    active);
                        }
                        // All file lengths are verified. Commit even if a network constraint
                        // changed after the final byte; explicit cancellation still invalidates it.
                        synchronized (this) {
                            if (!same(entry)) continue;
                            OfflineBook.commit(directory, tracks, media.optJSONArray("chapters"));
                        }
                    }
                    update(entry, Store.DOWNLOADED, "", 0);
                    store.refreshDownloadCatalog();
                } catch (Exception failure) {
                    if (!same(entry)) {
                        deleteTree(directory);
                        continue;
                    }
                    if (!active.checkNow()) continue;
                    if (failure instanceof AbsClient.HttpError) {
                        int code = ((AbsClient.HttpError) failure).status;
                        if (code == 401 || code == 403 || code == 404) {
                            update(
                                    entry,
                                    Store.FAILED,
                                    "Audiobookshelf refused the download. Check account access and"
                                            + " retry.",
                                    0);
                            continue;
                        }
                    }
                    boolean offline =
                            failure instanceof ConnectException
                                    || failure instanceof SocketTimeoutException
                                    || failure instanceof UnknownHostException
                                    || failure instanceof InterruptedIOException;
                    int failures = entry.optInt("failures", 0) + (offline ? 0 : 1);
                    update(
                            entry,
                            failures >= 3 ? Store.FAILED : Store.PENDING,
                            failures >= 3
                                    ? "Couldn’t finish downloading. Tap to retry."
                                    : "Waiting to retry download.",
                            failures);
                } finally {
                    JSONObject latest = row(id);
                    if (latest == null
                            || !latest.optString("generation")
                                    .equals(entry.optString("generation"))) {
                        deleteTree(directory);
                    }
                }
            }
            return hasPending();
        }
    }
}
