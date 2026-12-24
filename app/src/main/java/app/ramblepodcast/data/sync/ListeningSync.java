package app.ramblepodcast.data.sync;

import android.accounts.Account;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import app.ramblepodcast.data.Store;

import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Tasks;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Opt-in same-account sync. Jobs never prompt for sign-in or persist an access token. */
public final class ListeningSync {
    private static ListeningSync singleton;

    public static synchronized ListeningSync get(Context context) {
        if (singleton == null) singleton = new ListeningSync(context.getApplicationContext());
        return singleton;
    }

    private final Context app;
    private final SharedPreferences preferences;

    public void addListener(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.registerOnSharedPreferenceChangeListener(listener);
    }

    public void removeListener(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.unregisterOnSharedPreferenceChangeListener(listener);
    }

    private final String device;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<Runnable> waiting = new ArrayList<>();
    private boolean running, queued;
    private final SyncGeneration connection = new SyncGeneration();

    private ListeningSync(Context app) {
        this.app = app;
        preferences = app.getSharedPreferences("listening_sync", Context.MODE_PRIVATE);
        String existing = preferences.getString("device", "");
        device =
                ProgressSyncState.validDevice(existing)
                        ? existing
                        : UUID.randomUUID().toString().replace("-", "");
        if (!device.equals(existing)) preferences.edit().putString("device", device).apply();
    }

    public static AuthorizationRequest request(String account) {
        AuthorizationRequest.Builder builder =
                AuthorizationRequest.builder()
                        .setRequestedScopes(
                                Collections.singletonList(new Scope(DriveProgressTransport.SCOPE)));
        if (account != null && !account.trim().isEmpty())
            builder.setAccount(new Account(account, "com.google"));
        return builder.build();
    }

    public boolean enabled() {
        return !preferences.getString("owner", "").isEmpty();
    }

    public long lastSync() {
        return preferences.getLong("last", 0);
    }

    public boolean failed() {
        return preferences.getBoolean("failed", false);
    }

    public void connect(AuthorizationResult result, Consumer<Boolean> completion) {
        long attempt = connection.next();
        worker.execute(
                () -> {
                    boolean ok = false;
                    try {
                        DriveProgressTransport drive = drive(result);
                        String owner = drive.accountId();
                        String account =
                                result.toGoogleSignInAccount() == null
                                        ? null
                                        : result.toGoogleSignInAccount().getEmail();
                        ok =
                                connection.commitIfCurrent(
                                        attempt,
                                        () ->
                                                preferences
                                                        .edit()
                                                        .putString("owner", owner)
                                                        .putString("account", account)
                                                        .putLong("last", 0)
                                                        .putBoolean("failed", false)
                                                        .apply());
                    } catch (Exception ignored) {
                        /* No provider detail, token or account data in logs. */
                    }
                    boolean success = ok;
                    main.post(
                            () -> {
                                if (!connection.isCurrent(attempt)) {
                                    completion.accept(false);
                                    return;
                                }
                                if (success) {
                                    ListeningSyncJob.configure(app);
                                    kick(null);
                                }
                                completion.accept(success);
                            });
                });
    }

    public void disconnect() {
        connection.invalidate(
                () ->
                        preferences
                                .edit()
                                .remove("owner")
                                .remove("account")
                                .remove("last")
                                .remove("failed")
                                .apply());
        ListeningSyncJob.configure(app);
    }

    public void record(Store store, String id) {
        if (enabled() && store.recordLocalSyncProgress(id, device)) kick(null);
    }

    public synchronized void kick(Runnable complete) {
        if (!enabled()) {
            if (complete != null) main.post(complete);
            return;
        }
        if (complete != null) waiting.add(complete);
        queued = true;
        if (!running) {
            running = true;
            worker.execute(this::drain);
        }
    }

    private void drain() {
        while (true) {
            List<Runnable> complete;
            synchronized (this) {
                if (!queued) {
                    running = false;
                    return;
                }
                queued = false;
                complete = new ArrayList<>(waiting);
                waiting.clear();
            }
            long attempt = connection.current();
            if (enabled()) {
                try {
                    exchange(attempt);
                    connection.commitIfCurrent(
                            attempt,
                            () -> {
                                if (enabled())
                                    preferences
                                            .edit()
                                            .putLong("last", System.currentTimeMillis())
                                            .putBoolean("failed", false)
                                            .apply();
                            });
                } catch (Exception ignored) {
                    connection.commitIfCurrent(
                            attempt,
                            () -> {
                                if (enabled())
                                    preferences.edit().putBoolean("failed", true).apply();
                            });
                }
            }
            for (Runnable callback : complete) main.post(callback);
        }
    }

    private void exchange(long attempt) throws Exception {
        AuthorizationResult result =
                Tasks.await(
                        Identity.getAuthorizationClient(app)
                                .authorize(request(preferences.getString("account", null))),
                        7,
                        TimeUnit.SECONDS);
        DriveProgressTransport drive = drive(result);
        String owner = preferences.getString("owner", "");
        if (!owner.equals(drive.accountId()) || !isActive(attempt))
            throw new IOException("Sync account changed");
        Store store = Store.get(app);
        Map<String, ProgressSyncState.Entry> own = store.ownSyncProgress(device);
        Map<String, ProgressSyncState.Entry> merged =
                drive.exchange(device, own, () -> isActive(attempt));
        // Keep Store before connection in the lock order; network work never holds either lock.
        synchronized (store) {
            connection.commitIfCurrent(
                    attempt,
                    () -> {
                        if (enabled()) store.mergeSyncProgress(merged, device);
                    });
        }
    }

    private boolean isActive(long attempt) {
        return connection.isCurrent(attempt) && enabled();
    }

    private static DriveProgressTransport drive(AuthorizationResult result) throws IOException {
        if (result.hasResolution()
                || !result.getGrantedScopes().contains(DriveProgressTransport.SCOPE))
            throw new IOException("Google authorization required");
        return new DriveProgressTransport(result.getAccessToken());
    }
}
