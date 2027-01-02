package app.ramblepodcast.data.update;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.net.URI;

public class ReleaseUpdateTest {
    private JSONObject release(String tag) throws Exception {
        String version = tag.startsWith("v") ? tag.substring(1) : tag;
        String name = "Ramble-" + version + ".apk";
        return new JSONObject()
                .put("tag_name", tag)
                .put("draft", false)
                .put("prerelease", false)
                .put("body", "Release notes")
                .put(
                        "assets",
                        new JSONArray()
                                .put(
                                        new JSONObject()
                                                .put("name", name)
                                                .put("size", 5000)
                                                .put("state", "uploaded")
                                                .put("digest", "sha256:" + "a".repeat(64))
                                                .put(
                                                        "browser_download_url",
                                                        ReleaseUpdate.RELEASES
                                                                + "/download/"
                                                                + tag
                                                                + "/"
                                                                + name)));
    }

    @Test
    public void stableTagsCompareNumericallyNotLexically() throws Exception {
        assertTrue(ReleaseUpdate.newer("v2.0.10", "2.0.9"));
        assertTrue(ReleaseUpdate.newer("2.1.0", "2.0.99"));
        assertFalse(ReleaseUpdate.newer("1.7.4", "2.0.9"));
        assertFalse(ReleaseUpdate.newer("v2.0.9", "2.0.9"));
        assertFalse(ReleaseUpdate.newer("v2.1.0-beta", "2.0.9"));
        assertNull(ReleaseUpdate.parse(release("1.7.4"), "2.0.9"));
        assertNull(ReleaseUpdate.parse(release("2.0.9"), "2.0.9"));
    }

    @Test
    public void stableMatchingAssetOnly() throws Exception {
        JSONObject r = release("v2.0.10");
        ReleaseUpdate found = ReleaseUpdate.parse(r, "2.0.9");
        assertEquals("2.0.10", found.version);
        assertEquals(5000, found.size);
        assertEquals("a".repeat(64), found.sha256);
        assertNull(ReleaseUpdate.parse(r.put("prerelease", true), "2.0.9"));
        assertNull(ReleaseUpdate.parse(r.put("prerelease", false).put("draft", true), "2.0.9"));
    }

    @Test
    public void wrongOrAmbiguousAssetRejected() throws Exception {
        for (String url :
                new String[] {
                    "http://github.com/x",
                    "https://evil.example/x",
                    "https://github.com.evil.example/x",
                    "https://github.com@evil.example/x",
                    "https://github.com/other/repo/releases/download/v2.0.10/Ramble-2.0.10.apk"
                }) {
            JSONObject r = release("v2.0.10");
            r.getJSONArray("assets").getJSONObject(0).put("browser_download_url", url);
            try {
                ReleaseUpdate.parse(r, "2.0.9");
                fail(url);
            } catch (java.io.IOException expected) {
            }
        }
        JSONObject r = release("v2.0.10");
        r.getJSONArray("assets").put(r.getJSONArray("assets").getJSONObject(0));
        try {
            ReleaseUpdate.parse(r, "2.0.9");
            fail();
        } catch (java.io.IOException expected) {
        }
        r = release("v2.0.10");
        r.getJSONArray("assets").getJSONObject(0).put("name", "Ramble-debug.apk");
        try {
            ReleaseUpdate.parse(r, "2.0.9");
            fail();
        } catch (java.io.IOException expected) {
        }
    }

    @Test
    public void maliciousDigestOrSizeRejected() throws Exception {
        JSONObject r = release("2.0.10");
        r.getJSONArray("assets").getJSONObject(0).put("digest", "sha256:wrong");
        try {
            ReleaseUpdate.parse(r, "2.0.9");
            fail();
        } catch (java.io.IOException expected) {
        }
        r = release("2.0.10");
        r.getJSONArray("assets").getJSONObject(0).put("size", ReleaseUpdate.MAX_APK + 1);
        try {
            ReleaseUpdate.parse(r, "2.0.9");
            fail();
        } catch (java.io.IOException expected) {
        }
    }

    @Test
    public void verifiedApkVersionCodeAndCertificateAreMandatory() {
        String p = "app.ramblepodcast";
        assertTrue(ReleaseUpdate.validCandidate(p, p, 66, 67, "2.0.10", "2.0.10", true));
        assertFalse(ReleaseUpdate.validCandidate(p, p, 66, 66, "2.0.10", "2.0.10", true));
        assertFalse(ReleaseUpdate.validCandidate(p, p, 66, 65, "2.0.10", "2.0.10", true));
        assertFalse(ReleaseUpdate.validCandidate(p, "app.other", 66, 67, "2.0.10", "2.0.10", true));
        assertFalse(ReleaseUpdate.validCandidate(p, p, 66, 67, "2.0.10", "2.0.8", true));
        assertFalse(ReleaseUpdate.validCandidate(p, p, 66, 67, "2.0.10", "2.0.10", false));
    }

    @Test
    public void onlyHttpsGithubAssetHostsCanBeFollowed() {
        assertTrue(
                ReleaseUpdate.safeDownload(
                        URI.create(
                                "https://release-assets.githubusercontent.com/file?sig=example")));
        assertFalse(
                ReleaseUpdate.safeDownload(
                        URI.create("https://release-assets.githubusercontent.com.evil.test/file")));
        assertFalse(ReleaseUpdate.safeDownload(URI.create("https://github.com:8080/file")));
        assertFalse(ReleaseUpdate.safeDownload(URI.create("http://github.com/file")));
        assertFalse(ReleaseUpdate.safeDownload(URI.create("https://user@github.com/file")));
    }
}
