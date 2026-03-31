package com.covertmode;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.DialogFragment;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.concurrent.Executor;

/**
 * A {@link DialogFragment} that presents biometric authentication (fingerprint /
 * face) to the user.  If the device does not support biometrics, or if the user
 * chooses "Use PIN", a numeric PIN dialog is shown as a fallback.
 *
 * The PIN is never stored in plain text: it is encrypted via {@link KeystoreHelper}
 * and persisted in private {@link SharedPreferences}.  On first launch (no PIN set)
 * the user is prompted to create one.
 *
 * Implement {@link AuthCallback} to receive the authentication result.
 */
public class AuthDialogFragment extends DialogFragment {

    private static final String TAG              = "AuthDialogFragment";
    private static final String PREFS_NAME       = "auth_prefs";
    private static final String KEY_ENC_PIN      = "encrypted_pin";
    private static final int    MAX_PIN_ATTEMPTS = 3;

    /** Callback interface for the host activity / fragment. */
    public interface AuthCallback {
        void onAuthSuccess();
        void onAuthFailure(String reason);
    }

    private AuthCallback authCallback;
    /** Held to allow dismissal before re-showing (avoids stacking dialogs). */
    private AlertDialog currentPinDialog;
    private int         pinAttempts = 0;

    // -------------------------------------------------------------------------
    // Factory
    // -------------------------------------------------------------------------

    public static AuthDialogFragment newInstance() {
        return new AuthDialogFragment();
    }

