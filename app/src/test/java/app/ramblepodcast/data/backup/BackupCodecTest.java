package app.ramblepodcast.data.backup;

import static org.junit.Assert.*;

import app.ramblepodcast.data.StableIds;
import app.ramblepodcast.data.SubscriptionVisibility;
import app.ramblepodcast.data.SubscriptionVisibility.Surface;
import app.ramblepodcast.playback.PodcastSpeed;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

public final class BackupCodecTest {
    @Test
    public void roundTripsSubscriptionsProgressAndUserSettingsOnly() throws Exception {
        Map<String, Object> library = new HashMap<>();
        library.put("scan", false);
        library.put("swapUnfoldedPlayer", true);
        library.put("openPlayerOnLaunch", true);
        library.put("audiobookChapterProgress", true);
        library.put("autoPlayNext", true);
        library.put("downloadOnPlay", true);
        library.put("last", "rss:example");
        library.put("pos:rss:example", 1802L);
        library.put("played:rss:example", true);
        library.put("seen", new HashSet<>(Arrays.asList("rss:example", "another")));
        library.put("download:rss:example", 42L);
        library.put("document:rss:example", "content://local/file");
        library.put("downloadTarget:rss:example", "content://local/folder");
        BackupCodec.Document original =
                new BackupCodec.Document(
                        Arrays.asList(
                                new BackupCodec.FeedRecord(
                                        "https://example.net/private?token=synthetic",
                                        "Show Α",
                                        "My show",
                                        new SubscriptionVisibility(false, true),
                                        true),
                                new BackupCodec.FeedRecord(
                                        "https://example.net/other",
                                        "Second",
                                        "",
                                        new SubscriptionVisibility(true, false),
                                        false)),
                        BackupCodec.filter(library, "library"),
                        Collections.singletonMap("speed", 1.15f));
        byte[] encoded = BackupCodec.write(original);
        String json = new String(encoded, StandardCharsets.UTF_8);
        assertFalse(json.contains("content://"));
        assertFalse(json.contains("download:rss"));
        assertFalse(json.contains("audiobookChapterProgress"));
        assertFalse(json.contains("openPlayerOnLaunch"));
        BackupCodec.Document decoded = BackupCodec.read(new ByteArrayInputStream(encoded));
        assertEquals(2, decoded.feeds.size());
        assertTrue(decoded.feeds.get(0).legacy);
        assertFalse(decoded.feeds.get(0).visibility.phone);
        assertTrue(decoded.feeds.get(0).visibility.car);
        assertTrue(decoded.feeds.get(1).visibility.phone);
        assertFalse(decoded.feeds.get(1).visibility.car);
        assertFalse(decoded.library.containsKey("scan"));
        assertFalse(decoded.library.containsKey("autoPlayNext"));
        assertFalse(decoded.library.containsKey("downloadOnPlay"));
        assertEquals("Show Α", decoded.feeds.get(0).title);
        assertEquals("My show", decoded.feeds.get(0).alias);
        assertEquals(original.feeds.get(0).url, decoded.feeds.get(0).url);
        assertFalse(decoded.library.containsKey("audiobookChapterProgress"));
        assertEquals(original.library, decoded.library);
        assertEquals(0, new org.json.JSONObject(json).getJSONObject("episodeList").length());
        assertEquals(1.15f, (Float) decoded.player.get("speed"), 0f);
    }

    @Test
    public void removedPlayerPreferencesAreIgnoredOnRestore() throws Exception {
        Map<String, Object> oldSettings = new HashMap<>();
        oldSettings.put("audiobookChapterProgress", false);
        oldSettings.put("openPlayerOnLaunch", true);
        byte[] backup =
                BackupCodec.write(
                        new BackupCodec.Document(
                                Collections.emptyList(), oldSettings, Collections.emptyMap()));
        BackupCodec.Document decoded = BackupCodec.read(new ByteArrayInputStream(backup));
        assertFalse(decoded.library.containsKey("audiobookChapterProgress"));
        assertFalse(decoded.library.containsKey("openPlayerOnLaunch"));
        assertTrue(decoded.library.isEmpty());
    }

    @Test
    public void detachedLegacyIdentitySurvivesWithoutExportingItsFeed() throws Exception {
        String removedUrl = "https://example.net/private?token=synthetic";
        String key = StableIds.hash(removedUrl);
        Map<String, Object> library = new HashMap<>();
        library.put("played:legacy-episode", true);
        library.put("pos:legacy-episode", 2500L);
        BackupCodec.Document original =
                new BackupCodec.Document(
                        Collections.emptyList(), library, Collections.emptyMap(), key);
        byte[] backup = BackupCodec.write(original);
        assertFalse(new String(backup, StandardCharsets.UTF_8).contains(removedUrl));
        BackupCodec.Document decoded = BackupCodec.read(new ByteArrayInputStream(backup));
        assertEquals(key, decoded.detachedLegacyKey);
        assertTrue(decoded.feeds.isEmpty());
        assertEquals(library, decoded.library);
    }

