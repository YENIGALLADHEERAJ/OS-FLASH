package com.covertmode;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.location.Location;
import android.os.BatteryManager;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Foreground service that performs silent GPS tracking while the device is in
 * Covert Mode.  The service is deliberately disguised as a generic system
 * service via its notification.
 *
 * <p>The service adapts its tracking interval to the current battery tier
 * (see {@link BatteryAdaptiveController}).
 */
public class TrackingService extends Service
        implements BatteryAdaptiveController.TierChangeListener {

    private static final String TAG = "TrackingService";

    /** Notification channel ID – kept inconspicuous. */
    private static final String CHANNEL_ID = "sys_service_channel";

    /** Notification ID must differ from {@link CovertModeService}. */
    private static final int NOTIFICATION_ID = 1002;

    private FusedLocationProviderClient mFusedClient;
    private LocationCallback mLocationCallback;
    private BatteryAdaptiveController mBatteryController;
    private BleBeaconManager mBleBeaconManager;
    private LocationTransmitter mTransmitter;
    private ExecutorService mExecutor;
    private Location mLastLocation;

    // ─────────────────────────────────────────────────────────────────────────
    // Lifecycle
    // ─────────────────────────────────────────────────────────────────────────

    @Override
    public void onCreate() {
        super.onCreate();
        Log.i(TAG, "TrackingService created");

        mExecutor = Executors.newSingleThreadExecutor();
        mTransmitter = new LocationTransmitter(this);
        mFusedClient = LocationServices.getFusedLocationProviderClient(this);
        mBleBeaconManager = new BleBeaconManager(this);
        mBatteryController = new BatteryAdaptiveController(this, this);

        createNotificationChannel();
        startForeground(NOTIFICATION_ID, buildNotification());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.i(TAG, "onStartCommand");

        mBatteryController.start();
        startLocationUpdates(mBatteryController.getCurrentIntervalMs());
        mBleBeaconManager.startBeacon();

        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        Log.i(TAG, "TrackingService destroying");

        // Transmit a final ping synchronously before stopping.
        if (mLastLocation != null) {
            transmitFinal(mLastLocation);
        }

        stopLocationUpdates();
        mBleBeaconManager.stopBeacon();
        mBatteryController.stop();
        CovertModeManager.releaseWakeLock();
        mExecutor.shutdownNow();

        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // TierChangeListener
    // ─────────────────────────────────────────────────────────────────────────

    @Override
    public void onTierChanged(BatteryAdaptiveController.Tier newTier) {
        Log.i(TAG, "Battery tier changed to " + newTier);

        stopLocationUpdates();

        if (BatteryAdaptiveController.isGpsActive(newTier)) {
            startLocationUpdates(BatteryAdaptiveController.getGpsIntervalMs(newTier));
        }

        if (newTier == BatteryAdaptiveController.Tier.CRITICAL) {
            // Final snapshot already transmitted via LocationCallback;
            // graceful shutdown.
            stopSelf();
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Location helpers
    // ─────────────────────────────────────────────────────────────────────────

    @SuppressLint("MissingPermission")
    private void startLocationUpdates(long intervalMs) {
        if (intervalMs == Long.MAX_VALUE) {
            // GPS suspended for this tier.
            return;
        }

        LocationRequest request = new LocationRequest.Builder(
                Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
                .setMinUpdateIntervalMillis(intervalMs / 2)
                .build();

        mLocationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(LocationResult result) {
                if (result == null) return;
                Location loc = result.getLastLocation();
                if (loc == null) return;
                mLastLocation = loc;
                onNewLocation(loc);
            }
        };

        try {
            mFusedClient.requestLocationUpdates(request, mLocationCallback,
                    Looper.getMainLooper());
        } catch (Exception e) {
            Log.e(TAG, "Failed to request location updates", e);
        }
    }

    private void stopLocationUpdates() {
        if (mLocationCallback != null) {
            try {
                mFusedClient.removeLocationUpdates(mLocationCallback);
            } catch (Exception e) {
                Log.e(TAG, "Failed to remove location updates", e);
            }
            mLocationCallback = null;
        }
    }

    private void onNewLocation(Location location) {
        int battery = getBatteryPercent();
        BatteryAdaptiveController.Tier tier = mBatteryController.getCurrentTier();
        mExecutor.execute(() -> mTransmitter.sendLocation(location, battery, tier));
    }

    private void transmitFinal(Location location) {
        int battery = getBatteryPercent();
        BatteryAdaptiveController.Tier tier = mBatteryController.getCurrentTier();
        // Synchronous – called from onDestroy.
        mTransmitter.sendLocation(location, battery, tier);
    }

    private int getBatteryPercent() {
        Intent batteryStatus = registerReceiver(null,
                new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (batteryStatus == null) return 50;
        int level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        return (scale > 0) ? (int) ((level / (float) scale) * 100) : 50;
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
        channel.setDescription("");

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
                .setTicker(null)
                .build();
    }
}
