package app.ramblepodcast.data.hardcover;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;

import app.ramblepodcast.data.JobSchedules;

import java.util.concurrent.atomic.AtomicBoolean;

/** Coalesce rapid seek/listening changes; Android retries after the network returns. */
public final class HardcoverProgressJob extends JobService {
    private static final int ID = 52;
    private AtomicBoolean current;

    static synchronized void schedule(Context context) {
        try {
            JobScheduler scheduler = context.getSystemService(JobScheduler.class);
            if (scheduler == null
                    || JobSchedules.matchesService(
                            scheduler.getPendingJob(ID), context, HardcoverProgressJob.class))
                return;
            scheduler.schedule(
                    new JobInfo.Builder(ID, new ComponentName(context, HardcoverProgressJob.class))
                            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                            .setPersisted(true)
                            .setMinimumLatency(5000L)
                            .setBackoffCriteria(30_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                            .build());
        } catch (RuntimeException ignored) {
            /* Durable state remains; next resume reschedules. */
        }
    }

    static synchronized void cancel(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler != null) scheduler.cancel(ID);
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        AtomicBoolean token = new AtomicBoolean(true);
        current = token;
        HardcoverSync sync = HardcoverSync.get(this);
        new Thread(
                        () -> {
                            boolean retry = false;
                            try {
                                retry = sync.flush(token::get);
                            } finally {
                                if (token.getAndSet(false)) {
                                    boolean again = retry;
                                    new Handler(getMainLooper())
                                            .post(
                                                    () -> {
                                                        if (current != token) return;
                                                        current = null;
                                                        jobFinished(params, again);
                                                        if (!again) sync.reschedule();
                                                    });
                                }
                            }
                        },
                        "ramble-hardcover-progress")
                .start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        if (current != null) current.set(false);
        current = null;
        return true;
    }
}
