package app.singleshow.podcast;

import static app.singleshow.podcast.PodcastHttp.fetch;
import static app.singleshow.podcast.PodcastHttp.isSafe;
import static app.singleshow.podcast.StableIds.hash;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.util.AtomicFile;

import app.singleshow.podcast.PodcastHttp.HttpFailure;
import app.singleshow.podcast.PodcastHttp.Response;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

/**
 * App-wide access to subscriptions, preferences and the current feed snapshot. Use the Store
 * monitor for catalog mutations. Keep network work outside that lock.
 */
public final class Store {
    public static final String STATE_ACTION = "app.singleshow.podcast.STATE";
    public static final int NONE = 0, PENDING = 1, DOWNLOADED = 2, FAILED = 3;

    @android.annotation.SuppressLint("StaticFieldLeak") // Stores only the application context.
    private static Store singleton;

    public static synchronized Store get(Context c) {
        if (singleton == null) singleton = new Store(c.getApplicationContext());
        return singleton;
    }

    private final Context app;
    private final SharedPreferences preferences;
    private final SharedPreferences playerSettings;
    private final AtomicFile catalog;
    private final EpisodeDownloads episodeDownloads;
    private final ArtworkCache artwork;
    private final EpisodeChapters chapterFiles;
    static final String CATALOG_CHANGED = "catalog";
    static final String CHAPTER_IMPORT_CHANGED = "chapterImportChanged";
    private final ExecutorService scans = Executors.newSingleThreadExecutor();
    private final Set<String> scheduled = ConcurrentHashMap.newKeySet();
    private final LinkedHashMap<String, Source> sources = new LinkedHashMap<>();
    private final Map<String, Feed> catalogs = new HashMap<>();
    private volatile Map<String, String> episodeOwners = Collections.emptyMap();

    static final class PhonePlaybackOrder {
        final List<String> ids;
        final int statusFilter;
        final boolean downloadedOnly;

        PhonePlaybackOrder(List<String> ids, int statusFilter, boolean downloadedOnly) {
            this.ids = ids;
            this.statusFilter = statusFilter;
            this.downloadedOnly = downloadedOnly;
        }
    }

    private volatile PhonePlaybackOrder phonePlaybackOrder =
            new PhonePlaybackOrder(Collections.emptyList(), 0, false);
    public volatile Feed feed;
    private volatile Map<String, Feed.Episode> byId = Collections.emptyMap();
    public volatile boolean refreshing, addingSubscription;
    public volatile int restoreGeneration;
    public volatile String error = "", subscriptionAddError = "";
    static final String SPEED_CHANGED = "podcastSpeedChanged";
    private static final int MAX_FEED_URL_LENGTH = 8192;
    private static final String SUBSCRIPTIONS = "subscriptions:v1";

    private static final class Source {
        final String key, url;
        final boolean legacy;
        boolean active;

        Source(String url, boolean active, boolean legacy) {
            this.key = hash(url);
            this.url = url;
            this.active = active;
            this.legacy = legacy;
        }
    }

    public static final class Subscription {
        public final String key, title, displayName, artwork;
        public final boolean active;

        Subscription(String key, String title, String displayName, String artwork, boolean active) {
            this.key = key;
            this.title = title;
            this.displayName = displayName;
            this.artwork = artwork;
            this.active = active;
        }
    }

    public static final class SavedEpisode {
        public final String id, title, showName, warning;
        public final long bytes;

        SavedEpisode(String id, String title, String showName, long bytes, String warning) {
            this.id = id;
            this.title = title;
            this.showName = showName;
            this.bytes = bytes;
            this.warning = warning;
        }
    }

    private Store(Context app) {
        this.app = app;
        preferences = app.getSharedPreferences("library", 0);
        playerSettings = app.getSharedPreferences("playback", Context.MODE_PRIVATE);
        catalog = new AtomicFile(new File(app.getFilesDir(), "feed.cache"));
        episodeDownloads = new EpisodeDownloads(this, app, preferences);
        artwork = new ArtworkCache(new File(app.getCacheDir(), "artwork"));
        chapterFiles =
                new EpisodeChapters(
                        app, id -> find(id) != null, episodeDownloads::availableDownload);
        loadSubscriptions();
        if (playerSettings.contains(PodcastSpeed.LEGACY_KEY)) {
            Map<String, ?> previous = playerSettings.getAll();
            SharedPreferences.Editor edit = playerSettings.edit().remove(PodcastSpeed.LEGACY_KEY);
            for (String key : sources.keySet()) {
                String setting = PodcastSpeed.key(key);
                if (!previous.containsKey(setting))
                    edit.putFloat(setting, PodcastSpeed.restored(previous, key));
            }
            edit.apply();
        }
        for (Source source : sources.values()) {
            try (DataInputStream data = new DataInputStream(catalogFor(source).openRead())) {
                String original = data.readUTF();
                String base = data.readUTF();
                if (original.equals(source.url))
                    catalogs.put(source.key, namespace(source, Feed.parse(data, base)));
            } catch (Exception ignored) {
            }
        }
        publishSubscriptions();
        episodeDownloads.resumePendingJobs();
    }

