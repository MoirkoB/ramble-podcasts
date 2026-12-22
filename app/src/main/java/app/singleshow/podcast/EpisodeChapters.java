package app.singleshow.podcast;

import static app.singleshow.podcast.PodcastHttp.fetch;
import static app.singleshow.podcast.PodcastHttp.isSafe;
import static app.singleshow.podcast.StableIds.hash;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.AtomicFile;

import app.singleshow.podcast.PodcastHttp.Response;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

/** Imported chapters are private files. Feed and audio chapters remain available as fallbacks. */
final class EpisodeChapters {
    private final Context app;
    private final Predicate<String> episodeExists;
    private final Function<String, Uri> downloadedAudio;
    private final File chapterImports;
    private final Object chapterImportLock = new Object();
    private volatile int chapterImportGeneration;

    EpisodeChapters(
            Context app, Predicate<String> episodeExists, Function<String, Uri> downloadedAudio) {
        this.app = app;
        this.episodeExists = episodeExists;
        this.downloadedAudio = downloadedAudio;
        chapterImports = new File(app.getFilesDir(), "chapter-imports");
    }

    int chapterImportGeneration() {
        return chapterImportGeneration;
    }

    private AtomicFile chapterFile(String id) {
        return new AtomicFile(new File(chapterImports, hash(id) + ".json"));
    }

    List<Feed.Chapter> importedChapters(String id) throws IOException {
        synchronized (chapterImportLock) {
            AtomicFile file = chapterFile(id);
            if (!file.getBaseFile().exists()
                    && !new File(file.getBaseFile().getPath() + ".bak").exists()) return null;
            try (InputStream input = file.openRead()) {
                return Feed.parseChapterImport(input).chapters;
            }
        }
    }

    void importCommentChapters(String episodeId, String json) throws IOException {
        importChapters(episodeId, new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    void importChapters(String id, InputStream input) throws IOException {
        Feed.ImportedChapters parsed = Feed.parseChapterImport(input);
        synchronized (chapterImportLock) {
            if (!episodeExists.test(id))
                throw new IOException("This episode is no longer available.");
            if (!chapterImports.isDirectory() && !chapterImports.mkdirs())
                throw new IOException("Couldn’t save the imported chapters.");
            AtomicFile file = chapterFile(id);
            FileOutputStream out = null;
            try {
                out = file.startWrite();
                out.write(parsed.bytes);
                file.finishWrite(out);
            } catch (IOException e) {
                file.failWrite(out);
                throw new IOException("Couldn’t save the imported chapters.", e);
            }
            // AtomicFile's commit methods can log errors without throwing.
            if (!Arrays.equals(file.readFully(), parsed.bytes))
                throw new IOException("Couldn’t save the imported chapters.");
            announceChapterImportChange();
        }
    }

    void removeChapterImport(String id) throws IOException {
        synchronized (chapterImportLock) {
            AtomicFile file = chapterFile(id);
            file.delete();
            if (file.getBaseFile().exists()
                    || new File(file.getBaseFile().getPath() + ".bak").exists())
                throw new IOException("Couldn’t remove the imported chapters.");
            announceChapterImportChange();
        }
    }

    private void announceChapterImportChange() {
        chapterImportGeneration++;
        app.sendBroadcast(
                new Intent(Store.STATE_ACTION)
                        .setPackage(app.getPackageName())
                        .putExtra(Store.CHAPTER_IMPORT_CHANGED, true));
    }

    List<Feed.Chapter> chapters(Feed.Episode ep) throws Exception {
        if (ep.chapters.isEmpty())
            return ep.embeddedChapters.isEmpty() ? embeddedAudioChapters(ep) : ep.embeddedChapters;
        try {
            Response r =
                    fetch(
                            ep.chapters,
                            2 * 1024 * 1024,
                            "application/json, application/xml, text/xml");
            List<Feed.Chapter> external =
                    Feed.parseChapters(new ByteArrayInputStream(r.bytes), r.type, r.url);
            return external.isEmpty() ? ep.embeddedChapters : external;
        } catch (Exception e) {
            if (!ep.embeddedChapters.isEmpty()) return ep.embeddedChapters;
            throw e;
        }
    }

    private List<Feed.Chapter> embeddedAudioChapters(Feed.Episode ep) {
        try {
            Uri downloaded = downloadedAudio.apply(ep.id);
            if (downloaded != null) {
                try (InputStream raw = app.getContentResolver().openInputStream(downloaded)) {
                    if (raw != null) return Id3Chapters.parse(new BufferedInputStream(raw));
                }
            }
            URL url = new URL(ep.audio);
            for (int i = 0; i < 5; i++) {
                if (!isSafe(url.toString())) return Collections.emptyList();
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(7_000);
                conn.setReadTimeout(7_000);
                conn.setRequestProperty("User-Agent", PodcastHttp.USER_AGENT);
                conn.setRequestProperty("Range", "bytes=0-2097161");
                try {
                    int code = conn.getResponseCode();
                    if (PodcastHttp.isRedirect(code) && conn.getHeaderField("Location") != null) {
                        url = new URL(url, conn.getHeaderField("Location"));
                        continue;
                    }
                    if (code != 200 && code != 206) return Collections.emptyList();
                    try (InputStream input = new BufferedInputStream(conn.getInputStream())) {
                        return Id3Chapters.parse(input);
                    }
                } finally {
                    conn.disconnect();
                }
            }
        } catch (Exception ignored) {
        }
        return Collections.emptyList();
    }
}
