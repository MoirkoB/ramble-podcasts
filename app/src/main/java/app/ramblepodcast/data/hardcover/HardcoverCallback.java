package app.ramblepodcast.data.hardcover;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ProgressBar;

import app.ramblepodcast.MainActivity;

/** Only the exact OAuth redirect with a valid one-use PKCE state is accepted. */
public final class HardcoverCallback extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        FrameLayout layout = new FrameLayout(this);
        ProgressBar progress = new ProgressBar(this);
        FrameLayout.LayoutParams params =
                new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER);
        layout.addView(progress, params);
        setContentView(layout);
        Uri uri = getIntent().getData();
        new Thread(
                        () -> {
                            HardcoverSync.get(this).finishAuthorization(uri);
                            runOnUiThread(
                                    () -> {
                                        if (isFinishing() || isDestroyed()) return;
                                        startActivity(
                                                new Intent(this, MainActivity.class)
                                                        .addFlags(
                                                                Intent.FLAG_ACTIVITY_NEW_TASK
                                                                        | Intent
                                                                                .FLAG_ACTIVITY_CLEAR_TOP
                                                                        | Intent
                                                                                .FLAG_ACTIVITY_SINGLE_TOP));
                                        finish();
                                    });
                        },
                        "ramble-hardcover-auth")
                .start();
    }
}
