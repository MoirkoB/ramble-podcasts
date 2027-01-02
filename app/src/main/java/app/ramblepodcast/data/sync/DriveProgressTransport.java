package app.ramblepodcast.data.sync;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Drives only Ramble's appDataFolder, using an in-memory Google access token. */
final class DriveProgressTransport {
    static final String SCOPE = "https://www.googleapis.com/auth/drive.appdata";
    private static final String BASE = "https://www.googleapis.com",
            PREFIX = "ramble-listening-v1-";
    private final String token;

    DriveProgressTransport(String token) throws IOException {
        if (token == null || token.trim().isEmpty())
            throw new IOException("Drive authorization unavailable");
        this.token = token;
    }

    String accountId() throws Exception {
        JSONObject user =
                json("/drive/v3/about?fields=user%28permissionId%29").getJSONObject("user");
        String id = user.getString("permissionId");
        if (id.trim().isEmpty() || id.length() > 128)
            throw new IOException("Drive account unavailable");
        return id;
    }

    Map<String, ProgressSyncState.Entry> exchange(
            String device, Map<String, ProgressSyncState.Entry> own, BooleanSupplier active)
            throws Exception {
        List<JSONObject> files = files(active);
        long now = System.currentTimeMillis();
        String ownFile = null;
        byte[] old = null;
        Map<String, ProgressSyncState.Entry> merged = new HashMap<>();
        for (JSONObject file : files) {
            if (!active.getAsBoolean()) throw new IOException("Sync disabled");
            String name = file.optString("name");
            if (!name.startsWith(PREFIX)) continue;
            String owner = name.substring(PREFIX.length());
            if (!ProgressSyncState.validDevice(owner)) continue;
            String fileId = file.getString("id");
            if (!fileId.matches("[a-zA-Z0-9_-]{1,160}"))
                throw new IOException("Invalid Drive file ID");
            byte[] data =
                    request(
                            "/drive/v3/files/" + fileId + "?alt=media",
                            "GET",
                            null,
                            null,
                            ProgressSyncState.MAX_BYTES);
            Map<String, ProgressSyncState.Entry> entries =
                    ProgressSyncState.decode(owner, data, now);
            if (device.equals(owner)) {
                if (ownFile == null || fileId.compareTo(ownFile) < 0) {
                    ownFile = fileId;
                    old = data;
                }
                ProgressSyncState.merge(own, entries);
            } else ProgressSyncState.merge(merged, entries);
        }
        if (!active.getAsBoolean()) throw new IOException("Sync disabled");
        byte[] upload = ProgressSyncState.encode(device, own);
        if (ownFile == null && !own.isEmpty()) create(device, upload);
        else if (ownFile != null && !Arrays.equals(old, upload))
            request(
                    "/upload/drive/v3/files/" + ownFile + "?uploadType=media&fields=id",
                    "PATCH",
                    upload,
                    "application/json",
                    65536);
        ProgressSyncState.merge(merged, own);
        return merged;
    }

    private List<JSONObject> files(BooleanSupplier active) throws Exception {
        List<JSONObject> files = new ArrayList<>();
        String page = "";
        int pages = 0;
        do {
            if (!active.getAsBoolean() || ++pages > 40) throw new IOException("Sync stopped");
            JSONObject result =
                    json(
                            "/drive/v3/files?spaces=appDataFolder&pageSize=100&fields=nextPageToken,files%28id,name%29"
                                    + "&q="
                                    + Uri.encode("name contains '" + PREFIX + "'")
                                    + (page.isEmpty() ? "" : "&pageToken=" + Uri.encode(page)));
            JSONArray batch = result.optJSONArray("files");
            for (int i = 0; batch != null && i < batch.length(); i++)
                files.add(batch.getJSONObject(i));
            if (files.size() > 40) throw new IOException("Too many Ramble sync devices");
            String next = result.optString("nextPageToken");
            if (!next.isEmpty() && page.equals(next)) throw new IOException("Drive page repeated");
            page = next;
        } while (!page.isEmpty());
        return files;
    }

    private void create(String device, byte[] data) throws Exception {
        String boundary = "ramble_" + UUID.randomUUID();
        JSONObject meta =
                new JSONObject()
                        .put("name", PREFIX + device)
                        .put("parents", new JSONArray().put("appDataFolder"))
                        .put("mimeType", "application/json");
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(
                ("--"
                                + boundary
                                + "\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n"
                                + meta
                                + "\r\n--"
                                + boundary
                                + "\r\nContent-Type: application/json\r\n\r\n")
                        .getBytes(StandardCharsets.UTF_8));
        body.write(data);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.US_ASCII));
        request(
                "/upload/drive/v3/files?uploadType=multipart&fields=id",
                "POST",
                body.toByteArray(),
                "multipart/related; boundary=" + boundary,
                65536);
    }

    private JSONObject json(String path) throws Exception {
        return new JSONObject(
                new String(request(path, "GET", null, null, 262144), StandardCharsets.UTF_8));
    }

    private byte[] request(String path, String method, byte[] data, String contentType, int limit)
            throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new IOException("Sync cancelled");
        HttpURLConnection conn = (HttpURLConnection) new URL(BASE + path).openConnection();
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(7000);
            conn.setRequestMethod(method);
            conn.setRequestProperty("Authorization", "Bearer " + token);
            if (data != null) {
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(data.length);
                conn.setRequestProperty("Content-Type", contentType);
                try (java.io.OutputStream out = conn.getOutputStream()) {
                    out.write(data);
                }
            }
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300)
                throw new IOException("Drive request failed (" + status + ")");
            try (InputStream in = conn.getInputStream();
                    ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
                byte[] chunk = new byte[8192];
                for (int n; (n = in.read(chunk)) != -1; ) {
                    if (buffer.size() + n > limit)
                        throw new IOException("Drive response too large");
                    buffer.write(chunk, 0, n);
                }
                return buffer.toByteArray();
            }
        } finally {
            conn.disconnect();
        }
    }
}
