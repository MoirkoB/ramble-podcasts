package app.ramblepodcast.data;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Re-register jobs after an in-place upgrade, even if the user opens Android Auto first. */
public final class AppUpgradeReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) return;
        Context app = context.getApplicationContext();
        PendingResult result = goAsync();
        new Thread(
                        () -> {
                            try {
                                JobSchedules.restore(app);
                            } finally {
                                result.finish();
                            }
                        },
                        "ramble-upgrade-jobs")
                .start();
    }
}
