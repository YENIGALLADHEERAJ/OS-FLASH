package com.covertmode;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;

/**
 * Returns an appropriate location-update interval and peripheral-activity flags
 * based on the current device battery level so that tracking scales back
 * automatically when charge is low.
 *
 * Tier thresholds:
 *   TIER_1   : battery > 50 %  → GPS 30 s, BLE active
 *   TIER_2   : battery > 20 %  → GPS 90 s, BLE active
 *   TIER_3   : battery >  5 %  → GPS paused (Long.MAX_VALUE), BLE active
 *   CRITICAL : battery ≤  5 %  → GPS paused, BLE disabled
 */
public class BatteryAdaptiveController {

    public enum Tier { TIER_1, TIER_2, TIER_3, CRITICAL }

    private static final long INTERVAL_TIER_1 = 30_000L;      // 30 s
    private static final long INTERVAL_TIER_2 = 90_000L;      // 90 s
    private static final long INTERVAL_PAUSED = Long.MAX_VALUE; // effectively disabled

    private final Context context;
    /** Package-private: allows unit tests to inject a fixed level (-1 = use real device). */
    int testBatteryLevel = -1;

    public BatteryAdaptiveController(Context context) {
        this.context = context.getApplicationContext();
    }

    // -------------------------------------------------------------------------
    // Public API
    // -------------------------------------------------------------------------

    /** Returns the battery tier for the current charge level. */
    public Tier getTier() {
        int level = getBatteryLevel();
        if (level > 50) return Tier.TIER_1;
        if (level > 20) return Tier.TIER_2;
        if (level >  5) return Tier.TIER_3;
        return Tier.CRITICAL;
    }

    /**
     * Returns the recommended LocationRequest interval in milliseconds.
     * Returns {@link Long#MAX_VALUE} when GPS should be paused to save power.
     */
    public long getLocationIntervalMs() {
        switch (getTier()) {
            case TIER_1: return INTERVAL_TIER_1;
            case TIER_2: return INTERVAL_TIER_2;
            default:     return INTERVAL_PAUSED; // TIER_3 and CRITICAL
        }
    }

    /**
     * Returns true when Bluetooth LE scanning should remain active.
     * Disabled at CRITICAL tier to preserve remaining charge.
     */
    public boolean isBleActive() {
        return getTier() != Tier.CRITICAL;
    }

    // -------------------------------------------------------------------------
    // Internal helpers
    // -------------------------------------------------------------------------

    private int getBatteryLevel() {
        if (testBatteryLevel >= 0) {
            return testBatteryLevel;
        }
        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        Intent batteryStatus = context.registerReceiver(null, filter);
        if (batteryStatus == null) return 50;
        int level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        if (level < 0 || scale <= 0) return 50;
        return (int) ((level / (float) scale) * 100);
    }
}
