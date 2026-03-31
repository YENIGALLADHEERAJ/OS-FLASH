package com.covertmode;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.location.Location;
import android.os.Build;
import android.os.IBinder;
import android.os.Looper;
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
 * The update interval is determined by {@link BatteryAdaptiveController} so that battery
 * usage scales back automatically when the device is low on charge.
 */
public class TrackingService extends Service {

    private static final String TAG               = "TrackingService";
    private static final String CHANNEL_ID        = "tracking_channel";
    private static final int    NOTIFICATION_ID   = 1001;

    private FusedLocationProviderClient fusedLocationClient;
    private LocationCallback            locationCallback;
    private BatteryAdaptiveController   batteryController;

    // -------------------------------------------------------------------------
    // Service lifecycle
    // -------------------------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        batteryController     = new BatteryAdaptiveController(this);
        fusedLocationClient   = LocationServices.getFusedLocationProviderClient(this);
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
        Notification notification = buildNotification();
        startForeground(NOTIFICATION_ID, notification);

        // Ask BatteryAdaptiveController for the appropriate update interval.
        long intervalMs = batteryController.getLocationIntervalMs();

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
            Log.d(TAG, "Location updates requested with interval=" + intervalMs + "ms");
        } catch (SecurityException e) {
            Log.e(TAG, "Location permission not granted", e);
            stopSelf();
        }

        // If the service is killed, restart it without re-delivering the intent.
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        fusedLocationClient.removeLocationUpdates(locationCallback);
        Log.d(TAG, "Location updates removed");
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void handleLocation(Location location) {
        Log.d(TAG, "Location update: lat=" + location.getLatitude()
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
