package app.ramblepodcast.playback;

import static app.ramblepodcast.playback.CarBrowseRoute.EPISODES;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.support.v4.media.MediaBrowserCompat.MediaItem;
import android.support.v4.media.MediaDescriptionCompat;

import androidx.media.utils.MediaConstants;

import app.ramblepodcast.R;
import app.ramblepodcast.artwork.ArtworkProvider;
import app.ramblepodcast.data.Feed;
import app.ramblepodcast.data.Store;
import app.ramblepodcast.data.SubscriptionVisibility.Surface;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Builds car browse rows and remembers the complete order behind each paged list. */
final class CarLibrary {
    private static final int MAX_SAVED_ORDERS = 150;
    private final Context context;
    private final Store store;
    static final String CAR_DOWNLOAD = "app.singleshow.podcast.CAR_DOWNLOAD";
    static final String CAR_MARK_PLAYED = "app.singleshow.podcast.CAR_MARK_PLAYED";
    static final String CAR_MARK_UNPLAYED = "app.singleshow.podcast.CAR_MARK_UNPLAYED";
    private static final String DOWNLOAD_STATUS = "android.media.extra.DOWNLOAD_STATUS";

    private static final String PLAYABLE_STYLE = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT";
    private static final String BROWSABLE_STYLE =
            "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT";
    private final Map<String, List<String>> carPlaybackOrders =
            Collections.synchronizedMap(
                    new LinkedHashMap<String, List<String>>(16, .75f, true) {
                        @Override
                        protected boolean removeEldestEntry(
                                Map.Entry<String, List<String>> eldest) {
                            return size() > MAX_SAVED_ORDERS;
                        }
                    });

    CarLibrary(Context context, Store store) {
        this.context = context;
        this.store = store;
    }

    List<String> playbackOrder(String scope) {
        return carPlaybackOrders.get(scope);
    }

    Bundle rootStyles(Bundle rootHints) {
        Bundle styles = new Bundle();
        styles.putInt(PLAYABLE_STYLE, 1); // list, not grid
        styles.putInt(BROWSABLE_STYLE, 1);
        if (rootHints != null
                && rootHints.getInt(
                                MediaConstants.BROWSER_ROOT_HINTS_KEY_CUSTOM_BROWSER_ACTION_LIMIT)
                        > 0) {
            ArrayList<Bundle> actions = new ArrayList<>();
            actions.add(browseAction(CAR_DOWNLOAD, "Download", "ic_player_download"));
            actions.add(browseAction(CAR_MARK_PLAYED, "Mark played", "ic_player_played"));
            actions.add(browseAction(CAR_MARK_UNPLAYED, "Mark unplayed", "ic_player_unplayed"));
            styles.putParcelableArrayList(
                    MediaConstants.BROWSER_SERVICE_EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ROOT_LIST,
                    actions);
        }

        return styles;
    }

    List<MediaItem> tabs() {
        return Collections.singletonList(
                folder(CarBrowseRoute.PODCASTS, "Podcasts", R.drawable.ic_car_tab_podcasts));
    }

    /** Called on the browser worker. A cancelled request must not publish a partial queue. */
    List<MediaItem> episodePage(CarBrowseRoute page, int actionLimit) {
        List<MediaItem> items = new ArrayList<>();
        Map<String, Integer> downloads = store.downloadStates();
        Feed snapshot = store.carFeed;
        List<Feed.Episode> candidates =
                snapshot == null ? Collections.emptyList() : snapshot.episodes;
        List<Feed.Episode> episodes =
                page.unplayedEpisodes(candidates, store::episodeSubscriptionKey, store::listened);
        List<String> order = new ArrayList<>(episodes.size());
        String scope = page.scope();
        int end = Math.min(episodes.size(), page.offset + CarBrowseRoute.PAGE_SIZE);
        for (int i = 0; i < episodes.size(); i++) {
            if (Thread.currentThread().isInterrupted()) return null;
            Feed.Episode episode = episodes.get(i);
            // Autoplay can cross a page boundary. Only rendering is limited to this page.
            order.add(episode.id);
            if (i < page.offset || i >= end) continue;
            int download = downloads.getOrDefault(episode.id, Store.NONE);
            items.add(
                    browseItem(
                            episode,
                            download,
                            actionLimit,
                            PlaybackOrder.carMediaId(scope, episode.id)));
        }
        carPlaybackOrders.put(scope, Collections.unmodifiableList(order));
        if (end < episodes.size()) items.add(folder(page.nextPage(), "More episodes"));
        return items;
    }

    List<MediaItem> podcastFolders(int offset) {
        List<Store.Subscription> active = new ArrayList<>();
        for (Store.Subscription source : store.subscriptions())
            if (source.visibility.car) active.add(source);
        List<MediaItem> items = new ArrayList<>();
        int end = Math.min(active.size(), offset + CarBrowseRoute.SHOWS_PER_PAGE);
        for (int i = offset; i < end; i++) {
            Store.Subscription source = active.get(i);
            items.add(showFolder(source));
        }
        if (offset == 0) {
            items.add(folder(EPISODES, "All episodes", R.drawable.ic_car_tab_episodes));
        }
        if (end < active.size())
            items.add(
                    folder(
                            CarBrowseRoute.podcasts(end),
                            "More podcasts",
                            R.drawable.ic_car_tab_podcasts));
        return items;
    }

    MediaItem showFolder(Store.Subscription source) {
        return folderItem(
                CarBrowseRoute.show(source.key, 0),
                shortText(source.displayName),
                ArtworkProvider.showUri(context, source));
    }

