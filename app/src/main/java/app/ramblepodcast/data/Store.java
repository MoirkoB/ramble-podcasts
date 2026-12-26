package app.ramblepodcast.data;

import static app.ramblepodcast.data.PodcastHttp.fetch;
import static app.ramblepodcast.data.PodcastHttp.isSafe;
import static app.ramblepodcast.data.StableIds.hash;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.util.AtomicFile;

import app.ramblepodcast.artwork.ArtworkCache;
import app.ramblepodcast.data.PodcastHttp.HttpFailure;
import app.ramblepodcast.data.PodcastHttp.Response;
import app.ramblepodcast.data.backup.BackupCodec;
import app.ramblepodcast.data.backup.OpmlCodec;
import app.ramblepodcast.data.sync.ListeningSync;
import app.ramblepodcast.data.sync.ProgressSyncState;
import app.ramblepodcast.playback.PodcastSpeed;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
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
    public static final String CATALOG_CHANGED = "catalog";
    public static final String CHAPTER_IMPORT_CHANGED = "chapterImportChanged";
    private final ExecutorService scans = Executors.newSingleThreadExecutor();
    private final Set<String> scheduled = ConcurrentHashMap.newKeySet();
    private final LinkedHashMap<String, Source> sources = new LinkedHashMap<>();
    private final Map<String, Feed> catalogs = new HashMap<>();
    private volatile Map<String, String> episodeOwners = Collections.emptyMap();

    private volatile List<String> phonePlaybackOrder = Collections.emptyList();
    public volatile Feed feed, carFeed;
    private volatile Map<String, Feed.Episode> byId = Collections.emptyMap();
    public volatile boolean refreshing, addingSubscription;
    public volatile String error = "", subscriptionAddError = "";
    public static final String SPEED_CHANGED = "podcastSpeedChanged";
    private static final int MAX_FEED_URL_LENGTH = 8192;
    private static final String SUBSCRIPTIONS = "subscriptions:v1";
    private static final String LEGACY_ID_KEY = "legacySubscriptionKey";

    private static final class Source {
        final String key, url;
        final boolean legacy;
        SubscriptionVisibility visibility;

        Source(String url, SubscriptionVisibility visibility, boolean legacy) {
            this.key = hash(url);
            this.url = url;
            this.visibility = visibility;
            this.legacy = legacy;
        }
    }

    public static final class Subscription {
        public final String key, title, displayName, artwork;
        public final SubscriptionVisibility visibility;

        Subscription(
                String key,
                String title,
                String displayName,
                String artwork,
                SubscriptionVisibility visibility) {
            this.key = key;
            this.title = title;
            this.displayName = displayName;
            this.artwork = artwork;
            this.visibility = visibility;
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
        // This preference file stored only the now-removed episode list filters and sort.
        app.deleteSharedPreferences("episode_list");
        preferences
                .edit()
                .remove("scan")
                .remove("autoPlayNext")
                .remove("episodeArtworkColors")
                .remove("downloadOnPlay")
                .apply();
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
                                    SubscriptionVisibility.read(record, true),
                                    record.optBoolean("legacy", false));
                    sources.put(source.key, source);
                }
                return;
            } catch (org.json.JSONException unreadable) {
                sources.clear();
            }
        String previous = preferences.getString("url", "");
        if (!previous.isEmpty()) {
            Source legacy = new Source(previous, new SubscriptionVisibility(true, true), true);
            sources.put(legacy.key, legacy);
            saveSubscriptions();
        }
    }

    private void saveSubscriptions() {
        org.json.JSONArray records = new org.json.JSONArray();
        try {
            for (Source source : sources.values()) {
                org.json.JSONObject record = new org.json.JSONObject();
                source.visibility.write(record.put("url", source.url).put("legacy", source.legacy));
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
        return enabled && isNewRelease(baseline, known, published, newest);
    }

    static boolean isNewRelease(boolean baseline, boolean known, long published, long newest) {
        return !baseline && !known && (published == Long.MIN_VALUE || published >= newest);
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
        List<Feed> phones = new ArrayList<>(), cars = new ArrayList<>();
        int phoneCount = 0, carCount = 0;
        for (Source source : sources.values()) {
            Feed raw = catalogs.get(source.key);
            SubscriptionVisibility visibility = source.visibility;
            if (visibility.phone) phoneCount++;
            if (visibility.car) carCount++;
            if (raw == null) continue;
            Feed withArchives =
                    episodeDownloads.withDownloads(
                            raw, archives.getOrDefault(source.key, Collections.emptyMap()));
            for (Feed.Episode episode : withArchives.episodes) {
                owners.put(episode.id, source.key);
                if (visibility.any()) index.put(episode.id, episode);
            }
            if (visibility.phone) phones.add(withArchives);
            if (visibility.car) cars.add(withArchives);
        }
        episodeOwners = Collections.unmodifiableMap(owners);
        byId = Collections.unmodifiableMap(index);
        feed = combineFeeds(phones, phoneCount);
        carFeed =
                phoneCount == carCount && phones.equals(cars) ? feed : combineFeeds(cars, carCount);
    }

    private static Feed combineFeeds(List<Feed> loaded, int activeCount) {
        if (loaded.isEmpty()) return null;
        if (activeCount == 1) return loaded.get(0);
        List<Feed.Episode> episodes = new ArrayList<>();
        for (Feed item : loaded) episodes.addAll(item.episodes);
        EpisodeDates.sort(episodes, false);
        return new Feed("Ramble", "", episodes);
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
                            source.visibility));
        }
        return answer;
    }

    public synchronized int activeSubscriptionCount() {
        int count = 0;
        for (Source source : sources.values()) if (source.visibility.any()) count++;
        return count;
    }

    public synchronized int visibleSubscriptionCount(SubscriptionVisibility.Surface surface) {
        int count = 0;
        for (Source source : sources.values()) if (source.visibility.enabled(surface)) count++;
        return count;
    }

    public synchronized Feed.Episode findVisible(
            String id, SubscriptionVisibility.Surface surface) {
        Source source = sources.get(episodeSubscriptionKey(id));
        return source != null && source.visibility.enabled(surface) ? find(id) : null;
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

    public synchronized String activeShowArtwork(String key) {
        Source source = sources.get(key);
        Feed f = catalogs.get(key);
        return source != null && source.visibility.car && f != null ? f.artwork : "";
    }

    public synchronized String episodeShowName(String id) {
        Source source = sources.get(episodeSubscriptionKey(id));
        return source == null ? "" : sourceName(source);
    }

    public synchronized String showName(SubscriptionVisibility.Surface surface) {
        Source match = null;
        for (Source source : sources.values())
            if (source.visibility.enabled(surface)) {
                if (match != null) return "Ramble";
                match = source;
            }
        return match == null ? "Ramble" : sourceName(match);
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

    public void setSubscriptionActive(
            String key, SubscriptionVisibility.Surface surface, boolean active) {
        boolean startRefresh;
        synchronized (this) {
            Source source = sources.get(key);
            if (source == null || source.visibility.enabled(surface) == active) return;
            startRefresh = active && (!source.visibility.any() || catalogs.get(key) == null);
            source.visibility = source.visibility.with(surface, active);
            saveSubscriptions();
            publishSubscriptions();
        }
        ScanJob.configure(app);
        changed(true);
        if (startRefresh) refresh();
    }

    public void removeSubscription(String key) {
        synchronized (this) {
            Source source = sources.get(key);
            if (source == null) return;
            SharedPreferences.Editor edit =
                    preferences.edit().putString("subTitle:" + key, originalTitle(source));
            if (source.legacy) {
                edit.remove("url").putString(LEGACY_ID_KEY, key);
            }
            edit.apply();
            source.visibility = new SubscriptionVisibility(false, false);
            sources.remove(key);
            catalogs.remove(key);
            saveSubscriptions();
            catalogFor(source).delete();
            publishSubscriptions();
        }
        ScanJob.configure(app);
        changed(true);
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
                            source.visibility,
                            source.legacy));
        }
        // Preserve the removed migrated feed's identity, but not its RSS link.
        String detachedLegacyKey = preferences.getString(LEGACY_ID_KEY, "");
        for (Source source : sources.values())
            if (source.legacy || source.key.equals(detachedLegacyKey)) {
                detachedLegacyKey = "";
                break;
            }
        return BackupCodec.write(
                new BackupCodec.Document(
                        records,
                        BackupCodec.filter(preferences.getAll(), "library"),
                        BackupCodec.filter(playerSettings.getAll(), "player"),
                        detachedLegacyKey));
    }

    public int restoreBackup(InputStream input) throws IOException {
        BackupCodec.Document backup = BackupCodec.read(input);
        // Validate the entire candidate before changing any preferences or files.
        for (BackupCodec.FeedRecord record : backup.feeds) {
            if (!isSafe(record.url))
                throw new IOException("The backup has an unsupported feed link.");
        }
        synchronized (this) {
            String legacyKey = preferences.getString(LEGACY_ID_KEY, "");
            for (Source existing : sources.values()) if (existing.legacy) legacyKey = existing.key;
            if (!backup.detachedLegacyKey.isEmpty()) {
                Source existing = sources.get(backup.detachedLegacyKey);
                if ((!legacyKey.isEmpty() && !legacyKey.equals(backup.detachedLegacyKey))
                        || (existing != null && !existing.legacy))
                    throw new IOException(
                            "This backup conflicts with an older subscription already on this device.");
            }
            for (BackupCodec.FeedRecord record : backup.feeds) {
                String key = hash(record.url);
                Source old = sources.get(key);
                if (old != null && old.legacy != record.legacy)
                    throw new IOException(
                            "This backup uses an older ID for a feed already on this device.");
                if ((record.legacy && !legacyKey.isEmpty() && !legacyKey.equals(key))
                        || (!record.legacy && legacyKey.equals(key)))
                    throw new IOException(
                            "This backup conflicts with an older subscription already on this"
                                    + " device.");
            }
            SharedPreferences.Editor main = preferences.edit();
            if (!backup.detachedLegacyKey.isEmpty())
                main.putString(LEGACY_ID_KEY, backup.detachedLegacyKey);
            SharedPreferences.Editor labels =
                    app.getSharedPreferences("show_labels", Context.MODE_PRIVATE).edit();
            for (BackupCodec.FeedRecord record : backup.feeds) {
                String key = hash(record.url);
                Source existing = sources.get(key);
                if (existing == null) {
                    existing = new Source(record.url, record.visibility, record.legacy);
                    sources.put(existing.key, existing);
                } else existing.visibility = record.visibility;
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
            if (!newEpisodeNotifications()) NewEpisodeNotifications.cancel(app);
            labels.apply();
            SharedPreferences.Editor player = playerSettings.edit();
            for (BackupCodec.FeedRecord record : backup.feeds) {
                String key = hash(record.url);
                player.putFloat(PodcastSpeed.key(key), PodcastSpeed.restored(backup.player, key));
            }
            player.apply();
            saveSubscriptions();
            publishSubscriptions();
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
                Source candidate =
                        new Source(
                                url,
                                new SubscriptionVisibility(false, false),
                                previouslyLegacy(url));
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

    public boolean autoDownload() {
        return preferences.getBoolean("autoDownload", false);
    }

    public boolean wifiOnly() {
        return preferences.getBoolean("wifi", true);
    }

    public void publishPhonePlaybackOrder(List<String> order) {
        phonePlaybackOrder = order;
    }

    public List<String> phonePlaybackOrder() {
        return phonePlaybackOrder;
    }

    public boolean autoDelete() {
        return preferences.getBoolean("autoDelete", false);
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

    public boolean openPlayerOnLaunch() {
        return preferences.getBoolean("openPlayerOnLaunch", false);
    }

    public void setOpenPlayerOnLaunch(boolean enabled) {
        preferences.edit().putBoolean("openPlayerOnLaunch", enabled).apply();
        changed(false);
    }

    public boolean miniPlayerDismissed(String id) {
        return id.equals(preferences.getString("dismissedMiniEpisode", ""));
    }

    public void dismissMiniPlayer(String id) {
        preferences.edit().putString("dismissedMiniEpisode", id).apply();
        changed(false);
    }

    public void clearMiniPlayerDismissal() {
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

    public boolean newEpisodeNotifications() {
        return preferences.getBoolean("newEpisodeNotifications", true);
    }

    public synchronized void setNewEpisodeNotifications(boolean enabled) {
        preferences.edit().putBoolean("newEpisodeNotifications", enabled).apply();
        if (!enabled) NewEpisodeNotifications.cancel(app);
        changed(false);
    }

    private synchronized void notifyNewEpisodes(NewEpisodeNotifications.Batch batch) {
        if (newEpisodeNotifications()) NewEpisodeNotifications.publish(app, batch);
    }

    public void refresh() {
        refresh(null);
    }

    public void refresh(Runnable done) {
        List<String> active = new ArrayList<>();
        synchronized (this) {
            for (Source source : sources.values())
                if (source.visibility.any() && scheduled.add(source.key)) active.add(source.key);
        }
        if (active.isEmpty()) {
            if (done != null) scans.execute(done);
            return;
        }
        scans.execute(
                () -> {
                    NewEpisodeNotifications.Batch newEpisodes = new NewEpisodeNotifications.Batch();
                    refreshing = true;
                    error = "";
                    changed(false);
                    try {
                        for (String key : active) {
                            Source source;
                            synchronized (this) {
                                source = sources.get(key);
                                if (source != null && !source.visibility.any()) source = null;
                            }
                            if (source == null) continue;
                            try {
                                loadSource(source, false, newEpisodes);
                            } catch (Exception failure) {
                                error = feedError(failure);
                            }
                        }
                    } finally {
                        try {
                            notifyNewEpisodes(newEpisodes);
                        } catch (RuntimeException ignored) {
                            // Notification delivery is independent of feed refresh completion.
                        }
                        scheduled.removeAll(active);
                        refreshing = false;
                        changed(false);
                        if (done != null) done.run();
                    }
                });
    }

    private boolean previouslyLegacy(String url) {
        return hash(url).equals(preferences.getString(LEGACY_ID_KEY, ""));
    }

    public synchronized void addSubscription(String url) {
        if (addingSubscription) return;
        String value = url.trim();
        if (value.length() > MAX_FEED_URL_LENGTH || !isSafe(value)) {
            subscriptionAddError = "Enter a valid HTTPS podcast feed URL.";
            changed(false);
            return;
        }
        Source source =
                new Source(value, new SubscriptionVisibility(true, true), previouslyLegacy(value));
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
                        loadSource(source, true, null);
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

    private void loadSource(Source source, boolean adding, NewEpisodeNotifications.Batch newEpisodes) throws Exception {
        Response response =
                fetch(
                        source.url,
                        24 * 1024 * 1024,
                        "application/rss+xml, application/atom+xml, application/xml, text/xml");
        Feed fetched =
                namespace(
                        source, Feed.parse(new ByteArrayInputStream(response.bytes), response.url));
        synchronized (this) {
            if (!adding && (sources.get(source.key) != source || !source.visibility.any()))
                return; // The subscription may have been removed or switched off during the
                        // request.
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
                long published = EpisodeDates.timestamp(episode.date);
                boolean newRelease = isNewRelease(baseline, known.contains(episode.id), published, priorNewest);
                if (newRelease) {
                    if (newEpisodes != null) newEpisodes.add(sourceName(source), episode.title);
                    if (shouldAutoDownload(baseline, known.contains(episode.id), autoDownload(), published, priorNewest)) download(episode);
                }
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

    private static final String SYNC_OWN = "sync-own:", SYNC_SEEN = "sync-seen:";
    private String syncProtectedId;
    private final Map<String, Long> syncedRevisions = new HashMap<>();
    private long syncedRevision;

    public synchronized void protectSyncPosition(String id) {
        syncProtectedId = id;
    }

    public synchronized long remoteProgressRevision(String id) {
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

    public synchronized Map<String, ProgressSyncState.Entry> ownSyncProgress(String device) {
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

    public synchronized boolean recordLocalSyncProgress(String id, String device) {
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

    public synchronized void mergeSyncProgress(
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

    public synchronized String subscriptionName(String key) {
        Source source = sources.get(key);
        if (source != null) return sourceName(source);
        String alias =
                app.getSharedPreferences("show_labels", Context.MODE_PRIVATE).getString(key, "");
        return alias == null || alias.trim().isEmpty()
                ? preferences.getString("subTitle:" + key, "Podcast")
                : alias;
    }

    public void refreshDownloadCatalog() {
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
        String cover;
        synchronized (this) {
            Feed owner = catalogs.get(episodeSubscriptionKey(ep.id));
            cover = owner == null ? "" : owner.artwork;
        }
        if (!ep.artworkUrls.contains(cover)) return artFile(cover);
        return null;
    }

    public File artFile(String url) {
        return artwork.artFile(url);
    }

    public Bitmap openArtworkPreview(String url) {
        return artwork.openArtworkPreview(url);
    }

    public int chapterImportGeneration() {
        return chapterFiles.chapterImportGeneration();
    }

    public List<Feed.Chapter> importedChapters(String id) throws IOException {
        return chapterFiles.importedChapters(id);
    }

    public void importCommentChapters(String id, String json) throws IOException {
        chapterFiles.importCommentChapters(id, json);
    }

    public void importChapters(String id, InputStream input) throws IOException {
        chapterFiles.importChapters(id, input);
    }

    public void removeChapterImport(String id) throws IOException {
        chapterFiles.removeChapterImport(id);
    }

    public List<Feed.Chapter> chapters(Feed.Episode episode) throws Exception {
        return chapterFiles.chapters(episode);
    }

    public void changed(boolean catalogChanged) {
        app.sendBroadcast(
                new Intent(STATE_ACTION)
                        .setPackage(app.getPackageName())
                        .putExtra(CATALOG_CHANGED, catalogChanged));
    }
}
