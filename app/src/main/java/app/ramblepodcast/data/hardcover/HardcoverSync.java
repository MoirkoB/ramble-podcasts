package app.ramblepodcast.data.hardcover;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;

/** One-way, opt-in and device-local. ABS/RSS playback never waits on Hardcover I/O. */
public final class HardcoverSync {
    private static final String BOOK = "book:";
    private static final String CLIENT_ID = "7b1a9a8a-85d1-4943-9895-820951a3003f";
    private static final long FLOW_LIMIT_MS = 15 * 60 * 1000L;

    @android.annotation.SuppressLint("StaticFieldLeak")
    private static HardcoverSync instance;

    public static synchronized HardcoverSync get(Context context) {
        if (instance == null) instance = new HardcoverSync(context.getApplicationContext());
        return instance;
    }

    private final Context app;
    private final SharedPreferences prefs;
    private final HardcoverVault vault;
    private final HardcoverApi api = new HardcoverApi();
    private final ReentrantLock network = new ReentrantLock();

    private HardcoverSync(Context app) {
        this.app = app;
        prefs = app.getSharedPreferences("hardcover_sync", Context.MODE_PRIVATE);
        vault = new HardcoverVault(app);
    }

    /** Keep a strong reference to the preference listener until the screen is disposed. */
    public Runnable observe(Runnable refresh) {
        SharedPreferences.OnSharedPreferenceChangeListener listener = (store, key) -> refresh.run();
        prefs.registerOnSharedPreferenceChangeListener(listener);
        return () -> prefs.unregisterOnSharedPreferenceChangeListener(listener);
    }

    public String username() {
        return prefs.getString("username", "");
    }

    public boolean connected() {
        return prefs.getInt("account", 0) > 0;
    }

    public boolean enabled() {
        return connected() && prefs.getBoolean("enabled", false);
    }

    public boolean reconnectRequired() {
        return prefs.getBoolean("reconnect", false);
    }

    private boolean blocked() {
        return prefs.getBoolean("blocked", false);
    }

    public String message() {
        return prefs.getString("message", "");
    }

    private int generation() {
        return prefs.getInt("generation", 0);
    }

    public static final class Book {
        public final String id, title, author, matchedTitle, error;
        public final int percent, sent, libraryId, readId;
        public final boolean manual;

        Book(String id, JSONObject data) {
            this.id = id;
            title = data.optString("title");
            author = data.optString("author");
            matchedTitle = data.optString("matchedTitle");
            error = data.optString("error");
            percent = data.optInt("percent", -1);
            sent = data.optInt("sent", -1);
            libraryId = data.optInt("libraryId");
            readId = data.optInt("readId");
            manual = data.optBoolean("manual");
        }

        public boolean pending() {
            return percent >= 0 && percent != sent && !manual;
        }

