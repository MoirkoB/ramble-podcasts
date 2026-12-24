package app.ramblepodcast.data;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Keep potentially large document-provider transfers out of the download broadcast's time limit.
 */
public final class DownloadPlacementJob extends JobService {
    private static final int ID = 41;
    private AtomicBoolean current;

    static synchronized void schedule(Context context) {
        try {
            JobScheduler scheduler = context.getSystemService(JobScheduler.class);
            if (scheduler != null
                    && !JobSchedules.matchesService(
                            scheduler.getPendingJob(ID), context, DownloadPlacementJob.class)) {
                scheduler.schedule(
                        new JobInfo.Builder(
                                        ID, new ComponentName(context, DownloadPlacementJob.class))
                                .setMinimumLatency(0)
                                .setPersisted(true)
                                .build());
            }
        } catch (RuntimeException ignored) {
            // Moving is optional: the original DownloadManager file remains playable.
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        AtomicBoolean token = new AtomicBoolean(true);
        current = token;
        Store store = Store.get(this);
        new Thread(
                        () -> {
                            try {
                                store.finishPlacements(token::get);
                            } finally {
                                if (token.getAndSet(false)) {
                                    jobFinished(params, false);
                                    store.reschedulePlacementIfReady();
                                }
                            }
                        },
                        "podcast-download-placement")
                .start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        if (current != null) current.set(false);
        return true;
    }
}
