package app.singleshow.podcast;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.session.MediaSessionCompat;
import androidx.media.MediaBrowserServiceCompat;
import androidx.media.MediaSessionManager.RemoteUserInfo;
import androidx.media.utils.MediaConstants;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Native media browse tree and one player shared by the phone, system, and Android Auto. */
public final class Playback extends MediaBrowserServiceCompat {
    private static final String ROOT = "browse:home";
    private static final String RECENT = "browse:recent";
    private static final String EPISODES = "browse:episodes";
    private static final String DOWNLOADS = "browse:downloads";
    private static final String EPISODE_PAGE = "browse:episodes:";
    private static final String DOWNLOAD_PAGE = "browse:downloads:";
    private static final String UNPLAYED = "browse:unplayed";
    private static final String PLAYED = "browse:played";
    private static final String UNPLAYED_PAGE = "browse:unplayed:";
    private static final String UNPLAYED_NEWEST = UNPLAYED_PAGE + "newest";
    private static final String PLAYED_PAGE = "browse:played:";
    private static final int PAGE_SIZE = CarPodcastRoute.PAGE_SIZE;
    private static final String CHANNEL = "podcast-playback";
    private static final int NOTIFICATION = 11;
    private static final String TOGGLE = "app.singleshow.podcast.PLAY_PAUSE";
    static final String DISMISS_MINI_ACTION = "app.singleshow.podcast.DISMISS_MINI_PLAYER";
    private static final String STOP = "app.singleshow.podcast.STOP_PLAYBACK";
    private static final String BACK = "app.singleshow.podcast.REWIND_15";
    private static final String FORWARD = "app.singleshow.podcast.FORWARD_30";
    public static final String SPEED_ACTION = "app.singleshow.podcast.SPEED";
    private static final String CYCLE_SPEED = "app.singleshow.podcast.CYCLE_SPEED";
    private static final String CAR_DOWNLOAD = "app.singleshow.podcast.CAR_DOWNLOAD";
    private static final String CAR_MARK_PLAYED = "app.singleshow.podcast.CAR_MARK_PLAYED";
    private static final String CAR_MARK_UNPLAYED = "app.singleshow.podcast.CAR_MARK_UNPLAYED";
    private static final String SPEED_KEY = "speed";
    static final String ADVANCED_FROM_KEY = "app.singleshow.podcast.ADVANCED_FROM";
    static final String ADVANCED_TO_KEY = "app.singleshow.podcast.ADVANCED_TO";
    private static final String START_TOKEN = "privateStartToken";
    private static final String DOWNLOAD_STATUS = "android.media.extra.DOWNLOAD_STATUS";

    private static final String PLAYABLE_STYLE = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT";
    private static final String BROWSABLE_STYLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT";
    private static final long PLAYER_COMMANDS = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PLAY_PAUSE
            | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID
            | PlaybackState.ACTION_PLAY_FROM_SEARCH | PlaybackState.ACTION_SEEK_TO
            | PlaybackState.ACTION_FAST_FORWARD | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_STOP;

