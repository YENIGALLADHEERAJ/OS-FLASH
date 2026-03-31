package com.covertmode;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * App-layer state manager for CovertMode.
 *
 * Stores the covert-mode active flag in private SharedPreferences so that
 * both the app and the AOSP-side {@code com.android.server.covert.CovertModeManager}
 * (which reads a separate, protected preferences file) can coordinate state.
 */
public class CovertModeManager {

    private static final String PREFS_NAME = "covert_prefs";
    private static final String KEY_ACTIVE = "covert_mode_active";

    private CovertModeManager() {}

    /**
     * Persists the covert-mode activation state.
     *
     * @param context any valid Context
     * @param active  true to enable CovertMode, false to disable
     */
    public static void setCovertModeActive(Context context, boolean active) {
        context.getApplicationContext()
               .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
               .edit()
               .putBoolean(KEY_ACTIVE, active)
               .apply();
    }

    /**
     * Returns true when CovertMode is currently active.
     * Defaults to false if the preference has never been written.
     *
     * @param context any valid Context
     */
    public static boolean isCovertModeActive(Context context) {
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_ACTIVE, false);
    }
}
