package app.ramblepodcast.artwork;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.ParcelFileDescriptor;

import app.ramblepodcast.data.Feed;
import app.ramblepodcast.data.Store;
import app.ramblepodcast.playback.CarBrowseRoute;
import app.ramblepodcast.playback.CarClients;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/** Returns artwork for known episode/show IDs; callers cannot supply arbitrary URLs. */
public final class ArtworkProvider extends ContentProvider {
    public static Uri uri(Context context, Feed.Episode episode) {
        if (episode != null && !episode.artwork.isEmpty()) {
            return new Uri.Builder()
                    .scheme("content")
                    .authority(context.getPackageName() + ".artwork")
                    .appendPath("episode")
                    .appendPath(episode.id)
                    .build();
        }
        return fallbackIcon(context);
    }

    public static Uri showUri(Context context, Store.Subscription subscription) {
        if (subscription != null
                && subscription.visibility.car
                && !subscription.artwork.isEmpty()
                && CarBrowseRoute.validKey(subscription.key)) {
            return new Uri.Builder()
                    .scheme("content")
                    .authority(context.getPackageName() + ".artwork")
                    .appendPath("show")
                    .appendPath(subscription.key)
                    .build();
        }
        return fallbackIcon(context);
    }

    private static Uri fallbackIcon(Context context) {
        int icon = context.getApplicationInfo().icon;
        if (icon == 0) return null;
        return new Uri.Builder()
                .scheme("android.resource")
                .authority(context.getPackageName())
                .appendPath(Integer.toString(icon))
                .build();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return entryId(uri) != null ? "image/jpeg" : null;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Context context = getContext();
        if (context == null
                || !CarClients.allows(context, getCallingPackage(), Binder.getCallingUid())) {
            throw new SecurityException("Artwork is only available to media hosts");
        }
        String id = entryId(uri);
        if (!"r".equals(mode) || id == null) throw new FileNotFoundException("Artwork unavailable");
        long token = Binder.clearCallingIdentity();
        try {
            Store store = Store.get(context);
            File file;
            if ("show".equals(uri.getPathSegments().get(0))) {
                file = store.artFile(store.activeShowArtwork(id));
            } else {
                Feed.Episode episode = store.find(id);
                if (episode == null || episode.artwork.isEmpty())
                    throw new FileNotFoundException("Artwork unavailable");
                file = store.artworkFile(episode);
            }
            if (file == null || !file.isFile())
                throw new FileNotFoundException("Artwork unavailable");
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (Exception exception) {
            throw new FileNotFoundException("Artwork unavailable");
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private String entryId(Uri uri) {
        if (uri == null
                || getContext() == null
                || !("content".equals(uri.getScheme()))
                || !(getContext().getPackageName() + ".artwork").equals(uri.getAuthority())
                || uri.getQuery() != null
                || uri.getFragment() != null) return null;
        List<String> parts = uri.getPathSegments();
        if (parts.size() != 2) return null;
        String id = parts.get(1);
        if ("show".equals(parts.get(0))) return CarBrowseRoute.validKey(id) ? id : null;
        if (!"episode".equals(parts.get(0))) return null;
        return id.length() <= 100 && id.matches("[a-zA-Z0-9:_-]+") ? id : null;
    }

    @Override
    public Cursor query(
            Uri uri, String[] projection, String selection, String[] args, String order) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        throw new UnsupportedOperationException();
    }
}
