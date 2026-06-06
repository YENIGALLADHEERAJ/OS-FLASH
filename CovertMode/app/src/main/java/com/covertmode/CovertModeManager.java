package com.covertmode;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.PowerManager;
import android.util.Log;

/**
 * Central manager for CovertMode state.
 *
 * <p>This class is referenced both by the companion Android app and by the
 * patched AOSP {@code PowerManagerService} (via the AOSP-side mirror class at
 * {@code com.android.server.covert.CovertModeManager}).  Keep the public API
 * stable.
 */
public final class CovertModeManager {

    private static final String TAG = "CovertModeManager";

    /** SharedPreferences file name – stored in MODE_PRIVATE on app context. */
    private static final String PROTECTED_PREF_FILE = "covert_prefs_protected";

    /** Key for the boolean covert-mode flag. */
    private static final String PREF_COVERT_ACTIVE = "covert_mode_active";

    /** Key for the ISO-8601 activation timestamp. */
    private static final String PREF_ACTIVATED_AT = "covert_mode_activated_at";

    /** Wake-lock tag kept in sync with the AOSP patch. */
    public static final String WAKE_LOCK_TAG = "CovertMode:Tracking";

    /** Broadcast action sent when a shutdown is intercepted. */
    public static final String ACTION_COVERT_ACTIVATED = "com.covertmode.ACTION_COVERT_ACTIVATED";

    /** Singleton wake-lock reference so it can be released on demand. */
    private static PowerManager.WakeLock sWakeLock;

    // Private constructor – utility class.
    private CovertModeManager() {}

    // ─────────────────────────────────────────────────────────────────────────
    // Public API
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Returns {@code true} when Covert Mode is currently enabled.
     *
     * @param context Any valid {@link Context}; application context is used internally.
     */
    public static boolean isCovertModeActive(Context context) {
        return prefs(context).getBoolean(PREF_COVERT_ACTIVE, false);
    }

    /**
     * Enables or disables Covert Mode and starts/stops the companion services.
     *
     * <p>This method <strong>must only be called after successful owner
     * authentication</strong> (see {@link com.covertmode.ui.AuthDialogFragment}).
     *
     * @param context  Any valid {@link Context}.
     * @param active   {@code true} to activate, {@code false} to deactivate.
     */
    public static void setCovertModeActive(Context context, boolean active) {
        Context appCtx = context.getApplicationContext();
        SharedPreferences.Editor editor = prefs(appCtx).edit();
        editor.putBoolean(PREF_COVERT_ACTIVE, active);

        if (active) {
            editor.putString(PREF_ACTIVATED_AT, currentIso8601());
            editor.apply();

            // Start the umbrella service which in turn starts TrackingService.
            Intent svc = new Intent(appCtx, CovertModeService.class);
            appCtx.startForegroundService(svc);
            Log.i(TAG, "Covert Mode activated");
        } else {
            editor.remove(PREF_ACTIVATED_AT);
            editor.apply();

            // Stop both services gracefully.
            appCtx.stopService(new Intent(appCtx, CovertModeService.class));
            appCtx.stopService(new Intent(appCtx, TrackingService.class));

            // Release wake lock if held.
            releaseWakeLock();
            Log.i(TAG, "Covert Mode deactivated");
        }
    }

    /**
     * Returns the ISO-8601 timestamp at which Covert Mode was last activated,
     * or an empty string if it has never been activated.
     *
     * @param context Any valid {@link Context}.
     */
    public static String getActivatedAt(Context context) {
        return prefs(context).getString(PREF_ACTIVATED_AT, "");
    }

    /**
     * Called by the patched {@code PowerManagerService.simulatePowerOff()} to
     * intercept a shutdown.
     *
     * <ol>
     *   <li>Blanks the screen (brightness → 0).</li>
     *   <li>Mutes all audio streams.</li>
     *   <li>Acquires a {@link PowerManager#PARTIAL_WAKE_LOCK} so the CPU stays
     *       alive.</li>
     *   <li>Broadcasts {@link #ACTION_COVERT_ACTIVATED} so
     *       {@link ShutdownInterceptReceiver} can (re-)start
     *       {@link TrackingService}.</li>
     * </ol>
     *
     * @param context Any valid {@link Context}.
     */
    public static void interceptShutdown(Context context) {
        Context appCtx = context.getApplicationContext();

        // 1. Blank the screen.
        setScreenBrightnessToZero(appCtx);

        // 2. Mute all audio streams.
        muteAllStreams(appCtx);

        // 3. Acquire wake lock.
        acquireWakeLock(appCtx);

        // 4. Notify the app layer.
        Intent broadcast = new Intent(ACTION_COVERT_ACTIVATED);
        broadcast.setPackage("com.covertmode");
        appCtx.sendBroadcast(broadcast);

        Log.i(TAG, "Shutdown intercepted – simulating power-off");
    }

    /**
     * Mutes all recognised {@link AudioManager} streams.
     *
     * @param context Any valid {@link Context}.
     */
    public static void muteAllStreams(Context context) {
        AudioManager am = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            Log.w(TAG, "AudioManager unavailable – cannot mute streams");
            return;
        }
        int[] streams = {
            AudioManager.STREAM_ALARM,
            AudioManager.STREAM_MUSIC,
            AudioManager.STREAM_NOTIFICATION,
            AudioManager.STREAM_RING,
            AudioManager.STREAM_SYSTEM,
            AudioManager.STREAM_VOICE_CALL
        };
        for (int stream : streams) {
            try {
                am.setStreamVolume(stream, 0, 0);
            } catch (Exception e) {
                Log.e(TAG, "Failed to mute stream " + stream, e);
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Private helpers
    // ─────────────────────────────────────────────────────────────────────────

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                      .getSharedPreferences(PROTECTED_PREF_FILE, Context.MODE_PRIVATE);
    }

    private static void setScreenBrightnessToZero(Context context) {
        try {
            android.provider.Settings.System.putInt(
                    context.getContentResolver(),
                    android.provider.Settings.System.SCREEN_BRIGHTNESS,
                    0);
        } catch (Exception e) {
            Log.e(TAG, "Failed to set screen brightness to 0", e);
        }
    }

    private static synchronized void acquireWakeLock(Context context) {
        if (sWakeLock != null && sWakeLock.isHeld()) {
            return; // already held
        }
        PowerManager pm = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        if (pm == null) {
            Log.e(TAG, "PowerManager unavailable – cannot acquire wake lock");
            return;
        }
        sWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG);
        sWakeLock.setReferenceCounted(false);
        sWakeLock.acquire();
        Log.i(TAG, "Wake lock acquired: " + WAKE_LOCK_TAG);
    }

    /**
     * Releases the wake lock acquired by {@link #acquireWakeLock(Context)}.
     */
    public static synchronized void releaseWakeLock() {
        if (sWakeLock != null && sWakeLock.isHeld()) {
            sWakeLock.release();
            Log.i(TAG, "Wake lock released");
        }
        sWakeLock = null;
    }

    /**
     * Returns {@code true} if the internal wake lock is currently held.
     */
    public static synchronized boolean isWakeLockHeld() {
        return sWakeLock != null && sWakeLock.isHeld();
    }

    private static String currentIso8601() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ",
                java.util.Locale.US)
                .format(new java.util.Date());
    }
}