    private final String startToken = UUID.randomUUID().toString();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<String> loadedPages = new LinkedHashSet<>();
    private final ExecutorService browserWorker = Executors.newSingleThreadExecutor();
    private final ExecutorService artworkWorker = Executors.newSingleThreadExecutor();
    private Future<?> sessionArtworkLoad;
    private List<String> sessionArtworkUrls = Collections.emptyList();
    private String sessionArtworkId;
    private Bitmap sessionArtwork;
    private long sessionArtworkGeneration, retryArtworkAfter;
    private final Map<String,List<String>> carPlaybackOrders =
            Collections.synchronizedMap(new java.util.LinkedHashMap<String,List<String>>(16, .75f, true) {
                @Override protected boolean removeEldestEntry(Map.Entry<String,List<String>> eldest) { return size() > 150; }
            });
    private List<String> pinnedCarOrder;
    private String continuationScope;
    private String advancedFrom, advancedTo;
    private boolean streamingSource;
    private boolean playbackDownloadRequested;
    private java.util.concurrent.atomic.AtomicBoolean finishedPlaybackDownload = new java.util.concurrent.atomic.AtomicBoolean();
    private boolean destroyed;
    private int carDownloadState = Store.NONE;
    private final AudioAttributes attributes = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    private Store store;
    private ListeningSync listeningSync;
    private long playbackSyncRevision;
    private long pendingPlay;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private NotificationManager notifications;
    private MediaSession session;
    private MediaPlayer player;
    private Feed.Episode current;
    private PendingIntent launchActivity;
    private boolean ready;
    private boolean playerRunning;
    private boolean wanted;
    private boolean hasFocus;
    private boolean focusRequested;
    private boolean resumeAfterFocusLoss;
    private boolean seeking;
    private boolean inForeground;
    private boolean started;
    private boolean ended;
    private boolean explicitSeekDuringLoad;
    private boolean requestedInitialRefresh;
    private long positionMs;
    private long requestedSeek = -1;
    private long queuedSeek = -1;
    private int state = PlaybackState.STATE_NONE;
    private String stateError;
    private float preferredSpeed = PodcastSpeed.DEFAULT;
    private float actualSpeed = 1f;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (state != PlaybackState.STATE_PLAYING) return;
            savePosition();
            handler.postDelayed(this, 5_000L);
        }
    };
    private final Runnable idle = () -> {
        if (state == PlaybackState.STATE_PLAYING || wanted) return;
        releasePlayer();
        notifications.cancel(NOTIFICATION);
        startStop(false);
    };
    private final BroadcastReceiver storeChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            boolean catalog = intent.getBooleanExtra("catalog", false);
            if (catalog || intent.getBooleanExtra(Store.SPEED_CHANGED, false)) syncSpeed();
            if (!catalog) return;
            if (current != null) {
                Feed.Episode updated = store.find(current.id);
                if (updated != null) {
                    current = updated;
                    publishMetadata();
                    refreshCarDownloadState();
                } else {
                    stopPlayback();
                    current = null;
                    preferredSpeed = PodcastSpeed.DEFAULT;
                    positionMs = 0;
                    clearSessionArtwork();
                    session.setMetadata(null);
                    session.setActive(false);
                    publish(PlaybackState.STATE_NONE, null);
                }
            } else {
                restoreLastItem();
                if (current == null && store.feed != null) publish(PlaybackState.STATE_NONE, null);
            }
            refreshBrowse();
        }
    };
    private final BroadcastReceiver routeChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) pause(false);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        store = Store.get(this);
        listeningSync = ListeningSync.get(this);
        audio = getSystemService(AudioManager.class);
        notifications = getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Podcast playback", NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        notifications.createNotificationChannel(channel);
        launchActivity = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes).setAcceptsDelayedFocusGain(true).setWillPauseWhenDucked(true)
                .setOnAudioFocusChangeListener(this::onFocus, handler).build();
        session = new MediaSession(this, getString(R.string.app_name));
        session.setSessionActivity(launchActivity);
        session.setCallback(new Controls(), handler);
        // Keep the existing platform session (and phone controller) and add the
        // AndroidX browser protocol needed for per-row car actions.
        setSessionToken(MediaSessionCompat.Token.fromToken(session.getSessionToken()));
        register(storeChanges, Store.STATE_ACTION);
        register(routeChanges, AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        restoreLastItem();
        if (current == null) {
            if (store.hasFeed()) publish(PlaybackState.STATE_NONE, null);
            else publish(PlaybackState.STATE_ERROR, "Add a podcast in the phone app.");
        }
    }

    private void register(BroadcastReceiver receiver, String action) {
        IntentFilter filter = new IntentFilter(action);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver, filter);
    }

    @Override public BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle rootHints) {
        if (!CarClients.allows(this, clientPackageName, clientUid)) return null;
        if (store.feed == null && store.hasFeed() && !requestedInitialRefresh) {
            requestedInitialRefresh = true;
            store.refresh();
        }
        Bundle styles = new Bundle();
        styles.putInt(PLAYABLE_STYLE, 1); // list, not grid
        styles.putInt(BROWSABLE_STYLE, 1);
        if (rootHints != null && rootHints.getInt(MediaConstants.BROWSER_ROOT_HINTS_KEY_CUSTOM_BROWSER_ACTION_LIMIT) > 0) {
            ArrayList<Bundle> actions = new ArrayList<>();
            actions.add(browseAction(CAR_DOWNLOAD, "Download", "ic_player_download"));
            actions.add(browseAction(CAR_MARK_PLAYED, "Mark played", "ic_player_played"));
            actions.add(browseAction(CAR_MARK_UNPLAYED, "Mark unplayed", "ic_player_unplayed"));
            styles.putParcelableArrayList(MediaConstants.BROWSER_SERVICE_EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ROOT_LIST, actions);
        }
        boolean recent = rootHints != null && rootHints.getBoolean(BrowserRoot.EXTRA_RECENT);
        return new BrowserRoot(recent ? RECENT : ROOT, styles);
    }

    @Override public void onLoadChildren(String parentId, Result<List<MediaBrowserCompat.MediaItem>> result) {
        if (ROOT.equals(parentId)) {
            List<MediaBrowserCompat.MediaItem> tabs = new ArrayList<>();
            tabs.add(folder(CarPodcastRoute.PODCASTS, "Podcasts", R.drawable.ic_car_tab_podcasts));
            tabs.add(folder(EPISODES, "Episodes", R.drawable.ic_car_tab_episodes));
            tabs.add(folder(DOWNLOADS, "Downloads", R.drawable.ic_car_tab_downloads));
            tabs.add(folder(UNPLAYED, "Unplayed", R.drawable.ic_car_tab_unplayed));
            result.sendResult(tabs);
            return;
        }
        int podcastOffset = CarPodcastRoute.podcastsOffset(parentId);
        if (podcastOffset >= 0) {
            if (loadedPages.size()<150) loadedPages.add(parentId);
            result.sendResult(podcastFolders(podcastOffset));
            return;
        }
        CarPodcastRoute show = CarPodcastRoute.parseShow(parentId);
        final int actionLimit = browserActionLimit();
        if (RECENT.equals(parentId)) {
            Feed.Episode recent = store.find(store.lastId());
            result.sendResult(recent == null ? Collections.emptyList() : Collections.singletonList(browseItem(recent, store.downloadState(recent.id), actionLimit)));
            return;
        }
        boolean downloads = DOWNLOADS.equals(parentId) || parentId.startsWith(DOWNLOAD_PAGE);
        boolean unplayed = UNPLAYED.equals(parentId) || parentId.startsWith(UNPLAYED_PAGE);
        boolean newestFirst = UNPLAYED_NEWEST.equals(parentId);
        boolean played = PLAYED.equals(parentId) || parentId.startsWith(PLAYED_PAGE);
        if (show == null && !downloads && !unplayed && !played && !EPISODES.equals(parentId) && !parentId.startsWith(EPISODE_PAGE)) {
            result.sendResult(Collections.emptyList());
            return;
        }
        String prefix = downloads ? DOWNLOAD_PAGE : unplayed ? UNPLAYED_PAGE : played ? PLAYED_PAGE : EPISODE_PAGE;
        int offset = show == null ? 0 : show.offset;
        if (show == null && parentId.startsWith(prefix) && !UNPLAYED_NEWEST.equals(parentId)) {
            try {
                String suffix = parentId.substring(prefix.length());
                if (unplayed && (suffix.startsWith("newest:") || suffix.startsWith("oldest:"))) {
                    newestFirst = suffix.startsWith("newest:");
                    suffix = suffix.substring(suffix.indexOf(':') + 1);
                }
                offset = Integer.parseInt(suffix);
                if (offset < PAGE_SIZE || offset % PAGE_SIZE != 0 || offset > 100_000) {
                    result.sendResult(Collections.emptyList());
                    return;
                }
            } catch (NumberFormatException ignored) {
                result.sendResult(Collections.emptyList());
                return;
            }
        }
        if (loadedPages.size() < 150) loadedPages.add(parentId);
        int start = offset;
        final boolean newest = newestFirst;
        final String sort = newest ? "newest" : "oldest";
        final boolean trackOrder = unplayed || store.autoPlayNext();
        String scope = show != null ? "show:" + show.key
                : downloads ? "downloads" : unplayed ? "unplayed-" + sort : played ? "played" : "all";
        result.detach();
        browserWorker.execute(() -> {
            List<MediaBrowserCompat.MediaItem> items = new ArrayList<>();
            Map<String, Integer> downloadsSnapshot = store.downloadStates();
            List<String> order = trackOrder ? new ArrayList<>() : null;
            int i = 0, visible = 0;
            boolean hasMore = false;
            if (UNPLAYED.equals(parentId)) items.add(folder(UNPLAYED_NEWEST, "Show newest first"));
            List<Feed.Episode> candidates = unplayed ? PlaybackOrder.dateOrder(list(), newest) : list();
            for (Feed.Episode episode : candidates) {
                if (Thread.currentThread().isInterrupted()) return;
                if (show != null && !show.key.equals(store.episodeSubscriptionKey(episode.id))) continue;
                int download = downloadsSnapshot.getOrDefault(episode.id, Store.NONE);
                if (downloads && download != Store.DOWNLOADED) continue;
                if ((unplayed && store.listened(episode.id)) || (played && !store.listened(episode.id))) continue;
                if (order != null) order.add(episode.id);
                if (i++ < start) continue;
                if (visible++ >= PAGE_SIZE) {
                    hasMore = true;
                    if (order == null) break;
                    continue;
                }
                String id = order == null ? episode.id : PlaybackOrder.carMediaId(scope, episode.id);
                items.add(browseItem(episode, download, actionLimit, id));
            }
            if (order != null) carPlaybackOrders.put(scope, Collections.unmodifiableList(order));
            if (hasMore) {
                String next = show == null ? prefix + (unplayed ? sort + ":" : "") + (start + PAGE_SIZE)
                        : CarPodcastRoute.show(show.key, start + PAGE_SIZE);
                items.add(folder(next, unplayed ? "More episodes" : "Older episodes"));
            }
            handler.post(() -> {
                if (!destroyed) result.sendResult(items);
            });
        });
    }

    private List<MediaBrowserCompat.MediaItem> podcastFolders(int offset) {
        List<Store.Subscription> active = new ArrayList<>();
        for (Store.Subscription source : store.subscriptions()) if (source.active) active.add(source);
        List<MediaBrowserCompat.MediaItem> items = new ArrayList<>();
        int end = Math.min(active.size(), offset + CarPodcastRoute.SHOWS_PER_PAGE);
        for (int i = offset; i < end; i++) {
            Store.Subscription source = active.get(i);
            items.add(showFolder(source));
        }
        if (offset == 0) {
            items.add(folder(EPISODES, "All episodes", R.drawable.ic_car_tab_episodes));
            items.add(folder(PLAYED, "Played episodes", R.drawable.ic_car_tab_played));
        }
        if (end < active.size()) items.add(folder(CarPodcastRoute.podcasts(end),"More podcasts",R.drawable.ic_car_tab_podcasts));
        return items;
    }

    private MediaBrowserCompat.MediaItem showFolder(Store.Subscription source) {
        return folderItem(CarPodcastRoute.show(source.key,0), shortText(source.displayName), ArtworkProvider.showUri(this,source));
    }

    @Override public void onLoadItem(String itemId, Result<MediaBrowserCompat.MediaItem> result) {
        CarPodcastRoute show = CarPodcastRoute.parseShow(itemId);
        if (show != null && show.offset == 0) {
            for (Store.Subscription source : store.subscriptions()) {
                if (source.active && source.key.equals(show.key)) {
                    result.sendResult(showFolder(source));
                    return;
                }
            }
            result.sendResult(null);
            return;
        }
        Feed.Episode episode = store.find(PlaybackOrder.episodeId(itemId));
        if (episode == null) {
            result.sendResult(null);
            return;
        }
        int limit = browserActionLimit();
        result.detach();
        browserWorker.execute(() -> {
            MediaBrowserCompat.MediaItem item = browseItem(episode, store.downloadState(episode.id), limit, itemId);
            handler.post(() -> {
                if (!destroyed) result.sendResult(item);
            });
        });
    }

    private MediaBrowserCompat.MediaItem folder(String id, String title) {
        return folderItem(id, title, ArtworkProvider.uri(this, null));
    }

    private MediaBrowserCompat.MediaItem folder(String id, String title, int tabIcon) {
        // Car hosts tint the icon's alpha mask; full-bleed cover art becomes a solid block.
        Uri icon = new Uri.Builder().scheme(android.content.ContentResolver.SCHEME_ANDROID_RESOURCE)
                .authority(getPackageName()).appendPath(Integer.toString(tabIcon)).build();
        return folderItem(id, title, icon);
    }

    private static MediaBrowserCompat.MediaItem folderItem(String id, String title, Uri icon) {
        return new MediaBrowserCompat.MediaItem(new MediaDescriptionCompat.Builder().setMediaId(id)
                .setTitle(title).setIconUri(icon).build(), MediaBrowserCompat.MediaItem.FLAG_BROWSABLE);
    }

    private Bundle browseAction(String action, String label, String icon) {
        Bundle description = new Bundle();
        description.putString(MediaConstants.EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ID, action);
        description.putString(MediaConstants.EXTRAS_KEY_CUSTOM_BROWSER_ACTION_LABEL, label);
        description.putString(MediaConstants.EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ICON_URI,
                "android.resource://" + getPackageName() + "/drawable/" + icon);
        return description;
    }

    private int browserActionLimit() {
        try {
            Bundle hints = getBrowserRootHints();
            return hints == null ? 0 : hints.getInt(MediaConstants.BROWSER_ROOT_HINTS_KEY_CUSTOM_BROWSER_ACTION_LIMIT);
        } catch (IllegalStateException ignored) {
            return 0;
        }
    }

    @Override public void onCustomAction(String action, Bundle extras, Result<Bundle> result) {
        RemoteUserInfo caller = getCurrentBrowserInfo();
        if (!CarClients.allows(this, caller.getPackageName(), caller.getUid()) || !isEpisodeAction(action)) {
            result.sendError(null);
            return;
        }
        String id = extras == null ? null : extras.getString(MediaConstants.EXTRAS_KEY_CUSTOM_BROWSER_ACTION_MEDIA_ITEM_ID);
        Feed.Episode episode = id == null ? null : store.find(PlaybackOrder.episodeId(id));
        if (episode == null) {
            result.sendError(actionReply(null, "Episode unavailable."));
            return;
        }
        result.detach();
        browserWorker.execute(() -> {
            boolean ok = applyEpisodeAction(episode, action);
            Bundle reply = actionReply(id, episodeActionMessage(action, ok));
            handler.post(() -> {
                if (!destroyed) {
                    if (ok) result.sendResult(reply); else result.sendError(reply);
                }
            });
        });
    }

    private static Bundle actionReply(String id, String message) {
        Bundle reply = new Bundle();
        if (id != null) reply.putString(MediaConstants.EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_REFRESH_ITEM, id);
        reply.putString(MediaConstants.EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_MESSAGE, message);
        return reply;
    }

    private static boolean isEpisodeAction(String action) {
        return CAR_DOWNLOAD.equals(action) || CAR_MARK_PLAYED.equals(action) || CAR_MARK_UNPLAYED.equals(action);
    }

    private boolean applyEpisodeAction(Feed.Episode episode, String action) {
        if (CAR_DOWNLOAD.equals(action)) return store.download(episode);
        boolean marked = CAR_MARK_PLAYED.equals(action);
        if (marked != store.listened(episode.id)) store.setListened(episode.id, marked);
        return true;
    }

    private static String episodeActionMessage(String action, boolean ok) {
        if (CAR_DOWNLOAD.equals(action)) return ok ? "Download queued." : "Couldn’t queue download.";
        return CAR_MARK_PLAYED.equals(action) ? "Marked played." : "Marked unplayed.";
    }

    private MediaBrowserCompat.MediaItem browseItem(Feed.Episode episode, int download, int actionLimit) {
        return browseItem(episode, download, actionLimit, episode.id);
    }

    private MediaBrowserCompat.MediaItem browseItem(Feed.Episode episode, int download, int actionLimit, String itemId) {
        Bundle details = new Bundle();
        details.putLong(DOWNLOAD_STATUS, mediaDownloadStatus(download));
        long position = store.position(episode.id);
        long knownDuration = store.duration(episode.id);
        long duration = knownDuration > 0 ? knownDuration : episode.durationMs;
        boolean played = store.listened(episode.id);
        details.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_STATUS, played
                ? MediaConstants.DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_FULLY_PLAYED
                : position > 0 ? MediaConstants.DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED
                : MediaConstants.DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_NOT_PLAYED);
        if (played || duration > 0) details.putDouble(MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_PERCENTAGE,
                played ? 1d : Math.min(.99, ListeningProgress.fraction(position, duration, 0, 0)));
        if (actionLimit > 0) {
            ArrayList<String> actions = new ArrayList<>();
            if (download != Store.PENDING && download != Store.DOWNLOADED) actions.add(CAR_DOWNLOAD);
            if (actions.size() < actionLimit) actions.add(played ? CAR_MARK_UNPLAYED : CAR_MARK_PLAYED);
            details.putStringArrayList(MediaConstants.DESCRIPTION_EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ID_LIST, actions);
        }
        return new MediaBrowserCompat.MediaItem(new MediaDescriptionCompat.Builder()
                .setMediaId(itemId).setTitle(shortText(episode.title))
                .setSubtitle(browseSubtitle(episode, duration))
                .setIconUri(ArtworkProvider.uri(this, episode)).setExtras(details).build(),
                MediaBrowserCompat.MediaItem.FLAG_PLAYABLE);
    }

    private String browseSubtitle(Feed.Episode episode, long duration) {
        String source = episodeShowTitle(episode);
        if (duration <= 0) return shortText(source);
        String time = displayDuration(duration);
        return store.activeSubscriptionCount() > 1 ? shortText(time + " · " + source) : time;
    }

    private static long mediaDownloadStatus(int state) {
        if (state == Store.DOWNLOADED) return 2;
        if (state == Store.PENDING) return 1;
        return 0;
    }

    private static String displayDuration(long ms) {
        long minutes = ms / 60_000L;
        if (minutes == 0) return Math.max(1, ms / 1000L) + " sec";
        return minutes >= 60 ? minutes / 60 + " hr " + minutes % 60 + " min" : minutes + " min";
    }

    private void refreshBrowse() {
        notifyChildrenChanged(RECENT);
        notifyChildrenChanged(EPISODES);
        notifyChildrenChanged(DOWNLOADS);
        notifyChildrenChanged(UNPLAYED);
        notifyChildrenChanged(PLAYED);
        notifyChildrenChanged(CarPodcastRoute.PODCASTS);
        for (String id : loadedPages) {
            if (!EPISODES.equals(id) && !DOWNLOADS.equals(id) && !UNPLAYED.equals(id) && !PLAYED.equals(id)
                    && !CarPodcastRoute.PODCASTS.equals(id)) notifyChildrenChanged(id);
        }
    }

    private List<Feed.Episode> list() {
        Feed feed = store.feed;
        return feed == null ? Collections.emptyList() : feed.episodes;
    }

    private String showTitle() {
        return store.showName(store.feed);
    }

    private String episodeShowTitle(Feed.Episode episode) {
        String source = episode == null ? "" : store.episodeShowName(episode.id);
        return source == null || source.trim().isEmpty() ? showTitle() : source;
    }

    private static String shortText(String s) {
        if (s.length() <= 220) return s;
        int end = Character.isHighSurrogate(s.charAt(219)) ? 219 : 220;
        return s.substring(0, end) + "…";
    }

    private final class Controls extends MediaSession.Callback {
        @Override public void onPlay() {
            if (session.getCurrentControllerInfo().getUid() == android.os.Process.myUid())
                continuationScope = PlaybackOrder.PHONE;
            playResume();
        }
        @Override public void onPlayFromMediaId(String id, Bundle extras) { chooseAt(id, true, extras); }
        @Override public void onPrepareFromMediaId(String id, Bundle extras) { chooseAt(id, false, extras); }
        @Override public void onPlayFromSearch(String query, Bundle extras) { search(query, true); }
        @Override public void onPrepareFromSearch(String query, Bundle extras) { search(query, false); }
        @Override public void onPause() { pause(false); }
        @Override public void onStop() { stopPlayback(); }
        @Override public void onSeekTo(long ms) { seek(ms); }
        @Override public void onRewind() { seek(position() - 15_000L); }
        @Override public void onFastForward() { seek(position() + 30_000L); }
        @Override public void onSkipToNext() { skip(true); }
        @Override public void onSkipToPrevious() { skip(false); }
        @Override public void onSetPlaybackSpeed(float speed) { setSpeed(speed); }
        @Override public void onCustomAction(String action, Bundle extras) {
            if (BACK.equals(action)) onRewind();
            else if (FORWARD.equals(action)) onFastForward();
            else if (SPEED_ACTION.equals(action) && extras != null) setSpeed(extras.getFloat(SPEED_KEY, 1f));
            else if (CYCLE_SPEED.equals(action)) cycleSpeed();
            else if (DISMISS_MINI_ACTION.equals(action) && current != null && extras != null
                    && current.id.equals(extras.getString(MediaMetadata.METADATA_KEY_MEDIA_ID))
                    && session.getCurrentControllerInfo().getUid() == android.os.Process.myUid()) {
                store.dismissMiniPlayer(current.id);
                stopPlayback();
            }
            else if (isEpisodeAction(action) && current != null) {
                android.media.session.MediaSessionManager.RemoteUserInfo caller = session.getCurrentControllerInfo();
                if (!CarClients.allows(Playback.this, caller.getPackageName(), caller.getUid())) return;
                if (CAR_DOWNLOAD.equals(action) && (carDownloadState == Store.PENDING || carDownloadState == Store.DOWNLOADED)) return;
                Feed.Episode episode = current;
                browserWorker.execute(() -> applyEpisodeAction(episode, action));
            }
        }
    }

    private void setSpeed(float speed) {
        if (current == null || !PodcastSpeed.valid(speed)) return;
        store.setEpisodeSpeed(current.id, speed);
        syncSpeed();
    }

    private void syncSpeed() {
        if (current == null) return;
        float speed = store.episodeSpeed(current.id);
        if (speed == preferredSpeed) return;
        preferredSpeed = speed;
        // Nonzero PlaybackParams speed starts a paused player; apply only if already playing.
        // A running player can be temporarily buffering; its published state
        // does not tell us whether applying a speed would start paused audio.
        if (player != null && ready && wanted && playerRunning && hasFocus) applySpeed();
        publish(state, stateError);
    }

    private int carSpeedIcon(float speed) {
        android.content.res.TypedArray icons = getResources().obtainTypedArray(R.array.car_speed_icons);
        try {
            return icons.getResourceId(CarPlaybackSpeed.iconIndex(speed), R.drawable.ic_player_speed);
        } finally {
            icons.recycle();
        }
    }

    private void cycleSpeed() {
        setSpeed(CarPlaybackSpeed.next(preferredSpeed));
    }

    private void applySpeed() {
        try {
            player.setPlaybackParams(player.getPlaybackParams().setAudioFallbackMode(
                    android.media.PlaybackParams.AUDIO_FALLBACK_MODE_DEFAULT).setSpeed(preferredSpeed));
        } catch (IllegalArgumentException | IllegalStateException ignored) {
            // Unsupported device/decoder speed; the setting still applies to other episodes.
        }
        try { actualSpeed = player.getPlaybackParams().getSpeed(); }
        catch (IllegalArgumentException | IllegalStateException ignored) { actualSpeed = 1f; }
    }

    private void restoreLastItem() {
        Feed.Episode last = store.find(store.lastId());
        if (last == null || current != null) return;
        current = last;
        preferredSpeed = store.episodeSpeed(last.id);
        carDownloadState = Store.NONE;
        refreshCarDownloadState();
        positionMs = store.position(last.id);
        playbackSyncRevision = store.remoteProgressRevision(last.id);
        ended = store.listened(last.id) && current.durationMs > 0 && positionMs >= current.durationMs;
        publishMetadata();
        session.setActive(true);
        publish(PlaybackState.STATE_PAUSED, null);
    }

    private Feed.Episode resumeCandidate() {
        Feed.Episode last = store.find(store.lastId());
        if (last != null && !store.listened(last.id)) return last;
        for (Feed.Episode episode : list()) if (!store.listened(episode.id)) return episode;
        return list().isEmpty() ? null : list().get(0);
    }

    private void playResume() { afterSync(this::playResumeLocal); }

    private void afterSync(Runnable play) {
        long sequence = ++pendingPlay;
        if (!listeningSync.enabled() || wanted || playerRunning) {
            play.run();
            return;
        }
        // Never block offline playback. Whichever finishes first (sync or the deadline) wins.
        Runnable resume = () -> {
            if (destroyed || pendingPlay != sequence) return;
            pendingPlay++;
            play.run();
        };
        handler.postDelayed(resume, 900L);
        listeningSync.kick(() -> {
            handler.removeCallbacks(resume);
            resume.run();
        });
    }

    private boolean remotePositionChanged(Feed.Episode episode) {
        return current != null && current.id.equals(episode.id)
                && playbackSyncRevision != store.remoteProgressRevision(episode.id);
    }

    private void playResumeLocal() {
        if (current != null) {
            if (remotePositionChanged(current)) {
                choose(current,true);
                return;
            }
            if (player != null && !ended) {
                requestPlay();
            } else {
                boolean restart = ended;
                long restore = restart ? 0 : positionMs;
                prepare(current, restore, true);
            }
            return;
        }
        choose(resumeCandidate(), true);
    }

    private void search(String query, boolean play) {
        continuationScope = null;
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        Feed feed = store.feed;
        if (needle.isEmpty() || showTitle().toLowerCase(Locale.ROOT).equals(needle)
                || (feed != null && feed.title.toLowerCase(Locale.ROOT).equals(needle))) {
            if (play) playResume(); else choose(resumeCandidate(), false);
            return;
        }
        Feed.Episode partial = null;
        for (Feed.Episode episode : list()) {
            String title = episode.title.toLowerCase(Locale.ROOT);
            if (title.equals(needle)) { choose(episode, play); return; }
            if (partial == null && (title.contains(needle) || needle.contains(title))) partial = episode;
        }
        choose(partial, play);
    }

    private int currentIndex(List<Feed.Episode> episodes) {
        if (current == null) return -1;
        for (int i = 0; i < episodes.size(); i++) {
            if (episodes.get(i).id.equals(current.id)) return i;
        }
        return -1;
    }

    private void skip(boolean next) {
        List<Feed.Episode> episodes = list();
        int index = currentIndex(episodes);
        if (!next && position() > 5_000L) { seek(0); return; }
        // Feed is normally newest first; "Next" follows the displayed list.
        int adjacent = index + (next ? 1 : -1);
        if (index >= 0 && adjacent >= 0 && adjacent < episodes.size()) choose(episodes.get(adjacent), true);
    }

    private void chooseAt(String mediaId, boolean play, Bundle extras) {
        long offset = extras == null ? -1 : extras.getLong("startMs", -1);
        String id = PlaybackOrder.episodeId(mediaId);
        Feed.Episode episode = store.find(id);
        if (episode != null) {
            String carScope = PlaybackOrder.scopeOf(mediaId);
            if (carScope != null) {
                continuationScope = carScope;
                pinnedCarOrder = carPlaybackOrders.get(carScope);
            }
            else if (session.getCurrentControllerInfo().getUid() == android.os.Process.myUid())
                continuationScope = PlaybackOrder.PHONE;
            else if (current == null || !current.id.equals(id)) continuationScope = null;
        }
        if (play && offset < 0) {
            afterSync(() -> choose(episode,true));
            return;
        }
        pendingPlay++;
        if (episode == null || offset < 0 || offset > Integer.MAX_VALUE) {
            choose(episode, play);
            return;
        }
        if (current != null && id.equals(current.id) && player != null && !ended && !remotePositionChanged(episode)) {
            seek(offset);
            if (play) requestPlay();
            return;
        }
        prepare(episode, offset, play, true);
    }

    private void choose(Feed.Episode episode, boolean play) {
        if (episode == null) {
            if (play && state != PlaybackState.STATE_PLAYING) {
                publish(current != null || store.hasFeed() ? PlaybackState.STATE_ERROR : PlaybackState.STATE_NONE,
                        store.hasFeed() ? "Episode unavailable." : "Add a podcast on your phone.");
            }
            return;
        }
        if (current != null && episode.id.equals(current.id) && player != null && !ended && !remotePositionChanged(episode)) {
            if (play) requestPlay();
            return;
        }
        long resume = store.position(episode.id);
        if (store.listened(episode.id) && (resume >= episode.durationMs || ended
                && current != null && current.id.equals(episode.id) && !remotePositionChanged(episode))) resume = 0L;
        prepare(episode, Math.max(0, resume), play);
    }

    private void prepare(Feed.Episode episode, long resume, boolean play) {
        prepare(episode, resume, play, false);
    }

    private void prepare(Feed.Episode episode, long resume, boolean play, boolean explicitSeek) {
        savePosition();
        if (current != null && playerRunning && !current.id.equals(episode.id)) listeningSync.record(store,current.id);
        store.protectSyncPosition(play?episode.id:null);
        if (current == null || !episode.id.equals(current.id) || ended) {
            playbackDownloadRequested = false;
            finishedPlaybackDownload = new java.util.concurrent.atomic.AtomicBoolean();
        }
        releasePlayer();
        handler.removeCallbacks(idle);
        current = episode;
        playbackSyncRevision = store.remoteProgressRevision(episode.id);
        if (!episode.id.equals(advancedTo)) {
            advancedFrom = null;
            advancedTo = null;
        }
        if (play) store.clearMiniPlayerDismissal();
        preferredSpeed = store.episodeSpeed(episode.id);
        carDownloadState = Store.NONE;
        refreshCarDownloadState();
        positionMs = resume;
        explicitSeekDuringLoad = explicitSeek;
        ended = false;
        session.setActive(true);
        publishMetadata();
        wanted = play;
        publish(PlaybackState.STATE_BUFFERING, null);
        if (play && !ensureForeground()) {
            fail("Open the app on your phone to start playback.");
            return;
        }
        try {
            Uri source = store.audioUri(episode);
            if (source == null) throw new IllegalStateException("Episode source unavailable");
            streamingSource = "https".equals(source.getScheme()) || "http".equals(source.getScheme());
            MediaPlayer active = new MediaPlayer();
            player = active;
            active.setAudioAttributes(attributes);
            active.setOnErrorListener((mp, code, detail) -> {
                if (mp == player) fail("Can’t play this episode. Check your connection or try again.");
                return true;
            });
            active.setOnPreparedListener(mp -> {
                if (mp != player) return;
                ready = true;
                publishMetadata();
                long duration = duration();
                if (duration > 0 && positionMs >= duration) {
                    positionMs = explicitSeekDuringLoad ? Math.max(0, duration - 1) : 0;
                }
                if (positionMs > 0) seek(positionMs);
                if (wanted) requestPlay();
                else publish(PlaybackState.STATE_PAUSED, null);
            });
            active.setOnSeekCompleteListener(mp -> {
                if (mp != player) return;
                long next = queuedSeek;
                queuedSeek = -1;
                seeking = false;
                requestedSeek = -1;
                positionMs = Math.max(0, mp.getCurrentPosition());
                if (next >= 0 && Math.abs(next - positionMs) > 250L) { seek(next); return; }
                savePosition();
                if (wanted && hasFocus) startPlayer();
                else if (state == PlaybackState.STATE_PLAYING) publish(PlaybackState.STATE_PLAYING, null);
                else publish(PlaybackState.STATE_PAUSED, null);
            });
            active.setOnCompletionListener(mp -> {
                if (mp == player) finishEpisode();
            });
            active.setOnInfoListener((mp, what, extra) -> {
                if (mp != player || !wanted) return false;
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) publish(PlaybackState.STATE_BUFFERING, null);
                else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END && ready && active.isPlaying()) publish(PlaybackState.STATE_PLAYING, null);
                return false;
            });
            // The enclosure stays in this process; never set it on public metadata or MediaDescription.
            active.setDataSource(this, source);
            active.prepareAsync();
        } catch (Exception ignored) {
            fail("Can’t open this episode. Check your connection or try again.");
        }
    }

    private void requestPlay() {
        store.clearMiniPlayerDismissal();
        if (current != null) store.protectSyncPosition(current.id);
        wanted = true;
        handler.removeCallbacks(idle);
        if (!ensureForeground()) {
            fail("Open the app on your phone to start playback.");
            return;
        }
        if (!focusRequested) {
            int result = audio.requestAudioFocus(focus);
            focusRequested = result != AudioManager.AUDIOFOCUS_REQUEST_FAILED;
            hasFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            if (!focusRequested) {
                wanted = false;
                fail("Audio is currently unavailable. Try again.");
                return;
            }
        }
        if (ready && !seeking && hasFocus) startPlayer();
        else publish(PlaybackState.STATE_BUFFERING, null);
    }

    private void startPlayer() {
        if (player == null || !ready || !wanted || !hasFocus || seeking) return;
        try {
            player.start();
            playerRunning = true;
            applySpeed();
            publish(PlaybackState.STATE_PLAYING, null);
            maybeDownloadPlayingEpisode();
        } catch (IllegalStateException ignored) {
            fail("Can’t start this episode. Try again.");
        }
    }

    private void onFocus(int event) {
        if (!focusRequested) return;
        if (event == AudioManager.AUDIOFOCUS_GAIN) {
            hasFocus = true;
            if (resumeAfterFocusLoss) {
                resumeAfterFocusLoss = false;
                wanted = true;
            }
            if (wanted) {
                if (ready && !seeking) startPlayer();
                else publish(PlaybackState.STATE_BUFFERING, null);
            }
        } else if (event == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                || event == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            boolean resume = wanted || resumeAfterFocusLoss;
            hasFocus = false;
            pause(resume);
        } else if (event == AudioManager.AUDIOFOCUS_LOSS) {
            pause(false);
        }
    }

    private void pause(boolean transientLoss) {
        pendingPlay++;
        boolean wasPlaying = playerRunning;
        wanted = false;
        resumeAfterFocusLoss = transientLoss;
        if (player != null && playerRunning) {
            try { player.pause(); }
            catch (IllegalStateException ignored) { /* An error callback will reset the player. */ }
        }
        playerRunning = false;
        if (!transientLoss) abandonFocus();
        savePosition();
        if (wasPlaying && current != null) listeningSync.record(store,current.id);
        if (!transientLoss) store.protectSyncPosition(null);
        if (current != null) {
            publish(PlaybackState.STATE_PAUSED, null);
            notifyChildrenChanged(RECENT);
            notifyChildrenChanged(EPISODES);
        }
        if (!transientLoss) leaveForeground(true);
    }

    private void abandonFocus() {
        if (focusRequested) {
            focusRequested = false;
            audio.abandonAudioFocusRequest(focus);
        }
        hasFocus = false;
        resumeAfterFocusLoss = false;
    }

    private long position() {
        if (queuedSeek >= 0) return queuedSeek;
        if (seeking) return requestedSeek;
        if (player != null && ready) {
            try { return Math.max(0, player.getCurrentPosition()); }
            catch (IllegalStateException ignored) { /* Use last known position. */ }
        }
        return Math.max(0, positionMs);
    }

    private long duration() {
        if (player != null && ready) {
            try {
                int duration = player.getDuration();
                if (duration > 0) return duration;
            } catch (IllegalStateException ignored) { /* Use feed metadata. */ }
        }
        if (current == null) return -1;
        return current.durationMs > 0 ? current.durationMs : store.duration(current.id);
    }

    private void seek(long ms) {
        if (current == null) return;
        long duration = duration();
        long clamped = Math.max(0L, duration > 0 ? Math.min(duration, ms) : ms);
        if (seeking) {
            queuedSeek = clamped;
        } else if (player == null) {
            positionMs = clamped;
            prepare(current, clamped, false, true);
        } else if (!ready) {
            positionMs = clamped;
            explicitSeekDuringLoad = true;
        } else {
            seeking = true;
            requestedSeek = clamped;
            try {
                player.seekTo(clamped, MediaPlayer.SEEK_CLOSEST);
            } catch (IllegalStateException ignored) {
                seeking = false;
                requestedSeek = -1;
            }
        }
        if (seeking || state == PlaybackState.STATE_BUFFERING) publish(state, null);
    }

    private void savePosition() {
        if (current == null || !ready || seeking || ended || remotePositionChanged(current)) return;
        positionMs = position();
        store.saveProgress(current.id, positionMs, duration(), false);
    }

    private void maybeDownloadPlayingEpisode() {
        if (!streamingSource || current == null || playbackDownloadRequested || !store.downloadOnPlay()) return;
        playbackDownloadRequested = true;
        Feed.Episode episode = current;
        java.util.concurrent.atomic.AtomicBoolean completion = finishedPlaybackDownload;
        browserWorker.execute(() -> {
            synchronized (store) {
                if (store.downloadOnPlay() && !(store.autoDelete() && completion.get()))
                    store.download(episode);
            }
        });
    }

    private Feed.Episode autoNext() {
        if (current == null || !wanted || !store.autoPlayNext() || continuationScope == null) return null;
        String scope = continuationScope;
        boolean phone = PlaybackOrder.PHONE.equals(scope);
        Store.PhonePlaybackOrder phoneOrder = store.phonePlaybackOrder();
        List<String> order = phone ? phoneOrder.ids : pinnedCarOrder;
        if (order == null) return null;
        boolean downloadedOnly = phone ? phoneOrder.downloadedOnly : "downloads".equals(scope);
        int status = phone ? phoneOrder.statusFilter :
                scope.startsWith("unplayed") ? 1 : "played".equals(scope) ? 2 : 0;
        if (!phone) {
            String next = PlaybackOrder.immediateNext(order, current.id, store::episodeSubscriptionKey,
                    id -> store.find(id) != null && (status != 1 || !store.listened(id))
                            && (status != 2 || store.listened(id)) && (!downloadedOnly || store.downloaded(id)));
            return store.find(next);
        }
        int direction = PlaybackOrder.chronologicalDirection(order, id -> {
            Feed.Episode episode = store.find(id);
            return episode == null ? Long.MIN_VALUE : Store.timestamp(episode.date);
        });
        String next = PlaybackOrder.nextInPodcast(order,current.id,direction,store::episodeSubscriptionKey,id -> store.find(id) != null
                && (status != 1 || !store.listened(id)) && (status != 2 || store.listened(id))
                && (!downloadedOnly || store.downloaded(id)));
        return store.find(next);
    }

    private void finishEpisode() {
        if (current == null) return;
        Feed.Episode next = autoNext(); // Pick before filters remove the newly played episode.
        finishedPlaybackDownload.set(true);
        long duration = duration();
        positionMs = duration > 0 ? duration : position();
        ended = true;
        store.saveProgress(current.id, positionMs, duration, true);
        listeningSync.record(store,current.id);
        store.protectSyncPosition(null);
        if (next != null) {
            advancedFrom = current.id;
            advancedTo = next.id;
            choose(next, true);
            refreshBrowse();
            return;
        }
        wanted = false;
        abandonFocus();
        releasePlayer();
        publish(PlaybackState.STATE_PAUSED, null);
        leaveForeground(true);
        refreshBrowse();
    }

    private void stopPlayback() {
        pendingPlay++;
        savePosition();
        if (current != null && playerRunning) listeningSync.record(store,current.id);
        store.protectSyncPosition(null);
        wanted = false;
        abandonFocus();
        releasePlayer();
        publish(current == null ? PlaybackState.STATE_NONE : PlaybackState.STATE_STOPPED, null);
        leaveForeground(false);
        startStop(false);
    }

    private void fail(String friendly) {
        pendingPlay++;
        savePosition();
        if (current != null && playerRunning) listeningSync.record(store,current.id);
        store.protectSyncPosition(null);
        wanted = false;
        abandonFocus();
        releasePlayer();
        publish(PlaybackState.STATE_ERROR, friendly);
        leaveForeground(false);
        startStop(false);
    }

    private void releasePlayer() {
        if (player != null) {
            MediaPlayer old = player;
            player = null;
            old.release();
        }
        ready = false;
        playerRunning = false;
        streamingSource = false;
        actualSpeed = 1f;
        seeking = false;
        requestedSeek = -1;
        queuedSeek = -1;
    }

    private void publishMetadata() {
        if (current == null) return;
        String title = shortText(current.title);
        String show = shortText(episodeShowTitle(current));
        MediaMetadata.Builder metadata = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, current.id)
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, show)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, show)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, show);
        if (duration() > 0) metadata.putLong(MediaMetadata.METADATA_KEY_DURATION, duration());
        Uri artwork = ArtworkProvider.uri(this, current);
        if (artwork != null) {
            String uri = artwork.toString();
            metadata.putString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI, uri)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, uri)
                    .putString(MediaMetadata.METADATA_KEY_ART_URI, uri);
        }
        loadSessionArtwork(current);
        if (sessionArtwork != null) {
            metadata.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, sessionArtwork);
        }
        session.setMetadata(metadata.build());
    }

    private void loadSessionArtwork(Feed.Episode episode) {
        if (!episode.id.equals(sessionArtworkId) || !episode.artworkUrls.equals(sessionArtworkUrls)) {
            clearSessionArtwork();
            sessionArtworkId = episode.id;
            sessionArtworkUrls = episode.artworkUrls;
        }
        if (sessionArtwork != null || sessionArtworkLoad != null || sessionArtworkUrls.isEmpty()
                || android.os.SystemClock.elapsedRealtime() < retryArtworkAfter) return;
        long generation = sessionArtworkGeneration;
        List<String> urls = sessionArtworkUrls;
        sessionArtworkLoad = artworkWorker.submit(() -> {
            Bitmap bitmap = null;
            for (String url : urls) {
                if (Thread.currentThread().isInterrupted()) return;
                bitmap = SessionArtwork.decode(store.artFile(url));
                if (bitmap != null) break;
            }
            Bitmap image = bitmap;
            handler.post(() -> {
                if (destroyed || current == null || generation != sessionArtworkGeneration) {
                    if (image != null) image.recycle(); // Never published to the session.
                    return;
                }
                sessionArtworkLoad = null;
                if (image == null) {
                    retryArtworkAfter = android.os.SystemClock.elapsedRealtime() + 35_000L;
                    return;
                }
                sessionArtwork = image;
                publishMetadata();
            });
        });
    }

    private void clearSessionArtwork() {
        sessionArtworkGeneration++;
        if (sessionArtworkLoad != null) sessionArtworkLoad.cancel(true);
        sessionArtworkLoad = null;
        sessionArtworkId = null;
        sessionArtworkUrls = Collections.emptyList();
        sessionArtwork = null; // Controllers can still hold the previous metadata.
        retryArtworkAfter = 0;
    }

    private void refreshCarDownloadState() {
        if (current == null) return;
        String id = current.id;
        browserWorker.execute(() -> {
            int value = store.downloadState(id);
            handler.post(() -> {
                if (!destroyed && current != null && id.equals(current.id)) {
                    carDownloadState = value;
                    // Rebuild just the published actions, without clearing an active error,
                    // resetting the save timer, or changing the player's state.
                    updateSessionState(stateError);
                    updateForegroundNotification();
                }
            });
        });
    }

    private void publish(int newState, String error) {
        state = newState;
        stateError = error;
        updateSessionState(error);
        handler.removeCallbacks(tick);
        if (newState == PlaybackState.STATE_PLAYING) handler.postDelayed(tick, 5_000L);
        updateForegroundNotification();
    }

    private void updateSessionState(String error) {
        int newState = state;
        long position = current == null ? PlaybackState.PLAYBACK_POSITION_UNKNOWN : position();
        boolean playing = newState == PlaybackState.STATE_PLAYING;
        long actions = PLAYER_COMMANDS;
        // Use the stateful custom speed action rather than invoking a host-specific control.
        List<Feed.Episode> episodes = list();
        int index = currentIndex(episodes);
        if (index >= 0 && index < episodes.size() - 1) actions |= PlaybackState.ACTION_SKIP_TO_NEXT;
        if (index > 0 || current != null) actions |= PlaybackState.ACTION_SKIP_TO_PREVIOUS;
        Bundle extras = new Bundle();
        extras.putFloat(SPEED_KEY, preferredSpeed);
        if (advancedFrom != null && current != null && current.id.equals(advancedTo)) {
            extras.putString(ADVANCED_FROM_KEY, advancedFrom);
            extras.putString(ADVANCED_TO_KEY, advancedTo);
        }
        PlaybackState.Builder builder = new PlaybackState.Builder().setActions(actions).setExtras(extras)
                .setState(newState, position, playing ? actualSpeed : 0f, SystemClock.elapsedRealtime());
        if (current != null) {
            builder.addCustomAction(BACK, "Back 15 seconds", R.drawable.ic_car_seek_back);
            builder.addCustomAction(FORWARD, "Forward 30 seconds", R.drawable.ic_car_seek_forward);
            builder.addCustomAction(CYCLE_SPEED, "Speed " + CarPlaybackSpeed.label(preferredSpeed),
                    carSpeedIcon(preferredSpeed));
            if (carDownloadState != Store.PENDING && carDownloadState != Store.DOWNLOADED)
                builder.addCustomAction(CAR_DOWNLOAD, "Download", R.drawable.ic_player_download);
            boolean played = store.listened(current.id);
            builder.addCustomAction(played ? CAR_MARK_UNPLAYED : CAR_MARK_PLAYED,
                    played ? "Mark unplayed" : "Mark played", played ? R.drawable.ic_player_unplayed : R.drawable.ic_player_played);
        }
        if (error != null) builder.setErrorMessage(error);
        session.setPlaybackState(builder.build());
    }

    // This notification carries a valid media session token and uses MediaStyle.
    // Android exempts media session notifications from POST_NOTIFICATIONS (API 33+).
    @SuppressLint("NotificationPermission")
    private void updateForegroundNotification() {
        if (inForeground) notifications.notify(NOTIFICATION, notification());
    }

    private boolean ensureForeground() {
        if (current == null) return false;
        if (inForeground) return true;
        try {
            startStop(true);
            Notification notification = notification();
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIFICATION, notification);
            }
            inForeground = true;
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private void startStop(boolean start) {
        if (start && !started) {
            // Call this from a user-driven media callback; requesting focus on Android 15+
            // requires the app to be foreground or already running a foreground service.
            startForegroundService(new Intent(this, Playback.class).putExtra(START_TOKEN, startToken));
            started = true;
        } else if (!start && started) {
            started = false;
            stopSelf();
        }
    }

    private void leaveForeground(boolean retainNotification) {
        if (inForeground) {
            stopForeground(retainNotification ? STOP_FOREGROUND_DETACH : STOP_FOREGROUND_REMOVE);
            inForeground = false;
        }
        if (!retainNotification) notifications.cancel(NOTIFICATION);
        handler.removeCallbacks(idle);
        if (retainNotification && started) handler.postDelayed(idle, 3 * 60_000L);
    }

    private PendingIntent action(String action) {
        return PendingIntent.getService(this, 0,
                new Intent(this, Playback.class).setAction(action).putExtra(START_TOKEN, startToken),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification notification() {
        boolean playing = state == PlaybackState.STATE_PLAYING || wanted;
        int toggleIcon = playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play;
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(current == null ? "Podcast" : shortText(current.title))
                .setContentText(shortText(episodeShowTitle(current))).setContentIntent(launchActivity)
                .setCategory(Notification.CATEGORY_TRANSPORT).setVisibility(Notification.VISIBILITY_PRIVATE)
                .setOngoing(playing).setOnlyAlertOnce(true).setDeleteIntent(action(STOP))
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2))
                .addAction(new Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_rew), "Back 15 seconds", action(BACK)).build())
                .addAction(new Notification.Action.Builder(Icon.createWithResource(this, toggleIcon), playing ? "Pause" : "Play", action(TOGGLE)).build())
                .addAction(new Notification.Action.Builder(Icon.createWithResource(this, android.R.drawable.ic_media_ff), "Forward 30 seconds", action(FORWARD)).build())
                .build();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        // The browser must be exported, but its service-start commands are private to the
        // immutable notification actions and this instance's foreground start.
        if (intent == null || !startToken.equals(intent.getStringExtra(START_TOKEN))) {
            if (!started && !inForeground) stopSelf(startId);
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (TOGGLE.equals(action)) {
            if (wanted || state == PlaybackState.STATE_PLAYING) pause(false);
            else playResume();
        } else if (BACK.equals(action)) {
            seek(position() - 15_000L);
        } else if (FORWARD.equals(action)) {
            seek(position() + 30_000L);
        } else if (STOP.equals(action)) {
            stopPlayback();
        }
        // Notification intents can restart a non-foreground service after process death. Never
        // leave those service starts running when no playback has requested foreground mode.
        if (!inForeground && !started) stopSelf(startId);
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        destroyed = true;
        browserWorker.shutdownNow();
        clearSessionArtwork();
        artworkWorker.shutdownNow();
        savePosition();
        if (current != null && playerRunning) listeningSync.record(store,current.id);
        store.protectSyncPosition(null);
        wanted = false;
        abandonFocus();
        releasePlayer();
        handler.removeCallbacksAndMessages(null);
        unregisterReceiver(storeChanges);
        unregisterReceiver(routeChanges);
        if (inForeground) stopForeground(STOP_FOREGROUND_REMOVE);
        notifications.cancel(NOTIFICATION);
        session.release();
        super.onDestroy();
    }
}
