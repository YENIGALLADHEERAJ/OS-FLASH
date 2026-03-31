package com.covertmode;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.util.Log;

/**
 * Tracks battery level and adapts GPS/BLE tracking intervals accordingly.
 *
 * <p>Three active tiers plus a critical tier define the tracking behaviour:
 * <ul>
 *   <li><b>TIER_1</b> (battery &gt; 50 %): GPS every 30 s, network ping every
 *       2 min, BLE on. (~4 % drain/hr)</li>
 *   <li><b>TIER_2</b> (battery 20–50 %): GPS every 90 s, network ping every
 *       5 min, BLE on. (~1.5 % drain/hr)</li>
 *   <li><b>TIER_3</b> (battery &lt; 20 %): GPS suspended, BLE beacon only.
 *       (~0.6 % drain/hr)</li>
 *   <li><b>CRITICAL</b> (battery &lt; 5 %): Single final GPS snapshot, then
 *       graceful shutdown.</li>
 * </ul>
 */
public class BatteryAdaptiveController {

    private static final String TAG = "BatteryAdaptiveCtrl";

    /** Battery tiers that control tracking behaviour. */
    public enum Tier { TIER_1, TIER_2, TIER_3, CRITICAL }

    /** Callback fired whenever the battery tier changes. */
    public interface TierChangeListener {
        /**
         * Called on the main thread when the current tier changes.
         *
         * @param newTier The newly active {@link Tier}.
         */
        void onTierChanged(Tier newTier);
    }

    private final Context mContext;
    private final TierChangeListener mListener;
    private Tier mCurrentTier = Tier.TIER_1;
    private BroadcastReceiver mBatteryReceiver;

    public BatteryAdaptiveController(Context context, TierChangeListener listener) {
        mContext = context.getApplicationContext();
        mListener = listener;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Lifecycle
    // ─────────────────────────────────────────────────────────────────────────

    /** Registers the battery receiver and sets the initial tier. */
    public void start() {
        // Determine the initial tier from a sticky broadcast.
        Intent batteryStatus = mContext.registerReceiver(null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (batteryStatus != null) {
            int level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            int pct = (scale > 0) ? (int) ((level / (float) scale) * 100) : 100;
            mCurrentTier = getCurrentTier(pct);
        }

        mBatteryReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent intent) {
                int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                if (scale <= 0) return;
                int pct = (int) ((level / (float) scale) * 100);
                Tier newTier = getCurrentTier(pct);
                if (newTier != mCurrentTier) {
                    Log.i(TAG, "Tier changed: " + mCurrentTier + " → " + newTier
                            + " (battery=" + pct + "%)");
                    mCurrentTier = newTier;
                    if (mListener != null) {
                        mListener.onTierChanged(newTier);
                    }
                }
            }
        };

        mContext.registerReceiver(mBatteryReceiver,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        Log.i(TAG, "BatteryAdaptiveController started, initial tier=" + mCurrentTier);
    }

    /** Unregisters the battery receiver. */
    public void stop() {
        if (mBatteryReceiver != null) {
            try {
                mContext.unregisterReceiver(mBatteryReceiver);
            } catch (Exception e) {
                Log.e(TAG, "Error unregistering battery receiver", e);
            }
            mBatteryReceiver = null;
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Tier queries
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Returns the current {@link Tier} based on the supplied battery percentage.
     *
     * @param batteryPercent Battery level 0–100.
     */
    public static Tier getCurrentTier(int batteryPercent) {
        if (batteryPercent < 5) return Tier.CRITICAL;
        if (batteryPercent < 20) return Tier.TIER_3;
        if (batteryPercent <= 50) return Tier.TIER_2;
        return Tier.TIER_1;
    }

    /**
     * Returns the GPS update interval in milliseconds for the given tier.
     * Returns {@link Long#MAX_VALUE} when GPS should be suspended.
     *
     * @param tier The active {@link Tier}.
     */
    public static long getGpsIntervalMs(Tier tier) {
        switch (tier) {
            case TIER_1:   return 30_000L;
            case TIER_2:   return 90_000L;
            case TIER_3:   // fall-through
            case CRITICAL: return Long.MAX_VALUE; // GPS suspended
            default:       return 30_000L;
        }
    }

    /**
     * Returns the network ping interval in milliseconds for the given tier.
     *
     * @param tier The active {@link Tier}.
     */
    public static long getNetworkIntervalMs(Tier tier) {
        switch (tier) {
            case TIER_1:   return 120_000L;
            case TIER_2:   return 300_000L;
            default:       return Long.MAX_VALUE;
        }
    }

    /**
     * Returns {@code true} if BLE advertising should be active for the given tier.
     *
     * @param tier The active {@link Tier}.
     */
    public static boolean isBleActive(Tier tier) {
        return tier != Tier.CRITICAL;
    }

    /**
     * Returns {@code true} if GPS should be active for the given tier.
     *
     * @param tier The active {@link Tier}.
     */
    public static boolean isGpsActive(Tier tier) {
        return tier == Tier.TIER_1 || tier == Tier.TIER_2;
    }

    /** Returns the currently active {@link Tier}. */
    public Tier getCurrentTier() {
        return mCurrentTier;
    }

    /** Returns the GPS interval for the currently active tier. */
    public long getCurrentIntervalMs() {
        return getGpsIntervalMs(mCurrentTier);
    }
}
