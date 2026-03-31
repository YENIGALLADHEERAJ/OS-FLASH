package com.covertmode.ui;

import android.os.Bundle;
import android.util.Log;

import androidx.appcompat.app.AppCompatActivity;

import com.covertmode.R;

/**
 * Main entry-point activity for the CovertMode settings screen.
 *
 * <p>Before displaying the settings fragment the activity requires the owner
 * to authenticate via {@link AuthDialogFragment}.  If authentication fails the
 * activity finishes immediately so that an unauthorised user cannot see the
 * settings at all.
 */
public class CovertModeSettingsActivity extends AppCompatActivity
        implements AuthDialogFragment.AuthCallback {

    private static final String TAG = "CovertModeSettingsAct";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_covert_settings);

        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle(getString(R.string.settings_title));
        }

        // Require authentication before showing the fragment.
        if (savedInstanceState == null) {
            showAuthDialog();
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        onBackPressed();
        return true;
    }

    // ─────────────────────────────────────────────────────────────────────────
    // AuthCallback
    // ─────────────────────────────────────────────────────────────────────────

    @Override
    public void onAuthSuccess(boolean activating) {
        Log.i(TAG, "Activity-level auth succeeded – loading settings fragment");
        getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.fragment_container, new CovertModeSettingsFragment())
                .commit();
    }

    @Override
    public void onAuthFailed() {
        Log.w(TAG, "Activity-level auth failed – closing activity");
        finish();
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Helpers
    // ─────────────────────────────────────────────────────────────────────────

    private void showAuthDialog() {
        // The 'activating' flag is irrelevant here; the dialog is only used for
        // identity verification to open the settings screen.
        AuthDialogFragment dialog = AuthDialogFragment.newInstance(false);
        dialog.setAuthCallback(this);
        dialog.setCancelable(false);
        dialog.show(getSupportFragmentManager(), "entry_auth_dialog");
    }
}
