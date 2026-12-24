package app.ramblepodcast.artwork;

/** Chooses a power-of-two decode sample without undersizing the requested image. */
final class ArtworkSizing {
    private ArtworkSizing() {}

    static int forEdge(int width, int height, int requestedEdge) {
        if (width <= 0 || height <= 0 || requestedEdge <= 0) return 0;
        int edge = Math.max(width, height);
        int sample = 1;
        while (edge / sample / 2 >= requestedEdge) sample *= 2;
        return sample;
    }

    /** Returns the smallest power-of-two sample fitting the requested maximum edge. */
    static int atMostEdge(int width, int height, int requestedEdge) {
        if (width <= 0 || height <= 0 || requestedEdge <= 0) return 0;
        int edge = Math.max(width, height);
        int sample = 1;
        while (edge / sample > requestedEdge) sample *= 2;
        return sample;
    }

    static boolean safeSource(int width, int height) {
        return width > 0 && height > 0 && (long) width * height <= 96_000_000L;
    }

    static int thumbnailSample(int width, int height) {
        return safeSource(width, height) ? atMostEdge(width, height, 720) : 0;
    }

    /** Preserve ordinary covers at full resolution while bounding preview memory. */
    static int previewSample(int width, int height) {
        if (!safeSource(width, height)) return 0;
        for (int divisor = 1; ; divisor *= 2) {
            long w = ((long) width + divisor - 1) / divisor;
            long h = ((long) height + divisor - 1) / divisor;
            if (Math.max(w, h) <= 4096 && w * h <= 12_000_000L) return divisor;
        }
    }
}