    // -------------------------------------------------------------------------
    // Attach / Detach
    // -------------------------------------------------------------------------

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        if (context instanceof AuthCallback) {
            authCallback = (AuthCallback) context;
        } else if (getParentFragment() instanceof AuthCallback) {
            authCallback = (AuthCallback) getParentFragment();
        } else {
            Log.w(TAG, "Host does not implement AuthCallback");
        }
    }

    @Override
    public void onDetach() {
        super.onDetach();
        authCallback = null;
    }

    // -------------------------------------------------------------------------
    // Fragment lifecycle
    // -------------------------------------------------------------------------

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return null; // biometric / PIN dialogs are shown programmatically
    }

    @Override
    public void onResume() {
        super.onResume();
        if (getDialog() != null && getDialog().getWindow() != null) {
            getDialog().getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        showBiometricPrompt();
    }

    // -------------------------------------------------------------------------
    // Biometric prompt
    // -------------------------------------------------------------------------

    private void showBiometricPrompt() {
        if (getContext() == null) return;

        BiometricManager biometricManager = BiometricManager.from(requireContext());
        int canAuthenticate = biometricManager.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG);

        if (canAuthenticate != BiometricManager.BIOMETRIC_SUCCESS) {
            Log.d(TAG, "Biometrics not available (code=" + canAuthenticate + "); showing PIN");
            showPinFallback();
            return;
        }

        Executor executor = ContextCompat.getMainExecutor(requireContext());

        BiometricPrompt.AuthenticationCallback callback =
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(
                            @NonNull BiometricPrompt.AuthenticationResult result) {
                        super.onAuthenticationSucceeded(result);
                        Log.d(TAG, "Biometric authentication succeeded");
                        notifySuccess();
                        dismissAllowingStateLoss();
                    }

                    @Override
                    public void onAuthenticationError(int errorCode,
                                                      @NonNull CharSequence errString) {
                        super.onAuthenticationError(errorCode, errString);
                        Log.w(TAG, "Biometric error " + errorCode + ": " + errString);
                        if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON
                                || errorCode == BiometricPrompt.ERROR_USER_CANCELED) {
                            showPinFallback();
                        } else {
                            notifyFailure(errString.toString());
                            dismissAllowingStateLoss();
                        }
                    }

                    @Override
                    public void onAuthenticationFailed() {
                        super.onAuthenticationFailed();
                        Toast.makeText(getContext(),
                                "Biometric not recognized. Try again.",
                                Toast.LENGTH_SHORT).show();
                    }
                };

        BiometricPrompt biometricPrompt =
                new BiometricPrompt(this, executor, callback);

        BiometricPrompt.PromptInfo promptInfo = new BiometricPrompt.PromptInfo.Builder()
                .setTitle("Authentication required")
                .setSubtitle("Confirm your identity to continue")
                .setNegativeButtonText("Use PIN")
                .build();

        biometricPrompt.authenticate(promptInfo);
    }

    // -------------------------------------------------------------------------
    // PIN fallback
    // -------------------------------------------------------------------------

    private void showPinFallback() {
        if (getContext() == null) return;

        // Dismiss any previously open PIN dialog to avoid stacking.
        if (currentPinDialog != null && currentPinDialog.isShowing()) {
            currentPinDialog.dismiss();
            currentPinDialog = null;
        }

        boolean pinAlreadySet = isPinSet(requireContext());
        String  dialogTitle   = pinAlreadySet ? "Enter PIN" : "Create PIN";
        String  dialogMsg     = pinAlreadySet
                ? "Biometric authentication is unavailable. Please enter your PIN."
                : "No PIN has been set. Please create a PIN to continue.";

        EditText pinInput = new EditText(requireContext());
        pinInput.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pinInput.setHint(pinAlreadySet ? "Enter PIN" : "New PIN");

        currentPinDialog = new AlertDialog.Builder(requireContext())
                .setTitle(dialogTitle)
                .setMessage(dialogMsg)
                .setView(pinInput)
                .setPositiveButton("Confirm", (dialog, which) -> {
                    String entered = pinInput.getText().toString().trim();
                    if (entered.isEmpty()) {
                        Toast.makeText(getContext(),
                                "PIN cannot be empty.", Toast.LENGTH_SHORT).show();
                        showPinFallback();
                        return;
                    }
                    if (!pinAlreadySet) {
                        if (storePin(requireContext(), entered)) {
                            Log.d(TAG, "PIN created and stored securely");
                            notifySuccess();
                            dismissAllowingStateLoss();
                        } else {
                            notifyFailure("Could not save PIN");
                            dismissAllowingStateLoss();
                        }
                    } else {
                        if (verifyPin(requireContext(), entered)) {
                            pinAttempts = 0;
                            notifySuccess();
                            dismissAllowingStateLoss();
                        } else {
                            pinAttempts++;
                            Log.w(TAG, "Incorrect PIN (attempt " + pinAttempts + ")");
                            if (pinAttempts >= MAX_PIN_ATTEMPTS) {
                                pinAttempts = 0;
                                notifyFailure("Too many incorrect PIN attempts");
                                dismissAllowingStateLoss();
                            } else {
                                Toast.makeText(getContext(),
                                        "Incorrect PIN. "
                                        + (MAX_PIN_ATTEMPTS - pinAttempts)
                                        + " attempt(s) left.",
                                        Toast.LENGTH_SHORT).show();
                                showPinFallback();
                            }
                        }
                    }
                })
                .setNegativeButton("Cancel", (dialog, which) -> {
                    notifyFailure("User cancelled PIN entry");
                    dismissAllowingStateLoss();
                })
                .setCancelable(false)
                .create();

        currentPinDialog.show();
    }

    // -------------------------------------------------------------------------
    // Secure PIN storage (backed by AndroidKeyStore via KeystoreHelper)
    // -------------------------------------------------------------------------

    private boolean isPinSet(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.contains(KEY_ENC_PIN);
    }

    private boolean storePin(Context ctx, String pin) {
        try {
            KeystoreHelper helper = new KeystoreHelper();
            String encPin = helper.encrypt(pin.getBytes(StandardCharsets.UTF_8));
            ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
               .edit().putString(KEY_ENC_PIN, encPin).apply();
            return true;
        } catch (GeneralSecurityException e) {
            Log.e(TAG, "Failed to encrypt PIN", e);
            return false;
        }
    }

    private boolean verifyPin(Context ctx, String entered) {
        try {
            SharedPreferences prefs  = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String            encPin = prefs.getString(KEY_ENC_PIN, null);
            if (encPin == null) return false;
            byte[] storedBytes = new KeystoreHelper().decrypt(encPin);
            return new String(storedBytes, StandardCharsets.UTF_8).equals(entered);
        } catch (GeneralSecurityException e) {
            Log.e(TAG, "Failed to decrypt PIN for verification", e);
            return false;
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void notifySuccess() {
        if (authCallback != null) authCallback.onAuthSuccess();
    }

    private void notifyFailure(String reason) {
        if (authCallback != null) authCallback.onAuthFailure(reason);
    }
}
