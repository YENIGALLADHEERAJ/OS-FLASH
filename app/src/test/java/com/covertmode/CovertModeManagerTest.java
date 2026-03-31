package com.covertmode;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Unit tests for {@link CovertModeManager}.
 *
 * Uses Mockito to mock {@link Context} and {@link SharedPreferences} so the
 * tests run on the JVM without a real Android device.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CovertModeManagerTest {

    private static final String PREFS_NAME = "covert_prefs";
    private static final String KEY_ACTIVE = "covert_mode_active";

    @Mock private Context                  mockContext;
    @Mock private SharedPreferences        mockPrefs;
    @Mock private SharedPreferences.Editor mockEditor;

    @Before
    public void setUp() {
        MockitoAnnotations.openMocks(this);

        // Wire the mock chain:
        // context.getApplicationContext() → context (self)
        // context.getSharedPreferences(...)  → mockPrefs
        // mockPrefs.edit()                   → mockEditor
        // mockEditor.putBoolean(...)         → mockEditor (fluent)
        // mockEditor.apply()                 → void

        when(mockContext.getApplicationContext()).thenReturn(mockContext);
        when(mockContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
                .thenReturn(mockPrefs);
        when(mockPrefs.edit()).thenReturn(mockEditor);
        when(mockEditor.putBoolean(anyString(), anyBoolean())).thenReturn(mockEditor);
    }

    /**
     * setCovertModeActive(true) must persist {@code true} under {@value #KEY_ACTIVE}.
     */
    @Test
    public void setCovertModeActive_true_storesTrueInPreferences() {
        CovertModeManager.setCovertModeActive(mockContext, true);

        verify(mockEditor).putBoolean(eq(KEY_ACTIVE), eq(true));
        verify(mockEditor).apply();
    }

    /**
     * setCovertModeActive(false) must persist {@code false} under {@value #KEY_ACTIVE}.
     */
    @Test
    public void setCovertModeActive_false_storesFalseInPreferences() {
        CovertModeManager.setCovertModeActive(mockContext, false);

        verify(mockEditor).putBoolean(eq(KEY_ACTIVE), eq(false));
        verify(mockEditor).apply();
    }

    /**
     * isCovertModeActive() must return {@code false} by default (no preference set).
     */
    @Test
    public void isCovertModeActive_defaultValue_returnsFalse() {
        when(mockPrefs.getBoolean(eq(KEY_ACTIVE), eq(false))).thenReturn(false);

        boolean result = CovertModeManager.isCovertModeActive(mockContext);

        assertFalse("Default value of isCovertModeActive() must be false", result);
    }

    /**
     * isCovertModeActive() must return {@code true} when the preference is {@code true}.
     */
    @Test
    public void isCovertModeActive_whenStoredTrue_returnsTrue() {
        when(mockPrefs.getBoolean(eq(KEY_ACTIVE), eq(false))).thenReturn(true);

        boolean result = CovertModeManager.isCovertModeActive(mockContext);

        assertTrue("isCovertModeActive() must return true when preference is true", result);
    }
}
