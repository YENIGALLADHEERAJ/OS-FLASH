package com.covertmode.ui;

import android.os.Bundle;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.DialogFragment;

import com.covertmode.R;

import java.util.concurrent.Executor;

/**
 * Authentication dialog that uses the {@link BiometricPrompt} API.
 *
 * <p>Falls back to PIN/pattern/password if biometric hardware is unavailable.
 * The host activity or fragment must implement {@link AuthCallback} and set it
 * via {@link #setAuthCallback(AuthCallback)}.
 */
public class AuthDialogFragment extends DialogFragment {

    private static final String TAG = "AuthDialogFragment";
    private static final String ARG_ACTIVATING = "activating";

    /** Callback interface for authentication results. */
    public interface AuthCallback {
        /**
         * Called when authentication succeeds.
         *
         * @param activating {@code true} if the user intended to enable Covert
         *                   Mode; {@code false} if they intended to disable it.
         */
        void onAuthSuccess(boolean activating);

        /** Called when authentication fails or is cancelled. */
        void onAuthFailed();
    }

    private AuthCallback mCallback;
    private BiometricPrompt mBiometricPrompt;

    // ─────────────────────────────────────────────────────────────────────────
    // Factory
    // ─────────────────────────────────────────────────────────────────────────

    /**
     * Creates a new {@link AuthDialogFragment}.
     *
     * @param activating {@code true} if the intent is to enable Covert Mode.
     */
    public static AuthDialogFragment newInstance(boolean activating) {
        AuthDialogFragment fragment = new AuthDialogFragment();
        Bundle args = new Bundle();
        args.putBoolean(ARG_ACTIVATING, activating);
        fragment.setArguments(args);
        return fragment;
    }

    /**
     * Sets the callback that receives authentication results.
     *
     * @param callback The {@link AuthCallback} implementation.
     */
    public void setAuthCallback(AuthCallback callback) {
        mCallback = callback;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Lifecycle
    // ─────────────────────────────────────────────────────────────────────────

    @Override
    public void onStart() {
        super.onStart();
        // Show the biometric prompt as soon as the fragment is visible.
        authenticate();
    }

    @Override
    public void onDetach() {
        super.onDetach();
        // Cancel the prompt when the fragment is detached to avoid leaks.
        if (mBiometricPrompt != null) {
            mBiometricPrompt.cancelAuthentication();
        }
        mCallback = null;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Authentication
    // ─────────────────────────────────────────────────────────────────────────

    private void authenticate() {
        if (getActivity() == null) return;

        boolean activating = getArguments() != null
                && getArguments().getBoolean(ARG_ACTIVATING, false);

        // Determine which authenticators are available.
        int authenticators = resolveAuthenticators();

        BiometricPrompt.PromptInfo promptInfo = new BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.auth_title))
                .setSubtitle(getString(R.string.auth_subtitle))
                .setAllowedAuthenticators(authenticators)
                .setNegativeButtonText(getString(R.string.auth_cancel))
                .build();

        Executor executor = ContextCompat.getMainExecutor(requireContext());
        mBiometricPrompt = new BiometricPrompt(requireActivity(), executor,
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(
                            @NonNull BiometricPrompt.AuthenticationResult result) {
                        Log.i(TAG, "Authentication succeeded");
                        if (mCallback != null) {
                            mCallback.onAuthSuccess(activating);
                        }
                        dismissAllowingStateLoss();
                    }

                    @Override
                    public void onAuthenticationFailed() {
                        Log.w(TAG, "Authentication failed (bad biometric/PIN)");
                        // The prompt stays visible to allow retries.
                    }

                    @Override
                    public void onAuthenticationError(int errorCode,
                                                      @NonNull CharSequence errString) {
                        Log.w(TAG, "Authentication error " + errorCode + ": " + errString);
                        if (mCallback != null) {
                            mCallback.onAuthFailed();
                        }
                        dismissAllowingStateLoss();
                    }
                });

        mBiometricPrompt.authenticate(promptInfo);
    }

    private int resolveAuthenticators() {
        if (getContext() == null) {
            return BiometricManager.Authenticators.BIOMETRIC_STRONG
                    | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
        }

        BiometricManager bm = BiometricManager.from(requireContext());
        int combined = BiometricManager.Authenticators.BIOMETRIC_STRONG
                | BiometricManager.Authenticators.DEVICE_CREDENTIAL;

        if (bm.canAuthenticate(combined) == BiometricManager.BIOMETRIC_SUCCESS) {
            return combined;
        }
        // Fall back to device credential (PIN/pattern/password) only.
        return BiometricManager.Authenticators.DEVICE_CREDENTIAL;
    }
}
