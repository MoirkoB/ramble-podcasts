package app.ramblepodcast.data;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import java.util.concurrent.atomic.AtomicBoolean;

public final class ScanJob extends JobService {
    private static final int ID = 40;
    private AtomicBoolean active;

    public static void configure(Context c) {
        JobScheduler scheduler = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        Store store = Store.get(c);
        if (store.activeSubscriptionCount() == 0 || !store.autoScan()) {
            scheduler.cancel(ID);
            return;
        }
        if (JobSchedules.matchesService(scheduler.getPendingJob(ID), c, ScanJob.class)) return;
        scheduler.schedule(
                new JobInfo.Builder(ID, new ComponentName(c, ScanJob.class))
                        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                        .setPersisted(true)
                        .setPeriodic(2 * 60 * 60 * 1000L)
                        .build());
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        AtomicBoolean token = new AtomicBoolean(true);
        active = token;
        Store store = Store.get(this);
        if (!store.autoScan() || store.activeSubscriptionCount() == 0) {
            active = null;
            return false;
        }
        store.refresh(
                () -> {
                    if (token.getAndSet(false)) jobFinished(params, false);
                });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        if (active != null) active.set(false);
        return true;
    }
}
