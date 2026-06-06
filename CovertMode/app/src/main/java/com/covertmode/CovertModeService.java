package com.covertmode;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.util.Log;

/**
 * Umbrella foreground service that keeps the process alive while Covert Mode
 * is active.  It starts {@link TrackingService} and ensures the process is not
 * killed by the system.
 */
public class CovertModeService extends Service {

    private static final String TAG = "CovertModeService";
    private static final String CHANNEL_ID = "covert_mode_channel";
    private static final int NOTIFICATION_ID = 1001;

    @Override
    public void onCreate() {
        super.onCreate();
        Log.i(TAG, "CovertModeService created");
        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.i(TAG, "onStartCommand");

        // Ensure the tracking service is running.
        Intent trackingIntent = new Intent(this, TrackingService.class);
        startForegroundService(trackingIntent);

        // Restart automatically if the process is killed.
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        Log.i(TAG, "CovertModeService destroyed");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Notification helpers
    // ─────────────────────────────────────────────────────────────────────────

    private void createNotificationChannel() {
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_MIN);
        channel.setSound(null, null);
        channel.enableVibration(false);
        channel.setShowBadge(false);

        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        return new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.notification_title))
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setOngoing(true)
                .setSilent(true)
                .build();
    }
}