    private void loadSubscriptions() {
        String saved = preferences.getString(SUBSCRIPTIONS, "");
        if (!saved.isEmpty())
            try {
                org.json.JSONArray records = new org.json.JSONArray(saved);
                for (int i = 0; i < records.length(); i++) {
                    org.json.JSONObject record = records.getJSONObject(i);
                    String url = record.getString("url");
                    if (!isSafe(url)) continue;
                    Source source =
                            new Source(
                                    url,
                                    record.optBoolean("active", true),
                                    record.optBoolean("legacy", false));
                    sources.put(source.key, source);
                }
                return;
            } catch (org.json.JSONException unreadable) {
                sources.clear();
            }
        String previous = preferences.getString("url", "");
        if (!previous.isEmpty()) {
            Source legacy = new Source(previous, true, true);
            sources.put(legacy.key, legacy);
            saveSubscriptions();
        }
    }

    private void saveSubscriptions() {
        org.json.JSONArray records = new org.json.JSONArray();
        try {
            for (Source source : sources.values()) {
                org.json.JSONObject record = new org.json.JSONObject();
                record.put("url", source.url)
                        .put("active", source.active)
                        .put("legacy", source.legacy);
                records.put(record);
            }
        } catch (org.json.JSONException impossible) {
            throw new AssertionError(impossible);
        }
        preferences.edit().putString(SUBSCRIPTIONS, records.toString()).apply();
    }

    private AtomicFile catalogFor(Source source) {
        return source.legacy
                ? catalog
                : new AtomicFile(new File(app.getFilesDir(), "feed-" + source.key + ".cache"));
    }

    static String episodeId(String sourceKey, String id, boolean legacy) {
        return legacy ? id : "rss:" + hash(sourceKey + ":" + id);
    }

    static boolean shouldAutoDownload(
            boolean baseline, boolean known, boolean enabled, long published, long newest) {
        return !baseline
                && !known
                && enabled
                && (published == Long.MIN_VALUE || published >= newest);
    }

    private static Feed namespace(Source source, Feed raw) {
        if (source.legacy) return raw;
        List<Feed.Episode> episodes = new ArrayList<>(raw.episodes.size());
        for (Feed.Episode e : raw.episodes)
            episodes.add(
                    new Feed.Episode(
                            episodeId(source.key, e.id, source.legacy),
                            e.title,
                            e.description,
                            e.artwork,
                            e.audio,
                            e.chapters,
                            e.date,
                            e.durationMs,
                            e.lengthBytes,
                            e.embeddedChapters,
                            e.artworkUrls,
                            e.id));
        return new Feed(raw.title, raw.artwork, episodes);
    }

    private synchronized void publishSubscriptions() {
        Map<String, Map<String, String>> archives =
                EpisodeArchive.bySubscription(preferences.getAll());
        Map<String, String> owners = new HashMap<>();
        Map<String, Feed.Episode> index = new LinkedHashMap<>();
        Feed single = null;
        int active = 0;
        int loaded = 0;
        for (Source source : sources.values()) {
            Feed raw = catalogs.get(source.key);
            if (source.active) active++;
            if (raw == null) continue;
            Feed withArchives =
                    episodeDownloads.withDownloads(
                            raw, archives.getOrDefault(source.key, Collections.emptyMap()));
            for (Feed.Episode episode : withArchives.episodes) {
                owners.put(episode.id, source.key);
                if (source.active) index.put(episode.id, episode);
            }
            if (source.active) {
                single = withArchives;
                loaded++;
            }
        }
        episodeOwners = Collections.unmodifiableMap(owners);
        byId = Collections.unmodifiableMap(index);
        if (loaded == 0) {
            feed = null;
        } else if (active == 1) {
            feed = single;
        } else {
            List<Feed.Episode> episodes = new ArrayList<>(index.values());
            sortNewestFirst(episodes);
            feed = new Feed("Ramble", "", episodes);
        }
    }

