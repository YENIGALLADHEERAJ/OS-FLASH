package com.covertmode;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;

/**
 * Returns an appropriate location-update interval (in milliseconds) based on
 * the current device battery level so that tracking is less aggressive when
 * the battery is low.
 *
 * Thresholds:
 *   battery > 50 %  → 10 s  (high-frequency)
 *   battery > 20 %  → 30 s  (medium-frequency)
 *   battery ≤ 20 %  → 60 s  (power-saving)
 */
public class BatteryAdaptiveController {

    private static final long INTERVAL_HIGH_MS   = 10_000L;  // 10 s
    private static final long INTERVAL_MEDIUM_MS = 30_000L;  // 30 s
    private static final long INTERVAL_LOW_MS    = 60_000L;  // 60 s

    private final Context context;

    public BatteryAdaptiveController(Context context) {
        this.context = context.getApplicationContext();
    }

    /**
     * Returns the recommended location-update interval in milliseconds.
     */
    public long getLocationIntervalMs() {
        int level = getBatteryLevel();
        if (level > 50) {
            return INTERVAL_HIGH_MS;
        } else if (level > 20) {
            return INTERVAL_MEDIUM_MS;
        } else {
            return INTERVAL_LOW_MS;
        }
    }

    /**
     * Returns the battery level as a percentage (0–100), or 50 if unknown.
     */
    private int getBatteryLevel() {
        IntentFilter iFilter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        Intent batteryStatus = context.registerReceiver(null, iFilter);
        if (batteryStatus == null) {
            return 50;
        }
        int level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level < 0 || scale <= 0) {
            return 50;
        }
        return (int) ((level / (float) scale) * 100);
    }
}
