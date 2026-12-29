package app.ramblepodcast.data;

import android.app.job.JobInfo;
import android.content.ComponentName;
import android.content.Context;

import app.ramblepodcast.data.backup.AutomaticBackup;
import app.ramblepodcast.data.sync.ListeningSyncJob;

/** Restore persisted jobs after an update changes their service class names. */
public final class JobSchedules {
    private JobSchedules() {}

    public static boolean matchesService(JobInfo job, Context context, Class<?> service) {
        return job != null && new ComponentName(context, service).equals(job.getService());
    }

    public static void restore(Context context) {
        // Initializing the catalog also restores pending download placements and redirects.
        Store store = Store.get(context);
        FinishedCleanupJob.configure(context, store);
        store.requestFinishedDownloadCleanup();
        ScanJob.configure(context);
        ListeningSyncJob.configure(context);
        AutomaticBackup backup = new AutomaticBackup(context);
        if (backup.days() > 0) backup.configure(backup.days());
    }
}
