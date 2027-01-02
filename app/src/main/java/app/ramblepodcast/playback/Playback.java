package app.ramblepodcast.playback;

import static app.ramblepodcast.playback.CarBrowseRoute.EPISODES;
import static app.ramblepodcast.playback.CarLibrary.CAR_DOWNLOAD;
import static app.ramblepodcast.playback.CarLibrary.CAR_MARK_PLAYED;
import static app.ramblepodcast.playback.CarLibrary.CAR_MARK_UNPLAYED;
import static app.ramblepodcast.playback.CarLibrary.actionReply;
import static app.ramblepodcast.playback.CarLibrary.episodeActionMessage;
import static app.ramblepodcast.playback.CarLibrary.isEpisodeAction;
import static app.ramblepodcast.playback.CarLibrary.shortText;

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
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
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
import android.support.v4.media.session.MediaSessionCompat;

import androidx.media.MediaBrowserServiceCompat;
import androidx.media.MediaSessionManager.RemoteUserInfo;
import androidx.media.utils.MediaConstants;

import app.ramblepodcast.MainActivity;
import app.ramblepodcast.R;
import app.ramblepodcast.artwork.ArtworkBitmaps;
import app.ramblepodcast.artwork.ArtworkProvider;
import app.ramblepodcast.data.Feed;
import app.ramblepodcast.data.Store;
import app.ramblepodcast.data.SubscriptionVisibility.Surface;
import app.ramblepodcast.data.abs.AbsClient;
import app.ramblepodcast.data.sync.ListeningSync;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Predicate;

/** Native media browse tree and one player shared by the phone, system, and Android Auto. */
public final class Playback extends MediaBrowserServiceCompat {
    private static final int MAX_TRACKED_PAGES = 150;
    private static final String ROOT = "browse:home";
    private static final String RECENT = "browse:recent";
    private static final String CHANNEL = "podcast-playback";
    private static final int NOTIFICATION = 11;
    private static final long PAUSE_IDLE_MS = 3 * 60_000L;
    private static final String TOGGLE = "app.singleshow.podcast.PLAY_PAUSE";
    public static final String DISMISS_MINI_ACTION = "app.singleshow.podcast.DISMISS_MINI_PLAYER";
    private static final String STOP = "app.singleshow.podcast.STOP_PLAYBACK";
    private static final String BACK = "app.singleshow.podcast.REWIND_15";
    private static final String FORWARD = "app.singleshow.podcast.FORWARD_30";
    public static final String SPEED_ACTION = "app.singleshow.podcast.SPEED";
    private static final String CYCLE_SPEED = "app.singleshow.podcast.CYCLE_SPEED";
    private static final String SPEED_KEY = "speed";
    public static final String ADVANCED_FROM_KEY = "app.singleshow.podcast.ADVANCED_FROM";
    public static final String ADVANCED_TO_KEY = "app.singleshow.podcast.ADVANCED_TO";
    private static final String START_TOKEN = "privateStartToken";
    private static final long PLAYER_COMMANDS =
            PlaybackState.ACTION_PLAY
                    | PlaybackState.ACTION_PLAY_PAUSE
                    | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID
                    | PlaybackState.ACTION_PLAY_FROM_SEARCH
                    | PlaybackState.ACTION_SEEK_TO
                    | PlaybackState.ACTION_FAST_FORWARD
                    | PlaybackState.ACTION_REWIND
                    | PlaybackState.ACTION_STOP;

    private final String startToken = UUID.randomUUID().toString();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<String> loadedPages = new LinkedHashSet<>();
    private final ExecutorService browserWorker = Executors.newSingleThreadExecutor();
    private final ExecutorService bookWorker = Executors.newSingleThreadExecutor();
    private Store.BookPlayback book;
    private int bookTrack, bookLoadGeneration;
    private long trackOffset;
    private final ExecutorService artworkWorker = Executors.newSingleThreadExecutor();
    private Future<?> sessionArtworkLoad;
    private List<String> sessionArtworkUrls = Collections.emptyList();
    private String sessionArtworkId;
    private Bitmap sessionArtwork;
    private long sessionArtworkGeneration, retryArtworkAfter;
    private CarLibrary carLibrary;
    private List<String> pinnedCarOrder;
    private final PlaybackOrder.OldestIds phoneOldest = new PlaybackOrder.OldestIds();
    private final PlaybackOrder.OldestIds carOldest = new PlaybackOrder.OldestIds();
    private String continuationScope;
    private String advancedFrom, advancedTo;
    private boolean streamingSource;
    private boolean playbackDownloadRequested;
    private java.util.concurrent.atomic.AtomicBoolean finishedPlaybackDownload =
            new java.util.concurrent.atomic.AtomicBoolean();
    private boolean destroyed;
    private int carDownloadState = Store.NONE;
    private final AudioAttributes attributes =
            new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build();
    private Store store;
    private ListeningSync listeningSync;
    private long playbackSyncRevision;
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
    private boolean requestedInitialSync;
    private long positionMs;
    private long requestedSeek = -1;
    private long queuedSeek = -1;
    private int state = PlaybackState.STATE_NONE;
    private String stateError;
    private float preferredSpeed = PodcastSpeed.DEFAULT;
    private float actualSpeed = 1f;
    private float configuredSpeed = 1f;

