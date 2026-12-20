package app.singleshow.podcast;

/** Chooses a power-of-two decode sample without undersizing the requested image. */
final class ArtworkSampling {
    private ArtworkSampling() {}

    static int forEdge(int width, int height, int requestedEdge) {
        if (width <= 0 || height <= 0 || requestedEdge <= 0) return 0;
        int edge = Math.max(width, height);
        int sample = 1;
        while (edge / sample / 2 >= requestedEdge) sample *= 2;
        return sample;
    }
}
