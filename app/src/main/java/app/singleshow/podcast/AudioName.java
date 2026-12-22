package app.singleshow.podcast;

import java.net.URI;
import java.util.Locale;
import java.util.UUID;

final class AudioName {
    final String mime;
    final String title;

    private AudioName(String mime, String title) {
        this.mime = mime;
        this.title = title;
    }

    static AudioName forEpisode(Feed.Episode episode, String supplied, String id) {
        String path = "";
        try {
            if (episode != null && URI.create(episode.audio).getPath() != null)
                path = URI.create(episode.audio).getPath().toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException ignored) {
        }
        String mime = supplied;
        String ext = ".audio";
        if (mime.equals("audio/mpeg") || path.endsWith(".mp3")) {
            mime = "audio/mpeg";
            ext = ".mp3";
        } else if (mime.equals("audio/mp4")
                || mime.equals("audio/x-m4a")
                || path.endsWith(".m4a")
                || path.endsWith(".mp4")) {
            mime = "audio/mp4";
            ext = ".m4a";
        } else if (mime.equals("audio/ogg")
                || mime.equals("application/ogg")
                || path.endsWith(".ogg")
                || path.endsWith(".opus")) {
            mime = "audio/ogg";
            ext = path.endsWith(".opus") ? ".opus" : ".ogg";
        } else if (mime.equals("audio/flac") || path.endsWith(".flac")) {
            mime = "audio/flac";
            ext = ".flac";
        } else if (mime.equals("audio/wav")
                || mime.equals("audio/x-wav")
                || path.endsWith(".wav")) {
            mime = "audio/wav";
            ext = ".wav";
        } else if (mime.equals("audio/aac") || path.endsWith(".aac")) {
            mime = "audio/aac";
            ext = ".aac";
        } else if (!mime.matches("audio/[a-z0-9.+-]+")) mime = "application/octet-stream";
        String title =
                episode == null
                        ? ""
                        : episode.title
                                .replaceAll("[\\\\/:*?\"<>|\\p{C}]", " ")
                                .replaceAll("\\s+", " ")
                                .trim()
                                .replaceAll("^[. ]+|[. ]+$", "");
        if (title.isEmpty()) title = "Episode";
        // Keep the entire name below common byte limits even for four-byte Unicode.
        if (title.codePointCount(0, title.length()) > 44)
            title = title.substring(0, title.offsetByCodePoints(0, 44)).trim();
        if (id.length() >= 8) title += " - " + id.substring(0, 8);
        return new AudioName(
                mime, title + "-" + UUID.randomUUID().toString().substring(0, 8) + ext);
    }
}
