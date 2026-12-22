package app.singleshow.podcast;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import java.util.concurrent.TimeUnit;

public final class ListeningSyncJob extends JobService {
    private static final int ID = 44;
    private JobParameters current;

    static void configure(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        if (!ListeningSync.get(context).enabled()) {
            scheduler.cancel(ID);
            return;
        }
        if (scheduler.getPendingJob(ID) == null)
            scheduler.schedule(
                    new JobInfo.Builder(ID, new ComponentName(context, ListeningSyncJob.class))
                            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                            .setPeriodic(TimeUnit.DAYS.toMillis(1))
                            .setPersisted(true)
                            .build());
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        ListeningSync sync = ListeningSync.get(this);
        if (!sync.enabled()) return false;
        current = params;
        sync.kick(
                () -> {
                    if (current == params) {
                        current = null;
                        jobFinished(params, false);
                    }
                });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        if (current == params) current = null;
        return true;
    }
}
