package com.covertmode.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.SwitchPreferenceCompat;

import com.covertmode.BuildConfig;
import com.covertmode.CovertModeManager;
import com.covertmode.R;

/**
 * Settings screen for Covert Mode.
 *
 * <p>All changes to the main switch are guarded by an authentication dialog
 * ({@link AuthDialogFragment}).  The fragment also displays live status
 * information (active since, battery tier, last ping time).
 */
public class CovertModeSettingsFragment extends PreferenceFragmentCompat
        implements AuthDialogFragment.AuthCallback {

    private static final String TAG = "CovertModeSettingsFrag";

    private static final String KEY_COVERT_SWITCH   = "covert_mode_enabled";
    private static final String KEY_STATUS          = "pref_status";
    private static final String KEY_STATS           = "pref_stats";
    private static final String KEY_DASHBOARD       = "pref_dashboard";

    private SwitchPreferenceCompat mCovertSwitch;
    private Preference mStatusPref;
    private Preference mStatsPref;

    /** Whether the pending toggle is an activation (true) or deactivation (false). */
    private boolean mPendingActivation;

    // ─────────────────────────────────────────────────────────────────────────
    // Lifecycle
    // ─────────────────────────────────────────────────────────────────────────

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.preferences_covert, rootKey);

        mCovertSwitch = findPreference(KEY_COVERT_SWITCH);
        mStatusPref   = findPreference(KEY_STATUS);
        mStatsPref    = findPreference(KEY_STATS);
        Preference dashboardPref = findPreference(KEY_DASHBOARD);

        // Reflect current state without firing the change listener.
        if (mCovertSwitch != null) {
            mCovertSwitch.setChecked(
                    CovertModeManager.isCovertModeActive(requireContext()));
            mCovertSwitch.setOnPreferenceChangeListener((pref, newValue) -> {
                // Intercept the toggle and require authentication first.
                mPendingActivation = (Boolean) newValue;
                showAuthDialog(mPendingActivation);
                return false; // Don't apply yet.
            });
        }

        if (dashboardPref != null) {
            dashboardPref.setOnPreferenceClickListener(p -> {
                Intent browser = new Intent(Intent.ACTION_VIEW,
                        Uri.parse(BuildConfig.DASHBOARD_URL));
                startActivity(browser);
                return true;
            });
        }

        updateStatusPreferences();
    }

    @Override
    public void onResume() {
        super.onResume();
        updateStatusPreferences();
    }

    // ─────────────────────────────────────────────────────────────────────────
    // AuthCallback
    // ─────────────────────────────────────────────────────────────────────────

    @Override
    public void onAuthSuccess(boolean activating) {
        Log.i(TAG, "Auth success, activating=" + activating);
        CovertModeManager.setCovertModeActive(requireContext(), activating);
        if (mCovertSwitch != null) {
            mCovertSwitch.setChecked(activating);
        }
        updateStatusPreferences();
    }

    @Override
    public void onAuthFailed() {
        Log.w(TAG, "Authentication failed – not changing Covert Mode state");
        // Switch stays in its previous position (we returned false above).
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private void showAuthDialog(boolean activating) {
        AuthDialogFragment dialog = AuthDialogFragment.newInstance(activating);
        dialog.setAuthCallback(this);
        dialog.show(getChildFragmentManager(), "auth_dialog");
    }

    private void updateStatusPreferences() {
        if (getContext() == null) return;

        boolean active = CovertModeManager.isCovertModeActive(requireContext());
        String activatedAt = CovertModeManager.getActivatedAt(requireContext());

        if (mStatusPref != null) {
            if (active && !activatedAt.isEmpty()) {
                mStatusPref.setSummary(
                        getString(R.string.status_active_since, activatedAt));
            } else {
                mStatusPref.setSummary(getString(R.string.status_inactive));
            }
        }

        if (mStatsPref != null) {
            // Tier and last-ping are updated by the service; show placeholder.
            mStatsPref.setSummary(getString(R.string.stats_placeholder));
        }
    }
}
