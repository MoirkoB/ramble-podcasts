package app.ramblepodcast.data.backup;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;
import android.util.AtomicFile;

import app.ramblepodcast.data.JobSchedules;
import app.ramblepodcast.data.Store;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;

/** Only writes to a backup document explicitly created by the user in the system picker. */
public final class AutomaticBackup {
    static final int JOB_ID = 43;
    private static final String FILE = "target", DAYS = "days", LAST = "last", FAILED = "failed";
    private static final int MODES =
            Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
    private static final Object WRITE_LOCK = new Object();
    private final Context app;
    private final ContentResolver resolver;
    private final SharedPreferences preferences;

    public void addListener(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.registerOnSharedPreferenceChangeListener(listener);
    }

    public void removeListener(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.unregisterOnSharedPreferenceChangeListener(listener);
    }

    public AutomaticBackup(Context context) {
        app = context.getApplicationContext();
        resolver = app.getContentResolver();
        preferences = app.getSharedPreferences("automatic_backup", Context.MODE_PRIVATE);
    }

    public Uri target() {
        String value = preferences.getString(FILE, null);
        return value == null ? null : Uri.parse(value);
    }

    public int days() {
        return preferences.getInt(DAYS, 0);
    }

    public long lastBackup() {
        return preferences.getLong(LAST, 0);
    }

    public boolean failed() {
        return preferences.getBoolean(FAILED, false);
    }

    public static boolean isDrive(Uri uri) {
        if (uri == null) return false;
        String authority = uri.getAuthority();
        return authority != null
                && (authority.equals("com.google.android.apps.docs")
                        || authority.startsWith("com.google.android.apps.docs."));
    }

    private static boolean isLocalDocument(Uri uri) {
        return "com.android.externalstorage.documents".equals(uri.getAuthority())
                || "com.android.providers.downloads.documents".equals(uri.getAuthority());
    }

    boolean hasGrant(Uri uri) {
        if (uri == null) return false;
        for (UriPermission permission : resolver.getPersistedUriPermissions()) {
            if (uri.equals(permission.getUri())
                    && permission.isReadPermission()
                    && permission.isWritePermission()) return true;
        }
        return false;
    }

    // Returns false if Android only gave this provider a one-time grant. The initial backup
    // is still usable in that case, but it is never registered for unattended writes.
    public boolean select(Uri uri, Store store) throws IOException {
        if (!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()))
            throw new IOException("Invalid backup file");
        synchronized (WRITE_LOCK) {
            Uri previous = target();
            boolean retain;
            try {
                resolver.takePersistableUriPermission(uri, MODES);
                retain = hasGrant(uri);
            } catch (SecurityException unavailable) {
                retain = false;
            }
            try {
                write(uri, store, new CancellationSignal(), retain);
            } catch (IOException | RuntimeException failure) {
                if (!uri.equals(previous)) release(uri);
                throw failure;
            }
            if (!retain) return false;
            preferences
                    .edit()
                    .putString(FILE, uri.toString())
                    .putLong(LAST, System.currentTimeMillis())
                    .putBoolean(FAILED, false)
                    .apply();
            if (previous != null && !previous.equals(uri)) release(previous);
            return true;
        }
    }

    public void save(Store store, CancellationSignal cancellation, boolean periodic)
            throws IOException {
        synchronized (WRITE_LOCK) {
            cancellation.throwIfCanceled();
            Uri uri = target();
            if (periodic && days() == 0) return;
            try {
                if (!hasGrant(uri)) throw new IOException("Backup file access expired");
                write(uri, store, cancellation, true);
                if (Objects.equals(uri, target()))
                    preferences
                            .edit()
                            .putLong(LAST, System.currentTimeMillis())
                            .putBoolean(FAILED, false)
                            .apply();
            } catch (OperationCanceledException ignored) {
                throw ignored;
            } catch (IOException | RuntimeException failure) {
                if (!cancellation.isCanceled() && Objects.equals(uri, target()))
                    preferences.edit().putBoolean(FAILED, true).apply();
                throw failure;
            }
        }
    }

    private void write(Uri uri, Store store, CancellationSignal cancellation, boolean verify)
            throws IOException {
        byte[] backup = store.exportBackup();
        cancellation.throwIfCanceled();
        // Keep a complete copy on-device even if the provider truncates a remote document
        // and fails before it can commit the replacement.
        AtomicFile recovery = recovery();
        FileOutputStream pending = recovery.startWrite();
        try {
            pending.write(backup);
            recovery.finishWrite(pending);
        } catch (IOException | RuntimeException failure) {
            recovery.failWrite(pending);
            throw failure;
        }
        cancellation.throwIfCanceled();
        try (AssetFileDescriptor descriptor =
                resolver.openAssetFileDescriptor(uri, "wt", cancellation)) {
            if (descriptor == null) throw new IOException("Backup output unavailable");
            try (OutputStream output = descriptor.createOutputStream()) {
                output.write(backup);
            }
        }
        // A cloud provider may upload asynchronously after close and serve a stale revision.
        // Leave confirmation of cloud sync to the provider; verify local documents immediately.
        if (verify && isLocalDocument(uri)) {
            cancellation.throwIfCanceled();
            try (InputStream input = resolver.openInputStream(uri)) {
                if (input == null || !BackupSchedule.matches(input, backup))
                    throw new IOException("Backup did not read back");
            }
        }
    }

    public boolean hasRecovery() {
        return recovery().getBaseFile().isFile();
    }

    public void exportRecovery(Uri uri) throws IOException {
        synchronized (WRITE_LOCK) {
            try (InputStream in = recovery().openRead();
                    OutputStream out = resolver.openOutputStream(uri, "wt")) {
                if (out == null) throw new IOException("Backup output unavailable");
                byte[] chunk = new byte[8192];
                for (int n; (n = in.read(chunk)) != -1; ) out.write(chunk, 0, n);
            }
        }
    }

    private AtomicFile recovery() {
        return new AtomicFile(new File(app.getNoBackupFilesDir(), "ramble-backup-recovery.json"));
    }

    private void release(Uri uri) {
        try {
            resolver.releasePersistableUriPermission(uri, MODES);
        } catch (SecurityException ignored) {
            /* Already revoked. */
        }
    }

    public boolean configure(int days) {
        JobScheduler scheduler = app.getSystemService(JobScheduler.class);
        if (scheduler == null) return false;
        if (days == 0) {
            preferences.edit().putInt(DAYS, 0).apply();
            scheduler.cancel(JOB_ID);
            return true;
        }
        long interval = BackupSchedule.intervalMillis(days);
        Uri uri = target();
        if (interval == 0 || !hasGrant(uri)) return false;
        JobInfo previous = scheduler.getPendingJob(JOB_ID);
        // Require an available network for external document providers, including Drive.
        int network = isLocalDocument(uri) ? JobInfo.NETWORK_TYPE_NONE : JobInfo.NETWORK_TYPE_ANY;
        if (!JobSchedules.matchesService(previous, app, BackupJob.class)
                || previous.getIntervalMillis() != interval
                || previous.getNetworkType() != network) {
            JobInfo job =
                    new JobInfo.Builder(JOB_ID, new ComponentName(app, BackupJob.class))
                            .setPersisted(true)
                            .setPeriodic(interval)
                            .setRequiredNetworkType(network)
                            .build();
            if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) return false;
        }
        preferences.edit().putInt(DAYS, days).apply();
        return true;
    }
}
