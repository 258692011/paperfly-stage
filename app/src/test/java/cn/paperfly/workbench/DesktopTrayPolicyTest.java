package cn.paperfly.workbench;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;

import cn.paperfly.workbench.DesktopTrayPolicy.BluetoothState;
import cn.paperfly.workbench.DesktopTrayPolicy.MemoryBrief;
import cn.paperfly.workbench.DesktopTrayPolicy.PowerBrief;
import cn.paperfly.workbench.model.DesktopTrayPreferences;
import cn.paperfly.workbench.model.DesktopTrayPreferences.Item;
import cn.paperfly.workbench.model.DesktopTrayPreferences.Placement;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class DesktopTrayPolicyTest {
    @Test public void resolvesAndSeparatesBluetoothAudioFromExternalPeripherals() {
        assertEquals(BluetoothState.NONE, DesktopTrayPolicy.resolveBluetooth(null, Collections.emptyList()));
        assertFalse(BluetoothState.NONE.bluetoothConnected());
        assertFalse(BluetoothState.NONE.hasAnyDevice());

        BluetoothState audioOnly = DesktopTrayPolicy.resolveBluetooth(
                Arrays.asList("  WH-1000XM5 ", ""), null);
        assertEquals(new BluetoothState(1, 0, "WH-1000XM5"), audioOnly);
        assertTrue(audioOnly.bluetoothConnected());

        // Wired/USB peripherals must not be miscounted as connected Bluetooth devices.
        BluetoothState peripheralOnly = DesktopTrayPolicy.resolveBluetooth(
                Collections.emptyList(), Arrays.asList("USB Keyboard", "MX Master 3S"));
        assertEquals(new BluetoothState(0, 2, "外设：USB Keyboard · MX Master 3S"), peripheralOnly);
        assertFalse(peripheralOnly.bluetoothConnected());
        assertTrue(peripheralOnly.hasAnyDevice());

        BluetoothState mixed = DesktopTrayPolicy.resolveBluetooth(
                Arrays.asList("WH-1000XM5", "wh-1000xm5"),
                Arrays.asList("MX Master 3S", "WH-1000XM5"));
        assertEquals(new BluetoothState(1, 1, "WH-1000XM5 · 外设：MX Master 3S"), mixed);
        assertTrue(mixed.bluetoothConnected());

        BluetoothState many = DesktopTrayPolicy.resolveBluetooth(
                Arrays.asList("AirPods", "Sony XM5", "Bose QC"),
                Arrays.asList("Keychron K3", "MX Anywhere 3"));
        assertEquals(new BluetoothState(3, 2, "AirPods · Sony XM5 等 3 台 · 外设：Keychron K3 等"), many);
    }

    @Test public void volumeConversionClampsAndHandlesMuteAndZeroMax() {
        assertEquals(0, DesktopTrayPolicy.volumePercent(5, 0, false));
        assertEquals(0, DesktopTrayPolicy.volumePercent(8, 15, true));
        assertEquals(53, DesktopTrayPolicy.volumePercent(8, 15, false));
        assertEquals(100, DesktopTrayPolicy.volumePercent(20, 15, false));
        assertEquals(0, DesktopTrayPolicy.volumeIndexForPercent(50, 0));
        assertEquals(0, DesktopTrayPolicy.volumeIndexForPercent(-10, 15));
        assertEquals(8, DesktopTrayPolicy.volumeIndexForPercent(50, 15));
        assertEquals(15, DesktopTrayPolicy.volumeIndexForPercent(120, 15));
    }

    @Test public void formatsMemoryAndRejectsInvalidSnapshots() {
        assertEquals(MemoryBrief.UNAVAILABLE, DesktopTrayPolicy.formatMemory(-1, 12L * 1024 * 1024));
        assertEquals(MemoryBrief.UNAVAILABLE, DesktopTrayPolicy.formatMemory(1024, 0));
        assertEquals(MemoryBrief.UNAVAILABLE, DesktopTrayPolicy.formatMemory(2048, 1024));
        assertEquals(new MemoryBrief("62%", "7.4/12G"),
                DesktopTrayPolicy.formatMemory(4_772_000L, 12L * 1024 * 1024));
        assertEquals(new MemoryBrief("50%", "4.0/8.0G"),
                DesktopTrayPolicy.formatMemory(4L * 1024 * 1024, 8L * 1024 * 1024));
    }

    @Test public void formatsCompactPowerForBarAndPopup() {
        assertEquals(PowerBrief.UNAVAILABLE, DesktopTrayPolicy.formatPower(null));
        assertEquals(PowerBrief.UNAVAILABLE, DesktopTrayPolicy.formatPower(PowerMonitorPolicy.Snapshot.EMPTY));
        PowerMonitorPolicy.Snapshot discharge = new PowerMonitorPolicy.Snapshot(
                4.24, 4.24, -1000.0, 4.24, 36.4,
                PowerMonitorPolicy.PowerState.DISCHARGING, PowerMonitorPolicy.ThermalLevel.NORMAL, 80);
        assertEquals(new PowerBrief("4.2W", "36.4°C"), DesktopTrayPolicy.formatPower(discharge));
        PowerMonitorPolicy.Snapshot charging = new PowerMonitorPolicy.Snapshot(
                18.6, 18.6, 4200.0, 4.43, 38.2,
                PowerMonitorPolicy.PowerState.CHARGING, PowerMonitorPolicy.ThermalLevel.NORMAL, 60);
        assertEquals(new PowerBrief("+19W", "38.2°C"), DesktopTrayPolicy.formatPower(charging));
        PowerMonitorPolicy.Snapshot tempOnly = new PowerMonitorPolicy.Snapshot(
                Double.NaN, Double.NaN, Double.NaN, Double.NaN, 35.1,
                PowerMonitorPolicy.PowerState.UNKNOWN, PowerMonitorPolicy.ThermalLevel.NORMAL, 70);
        assertEquals(new PowerBrief("35°C", "35.1°C"), DesktopTrayPolicy.formatPower(tempOnly));
    }

    @Test public void narrowCollapseAndHiddenItemsGateMonitorsAndSampling() {
        DesktopTrayPreferences defaults = DesktopTrayPreferences.DEFAULT;
        assertTrue(DesktopTrayPolicy.showChevron(defaults));
        assertEquals(Placement.BAR, DesktopTrayPolicy.effectivePlacement(defaults, Item.BLUETOOTH, false));
        assertEquals(Placement.TRAY, DesktopTrayPolicy.effectivePlacement(defaults, Item.BLUETOOTH, true));
        assertTrue(DesktopTrayPolicy.needsBluetoothMonitor(defaults, false, false));
        assertFalse(DesktopTrayPolicy.needsBluetoothMonitor(defaults, false, true));
        assertTrue(DesktopTrayPolicy.needsBluetoothMonitor(defaults, true, true));

        // Power defaults to TRAY: zero background sampling while popup is closed.
        assertFalse(DesktopTrayPolicy.needsPowerSampling(defaults, false, false));
        assertTrue(DesktopTrayPolicy.needsPowerSampling(defaults, true, false));
        assertTrue(DesktopTrayPolicy.needsPowerSampling(defaults.with(Item.POWER, Placement.BAR), false, false));
        assertFalse(DesktopTrayPolicy.needsPowerSampling(defaults.with(Item.POWER, Placement.BAR), false, true));

        EnumMap<Item, Placement> allHidden = new EnumMap<>(Item.class);
        for (Item item : Item.values()) allHidden.put(item, Placement.HIDDEN);
        DesktopTrayPreferences hidden = new DesktopTrayPreferences(allHidden);
        assertFalse(DesktopTrayPolicy.showChevron(hidden));
        assertFalse(DesktopTrayPolicy.needsPowerSampling(hidden, true, false));
        assertFalse(DesktopTrayPolicy.needsMemorySampling(hidden, true, false));
        assertFalse(DesktopTrayPolicy.needsBluetoothMonitor(hidden, true, false));
        assertFalse(DesktopTrayPolicy.needsVolumeMonitor(hidden, true, false));
    }
}
