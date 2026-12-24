package app.ramblepodcast.data;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import java.util.concurrent.atomic.AtomicBoolean;

/** Let Android schedule redirect recovery under the download network settings. */
public final class DownloadRedirectJob extends JobService {
    private static final int ID = 42;
    private AtomicBoolean current;

    static synchronized boolean schedule(Context context, boolean wifiOnly) {
        try {
            JobScheduler scheduler = context.getSystemService(JobScheduler.class);
            if (scheduler == null) return false;
            int network = wifiOnly ? JobInfo.NETWORK_TYPE_UNMETERED : JobInfo.NETWORK_TYPE_ANY;
            JobInfo previous = scheduler.getPendingJob(ID);
            return JobSchedules.matchesService(previous, context, DownloadRedirectJob.class)
                            && previous.getNetworkType() == network
                    || scheduler.schedule(
                                    new JobInfo.Builder(
                                                    ID,
                                                    new ComponentName(
                                                            context, DownloadRedirectJob.class))
                                            .setRequiredNetworkType(network)
                                            .setPersisted(true)
                                            .build())
                            == JobScheduler.RESULT_SUCCESS;
        } catch (RuntimeException ignored) {
            return false;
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
                                retry = store.finishRedirects(token::get);
                            } finally {
                                if (token.getAndSet(false)) {
                                    // Scheduling is serialized with producers on the main thread.
                                    boolean reschedule = retry;
                                    new android.os.Handler(getMainLooper())
                                            .post(
                                                    () -> {
                                                        if (current != token) return;
                                                        current = null;
                                                        jobFinished(params, reschedule);
                                                        if (!reschedule)
                                                            store.rescheduleRedirects();
                                                    });
                                }
                            }
                        },
                        "podcast-download-redirects")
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
