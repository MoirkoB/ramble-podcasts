package app.ramblepodcast.data;

import android.app.job.*;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;

import java.util.concurrent.atomic.AtomicBoolean;

/** The OS keeps pending book transfers alive across app/process restarts and network changes. */
public final class AbsDownloadJob extends JobService {
    private static final int ID = 45;
    private AtomicBoolean current;

    static synchronized boolean schedule(Context context, boolean wifiOnly) {
        try {
            JobScheduler scheduler = context.getSystemService(JobScheduler.class);
            if (scheduler == null) return false;
            int network = wifiOnly ? JobInfo.NETWORK_TYPE_UNMETERED : JobInfo.NETWORK_TYPE_ANY;
            JobInfo previous = scheduler.getPendingJob(ID);
            return JobSchedules.matchesService(previous, context, AbsDownloadJob.class)
                            && previous.getNetworkType() == network
                    || scheduler.schedule(
                                    new JobInfo.Builder(
                                                    ID,
                                                    new ComponentName(
                                                            context, AbsDownloadJob.class))
                                            .setRequiredNetworkType(network)
                                            .setPersisted(true)
                                            .setBackoffCriteria(
                                                    30_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                                            .build())
                            == JobScheduler.RESULT_SUCCESS;
        } catch (RuntimeException failure) {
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
                                retry = store.finishAbsDownloads(token::get);
                            } finally {
                                if (token.getAndSet(false)) {
                                    boolean again = retry;
                                    new Handler(getMainLooper())
                                            .post(
                                                    () -> {
                                                        if (current != token) return;
                                                        current = null;
                                                        jobFinished(params, again);
                                                        if (!again) store.rescheduleAbsDownloads();
                                                    });
                                }
                            }
                        },
                        "ramble-audiobook-download")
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
