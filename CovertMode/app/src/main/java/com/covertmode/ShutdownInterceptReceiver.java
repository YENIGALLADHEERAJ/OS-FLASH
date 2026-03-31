package com.covertmode;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Receives the {@code com.covertmode.ACTION_COVERT_ACTIVATED} broadcast that
 * is sent by the patched {@code PowerManagerService} when a shutdown is
 * intercepted.
 *
 * <p>The receiver's job is to:
 * <ol>
 *   <li>Immediately start (or restart) {@link TrackingService}.</li>
 *   <li>Log the interception event with a timestamp.</li>
 *   <li>Verify that the wake lock is held and re-acquire it if necessary.</li>
 * </ol>
 */
public class ShutdownInterceptReceiver extends BroadcastReceiver {

    private static final String TAG = "ShutdownInterceptRcvr";
    private static final String PREF_FILE = "covert_intercept_log";
    private static final String PREF_LAST_INTERCEPT = "last_intercept_timestamp";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!CovertModeManager.ACTION_COVERT_ACTIVATED.equals(intent.getAction())) {
            return;
        }

        Log.i(TAG, "Shutdown intercept broadcast received – starting TrackingService");

        // Log the interception event.
        logInterceptEvent(context);

        // Verify / re-acquire the wake lock so the CPU stays alive.
        if (!CovertModeManager.isWakeLockHeld()) {
            Log.w(TAG, "Wake lock not held – re-acquiring via interceptShutdown");
            CovertModeManager.interceptShutdown(context);
        }

        // Start (or restart) the tracking service.
        Intent trackingIntent = new Intent(context, TrackingService.class);
        context.startForegroundService(trackingIntent);
    }

    private void logInterceptEvent(Context context) {
        long now = System.currentTimeMillis();
        context.getApplicationContext()
               .getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
               .edit()
               .putLong(PREF_LAST_INTERCEPT, now)
               .apply();
        Log.d(TAG, "Intercept event recorded at " + now);
    }
}
