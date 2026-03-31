/*
 * AOSP PATCH FILE
 * ---------------
 * Repo location : aosp-patches/CovertModeManagerBridge.java
 * AOSP target   : frameworks/base/services/core/java/com/android/server/covert/CovertModeManager.java
 *
 * To apply: copy this file to the AOSP target path above (renaming it to
 * CovertModeManager.java) and add the necessary import in PowerManagerService.java
 * (see aosp-patches/PowerManagerService.patch).
 *
 * This class uses only AOSP-available platform APIs — no app-layer imports.
 */
package com.android.server.covert;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.PowerManager;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Log;

/**
 * System-server-side manager for CovertMode.
 *
 * <p>Reads activation state from the device owner's (user 0) private
 * SharedPreferences and performs the low-level interception steps required
 * when a covert shutdown is detected.
 *
 * <p>All methods are safe to call from the system_server process context.
 */
public class CovertModeManager {

    private static final String TAG              = "CovertModeManager";
    private static final String APP_PACKAGE      = "com.covertmode";
    private static final String PREFS_NAME       = "covert_prefs_protected";
    private static final String KEY_ACTIVE       = "covert_mode_active";
    private static final String ACTION_ACTIVATED = "com.covertmode.ACTION_COVERT_ACTIVATED";
    private static final String WAKE_LOCK_TAG    = "CovertMode:Tracking";

    private CovertModeManager() {}

    /**
     * Returns true when CovertMode is active for the device owner (user 0).
     *
     * <p>Reads the preference file {@value #PREFS_NAME} from the app package
     * {@value #APP_PACKAGE} via a package-scoped context for user 0.
     *
     * @param context a valid system-server Context (e.g. mContext in PowerManagerService)
     */
    public static boolean isCovertModeActive(Context context) {
        try {
            Context appContext = context.createPackageContextAsUser(
                    APP_PACKAGE,
                    Context.CONTEXT_IGNORE_SECURITY,
                    UserHandle.of(UserHandle.USER_SYSTEM));
            SharedPreferences prefs =
                    appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            boolean active = prefs.getBoolean(KEY_ACTIVE, false);
            Log.d(TAG, "isCovertModeActive=" + active);
            return active;
        } catch (Exception e) {
            Log.e(TAG, "Failed to read CovertMode state; defaulting to false", e);
            return false;
        }
    }

    /**
     * Performs the covert-mode interception sequence when a shutdown is
     * detected while CovertMode is active.
     *
     * <p>Steps:
     * <ol>
     *   <li>Broadcasts {@value #ACTION_ACTIVATED} so the app layer can begin
     *       a final location ping.</li>
     *   <li>Sets screen brightness to 0 so the display appears off.</li>
     *   <li>Mutes {@link AudioManager#STREAM_MUSIC}, {@link AudioManager#STREAM_RING},
     *       {@link AudioManager#STREAM_NOTIFICATION}, and {@link AudioManager#STREAM_ALARM}
     *       so the device appears powered down.</li>
     *   <li>Acquires a {@link PowerManager#PARTIAL_WAKE_LOCK} tagged
     *       {@value #WAKE_LOCK_TAG} so the CPU continues running in the background.</li>
     * </ol>
     *
     * @param context a valid system-server Context
     */
    public static void interceptShutdown(Context context) {
        Log.w(TAG, "interceptShutdown() called — CovertMode is active");

        // 1. Notify the app layer so it can start a final location transmission.
        try {
            Intent activatedIntent = new Intent(ACTION_ACTIVATED);
            activatedIntent.setPackage(APP_PACKAGE);
            context.sendBroadcast(activatedIntent);
        } catch (Exception e) {
            Log.e(TAG, "Failed to send activation broadcast", e);
        }

        // 2. Set screen brightness to 0 — device appears off to an observer.
        try {
            Settings.System.putInt(
                    context.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS,
                    0);
        } catch (Exception e) {
            Log.e(TAG, "Failed to set screen brightness", e);
        }

        // 3. Mute all audible streams so the device behaves as if powered down.
        try {
            AudioManager audio =
                    (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
            if (audio != null) {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                        AudioManager.ADJUST_MUTE, 0);
                audio.adjustStreamVolume(AudioManager.STREAM_RING,
                        AudioManager.ADJUST_MUTE, 0);
                audio.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION,
                        AudioManager.ADJUST_MUTE, 0);
                audio.adjustStreamVolume(AudioManager.STREAM_ALARM,
                        AudioManager.ADJUST_MUTE, 0);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to mute audio streams", e);
        }

        // 4. Acquire a PARTIAL_WAKE_LOCK so the CPU stays awake for tracking.
        try {
            PowerManager pm =
                    (PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                PowerManager.WakeLock wakeLock =
                        pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG);
                // Acquire without timeout — the app layer is responsible for release.
                wakeLock.acquire();
                Log.d(TAG, "PARTIAL_WAKE_LOCK acquired: " + WAKE_LOCK_TAG);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to acquire wake lock", e);
        }
    }
}
