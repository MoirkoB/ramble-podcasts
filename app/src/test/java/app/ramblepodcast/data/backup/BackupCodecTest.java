package app.ramblepodcast.data.backup;

import static org.junit.Assert.*;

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
                                        true,
                                        true),
                                new BackupCodec.FeedRecord(
                                        "https://example.net/other", "Second", "", false, false)),
                        BackupCodec.filter(library, "library"),
                        Collections.singletonMap("speed", 1.15f));
        byte[] encoded = BackupCodec.write(original);
        String json = new String(encoded, StandardCharsets.UTF_8);
        assertFalse(json.contains("content://"));
        assertFalse(json.contains("download:rss"));
        BackupCodec.Document decoded = BackupCodec.read(new ByteArrayInputStream(encoded));
        assertEquals(2, decoded.feeds.size());
        assertTrue(decoded.feeds.get(0).legacy);
        assertFalse(decoded.feeds.get(1).active);
        assertEquals("Show Α", decoded.feeds.get(0).title);
        assertEquals("My show", decoded.feeds.get(0).alias);
        assertEquals(original.feeds.get(0).url, decoded.feeds.get(0).url);
        assertEquals(original.library, decoded.library);
        assertEquals(0, new org.json.JSONObject(json).getJSONObject("episodeList").length());
        assertEquals(1.15f, (Float) decoded.player.get("speed"), 0f);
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
}
