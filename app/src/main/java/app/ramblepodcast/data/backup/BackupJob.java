package app.ramblepodcast.data.backup;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.os.CancellationSignal;
import android.os.Handler;

import app.ramblepodcast.data.Store;

import java.io.IOException;

public final class BackupJob extends JobService {
    private CancellationSignal current;

    @Override
    public boolean onStartJob(JobParameters params) {
        AutomaticBackup backup = new AutomaticBackup(this);
        if (backup.days() == 0 || backup.target() == null) return false;
        CancellationSignal signal = new CancellationSignal();
        current = signal;
        Handler handler = new Handler(getMainLooper());
        new Thread(
                        () -> {
                            try {
                                backup.save(Store.get(this), signal, true);
                            } catch (IOException | RuntimeException ignored) {
                                // In-app status and the local recovery copy remain available.
                            } finally {
                                handler.post(
                                        () -> {
                                            if (current != signal) return;
                                            current = null;
                                            jobFinished(params, false);
                                        });
                            }
                        },
                        "ramble-backup")
                .start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        CancellationSignal signal = current;
        current = null;
        if (signal != null) signal.cancel();
        return true;
    }
}
