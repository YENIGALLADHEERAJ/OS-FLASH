package com.covertmode;

import android.content.DialogInterface;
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
import androidx.appcompat.app.AlertDialog;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.DialogFragment;

import java.util.concurrent.Executor;

/**
 * A {@link DialogFragment} that presents biometric authentication (fingerprint /
 * face) to the user.  If the device does not support biometrics, or if the user
 * chooses "Use PIN", a numeric PIN dialog is shown as a fallback.
 *
 * Implement {@link AuthCallback} to receive the authentication result.
 */
public class AuthDialogFragment extends DialogFragment {

    private static final String TAG        = "AuthDialogFragment";
    private static final String CORRECT_PIN = "1234"; // Replace with secure storage lookup

    /** Callback interface for the host activity / fragment. */
    public interface AuthCallback {
        void onAuthSuccess();
        void onAuthFailure(String reason);
    }

    private AuthCallback authCallback;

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
    public void onAttach(@NonNull android.content.Context context) {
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
    // Fragment lifecycle — launch biometric prompt immediately
    // -------------------------------------------------------------------------

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        // No custom layout; the biometric / PIN dialogs are shown programmatically.
        return null;
    }

    @Override
    public void onResume() {
        super.onResume();
        // Hide the DialogFragment's own (empty) window — only the system prompt is shown.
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
                            // User pressed the negative ("Use PIN") button.
                            showPinFallback();
                        } else {
                            notifyFailure(errString.toString());
                            dismissAllowingStateLoss();
                        }
                    }

                    @Override
                    public void onAuthenticationFailed() {
                        super.onAuthenticationFailed();
                        Log.w(TAG, "Biometric authentication failed (not recognized)");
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

        EditText pinInput = new EditText(requireContext());
        pinInput.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        pinInput.setHint("Enter PIN");

        new AlertDialog.Builder(requireContext())
                .setTitle("Enter PIN")
                .setMessage("Biometric authentication is unavailable. Please enter your PIN.")
                .setView(pinInput)
                .setPositiveButton("Confirm", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String enteredPin = pinInput.getText().toString().trim();
                        if (CORRECT_PIN.equals(enteredPin)) {
                            Log.d(TAG, "PIN authentication succeeded");
                            notifySuccess();
                            dismissAllowingStateLoss();
                        } else {
                            Log.w(TAG, "Incorrect PIN entered");
                            Toast.makeText(getContext(),
                                    "Incorrect PIN. Please try again.",
                                    Toast.LENGTH_SHORT).show();
                            // Re-show the PIN dialog to allow another attempt.
                            showPinFallback();
                        }
                    }
                })
                .setNegativeButton("Cancel", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        notifyFailure("User cancelled PIN entry");
                        dismissAllowingStateLoss();
                    }
                })
                .setCancelable(false)
                .show();
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void notifySuccess() {
        if (authCallback != null) {
            authCallback.onAuthSuccess();
        }
    }

    private void notifyFailure(String reason) {
        if (authCallback != null) {
            authCallback.onAuthFailure(reason);
        }
    }
}
