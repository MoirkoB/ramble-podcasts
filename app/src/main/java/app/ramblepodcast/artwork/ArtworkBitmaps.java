package app.ramblepodcast.artwork;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;

public final class ArtworkBitmaps {
    private static final int PALETTE_EDGE = 32;

    private ArtworkBitmaps() {}

    public static final int SESSION_MAX_EDGE = 160;

    private interface Decoder {
        Bitmap decode(BitmapFactory.Options options);
    }

    private static Bitmap decode(Decoder decoder, java.util.function.IntBinaryOperator sampling) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        decoder.decode(options);
        int sample = sampling.applyAsInt(options.outWidth, options.outHeight);
        if (sample == 0) return null;
        options.inJustDecodeBounds = false;
        options.inSampleSize = sample;
        return decoder.decode(options);
    }

    public static Bitmap decode(File file, int requestedEdge) {
        if (file == null) return null;
        return decode(
                options -> BitmapFactory.decodeFile(file.getPath(), options),
                (width, height) -> ArtworkSizing.forEdge(width, height, requestedEdge));
    }

    static Bitmap decodePreview(byte[] bytes) {
        return decode(
                options -> BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options),
                ArtworkSizing::previewSample);
    }

    static Bitmap decodeThumbnail(byte[] bytes) {
        return decode(
                options -> BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options),
                ArtworkSizing::thumbnailSample);
    }

    /** Keep session artwork small enough for media controllers, including watches. */
    public static Bitmap decodeForSession(File file) {
        if (file == null) return null;
        Bitmap source =
                decode(
                        options -> BitmapFactory.decodeFile(file.getPath(), options),
                        (width, height) ->
                                ArtworkSizing.atMostEdge(width, height, SESSION_MAX_EDGE * 2));
        if (source == null) return null;
        int edge = Math.max(source.getWidth(), source.getHeight());
        if (edge <= SESSION_MAX_EDGE) return source;
        int width = Math.max(1, Math.round(source.getWidth() * (float) SESSION_MAX_EDGE / edge));
        int height = Math.max(1, Math.round(source.getHeight() * (float) SESSION_MAX_EDGE / edge));
        Bitmap scaled = Bitmap.createScaledBitmap(source, width, height, true);
        if (scaled != source) source.recycle();
        return scaled;
    }

    /**
     * Returns null for a decodable grayscale image; callers should not switch to a different cover.
     */
    public static Float hue(Bitmap source) {
        Bitmap small = Bitmap.createScaledBitmap(source, PALETTE_EDGE, PALETTE_EDGE, true);
        try {
            int[] pixels = new int[PALETTE_EDGE * PALETTE_EDGE];
            small.getPixels(pixels, 0, PALETTE_EDGE, 0, 0, PALETTE_EDGE, PALETTE_EDGE);
            return ArtworkHue.choose(pixels);
        } finally {
            if (small != source) small.recycle();
        }
    }
}
