package app.ramblepodcast.data;

import static app.ramblepodcast.data.PodcastHttp.isSafe;
import static app.ramblepodcast.data.StableIds.hash;
import static app.ramblepodcast.data.Store.DOWNLOADED;
import static app.ramblepodcast.data.Store.FAILED;
import static app.ramblepodcast.data.Store.NONE;
import static app.ramblepodcast.data.Store.PENDING;

import android.app.DownloadManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import app.ramblepodcast.R;
import app.ramblepodcast.data.Store.SavedEpisode;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

/**
 * Coordinates DownloadManager, staging files and user-selected document trees. State transitions
 * share the Store monitor with catalog changes. Copying, verifying and probing redirects run
 * outside it and must recheck the row before committing.
 */
final class EpisodeDownloads {
    private final Store store;
    private final Context app;
    private final SharedPreferences preferences;
    private final File downloads;
    private final DownloadManager downloadManager;
    private static final String DOWNLOAD_KEY = "download:";
    private static final String APP_FOLDER = "App storage";
    private static final String FOLDER_KEY = "downloadFolder";
    private static final String LABEL_KEY = "downloadFolderLabel";
    private static final String FILE_KEY = "document:";
    private static final String SIZE_KEY = "documentSize:";
    private static final String TREE_KEY = "documentTree:";
    private static final String TARGET_KEY = "downloadTarget:";
    private static final String CANDIDATE_KEY = "downloadPartial:";
    private static final String REDIRECT_KEY = "downloadRedirect:";
    private static final String REDIRECTED_KEY = "downloadRedirected:";
    private static final String WARNING_KEY = "downloadWarning:";
    private static final String FALLBACK_WARNING =
            "Saved in app storage instead. The selected folder couldn’t be written to.";
    private static final String ACCESS_WARNING =
            "Download folder access was lost. Select the same folder again to restore access.";
    private final ExecutorService documentDeletes = Executors.newSingleThreadExecutor();
    private final Set<String> deletingDocuments = ConcurrentHashMap.newKeySet();

    EpisodeDownloads(Store store, Context app, SharedPreferences preferences) {
        this.store = store;
        this.app = app;
        this.preferences = preferences;
        downloads = new File(app.getExternalFilesDir(null), "episodes");
        downloadManager = (DownloadManager) app.getSystemService(Context.DOWNLOAD_SERVICE);
    }

    void resumePendingJobs() {
        for (String key : preferences.getAll().keySet()) {
            if (key.startsWith(TARGET_KEY)) {
                DownloadPlacementJob.schedule(app);
                break;
            }
        }
        rescheduleRedirects();
    }

    String downloadFolderLabel() {
        return preferences.getString(LABEL_KEY, APP_FOLDER);
    }

    String downloadWarning(String id) {
        String tree = preferences.getString(TREE_KEY + id, "");
        if (!tree.isEmpty() && !treePermissions(tree, false)) return ACCESS_WARNING;
        return preferences.getString(WARNING_KEY + id, "");
    }

    String downloadIssue(String id) {
        String warning = downloadWarning(id);
        if (!warning.isEmpty()) return warning;
        long row = preferences.getLong(DOWNLOAD_KEY + id, -1);
        return redirectFailed(row) && preferences.getLong(REDIRECT_KEY + id, -2) != row
                ? "The audio link redirected too many times. Tap to retry."
                : "";
    }

    void setDownloadFolder(Uri tree, int grantFlags) throws IOException {
        synchronized (store) {
            if (tree == null) {
                boolean saved = preferences.edit().remove(FOLDER_KEY).remove(LABEL_KEY).commit();
                if (!saved) throw new IOException("Couldn’t save the download folder.");
                store.changed(false);
                return;
            }
            if (!"content".equals(tree.getScheme()) || !DocumentsContract.isTreeUri(tree))
                throw new IOException("Choose a folder from Android’s file picker.");
            final int needed =
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
            ContentResolver resolver = app.getContentResolver();
            try {
                PersistedFolderGrant.select(
                        needed,
                        grantFlags,
                        () -> persistedTreeAccess(resolver, tree),
                        flags -> resolver.takePersistableUriPermission(tree, flags),
                        flags -> resolver.releasePersistableUriPermission(tree, flags),
                        () -> saveDownloadFolder(resolver, tree));
            } catch (IllegalArgumentException | SecurityException e) {
                throw new IOException("Android couldn’t retain access to that folder.");
            }
            store.changed(true);
        }
    }

