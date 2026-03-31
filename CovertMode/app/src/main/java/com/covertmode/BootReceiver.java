package com.covertmode;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Restarts {@link TrackingService} after the device boots.
 *
 * <p>The receiver checks whether Covert Mode was active before the reboot and,
 * if so, starts {@link TrackingService} as a foreground service.  A timestamp
 * is recorded in SharedPreferences for diagnostic purposes.
 */
public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "BootReceiver";
    private static final String PREF_FILE = "covert_boot_log";
    private static final String PREF_LAST_BOOT = "last_boot_timestamp";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }

        logBootEvent(context);

        if (CovertModeManager.isCovertModeActive(context)) {
            Log.i(TAG, "Covert Mode active after boot – starting TrackingService");
            Intent trackingIntent = new Intent(context, TrackingService.class);
            context.startForegroundService(trackingIntent);
        } else {
            Log.d(TAG, "Covert Mode not active – nothing to do on boot");
        }
    }

    private void logBootEvent(Context context) {
        long now = System.currentTimeMillis();
        context.getApplicationContext()
               .getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
               .edit()
               .putLong(PREF_LAST_BOOT, now)
               .apply();
        Log.d(TAG, "Boot event recorded");
    }
}