    private MediaItem folder(String id, String title) {
        return folderItem(id, title, ArtworkProvider.uri(context, null));
    }

    private MediaItem folder(String id, String title, int tabIcon) {
        // Car hosts tint the icon's alpha mask; full-bleed cover art becomes a solid block.
        Uri icon =
                new Uri.Builder()
                        .scheme(android.content.ContentResolver.SCHEME_ANDROID_RESOURCE)
                        .authority(context.getPackageName())
                        .appendPath(Integer.toString(tabIcon))
                        .build();
        return folderItem(id, title, icon);
    }

    private static MediaItem folderItem(String id, String title, Uri icon) {
        return new MediaItem(
                new MediaDescriptionCompat.Builder()
                        .setMediaId(id)
                        .setTitle(title)
                        .setIconUri(icon)
                        .build(),
                MediaItem.FLAG_BROWSABLE);
    }

    private Bundle browseAction(String action, String label, String icon) {
        Bundle description = new Bundle();
        description.putString(MediaConstants.EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ID, action);
        description.putString(MediaConstants.EXTRAS_KEY_CUSTOM_BROWSER_ACTION_LABEL, label);
        description.putString(
                MediaConstants.EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ICON_URI,
                "android.resource://" + context.getPackageName() + "/drawable/" + icon);
        return description;
    }

    static Bundle actionReply(String id, String message) {
        Bundle reply = new Bundle();
        if (id != null)
            reply.putString(
                    MediaConstants.EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_REFRESH_ITEM, id);
        reply.putString(MediaConstants.EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_MESSAGE, message);
        return reply;
    }

    static boolean isEpisodeAction(String action) {
        return CAR_DOWNLOAD.equals(action)
                || CAR_MARK_PLAYED.equals(action)
                || CAR_MARK_UNPLAYED.equals(action);
    }

    boolean applyEpisodeAction(Feed.Episode episode, String action) {
        if (CAR_DOWNLOAD.equals(action)) return store.download(episode);
        boolean marked = CAR_MARK_PLAYED.equals(action);
        if (marked != store.listened(episode.id)) store.setListened(episode.id, marked);
        return true;
    }

    static String episodeActionMessage(String action, boolean ok) {
        if (CAR_DOWNLOAD.equals(action))
            return ok ? "Download queued." : "Couldn’t queue download.";
        return CAR_MARK_PLAYED.equals(action) ? "Marked played." : "Marked unplayed.";
    }

    MediaItem browseItem(Feed.Episode episode, int download, int actionLimit) {
        return browseItem(episode, download, actionLimit, episode.id);
    }

    MediaItem browseItem(Feed.Episode episode, int download, int actionLimit, String itemId) {
        Bundle details = new Bundle();
        details.putLong(DOWNLOAD_STATUS, mediaDownloadStatus(download));
        long position = store.position(episode.id);
        long knownDuration = store.duration(episode.id);
        long duration = knownDuration > 0 ? knownDuration : episode.durationMs;
        boolean played = store.listened(episode.id);
        details.putInt(
                MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_STATUS,
                played
                        ? MediaConstants.DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_FULLY_PLAYED
                        : position > 0
                                ? MediaConstants
                                        .DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED
                                : MediaConstants
                                        .DESCRIPTION_EXTRAS_VALUE_COMPLETION_STATUS_NOT_PLAYED);
        if (played || duration > 0)
            details.putDouble(
                    MediaConstants.DESCRIPTION_EXTRAS_KEY_COMPLETION_PERCENTAGE,
                    played
                            ? 1d
                            : Math.min(.99, ListeningProgress.fraction(position, duration, 0, 0)));
        if (actionLimit > 0) {
            ArrayList<String> actions = new ArrayList<>();
            if (download != Store.PENDING && download != Store.DOWNLOADED)
                actions.add(CAR_DOWNLOAD);
            if (actions.size() < actionLimit)
                actions.add(played ? CAR_MARK_UNPLAYED : CAR_MARK_PLAYED);
            details.putStringArrayList(
                    MediaConstants.DESCRIPTION_EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ID_LIST, actions);
        }
        return new MediaItem(
                new MediaDescriptionCompat.Builder()
                        .setMediaId(itemId)
                        .setTitle(shortText(episode.title))
                        .setSubtitle(browseSubtitle(episode, duration))
                        .setIconUri(ArtworkProvider.uri(context, episode))
                        .setExtras(details)
                        .build(),
                MediaItem.FLAG_PLAYABLE);
    }

    private String browseSubtitle(Feed.Episode episode, long duration) {
        String source = episodeShowTitle(episode);
        if (duration <= 0) return shortText(source);
        String time = displayDuration(duration);
        if (Store.isAudiobook(episode.id) && !episode.author.isEmpty())
            return shortText(time + " · " + episode.author);
        return store.visibleSubscriptionCount(Surface.CAR) > 1
                ? shortText(time + " · " + source)
                : time;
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

    String episodeShowTitle(Feed.Episode episode) {
        if (episode != null && !episode.author.isEmpty()) return episode.author;
        String source = episode == null ? "" : store.episodeShowName(episode.id);
        return source == null || source.trim().isEmpty() ? store.showName(Surface.CAR) : source;
    }

    static String shortText(String s) {
        if (s.length() <= 220) return s;
        int end = Character.isHighSurrogate(s.charAt(219)) ? 219 : 220;
        return s.substring(0, end) + "…";
    }
}
