package com.covertmode;

import android.content.Context;
import android.location.Location;
import android.telephony.SmsManager;
import android.util.Log;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Transmits encrypted location payloads to the CovertMode backend server.
 *
 * <p>Each transmission builds a JSON payload, encrypts it with
 * {@link KeystoreHelper}, and POSTs it via OkHttp.  On failure the client
 * retries up to three times with exponential back-off (1 s → 2 s → 4 s).
 * If all HTTP attempts fail an SMS is sent to the owner's phone as a fallback.
 *
 * <p><strong>Security note:</strong> latitude, longitude, and owner phone
 * number are never written to Logcat.
 */
public class LocationTransmitter {

    private static final String TAG = "LocationTransmitter";

    private static final MediaType JSON_TYPE =
            MediaType.parse("application/json; charset=utf-8");

    private static final int MAX_RETRIES = 3;

    /** Singleton OkHttp client – 30 s timeouts on all operations. */
    private static final OkHttpClient HTTP_CLIENT = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build();

    /** Stable session ID generated once per process lifetime. */
    private static final String SESSION_ID = UUID.randomUUID().toString();

    private final Context mContext;
    private final KeystoreHelper mKeystore;

    public LocationTransmitter(Context context) {
        mContext = context.getApplicationContext();
        mKeystore = new KeystoreHelper();
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Public API
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Builds, encrypts, and transmits a location update.
     *
     * <p>This method blocks the calling thread and must therefore be invoked
     * on a background thread (e.g. via {@link java.util.concurrent.ExecutorService}).
     *
     * @param location   The current {@link Location}.
     * @param battery    Battery percentage (0–100).
     * @param tier       The active {@link BatteryAdaptiveController.Tier}.
     */
    public void sendLocation(Location location, int battery,
                             BatteryAdaptiveController.Tier tier) {
        try {
            String payload = buildPayload(location, battery, tier);
            String encrypted = mKeystore.encrypt(payload);

            boolean sent = postWithRetry(encrypted);
            if (!sent) {
                Log.w(TAG, "All HTTP attempts failed – using SMS fallback");
                sendSmsFallback(location, battery);
            }
        } catch (Exception e) {
            Log.e(TAG, "sendLocation failed", e);
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Payload construction
    // ─────────────────────────────────────────────────────────────────────────

    private String buildPayload(Location location, int battery,
                                BatteryAdaptiveController.Tier tier)
            throws Exception {
        JSONObject obj = new JSONObject();
        obj.put("lat", location.getLatitude());
        obj.put("lng", location.getLongitude());
        obj.put("accuracy", location.getAccuracy());
        obj.put("battery", battery);
        obj.put("tier", tier.name());
        obj.put("timestamp_utc", System.currentTimeMillis());
        obj.put("session_id", SESSION_ID);
        obj.put("device_id", getDeviceId());
        return obj.toString();
    }

    // ─────────────────────────────────────────────────────────────────────────
    // HTTP
    // ─────────────────────────────────────────────────────────────────────────

    private boolean postWithRetry(String encryptedPayload) {
        String url = BuildConfig.SERVER_URL + "/api/location";

        JSONObject body = new JSONObject();
        try {
            body.put("payload", encryptedPayload);
        } catch (Exception e) {
            Log.e(TAG, "JSON body construction failed", e);
            return false;
        }

        long delayMs = 1000L;

        for (int attempt = 1; attempt <= MAX_RETRIES; attempt++) {
            try {
                RequestBody requestBody = RequestBody.create(
                        body.toString().getBytes(StandardCharsets.UTF_8), JSON_TYPE);
                Request request = new Request.Builder()
                        .url(url)
                        .post(requestBody)
                        .build();

                try (Response response = HTTP_CLIENT.newCall(request).execute()) {
                    if (response.isSuccessful()) {
                        Log.d(TAG, "Location transmitted (attempt " + attempt + ")");
                        return true;
                    }
                    Log.w(TAG, "HTTP " + response.code() + " on attempt " + attempt);
                }
            } catch (Exception e) {
                Log.e(TAG, "HTTP attempt " + attempt + " threw exception", e);
            }

            if (attempt < MAX_RETRIES) {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
                delayMs *= 2; // exponential back-off: 1 s → 2 s → 4 s
            }
        }
        return false;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // SMS fallback
    // ─────────────────────────────────────────────────────────────────────────

    private void sendSmsFallback(Location location, int battery) {
        // Coordinates are included in the SMS – this is intentional (owner
        // needs the data).  The phone number is read from BuildConfig and is
        // never logged.
        try {
            String msg = "CM|" + location.getLatitude()
                    + "," + location.getLongitude()
                    + "|bat=" + battery + "%"
                    + "|t=" + System.currentTimeMillis();

            SmsManager sms = SmsManager.getDefault();
            sms.sendTextMessage(BuildConfig.OWNER_PHONE, null, msg,
                    null, null);
            Log.i(TAG, "SMS fallback sent");
        } catch (Exception e) {
            Log.e(TAG, "SMS fallback failed", e);
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    @android.annotation.SuppressLint("HardwareIds")
    private String getDeviceId() {
        return android.provider.Settings.Secure.getString(
                mContext.getContentResolver(),
                android.provider.Settings.Secure.ANDROID_ID);
    }
}
