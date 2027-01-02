package app.ramblepodcast.data.update;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/** Only stable, exact-version signed APK release assets from Ramble's public repository. */
public final class ReleaseUpdate {
    public static final String REPOSITORY = "MoirkoB/ramble-podcasts-abs";
    public static final String API =
            "https://api.github.com/repos/" + REPOSITORY + "/releases/latest";
    public static final String RELEASES = "https://github.com/" + REPOSITORY + "/releases";
    public static final long MAX_APK = 128L * 1024 * 1024;
    private static final Pattern VERSION =
            Pattern.compile("^v?([0-9]{1,9})\\.([0-9]{1,9})\\.([0-9]{1,9})$");
    private static final Pattern DIGEST = Pattern.compile("^sha256:([a-fA-F0-9]{64})$");

    public final String version, notes, url, sha256;
    public final long size;

    private ReleaseUpdate(String version, String notes, String url, String sha256, long size) {
        this.version = version;
        this.notes = notes;
        this.url = url;
        this.sha256 = sha256;
        this.size = size;
    }

    private static int[] parts(String version) {
        if (version == null) return null;
        java.util.regex.Matcher m = VERSION.matcher(version);
        if (!m.matches()) return null;
        return new int[] {
            Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))
        };
    }

    public static boolean newer(String candidate, String installed) {
        int[] a = parts(candidate), b = parts(installed);
        if (a == null || b == null) return false;
        for (int i = 0; i < 3; i++) if (a[i] != b[i]) return a[i] > b[i];
        return false;
    }

    public static boolean sameVersion(String a, String b) {
        int[] x = parts(a), y = parts(b);
        return x != null && y != null && java.util.Arrays.equals(x, y);
    }

    public static boolean validCandidate(
            String packageName,
            String actualPackage,
            long installedCode,
            long actualCode,
            String version,
            String actualVersion,
            boolean sameSigningCertificate) {
        return packageName != null
                && packageName.equals(actualPackage)
                && actualCode > installedCode
                && sameVersion(version, actualVersion)
                && sameSigningCertificate;
    }

    /**
     * Null means not a newer stable release. A newer release without one canonical APK is an error.
     */
    public static ReleaseUpdate parse(JSONObject release, String installed) throws Exception {
        String tag = release.optString("tag_name", "");
        if (release.optBoolean("draft", false)
                || release.optBoolean("prerelease", false)
                || !newer(tag, installed)) return null;
        String version = tag.startsWith("v") ? tag.substring(1) : tag;
        String expected = "Ramble-" + version + ".apk";
        JSONArray assets = release.optJSONArray("assets");
        ReleaseUpdate chosen = null;
        if (assets != null)
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.optJSONObject(i);
                if (a == null || !expected.equalsIgnoreCase(a.optString("name", ""))) continue;
                if (chosen != null) throw new IOException("Multiple matching release APKs.");
                String name = a.getString("name");
                String url = a.optString("browser_download_url", "");
                String digest = a.isNull("digest") ? "" : a.optString("digest", "");
                long size = a.optLong("size", 0);
                URI uri = URI.create(url);
                String expectedPath = "/" + REPOSITORY + "/releases/download/" + tag + "/" + name;
                if (!safeHttps(uri)
                        || !"github.com".equalsIgnoreCase(uri.getHost())
                        || !expectedPath.equals(uri.getPath())
                        || uri.getRawQuery() != null
                        || size <= 0
                        || size > MAX_APK
                        || !"uploaded".equals(a.optString("state", "uploaded")))
                    throw new IOException("Invalid release APK metadata.");
                String sha = "";
                if (!digest.isEmpty()) {
                    java.util.regex.Matcher m = DIGEST.matcher(digest);
                    if (!m.matches()) throw new IOException("Invalid release checksum.");
                    sha = m.group(1).toLowerCase(Locale.ROOT);
                }
                String notes = release.isNull("body") ? "" : release.optString("body", "");
                if (notes.length() > 40000) notes = notes.substring(0, 40000);
                chosen = new ReleaseUpdate(version, notes, url, sha, size);
            }
        if (chosen == null) throw new IOException("A newer release has no matching signed APK.");
        return chosen;
    }

    public static boolean safeHttps(URI u) {
        return u != null
                && "https".equalsIgnoreCase(u.getScheme())
                && u.getHost() != null
                && u.getRawUserInfo() == null
                && u.getRawFragment() == null
                && (u.getPort() == -1 || u.getPort() == 443);
    }

    public static boolean safeDownload(URI u) {
        if (!safeHttps(u)) return false;
        String h = u.getHost().toLowerCase(Locale.ROOT);
        return h.equals("github.com")
                || h.equals("release-assets.githubusercontent.com")
                || h.equals("objects.githubusercontent.com")
                || h.equals("github-releases.githubusercontent.com");
    }
}
