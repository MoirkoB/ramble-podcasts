package app.singleshow.podcast;

/** Keeps ordinary covers at source resolution and bounds the memory cost of oversized artwork. */
final class ArtworkPreviewSize {
    private ArtworkPreviewSize() {}

    static int sample(int width, int height) {
        if (width <= 0 || height <= 0 || (long) width * height > 96_000_000L) return 0;
        int divisor = 1;
        for (; ; divisor *= 2) {
            long w = ((long) width + divisor - 1) / divisor;
            long h = ((long) height + divisor - 1) / divisor;
            if (Math.max(w, h) <= 4096 && w * h <= 12_000_000L) return divisor;
        }
    }
}