    static void sortNewestFirst(List<Feed.Episode> episodes) {
        if (episodes.size() < 2) return;
        Map<String, Long> dates = new HashMap<>();
        for (Feed.Episode episode : episodes) dates.computeIfAbsent(episode.date, Store::timestamp);
        // List.sort is stable: episodes with equal or missing dates keep feed order.
        episodes.sort(
                Comparator.comparingLong((Feed.Episode episode) -> dates.get(episode.date))
                        .reversed());
    }

    private String originalTitle(Source source) {
        Feed f = catalogs.get(source.key);
        if (f != null && !f.title.trim().isEmpty()) return f.title;
        String saved = preferences.getString("subTitle:" + source.key, "");
        return saved.isEmpty() ? "Podcast" : saved;
    }

    private String sourceName(Source source) {
        String alias =
                app.getSharedPreferences("show_labels", Context.MODE_PRIVATE)
                        .getString(source.key, "");
        return alias == null || alias.trim().isEmpty() ? originalTitle(source) : alias.trim();
    }

    public synchronized List<Subscription> subscriptions() {
        List<Subscription> answer = new ArrayList<>(sources.size());
        for (Source source : sources.values()) {
            Feed f = catalogs.get(source.key);
            answer.add(
                    new Subscription(
                            source.key,
                            originalTitle(source),
                            sourceName(source),
                            f == null ? "" : f.artwork,
                            source.active));
        }
        return answer;
    }

    public synchronized int activeSubscriptionCount() {
        int count = 0;
        for (Source source : sources.values()) if (source.active) count++;
        return count;
    }

    public synchronized String feedUrl() {
        for (Source source : sources.values()) if (source.active) return source.url;
        return "";
    }

    public synchronized boolean hasFeed() {
        return !sources.isEmpty();
    }

    public String episodeSubscriptionKey(String id) {
        return id == null ? "" : episodeOwners.getOrDefault(id, "");
    }

    public float episodeSpeed(String id) {
        String owner = episodeSubscriptionKey(id);
        return owner.isEmpty()
                ? PodcastSpeed.DEFAULT
                : playerSettings.getFloat(PodcastSpeed.key(owner), PodcastSpeed.DEFAULT);
    }

    public synchronized void setEpisodeSpeed(String id, float rate) {
        String owner = episodeSubscriptionKey(id);
        if (owner.isEmpty() || !PodcastSpeed.valid(rate)) return;
        if (episodeSpeed(id) == rate) return;
        playerSettings.edit().putFloat(PodcastSpeed.key(owner), rate).apply();
        app.sendBroadcast(
                new Intent(STATE_ACTION)
                        .setPackage(app.getPackageName())
                        .putExtra(SPEED_CHANGED, true));
    }

    synchronized String activeShowArtwork(String key) {
        Source source = sources.get(key);
        Feed f = catalogs.get(key);
        return source != null && source.active && f != null ? f.artwork : "";
    }

    public synchronized String episodeShowName(String id) {
        Source source = sources.get(episodeSubscriptionKey(id));
        return source == null ? "" : sourceName(source);
    }

    public synchronized String showName(Feed snapshot) {
        Source match = null;
        for (Source source : sources.values())
            if (source.active) {
                if (match != null) return "Ramble";
                match = source;
            }
        return match == null ? "Ramble" : sourceName(match);
    }

    public synchronized void setShowName(String value) {
        for (Source source : sources.values())
            if (source.active) {
                renameSubscription(source.key, value);
                return;
            }
    }

    public synchronized void renameSubscription(String key, String value) {
        Source source = sources.get(key);
        if (source == null) return;
        String alias = value.trim();
        SharedPreferences.Editor edit =
                app.getSharedPreferences("show_labels", Context.MODE_PRIVATE).edit();
        if (alias.isEmpty() || alias.equals(originalTitle(source))) edit.remove(key);
        else edit.putString(key, alias);
        edit.apply();
        changed(true);
    }

    public void setSubscriptionActive(String key, boolean active) {
        synchronized (this) {
            Source source = sources.get(key);
            if (source == null || source.active == active) return;
            source.active = active;
            saveSubscriptions();
            publishSubscriptions();
        }
        ScanJob.configure(app);
        changed(true);
        if (active) refresh();
    }

