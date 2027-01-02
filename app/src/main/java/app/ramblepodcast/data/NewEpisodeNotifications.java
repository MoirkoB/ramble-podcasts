package app.ramblepodcast.data;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;

import app.ramblepodcast.MainActivity;
import app.ramblepodcast.R;

import java.util.ArrayList;
import java.util.List;

/** One alert for each scan, folded into the existing alert until it is dismissed. */
public final class NewEpisodeNotifications {
    public static final String CHANNEL = "new_episodes";
    public static final String OPEN_LIBRARY = "app.ramblepodcast.OPEN_NEW_EPISODES";
    private static final int ID = 41;
    private static final int MAX_LINES = 6;
    private static final String COUNT = "ramble.count", LINES = "ramble.lines";

    private NewEpisodeNotifications() {}

    public static void configure(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel =
                new NotificationChannel(
                        CHANNEL, "New episodes", NotificationManager.IMPORTANCE_DEFAULT);
        channel.setDescription("New podcast episodes found during feed checks");
        manager.createNotificationChannel(channel);
    }

    public static boolean allowed(Context context) {
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) return false;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        return manager.areNotificationsEnabled()
                && (channel == null
                        || channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    public static void cancel(Context context) {
        context.getSystemService(NotificationManager.class).cancel(ID);
    }

    // Only keep what fits in a notification. Counts include entries beyond the preview.
    static final class Batch {
        int count;
        String singleTitle = "", singleShow = "";
        final ArrayList<String> lines = new ArrayList<>();

        void add(String show, String title) {
            String safeShow = preview(show, "Podcast", 100);
            String safeTitle = preview(title, "New episode", 180);
            if (count == 0) {
                singleTitle = safeTitle;
                singleShow = safeShow;
            }
            if (count < Integer.MAX_VALUE) count++;
            if (lines.size() < MAX_LINES) lines.add(safeShow + " · " + safeTitle);
        }

        void appendPrevious(int previousCount, List<String> previousLines) {
            if (previousCount <= 0 || count == 0) return;
            count = (int) Math.min(Integer.MAX_VALUE, (long) count + previousCount);
            if (previousLines != null)
                for (String line : previousLines) {
                    if (lines.size() >= MAX_LINES) break;
                    lines.add(preview(line, "New episode", 283));
                }
        }

        private static String preview(String value, String fallback, int limit) {
            String text = value == null ? "" : value.replaceAll("\\s+", " ").trim();
            if (text.isEmpty()) return fallback;
            if (text.length() <= limit) return text;
            int end = limit - 1;
            if (Character.isHighSurrogate(text.charAt(end - 1))) end--;
            return text.substring(0, end) + "…";
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    static void publish(Context context, Batch batch) {
        if (batch.count == 0) return;
        configure(context);
        if (!allowed(context)) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        try {
            // Preserve a previous undismissed batch, but never re-create dismissed alerts.
            for (StatusBarNotification active : manager.getActiveNotifications()) {
                if (active.getId() != ID || active.getTag() != null) continue;
                Bundle extras = active.getNotification().extras;
                batch.appendPrevious(extras.getInt(COUNT), extras.getStringArrayList(LINES));
                break;
            }
            Intent open =
                    new Intent(context, MainActivity.class)
                            .setAction(OPEN_LIBRARY)
                            .addFlags(
                                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                                            | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent content =
                    PendingIntent.getActivity(
                            context,
                            ID,
                            open,
                            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Bundle state = new Bundle();
            state.putInt(COUNT, batch.count);
            state.putStringArrayList(LINES, batch.lines);
            Notification.Builder alert =
                    new Notification.Builder(context, CHANNEL)
                            .setSmallIcon(R.drawable.ic_new_episode_notification)
                            .setContentIntent(content)
                            .setAutoCancel(true)
                            .setVisibility(Notification.VISIBILITY_PRIVATE)
                            .setCategory(Notification.CATEGORY_STATUS)
                            .setShowWhen(true)
                            .setWhen(System.currentTimeMillis())
                            .addExtras(state);
            if (batch.count == 1) {
                alert.setContentTitle(batch.singleTitle)
                        .setContentText(batch.singleShow)
                        .setSubText("New episode")
                        .setStyle(new Notification.BigTextStyle().bigText(batch.singleShow));
            } else {
                String heading = batch.count + " new episodes";
                Notification.InboxStyle inbox =
                        new Notification.InboxStyle().setBigContentTitle(heading);
                for (String line : batch.lines) inbox.addLine(line);
                if (batch.count > batch.lines.size())
                    inbox.setSummaryText("+" + (batch.count - batch.lines.size()) + " more");
                alert.setContentTitle(heading)
                        .setContentText(batch.lines.get(0))
                        .setNumber(batch.count)
                        .setStyle(inbox);
            }
            manager.notify(ID, alert.build());
        } catch (SecurityException ignored) {
            // Permission may have been revoked during a scan.
        }
    }
}
