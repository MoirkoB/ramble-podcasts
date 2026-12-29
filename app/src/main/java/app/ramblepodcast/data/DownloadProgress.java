package app.ramblepodcast.data;

/** Byte-based progress. An unknown total must never be shown as an estimated percentage. */
final class DownloadProgress {
    private DownloadProgress() {}

    static Float fraction(long downloaded, long total) {
        if (downloaded < 0 || total <= 0) return null;
        return (float) Math.min(1.0, (double) downloaded / total);
    }
}
