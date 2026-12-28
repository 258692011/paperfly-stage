package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public final class PowerMonitorPolicyTest {
    @Test public void normalizesMicroampsAndMilliUnitHalIntoDischargingPowerAndTemperature() {
        PowerMonitorPolicy policy = new PowerMonitorPolicy();
        // Standard Android: -1,200,000 uA at 4,000 mV = 4.8 W, 37.5 C
        PowerMonitorPolicy.Snapshot micro = policy.record(new PowerMonitorPolicy.RawSample(
                -1_200_000L, 4000, 375, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 82, 7_730_000L));
        assertTrue(micro.hasPower());
        assertEquals(4.8, micro.smoothedWatts, 0.01);
        assertEquals(1200.0, micro.currentMa, 0.1);
        assertEquals(4.0, micro.voltageV, 0.001);
        assertEquals(37.5, micro.temperatureC, 0.01);
        assertEquals(PowerMonitorPolicy.PowerState.DISCHARGING, micro.powerState);
        assertEquals(PowerMonitorPolicy.ThermalLevel.NORMAL, micro.thermalLevel);
        assertEquals("4.8W · 37.5℃", PowerMonitorPolicy.compactSummary(micro));
        assertEquals("4.8 W（放电）", PowerMonitorPolicy.detailPowerValue(micro));
        assertEquals("37.5 ℃", PowerMonitorPolicy.detailTemperatureValue(micro));
        assertEquals("1200 mA · 4.00 V", PowerMonitorPolicy.detailElectricalValue(micro));

        // Second standard microamp sample: -1,000,000 uA at 4,000 mV = 4.0 W; smoothed with 4.8 W -> 4.4 W
        PowerMonitorPolicy.Snapshot second = policy.record(new PowerMonitorPolicy.RawSample(
                -1_000_000L, 4000, 395, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 81, 7_720_000L));
        assertEquals(4.4, second.smoothedWatts, 0.01);
        assertEquals(PowerMonitorPolicy.ThermalLevel.WARM, second.thermalLevel);
        assertEquals("4.4W · 39.5℃", PowerMonitorPolicy.compactSummary(second));
        assertEquals("39.5 ℃ · 偏热", PowerMonitorPolicy.detailTemperatureValue(second));

        // Separate session on an OEM HAL proven to report milli-units via mAh charge counter (e.g. 2677 mAh at 27%).
        PowerMonitorPolicy milliHal = new PowerMonitorPolicy();
        PowerMonitorPolicy.Snapshot milli = milliHal.record(new PowerMonitorPolicy.RawSample(
                -800L, 4000, 380, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 27, 2677L));
        assertEquals(800.0, milli.currentMa, 0.1);
        assertEquals(3.2, milli.smoothedWatts, 0.01);

        // If a microamp-magnitude current ever arrives on that session (e.g. mixed HAL: mAh counter + uA current),
        // lock to microamps permanently and reset smoothing window immediately so prior milli-unit estimate is cleared.
        PowerMonitorPolicy.Snapshot switched = milliHal.record(new PowerMonitorPolicy.RawSample(
                -500_000L, 4000, 380, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 27, 2677L));
        assertEquals(500.0, switched.currentMa, 0.1);
        assertEquals(2.0, switched.smoothedWatts, 0.01);
        PowerMonitorPolicy.Snapshot lowAfterLock = milliHal.record(new PowerMonitorPolicy.RawSample(
                -5_000L, 4000, 380, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 27, 2677L));
        assertEquals(5.0, lowAfterLock.currentMa, 0.01);
    }

    @Test public void keepsLowMicroampCurrentsInMicroampsWithoutThousandfoldError() {
        assertEquals(5.0, PowerMonitorPolicy.normalizeCurrentMa(-5_000L), 0.001);
        assertEquals(10.0, PowerMonitorPolicy.normalizeCurrentMa(-10_000L), 0.001);
        assertEquals(1200.0, PowerMonitorPolicy.normalizeCurrentMa(-1_200_000L), 0.001);

        // Even with unknown charge counter, standard Android path treats -5000 uA as 5 mA (0.02 W at 4 V).
        PowerMonitorPolicy policy = new PowerMonitorPolicy();
        PowerMonitorPolicy.Snapshot trickle = policy.record(new PowerMonitorPolicy.RawSample(
                -5_000L, 4000, 310, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 99));
        assertEquals(5.0, trickle.currentMa, 0.001);
        assertEquals(0.02, trickle.instantWatts, 0.001);
        assertEquals("20mW · 31.0℃", PowerMonitorPolicy.compactSummary(trickle));
        assertEquals("20 mW（放电）", PowerMonitorPolicy.detailPowerValue(trickle));

        // Proven uAh HAL (e.g. OPPO 7,730,000 uAh) with 7,000 uA trickle stays 7 mA, never 7000 mA.
        PowerMonitorPolicy oppo = new PowerMonitorPolicy();
        PowerMonitorPolicy.Snapshot fullTrickle = oppo.record(new PowerMonitorPolicy.RawSample(
                7_000L, 4458, 253, PowerMonitorPolicy.STATUS_FULL, 2, 100, 7_730_000L));
        assertEquals(7.0, fullTrickle.currentMa, 0.001);
        assertTrue(fullTrickle.instantWatts < 0.1);
        assertEquals("31 mW（外接供电）", PowerMonitorPolicy.detailPowerValue(fullTrickle));
    }

    @Test public void smallReadingsDoNotRoundToZeroOrHideMissingMeasurements() {
        PowerMonitorPolicy policy = new PowerMonitorPolicy();
        PowerMonitorPolicy.Snapshot tiny = policy.record(new PowerMonitorPolicy.RawSample(
                -90, 4000, 310, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 80));
        assertEquals("<1mW", PowerMonitorPolicy.formatWattsCompact(tiny));
        assertEquals("<1 mW（放电）", PowerMonitorPolicy.detailPowerValue(tiny));
        assertEquals("<1 mA · 4.00 V", PowerMonitorPolicy.detailElectricalValue(tiny));
        PowerMonitorPolicy.Snapshot charge = policy.record(new PowerMonitorPolicy.RawSample(
                5_000, 4000, 310, PowerMonitorPolicy.STATUS_CHARGING, 1, 80));
        assertEquals("+20mW", PowerMonitorPolicy.formatWattsCompact(charge));
        assertEquals("+20 mW（充电中）", PowerMonitorPolicy.detailPowerValue(charge));
        PowerMonitorPolicy.Snapshot normal = policy.record(new PowerMonitorPolicy.RawSample(
                -25_000, 4000, 310, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 80));
        assertEquals("0.1W", PowerMonitorPolicy.formatWattsCompact(normal));
        PowerMonitorPolicy.Snapshot missing = policy.record(new PowerMonitorPolicy.RawSample(
                0, 4000, 310, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 80));
        assertNull(PowerMonitorPolicy.formatWattsCompact(missing));
        assertEquals("暂不可用", PowerMonitorPolicy.detailPowerValue(missing));
    }

    @Test public void resetsSmoothingWindowWhenSwitchingBetweenDischargingAndCharging() {
        PowerMonitorPolicy policy = new PowerMonitorPolicy();
        policy.record(new PowerMonitorPolicy.RawSample(
                -1_000_000L, 4000, 380, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 60));
        PowerMonitorPolicy.Snapshot charging = policy.record(new PowerMonitorPolicy.RawSample(
                3_000_000L, 4400, 432, PowerMonitorPolicy.STATUS_CHARGING, 1, 61));
        assertEquals(13.2, charging.smoothedWatts, 0.01);
        assertEquals(PowerMonitorPolicy.PowerState.CHARGING, charging.powerState);
        assertEquals(PowerMonitorPolicy.ThermalLevel.HOT, charging.thermalLevel);
        assertEquals("+13.2W · 43.2℃", PowerMonitorPolicy.compactSummary(charging));
        assertEquals("+13.2 W（充电中）", PowerMonitorPolicy.detailPowerValue(charging));
        assertEquals("43.2 ℃ · 偏高", PowerMonitorPolicy.detailTemperatureValue(charging));
    }

    @Test public void degradesGracefullyToTemperatureOnlyWhenCurrentUnavailable() {
        PowerMonitorPolicy policy = new PowerMonitorPolicy();
        PowerMonitorPolicy.Snapshot tempOnly = policy.record(new PowerMonitorPolicy.RawSample(
                Long.MIN_VALUE, 4000, 368, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 75));
        assertFalse(tempOnly.hasPower());
        assertTrue(tempOnly.hasTemperature());
        assertEquals("36.8℃", PowerMonitorPolicy.compactSummary(tempOnly));
        assertEquals("36.8℃", PowerMonitorPolicy.overlayLabel(tempOnly));
        assertEquals("暂不可用", PowerMonitorPolicy.detailPowerValue(tempOnly));
        assertEquals("暂不可用", PowerMonitorPolicy.detailElectricalValue(tempOnly));

        PowerMonitorPolicy.Snapshot nothing = policy.record(new PowerMonitorPolicy.RawSample(
                0L, -1, Integer.MIN_VALUE, PowerMonitorPolicy.STATUS_UNKNOWN, 0, -1));
        assertFalse(nothing.hasAnyMetric());
        assertNull(PowerMonitorPolicy.compactSummary(nothing));
        assertEquals("采样中", PowerMonitorPolicy.overlayLabel(nothing));
    }

    @Test public void findX10ProMaxUsesMilliampCurrentAndPreciseBroadcastVoltage() {
        PowerMonitorPolicy policy = new PowerMonitorPolicy();
        PowerMonitorPolicy.Snapshot first = policy.record(new PowerMonitorPolicy.RawSample(
                450, 4, 252, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 100, 7_908_000, 4365,
                PowerMonitorPolicy.CurrentSource.INSTANT_MA));
        assertEquals(1.96425, first.smoothedWatts, 0.00001);
        assertEquals("2.0W · 25.2℃", PowerMonitorPolicy.overlayLabel(first));
        assertEquals("450 mA · 4.37 V", PowerMonitorPolicy.detailElectricalValue(first));
        PowerMonitorPolicy.Snapshot second = policy.record(new PowerMonitorPolicy.RawSample(
                245, 4, 252, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 100, 7_908_000, 4365,
                PowerMonitorPolicy.CurrentSource.INSTANT_MA));
        assertEquals("1.5W · 25.2℃", PowerMonitorPolicy.compactSummary(second));
        PowerMonitorPolicy.Snapshot charging = policy.record(new PowerMonitorPolicy.RawSample(
                -1320, 4, 252, PowerMonitorPolicy.STATUS_CHARGING, 2, 85, 6_000_000, -1,
                PowerMonitorPolicy.CurrentSource.INSTANT_MA));
        assertEquals("+5.3 W（充电中）", PowerMonitorPolicy.detailPowerValue(charging));
    }

    @Test public void preciseVoltageDoesNotProveCurrentScaleOrOverrideValidMillivolts() {
        PowerMonitorPolicy policy = new PowerMonitorPolicy();
        for (int voltage : new int[]{4, 4123, 4_123_000, -1}) {
            PowerMonitorPolicy.Snapshot snap = policy.record(new PowerMonitorPolicy.RawSample(
                    7000, voltage, 253, PowerMonitorPolicy.STATUS_FULL, 2, 100, 7_730_000, 4458,
                    PowerMonitorPolicy.CurrentSource.INSTANT));
            assertEquals(7.0, snap.currentMa, 0.001);
            assertEquals(voltage == 4 || voltage == -1 ? 4.458 : 4.123, snap.voltageV, 0.001);
        }
        for (int bad : new int[]{0, 42, 8500, Integer.MAX_VALUE}) {
            assertEquals(4.0, policy.record(new PowerMonitorPolicy.RawSample(
                    7000, 4, 253, PowerMonitorPolicy.STATUS_FULL, 2, 100, 7_730_000, bad,
                    PowerMonitorPolicy.CurrentSource.INSTANT)).voltageV, 0.001);
        }
    }

    private static PowerMonitorPolicy.RawSample mixed(long current, long counter) {
        return new PowerMonitorPolicy.RawSample(current, 4000, 310,
                PowerMonitorPolicy.STATUS_DISCHARGING, 0, 62, counter);
    }

    @Test public void confirmsMixedUnitsOnlyAfterConsistentChargeDropsAndResetsSmoothing() {
        PowerMonitorPolicy policy = new PowerMonitorPolicy();
        assertEquals(0.9, policy.record(mixed(-900, 4_000_000), 0).currentMa, 0.001);
        assertEquals(0.9, policy.record(mixed(-900, 3_999_500), 2000).currentMa, 0.001);
        assertEquals(3.6, policy.record(mixed(-900, 3_999_000), 4000).smoothedWatts, 0.001);
        assertEquals(700, policy.record(mixed(700, 3_999_000), 6000).currentMa, 0.001);
        assertEquals(2.0, policy.record(mixed(500_000, 3_998_000), 8000).smoothedWatts, 0.001);
        assertEquals(5, policy.record(mixed(5000, 3_998_000), 10000).currentMa, 0.001);
        policy.reset();
        assertEquals(0.9, policy.record(mixed(-900, 4_000_000), 12000).currentMa, 0.001);
    }

    @Test public void ignoresUnrelatedChargeChangesGapsAndExternalPower() {
        PowerMonitorPolicy policy = new PowerMonitorPolicy();
        for (int i = 0; i < 10; i++) {
            assertEquals(5, policy.record(mixed(5000, 4_000_000 - i * 3), i * 2000).currentMa, 0.001);
        }
        for (int i = 0; i < 4; i++) {
            assertEquals(0.9, policy.record(mixed(900, 3_900_000 - i * 500), 30000 + i * 8000).currentMa, 0.001);
        }
        for (int i = 0; i < 4; i++) {
            PowerMonitorPolicy.RawSample charging = new PowerMonitorPolicy.RawSample(
                    900, 4000, 310, PowerMonitorPolicy.STATUS_CHARGING, 2, 63, 3_900_000 - i * 500);
            assertEquals(0.9, policy.record(charging, 56000 + i * 2000).currentMa, 0.001);
        }
    }

    @Test public void invalidReadingsAndAverageFallbackCannotPoisonInstantScale() {
        PowerMonitorPolicy policy = new PowerMonitorPolicy();
        for (long bad : new long[]{Integer.MIN_VALUE, Integer.MAX_VALUE, Long.MIN_VALUE, Long.MAX_VALUE, 0}) {
            assertFalse(policy.record(mixed(bad, 4_000_000)).hasCurrentAndVoltage());
        }
        assertEquals(3.2, policy.record(mixed(800, 2677)).smoothedWatts, 0.001);
        PowerMonitorPolicy.RawSample avg = new PowerMonitorPolicy.RawSample(
                450_000, 4000, 310, PowerMonitorPolicy.STATUS_DISCHARGING, 0, 62, 2677, -1,
                PowerMonitorPolicy.CurrentSource.AVERAGE);
        assertEquals(1.8, policy.record(avg).smoothedWatts, 0.001);
        assertEquals(4.0, policy.record(mixed(1000, 2677)).smoothedWatts, 0.001);
    }

    @Test public void samplingPolicyRunsOnlyWhenVisibleAndForeground() {
        assertFalse(PowerMonitorPolicy.active(false, false, false, false, false, false));
        assertTrue(PowerMonitorPolicy.active(true, false, false, false, false, false));
        assertTrue(PowerMonitorPolicy.active(false, true, false, false, false, false));
        assertTrue(PowerMonitorPolicy.active(false, false, true, false, false, false));
        assertFalse(PowerMonitorPolicy.active(true, true, true, true, false, false));
        assertFalse(PowerMonitorPolicy.active(true, true, true, false, true, false));
        assertFalse(PowerMonitorPolicy.active(true, true, true, false, false, true));

        assertEquals(PowerMonitorPolicy.NONE, PowerMonitorPolicy.nextDelayMs(false, true));
        assertEquals(0L, PowerMonitorPolicy.nextDelayMs(true, true));
        assertEquals(PowerMonitorPolicy.INTERVAL_MS, PowerMonitorPolicy.nextDelayMs(true, false));
    }
}
