package app.singleshow.podcast;
import android.app.DownloadManager;
import android.content.*;
public final class DownloadFinished extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent intent) {
        if(DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction()))
            Store.get(c).downloadChanged(intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID,-1));
    }
}
