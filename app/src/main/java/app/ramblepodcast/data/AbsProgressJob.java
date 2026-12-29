package app.ramblepodcast.data;

import android.app.job.*;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Flush offline listening changes as soon as Android has a network, independent of Wi-Fi downloads.
 */
public final class AbsProgressJob extends JobService {
    private static final int ID = 46;
    private AtomicBoolean current;

    static synchronized void schedule(Context context) {
        try {
            JobScheduler jobs = context.getSystemService(JobScheduler.class);
            if (jobs == null
                    || JobSchedules.matchesService(
                            jobs.getPendingJob(ID), context, AbsProgressJob.class)) return;
            jobs.schedule(
                    new JobInfo.Builder(ID, new ComponentName(context, AbsProgressJob.class))
                            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                            .setPersisted(true)
                            .setBackoffCriteria(30_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                            .build());
        } catch (RuntimeException ignored) {
            // The durable marker is still retried at foreground refresh and on playback.
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        AtomicBoolean token = new AtomicBoolean(true);
        current = token;
        Store store = Store.get(this);
        new Thread(
                        () -> {
                            boolean retry = false;
                            try {
                                retry = store.finishAbsProgress(token::get);
                            } finally {
                                if (token.getAndSet(false)) {
                                    boolean again = retry;
                                    new Handler(getMainLooper())
                                            .post(
                                                    () -> {
                                                        if (current != token) return;
                                                        current = null;
                                                        jobFinished(params, again);
                                                        if (!again) store.rescheduleAbsProgress();
                                                    });
                                }
                            }
                        },
                        "ramble-audiobook-progress")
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
