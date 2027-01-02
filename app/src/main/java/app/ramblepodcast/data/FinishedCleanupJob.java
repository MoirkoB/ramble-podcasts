package app.ramblepodcast.data;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Local storage maintenance; no network or separate listening-history sync is required. */
public final class FinishedCleanupJob extends JobService {
    private static final int ID = 47;
    private AtomicBoolean current;

    static void configure(Context context, Store store) {
        try {
            JobScheduler scheduler = context.getSystemService(JobScheduler.class);
            if (scheduler == null) return;
            if (!store.autoDelete()) {
                scheduler.cancel(ID);
                return;
            }
            if (!JobSchedules.matchesService(
                    scheduler.getPendingJob(ID), context, FinishedCleanupJob.class)) {
                scheduler.schedule(
                        new JobInfo.Builder(
                                        ID, new ComponentName(context, FinishedCleanupJob.class))
                                .setPeriodic(TimeUnit.HOURS.toMillis(2))
                                .setPersisted(true)
                                .build());
            }
        } catch (RuntimeException ignored) {
            // Foreground startup and progress updates still request local cleanup.
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        Store store = Store.get(this);
        if (!store.autoDelete()) return false;
        AtomicBoolean token = new AtomicBoolean(true);
        current = token;
        store.cleanupFinishedDownloads(
                token::get,
                () -> {
                    if (token.getAndSet(false)) {
                        new Handler(getMainLooper())
                                .post(
                                        () -> {
                                            if (current != token) return;
                                            current = null;
                                            jobFinished(params, false);
                                        });
                    }
                });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        if (current != null) current.set(false);
        current = null;
        return true;
    }
}
