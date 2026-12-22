package app.singleshow.podcast;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import java.io.File;

final class SessionArtwork {
    // Keep the bitmap small for transport to media-session clients.
    static final int MAX_EDGE = 160;

    private SessionArtwork() {}

    static Bitmap decode(File file) {
        if (file == null) return null;
        String path = file.getPath();
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, options);
        int edge = Math.max(options.outWidth, options.outHeight);
        if (options.outWidth < 1 || options.outHeight < 1) return null;
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (edge / options.inSampleSize > MAX_EDGE * 2) options.inSampleSize *= 2;
        Bitmap source = BitmapFactory.decodeFile(path, options);
        if (source == null) return null;
        edge = Math.max(source.getWidth(), source.getHeight());
        if (edge <= MAX_EDGE) return source;
        int width = Math.max(1, Math.round(source.getWidth() * (float) MAX_EDGE / edge));
        int height = Math.max(1, Math.round(source.getHeight() * (float) MAX_EDGE / edge));
        Bitmap scaled = Bitmap.createScaledBitmap(source, width, height, true);
        if (scaled != source) source.recycle();
        return scaled;
    }
}
