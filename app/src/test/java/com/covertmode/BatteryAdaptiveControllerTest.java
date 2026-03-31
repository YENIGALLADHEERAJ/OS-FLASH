package com.covertmode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * Unit tests for {@link BatteryAdaptiveController}.
 *
 * Battery level is injected via the package-private {@code testBatteryLevel} field
 * so tests are deterministic without needing a real device broadcast.
 *
 * Tier thresholds (from implementation):
 *   TIER_1   : level > 50
 *   TIER_2   : level > 20, ≤ 50
 *   TIER_3   : level >  5, ≤ 20
 *   CRITICAL : level ≤  5
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class BatteryAdaptiveControllerTest {

    private BatteryAdaptiveController controller;

    @Before
    public void setUp() {
        controller = new BatteryAdaptiveController(RuntimeEnvironment.getApplication());
    }

    // ------------------------------------------------------------------
    // Tier assignment
    // ------------------------------------------------------------------

    @Test
    public void tierAssignment_51percent_returnsTier1() {
        controller.testBatteryLevel = 51;
        assertEquals(BatteryAdaptiveController.Tier.TIER_1, controller.getTier());
    }

    @Test
    public void tierAssignment_35percent_returnsTier2() {
        controller.testBatteryLevel = 35;
        assertEquals(BatteryAdaptiveController.Tier.TIER_2, controller.getTier());
    }

    @Test
    public void tierAssignment_10percent_returnsTier3() {
        controller.testBatteryLevel = 10;
        assertEquals(BatteryAdaptiveController.Tier.TIER_3, controller.getTier());
    }

    @Test
    public void tierAssignment_3percent_returnsCritical() {
        controller.testBatteryLevel = 3;
        assertEquals(BatteryAdaptiveController.Tier.CRITICAL, controller.getTier());
    }

    // ------------------------------------------------------------------
    // GPS interval
    // ------------------------------------------------------------------

    @Test
    public void gpsInterval_tier1_returns30000ms() {
        controller.testBatteryLevel = 51;
        assertEquals(30_000L, controller.getLocationIntervalMs());
    }

    @Test
    public void gpsInterval_tier2_returns90000ms() {
        controller.testBatteryLevel = 35;
        assertEquals(90_000L, controller.getLocationIntervalMs());
    }

    @Test
    public void gpsInterval_tier3_returnsLongMaxValue() {
        controller.testBatteryLevel = 10;
        assertEquals(Long.MAX_VALUE, controller.getLocationIntervalMs());
    }

    @Test
    public void gpsInterval_critical_returnsLongMaxValue() {
        controller.testBatteryLevel = 3;
        assertEquals(Long.MAX_VALUE, controller.getLocationIntervalMs());
    }

    // ------------------------------------------------------------------
    // BLE active flag
    // ------------------------------------------------------------------

    @Test
    public void bleActive_tier1_returnsTrue() {
        controller.testBatteryLevel = 51;
        assertTrue(controller.isBleActive());
    }

    @Test
    public void bleActive_tier2_returnsTrue() {
        controller.testBatteryLevel = 35;
        assertTrue(controller.isBleActive());
    }

    @Test
    public void bleActive_tier3_returnsTrue() {
        controller.testBatteryLevel = 10;
        assertTrue(controller.isBleActive());
    }

    @Test
    public void bleActive_critical_returnsFalse() {
        controller.testBatteryLevel = 3;
        assertFalse(controller.isBleActive());
    }
}