        @Override
        public boolean equals(Object obj) {
            if (!(obj instanceof Book)) return false;
            Book b = (Book) obj;
            return id.equals(b.id)
                    && title.equals(b.title)
                    && author.equals(b.author)
                    && matchedTitle.equals(b.matchedTitle)
                    && error.equals(b.error)
                    && percent == b.percent
                    && sent == b.sent
                    && libraryId == b.libraryId
                    && readId == b.readId
                    && manual == b.manual;
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                    id,
                    title,
                    author,
                    matchedTitle,
                    error,
                    percent,
                    sent,
                    libraryId,
                    readId,
                    manual);
        }
    }

    private static Book parseBook(Map.Entry<String, ?> entry) {
        if (!entry.getKey().startsWith(BOOK) || !(entry.getValue() instanceof String)) return null;
        try {
            return new Book(
                    entry.getKey().substring(BOOK.length()),
                    new JSONObject((String) entry.getValue()));
        } catch (org.json.JSONException invalid) {
            // Ignore corrupt local metadata rather than writing it remotely.
            return null;
        }
    }

    public synchronized List<Book> books() {
        List<Book> result = new ArrayList<>();
        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            Book book = parseBook(entry);
            if (book != null) result.add(book);
        }
        result.sort(
                Comparator.comparing((Book b) -> !b.manual)
                        .thenComparing(b -> b.title, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private JSONObject row(String id) throws Exception {
        return new JSONObject(prefs.getString(BOOK + id, "{}"));
    }

    private void save(String id, JSONObject value) {
        prefs.edit().putString(BOOK + id, value.toString()).apply();
    }

    /** Called with an already computed whole-book percentage, not chapter progress. */
    public synchronized void record(
            String id, String title, String author, int percent, boolean allowNew) {
        if (!enabled() || id == null || !id.startsWith("abs:") || percent < 0 || percent > 100)
            return;
        try {
            JSONObject data = row(id);
            if (data.length() == 0 && (!allowNew || percent == 0)) return;
            if (percent == data.optInt("percent", -1)) return;
            if (title != null && !title.isEmpty()) data.put("title", title);
            if (author != null && !author.isEmpty()) data.put("author", author);
            if (data.optString("title").isEmpty()) return;
            data.put("percent", percent);
            save(id, data);
            if (!data.optBoolean("manual")
                    && percent != data.optInt("sent", -1)
                    && !reconnectRequired()
                    && !blocked()) HardcoverProgressJob.schedule(app);
        } catch (Exception ignored) {
            /* A tracking integration must not affect playback. */
        }
    }

    public synchronized void setEnabled(boolean enabled) {
        if (!connected()) return;
        prefs.edit().putBoolean("enabled", enabled).putInt("generation", generation() + 1).apply();
        if (enabled) reschedule();
        else HardcoverProgressJob.cancel(app);
    }

    public synchronized void reschedule() {
        if (hasPending()) HardcoverProgressJob.schedule(app);
    }

    private synchronized boolean hasPending() {
        if (!enabled() || reconnectRequired() || blocked()) return false;
        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            Book book = parseBook(entry);
            if (book != null && book.pending()) return true;
        }
        return false;
    }

    /** Begin OAuth using a real external browser. Only the PKCE verifier is kept locally. */
    public String beginAuthorization() throws Exception {
        network.lock();
        try {
            String state = HardcoverApi.randomValue(), verifier = HardcoverApi.randomValue();
            vault.put(
                    "flow",
                    new JSONObject()
                            .put("state", state)
                            .put("verifier", verifier)
                            .put("expires", System.currentTimeMillis() + FLOW_LIMIT_MS));
            prefs.edit().remove("message").apply();
            return HardcoverApi.authorizationUrl(CLIENT_ID, state, verifier);
        } finally {
            network.unlock();
        }
    }

    public void finishAuthorization(Uri uri) {
        network.lock();
        try {
            JSONObject flow = vault.get("flow");
            if (uri == null || flow == null || flow.getLong("expires") < System.currentTimeMillis())
                throw new IOException("Hardcover sign-in could not be verified. Try again.");
            String code = HardcoverApi.callbackCode(uri.toString(), flow.getString("state"));
            // A valid redirect is one-use, even if the request times out.
            if (!vault.remove("flow"))
                throw new IOException("Hardcover sign-in could not be verified. Try again.");
            if (code == null) throw new IOException("Hardcover sign-in was not completed.");
            JSONObject tokens = api.exchange(CLIENT_ID, code, flow.getString("verifier"));
            JSONObject account = api.account(tokens.getString("access_token"));
            int id = account.getInt("id");
            vault.put("tokens", tokens.put("account_id", id));
            synchronized (this) {
                SharedPreferences.Editor edit = prefs.edit();
                if (prefs.getInt("account", 0) != id) {
                    for (String key : prefs.getAll().keySet())
                        if (key.startsWith(BOOK)) edit.remove(key);
                }
                edit.putInt("account", id)
                        .putString("username", account.getString("username"))
                        .putBoolean("enabled", true)
                        .putBoolean("reconnect", false)
                        .remove("blocked")
                        .putInt("generation", generation() + 1)
                        .remove("message");
                if (!edit.commit()) {
                    needsReconnect();
                    throw new IOException("Reconnect Hardcover.");
                }
                reschedule();
            }
        } catch (Exception failure) {
            prefs.edit().putString("message", safeError(failure)).apply();
        } finally {
            network.unlock();
        }
    }

    /**
     * Network mutex serializes refresh token rotation with every query. Never retry a spent token.
     */
    private String access() throws Exception {
        if (!connected() || reconnectRequired()) throw new IOException("Reconnect Hardcover.");
        JSONObject token;
        try {
            token = vault.get("tokens");
        } catch (Exception unreadable) {
            token = null;
        }
        if (token == null || token.optInt("account_id", 0) != prefs.getInt("account", 0)) {
            needsReconnect();
            throw new IOException("Reconnect Hardcover.");
        }
        if (token.optLong("expires_at", 0) > System.currentTimeMillis() + 60_000)
            return token.getString("access_token");
        try {
            // Persist the guard before attempting rotation. If the response is lost, the old token
            // may already have been spent; reauthorization is safer than revoking its entire chain.
            if (!prefs.edit().putBoolean("reconnect", true).commit())
                throw new IOException("Could not save refresh state.");
            JSONObject next = api.refresh(CLIENT_ID, token.getString("refresh_token"));
            vault.put("tokens", next.put("account_id", token.getInt("account_id")));
            if (!prefs.edit().putBoolean("reconnect", false).commit())
                throw new IOException("Could not save refresh state.");
            return next.getString("access_token");
        } catch (Exception failure) {
            needsReconnect();
            throw new IOException("Reconnect Hardcover to renew authorization.");
        }
    }

    private void needsReconnect() {
        prefs.edit()
                .putBoolean("reconnect", true)
                .putString("message", "Reconnect Hardcover.")
                .apply();
    }

    public void disconnect() {
        network.lock();
        try {
            JSONObject token = null;
            try {
                token = vault.get("tokens");
            } catch (Exception ignored) {
            }
            boolean locallyRemoved;
            synchronized (this) {
                int next = generation() + 1;
                boolean cleared = prefs.edit().clear().putInt("generation", next).commit();
                boolean tokensRemoved = vault.remove("tokens");
                boolean flowRemoved = vault.remove("flow");
                locallyRemoved = cleared && tokensRemoved && flowRemoved;
                HardcoverProgressJob.cancel(app);
            }
            if (!locallyRemoved)
                prefs.edit()
                        .putString(
                                "message",
                                "Could not remove all local authorization data. Revoke Ramble in Hardcover.")
                        .apply();
            if (token != null)
                try {
                    api.revoke(CLIENT_ID, token.getString("refresh_token"));
                } catch (Exception failed) {
                    prefs.edit()
                            .putString(
                                    "message",
                                    "Disconnected here. Revoke Ramble in Hardcover’s authorized apps if needed.")
                            .apply();
                }
        } finally {
            network.unlock();
        }
    }

    public List<HardcoverApi.Read> candidates() throws Exception {
        network.lock();
        try {
            return api.current(access(), prefs.getInt("account", 0));
        } catch (HardcoverApi.Failure failure) {
            if (failure.status == 401 || failure.status == 403) needsReconnect();
            throw failure;
        } finally {
            network.unlock();
        }
    }

    private synchronized boolean alreadyLinked(String id, int libraryId) {
        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            Book book = parseBook(entry);
            if (book != null && book.libraryId == libraryId && !book.id.equals(id)) return true;
        }
        return false;
    }

    /** Explicit selection binds a specific active reading session, not a title or a prior read. */
    public void link(String id, String title, String author, int percent, int libraryId, int readId)
            throws Exception {
        network.lock();
        try {
            int gen = generation(), account = prefs.getInt("account", 0);
            HardcoverApi.Read read = api.lookup(access(), libraryId, account);
            if (read == null || !read.eligible() || read.readId != readId)
                throw new IOException("That Hardcover read has changed. Refresh the list.");
            synchronized (this) {
                if (!connected() || generation() != gen)
                    throw new IOException("Hardcover account changed.");
                if (alreadyLinked(id, libraryId))
                    throw new IOException("This Hardcover book is linked to another audiobook.");
                JSONObject data = row(id);
                data.put("title", title)
                        .put("author", author)
                        .put("percent", data.optInt("percent", percent))
                        .put("libraryId", libraryId)
                        .put("readId", readId)
                        .put("matchedTitle", read.title)
                        .put("firstAutomaticWrite", false)
                        .put("sent", -1)
                        .put("manual", false)
                        .remove("error");
                save(id, data);
                reschedule();
            }
        } finally {
            network.unlock();
        }
    }

    /** Keep an exclusion so the automatic matcher will not immediately recreate a removed link. */
    public void unlink(String id) {
        network.lock();
        try {
            synchronized (this) {
                JSONObject data = row(id);
                if (data.length() == 0) return;
                data.remove("firstAutomaticWrite");
                data.remove("libraryId");
                data.remove("readId");
                data.remove("matchedTitle");
                data.remove("error");
                data.put("sent", -1).put("manual", true);
                save(id, data);
            }
        } catch (Exception ignored) {
        } finally {
            network.unlock();
        }
    }

    /**
     * Removing an ABS library also removes its local Hardcover queue; no remote data is deleted.
     */
    public synchronized void forgetBooks(Collection<String> ids) {
        SharedPreferences.Editor edit = prefs.edit();
        for (String id : ids) edit.remove(BOOK + id);
        edit.putInt("generation", generation() + 1).apply();
    }

    public synchronized void retry() {
        if (reconnectRequired()) return;
        prefs.edit().remove("message").remove("blocked").apply();
        reschedule();
    }

    /** A bounded job runs only over durable pending percentages; no background loop or RSS lock. */
    public boolean flush(BooleanSupplier active) {
        network.lock();
        try {
            if (!hasPending() || !active.getAsBoolean()) return false;
            int gen = generation(), account = prefs.getInt("account", 0);
            String token = access();
            List<HardcoverApi.Read> candidates = null;
            int processed = 0;
            for (Book queued : books()) {
                if (!active.getAsBoolean() || !enabled() || generation() != gen) break;
                if (!queued.pending()) continue;
                if (++processed > 10) break;
                HardcoverApi.Read read;
                if (queued.libraryId <= 0) {
                    if (candidates == null) candidates = api.current(token, account);
                    read = HardcoverApi.uniqueMatch(queued.title, queued.author, candidates);
                    synchronized (this) {
                        if (generation() != gen || !enabled()) break;
                        JSONObject current = row(queued.id);
                        if (current.optInt("libraryId") > 0 || current.optBoolean("manual"))
                            continue;
                        if (!HardcoverPolicy.mayAutoLink(
                                read,
                                current.optInt("percent", -1),
                                read != null && alreadyLinked(queued.id, read.libraryId))) {
                            current.put("manual", true)
                                    .put("error", "Choose the matching Hardcover book.");
                            save(queued.id, current);
                            continue;
                        }
                        current.put("libraryId", read.libraryId)
                                .put("readId", read.readId)
                                .put("matchedTitle", read.title)
                                .put("firstAutomaticWrite", true);
                        save(queued.id, current);
                    }
                    // Fetch the active session immediately before mutation, just as for manual
                    // links.
                    read = api.lookup(token, read.libraryId, account);
                } else {
                    read = api.lookup(token, queued.libraryId, account);
                }
                int percent;
                HardcoverPolicy.Action action;
                synchronized (this) {
                    if (generation() != gen || !enabled() || !active.getAsBoolean()) break;
                    JSONObject current = row(queued.id);
                    if (current.optBoolean("manual") || current.optInt("libraryId") <= 0) continue;
                    percent = current.optInt("percent", -1);
                    if (percent < 0) continue;
                    // Re-reads are new sessions. Never update a finished/paused or different read.
                    action =
                            HardcoverPolicy.action(
                                    read,
                                    current.optInt("libraryId"),
                                    current.optInt("readId"),
                                    percent,
                                    current.optBoolean("firstAutomaticWrite"));
                    if (action == HardcoverPolicy.Action.REMATCH) {
                        current.put("manual", true)
                                .put("error", "Choose a current Hardcover read again.");
                        save(queued.id, current);
                        continue;
                    }
                }
                try {
                    if (action == HardcoverPolicy.Action.UPDATE) api.update(token, read, percent);
                } catch (HardcoverApi.Failure rejected) {
                    if (rejected.status != 400) throw rejected;
                    synchronized (this) {
                        if (generation() != gen || !enabled()) break;
                        JSONObject current = row(queued.id);
                        current.put("manual", true).put("error", rejected.getMessage());
                        save(queued.id, current);
                    }
                    continue;
                }
                synchronized (this) {
                    if (generation() != gen || !enabled()) break;
                    JSONObject current = row(queued.id);
                    if (!current.optBoolean("manual") && current.optInt("readId") == read.readId) {
                        current.put("sent", percent).remove("error");
                        current.remove("firstAutomaticWrite");
                        save(queued.id, current);
                    }
                    prefs.edit().remove("message").apply();
                }
            }
        } catch (Exception failure) {
            if (failure instanceof HardcoverApi.Failure) {
                int status = ((HardcoverApi.Failure) failure).status;
                if (status == 401 || status == 403) needsReconnect();
                else if (status == 400) {
                    // API/schema rejection is not cured by a continuous retry storm.
                    prefs.edit().putBoolean("blocked", true).apply();
                }
            }
            prefs.edit().putString("message", safeError(failure)).apply();
        } finally {
            network.unlock();
        }
        return hasPending();
    }

    public static String safeError(Exception failure) {
        if (failure instanceof HardcoverApi.Failure) return failure.getMessage();
        // These are our own user-visible IOException messages; never print a URL, response or
        // token.
        String message = failure.getMessage();
        if (message != null
                && (message.startsWith("Reconnect Hardcover")
                        || message.startsWith("Hardcover sign-in")
                        || message.startsWith("That Hardcover read")
                        || message.startsWith("This Hardcover book")
                        || message.equals("Hardcover account changed."))) return message;
        return "Could not connect to Hardcover. Try again.";
    }
}