    private void saveDownloadFolder(ContentResolver resolver, Uri tree) throws IOException {
        Uri folder = rootDocument(tree);
        String label;
        try (Cursor cursor =
                resolver.query(
                        folder,
                        new String[] {
                            Document.COLUMN_DISPLAY_NAME,
                            Document.COLUMN_MIME_TYPE,
                            Document.COLUMN_FLAGS
                        },
                        null,
                        null,
                        null)) {
            if (cursor == null
                    || !cursor.moveToFirst()
                    || !Document.MIME_TYPE_DIR.equals(cursor.getString(1))
                    || (cursor.getInt(2) & Document.FLAG_DIR_SUPPORTS_CREATE) == 0) {
                throw new IOException("Android can’t save files in that folder.");
            }
            label = cursor.isNull(0) ? "" : cursor.getString(0).trim();
        }
        String previousFolder = preferences.getString(FOLDER_KEY, null);
        String previousLabel = preferences.getString(LABEL_KEY, null);
        boolean saved =
                preferences
                        .edit()
                        .putString(FOLDER_KEY, tree.toString())
                        .putString(LABEL_KEY, label.isEmpty() ? "Chosen folder" : label)
                        .commit();
        if (!saved) {
            // A failed commit can still have changed SharedPreferences in memory.
            preferences
                    .edit()
                    .putString(FOLDER_KEY, previousFolder)
                    .putString(LABEL_KEY, previousLabel)
                    .apply();
            throw new IOException("Couldn’t save the download folder.");
        }
    }

    private static int persistedTreeAccess(ContentResolver resolver, Uri tree) {
        int access = 0;
        for (UriPermission grant : resolver.getPersistedUriPermissions()) {
            if (!tree.equals(grant.getUri())) continue;
            if (grant.isReadPermission()) access |= Intent.FLAG_GRANT_READ_URI_PERMISSION;
            if (grant.isWritePermission()) access |= Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        }
        return access;
    }

    private Set<String> readableTrees() {
        Set<String> permitted = new HashSet<>();
        try {
            for (UriPermission grant : app.getContentResolver().getPersistedUriPermissions()) {
                if (grant.isReadPermission()) permitted.add(grant.getUri().toString());
            }
        } catch (RuntimeException ignored) {
        }
        return permitted;
    }

    private boolean treePermissions(String uri, boolean requireWrite) {
        try {
            for (UriPermission grant : app.getContentResolver().getPersistedUriPermissions()) {
                if (grant.getUri().toString().equals(uri)
                        && grant.isReadPermission()
                        && (!requireWrite || grant.isWritePermission())) return true;
            }
        } catch (RuntimeException ignored) {
        }
        return false;
    }

    private static Uri rootDocument(Uri tree) {
        return DocumentsContract.buildDocumentUriUsingTree(
                tree, DocumentsContract.getTreeDocumentId(tree));
    }