    private final Runnable tick =
            new Runnable() {
                @Override
                public void run() {
                    if (state != PlaybackState.STATE_PLAYING) return;
                    savePosition();
                    handler.postDelayed(this, 5_000L);
                }
            };
    private final Runnable idle =
            () -> {
                if (state == PlaybackState.STATE_PLAYING || wanted) return;
                abandonFocus();
                releasePlayer();
                book = null;
                trackOffset = 0;
                store.protectDownload(null);
                if (state == PlaybackState.STATE_BUFFERING)
                    publish(PlaybackState.STATE_PAUSED, null);
                leaveForeground(false);
                startStop(false);
            };
    private final BroadcastReceiver storeChanges =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    boolean catalog = intent.getBooleanExtra(Store.CATALOG_CHANGED, false);
                    if (catalog || intent.getBooleanExtra(Store.SPEED_CHANGED, false)) syncSpeed();
                    if (!catalog) return;
                    if (current != null) {
                        Feed.Episode updated = store.find(current.id);
                        if (updated != null) {
                            current = updated;
                            if (Store.isAudiobook(current.id)
                                    && !wanted
                                    && !playerRunning
                                    && state != PlaybackState.STATE_BUFFERING
                                    && remotePositionChanged(current)) {
                                releasePlayer();
                                store.protectDownload(null);
                                book = null;
                                trackOffset = 0;
                                positionMs = store.position(current.id);
                                playbackSyncRevision = store.remoteProgressRevision(current.id);
                                ended = store.listened(current.id);
                                publish(PlaybackState.STATE_PAUSED, null);
                            }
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
                        if (current == null && (store.feed != null || store.carFeed != null))
                            publish(PlaybackState.STATE_NONE, null);
                    }
                    refreshBrowse();
                }
            };
    private final BroadcastReceiver routeChanges =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction()))
                        pause(false, false);
                }
            };

    @Override
    public void onCreate() {
        super.onCreate();
        store = Store.get(this);
        carLibrary = new CarLibrary(this, store);
        listeningSync = ListeningSync.get(this);
        audio = getSystemService(AudioManager.class);
        notifications = getSystemService(NotificationManager.class);
        NotificationChannel channel =
                new NotificationChannel(
                        CHANNEL, "Podcast playback", NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        notifications.createNotificationChannel(channel);
        launchActivity =
                PendingIntent.getActivity(
                        this,
                        0,
                        new Intent(this, MainActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        focus =
                new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(attributes)
                        .setAcceptsDelayedFocusGain(true)
                        .setWillPauseWhenDucked(true)
                        .setOnAudioFocusChangeListener(this::onFocus, handler)
                        .build();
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
        if (Build.VERSION.SDK_INT >= 33)
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver, filter);
    }

    @Override
    public BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle rootHints) {
        if (!CarClients.allows(this, clientPackageName, clientUid)) return null;
        // Pull progress before the user presses Play, without blocking the browser.
        if (!requestedInitialSync && listeningSync.enabled()) {
            requestedInitialSync = true;
            listeningSync.kick(null);
        }
        if (store.carFeed == null
                && store.visibleSubscriptionCount(Surface.CAR) > 0
                && !requestedInitialRefresh) {
            requestedInitialRefresh = true;
            store.refresh();
        }
        store.refreshAbsProgress();
        Bundle styles = carLibrary.rootStyles(rootHints);
        boolean recent = rootHints != null && rootHints.getBoolean(BrowserRoot.EXTRA_RECENT);
        return new BrowserRoot(recent ? RECENT : ROOT, styles);
    }

    @Override
    public void onLoadChildren(String parentId, Result<List<MediaBrowserCompat.MediaItem>> result) {
        if (ROOT.equals(parentId)) {
            result.sendResult(carLibrary.tabs());
            return;
        }
        int podcastOffset = CarBrowseRoute.podcastsOffset(parentId);
        if (podcastOffset >= 0) {
            if (loadedPages.size() < MAX_TRACKED_PAGES) loadedPages.add(parentId);
            result.sendResult(carLibrary.podcastFolders(podcastOffset));
            return;
        }
        final int actionLimit = browserActionLimit();
        if (RECENT.equals(parentId)) {
            Feed.Episode recent = store.findVisible(store.lastId(), Surface.CAR);
            result.sendResult(
                    recent == null
                            ? Collections.emptyList()
                            : Collections.singletonList(
                                    carLibrary.browseItem(
                                            recent, store.downloadState(recent.id), actionLimit)));
            return;
        }

        CarBrowseRoute page = CarBrowseRoute.parseEpisodes(parentId);
        if (page == null) {
            result.sendResult(Collections.emptyList());
            return;
        }
        if (loadedPages.size() < MAX_TRACKED_PAGES) loadedPages.add(parentId);
        result.detach();
        browserWorker.execute(
                () -> {
                    List<MediaBrowserCompat.MediaItem> items =
                            carLibrary.episodePage(page, actionLimit);
                    if (items == null) return;
                    handler.post(
                            () -> {
                                if (!destroyed) result.sendResult(items);
                            });
                });
    }

    @Override
    public void onLoadItem(String itemId, Result<MediaBrowserCompat.MediaItem> result) {
        CarBrowseRoute show = CarBrowseRoute.parseShow(itemId);
        if (show != null && show.offset == 0) {
            for (Store.Subscription source : store.subscriptions()) {
                if (source.visibility.car && source.key.equals(show.showKey)) {
                    result.sendResult(carLibrary.showFolder(source));
                    return;
                }
            }
            result.sendResult(null);
            return;
        }
        Feed.Episode episode = store.findVisible(PlaybackOrder.episodeId(itemId), Surface.CAR);
        if (episode == null) {
            result.sendResult(null);
            return;
        }
        int limit = browserActionLimit();
        result.detach();
        browserWorker.execute(
                () -> {
                    MediaBrowserCompat.MediaItem item =
                            carLibrary.browseItem(
                                    episode, store.downloadState(episode.id), limit, itemId);
                    handler.post(
                            () -> {
                                if (!destroyed) result.sendResult(item);
                            });
                });
    }

    private int browserActionLimit() {
        try {
            Bundle hints = getBrowserRootHints();
            return hints == null
                    ? 0
                    : hints.getInt(
                            MediaConstants.BROWSER_ROOT_HINTS_KEY_CUSTOM_BROWSER_ACTION_LIMIT);
        } catch (IllegalStateException ignored) {
            return 0;
        }
    }

    @Override
    public void onCustomAction(String action, Bundle extras, Result<Bundle> result) {
        RemoteUserInfo caller = getCurrentBrowserInfo();
        if (!CarClients.allows(this, caller.getPackageName(), caller.getUid())
                || !isEpisodeAction(action)) {
            result.sendError(null);
            return;
        }
        String id =
                extras == null
                        ? null
                        : extras.getString(
                                MediaConstants.EXTRAS_KEY_CUSTOM_BROWSER_ACTION_MEDIA_ITEM_ID);
        Feed.Episode episode = store.findVisible(PlaybackOrder.episodeId(id), Surface.CAR);
        if (episode == null) {
            result.sendError(actionReply(null, "Episode unavailable."));
            return;
        }
        result.detach();
        browserWorker.execute(
                () -> {
                    boolean ok = carLibrary.applyEpisodeAction(episode, action);
                    Bundle reply = actionReply(id, episodeActionMessage(action, ok));
                    handler.post(
                            () -> {
                                if (!destroyed) {
                                    if (ok) result.sendResult(reply);
                                    else result.sendError(reply);
                                }
                            });
                });
    }

    private void refreshBrowse() {
        notifyChildrenChanged(RECENT);
        notifyChildrenChanged(EPISODES);
        notifyChildrenChanged(CarBrowseRoute.PODCASTS);
        for (String id : loadedPages) {
            if (!EPISODES.equals(id) && !CarBrowseRoute.PODCASTS.equals(id))
                notifyChildrenChanged(id);
        }
    }

    private List<Feed.Episode> list(Surface surface) {
        Feed feed = surface == Surface.CAR ? store.carFeed : store.feed;
        return feed == null ? Collections.emptyList() : feed.episodes;
    }

    private Surface playbackSurface() {
        if (continuationScope != null) {
            return PlaybackOrder.PHONE.equals(continuationScope) ? Surface.PHONE : Surface.CAR;
        }
        if (current != null && store.findVisible(current.id, Surface.PHONE) == null)
            return Surface.CAR;
        return Surface.PHONE;
    }

    private Surface controllerSurface() {
        return session.getCurrentControllerInfo().getUid() == android.os.Process.myUid()
                ? Surface.PHONE
                : Surface.CAR;
    }

    private final class Controls extends MediaSession.Callback {
        @Override
        public void onPlay() {
            Surface surface = controllerSurface();
            if (surface == Surface.PHONE
                    && (current == null || store.findVisible(current.id, surface) != null))
                continuationScope = PlaybackOrder.PHONE;
            playResume(surface);
        }

        @Override
        public void onPlayFromMediaId(String id, Bundle extras) {
            chooseAt(id, true, extras);
        }

        @Override
        public void onPrepareFromMediaId(String id, Bundle extras) {
            chooseAt(id, false, extras);
        }

        @Override
        public void onPlayFromSearch(String query, Bundle extras) {
            search(query, true);
        }

        @Override
        public void onPrepareFromSearch(String query, Bundle extras) {
            search(query, false);
        }

        @Override
        public void onPause() {
            pause(false, true);
        }

        @Override
        public void onStop() {
            stopPlayback();
        }

        @Override
        public void onSeekTo(long ms) {
            seek(ms);
        }

        @Override
        public void onRewind() {
            seek(position() - 15_000L);
        }

        @Override
        public void onFastForward() {
            seek(position() + 30_000L);
        }

        @Override
        public void onSkipToNext() {
            skip(true);
        }

        @Override
        public void onSkipToPrevious() {
            skip(false);
        }

        @Override
        public void onSetPlaybackSpeed(float speed) {
            setSpeed(speed);
        }

        @Override
        public void onCustomAction(String action, Bundle extras) {
            if (BACK.equals(action)) onRewind();
            else if (FORWARD.equals(action)) onFastForward();
            else if (SPEED_ACTION.equals(action) && extras != null)
                setSpeed(extras.getFloat(SPEED_KEY, 1f));
            else if (CYCLE_SPEED.equals(action)) cycleSpeed();
            else if (DISMISS_MINI_ACTION.equals(action)
                    && current != null
                    && extras != null
                    && current.id.equals(extras.getString(MediaMetadata.METADATA_KEY_MEDIA_ID))
                    && session.getCurrentControllerInfo().getUid() == android.os.Process.myUid()) {
                store.dismissMiniPlayer(current.id);
                stopPlayback();
            } else if (isEpisodeAction(action) && current != null) {
                android.media.session.MediaSessionManager.RemoteUserInfo caller =
                        session.getCurrentControllerInfo();
                if (!CarClients.allows(Playback.this, caller.getPackageName(), caller.getUid()))
                    return;
                if (CAR_DOWNLOAD.equals(action)
                        && (carDownloadState == Store.PENDING
                                || carDownloadState == Store.DOWNLOADED)) return;
                Feed.Episode episode = current;
                browserWorker.execute(() -> carLibrary.applyEpisodeAction(episode, action));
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
        android.content.res.TypedArray icons =
                getResources().obtainTypedArray(R.array.car_speed_icons);
        try {
            return icons.getResourceId(
                    CarPlaybackSpeed.iconIndex(speed), R.drawable.ic_player_speed);
        } finally {
            icons.recycle();
        }
    }

    private void cycleSpeed() {
        setSpeed(CarPlaybackSpeed.next(preferredSpeed));
    }

    private void applySpeed() {
        // MediaPlayer resumes at its last nonzero speed. Reconfiguring the
        // decoder on every Play adds synchronous native IPC to a warm resume.
        if (configuredSpeed == preferredSpeed) return;
        configuredSpeed = preferredSpeed;
        try {
            player.setPlaybackParams(
                    player.getPlaybackParams()
                            .setAudioFallbackMode(
                                    android.media.PlaybackParams.AUDIO_FALLBACK_MODE_DEFAULT)
                            .setSpeed(preferredSpeed));
        } catch (IllegalArgumentException | IllegalStateException ignored) {
            // Unsupported device/decoder speed; the setting still applies to other episodes.
        }
        try {
            actualSpeed = player.getPlaybackParams().getSpeed();
        } catch (IllegalArgumentException | IllegalStateException ignored) {
            actualSpeed = 1f;
        }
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
        ended =
                store.listened(last.id)
                        && current.durationMs > 0
                        && positionMs >= current.durationMs;
        publishMetadata();
        session.setActive(true);
        publish(PlaybackState.STATE_PAUSED, null);
    }

    private Feed.Episode resumeCandidate(Surface surface) {
        Feed.Episode last = store.findVisible(store.lastId(), surface);
        if (last != null && !store.listened(last.id)) return last;
        List<Feed.Episode> episodes = list(surface);
        for (Feed.Episode episode : episodes) if (!store.listened(episode.id)) return episode;
        return episodes.isEmpty() ? null : episodes.get(0);
    }

    private void playResume(Surface surface) {
        playImmediately(() -> playResumeLocal(surface));
    }

    private void playImmediately(Runnable play) {
        boolean refreshProgress = !wanted && !playerRunning && listeningSync.enabled();
        // Responsive transport commands use the progress already available on this device.
        // requestPlay/prepare protect the selected episode before a background merge can
        // change its position; a late network response must not delay or interrupt audio.
        play.run();
        if (refreshProgress && wanted) listeningSync.kick(null);
    }

    private boolean remotePositionChanged(Feed.Episode episode) {
        return current != null
                && current.id.equals(episode.id)
                && playbackSyncRevision != store.remoteProgressRevision(episode.id);
    }

    private void playResumeLocal(Surface surface) {
        if (current != null) {
            // Freeze the synced snapshot before checking its revision or reusing the player.
            store.protectSyncPosition(current.id);
            if (remotePositionChanged(current)) {
                choose(current, true);
                return;
            }
            if (Store.isAudiobook(current.id) && !wanted && !playerRunning && !ended) {
                prepare(current, positionMs, true);
            } else if (player != null && !ended) {
                requestPlay();
            } else {
                boolean restart = ended;
                long restore = restart ? 0 : positionMs;
                prepare(current, restore, true);
            }
            return;
        }
        choose(resumeCandidate(surface), true);
    }

    private void search(String query, boolean play) {
        continuationScope = null;
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        Surface surface = controllerSurface();
        Feed feed = surface == Surface.CAR ? store.carFeed : store.feed;
        if (needle.isEmpty()
                || store.showName(surface).toLowerCase(Locale.ROOT).equals(needle)
                || (feed != null && feed.title.toLowerCase(Locale.ROOT).equals(needle))) {
            if (play && current != null && store.findVisible(current.id, surface) != null)
                playResume(surface);
            else choose(resumeCandidate(surface), play);
            return;
        }
        Feed.Episode partial = null;
        for (Feed.Episode episode : list(surface)) {
            String title = episode.title.toLowerCase(Locale.ROOT);
            if (title.equals(needle)) {
                choose(episode, play);
                return;
            }
            if (partial == null && (title.contains(needle) || needle.contains(title)))
                partial = episode;
        }
        choose(partial, play);
    }

    private boolean isUnplayedAvailable(String id, Surface surface) {
        return store.findVisible(id, surface) != null && !store.listened(id);
    }

    private List<String> oldestIds(Surface surface) {
        return surface == Surface.CAR
                ? carOldest.forFeed(store.carFeed)
                : phoneOldest.forFeed(store.feed);
    }

    private Feed.Episode adjacentEpisode(boolean next) {
        if (current == null) return null;
        Surface surface = playbackSurface();
        List<String> order =
                PlaybackOrder.PHONE.equals(continuationScope)
                        ? store.phonePlaybackOrder()
                        : pinnedCarOrder;
        Predicate<String> available = id -> isUnplayedAvailable(id, surface);
        // Keep the completed item as an anchor. Filter only when walking to the next item,
        // avoiding repeated date parsing and per-episode store lookups for every state update.
        if (PlaybackOrder.PHONE.equals(continuationScope)
                && !order.contains(current.id)
                && store.listened(current.id)) {
            Set<String> visible = new HashSet<>(order);
            order = oldestIds(surface);
            available = id -> visible.contains(id) && isUnplayedAvailable(id, surface);
        } else if (continuationScope == null || order == null) {
            order = oldestIds(surface);
        }
        return store.find(PlaybackOrder.adjacent(order, current.id, next, available));
    }

    private void skip(boolean next) {
        if (!next && position() > 5_000L) {
            seek(0);
            return;
        }
        Feed.Episode adjacent = adjacentEpisode(next);
        if (adjacent != null) choose(adjacent, true);
    }

    private void chooseAt(String mediaId, boolean play, Bundle extras) {
        long offset = extras == null ? -1 : extras.getLong("startMs", -1);
        String id = PlaybackOrder.episodeId(mediaId);
        String carScope = PlaybackOrder.scopeOf(mediaId);
        Surface surface = carScope != null ? Surface.CAR : controllerSurface();
        Feed.Episode episode = store.findVisible(id, surface);
        // Existing playback can be controlled on the phone even when its show is car-only.
        if (episode == null
                && carScope == null
                && surface == Surface.PHONE
                && current != null
                && current.id.equals(id)) episode = current;
        if (episode != null) {
            if (carScope != null) {
                continuationScope = carScope;
                pinnedCarOrder = carLibrary.playbackOrder(carScope);
            } else if (surface == Surface.PHONE && store.findVisible(id, surface) != null)
                continuationScope = PlaybackOrder.PHONE;
            else if (current == null || !current.id.equals(id)) continuationScope = null;
        }
        if (play && offset < 0) {
            Feed.Episode selected = episode;
            playImmediately(() -> choose(selected, true));
            return;
        }
        if (episode == null || offset < 0 || offset > Integer.MAX_VALUE) {
            choose(episode, play);
            return;
        }
        if (play) store.protectSyncPosition(episode.id);
        if (current != null
                && id.equals(current.id)
                && player != null
                && !ended
                && !remotePositionChanged(episode)) {
            seek(offset);
            if (play) requestPlay();
            return;
        }
        prepare(episode, offset, play, true);
    }

    private void choose(Feed.Episode episode, boolean play) {
        if (episode == null) {
            if (play && state != PlaybackState.STATE_PLAYING) {
                publish(
                        current != null || store.hasFeed()
                                ? PlaybackState.STATE_ERROR
                                : PlaybackState.STATE_NONE,
                        store.hasFeed() ? "Episode unavailable." : "Add a podcast on your phone.");
            }
            return;
        }
        if (play) store.protectSyncPosition(episode.id);
        if (current != null
                && episode.id.equals(current.id)
                && player != null
                && !ended
                && !remotePositionChanged(episode)
                && !(Store.isAudiobook(episode.id) && play && !wanted && !playerRunning)) {
            if (play) requestPlay();
            return;
        }
        long resume = store.position(episode.id);
        if (store.listened(episode.id)
                && (resume >= episode.durationMs
                        || ended
                                && current != null
                                && current.id.equals(episode.id)
                                && !remotePositionChanged(episode))) resume = 0L;
        prepare(episode, Math.max(0, resume), play);
    }

    private void prepare(Feed.Episode episode, long resume, boolean play) {
        prepare(episode, resume, play, false);
    }

    private void prepare(Feed.Episode episode, long resume, boolean play, boolean explicitSeek) {
        savePosition();
        if (current != null && playerRunning && !current.id.equals(episode.id))
            listeningSync.record(store, current.id);
        store.protectSyncPosition(play ? episode.id : null);
        if (current == null || !episode.id.equals(current.id) || ended) {
            playbackDownloadRequested = false;
            finishedPlaybackDownload = new java.util.concurrent.atomic.AtomicBoolean();
        }
        releasePlayer();
        store.protectDownload(episode.id);
        book = null;
        trackOffset = 0;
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
        // A prepare-only selection can replace a warm paused item. Keep
        // its idle expiry armed even if the new player never finishes loading.
        if (!play && started) scheduleIdle();
        publish(PlaybackState.STATE_BUFFERING, null);
        if (play && !ensureForeground()) {
            fail("Open the app on your phone to start playback.");
            return;
        }
        if (Store.isAudiobook(episode.id)) {
            int generation = bookLoadGeneration;
            bookWorker.execute(
                    () -> {
                        try {
                            Store.BookPlayback opened = store.openBook(episode);
                            handler.post(
                                    () -> {
                                        if (destroyed
                                                || generation != bookLoadGeneration
                                                || current == null
                                                || !episode.id.equals(current.id)) return;
                                        book = opened;
                                        playbackSyncRevision =
                                                store.remoteProgressRevision(episode.id);
                                        if (!explicitSeekDuringLoad)
                                            positionMs =
                                                    wanted && store.listened(episode.id)
                                                            ? 0
                                                            : opened.position;
                                        long total = opened.duration;
                                        if (positionMs >= total)
                                            positionMs =
                                                    explicitSeekDuringLoad
                                                            ? Math.max(0, total - 1)
                                                            : 0;
                                        prepareBookTrack(positionMs);
                                    });
                        } catch (Exception failure) {
                            handler.post(
                                    () -> {
                                        if (!destroyed && generation == bookLoadGeneration)
                                            fail(
                                                    "Can’t open audiobook. Check your Audiobookshelf connection.");
                                    });
                        }
                    });
            return;
        }
        try {
            prepareMedia(episode, store.audioUri(episode), null);
        } catch (Exception ignored) {
            fail("Can’t open this episode. Check your connection or try again.");
        }
    }

    private void prepareBookTrack(long position) {
        if (book == null || current == null) return;
        bookTrack = AbsClient.trackAt(book.tracks, position);
        AbsClient.Track track = book.tracks.get(bookTrack);
        trackOffset = track.offset;
        positionMs = position;
        if (book.token.isEmpty()) {
            prepareMedia(current, Uri.parse(track.url), null);
            return;
        }
        java.util.Map<String, String> headers = new java.util.HashMap<>();
        headers.put("Authorization", "Bearer " + store.bookToken(current, book.token));
        headers.put("android-allow-cross-domain-redirect", "0");
        prepareMedia(current, Uri.parse(track.url), headers);
    }

    private void prepareMedia(
            Feed.Episode episode, Uri source, java.util.Map<String, String> headers) {
        try {
            if (source == null) throw new IllegalStateException("Episode source unavailable");
            streamingSource =
                    "https".equals(source.getScheme()) || "http".equals(source.getScheme());
            MediaPlayer active = new MediaPlayer();
            player = active;
            active.setAudioAttributes(attributes);
            active.setOnErrorListener(
                    (mp, code, detail) -> {
                        if (mp == player)
                            fail("Can’t play this episode. Check your connection or try again.");
                        return true;
                    });
            active.setOnPreparedListener(
                    mp -> {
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
            active.setOnSeekCompleteListener(
                    mp -> {
                        if (mp != player) return;
                        long next = queuedSeek;
                        queuedSeek = -1;
                        seeking = false;
                        requestedSeek = -1;
                        positionMs = trackOffset + Math.max(0, mp.getCurrentPosition());
                        if (next >= 0 && Math.abs(next - positionMs) > 250L) {
                            seek(next);
                            return;
                        }
                        savePosition();
                        if (wanted && hasFocus) startPlayer();
                        else if (state == PlaybackState.STATE_PLAYING)
                            publish(PlaybackState.STATE_PLAYING, null);
                        else publish(PlaybackState.STATE_PAUSED, null);
                    });
            active.setOnCompletionListener(
                    mp -> {
                        if (mp != player) return;
                        if (book != null && bookTrack + 1 < book.tracks.size()) {
                            long boundary = book.tracks.get(bookTrack + 1).offset;
                            store.saveProgress(current.id, boundary, duration(), false);
                            releasePlayer();
                            publish(PlaybackState.STATE_BUFFERING, null);
                            prepareBookTrack(boundary);
                        } else finishEpisode();
                    });
            active.setOnInfoListener(
                    (mp, what, extra) -> {
                        if (mp != player || !wanted) return false;
                        if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START)
                            publish(PlaybackState.STATE_BUFFERING, null);
                        else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END
                                && ready
                                && active.isPlaying()) publish(PlaybackState.STATE_PLAYING, null);
                        return false;
                    });
            // The enclosure stays in this process; never set it on public metadata or
            // MediaDescription.
            if (headers == null) active.setDataSource(this, source);
            else active.setDataSource(this, source, headers);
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
            if (!playerRunning) {
                player.start();
                playerRunning = true;
                if (current != null && Store.isAudiobook(current.id))
                    store.beginAudiobookReplay(current.id, position(), duration());
            }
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
            pause(resume, false);
        } else if (event == AudioManager.AUDIOFOCUS_LOSS) {
            pause(false, false);
        }
    }

    private void pause(boolean transientLoss, boolean userInitiated) {
        boolean wasPlaying = playerRunning;
        wanted = false;
        resumeAfterFocusLoss = transientLoss;
        if (player != null && playerRunning) {
            try {
                player.pause();
            } catch (IllegalStateException ignored) {
                /* An error callback will reset the player. */
            }
        }
        playerRunning = false;
        // Keep a prepared, focused player in its existing foreground session
        // for the same bounded idle window in which we already retained it.
        // Quick resumes need neither foreground promotion nor a new focus
        // request through the car. Other audio apps can still take focus.
        boolean warmPause =
                userInitiated
                        && player != null
                        && ready
                        && !ended
                        && inForeground
                        && focusRequested
                        && hasFocus;
        // Audio has paused. Publish before persistence and cloud sync.
        if (current != null) publish(PlaybackState.STATE_PAUSED, null);
        if (!transientLoss && !warmPause) abandonFocus();
        savePosition();
        if (wasPlaying && current != null) listeningSync.record(store, current.id);
        if (!transientLoss) store.protectSyncPosition(null);
        if (current != null) {
            notifyChildrenChanged(RECENT);
            notifyChildrenChanged(EPISODES);
        }
        if (warmPause) scheduleIdle();
        else if (!transientLoss) leaveForeground(true);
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
            try {
                return trackOffset + Math.max(0, player.getCurrentPosition());
            } catch (IllegalStateException ignored) {
                /* Use last known position. */
            }
        }
        return Math.max(0, positionMs);
    }

    private long duration() {
        if (current != null && Store.isAudiobook(current.id))
            return book != null ? book.duration : current.durationMs;
        if (player != null && ready) {
            try {
                int duration = player.getDuration();
                if (duration > 0) return duration;
            } catch (IllegalStateException ignored) {
                /* Use feed metadata. */
            }
        }
        if (current == null) return -1;
        return current.durationMs > 0 ? current.durationMs : store.duration(current.id);
    }

    private void seek(long ms) {
        if (current == null) return;
        long duration = duration();
        long clamped =
                Math.max(
                        0L,
                        duration > 0
                                ? Math.min(
                                        Store.isAudiobook(current.id) ? duration - 1 : duration, ms)
                                : ms);
        if (book != null && AbsClient.trackAt(book.tracks, clamped) != bookTrack) {
            releasePlayer();
            publish(PlaybackState.STATE_BUFFERING, null);
            prepareBookTrack(Math.min(clamped, Math.max(0, duration - 1)));
            return;
        }
        if (seeking) {
            queuedSeek = clamped;
        } else if (player == null) {
            positionMs = clamped;
            if (Store.isAudiobook(current.id) && state == PlaybackState.STATE_BUFFERING) {
                explicitSeekDuringLoad = true;
                return;
            }
            prepare(current, clamped, false, true);
        } else if (!ready) {
            positionMs = clamped;
            explicitSeekDuringLoad = true;
        } else {
            seeking = true;
            requestedSeek = clamped;
            try {
                player.seekTo(Math.max(0, clamped - trackOffset), MediaPlayer.SEEK_CLOSEST);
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
        if (!streamingSource || current == null || playbackDownloadRequested) return;
        playbackDownloadRequested = true;
        Feed.Episode episode = current;
        java.util.concurrent.atomic.AtomicBoolean completion = finishedPlaybackDownload;
        browserWorker.execute(
                () -> {
                    synchronized (store) {
                        if (!(store.autoDelete() && completion.get())) store.download(episode);
                    }
                });
    }

    private Feed.Episode autoNext() {
        if (current == null
                || !wanted
                || continuationScope == null
                || Store.isAudiobook(current.id)) return null;
        String scope = continuationScope;
        boolean phone = PlaybackOrder.PHONE.equals(scope);
        List<String> order = phone ? store.phonePlaybackOrder() : pinnedCarOrder;
        if (order == null) return null;
        Surface surface = phone ? Surface.PHONE : Surface.CAR;
        if (store.findVisible(current.id, surface) == null) return null;
        Predicate<String> available = id -> isUnplayedAvailable(id, surface);
        if (!phone) {
            return store.find(
                    PlaybackOrder.immediateNext(
                            order, current.id, store::episodeSubscriptionKey, available));
        }
        return store.find(
                PlaybackOrder.nextInPodcast(
                        order, current.id, store::episodeSubscriptionKey, available));
    }

    private void finishEpisode() {
        if (current == null) return;
        Feed.Episode next = autoNext(); // Pick before filters remove the newly played episode.
        finishedPlaybackDownload.set(true);
        long duration = duration();
        positionMs = duration > 0 ? duration : position();
        ended = true;
        store.saveProgress(current.id, positionMs, duration, true);
        listeningSync.record(store, current.id);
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
        book = null;
        trackOffset = 0;
        store.protectDownload(null);
        publish(PlaybackState.STATE_PAUSED, null);
        leaveForeground(true);
        refreshBrowse();
    }

    private void stopPlayback() {
        savePosition();
        if (current != null && playerRunning) listeningSync.record(store, current.id);
        store.protectSyncPosition(null);
        wanted = false;
        abandonFocus();
        releasePlayer();
        book = null;
        trackOffset = 0;
        store.protectDownload(null);
        publish(current == null ? PlaybackState.STATE_NONE : PlaybackState.STATE_STOPPED, null);
        leaveForeground(false);
        startStop(false);
    }

    private void fail(String friendly) {
        savePosition();
        if (current != null && playerRunning) listeningSync.record(store, current.id);
        store.protectSyncPosition(null);
        wanted = false;
        abandonFocus();
        releasePlayer();
        book = null;
        trackOffset = 0;
        store.protectDownload(null);
        publish(PlaybackState.STATE_ERROR, friendly);
        leaveForeground(false);
        startStop(false);
    }

    private void releasePlayer() {
        bookLoadGeneration++;
        if (player != null) {
            MediaPlayer old = player;
            player = null;
            old.release();
        }
        ready = false;
        playerRunning = false;
        streamingSource = false;
        actualSpeed = 1f;
        configuredSpeed = 1f;
        seeking = false;
        requestedSeek = -1;
        queuedSeek = -1;
    }

    private void publishMetadata() {
        if (current == null) return;
        String title = shortText(current.title);
        String show = shortText(carLibrary.episodeShowTitle(current));
        MediaMetadata.Builder metadata =
                new MediaMetadata.Builder()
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
        if (!episode.id.equals(sessionArtworkId)
                || !episode.artworkUrls.equals(sessionArtworkUrls)) {
            clearSessionArtwork();
            sessionArtworkId = episode.id;
            sessionArtworkUrls = episode.artworkUrls;
        }
        if (sessionArtwork != null
                || sessionArtworkLoad != null
                || sessionArtworkUrls.isEmpty()
                || android.os.SystemClock.elapsedRealtime() < retryArtworkAfter) return;
        long generation = sessionArtworkGeneration;
        List<String> urls = sessionArtworkUrls;
        sessionArtworkLoad =
                artworkWorker.submit(
                        () -> {
                            Bitmap bitmap = null;
                            for (String url : urls) {
                                if (Thread.currentThread().isInterrupted()) return;
                                bitmap = ArtworkBitmaps.decodeForSession(store.artFile(url));
                                if (bitmap != null) break;
                            }
                            Bitmap image = bitmap;
                            handler.post(
                                    () -> {
                                        if (destroyed
                                                || current == null
                                                || generation != sessionArtworkGeneration) {
                                            if (image != null)
                                                image.recycle(); // Never published to the session.
                                            return;
                                        }
                                        sessionArtworkLoad = null;
                                        if (image == null) {
                                            retryArtworkAfter =
                                                    android.os.SystemClock.elapsedRealtime()
                                                            + 35_000L;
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
        browserWorker.execute(
                () -> {
                    int value = store.downloadState(id);
                    handler.post(
                            () -> {
                                if (!destroyed && current != null && id.equals(current.id)) {
                                    carDownloadState = value;
                                    // Rebuild just the published actions, without clearing an
                                    // active error,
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
        if (adjacentEpisode(true) != null) actions |= PlaybackState.ACTION_SKIP_TO_NEXT;
        if (current != null) actions |= PlaybackState.ACTION_SKIP_TO_PREVIOUS;
        Bundle extras = new Bundle();
        extras.putFloat(SPEED_KEY, preferredSpeed);
        if (advancedFrom != null && current != null && current.id.equals(advancedTo)) {
            extras.putString(ADVANCED_FROM_KEY, advancedFrom);
            extras.putString(ADVANCED_TO_KEY, advancedTo);
        }
        PlaybackState.Builder builder =
                new PlaybackState.Builder()
                        .setActions(actions)
                        .setExtras(extras)
                        .setState(
                                newState,
                                position,
                                playing ? actualSpeed : 0f,
                                SystemClock.elapsedRealtime());
        if (current != null) {
            builder.addCustomAction(BACK, "Back 15 seconds", R.drawable.ic_car_seek_back);
            builder.addCustomAction(FORWARD, "Forward 30 seconds", R.drawable.ic_car_seek_forward);
            builder.addCustomAction(
                    CYCLE_SPEED,
                    "Speed " + CarPlaybackSpeed.label(preferredSpeed),
                    carSpeedIcon(preferredSpeed));
            if (carDownloadState != Store.PENDING && carDownloadState != Store.DOWNLOADED)
                builder.addCustomAction(CAR_DOWNLOAD, "Download", R.drawable.ic_player_download);
            boolean played = store.listened(current.id);
            builder.addCustomAction(
                    played ? CAR_MARK_UNPLAYED : CAR_MARK_PLAYED,
                    played ? "Mark unplayed" : "Mark played",
                    played ? R.drawable.ic_player_unplayed : R.drawable.ic_player_played);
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
                startForeground(
                        NOTIFICATION,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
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
            startForegroundService(
                    new Intent(this, Playback.class).putExtra(START_TOKEN, startToken));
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
        if (retainNotification) scheduleIdle();
        else handler.removeCallbacks(idle);
    }

    private void scheduleIdle() {
        handler.removeCallbacks(idle);
        if (started) handler.postDelayed(idle, PAUSE_IDLE_MS);
    }

    private PendingIntent action(String action) {
        return PendingIntent.getService(
                this,
                0,
                new Intent(this, Playback.class)
                        .setAction(action)
                        .putExtra(START_TOKEN, startToken),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification notification() {
        boolean playing = state == PlaybackState.STATE_PLAYING || wanted;
        int toggleIcon =
                playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play;
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(current == null ? "Podcast" : shortText(current.title))
                .setContentText(shortText(carLibrary.episodeShowTitle(current)))
                .setContentIntent(launchActivity)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setOngoing(playing)
                .setOnlyAlertOnce(true)
                .setDeleteIntent(action(STOP))
                .setStyle(
                        new Notification.MediaStyle()
                                .setMediaSession(session.getSessionToken())
                                .setShowActionsInCompactView(0, 1, 2))
                .addAction(
                        new Notification.Action.Builder(
                                        Icon.createWithResource(
                                                this, android.R.drawable.ic_media_rew),
                                        "Back 15 seconds",
                                        action(BACK))
                                .build())
                .addAction(
                        new Notification.Action.Builder(
                                        Icon.createWithResource(this, toggleIcon),
                                        playing ? "Pause" : "Play",
                                        action(TOGGLE))
                                .build())
                .addAction(
                        new Notification.Action.Builder(
                                        Icon.createWithResource(
                                                this, android.R.drawable.ic_media_ff),
                                        "Forward 30 seconds",
                                        action(FORWARD))
                                .build())
                .build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // The browser must be exported, but its service-start commands are private to the
        // immutable notification actions and this instance's foreground start.
        if (intent == null || !startToken.equals(intent.getStringExtra(START_TOKEN))) {
            if (!started && !inForeground) stopSelf(startId);
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (TOGGLE.equals(action)) {
            if (wanted || state == PlaybackState.STATE_PLAYING) pause(false, true);
            else playResume(playbackSurface());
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

    @Override
    public void onDestroy() {
        destroyed = true;
        browserWorker.shutdownNow();
        bookWorker.shutdownNow();
        clearSessionArtwork();
        artworkWorker.shutdownNow();
        savePosition();
        if (current != null && playerRunning) listeningSync.record(store, current.id);
        store.protectSyncPosition(null);
        wanted = false;
        abandonFocus();
        releasePlayer();
        store.protectDownload(null);
        handler.removeCallbacksAndMessages(null);
        unregisterReceiver(storeChanges);
        unregisterReceiver(routeChanges);
        if (inForeground) stopForeground(STOP_FOREGROUND_REMOVE);
        notifications.cancel(NOTIFICATION);
        session.release();
        super.onDestroy();
    }
}
