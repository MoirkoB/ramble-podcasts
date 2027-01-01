package app.ramblepodcast.data.abs;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/**
 * Opt-in host integration probe. Run against a disposable ABS 2.30+ account with a synthetic
 * audiobook of at least 90 seconds. JDK HttpClient is a test-only PATCH transport because desktop
 * HttpURLConnection forbids PATCH. Uses Ramble's production API routes, payloads and ack checks.
 */
public final class AbsRealProgressProbe {
    private static final HttpClient HTTP = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .proxy(java.net.ProxySelector.of(null)).followRedirects(HttpClient.Redirect.NEVER).build();
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        System.out.println("PASS: " + label);
    }

    private static byte[] send(String base, String method, String path, JSONObject body,
                               String bearer, String refresh, boolean login, int limit) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path));
        if (!bearer.isEmpty()) b.header("Authorization", "Bearer " + bearer);
        if (!refresh.isEmpty()) b.header("x-refresh-token", refresh);
        if (login) b.header("x-return-tokens", "true");
        if (body != null) b.header("Content-Type", "application/json");
        b.method(method, body != null ? HttpRequest.BodyPublishers.ofString(body.toString())
                : HttpRequest.BodyPublishers.noBody());
        HttpResponse<byte[]> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() < 200 || r.statusCode() >= 300) throw new AbsClient.HttpError(r.statusCode());
        if (r.body().length > limit) throw new java.io.IOException("Response limit");
        return r.body();
    }

    private static JSONObject write(AbsClient c, String book, long pos, long dur, boolean finished) throws Exception {
        JSONObject before = c.progress(book);
        long stamp = AbsProgress.writeTime(System.currentTimeMillis(), before.optLong("lastUpdate", 0), 0);
        c.update(book, pos, dur, finished, before, stamp);
        JSONObject after = c.progress(book);
        check(AbsProgress.acknowledged(after,pos,dur,finished),
                "server confirms position " + pos + " and finished=" + finished);
        return after;
    }

    public static void main(String[] args) throws Exception {
        String base = System.getenv("ABS_FIXTURE_URL"), username = System.getenv("ABS_FIXTURE_USER"),
                password = System.getenv("ABS_FIXTURE_PASSWORD");
        if (base == null || username == null || password == null
                || !URI.create(base).getHost().equals("127.0.0.1"))
            throw new IllegalArgumentException("Only a disposable loopback fixture is supported");
        AbsClient.Credentials credentials = AbsClient.login(base, username, password, "", AbsRealProgressProbe::send);
        AbsClient c = new AbsClient(base, credentials.access, credentials.refresh, null, AbsRealProgressProbe::send);
        JSONObject book = c.books().getJSONObject(0);
        String id = book.getString("id");
        long duration = book.getLong("duration");
        check(duration > 90000, "indexed full book duration >90 seconds");
        write(c,id,0,duration,false);
        JSONObject atThirty = write(c,id,30000,duration,false);
        // Reproduce the exact previous production payload against the official real server.
        send(base,"PATCH","/api/me/progress/"+id,new JSONObject().put("currentTime",60d)
                .put("duration",duration/1000d).put("isFinished",false).put("progress",60000d/duration),
                credentials.access,"",false,1<<20);
        JSONObject old = c.progress(id);
        check(Math.abs(old.getDouble("currentTime")-60) < .001, "old client sends currentTime");
        check(Math.abs(old.getDouble("progress")-atThirty.getDouble("progress")) < .00001,
                "reproduced old client's stale percentage on real ABS");
        write(c,id,60000,duration,false);
        write(c,id,20000,duration,false);
        write(c,id,40000,duration,false);
        write(c,id,duration,duration,true);
        write(c,id,0,duration,false);
        JSONObject replayed = write(c,id,15000,duration,false);
        // Interrupted response: issue a real write, then lose the HTTP result.
        AtomicBoolean drop = new AtomicBoolean(true);
        AbsClient interrupted = new AbsClient(base,credentials.access,credentials.refresh,null,
            (b,m,p,body,access,refresh,login,limit)->{
                byte[] result=send(b,m,p,body,access,refresh,login,limit);
                if (m.equals("PATCH") && drop.getAndSet(false)) throw new java.io.IOException("synthetic response loss");
                return result;
            });
        long stamp=AbsProgress.writeTime(System.currentTimeMillis(), replayed.getLong("lastUpdate"),0);
        try {
            interrupted.update(id,45000,duration,false,replayed,stamp);
            throw new AssertionError("Expected simulated disconnect");
        } catch (java.io.IOException expected) {
            check(drop.get()==false,"simulated response lost after real server saved progress");
        }
        JSONObject after = c.progress(id);
        check(AbsProgress.acknowledged(after,45000,duration,false),"lost update confirmed by later GET");
        check(after.getLong("lastUpdate") == stamp,"real server preserves the attempt timestamp");
        // Another client wins when it has a genuinely more recent event.
        long otherStamp=stamp+1000;
        c.update(id,55000,duration,false,after,otherStamp);
        JSONObject other=c.progress(id);
        check(AbsProgress.acknowledged(other,55000,duration,false),"other-device position saved");
        check(!AbsProgress.localWins(stamp,after.getLong("lastUpdate"),stamp,other.getLong("lastUpdate")),
              "newer external event not overwritten by an old queued position");
        boolean seen=false;
        org.json.JSONArray all=c.progress();
        for(int i=0;i<all.length();i++) {
            JSONObject e=all.getJSONObject(i);
            if(id.equals(e.optString("libraryItemId")) && AbsProgress.acknowledged(e,55000,duration,false)) seen=true;
        }
        check(seen,"account-wide progress poll agrees with single-book GET");
    }
}
