package app.ramblepodcast.data.update;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.function.DoubleConsumer;

/** Network and package verification, always on a worker. No update is installed automatically. */
public final class GithubUpdates {
    private GithubUpdates() {}

    private static HttpURLConnection connect(URI initial, boolean asset) throws Exception {
        URI current = initial;
        for (int i = 0; i < 6; i++) {
            if (asset
                    ? !ReleaseUpdate.safeDownload(current)
                    : !ReleaseUpdate.safeHttps(current)
                            || !"api.github.com".equalsIgnoreCase(current.getHost()))
                throw new IOException("Untrusted update URL.");
            HttpURLConnection c = (HttpURLConnection) current.toURL().openConnection();
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setConnectTimeout(12000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "Ramble Android update checker");
            if (!asset) c.setRequestProperty("Accept", "application/vnd.github+json");
            int status;
            try {
                status = c.getResponseCode();
            } catch (Exception e) {
                c.disconnect();
                throw e;
            }
            if (status >= 300 && status < 400) {
                String location = c.getHeaderField("Location");
                c.disconnect();
                if (location == null) throw new IOException("Missing update redirect.");
                current = current.resolve(location);
                continue;
            }
            if (status != 200) {
                boolean rateLimited =
                        status == 403 && "0".equals(c.getHeaderField("X-RateLimit-Remaining"))
                                || status == 429;
                c.disconnect();
                if (rateLimited)
                    throw new IOException("GitHub update checks are temporarily rate limited.");
                throw new IOException("GitHub returned HTTP " + status + ".");
            }
            return c;
        }
        throw new IOException("Too many update redirects.");
    }

    public static ReleaseUpdate latest(String installed) throws Exception {
        HttpURLConnection c = connect(URI.create(ReleaseUpdate.API), false);
        try (InputStream in = c.getInputStream();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) != -1; ) {
                if (out.size() + n > 1024 * 1024)
                    throw new IOException("Release metadata too large.");
                out.write(buf, 0, n);
            }
            return ReleaseUpdate.parse(
                    new JSONObject(out.toString(StandardCharsets.UTF_8.name())), installed);
        } finally {
            c.disconnect();
        }
    }

    public static File download(Context context, ReleaseUpdate release, DoubleConsumer progress)
            throws Exception {
        File dir = new File(context.getCacheDir(), "ramble-updates");
        if (!dir.isDirectory() && !dir.mkdirs())
            throw new IOException("Cannot create update cache.");
        File candidate = File.createTempFile("ramble-update-", ".apk", dir);
        boolean success = false;
        HttpURLConnection c = null;
        try {
            c = connect(URI.create(release.url), true);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long count = 0, last = 0;
            try (InputStream in = c.getInputStream();
                    FileOutputStream out = new FileOutputStream(candidate)) {
                byte[] buf = new byte[65536];
                for (int n; (n = in.read(buf)) != -1; ) {
                    count += n;
                    if (count > release.size || count > ReleaseUpdate.MAX_APK)
                        throw new IOException("Update is larger than advertised.");
                    digest.update(buf, 0, n);
                    out.write(buf, 0, n);
                    long now = android.os.SystemClock.elapsedRealtime();
                    if (now - last >= 100 || count == release.size) {
                        progress.accept((double) count / release.size);
                        last = now;
                    }
                }
                out.getFD().sync();
            }
            if (count != release.size) throw new IOException("Update download is incomplete.");
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest())
                hex.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
            if (!release.sha256.isEmpty() && !release.sha256.equals(hex.toString()))
                throw new IOException("Update checksum mismatch.");
            verify(context, candidate, release);
            success = true;
            // Delete only other files in this app's dedicated update cache.
            File[] old =
                    dir.listFiles((d, n) -> n.startsWith("ramble-update-") && n.endsWith(".apk"));
            if (old != null) for (File f : old) if (!f.equals(candidate)) f.delete();
            return candidate;
        } finally {
            if (c != null) c.disconnect();
            if (!success) candidate.delete();
        }
    }

    public static void verify(Context context, File apk, ReleaseUpdate release) throws Exception {
        if (apk.length() != release.size) throw new IOException("Update APK size changed.");
        PackageManager pm = context.getPackageManager();
        PackageInfo installed =
                pm.getPackageInfo(
                        context.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
        PackageInfo found =
                pm.getPackageArchiveInfo(
                        apk.getAbsolutePath(), PackageManager.GET_SIGNING_CERTIFICATES);
        if (found == null || installed.signingInfo == null || found.signingInfo == null)
            throw new IOException("Cannot read update APK signature.");
        Signature[] a = installed.signingInfo.getApkContentsSigners(),
                b = found.signingInfo.getApkContentsSigners();
        boolean same =
                a != null
                        && b != null
                        && a.length > 0
                        && a.length == b.length
                        && new HashSet<>(Arrays.asList(a)).equals(new HashSet<>(Arrays.asList(b)));
        if (!ReleaseUpdate.validCandidate(
                context.getPackageName(),
                found.packageName,
                installed.getLongVersionCode(),
                found.getLongVersionCode(),
                release.version,
                found.versionName,
                same))
            throw new IOException(
                    "Update must be a newer Ramble APK signed by the installed certificate.");
        if (found.applicationInfo != null
                && found.applicationInfo.minSdkVersion > Build.VERSION.SDK_INT)
            throw new IOException("Update requires a newer Android version.");
    }
}