    @Test
    public void rejectsInvalidOrConflictingDetachedLegacyIdentity() throws Exception {
        String url = "https://example.net/feed";
        String key = StableIds.hash(url);
        BackupCodec.Document empty =
                new BackupCodec.Document(
                        Collections.emptyList(), Collections.emptyMap(), Collections.emptyMap());
        org.json.JSONObject root =
                new org.json.JSONObject(
                        new String(BackupCodec.write(empty), StandardCharsets.UTF_8));
        for (Object invalid : Arrays.asList(url, "", key.toUpperCase(java.util.Locale.ROOT), 42)) {
            root.put("detachedLegacyKey", invalid);
            assertThrows(
                    IOException.class,
                    () ->
                            BackupCodec.read(
                                    new ByteArrayInputStream(
                                            root.toString().getBytes(StandardCharsets.UTF_8))));
        }
        for (BackupCodec.FeedRecord conflict :
                Arrays.asList(
                        new BackupCodec.FeedRecord(
                                url, "", "", new SubscriptionVisibility(false, false), false),
                        new BackupCodec.FeedRecord(
                                "https://example.net/another",
                                "",
                                "",
                                new SubscriptionVisibility(true, true),
                                true))) {
            BackupCodec.Document withFeed =
                    new BackupCodec.Document(
                            Collections.singletonList(conflict),
                            Collections.emptyMap(),
                            Collections.emptyMap());
            org.json.JSONObject backup =
                    new org.json.JSONObject(
                            new String(BackupCodec.write(withFeed), StandardCharsets.UTF_8));
            backup.put("detachedLegacyKey", key);
            assertThrows(
                    IOException.class,
                    () ->
                            BackupCodec.read(
                                    new ByteArrayInputStream(
                                            backup.toString().getBytes(StandardCharsets.UTF_8))));
        }
    }

    @Test
    public void olderBackupIgnoresListPreferencesButKeepsProgress() throws Exception {
        org.json.JSONObject old =
                new org.json.JSONObject()
                        .put("format", BackupCodec.FORMAT)
                        .put("version", BackupCodec.VERSION)
                        .put("feeds", new org.json.JSONArray())
                        .put(
                                "library",
                                new org.json.JSONObject()
                                        .put("played:rss:example", true)
                                        .put("pos:rss:example", 1500))
                        .put(
                                "episodeList",
                                new org.json.JSONObject()
                                        .put("show_all", true)
                                        .put("status_filter", 0)
                                        .put("downloaded_only", true))
                        .put("player", new org.json.JSONObject());
        BackupCodec.Document decoded =
                BackupCodec.read(
                        new ByteArrayInputStream(old.toString().getBytes(StandardCharsets.UTF_8)));
        assertEquals("", decoded.detachedLegacyKey);
        assertEquals(true, decoded.library.get("played:rss:example"));
        assertEquals(1500L, decoded.library.get("pos:rss:example"));
        org.json.JSONObject rewritten =
                new org.json.JSONObject(
                        new String(BackupCodec.write(decoded), StandardCharsets.UTF_8));
        assertEquals(0, rewritten.getJSONObject("episodeList").length());
    }

    @Test
    public void roundTripsPerPodcastSpeedsWithoutLeakingBetweenShows() throws Exception {
        String a = "a".repeat(64), b = "b".repeat(64), c = "c".repeat(64);
        Map<String, Object> speeds = new HashMap<>();
        speeds.put(PodcastSpeed.key(a), 1.1f);
        speeds.put(PodcastSpeed.key(b), 2f);
        speeds.put(PodcastSpeed.key(c), Float.NaN);
        speeds.put(PodcastSpeed.key("not-a-subscription"), 1.2f);
        BackupCodec.Document original =
                new BackupCodec.Document(
                        Collections.emptyList(),
                        Collections.emptyMap(),
                        BackupCodec.filter(speeds, "player"));
        BackupCodec.Document decoded =
                BackupCodec.read(new ByteArrayInputStream(BackupCodec.write(original)));
        assertEquals(2, decoded.player.size());
        assertEquals(1.1f, PodcastSpeed.restored(decoded.player, a), 0f);
        assertEquals(2f, PodcastSpeed.restored(decoded.player, b), 0f);
        assertEquals(1f, PodcastSpeed.restored(decoded.player, c), 0f);
    }

    @Test
    public void olderBackupsKeepLegacySpeedForTheirSubscriptions() {
        String a = "a".repeat(64), b = "b".repeat(64);
        Map<String, Object> old = new HashMap<>();
        old.put(PodcastSpeed.LEGACY_KEY, 1.3);
        old.put(PodcastSpeed.key(a), 1.5f);
        assertEquals(1.5f, PodcastSpeed.restored(old, a), 0f);
        assertEquals(1.3f, PodcastSpeed.restored(old, b), 0f);
    }

    @Test
    public void rejectsWrongFormatAndUnsafePreferenceValues() throws Exception {
        assertThrows(
                IOException.class,
                () ->
                        BackupCodec.read(
                                new ByteArrayInputStream(
                                        "{\"format\":\"not-ramble\",\"version\":1}"
                                                .getBytes(StandardCharsets.UTF_8))));
        assertTrue(BackupCodec.filter(Collections.singletonMap("speed", 99), "player").isEmpty());
        assertTrue(
                BackupCodec.filter(Collections.singletonMap("show_all", true), "list").isEmpty());
        assertTrue(
                BackupCodec.filter(Collections.singletonMap("pos:valid", -1), "library").isEmpty());
    }

    @Test
    public void oldActiveFlagMigratesToBothSurfacesAndTogglesStayIndependent() throws Exception {
        for (boolean old : new boolean[] {false, true}) {
            SubscriptionVisibility migrated =
                    SubscriptionVisibility.read(new org.json.JSONObject().put("active", old), true);
            assertEquals(old, migrated.phone);
            assertEquals(old, migrated.car);
            SubscriptionVisibility changed = migrated.with(Surface.PHONE, !old);
            assertEquals(!old, changed.phone);
            assertEquals(old, changed.car);
            assertTrue(changed.any());
            SubscriptionVisibility saved =
                    SubscriptionVisibility.read(changed.write(new org.json.JSONObject()), false);
            assertEquals(changed.phone, saved.phone);
            assertEquals(changed.car, saved.car);
        }
    }
}
