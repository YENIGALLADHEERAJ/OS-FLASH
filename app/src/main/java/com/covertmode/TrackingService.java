package com.covertmode;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.database.ContentObserver;
import android.location.Location;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;

/**
 * Foreground service that requests location updates through FusedLocationProviderClient.
 *
 * The update interval is determined by {@link BatteryAdaptiveController} so that
 * battery usage scales back automatically when the device is low on charge.
 *
 * A {@link ContentObserver} watches {@code Settings.Global.device_provisioned}; when
 * the value changes to "0" (factory reset initiated) it fires a synchronous final
 * location ping tagged with {@code "trigger":"factory_reset"} before cleaning up.
 *
 * {@link #onDestroy()} always sends a synchronous final ping (tagged
 * {@code "trigger":"service_destroyed"}) to capture the last known position before
 * the service is killed for any reason.
 */
public class TrackingService extends Service {

    private static final String TAG             = "TrackingService";
    private static final String CHANNEL_ID      = "tracking_channel";
    private static final int    NOTIFICATION_ID = 1001;

    private FusedLocationProviderClient fusedLocationClient;
    private LocationCallback            locationCallback;
    private BatteryAdaptiveController   batteryController;
    private ContentObserver             provisioningObserver;

    /** Stores the most-recently received fix so onDestroy() can send a final ping. */
    private volatile Location lastKnownLocation;

    // -------------------------------------------------------------------------
    // Service lifecycle
    // -------------------------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        batteryController   = new BatteryAdaptiveController(this);
        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this);
        createNotificationChannel();

        locationCallback = new LocationCallback() {
            @Override
            public void onLocationResult(@NonNull LocationResult locationResult) {
                for (Location location : locationResult.getLocations()) {
                    handleLocation(location);
                }
            }
        };
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Promote to foreground so the OS does not kill this service.
        startForeground(NOTIFICATION_ID, buildNotification());

        // Request location updates at the battery-adaptive interval.
        long intervalMs = batteryController.getLocationIntervalMs();
        if (intervalMs != Long.MAX_VALUE) {
            LocationRequest locationRequest = new LocationRequest.Builder(
                    Priority.PRIORITY_HIGH_ACCURACY, intervalMs)
                    .setMinUpdateIntervalMillis(intervalMs / 2)
                    .setWaitForAccurateLocation(false)
                    .build();
            try {
                fusedLocationClient.requestLocationUpdates(
                        locationRequest,
                        locationCallback,
                        Looper.getMainLooper());
                Log.d(TAG, "Location updates started; interval=" + intervalMs + "ms");
            } catch (SecurityException e) {
                Log.e(TAG, "Location permission not granted", e);
                stopSelf();
                return START_NOT_STICKY;
            }
        } else {
            Log.w(TAG, "Battery critical — GPS paused");
        }

        // Watch for factory reset (device_provisioned → "0").
        registerProvisioningObserver();

        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();

        // Unregister the factory-reset observer.
        if (provisioningObserver != null) {
            getContentResolver().unregisterContentObserver(provisioningObserver);
            provisioningObserver = null;
        }

        // Stop regular location updates.
        fusedLocationClient.removeLocationUpdates(locationCallback);

        // Send a final synchronous ping so the server records the last position
        // regardless of why the service is stopping.
        if (lastKnownLocation != null) {
            LocationTransmitter transmitter = new LocationTransmitter(this);
            transmitter.sendLocation(lastKnownLocation, "service_destroyed");
            Log.d(TAG, "Final ping sent on service destroy");
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // -------------------------------------------------------------------------
    // Factory-reset detection
    // -------------------------------------------------------------------------

    private void registerProvisioningObserver() {
        provisioningObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
            @Override
            public void onChange(boolean selfChange) {
                String value = Settings.Global.getString(
                        getContentResolver(), "device_provisioned");
                if ("0".equals(value)) {
                    Log.w(TAG, "Factory reset detected — sending final location ping");
                    if (lastKnownLocation != null) {
                        // Synchronous: must complete before the process is killed.
                        LocationTransmitter transmitter = new LocationTransmitter(TrackingService.this);
                        transmitter.sendLocation(lastKnownLocation, "factory_reset");
                    }
                    // Mark CovertMode as inactive so the AOSP service knows to clean up.
                    CovertModeManager.setCovertModeActive(TrackingService.this, false);
                }
            }
        };
        getContentResolver().registerContentObserver(
                Settings.Global.getUriFor("device_provisioned"),
                false,
                provisioningObserver);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void handleLocation(Location location) {
        lastKnownLocation = location;
        Log.d(TAG, "Location: lat=" + location.getLatitude()
                + " lon=" + location.getLongitude());
        LocationTransmitter transmitter = new LocationTransmitter(this);
        // Run on a background thread to avoid blocking the main looper.
        new Thread(() -> transmitter.send(location)).start();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Tracking Service",
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Background location tracking");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification() {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Tracking active")
                .setContentText("Location updates are running in the background.")
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }
}
