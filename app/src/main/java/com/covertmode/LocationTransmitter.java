package com.covertmode;

import android.content.Context;
import android.location.Location;
import android.telephony.SmsManager;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Sends a location update to a remote server via an HTTP POST request.
 *
 * Retry policy: up to 3 attempts with exponential back-off (1 s, 2 s, 4 s).
 * If all HTTP attempts fail the location is transmitted as a plain-text SMS to
 * {@link #SMS_FALLBACK_NUMBER} as a last resort.
 */
public class LocationTransmitter {

    private static final String TAG               = "LocationTransmitter";
    private static final String ENDPOINT_URL      = "https://example.com/api/location";
    private static final String SMS_FALLBACK_NUMBER = "+10000000000";
    private static final int    MAX_ATTEMPTS      = 3;
    private static final MediaType JSON_MEDIA_TYPE =
            MediaType.get("application/json; charset=utf-8");

    private final Context context;
    private final OkHttpClient httpClient;

    public LocationTransmitter(Context context) {
        this.context = context.getApplicationContext();
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .build();
    }

    /**
     * Attempt to POST the location to the server.  Falls back to SMS if every
     * HTTP attempt fails.  This method blocks the calling thread; call it from
     * a background thread or executor.
     */
    public void send(Location location) {
        sendLocation(location, null);
    }

    /**
     * Sends a location update synchronously with an optional trigger label
     * (e.g. "factory_reset", "service_destroyed").  Uses a single OkHttp
     * {@code execute()} call with no retry so it completes quickly for
     * time-critical situations such as onDestroy or a factory-reset event.
     *
     * This method blocks the calling thread — always invoke from a background
     * thread or from a context where blocking is acceptable (e.g. onDestroy).
     *
     * @param location the current device location
     * @param trigger  optional label included in the JSON payload, or null
     */
    public void sendLocation(Location location, String trigger) {
        String payload = buildPayload(location, trigger);
        if (payload == null) {
            Log.e(TAG, "Failed to build JSON payload");
            return;
        }

        // For triggered (urgent) pings, attempt once without retry.
        if (trigger != null) {
            boolean ok = postHttp(payload);
            Log.d(TAG, "Triggered ping (" + trigger + ") result: " + (ok ? "sent" : "failed"));
            if (!ok) {
                sendSmsFallback(location);
            }
            return;
        }

        // Standard send: up to MAX_ATTEMPTS with exponential back-off.
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            Log.d(TAG, "HTTP attempt " + attempt + "/" + MAX_ATTEMPTS);
            boolean success = postHttp(payload);
            if (success) {
                Log.d(TAG, "Location sent successfully on attempt " + attempt);
                return;
            }
            if (attempt < MAX_ATTEMPTS) {
                long backoffMs = (long) Math.pow(2, attempt - 1) * 1000L; // 1s, 2s, 4s
                Log.w(TAG, "Attempt " + attempt + " failed; retrying in " + backoffMs + "ms");
                try {
                    Thread.sleep(backoffMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    Log.e(TAG, "Retry interrupted", ie);
                    return;
                }
            }
        }

        // All HTTP attempts exhausted — fall back to SMS.
        Log.w(TAG, "All HTTP attempts failed; falling back to SMS");
        sendSmsFallback(location);
    }

    // -------------------------------------------------------------------------
    // HTTP
    // -------------------------------------------------------------------------

    private boolean postHttp(String jsonPayload) {
        RequestBody body    = RequestBody.create(jsonPayload, JSON_MEDIA_TYPE);
        Request     request = new Request.Builder()
                .url(ENDPOINT_URL)
                .post(body)
                .build();

        try (Response response = httpClient.newCall(request).execute()) {
            if (response.isSuccessful()) {
                return true;
            }
            Log.w(TAG, "Server returned HTTP " + response.code());
            return false;
        } catch (IOException e) {
            Log.e(TAG, "HTTP POST failed", e);
            return false;
        }
    }

    // -------------------------------------------------------------------------
    // SMS fallback
    // -------------------------------------------------------------------------

    private void sendSmsFallback(Location location) {
        String text = "LOC lat=" + location.getLatitude()
                + " lon=" + location.getLongitude()
                + " acc=" + location.getAccuracy()
                + " t=" + location.getTime();
        try {
            SmsManager smsManager = SmsManager.getDefault();
            smsManager.sendTextMessage(SMS_FALLBACK_NUMBER, null, text, null, null);
            Log.d(TAG, "SMS fallback sent to " + SMS_FALLBACK_NUMBER);
        } catch (Exception e) {
            Log.e(TAG, "SMS fallback failed", e);
        }
    }

    // -------------------------------------------------------------------------
    // Payload builder
    // -------------------------------------------------------------------------

    private String buildPayload(Location location, String trigger) {
        try {
            JSONObject json = new JSONObject();
            json.put("latitude",  location.getLatitude());
            json.put("longitude", location.getLongitude());
            json.put("accuracy",  location.getAccuracy());
            json.put("altitude",  location.getAltitude());
            json.put("speed",     location.getSpeed());
            json.put("timestamp", location.getTime());
            if (trigger != null) {
                json.put("trigger", trigger);
            }
            return json.toString();
        } catch (JSONException e) {
            Log.e(TAG, "JSON build error", e);
            return null;
        }
    }
}