    public synchronized byte[] exportBackup() throws IOException {
        SharedPreferences aliases = app.getSharedPreferences("show_labels", Context.MODE_PRIVATE);
        List<BackupCodec.FeedRecord> records = new ArrayList<>(sources.size());
        for (Source source : sources.values()) {
            records.add(
                    new BackupCodec.FeedRecord(
                            source.url,
                            originalTitle(source),
                            aliases.getString(source.key, ""),
                            source.active,
                            source.legacy));
        }
        SharedPreferences list = app.getSharedPreferences("episode_list", Context.MODE_PRIVATE);
        return BackupCodec.write(
                new BackupCodec.Document(
                        records,
                        BackupCodec.filter(preferences.getAll(), "library"),
                        BackupCodec.filter(list.getAll(), "list"),
                        BackupCodec.filter(playerSettings.getAll(), "player")));
    }

    public int restoreBackup(InputStream input) throws IOException {
        BackupCodec.Document backup = BackupCodec.read(input);
        // Validate the entire candidate before changing any preferences or files.
        for (BackupCodec.FeedRecord record : backup.feeds) {
            if (!isSafe(record.url))
                throw new IOException("The backup has an unsupported feed link.");
        }
        synchronized (this) {
            String legacyKey = "";
            for (Source existing : sources.values()) if (existing.legacy) legacyKey = existing.key;
            for (BackupCodec.FeedRecord record : backup.feeds) {
                Source old = sources.get(hash(record.url));
                if (old != null && old.legacy != record.legacy)
                    throw new IOException(
                            "This backup uses an older ID for a feed already on this device.");
                if (record.legacy && !legacyKey.isEmpty() && !legacyKey.equals(hash(record.url)))
                    throw new IOException(
                            "This backup conflicts with an older subscription already on this device.");
            }
            SharedPreferences.Editor main = preferences.edit();
            SharedPreferences.Editor labels =
                    app.getSharedPreferences("show_labels", Context.MODE_PRIVATE).edit();
            for (BackupCodec.FeedRecord record : backup.feeds) {
                String key = hash(record.url);
                Source existing = sources.get(key);
                if (existing == null) {
                    existing = new Source(record.url, record.active, record.legacy);
                    sources.put(existing.key, existing);
                } else existing.active = record.active;
                if (record.legacy) main.putString("url", record.url);
                if (!record.title.isEmpty()) main.putString("subTitle:" + key, record.title);
                if (record.alias.isEmpty()) labels.remove(key);
                else labels.putString(key, record.alias);
            }
            // Missing setting entries represent the app defaults; keep unrelated device-local
            // records.
            for (String flag : BackupCodec.FLAGS) main.remove(flag);
            BackupCodec.apply(main, backup.library);
            main.apply();
            labels.apply();
            SharedPreferences.Editor list =
                    app.getSharedPreferences("episode_list", Context.MODE_PRIVATE).edit();
            for (String key :
                    Arrays.asList("status_filter", "downloaded_only", "sort", "ascending"))
                list.remove(key);
            BackupCodec.apply(list, backup.list);
            list.apply();
            SharedPreferences.Editor player = playerSettings.edit();
            for (BackupCodec.FeedRecord record : backup.feeds) {
                String key = hash(record.url);
                player.putFloat(PodcastSpeed.key(key), PodcastSpeed.restored(backup.player, key));
            }
            player.apply();
            saveSubscriptions();
            publishSubscriptions();
            restoreGeneration++;
        }
        ScanJob.configure(app);
        changed(true);
        refresh();
        return backup.feeds.size();
    }

    public synchronized byte[] exportOpml() throws IOException {
        List<OpmlCodec.Entry> records = new ArrayList<>(sources.size());
        for (Source source : sources.values())
            records.add(new OpmlCodec.Entry(source.url, sourceName(source)));
        return OpmlCodec.write(records);
    }

    public int importOpml(InputStream input) throws IOException {
        List<OpmlCodec.Entry> entries = OpmlCodec.read(input);
        int added = 0;
        synchronized (this) {
            SharedPreferences.Editor edit = preferences.edit();
            for (OpmlCodec.Entry entry : entries) {
                String url = PodcastHttp.preferHttps(entry.url.trim());
                if (url.length() > MAX_FEED_URL_LENGTH || !isSafe(url)) continue;
                Source candidate = new Source(url, false, false);
                if (sources.containsKey(candidate.key)) continue;
                sources.put(candidate.key, candidate);
                edit.putString("subTitle:" + candidate.key, BackupCodec.clean(entry.title, 220));
                added++;
            }
            if (added > 0) {
                edit.apply();
                saveSubscriptions();
                publishSubscriptions();
            }
        }
        if (added > 0) changed(true);
        return added;
    }

