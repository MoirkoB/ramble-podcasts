package app.ramblepodcast.artwork;

/** Finds the dominant chromatic color, ignoring transparency, near-white and near-black pixels. */
final class ArtworkHue {
    private ArtworkHue() {}

    static Float choose(int[] pixels) {
        // Preserve the established vivid-colour preference. When a dark or muted
        // cover contains no qualifying vivid subject, allow real chroma to vote
        // rather than falling back to the app accent.
        Float vivid = choose(pixels, .20, .14, .24);
        return vivid != null ? vivid : choose(pixels, .11, .025, .13);
    }

    private static Float choose(
            int[] pixels, double minValue, double minChroma, double minSaturation) {
        double[] votes = new double[36], hues = new double[36];
        double weight = 0;
        for (int p : pixels) {
            int alpha = (p >>> 24) & 255;
            if (alpha < 96) continue;
            double r = ((p >>> 16) & 255) / 255d,
                    g = ((p >>> 8) & 255) / 255d,
                    b = (p & 255) / 255d;
            double max = Math.max(r, Math.max(g, b)),
                    min = Math.min(r, Math.min(g, b)),
                    delta = max - min;
            if (max < minValue || delta < minChroma || delta / max < minSaturation) continue;
            double h =
                    (max == r
                                    ? (g - b) / delta
                                    : max == g ? 2 + (b - r) / delta : 4 + (r - g) / delta)
                            * 60;
            if (h < 0) h += 360;
            int bin = ((int) Math.round(h / 10)) % 36;
            if (bin == 0 && h > 180) h -= 360;
            double w = (.3 + delta) * (alpha / 255d);
            votes[bin] += w;
            hues[bin] += h * w;
            weight += w;
        }
        if (weight < Math.max(1, pixels.length * .009)) return null;
        int best = 0;
        for (int i = 1; i < 36; i++) if (votes[i] > votes[best]) best = i;
        float hue = (float) (hues[best] / votes[best]);
        return hue < 0 ? hue + 360 : hue;
    }
}
