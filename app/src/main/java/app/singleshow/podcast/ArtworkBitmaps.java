package app.singleshow.podcast;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;

final class ArtworkBitmaps {
    private static final int PALETTE_EDGE = 32;

    private ArtworkBitmaps() {}

    static Bitmap decode(File file, int requestedEdge) {
        if (file == null) return null;
        String path = file.getPath();
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, options);
        int sample = ArtworkSampling.forEdge(options.outWidth, options.outHeight, requestedEdge);
        if (sample == 0) return null;
        options.inJustDecodeBounds = false;
        options.inSampleSize = sample;
        return BitmapFactory.decodeFile(path, options);
    }

    /**
     * Returns null for a decodable grayscale image; callers should not switch to a different cover.
     */
    static Float hue(Bitmap source) {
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