    public Feed.Episode find(String id) {
        return id == null ? null : byId.get(id);
    }

    public boolean autoScan() {
        return preferences.getBoolean("scan", true);
    }

    public boolean autoDownload() {
        return preferences.getBoolean("autoDownload", false);
    }

    public boolean wifiOnly() {
        return preferences.getBoolean("wifi", true);
    }

    public boolean autoPlayNext() {
        return preferences.getBoolean("autoPlayNext", false);
    }

    public void setAutoPlayNext(boolean enabled) {
        preferences.edit().putBoolean("autoPlayNext", enabled).apply();
        changed(true);
    }

    public boolean downloadOnPlay() {
        return preferences.getBoolean("downloadOnPlay", false);
    }

    public void setDownloadOnPlay(boolean enabled) {
        preferences.edit().putBoolean("downloadOnPlay", enabled).apply();
        changed(false);
    }

    void publishPhonePlaybackOrder(PhonePlaybackOrder order) {
        phonePlaybackOrder = order;
    }

    PhonePlaybackOrder phonePlaybackOrder() {
        return phonePlaybackOrder;
    }

    public boolean autoDelete() {
        return preferences.getBoolean("autoDelete", false);
    }

    public void setAutoScan(boolean b) {
        preferences.edit().putBoolean("scan", b).apply();
        ScanJob.configure(app);
        changed(false);
    }

    public void setAutoDownload(boolean b) {
        preferences.edit().putBoolean("autoDownload", b).apply();
        if (b) refresh();
        changed(false);
    }

    public void setWifiOnly(boolean b) {
        preferences.edit().putBoolean("wifi", b).apply();
        rescheduleRedirects();
        changed(false);
    }

    public void setAutoDelete(boolean b) {
        preferences.edit().putBoolean("autoDelete", b).apply();
        changed(false);
    }

    public boolean episodeArtworkColors() {
        return preferences.getBoolean("episodeArtworkColors", false);
    }

    public void setEpisodeArtworkColors(boolean enabled) {
        preferences.edit().putBoolean("episodeArtworkColors", enabled).apply();
        changed(false);
    }

    public boolean openPlayerOnLaunch() {
        return preferences.getBoolean("openPlayerOnLaunch", false);
    }

    public void setOpenPlayerOnLaunch(boolean enabled) {
        preferences.edit().putBoolean("openPlayerOnLaunch", enabled).apply();
        changed(false);
    }

    boolean miniPlayerDismissed(String id) {
        return id.equals(preferences.getString("dismissedMiniEpisode", ""));
    }

    void dismissMiniPlayer(String id) {
        preferences.edit().putString("dismissedMiniEpisode", id).apply();
        changed(false);
    }

    void clearMiniPlayerDismissal() {
        if (preferences.contains("dismissedMiniEpisode")) {
            preferences.edit().remove("dismissedMiniEpisode").apply();
            changed(false);
        }
    }

    public boolean swapUnfoldedPlayer() {
        return preferences.getBoolean("swapUnfoldedPlayer", false);
    }

    public void setSwapUnfoldedPlayer(boolean enabled) {
        preferences.edit().putBoolean("swapUnfoldedPlayer", enabled).apply();
        changed(false);
    }

    public void refresh() {
        refresh(null);
    }

    public void refresh(Runnable done) {
        List<String> active = new ArrayList<>();
        synchronized (this) {
            for (Source source : sources.values())
                if (source.active && scheduled.add(source.key)) active.add(source.key);
        }
        if (active.isEmpty()) {
            if (done != null) scans.execute(done);
            return;
        }
        scans.execute(
                () -> {
                    refreshing = true;
                    error = "";
                    changed(false);
                    try {
                        for (String key : active) {
                            Source source;
                            synchronized (this) {
                                source = sources.get(key);
                                if (source != null && !source.active) source = null;
                            }
                            if (source == null) continue;
                            try {
                                loadSource(source, false);
                            } catch (Exception failure) {
                                error = feedError(failure);
                            }
                        }
                    } finally {
                        scheduled.removeAll(active);
                        refreshing = false;
                        changed(false);
                        if (done != null) done.run();
                    }
                });
    }

    /** Legacy debug fixture entry point; adding never removes the existing subscription. */
    public void replace(String url) {
        addSubscription(url);
    }

