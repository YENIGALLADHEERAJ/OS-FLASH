package com.covertmode;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.ParcelUuid;
import android.util.Log;

import java.util.UUID;

/**
 * Manages BLE beacon advertisement for device tracking.
 *
 * <p>A fresh session UUID is generated on every {@link #startBeacon()} call so
 * that each activation produces a unique, non-correlatable beacon ID.  The
 * device name is not included in advertisement data to remain stealthy.
 *
 * <p>If Bluetooth is disabled when {@link #startBeacon()} is called the
 * manager registers a {@link BluetoothAdapter} state receiver and starts
 * advertising automatically when BT is turned on.
 */
public class BleBeaconManager {

    private static final String TAG = "BleBeaconManager";

    private final Context mContext;
    private BluetoothLeAdvertiser mAdvertiser;
    private AdvertiseCallback mAdvertiseCallback;
    private BroadcastReceiver mBtStateReceiver;
    private boolean mBeaconRequested;
    private UUID mSessionUuid;

    public BleBeaconManager(Context context) {
        mContext = context.getApplicationContext();
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Public API
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Starts BLE advertising.  If Bluetooth is currently off, advertising
     * begins automatically when BT is enabled.
     */
    public void startBeacon() {
        mBeaconRequested = true;
        mSessionUuid = UUID.randomUUID();
        Log.i(TAG, "startBeacon – session UUID generated");

        if (isBluetoothOn()) {
            advertise();
        } else {
            Log.i(TAG, "Bluetooth off – registering state receiver");
            registerBtStateReceiver();
        }
    }

    /**
     * Stops BLE advertising and unregisters any pending BT-state receiver.
     */
    public void stopBeacon() {
        mBeaconRequested = false;
        unregisterBtStateReceiver();

        if (mAdvertiser != null && mAdvertiseCallback != null) {
            try {
                mAdvertiser.stopAdvertising(mAdvertiseCallback);
                Log.i(TAG, "BLE advertising stopped");
            } catch (Exception e) {
                Log.e(TAG, "Error stopping BLE advertising", e);
            }
        }
        mAdvertiser = null;
        mAdvertiseCallback = null;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Advertising
    // ─────────────────────────────────────────────────────────────────────────

    private void advertise() {
        BluetoothManager bm = (BluetoothManager)
                mContext.getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm == null) {
            Log.e(TAG, "BluetoothManager unavailable");
            return;
        }
        BluetoothAdapter adapter = bm.getAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            Log.w(TAG, "Bluetooth adapter not ready");
            return;
        }

        mAdvertiser = adapter.getBluetoothLeAdvertiser();
        if (mAdvertiser == null) {
            Log.e(TAG, "BluetoothLeAdvertiser unavailable on this device");
            return;
        }

        AdvertiseSettings settings = new AdvertiseSettings.Builder()
                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_LOW)
                .setConnectable(false)
                .setTimeout(0) // indefinite
                .build();

        AdvertiseData data = new AdvertiseData.Builder()
                .addServiceUuid(new ParcelUuid(mSessionUuid))
                .setIncludeDeviceName(false) // stealth
                .setIncludeTxPowerLevel(false)
                .build();

        mAdvertiseCallback = new AdvertiseCallback() {
            @Override
            public void onStartSuccess(AdvertiseSettings settingsInEffect) {
                Log.i(TAG, "BLE advertising started");
            }

            @Override
            public void onStartFailure(int errorCode) {
                Log.e(TAG, "BLE advertising failed, error code=" + errorCode);
            }
        };

        try {
            mAdvertiser.startAdvertising(settings, data, mAdvertiseCallback);
        } catch (Exception e) {
            Log.e(TAG, "Exception starting BLE advertising", e);
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // BT state receiver
    // ─────────────────────────────────────────────────────────────────────────

    private void registerBtStateReceiver() {
        if (mBtStateReceiver != null) return;

        mBtStateReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int state = intent.getIntExtra(
                        BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
                if (state == BluetoothAdapter.STATE_ON && mBeaconRequested) {
                    Log.i(TAG, "Bluetooth turned on – starting BLE advertising");
                    advertise();
                    unregisterBtStateReceiver();
                }
            }
        };

        mContext.registerReceiver(mBtStateReceiver,
                new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED));
    }

    private void unregisterBtStateReceiver() {
        if (mBtStateReceiver != null) {
            try {
                mContext.unregisterReceiver(mBtStateReceiver);
            } catch (Exception e) {
                Log.e(TAG, "Error unregistering BT state receiver", e);
            }
            mBtStateReceiver = null;
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private boolean isBluetoothOn() {
        BluetoothManager bm = (BluetoothManager)
                mContext.getSystemService(Context.BLUETOOTH_SERVICE);
        if (bm == null) return false;
        BluetoothAdapter adapter = bm.getAdapter();
        return adapter != null && adapter.isEnabled();
    }
}