    private int managerStatus(long row) {
        if (row < 0) return 0;
        try (Cursor cursor =
                downloadManager.query(new DownloadManager.Query().setFilterById(row))) {
            return cursor != null && cursor.moveToFirst()
                    ? cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private boolean redirectFailed(long row) {
        if (row < 0) return false;
        try (Cursor cursor =
                downloadManager.query(new DownloadManager.Query().setFilterById(row))) {
            return cursor != null
                    && cursor.moveToFirst()
                    && cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                            == DownloadManager.STATUS_FAILED
                    && cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                            == DownloadManager.ERROR_TOO_MANY_REDIRECTS;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    int downloadState(String id) {
        String document = preferences.getString(FILE_KEY + id, "");
        if (!document.isEmpty())
            return treePermissions(preferences.getString(TREE_KEY + id, ""), false)
                    ? DOWNLOADED
                    : FAILED;
        String target = preferences.getString(TARGET_KEY + id, "");
        long row = preferences.getLong(DOWNLOAD_KEY + id, -1);
        if (row >= 0 && preferences.getLong(REDIRECT_KEY + id, -2) == row) return PENDING;
        int status = managerStatus(row);
        if (!target.isEmpty() && status == DownloadManager.STATUS_SUCCESSFUL) {
            DownloadPlacementJob.schedule(app);
        }
        return localState(id, status, target);
    }

    private int localState(String id, int status, String target) {
        if (status == DownloadManager.STATUS_FAILED) return FAILED;
        if (status != 0 && status != DownloadManager.STATUS_SUCCESSFUL) return PENDING;
        if (!target.isEmpty() && status == DownloadManager.STATUS_SUCCESSFUL) return PENDING;
        return hasLocalDownload(id) ? DOWNLOADED : NONE;
    }

    Map<String, Integer> downloadStates() {
        Map<String, ?> prefs = preferences.getAll();
        HashMap<Long, String> ids = new HashMap<>();
        HashMap<String, Integer> result = new HashMap<>();
        Set<String> readable = null;
        for (Map.Entry<String, ?> entry : prefs.entrySet()) {
            String key = entry.getKey();
            if (key.startsWith(DOWNLOAD_KEY) && entry.getValue() instanceof Long) {
                ids.put((Long) entry.getValue(), key.substring(DOWNLOAD_KEY.length()));
            } else if (key.startsWith(FILE_KEY) && entry.getValue() instanceof String) {
                if (readable == null) readable = readableTrees();
                String episode = key.substring(FILE_KEY.length());
                result.put(
                        episode,
                        readable.contains(prefs.get(TREE_KEY + episode)) ? DOWNLOADED : FAILED);
            }
        }
        if (ids.isEmpty()) return result;
        boolean placementReady = false;
        try (Cursor c = downloadManager.query(new DownloadManager.Query())) {
            if (c != null) {
                int id = c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID);
                int statusColumn = c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS);
                while (c.moveToNext()) {
                    String episode = ids.remove(c.getLong(id));
                    if (episode == null || result.containsKey(episode)) continue;
                    int status = c.getInt(statusColumn);
                    if (Long.valueOf(c.getLong(id)).equals(prefs.get(REDIRECT_KEY + episode))) {
                        result.put(episode, PENDING);
                        continue;
                    }
                    String target = (String) prefs.get(TARGET_KEY + episode);
                    if (target == null) target = "";
                    if (status == DownloadManager.STATUS_SUCCESSFUL && !target.isEmpty())
                        placementReady = true;
                    int resolved = localState(episode, status, target);
                    if (resolved != NONE) result.put(episode, resolved);
                }
            }
        } catch (RuntimeException ignored) {
        }
        for (String id : ids.values()) {
            if (!result.containsKey(id) && hasLocalDownload(id)) result.put(id, DOWNLOADED);
        }
        if (placementReady) DownloadPlacementJob.schedule(app);
        return result;
    }

    Float downloadProgress(String id) {
        long row = preferences.getLong(DOWNLOAD_KEY + id, -1);
        if (row < 0 || preferences.getLong(REDIRECT_KEY + id, -2) == row) return null;
        try (Cursor cursor =
                downloadManager.query(new DownloadManager.Query().setFilterById(row))) {
            if (cursor == null || !cursor.moveToFirst()) return null;
            long downloaded =
                    cursor.getLong(
                            cursor.getColumnIndexOrThrow(
                                    DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
            long total =
                    cursor.getLong(
                            cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
            return DownloadProgress.fraction(downloaded, total);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    long localBytes(String id) {
        if (preferences.contains(FILE_KEY + id)) return preferences.getLong(SIZE_KEY + id, -1);
        File file = downloadFile(id);
        return file.isFile() ? file.length() : -1;
    }

    boolean downloaded(String id) {
        return downloadState(id) == DOWNLOADED;
    }

    private File downloadFile(String id) {
        return new File(downloads, hash(id) + ".audio");
    }

    private boolean hasLocalDownload(String id) {
        File file = downloadFile(id);
        return file.isFile() && file.length() > 0;
    }

    Uri availableDownload(String id) {
        // Snapshot these values together so a completed stage is not removed before its URI is
        // read.
        synchronized (store) {
            // A document queued for deletion must not be handed to a newly opened player.
            if (deletingDocuments.contains(id)) return null;
            String document = preferences.getString(FILE_KEY + id, "");
            if (!document.isEmpty()
                    && treePermissions(preferences.getString(TREE_KEY + id, ""), false)) {
                return Uri.parse(document);
            }
            long row = preferences.getLong(DOWNLOAD_KEY + id, -1);
            if (!preferences.contains(TARGET_KEY + id)
                    && hasLocalDownload(id)
                    && (row < 0 || managerStatus(row) == DownloadManager.STATUS_SUCCESSFUL)) {
                return Uri.fromFile(downloadFile(id));
            }
            return null;
        }
    }

    Uri audioUri(Feed.Episode episode) {
        Uri local = availableDownload(episode.id);
        return local != null ? local : isSafe(episode.audio) ? Uri.parse(episode.audio) : Uri.EMPTY;
    }

    boolean download(Feed.Episode ep) {
        synchronized (store) {
            if (store.find(ep.id) == null) return false;
            // A previously managed document whose grant was revoked must not be overwritten by
            // retry.
            if (preferences.contains(FILE_KEY + ep.id)) return downloaded(ep.id);
            int state = downloadState(ep.id);
            if (state == PENDING || state == DOWNLOADED) return true;
            if (!isSafe(ep.audio)) return false;
            long older = preferences.getLong(DOWNLOAD_KEY + ep.id, -1);
            String target = preferences.getString(FOLDER_KEY, "");
            if (redirectFailed(older)) return queueRedirect(ep.id, older);
            return enqueueDownload(ep, ep.audio, target, older, false);
        }
    }

    // Call while holding the store lock. Network probing happens outside this lock.
    private boolean enqueueDownload(
            Feed.Episode ep, String audio, String target, long older, boolean redirected) {
        try {
            if (older >= 0) downloadManager.remove(older);
            File file = downloadFile(ep.id);
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(audio));
            boolean wifi = store.wifiOnly();
            req.setTitle(ep.title)
                    .setDescription(app.getString(R.string.app_name))
                    .setDestinationInExternalFilesDir(app, null, "episodes/" + file.getName())
                    .setAllowedOverMetered(!wifi)
                    .setAllowedNetworkTypes(
                            wifi
                                    ? DownloadManager.Request.NETWORK_WIFI
                                    : DownloadManager.Request.NETWORK_WIFI
                                            | DownloadManager.Request.NETWORK_MOBILE)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE);
            if (redirected) req.addRequestHeader("User-Agent", PodcastHttp.USER_AGENT);
            long rid = downloadManager.enqueue(req);
            SharedPreferences.Editor edit =
                    preferences
                            .edit()
                            .putLong(DOWNLOAD_KEY + ep.id, rid)
                            .remove(WARNING_KEY + ep.id)
                            .remove(REDIRECT_KEY + ep.id);
            if (redirected) edit.putLong(REDIRECTED_KEY + ep.id, rid);
            else edit.remove(REDIRECTED_KEY + ep.id);
            if (target.isEmpty()) edit.remove(TARGET_KEY + ep.id);
            else edit.putString(TARGET_KEY + ep.id, target);
            if (!edit.commit()) {
                downloadManager.remove(rid);
                return false;
            }
            archive(ep);
            if (!target.isEmpty() && managerStatus(rid) == DownloadManager.STATUS_SUCCESSFUL) {
                DownloadPlacementJob.schedule(app);
            }
            store.changed(true);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean queueRedirect(String id, long row) {
        synchronized (store) {
            if (preferences.getLong(DOWNLOAD_KEY + id, -1) != row) return false;
            if (!preferences
                    .edit()
                    .putLong(REDIRECT_KEY + id, row)
                    .remove(WARNING_KEY + id)
                    .commit()) return false;
            if (!DownloadRedirectJob.schedule(app, store.wifiOnly())) {
                preferences.edit().remove(REDIRECT_KEY + id).apply();
                return false;
            }
            store.changed(true);
            return true;
        }
    }

    void rescheduleRedirects() {
        synchronized (store) {
            for (String key : preferences.getAll().keySet())
                if (key.startsWith(REDIRECT_KEY)) {
                    DownloadRedirectJob.schedule(app, store.wifiOnly());
                    return;
                }
        }
    }

    boolean finishRedirects(BooleanSupplier active) {
        for (Map.Entry<String, ?> item : preferences.getAll().entrySet()) {
            if (!active.getAsBoolean()) return true;
            if (!item.getKey().startsWith(REDIRECT_KEY) || !(item.getValue() instanceof Long))
                continue;
            String id = item.getKey().substring(REDIRECT_KEY.length());
            long row = (Long) item.getValue();
            Feed.Episode episode = store.find(id);
            String checkpoint = null;
            boolean wifi = store.wifiOnly();
            if (wifi) {
                android.net.ConnectivityManager conn =
                        app.getSystemService(android.net.ConnectivityManager.class);
                if (conn == null || conn.isActiveNetworkMetered()) return true;
            }
            if (episode != null && redirectFailed(row)) {
                try {
                    checkpoint =
                            DownloadRedirects.advance(
                                    episode.audio,
                                    PodcastHttp.USER_AGENT,
                                    PodcastHttp::isSafe,
                                    () ->
                                            active.getAsBoolean()
                                                    && wifi == store.wifiOnly()
                                                    && preferences.getLong(REDIRECT_KEY + id, -2)
                                                            == row);
                } catch (IOException ignored) {
                    /* Keep the original error available for retry. */
                }
            }
            synchronized (store) {
                if (!active.getAsBoolean() || wifi != store.wifiOnly()) return true;
                if (preferences.getLong(REDIRECT_KEY + id, -2) != row
                        || preferences.getLong(DOWNLOAD_KEY + id, -1) != row) continue;
                if (checkpoint != null
                        && !checkpoint.equals(episode.audio)
                        && enqueueDownload(
                                episode,
                                checkpoint,
                                preferences.getString(TARGET_KEY + id, ""),
                                row,
                                true)) continue;
                preferences
                        .edit()
                        .remove(REDIRECT_KEY + id)
                        .putString(
                                WARNING_KEY + id, "Couldn’t follow the audio link. Tap to retry.")
                        .apply();
                store.changed(true);
            }
        }
        return false;
    }

    void removeDownload(String id) {
        removeDownload(id, false);
    }

    void removeFinishedDownload(String id) {
        removeDownload(id, true);
    }

    private void removeDownload(String id, boolean onlyFinished) {
        synchronized (store) {
            if (onlyFinished && !store.canCleanFinishedDownload(id)) return;
            String document = preferences.getString(FILE_KEY + id, "");
            if (!document.isEmpty()) {
                if (!deletingDocuments.add(id)) return;
                documentDeletes.execute(
                        () -> {
                            synchronized (store) {
                                if (onlyFinished && !store.canCleanFinishedDownload(id)) {
                                    deletingDocuments.remove(id);
                                    return;
                                }
                            }
                            boolean removed = deleteDocument(document);
                            synchronized (store) {
                                deletingDocuments.remove(id);
                                if (!document.equals(preferences.getString(FILE_KEY + id, "")))
                                    return;
                                if (removed) {
                                    removeDownloadRecords(id);
                                } else {
                                    preferences
                                            .edit()
                                            .putString(
                                                    WARNING_KEY + id,
                                                    "Couldn’t remove the file from the selected"
                                                            + " folder. Check its permissions.")
                                            .apply();
                                    store.changed(true);
                                }
                            }
                        });
                return;
            }
            String partial = preferences.getString(CANDIDATE_KEY + id, "");
            removeDownloadRecords(id);
            if (!partial.isEmpty()) documentDeletes.execute(() -> deleteDocument(partial));
        }
    }

    private void removeDownloadRecords(String id) {
        long rid = preferences.getLong(DOWNLOAD_KEY + id, -1);
        if (rid >= 0)
            try {
                downloadManager.remove(rid);
            } catch (RuntimeException ignored) {
            }
        File file = downloadFile(id);
        if (file.isFile()) file.delete();
        String owner = store.episodeSubscriptionKey(id);
        if (owner.isEmpty())
            for (String key : preferences.getAll().keySet()) {
                if (key.startsWith("archive:") && key.endsWith(":" + id)) {
                    owner = key.substring(8, key.length() - id.length() - 1);
                    break;
                }
            }
        preferences
                .edit()
                .remove(DOWNLOAD_KEY + id)
                .remove("archive:" + owner + ":" + id)
                .remove(REDIRECT_KEY + id)
                .remove(REDIRECTED_KEY + id)
                .remove(TARGET_KEY + id)
                .remove(CANDIDATE_KEY + id)
                .remove(WARNING_KEY + id)
                .remove(FILE_KEY + id)
                .remove(TREE_KEY + id)
                .remove(SIZE_KEY + id)
                .apply();
        store.refreshDownloadCatalog();
    }

    private boolean deleteDocument(String raw) {
        if (raw.isEmpty()) return true;
        try {
            return DocumentsContract.deleteDocument(app.getContentResolver(), Uri.parse(raw));
        } catch (IOException | RuntimeException ignored) {
            return false;
        }
    }

    private void archive(Feed.Episode episode) {
        String owner = store.episodeSubscriptionKey(episode.id);
        if (!owner.isEmpty()) {
            preferences
                    .edit()
                    .putString(
                            "archive:" + owner + ":" + episode.id, EpisodeArchive.encode(episode))
                    .apply();
        }
    }

    List<SavedEpisode> savedEpisodes() {
        Map<String, Integer> states = downloadStates();
        if (states.isEmpty()) return Collections.emptyList();
        Map<String, SavedEpisode> saved = new LinkedHashMap<>();
        Map<String, ?> prefs = preferences.getAll();
        for (Map.Entry<String, ?> entry : prefs.entrySet()) {
            String key = entry.getKey();
            if (!key.startsWith("archive:")
                    || key.length() <= 73
                    || !(entry.getValue() instanceof String)) continue;
            int separator = key.indexOf(':', 8);
            if (separator < 0) continue;
            String sub = key.substring(8, separator), id = key.substring(separator + 1);
            if (states.getOrDefault(id, NONE) != DOWNLOADED || saved.containsKey(id)) continue;
            try {
                org.json.JSONObject data = new org.json.JSONObject((String) entry.getValue());
                String show = store.subscriptionName(sub);
                saved.put(
                        id,
                        new SavedEpisode(
                                id,
                                data.optString("title", "Saved episode"),
                                show,
                                localBytes(id),
                                downloadWarning(id)));
            } catch (org.json.JSONException ignored) {
            }
        }
        for (Map.Entry<String, Integer> entry : states.entrySet()) {
            String id = entry.getKey();
            if (entry.getValue() != DOWNLOADED || saved.containsKey(id)) continue;
            Feed.Episode episode = store.find(id);
            saved.put(
                    id,
                    new SavedEpisode(
                            id,
                            episode == null ? "Saved episode" : episode.title,
                            store.episodeShowName(id),
                            localBytes(id),
                            downloadWarning(id)));
        }
        List<SavedEpisode> result = new ArrayList<>(saved.values());
        result.sort(
                Comparator.comparing(
                                (SavedEpisode entry) -> entry.showName,
                                String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(entry -> entry.title, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    Feed withDownloads(Feed feed, Map<String, String> archives) {
        if (archives.isEmpty()) return feed;
        Set<String> existing = new HashSet<>();
        for (Feed.Episode episode : feed.episodes) existing.add(episode.id);

        List<Feed.Episode> retained = new ArrayList<>();
        for (Map.Entry<String, String> entry : archives.entrySet()) {
            String id = entry.getKey();
            if (existing.contains(id)
                    || (!hasLocalDownload(id) && !preferences.contains(FILE_KEY + id))) continue;
            try {
                retained.add(EpisodeArchive.decode(id, entry.getValue()));
            } catch (org.json.JSONException ignored) {
                // A damaged record must not hide the rest of the feed.
            }
        }
        if (retained.isEmpty()) return feed;
        EpisodeDates.sort(retained, false);
        List<Feed.Episode> episodes = new ArrayList<>(feed.episodes);
        episodes.addAll(retained);
        return new Feed(feed.title, feed.artwork, episodes);
    }

    void downloadChanged(long id) {
        if (id < 0) return;
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            if (entry.getKey().startsWith(DOWNLOAD_KEY)
                    && Long.valueOf(id).equals(entry.getValue())) {
                String episode = entry.getKey().substring(DOWNLOAD_KEY.length());
                if (preferences.getLong(REDIRECTED_KEY + episode, -1) != id && redirectFailed(id))
                    queueRedirect(episode, id);
                if (preferences.contains(TARGET_KEY + episode)
                        && managerStatus(id) == DownloadManager.STATUS_SUCCESSFUL) {
                    DownloadPlacementJob.schedule(app);
                }
                store.refreshDownloadCatalog();
                return;
            }
        }
    }

    void reschedulePlacementIfReady() {
        for (Map.Entry<String, ?> item : preferences.getAll().entrySet()) {
            if (!item.getKey().startsWith(TARGET_KEY) || !(item.getValue() instanceof String))
                continue;
            String id = item.getKey().substring(TARGET_KEY.length());
            if (managerStatus(preferences.getLong(DOWNLOAD_KEY + id, -1))
                    == DownloadManager.STATUS_SUCCESSFUL) {
                DownloadPlacementJob.schedule(app);
                return;
            }
        }
    }

    void finishPlacements(BooleanSupplier active) {
        for (Map.Entry<String, ?> item : preferences.getAll().entrySet()) {
            if (!active.getAsBoolean()) return;
            if (!item.getKey().startsWith(TARGET_KEY) || !(item.getValue() instanceof String))
                continue;
            String id = item.getKey().substring(TARGET_KEY.length());
            long row = preferences.getLong(DOWNLOAD_KEY + id, -1);
            int status = managerStatus(row);
            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                placeDownload(id, row, (String) item.getValue(), active);
            } else if (row < 0 || status == DownloadManager.STATUS_FAILED && !redirectFailed(row)) {
                synchronized (store) {
                    if (matchesPlacement(id, row, (String) item.getValue())) {
                        preferences.edit().remove(TARGET_KEY + id).apply();
                    }
                }
            }
        }
    }

    private boolean matchesPlacement(String id, long row, String tree) {
        synchronized (store) {
            return row == preferences.getLong(DOWNLOAD_KEY + id, -1)
                    && tree.equals(preferences.getString(TARGET_KEY + id, ""));
        }
    }

    private void placeDownload(String id, long row, String treeRaw, BooleanSupplier active) {
        String candidate = "";
        boolean published = false;
        try {
            if (!active.getAsBoolean() || !matchesPlacement(id, row, treeRaw)) return;
            if (!treePermissions(treeRaw, true)) throw new IOException("Folder permission expired");
            String previous = preferences.getString(CANDIDATE_KEY + id, "");
            String mime = "";
            try {
                String supplied = downloadManager.getMimeTypeForDownloadedFile(row);
                if (supplied != null)
                    mime = supplied.toLowerCase(Locale.ROOT).split(";", 2)[0].trim();
            } catch (RuntimeException ignored) {
            }
            Feed.Episode episode = store.find(id);
            if (episode == null) episode = archivedForPlacement(id);
            AudioName target = AudioName.forEpisode(episode, mime, id);
            File stage = downloadFile(id);
            long expectedBytes = stage.length();
            if (expectedBytes <= 0) throw new IOException("Downloaded audio unavailable");
            Uri output;
            synchronized (store) {
                if (!active.getAsBoolean() || !matchesPlacement(id, row, treeRaw)) return;
            }
            if (!previous.isEmpty()) deleteDocument(previous);
            output =
                    DocumentsContract.createDocument(
                            app.getContentResolver(),
                            rootDocument(Uri.parse(treeRaw)),
                            target.mime,
                            target.title);
            if (output == null) throw new IOException("Couldn’t create episode file");
            candidate = output.toString();
            synchronized (store) {
                if (!active.getAsBoolean() || !matchesPlacement(id, row, treeRaw)) return;
                if (!preferences.edit().putString(CANDIDATE_KEY + id, candidate).commit())
                    throw new IOException("Couldn’t save the download state");
            }
            BooleanSupplier stillWanted =
                    () -> active.getAsBoolean() && matchesPlacement(id, row, treeRaw);
            if (!stillWanted.getAsBoolean()) return;
            String actual;
            try (InputStream from = new FileInputStream(stage);
                    OutputStream into = app.getContentResolver().openOutputStream(output, "w")) {
                if (into == null) throw new IOException("Couldn’t write episode file");
                actual = TransferCheck.digest(from, into, expectedBytes, stillWanted);
            }
            try (InputStream verify = app.getContentResolver().openInputStream(output)) {
                if (verify == null
                        || !actual.equals(
                                TransferCheck.digest(verify, null, expectedBytes, stillWanted))) {
                    throw new IOException("Copied audio did not match");
                }
            }
            synchronized (store) {
                if (!active.getAsBoolean() || !matchesPlacement(id, row, treeRaw)) return;
                if (!preferences
                        .edit()
                        .putString(FILE_KEY + id, candidate)
                        .putString(TREE_KEY + id, treeRaw)
                        .putLong(SIZE_KEY + id, expectedBytes)
                        .remove(TARGET_KEY + id)
                        .remove(CANDIDATE_KEY + id)
                        .remove(WARNING_KEY + id)
                        .remove(DOWNLOAD_KEY + id)
                        .commit()) {
                    // SharedPreferences can update memory before reporting a failed disk write.
                    // Restore the staging record before falling back so its usable audio is not
                    // lost.
                    preferences
                            .edit()
                            .remove(FILE_KEY + id)
                            .remove(TREE_KEY + id)
                            .remove(SIZE_KEY + id)
                            .putLong(DOWNLOAD_KEY + id, row)
                            .putString(TARGET_KEY + id, treeRaw)
                            .putString(CANDIDATE_KEY + id, candidate)
                            .apply();
                    throw new IOException("Couldn’t save download location");
                }
                published = true;
                // DownloadManager removes only its original staging file, never the chosen
                // document.
                try {
                    downloadManager.remove(row);
                } catch (RuntimeException ignored) {
                }
                if (stage.isFile()) stage.delete();
            }
        } catch (Exception failed) {
            synchronized (store) {
                if (active.getAsBoolean() && matchesPlacement(id, row, treeRaw)) {
                    preferences
                            .edit()
                            .remove(TARGET_KEY + id)
                            .putString(WARNING_KEY + id, FALLBACK_WARNING)
                            .apply();
                }
            }
        } finally {
            if (!published && !candidate.isEmpty()) {
                boolean cleaned = deleteDocument(candidate);
                synchronized (store) {
                    if (cleaned
                            && candidate.equals(preferences.getString(CANDIDATE_KEY + id, ""))) {
                        preferences.edit().remove(CANDIDATE_KEY + id).apply();
                    }
                }
            }
            store.refreshDownloadCatalog();
        }
    }

    private Feed.Episode archivedForPlacement(String id) {
        // A download can finish after the active feed changed; preserve its original title when
        // possible.
        String suffix = ":" + id;
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            if (!entry.getKey().startsWith("archive:")
                    || !entry.getKey().endsWith(suffix)
                    || !(entry.getValue() instanceof String)) continue;
            try {
                org.json.JSONObject j = new org.json.JSONObject((String) entry.getValue());
                return new Feed.Episode(
                        id,
                        j.getString("title"),
                        "",
                        "",
                        j.optString("audio"),
                        "",
                        "",
                        -1,
                        -1,
                        Collections.emptyList());
            } catch (org.json.JSONException ignored) {
            }
        }
        return null;
    }
}