    public synchronized void addSubscription(String url) {
        if (addingSubscription) return;
        String value = url.trim();
        if (value.length() > MAX_FEED_URL_LENGTH || !isSafe(value)) {
            subscriptionAddError = "Enter a valid HTTPS podcast feed URL.";
            changed(false);
            return;
        }
        Source source = new Source(value, true, false);
        if (sources.containsKey(source.key)) {
            subscriptionAddError = "That podcast is already in your subscriptions.";
            changed(false);
            return;
        }
        addingSubscription = true;
        subscriptionAddError = "";
        changed(false);
        scans.execute(
                () -> {
                    try {
                        loadSource(source, true);
                    } catch (Exception failure) {
                        subscriptionAddError = feedError(failure);
                    } finally {
                        addingSubscription = false;
                        changed(false);
                    }
                });
    }

    private static String feedError(Exception failure) {
        if (failure instanceof HttpFailure) {
            int status = ((HttpFailure) failure).status;
            return status == 401 || status == 403
                    ? "The feed or subscription link was refused. Check the URL."
                    : "The feed server returned HTTP " + status + ".";
        }
        return failure instanceof IOException
                ? "Couldn’t load the feed. Check the URL and connection."
                : "This link didn’t return a readable podcast feed.";
    }

    private void loadSource(Source source, boolean adding) throws Exception {
        Response response =
                fetch(
                        source.url,
                        24 * 1024 * 1024,
                        "application/rss+xml, application/atom+xml, application/xml, text/xml");
        Feed fetched =
                namespace(
                        source, Feed.parse(new ByteArrayInputStream(response.bytes), response.url));
        synchronized (this) {
            if (!adding && !source.active)
                return; // The owner may have switched it off during the request.
            String seenKey = source.legacy ? "seen" : "seen:" + source.key;
            String newestKey = source.legacy ? "newest" : "newest:" + source.key;
            boolean baseline = adding || !preferences.contains(seenKey);
            Set<String> known =
                    baseline
                            ? new LinkedHashSet<>()
                            : new LinkedHashSet<>(
                                    preferences.getStringSet(seenKey, Collections.emptySet()));
            long priorNewest =
                    baseline ? Long.MIN_VALUE : preferences.getLong(newestKey, Long.MIN_VALUE);
            long newest = priorNewest;
            AtomicFile cache = catalogFor(source);
            FileOutputStream out = cache.startWrite();
            try {
                DataOutputStream d = new DataOutputStream(out);
                d.writeUTF(source.url);
                d.writeUTF(response.url);
                d.write(response.bytes);
                d.flush();
                cache.finishWrite(out);
            } catch (Exception failure) {
                cache.failWrite(out);
                throw failure;
            }
            if (adding) {
                sources.put(source.key, source);
                saveSubscriptions();
            }
            catalogs.put(source.key, fetched);
            publishSubscriptions();
            for (Feed.Episode episode : fetched.episodes) {
                long published = timestamp(episode.date);
                if (shouldAutoDownload(
                        baseline,
                        known.contains(episode.id),
                        autoDownload(),
                        published,
                        priorNewest)) download(episode);
                known.add(episode.id);
                newest = Math.max(newest, published);
            }
            if (known.size() > Math.max(5000, fetched.episodes.size() + 200)) {
                known = new LinkedHashSet<>();
                for (Feed.Episode episode : fetched.episodes) known.add(episode.id);
            }
            preferences.edit().putStringSet(seenKey, known).putLong(newestKey, newest).apply();
        }
        ScanJob.configure(app);
        changed(true);
    }

