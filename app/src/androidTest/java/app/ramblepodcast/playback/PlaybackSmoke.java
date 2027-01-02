package app.ramblepodcast.playback;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.support.v4.media.MediaBrowserCompat;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.media.utils.MediaConstants;

import app.ramblepodcast.MainActivity;
import app.ramblepodcast.R;
import app.ramblepodcast.artwork.ArtworkBitmaps;
import app.ramblepodcast.data.Feed;
import app.ramblepodcast.data.StableIds;
import app.ramblepodcast.data.Store;
import app.ramblepodcast.data.SubscriptionVisibility.Surface;
import app.ramblepodcast.data.sync.ListeningSync;
import app.ramblepodcast.data.sync.ProgressSyncState;
import app.ramblepodcast.ui.player.CommentChapters;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/** Real on-device player, download manager, and media browser using a synthetic debug-only feed. */
public final class PlaybackSmoke extends Instrumentation {
    private static final String SECRET = "fixture-secret-only";
    private Bundle args;

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        args = arguments;
        start();
    }

    @Override
    public void onStart() {
        Bundle outcome = new Bundle();
        try {
            if ("true".equals(args.getString("welcomeOnly"))) {
                exerciseWelcome();
                outcome.putString("welcome_import_choices", "PASS");
                finish(Activity.RESULT_OK, outcome);
                return;
            }
            exercise();
            if (legacyOnly()) outcome.putString("legacy_subscription_migration", "PASS");
            else if (multiOnly()) outcome.putString("subscriptions_download_manager", "PASS");
            else if (continuationOnly())
                outcome.putString("list_autoplay_and_playback_download", "PASS");
            else if (chapterImportOnly()) outcome.putString("episode_chapter_import", "PASS");
            else outcome.putString("car_browse_actions", "PASS");
            if (!carOnly()
                    && !multiOnly()
                    && !legacyOnly()
                    && !continuationOnly()
                    && !chapterImportOnly()) {
                outcome.putString("stream", "PASS");
                outcome.putString("browse_art_chapters", "PASS");
                outcome.putString("offline_resume_speed_autodelete", "PASS");
                outcome.putString("autodownload_new_only", "PASS");
            }
            finish(Activity.RESULT_OK, outcome);
        } catch (Throwable error) {
            outcome.putString("failure", error.getMessage());
            outcome.putString("type", error.getClass().getName());
            finish(Activity.RESULT_CANCELED, outcome);
        }
    }

    private void exerciseWelcome() {
        Context context = getTargetContext();
        check(!Store.get(context).hasFeed(), "Welcome test requires a fresh install");
        Activity activity =
                startActivitySync(
                        new Intent(context, MainActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        ActivityMonitor picker =
                addMonitor(
                        new IntentFilter(Intent.ACTION_OPEN_DOCUMENT),
                        new ActivityResult(Activity.RESULT_CANCELED, null),
                        true);
        try {
            await(
                    () ->
                            welcomeAction("RSS feed") != null
                                    && welcomeAction("Audiobookshelf") != null
                                    && welcomeAction("Restore backup") != null
                                    && welcomeAction("Import OPML") != null,
                    5000,
                    "Fresh installation shows all setup choices");
            for (String action : List.of("Restore backup", "Import OPML")) {
                int before = picker.getHits();
                AccessibilityNodeInfo button = welcomeAction(action);
                check(
                        button != null && button.performAction(AccessibilityNodeInfo.ACTION_CLICK),
                        "Activated " + action);
                await(
                        () -> picker.getHits() == before + 1,
                        5000,
                        action + " opens the document picker");
                waitForIdleSync();
            }
            check(
                    !Store.get(context).hasFeed(),
                    "Cancelling either picker leaves the install empty");
        } finally {
            removeMonitor(picker);
            runOnMainSync(activity::finish);
        }
    }

    private AccessibilityNodeInfo welcomeAction(String label) {
        AccessibilityNodeInfo root = getUiAutomation().getRootInActiveWindow();
        if (root == null) return null;
        for (AccessibilityNodeInfo node : root.findAccessibilityNodeInfosByText(label)) {
            if (!label.contentEquals(node.getText() == null ? "" : node.getText())) continue;
            for (AccessibilityNodeInfo item = node; item != null; item = item.getParent()) {
                if (item.isEnabled() && item.isClickable()) return item;
            }
        }
        return null;
    }

    private boolean chapterImportOnly() {
        return "true".equals(args.getString("chapterImportOnly"));
    }

    private static InputStream chapterInput(String data) {
        return new java.io.ByteArrayInputStream(
                data.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static void exerciseChapterImport(Store store, Feed.Episode first, Feed.Episode second)
            throws Exception {
        store.removeChapterImport(first.id);
        int startGeneration = store.chapterImportGeneration();
        check(
                store.importedChapters(first.id) == null,
                "Starts with the episode's original chapters");
        try {
            store.importChapters(
                    first.id,
                    chapterInput(
                            "{\"version\":\"1.2.0\",\"chapters\":[{\"startTime\":3.125,\"title\":\"Local"
                                    + " intro\"}]}"));
            check(
                    store.chapterImportGeneration() == startGeneration + 1,
                    "Successful save invalidates the displayed list");
            List<Feed.Chapter> imported = store.importedChapters(first.id);
            check(
                    imported.size() == 1
                            && imported.get(0).startMs == 3125
                            && "Local intro".equals(imported.get(0).title),
                    "Saved override retains title and millisecond position");
            check(
                    store.importedChapters(second.id) == null,
                    "Import is scoped to the selected episode");
            try {
                store.importChapters(first.id, chapterInput("{\"chapters\":[]}"));
                throw new AssertionError("Invalid replacement was accepted");
            } catch (java.io.IOException expected) {
            }
            check(
                    store.importedChapters(first.id).get(0).startMs == 3125,
                    "Invalid replacement preserves old chapters");
            String converted =
                    CommentChapters.json(
                            CommentChapters.parse("[0:00] Intro\n   > 0:08 Second chapter"),
                            "@fixture");
            store.importCommentChapters(first.id, converted);
            List<Feed.Chapter> directlyImported = store.importedChapters(first.id);
            check(
                    directlyImported.size() == 2
                            && directlyImported.get(1).startMs == 8000L
                            && "> Second chapter".equals(directlyImported.get(1).title),
                    "The converter imports into the open episode without a local JSON file");
            check(store.importedChapters(second.id) == null, "Neighboring episode stays unchanged");
            store.removeDownload(first.id);
            check(
                    store.importedChapters(first.id).size() == 2,
                    "Removing audio doesn't remove imported chapters");
        } finally {
            store.removeChapterImport(first.id);
        }
        check(
                store.importedChapters(first.id) == null && store.chapters(first).size() == 2,
                "Removing override restores feed chapters");
    }

    private void exercise() throws Exception {
        Context context = getTargetContext();
        check(
                (context.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0,
                "Test needs a debug build");
        Uri fixture = Uri.parse(args.getString("feed", ""));
        check(
                "http".equals(fixture.getScheme())
                        && ("10.0.2.2".equals(fixture.getHost())
                                || "127.0.0.1".equals(fixture.getHost()))
                        && fixture.getPort() == 19879,
                "Only the local synthetic fixture is allowed");
        if (legacyOnly()) {
            exerciseLegacyMigration(context, fixture);
            return;
        }
        Store store = Store.get(context);
        String fixtureKey = StableIds.hash(fixture.toString());
        check(
                !store.hasFeed()
                        || store.subscriptions().stream()
                                .filter(subscription -> subscription.visibility.any())
                                .findFirst()
                                .map(subscription -> fixtureKey.equals(subscription.key))
                                .orElse(false),
                "Refusing to overwrite an existing subscription");
        request(fixture, "reset");
        store.setAutoDownload(false);
        store.setWifiOnly(false);
        store.setAutoDelete(false);
        store.addSubscription(fixture.toString());
        await(
                () -> store.feed != null && store.feed.episodes.size() == 47 && !store.refreshing,
                20_000,
                "Fixture feed loaded 47 episodes (actual error: " + store.error + ")");
        if (multiOnly()) {
            exerciseSubscriptions(context, store, fixture);
            return;
        }
        Feed.Episode first = store.feed.episodes.get(0);
        Feed.Episode second = store.feed.episodes.get(1);
        store.setListened(first.id, false);
        store.removeDownload(first.id);
        check(
                "Fixture episode 1".equals(first.title)
                        && first.durationMs == 24_000L
                        && first.lengthBytes > 0,
                "Feed episode metadata");
        check(
                store.chapters(first).size() == 2 && store.chapters(first).get(1).startMs == 8_000L,
                "External Podcast Namespace chapter positions");

        if (chapterImportOnly()) {
            exerciseChapterImport(store, first, second);
            return;
        }
        Activity activity =
                startActivitySync(
                        new Intent(context, MainActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<MediaBrowser> browserRef = new AtomicReference<>();
        CountDownLatch connected = new CountDownLatch(1);
        runOnMainSync(
                () -> {
                    MediaBrowser browser =
                            new MediaBrowser(
                                    context,
                                    new ComponentName(context, Playback.class),
                                    new MediaBrowser.ConnectionCallback() {
                                        @Override
                                        public void onConnected() {
                                            connected.countDown();
                                        }
                                    },
                                    null);
                    browserRef.set(browser);
                    browser.connect();
                });
        check(connected.await(10, TimeUnit.SECONDS), "Native MediaBrowser connected");
        MediaBrowser browser = browserRef.get();
        MediaController media = new MediaController(context, browser.getSessionToken());
        MediaController.TransportControls controls = media.getTransportControls();
        MediaBrowserCompat compat = connectCompat(context);
        try {
            if (continuationOnly()) {
                exercisePlaybackContinuation(store, media, browser);
                return;
            }
            List<MediaBrowser.MediaItem> tabs = children(browser, browser.getRoot());
            check(tabs.size() == 1 && tabs.get(0).isBrowsable(), "One browsable car tab");
            verifyTabIcons(context, tabs);
            check(
                    "Podcasts".contentEquals(tabs.get(0).getDescription().getTitle()),
                    "Podcasts is the only car tab");
            List<MediaBrowser.MediaItem> shows = children(browser, tabs.get(0).getMediaId());
            MediaBrowser.MediaItem show =
                    shows.stream()
                            .filter(
                                    item ->
                                            store.subscriptions()
                                                    .get(0)
                                                    .displayName
                                                    .contentEquals(
                                                            item.getDescription().getTitle()))
                            .findFirst()
                            .orElseThrow(
                                    () -> new AssertionError("Active subscription in Podcasts"));
            check(
                    show.isBrowsable()
                            && !show.getMediaId().contains(SECRET)
                            && "content".equals(show.getDescription().getIconUri().getScheme()),
                    "Opaque show item with cover");
            String showId = show.getMediaId();
            check(shows.size() == 2, "Only the active show and All episodes");
            String allId =
                    shows.stream()
                            .filter(
                                    item ->
                                            "All episodes"
                                                    .contentEquals(
                                                            item.getDescription().getTitle()))
                            .findFirst()
                            .orElseThrow(() -> new AssertionError("All episodes folder"))
                            .getMediaId();
            for (Feed.Episode episode : store.feed.episodes) store.setListened(episode.id, false);
            Feed.Episode oldest = store.feed.episodes.get(46);
            for (String folder : List.of(showId, allId)) {
                List<MediaBrowser.MediaItem> rows = children(browser, folder);
                check(
                        rows.get(0).isPlayable()
                                && oldest.id.equals(
                                        PlaybackOrder.episodeId(rows.get(0).getMediaId())),
                        "Oldest unplayed is first, with no sorting row");
            }
            store.saveProgress(oldest.id, 1800, 24_000, false);
            for (String folder : List.of(showId, allId)) {
                check(
                        children(browser, folder).get(0).getMediaId().endsWith(oldest.id),
                        "Partially played episode remains unplayed");
            }
            store.setListened(oldest.id, true);
            for (String folder : List.of(showId, allId)) {
                check(
                        children(browser, folder).stream()
                                .noneMatch(
                                        item ->
                                                oldest.id.equals(
                                                        PlaybackOrder.episodeId(
                                                                item.getMediaId()))),
                        "Played episode excluded from both lists");
            }
            store.setListened(oldest.id, false);
            ArrayList<Bundle> carActions =
                    compat.getExtras()
                            .getParcelableArrayList(
                                    MediaConstants
                                            .BROWSER_SERVICE_EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ROOT_LIST);
            check(carActions != null && carActions.size() == 3, "Car action definitions");
            String downloadAction =
                    carActions.get(0).getString(MediaConstants.EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ID);
            String markPlayed =
                    carActions.get(1).getString(MediaConstants.EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ID);
            String markUnplayed =
                    carActions.get(2).getString(MediaConstants.EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ID);
            MediaBrowserCompat.MediaItem firstViaCar = compatItem(compat, first.id);
            ArrayList<String> actions =
                    firstViaCar
                            .getDescription()
                            .getExtras()
                            .getStringArrayList(
                                    MediaConstants
                                            .DESCRIPTION_EXTRAS_KEY_CUSTOM_BROWSER_ACTION_ID_LIST);
            check(
                    actions != null
                            && actions.equals(java.util.Arrays.asList(downloadAction, markPlayed)),
                    "Car exposes download and mark played");
            carAction(compat, markPlayed, first.id);
            check(
                    store.listened(first.id),
                    "Car marks played in the shared store without starting audio");
            check(
                    children(browser, showId).size() == 46
                            && children(browser, children(browser, showId).get(45).getMediaId())
                                    .stream()
                                    .noneMatch(
                                            it ->
                                                    first.id.equals(
                                                            PlaybackOrder.episodeId(
                                                                    it.getMediaId()))),
                    "Marked episode removed from the unplayed pages");
            carAction(compat, markUnplayed, first.id);
            check(!store.listened(first.id), "Car marks unplayed in the shared store");
            if (carOnly()) {
                carAction(compat, downloadAction, first.id);
                await(
                        () -> store.downloaded(first.id),
                        35_000,
                        "Car action downloaded the episode");
                check(
                        compatItem(compat, first.id)
                                        .getDescription()
                                        .getExtras()
                                        .getLong("android.media.extra.DOWNLOAD_STATUS")
                                == 2,
                        "Download status updated after car action");
                check(
                        !hasState(media, PlaybackState.STATE_PLAYING),
                        "Downloading did not start playback");
                return;
            }
            List<MediaBrowser.MediaItem> page = children(browser, allId);
            check(
                    page.size() == 46 && page.get(0).isPlayable() && page.get(45).isBrowsable(),
                    "45 flat episodes + archive entry");
            List<MediaBrowser.MediaItem> tail = children(browser, page.get(45).getMediaId());
            check(tail.size() == 2, "Remaining episodes visible");
            MediaBrowser.MediaItem item = tail.get(1);
            Uri icon = item.getDescription().getIconUri();
            check(
                    PlaybackOrder.episodeId(item.getMediaId()).equals(first.id)
                            && item.getDescription().getMediaUri() == null
                            && !item.getMediaId().contains(SECRET)
                            && icon != null
                            && !icon.toString().contains(SECRET)
                            && "content".equals(icon.getScheme()),
                    "Opaque media ID and artwork URI; no enclosure URI");
            int red = pixel(context, icon);
            int blue = pixel(context, tail.get(0).getDescription().getIconUri());
            check(
                    Color.red(red) > 200
                            && Color.blue(blue) > 200
                            && Color.blue(red) < 70
                            && Color.red(blue) < 70
                            && !first.artwork.equals(second.artwork),
                    "Distinct episode-specific artwork via content provider");

            store.renameSubscription(fixtureKey, "Fixture alias");
            controls.playFromMediaId(first.id, null);
            await(
                    () -> hasState(media, PlaybackState.STATE_PLAYING),
                    15_000,
                    "Stream starts from browser media ID");
            await(() -> idIs(media, first.id), 3000, "Playing metadata ID");
            await(
                    () -> hasSessionArtwork(media, first.id, true),
                    5000,
                    "Media controller receives the red episode cover as a bounded bitmap");
            await(
                    () ->
                            "Fixture alias"
                                    .equals(
                                            metadataText(
                                                    media,
                                                    MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)),
                    3000,
                    "Custom show name appears in the shared car playback metadata");
            store.renameSubscription(fixtureKey, "");
            await(
                    () ->
                            store.feed.title.equals(
                                    metadataText(
                                            media, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)),
                    3000,
                    "Clearing the alias updates the current car metadata without reopening the"
                            + " app");
            check(
                    media.getMetadata().getString(MediaMetadata.METADATA_KEY_MEDIA_URI) == null,
                    "No media URI on session");
            setSpeed(controls, 1.5f);
            await(
                    () -> Math.abs(media.getPlaybackState().getPlaybackSpeed() - 1.5f) < 0.02f,
                    3000,
                    "Active 1.5× playback");
            PlaybackState.CustomAction speedAction = carSpeedAction(media);
            check(
                    speedAction != null
                            && "Speed 1.5×".contentEquals(speedAction.getName())
                            && speedAction.getIcon() == R.drawable.ic_car_speed_150,
                    "Car shows its current speed");
            controls.sendCustomAction(speedAction.getAction(), null);
            await(
                    () ->
                            Math.abs(media.getPlaybackState().getPlaybackSpeed() - 1.75f) < 0.02f
                                    && "Speed 1.75×".contentEquals(carSpeedAction(media).getName()),
                    3000,
                    "Car action updates playback and the displayed rate");
            await(() -> position(media) >= 1_500L, 4000, "Playback progressed while streaming");
            controls.pause();
            await(
                    () ->
                            hasState(media, PlaybackState.STATE_PAUSED)
                                    && store.position(first.id) > 0,
                    5_000,
                    "Pause position persisted");
            exerciseResponsivePlayback(context, store, media, first);
            long paused = store.position(first.id);
            controls.sendCustomAction(carSpeedAction(media).getAction(), null);
            await(
                    () ->
                            reportsSpeed(media, first.id, 2f)
                                    && hasState(media, PlaybackState.STATE_PAUSED),
                    3000,
                    "Cycling speed while paused updates the setting without starting playback");
            setSpeed(controls, 1.25f);
            await(
                    () -> Math.abs(store.episodeSpeed(first.id) - 1.25f) < 0.02f,
                    3000,
                    "Paused speed persisted");
            check(
                    hasState(media, PlaybackState.STATE_PAUSED) && !store.listened(first.id),
                    "Changing speed while paused did not start or mark played");
            Bundle dismiss = new Bundle();
            dismiss.putString(MediaMetadata.METADATA_KEY_MEDIA_ID, second.id);
            controls.sendCustomAction(Playback.DISMISS_MINI_ACTION, dismiss);
            dismiss = new Bundle();
            dismiss.putString(MediaMetadata.METADATA_KEY_MEDIA_ID, first.id);
            controls.sendCustomAction(Playback.DISMISS_MINI_ACTION, dismiss);
            await(
                    () ->
                            hasState(media, PlaybackState.STATE_STOPPED)
                                    && store.miniPlayerDismissed(first.id),
                    5_000,
                    "Mini-player dismissal stops the current stream");
            check(
                    !store.miniPlayerDismissed(second.id)
                            && store.position(first.id) == paused
                            && !store.listened(first.id),
                    "Dismissal preserved the listening position and unplayed state");

            await(
                    () -> store.downloaded(first.id),
                    35_000,
                    "Playing the stream also downloaded its audio");
            check(
                    "file".equals(store.audioUri(first).getScheme()),
                    "Resolved source prefers local downloaded file");
            check(
                    compatItem(compat, first.id)
                                    .getDescription()
                                    .getExtras()
                                    .getLong("android.media.extra.DOWNLOAD_STATUS")
                            == 2,
                    "Downloaded episode indicator available in the car");
            request(fixture, "offline");
            store.setAutoDelete(true);
            controls.playFromMediaId(first.id, null);
            await(
                    () -> hasState(media, PlaybackState.STATE_PLAYING) && position(media) >= paused,
                    12_000,
                    "Resumed download with audio server disabled");
            check(
                    Math.abs(media.getPlaybackState().getPlaybackSpeed() - 1.25f) < 0.02f,
                    "Stored 1.25× speed restored on offline playback");
            check(
                    !store.listened(first.id) && store.downloaded(first.id),
                    "Not deleted before completion");
            check(!store.miniPlayerDismissed(first.id), "Resuming restores the mini-player");
            controls.seekTo(23_300L);
            await(
                    () ->
                            hasState(media, PlaybackState.STATE_PAUSED)
                                    && store.listened(first.id)
                                    && !store.downloaded(first.id),
                    12_000,
                    "Natural finish marked listened and removed only the download");
            check(idIs(media, first.id), "No surprise autoplay of the next episode");

            request(fixture, "reset");
            exerciseBufferingPlayback(fixture, media, second);
            await(
                    () -> hasSessionArtwork(media, second.id, false),
                    5000,
                    "Media controller receives the blue cover after switching episodes");
            controls.pause();
            store.setAutoDownload(true);
            refresh(store);
            for (Feed.Episode existing : store.feed.episodes) {
                if (existing.id.equals(second.id)) continue;
                check(
                        store.downloadState(existing.id) == Store.NONE,
                        "Enabling auto-download did not queue existing episodes");
            }
            request(fixture, "publish");
            refresh(store);
            check(
                    store.feed.episodes.size() == 49,
                    "Refreshed feed contains a new episode and an older archive addition");
            Feed.Episode newest = store.feed.episodes.get(0);
            Feed.Episode archive = store.feed.episodes.get(store.feed.episodes.size() - 1);
            check(
                    "Fixture episode 48".equals(newest.title)
                            && "Fixture episode 49".equals(archive.title),
                    "Latest and archive fixtures");
            await(
                    () -> store.downloaded(newest.id),
                    35_000,
                    "New release downloaded automatically");
            for (Feed.Episode other : store.feed.episodes) {
                if (!newest.id.equals(other.id) && !second.id.equals(other.id)) {
                    check(
                            store.downloadState(other.id) == Store.NONE,
                            "Backlog and older archive addition left alone");
                }
            }
        } finally {
            store.setAutoDownload(false);
            store.renameSubscription(fixtureKey, "");
            request(fixture, "reset");
            runOnMainSync(
                    () -> {
                        compat.disconnect();
                        browser.disconnect();
                        activity.finish();
                    });
        }
    }

    private static void verifyTabIcons(Context context, List<MediaBrowser.MediaItem> tabs) {
        int[] expected = {R.drawable.ic_car_tab_podcasts};
        HashSet<Integer> silhouettes = new HashSet<>();
        for (int i = 0; i < tabs.size(); i++) {
            Uri icon = tabs.get(i).getDescription().getIconUri();
            check(
                    icon != null
                            && "android.resource".equals(icon.getScheme())
                            && context.getPackageName().equals(icon.getAuthority())
                            && Integer.toString(expected[i]).equals(icon.getLastPathSegment()),
                    "Tab icon points to its drawable");
            Drawable drawable = context.getDrawable(expected[i]);
            check(drawable != null, "Tab drawable loads");
            Bitmap bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
            try {
                drawable.setBounds(0, 0, 48, 48);
                drawable.draw(new Canvas(bitmap));
                int[] pixels = new int[48 * 48];
                bitmap.getPixels(pixels, 0, 48, 0, 0, 48, 48);
                int nonTransparent = 0;
                for (int pixel : pixels) if (Color.alpha(pixel) != 0) nonTransparent++;
                check(
                        pixels[0] == 0 && nonTransparent > 150 && nonTransparent < 1300,
                        "Tab drawable has a visible silhouette and a transparent background");
                check(
                        silhouettes.add(java.util.Arrays.hashCode(pixels)),
                        "Tab drawable is distinct");
            } finally {
                bitmap.recycle();
            }
        }
    }

    private boolean legacyOnly() {
        return "true".equals(String.valueOf(args.get("legacyOnly")));
    }

    private static void exerciseLegacyMigration(Context context, Uri fixture) throws Exception {
        android.content.SharedPreferences prefs =
                context.getSharedPreferences("library", Context.MODE_PRIVATE);
        check(
                !prefs.contains("url") && !prefs.contains("subscriptions:v1"),
                "Migration fixture needs a fresh install");
        byte[] bytes;
        try (InputStream input = new URL(fixture.toString()).openStream();
                java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            for (int n; (n = input.read(buffer)) != -1; ) output.write(buffer, 0, n);
            bytes = output.toByteArray();
        }
        Feed original = Feed.parse(new java.io.ByteArrayInputStream(bytes), fixture.toString());
        String id = original.episodes.get(0).id;
        try (java.io.DataOutputStream cache =
                new java.io.DataOutputStream(
                        context.openFileOutput("feed.cache", Context.MODE_PRIVATE))) {
            cache.writeUTF(fixture.toString());
            cache.writeUTF(fixture.toString());
            cache.write(bytes);
        }
        byte[] digest =
                java.security.MessageDigest.getInstance("SHA-256")
                        .digest(
                                fixture.toString()
                                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        StringBuilder key = new StringBuilder(64);
        for (byte b : digest) {
            key.append(Character.forDigit((b >> 4) & 15, 16));
            key.append(Character.forDigit(b & 15, 16));
        }
        check(
                prefs.edit()
                        .putString("url", fixture.toString())
                        .putString("last", id)
                        .putLong("pos:" + id, 2500)
                        .putBoolean("played:" + id, true)
                        .commit(),
                "Write old app preferences");
        check(
                context.getSharedPreferences("show_labels", Context.MODE_PRIVATE)
                        .edit()
                        .putString(key.toString(), "My old alias")
                        .commit(),
                "Write old show alias");
        Store store = Store.get(context);
        check(
                store.activeSubscriptionCount() == 1
                        && store.find(id) != null
                        && store.feed.episodes.size() == 47,
                "Legacy cache loaded as an active subscription with existing IDs");
        check(
                store.position(id) == 2500 && store.listened(id) && id.equals(store.lastId()),
                "Playback progress unchanged");
        check("My old alias".equals(store.episodeShowName(id)), "Custom show alias retained");
        store.removeSubscription(key.toString());
        check(
                !store.hasFeed() && store.listened(id) && store.position(id) == 2500,
                "Removing a migrated podcast keeps its history");
        store.addSubscription(fixture.toString());
        await(
                () -> !store.addingSubscription && store.find(id) != null,
                20_000,
                "Re-added migrated podcast keeps the original episode IDs");
        check(
                store.listened(id) && store.position(id) == 2500,
                "Legacy listening history survives re-subscription");

        // Simulate fresh preferences after exporting a removed feed. This test runs
        // only on the disposable legacy migration fixture, never a personal library.
        store.removeSubscription(key.toString());
        byte[] backup = store.exportBackup();
        check(
                !new String(backup, java.nio.charset.StandardCharsets.UTF_8)
                        .contains(fixture.toString()),
                "Removed feed URL is not included in the exported backup");
        check(prefs.edit().clear().commit(), "Clear fixture preferences");
        check(
                !store.listened(id) && store.position(id) == 0,
                "No listening history remains before restore");
        check(
                store.restoreBackup(new java.io.ByteArrayInputStream(backup)) == 0
                        && !store.hasFeed(),
                "Restoring history does not recreate a removed subscription");
        store.addSubscription(fixture.toString());
        await(
                () -> !store.addingSubscription && store.find(id) != null,
                20_000,
                "Restore and re-add preserve legacy episode IDs");
        check(
                store.listened(id) && store.position(id) == 2500,
                "Portable backup preserves removed legacy feed history");
    }

    private boolean multiOnly() {
        return "true".equals(String.valueOf(args.get("multiOnly")));
    }

    private void exerciseSubscriptions(Context context, Store store, Uri fixture) throws Exception {
        check(store.activeSubscriptionCount() == 1, "Start from a fresh synthetic feed");
        Feed.Episode first = store.feed.episodes.get(0);
        store.setListened(first.id, true);
        store.setAutoDownload(true);
        store.addSubscription(
                fixture.buildUpon().path("/feed-alt.xml").clearQuery().build().toString());
        await(
                () ->
                        !store.addingSubscription
                                && store.activeSubscriptionCount() == 2
                                && store.feed.episodes.size() == 94,
                20_000,
                "Both feeds loaded with isolated IDs");
        Store.Subscription second =
                store.subscriptions().stream()
                        .filter(it -> "Second fixture show".equals(it.title))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("Second subscription"));
        store.renameSubscription(second.key, "My second feed");
        Feed.Episode other =
                store.feed.episodes.stream()
                        .filter(it -> first.title.equals(it.title) && !first.id.equals(it.id))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("Same GUID stays independent"));
        check(
                "My second feed".equals(store.episodeShowName(other.id))
                        && store.listened(first.id)
                        && !store.listened(other.id),
                "Existing episode data and separate source alias");
        check(
                store.downloadState(other.id) == Store.NONE,
                "Adding a feed did not download its backlog");
        check(store.download(other), "Manual download queued");
        await(() -> store.downloaded(other.id), 35_000, "Second-feed download completed");
        exercisePodcastSpeeds(context, store, first, other);
        store.setSubscriptionActive(second.key, Surface.PHONE, false);
        check(
                store.feed.episodes.size() == 47
                        && store.carFeed.episodes.size() == 94
                        && store.findVisible(other.id, Surface.PHONE) == null
                        && store.findVisible(other.id, Surface.CAR) != null,
                "Phone visibility does not disable the car subscription");
        store.setSubscriptionActive(second.key, Surface.PHONE, true);
        store.setSubscriptionActive(second.key, Surface.CAR, false);
        check(
                store.feed.episodes.size() == 94
                        && store.carFeed.episodes.size() == 47
                        && store.findVisible(other.id, Surface.PHONE) != null
                        && store.findVisible(other.id, Surface.CAR) == null,
                "Car visibility does not disable the phone subscription");
        store.setSubscriptionActive(second.key, Surface.PHONE, false);
        check(
                store.activeSubscriptionCount() == 1
                        && store.feed.episodes.size() == 47
                        && store.find(other.id) == null,
                "Inactive feed removed from the episode list");
        check(
                store.savedEpisodes().stream()
                        .anyMatch(
                                it ->
                                        other.id.equals(it.id)
                                                && it.bytes > 0
                                                && "My second feed".equals(it.showName)),
                "Inactive feed download still visible with its size");
        store.setListened(other.id, true);
        store.removeSubscription(second.key);
        check(
                store.subscriptions().stream().noneMatch(it -> second.key.equals(it.key))
                        && store.find(other.id) == null
                        && store.listened(other.id)
                        && store.savedEpisodes().stream()
                                .anyMatch(
                                        it ->
                                                other.id.equals(it.id)
                                                        && "My second feed".equals(it.showName)),
                "Removing a subscription preserves listening history and downloaded audio");
        store.addSubscription(
                fixture.buildUpon().path("/feed-alt.xml").clearQuery().build().toString());
        await(
                () -> !store.addingSubscription && store.find(other.id) != null,
                20_000,
                "Re-added podcast uses the same episode identity");
        check(
                store.listened(other.id) && store.downloaded(other.id),
                "Re-added podcast restores history and downloads");
        store.removeSubscription(second.key);
        store.removeDownload(other.id);
        await(
                () -> store.savedEpisodes().stream().noneMatch(it -> other.id.equals(it.id)),
                5000,
                "Removed inactive feed download");
        store.setAutoDownload(false);
    }

    private void exercisePodcastSpeeds(
            Context context, Store store, Feed.Episode first, Feed.Episode other) throws Exception {
        AtomicReference<MediaBrowser> ref = new AtomicReference<>();
        CountDownLatch connected = new CountDownLatch(1);
        runOnMainSync(
                () -> {
                    MediaBrowser browser =
                            new MediaBrowser(
                                    context,
                                    new ComponentName(context, Playback.class),
                                    new MediaBrowser.ConnectionCallback() {
                                        @Override
                                        public void onConnected() {
                                            connected.countDown();
                                        }
                                    },
                                    null);
                    ref.set(browser);
                    browser.connect();
                });
        check(connected.await(10, TimeUnit.SECONDS), "Connected to playback for multi-show speed");
        MediaBrowser browser = ref.get();
        MediaController media = new MediaController(context, browser.getSessionToken());
        MediaController.TransportControls controls = media.getTransportControls();
        try {
            controls.prepareFromMediaId(first.id, null);
            await(() -> reportsSpeed(media, first.id, 1f), 5000, "First show initially 1×");
            setSpeed(controls, 1.35f);
            await(() -> reportsSpeed(media, first.id, 1.35f), 5000, "Car set first show to 1.35×");
            store.setEpisodeSpeed(other.id, 1.75f);
            check(
                    store.episodeSpeed(first.id) == 1.35f,
                    "Setting a different show didn’t modify the current show");
            controls.prepareFromMediaId(other.id, null);
            await(
                    () -> reportsSpeed(media, other.id, 1.75f),
                    5000,
                    "Second show uses speed from the phone");
            controls.prepareFromMediaId(first.id, null);
            await(
                    () -> reportsSpeed(media, first.id, 1.35f),
                    5000,
                    "Returning to first show restored its speed");
        } finally {
            runOnMainSync(browser::disconnect);
        }
    }

    /**
     * The same platform session used by Android Auto must respond while Drive work is stalled. Hold
     * the real worker before enabling a fixture owner, so no sign-in or network occurs.
     */
    private void exerciseResponsivePlayback(
            Context context, Store store, MediaController media, Feed.Episode episode)
            throws Exception {
        ListeningSync sync = ListeningSync.get(context);
        check(!sync.enabled(), "Responsiveness test requires a fresh, disconnected fixture");
        java.lang.reflect.Field field = ListeningSync.class.getDeclaredField("worker");
        field.setAccessible(true);
        ExecutorService worker = (ExecutorService) field.get(sync);
        CountDownLatch blocked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        worker.execute(
                () -> {
                    blocked.countDown();
                    try {
                        release.await(45, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                });
        android.content.SharedPreferences prefs =
                context.getSharedPreferences("listening_sync", Context.MODE_PRIVATE);
        try {
            check(blocked.await(3, TimeUnit.SECONDS), "Sync worker held by fixture");
            check(
                    prefs.edit().putString("owner", "fixture-blocked-sync").commit(),
                    "Enable sync without a real account");
            MediaController.TransportControls controls = media.getTransportControls();
            controls.play();
            await(
                    () -> hasState(media, PlaybackState.STATE_PLAYING),
                    750,
                    "Warm transport Play does not wait for the 900 ms sync deadline");
            controls.pause();
            await(
                    () -> hasState(media, PlaybackState.STATE_PAUSED),
                    750,
                    "Pause published while cloud sync is stalled");
            runOnMainSync(() -> {});
            check(
                    playbackForeground(context),
                    "A user pause keeps the already-prepared foreground service warm");
            controls.play();
            await(
                    () ->
                            hasState(media, PlaybackState.STATE_PLAYING)
                                    && Math.abs(
                                                    media.getPlaybackState().getPlaybackSpeed()
                                                            - store.episodeSpeed(episode.id))
                                            < .02f,
                    750,
                    "Warm resume uses the existing speed");
            controls.pause();
            await(
                    () -> hasState(media, PlaybackState.STATE_PAUSED),
                    750,
                    "Repeated manual pause remains immediate");
            runOnMainSync(() -> {});
            // A different audio client must be able to take focus while Ramble
            // is warm-paused. Dropping that competing focus must never auto-play.
            AudioManager audio = context.getSystemService(AudioManager.class);
            AudioFocusRequest otherFocus =
                    new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                            .setAudioAttributes(
                                    new AudioAttributes.Builder()
                                            .setUsage(AudioAttributes.USAGE_MEDIA)
                                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                                            .build())
                            .setOnAudioFocusChangeListener(ignored -> {})
                            .build();
            try {
                check(
                        audio.requestAudioFocus(otherFocus)
                                == AudioManager.AUDIOFOCUS_REQUEST_GRANTED,
                        "Another media client can take audio focus");
                await(
                        () ->
                                !playbackForeground(context)
                                        && hasState(media, PlaybackState.STATE_PAUSED),
                        3000,
                        "Warm pause releases foreground on permanent audio focus loss");
            } finally {
                audio.abandonAudioFocusRequest(otherFocus);
            }
            SystemClock.sleep(300);
            check(
                    hasState(media, PlaybackState.STATE_PAUSED),
                    "Returning audio focus doesn't start user-paused audio");
            // Explicit rapid Play then Pause must cancel any pending start.
            controls.play();
            controls.pause();
            SystemClock.sleep(1100);
            check(
                    hasState(media, PlaybackState.STATE_PAUSED),
                    "No delayed Play after a rapid Pause while sync is held");
            // Receive a remote progress update while paused, then resume at the new point.
            java.lang.reflect.Method syncKey =
                    Store.class.getDeclaredMethod("syncKey", Feed.Episode.class);
            syncKey.setAccessible(true);
            String key = (String) syncKey.invoke(store, episode);
            String localDevice = prefs.getString("device", "");
            String otherDevice = "0123456789abcdef0123456789abcdef";
            check(!localDevice.equals(otherDevice), "Fixture remote device differs");
            long target = Math.min(12_000, store.position(episode.id) + 2_000);
            java.util.Map<String, ProgressSyncState.Entry> remote =
                    java.util.Map.of(
                            key,
                            new ProgressSyncState.Entry(
                                    otherDevice,
                                    System.currentTimeMillis() + 10_000,
                                    target,
                                    24_000,
                                    false));
            long before = store.remoteProgressRevision(episode.id);
            store.mergeSyncProgress(remote, localDevice);
            check(
                    store.remoteProgressRevision(episode.id) > before
                            && store.position(episode.id) == target,
                    "Paused item accepts newer synced progress");
            controls.play();
            await(
                    () ->
                            hasState(media, PlaybackState.STATE_PLAYING)
                                    && position(media) >= target - 300,
                    12_000,
                    "Resume uses newer remote position already received");
            long protectedRevision = store.remoteProgressRevision(episode.id);
            store.mergeSyncProgress(
                    java.util.Map.of(
                            key,
                            new ProgressSyncState.Entry(
                                    otherDevice,
                                    System.currentTimeMillis() + 20_000,
                                    20_000,
                                    24_000,
                                    false)),
                    localDevice);
            check(
                    store.remoteProgressRevision(episode.id) == protectedRevision,
                    "Active playback position is protected from late remote progress");
            controls.pause();
            await(
                    () -> hasState(media, PlaybackState.STATE_PAUSED),
                    750,
                    "Paused after remote-position resume");
            runOnMainSync(() -> {});
            controls.playFromMediaId(PlaybackOrder.carMediaId("all", episode.id), null);
            await(
                    () -> hasState(media, PlaybackState.STATE_PLAYING),
                    750,
                    "Selecting the current episode from the car also resumes immediately");
            controls.pause();
            await(
                    () -> hasState(media, PlaybackState.STATE_PAUSED),
                    750,
                    "Car Pause does not wait for cloud sync");
            runOnMainSync(() -> {});
            // Restore the ordinary phone queue for the following continuation assertions.
            controls.playFromMediaId(episode.id, null);
            await(
                    () -> hasState(media, PlaybackState.STATE_PLAYING),
                    750,
                    "Unscoped episode selection also resumes promptly");
            controls.pause();
            await(
                    () -> hasState(media, PlaybackState.STATE_PAUSED),
                    750,
                    "Paused again after restoring normal queue");
            runOnMainSync(() -> {});
        } finally {
            // Clear the fixture before releasing the real worker so no Google request runs.
            prefs.edit().remove("owner").commit();
            release.countDown();
        }
    }

    @SuppressWarnings("deprecation") // API still returns services belonging to our own app.
    private static boolean playbackForeground(Context context) {
        ActivityManager manager = context.getSystemService(ActivityManager.class);
        return manager.getRunningServices(Integer.MAX_VALUE).stream()
                .anyMatch(
                        service ->
                                Playback.class.getName().equals(service.service.getClassName())
                                        && service.foreground);
    }

    private static void exerciseBufferingPlayback(
            Uri fixture, MediaController media, Feed.Episode episode) throws Exception {
        MediaController.TransportControls controls = media.getTransportControls();
        request(fixture, "hold-audio");
        try {
            controls.playFromMediaId(episode.id, null);
            await(
                    () -> idIs(media, episode.id) && hasState(media, PlaybackState.STATE_BUFFERING),
                    5000,
                    "Stream genuinely buffering");
            controls.pause();
            await(
                    () -> hasState(media, PlaybackState.STATE_PAUSED),
                    1500,
                    "Pause while the stream is still buffering");
            controls.play();
            await(
                    () -> hasState(media, PlaybackState.STATE_BUFFERING),
                    1500,
                    "Play while still buffering keeps truthful buffering state");
            controls.pause();
            await(
                    () -> hasState(media, PlaybackState.STATE_PAUSED),
                    1500,
                    "Second Pause cancels buffered Play");
        } finally {
            request(fixture, "release-audio");
        }
        // Cross the old delayed-Play deadline after the media server resumes.
        SystemClock.sleep(1100);
        check(hasState(media, PlaybackState.STATE_PAUSED), "No late start after buffering");
        controls.play();
        await(
                () -> hasState(media, PlaybackState.STATE_PLAYING),
                12_000,
                "Pause then Play resumes the prepared stream");
    }

    private static boolean reportsSpeed(MediaController media, String id, float speed) {
        PlaybackState state = media.getPlaybackState();
        return idIs(media, id)
                && state != null
                && state.getExtras() != null
                && Math.abs(state.getExtras().getFloat("speed", -1f) - speed) < .001f;
    }

    private boolean continuationOnly() {
        return "true".equals(String.valueOf(args.get("continuationOnly")));
    }

    private void exercisePlaybackContinuation(
            Store store, MediaController media, MediaBrowser browser) throws Exception {
        Feed.Episode first = store.feed.episodes.get(2);
        Feed.Episode hidden = store.feed.episodes.get(1);
        Feed.Episode next = store.feed.episodes.get(0);
        MediaController.TransportControls controls = media.getTransportControls();

        store.publishPhonePlaybackOrder(List.of(first.id, next.id));
        try {
            controls.prepareFromMediaId(first.id, null);
            await(
                    () -> hasState(media, PlaybackState.STATE_PAUSED) && idIs(media, first.id),
                    12000,
                    "Prepared first episode");
            check(
                    store.downloadState(first.id) == Store.NONE,
                    "Preparing doesn’t download the episode");
            controls.playFromMediaId(first.id, null);
            await(
                    () -> hasState(media, PlaybackState.STATE_PLAYING) && idIs(media, first.id),
                    12000,
                    "First starts from the phone");
            await(
                    () -> store.downloaded(first.id),
                    35000,
                    "Streaming automatically starts a download");
            controls.seekTo(23_300L);
            await(
                    () ->
                            store.listened(first.id)
                                    && idIs(media, next.id)
                                    && hasState(media, PlaybackState.STATE_PLAYING),
                    15000,
                    "Next is the next visible item, not the next feed row");
            check(
                    !store.listened(hidden.id) && store.downloadState(hidden.id) == Store.NONE,
                    "Hidden episode untouched");
            controls.seekTo(23_300L);
            await(
                    () ->
                            idIs(media, next.id)
                                    && store.listened(next.id)
                                    && hasState(media, PlaybackState.STATE_PAUSED),
                    12000,
                    "End of visible list doesn’t wrap");

            store.setListened(first.id, false);
            store.setListened(hidden.id, false);
            // Keep the car fixture to two unplayed episodes so the expected first row is known.
            for (Feed.Episode episode : store.feed.episodes) {
                if (!episode.id.equals(first.id) && !episode.id.equals(hidden.id))
                    store.setListened(episode.id, true);
            }
            List<MediaBrowser.MediaItem> tabs = children(browser, browser.getRoot());
            List<MediaBrowser.MediaItem> shows = children(browser, tabs.get(0).getMediaId());
            List<MediaBrowser.MediaItem> carList = children(browser, shows.get(0).getMediaId());
            check(
                    carList.size() == 2
                            && carList.stream().allMatch(MediaBrowser.MediaItem::isPlayable),
                    "Podcast contains only the two unplayed episodes");
            MediaBrowser.MediaItem carStart = carList.get(0);
            check(
                    first.id.equals(PlaybackOrder.episodeId(carStart.getMediaId())),
                    "Podcast starts with its oldest unplayed episode and preserves queue ID");
            controls.playFromMediaId(carStart.getMediaId(), null);
            await(
                    () -> hasState(media, PlaybackState.STATE_PLAYING) && idIs(media, first.id),
                    12000,
                    "Episode starts from the car list");
            controls.seekTo(23_300L);
            await(
                    () ->
                            store.listened(first.id)
                                    && idIs(media, hidden.id)
                                    && hasState(media, PlaybackState.STATE_PLAYING),
                    15000,
                    "Car follows the selected podcast toward the newer episode");
            await(
                    () -> store.downloaded(hidden.id),
                    35_000,
                    "Streaming from Android Auto also downloads the episode");
        } finally {
            controls.stop();
        }
    }

    private boolean carOnly() {
        return "true".equals(String.valueOf(args.get("carOnly")));
    }

    private MediaBrowserCompat connectCompat(Context context) throws Exception {
        CountDownLatch connected = new CountDownLatch(1);
        AtomicReference<MediaBrowserCompat> handle = new AtomicReference<>();
        runOnMainSync(
                () -> {
                    Bundle hints = new Bundle();
                    hints.putInt(
                            MediaConstants.BROWSER_ROOT_HINTS_KEY_CUSTOM_BROWSER_ACTION_LIMIT, 2);
                    MediaBrowserCompat compat =
                            new MediaBrowserCompat(
                                    context,
                                    new ComponentName(context, Playback.class),
                                    new MediaBrowserCompat.ConnectionCallback() {
                                        @Override
                                        public void onConnected() {
                                            connected.countDown();
                                        }

                                        @Override
                                        public void onConnectionFailed() {
                                            connected.countDown();
                                        }
                                    },
                                    hints);
                    handle.set(compat);
                    compat.connect();
                });
        check(
                connected.await(10, TimeUnit.SECONDS) && handle.get().isConnected(),
                "Compat car-browser connected");
        return handle.get();
    }

    private MediaBrowserCompat.MediaItem compatItem(MediaBrowserCompat browser, String id)
            throws Exception {
        CountDownLatch loaded = new CountDownLatch(1);
        AtomicReference<MediaBrowserCompat.MediaItem> item = new AtomicReference<>();
        runOnMainSync(
                () ->
                        browser.getItem(
                                id,
                                new MediaBrowserCompat.ItemCallback() {
                                    @Override
                                    public void onItemLoaded(MediaBrowserCompat.MediaItem result) {
                                        item.set(result);
                                        loaded.countDown();
                                    }

                                    @Override
                                    public void onError(String itemId) {
                                        loaded.countDown();
                                    }
                                }));
        check(
                loaded.await(5, TimeUnit.SECONDS) && item.get() != null,
                "Compat browser loaded the episode");
        return item.get();
    }

    private void carAction(MediaBrowserCompat browser, String action, String id) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Bundle> reply = new AtomicReference<>();
        Bundle request = new Bundle();
        request.putString(MediaConstants.EXTRAS_KEY_CUSTOM_BROWSER_ACTION_MEDIA_ITEM_ID, id);
        runOnMainSync(
                () ->
                        browser.sendCustomAction(
                                action,
                                request,
                                new MediaBrowserCompat.CustomActionCallback() {
                                    @Override
                                    public void onResult(
                                            String name, Bundle extras, Bundle result) {
                                        reply.set(result);
                                        done.countDown();
                                    }

                                    @Override
                                    public void onError(String name, Bundle extras, Bundle result) {
                                        done.countDown();
                                    }
                                }));
        check(
                done.await(10, TimeUnit.SECONDS)
                        && reply.get() != null
                        && id.equals(
                                reply.get()
                                        .getString(
                                                MediaConstants
                                                        .EXTRAS_KEY_CUSTOM_BROWSER_ACTION_RESULT_REFRESH_ITEM)),
                "Car action succeeded: " + action);
    }

    private static void refresh(Store store) throws InterruptedException {
        CountDownLatch refreshed = new CountDownLatch(1);
        store.refresh(refreshed::countDown);
        check(
                refreshed.await(20, TimeUnit.SECONDS) && store.error.isEmpty(),
                "Synthetic feed refresh completed");
    }

    private static PlaybackState.CustomAction carSpeedAction(MediaController media) {
        PlaybackState state = media.getPlaybackState();
        if (state == null) return null;
        return state.getCustomActions().stream()
                .filter(action -> action.getAction().equals("app.singleshow.podcast.CYCLE_SPEED"))
                .findFirst()
                .orElse(null);
    }

    private static void setSpeed(MediaController.TransportControls controls, float speed) {
        Bundle extras = new Bundle();
        extras.putFloat("speed", speed);
        controls.sendCustomAction(Playback.SPEED_ACTION, extras);
    }

    private static String metadataText(MediaController media, String key) {
        MediaMetadata data = media.getMetadata();
        return data == null ? null : data.getString(key);
    }

    private static boolean idIs(MediaController media, String id) {
        return media.getMetadata() != null
                && id.equals(media.getMetadata().getString(MediaMetadata.METADATA_KEY_MEDIA_ID));
    }

    private static long position(MediaController media) {
        PlaybackState state = media.getPlaybackState();
        return state == null
                ? -1
                : state.getPosition()
                        + (state.getState() == PlaybackState.STATE_PLAYING
                                ? (long)
                                        ((SystemClock.elapsedRealtime()
                                                        - state.getLastPositionUpdateTime())
                                                * state.getPlaybackSpeed())
                                : 0L);
    }

    private static boolean hasState(MediaController media, int expected) {
        PlaybackState state = media.getPlaybackState();
        return state != null && state.getState() == expected;
    }

    private List<MediaBrowser.MediaItem> children(MediaBrowser browser, String id)
            throws Exception {
        CountDownLatch loaded = new CountDownLatch(1);
        AtomicReference<List<MediaBrowser.MediaItem>> result = new AtomicReference<>();
        MediaBrowser.SubscriptionCallback callback =
                new MediaBrowser.SubscriptionCallback() {
                    @Override
                    public void onChildrenLoaded(
                            String parentId, List<MediaBrowser.MediaItem> items) {
                        result.set(new ArrayList<>(items));
                        loaded.countDown();
                    }

                    @Override
                    public void onError(String parentId) {
                        loaded.countDown();
                    }
                };
        runOnMainSync(() -> browser.subscribe(id, callback));
        boolean notified = loaded.await(5, TimeUnit.SECONDS);
        runOnMainSync(() -> browser.unsubscribe(id, callback));
        check(notified && result.get() != null, "Received browser node: " + id);
        return result.get();
    }

    private static boolean hasSessionArtwork(MediaController media, String episodeId, boolean red) {
        MediaMetadata metadata = media.getMetadata();
        if (metadata == null
                || !episodeId.equals(metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)))
            return false;
        Bitmap bitmap = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (bitmap == null
                || Math.max(bitmap.getWidth(), bitmap.getHeight())
                        > ArtworkBitmaps.SESSION_MAX_EDGE) return false;
        int pixel = bitmap.getPixel(bitmap.getWidth() / 2, bitmap.getHeight() / 2);
        return red
                ? Color.red(pixel) > 200 && Color.blue(pixel) < 70
                : Color.blue(pixel) > 200 && Color.red(pixel) < 70;
    }

    private static int pixel(Context context, Uri icon) throws Exception {
        try (InputStream input = context.getContentResolver().openInputStream(icon)) {
            Bitmap bitmap = BitmapFactory.decodeStream(input);
            check(bitmap != null, "Artwork opened via content provider");
            try {
                return bitmap.getPixel(bitmap.getWidth() / 2, bitmap.getHeight() / 2);
            } finally {
                bitmap.recycle();
            }
        }
    }

    private static void request(Uri fixture, String path) throws Exception {
        URL url = new URL(fixture.buildUpon().path("/" + path).clearQuery().build().toString());
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(5000);
        try {
            check(conn.getResponseCode() == 200, "Fixture server ready");
        } finally {
            conn.disconnect();
        }
    }

    private static void await(BooleanSupplier condition, long timeoutMs, String message) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        do {
            if (condition.getAsBoolean()) return;
            SystemClock.sleep(80L);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError(message);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