    static long timestamp(String value) {
        try {
            return java.time.Instant.parse(value).toEpochMilli();
        } catch (Exception ignored) {
        }
        try {
            return java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli();
        } catch (Exception ignored) {
        }
        try {
            return java.time.ZonedDateTime.parse(
                            value, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant()
                    .toEpochMilli();
        } catch (Exception ignored) {
        }
        for (String fmt : new String[] {"EEE, dd MMM yyyy HH:mm:ss Z", "dd MMM yyyy HH:mm:ss Z"}) {
            try {
                java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(fmt, Locale.US);
                f.setLenient(false);
                Date d = f.parse(value);
                if (d != null) return d.getTime();
            } catch (Exception ignored) {
            }
        }
        return Long.MIN_VALUE;
    }

    private static final String SYNC_OWN = "sync-own:", SYNC_SEEN = "sync-seen:";
    private String syncProtectedId;
    private final Map<String, Long> syncedRevisions = new HashMap<>();
    private long syncedRevision;

    synchronized void protectSyncPosition(String id) {
        syncProtectedId = id;
    }

    synchronized long remoteProgressRevision(String id) {
        return syncedRevisions.getOrDefault(id, 0L);
    }

    private String syncKey(Feed.Episode episode) {
        String owner = episodeSubscriptionKey(episode.id);
        return owner.isEmpty() ? "" : hash(owner + ":" + episode.originalId);
    }

    private static String syncEntry(ProgressSyncState.Entry entry) {
        return entry.device
                + ":"
                + entry.time
                + ":"
                + entry.position
                + ":"
                + entry.duration
                + ":"
                + (entry.played ? "1" : "0");
    }

    private static ProgressSyncState.Entry parseSyncEntry(Object value) {
        if (!(value instanceof String)) return null;
        String[] parts = ((String) value).split(":");
        if (parts.length != 5 || !ProgressSyncState.validDevice(parts[0])) return null;
        try {
            return new ProgressSyncState.Entry(
                    parts[0],
                    Long.parseLong(parts[1]),
                    Long.parseLong(parts[2]),
                    Long.parseLong(parts[3]),
                    "1".equals(parts[4]));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    synchronized Map<String, ProgressSyncState.Entry> ownSyncProgress(String device) {
        Map<String, ?> prefs = preferences.getAll();
        Map<String, ProgressSyncState.Entry> records = new HashMap<>();
        for (Map.Entry<String, ?> item : prefs.entrySet()) {
            if (!item.getKey().startsWith(SYNC_OWN)) continue;
            ProgressSyncState.Entry entry = parseSyncEntry(item.getValue());
            if (entry != null && device.equals(entry.device))
                records.put(item.getKey().substring(SYNC_OWN.length()), entry);
        }
        for (Feed.Episode episode : byId.values()) {
            String key = syncKey(episode);
            if (key.isEmpty()
                    || records.containsKey(key)
                    || prefs.containsKey(SYNC_SEEN + key)
                    || episode.id.equals(syncProtectedId)) continue;
            long time = position(episode.id);
            boolean played = listened(episode.id);
            if (time > 0 || played)
                records.put(
                        key,
                        new ProgressSyncState.Entry(
                                device,
                                0,
                                Math.min(Integer.MAX_VALUE, time),
                                Math.min(Integer.MAX_VALUE, duration(episode.id)),
                                played));
        }
        return ProgressSyncState.bounded(records);
    }

    synchronized boolean recordLocalSyncProgress(String id, String device) {
        Feed.Episode episode = byId.get(id);
        if (episode == null) return false;
        String key = syncKey(episode);
        if (key.isEmpty()) return false;
        long pos = Math.min(Integer.MAX_VALUE, position(id)),
                dur = Math.min(Integer.MAX_VALUE, duration(id));
        boolean played = listened(id);
        ProgressSyncState.Entry latest =
                parseSyncEntry(preferences.getString(SYNC_SEEN + key, null));
        if (latest != null && latest.sameProgress(pos, dur, played)) return false;
        long now = System.currentTimeMillis();
        long time =
                latest == null ? now : Math.max(now, Math.min(now + 3_600_000L, latest.time + 1));
        ProgressSyncState.Entry entry = new ProgressSyncState.Entry(device, time, pos, dur, played);
        String value = syncEntry(entry);
        preferences
                .edit()
                .putString(SYNC_OWN + key, value)
                .putString(SYNC_SEEN + key, value)
                .apply();
        return true;
    }

    synchronized void mergeSyncProgress(
            Map<String, ProgressSyncState.Entry> entries, String device) {
        SharedPreferences.Editor edit = preferences.edit();
        boolean updated = false, seen = false;
        for (Feed.Episode episode : byId.values()) {
            if (episode.id.equals(syncProtectedId)) continue;
            String key = syncKey(episode);
            ProgressSyncState.Entry incoming = entries.get(key);
            if (incoming == null) continue;
            ProgressSyncState.Entry latest =
                    parseSyncEntry(preferences.getString(SYNC_SEEN + key, null));
            if (!incoming.newerThan(latest)) continue;
            edit.putString(SYNC_SEEN + key, syncEntry(incoming));
            seen = true;
            if (device.equals(incoming.device)) continue;
            edit.putLong("pos:" + episode.id, incoming.position)
                    .putBoolean("played:" + episode.id, incoming.played);
            if (incoming.duration > 0) edit.putLong("duration:" + episode.id, incoming.duration);
            syncedRevisions.put(episode.id, ++syncedRevision);
            updated = true;
        }
        if (seen) edit.apply();
        if (updated) changed(true);
    }

    public long position(String id) {
        return preferences.getLong("pos:" + id, 0);
    }

    public long duration(String id) {
        return preferences.getLong("duration:" + id, 0);
    }

    public boolean listened(String id) {
        return preferences.getBoolean("played:" + id, false);
    }

    public String lastId() {
        return preferences.getString("last", "");
    }

    public synchronized void saveProgress(String id, long time, long duration, boolean completed) {
        if (id == null || id.isEmpty()) return;
        SharedPreferences.Editor ed =
                preferences.edit().putString("last", id).putLong("pos:" + id, Math.max(0, time));
        if (duration > 0) ed.putLong("duration:" + id, duration);
        if (completed) ed.putBoolean("played:" + id, true);
        ed.apply();
        if (completed && autoDelete()) removeDownload(id);
        else changed(false);
    }

    public synchronized void setListened(String id, boolean yes) {
        SharedPreferences.Editor ed = preferences.edit().putBoolean("played:" + id, yes);
        if (!yes) ed.remove("pos:" + id);
        ed.apply();
        ListeningSync.get(app).record(this, id);
        changed(true);
    }

    synchronized String subscriptionName(String key) {
        Source source = sources.get(key);
        return source == null ? "Podcast" : sourceName(source);
    }

    void refreshDownloadCatalog() {
        publishSubscriptions();
        changed(true);
    }

    // Keep the existing API for screens, playback and Android background jobs.
    public String downloadFolderLabel() {
        return episodeDownloads.downloadFolderLabel();
    }

    public String downloadWarning(String id) {
        return episodeDownloads.downloadWarning(id);
    }

    public String downloadIssue(String id) {
        return episodeDownloads.downloadIssue(id);
    }

    public void setDownloadFolder(Uri tree, int grantFlags) throws IOException {
        episodeDownloads.setDownloadFolder(tree, grantFlags);
    }

    public int downloadState(String id) {
        return episodeDownloads.downloadState(id);
    }

    public Map<String, Integer> downloadStates() {
        return episodeDownloads.downloadStates();
    }

    public long localBytes(String id) {
        return episodeDownloads.localBytes(id);
    }

    public boolean downloaded(String id) {
        return episodeDownloads.downloaded(id);
    }

    public long downloadBytes(String id) {
        return episodeDownloads.downloadBytes(id);
    }

    public Uri audioUri(Feed.Episode episode) {
        return episodeDownloads.audioUri(episode);
    }

    public boolean download(Feed.Episode episode) {
        return episodeDownloads.download(episode);
    }

    public void removeDownload(String id) {
        episodeDownloads.removeDownload(id);
    }

    public List<SavedEpisode> savedEpisodes() {
        return episodeDownloads.savedEpisodes();
    }

    public void downloadChanged(long id) {
        episodeDownloads.downloadChanged(id);
    }

    void rescheduleRedirects() {
        episodeDownloads.rescheduleRedirects();
    }

    boolean finishRedirects(BooleanSupplier active) {
        return episodeDownloads.finishRedirects(active);
    }

    void reschedulePlacementIfReady() {
        episodeDownloads.reschedulePlacementIfReady();
    }

    void finishPlacements(BooleanSupplier active) {
        episodeDownloads.finishPlacements(active);
    }

    public File artworkFile(Feed.Episode ep) {
        for (String url : ep.artworkUrls) {
            File f = artFile(url);
            if (f != null) return f;
        }
        Feed f = feed;
        if (f != null && !ep.artworkUrls.contains(f.artwork)) return artFile(f.artwork);
        return null;
    }

    public File artFile(String url) {
        return artwork.artFile(url);
    }

    Bitmap openArtworkPreview(String url) {
        return artwork.openArtworkPreview(url);
    }

    int chapterImportGeneration() {
        return chapterFiles.chapterImportGeneration();
    }

    List<Feed.Chapter> importedChapters(String id) throws IOException {
        return chapterFiles.importedChapters(id);
    }

    void importCommentChapters(String id, String json) throws IOException {
        chapterFiles.importCommentChapters(id, json);
    }

    void importChapters(String id, InputStream input) throws IOException {
        chapterFiles.importChapters(id, input);
    }

    void removeChapterImport(String id) throws IOException {
        chapterFiles.removeChapterImport(id);
    }

    public List<Feed.Chapter> chapters(Feed.Episode episode) throws Exception {
        return chapterFiles.chapters(episode);
    }

    void changed(boolean catalogChanged) {
        app.sendBroadcast(
                new Intent(STATE_ACTION)
                        .setPackage(app.getPackageName())
                        .putExtra(CATALOG_CHANGED, catalogChanged));
    }
}
