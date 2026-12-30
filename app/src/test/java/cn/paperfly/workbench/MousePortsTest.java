package cn.paperfly.workbench;

import static org.junit.Assert.*;
import org.junit.Test;

public class MousePortsTest {
    private static final String HEADER = "Event Hub State:\n  Devices:\n";
    private static final String END = "Input Reader State:\n";

    private static String device(String id, String port) {
        return "    12: Test\n      Classes: CURSOR | EXTERNAL\n      Descriptor: " + id + "\n      Location: " + port + "\n";
    }

    @Test public void resolvesOnlyCompleteUniquePortsFromTheHubInventory() {
        String device = device("mouse", "usb-1/input0");
        assertEquals("usb-1/input0", MousePorts.parse(HEADER + device + END).forDevice("mouse"));
        assertNull(MousePorts.parse(HEADER + device).forDevice("mouse"));
        assertNull(MousePorts.parse(device + END).forDevice("mouse"));
        assertNull(MousePorts.parse(HEADER + device + END).forDevice("other"));
        assertNull(MousePorts.parse(HEADER + device + device("keyboard", "usb-1/input0") + END).forDevice("mouse"));
        assertNull(MousePorts.parse(HEADER + device + device("mouse", "usb-2/input0") + END).forDevice("mouse"));
    }

    @Test public void guardAgainstMisclassifiedKeyboardMouseReceivers() {
        String device = device("receiver", "usb-2/input0");
        for (String extra : new String[]{"ALPHAKEY", "TOUCH", "STYLUS"}) {
            String combined = device.replace("CURSOR", "CURSOR | KEYBOARD | " + extra);
            assertNull(MousePorts.parse(HEADER + combined + END).forDevice("receiver"));
        }
        String media = device.replace("CURSOR", "KEYBOARD | CURSOR");
        assertEquals("usb-2/input0", MousePorts.parse(HEADER + media + END).forDevice("receiver"));
    }

    @Test public void refusesEmptyInvalidAndCrossRecordLocations() {
        for (String port : new String[]{"", "a b", " usb-1", "usb-1 ", "unknown?", "<none>"})
            assertNull(MousePorts.parse(HEADER + device("mouse", port) + END).forDevice("mouse"));
        String split = "    2: mouse\n      Descriptor: mouse\n    3: other\n      Location: usb-1\n";
        assertNull(MousePorts.parse(HEADER + split + END).forDevice("mouse"));
    }

    @Test public void resolvesPureCursorDescriptorForMultiInterfaceBluetoothMouse() {
        String dump = HEADER
                + "    118: Gaming Mouse\n      Classes: CURSOR | EXTERNAL\n      Descriptor: desc-mouse\n      Location: aa:bb:cc:dd:ee:ff\n"
                + "    119: Gaming Consumer\n      Classes: KEYBOARD | DPAD | JOYSTICK | EXTERNAL\n      Descriptor: desc-consumer\n      Location: aa:bb:cc:dd:ee:ff\n"
                + "    120: Gaming Keyboard\n      Classes: KEYBOARD | ALPHAKEY | EXTERNAL\n      Descriptor: desc-kb\n      Location: aa:bb:cc:dd:ee:ff\n"
                + END;
        MousePorts ports = MousePorts.parse(dump);
        // Shared Bluetooth controller Location must not be bound by port.
        assertNull(ports.forDevice("desc-mouse"));
        // Only the pure CURSOR | EXTERNAL sub-device descriptor is eligible for ByDescriptor routing.
        assertTrue(ports.hasCursorDescriptor("desc-mouse"));
        assertFalse(ports.hasCursorDescriptor("desc-consumer"));
        assertFalse(ports.hasCursorDescriptor("desc-kb"));
        // Duplicate descriptors across records are rejected.
        String dup = HEADER
                + device("dup-mouse", "aa:bb:cc:dd:ee:ff")
                + "    121: Dup\n      Classes: KEYBOARD | ALPHAKEY | EXTERNAL\n      Descriptor: dup-mouse\n      Location: aa:bb:cc:dd:ee:ff\n"
                + END;
        assertFalse(MousePorts.parse(dup).hasCursorDescriptor("dup-mouse"));

        // Mixed-class sub-devices are rejected for ByDescriptor routing while ByPort keeps media-key compatibility.
        String mixed = HEADER
                + "    122: Media Mouse\n      Classes: KEYBOARD | CURSOR | EXTERNAL\n      Descriptor: desc-media\n      Location: usb-9/input0\n"
                + "    123: Joy Mouse\n      Classes: JOYSTICK | CURSOR | EXTERNAL\n      Descriptor: desc-joy\n      Location: usb-10/input0\n"
                + END;
        MousePorts mixedPorts = MousePorts.parse(mixed);
        assertEquals("usb-9/input0", mixedPorts.forDevice("desc-media"));
        assertFalse(mixedPorts.hasCursorDescriptor("desc-media"));
        assertFalse(mixedPorts.hasCursorDescriptor("desc-joy"));
    }

    @Test public void guardMatchesOnlyExactModeKeyAndDisplayInAssociationDump() throws Exception {
        String dump = "Input Manager Service (Java) State:\n"
                + "  Unique Id Associations:\n"
                + "    descriptor: 99208ff4  uniqueId: local:7046539956884389933\n"
                + "    port: usb-1/input0  uniqueId: local:7046539956884389933\n"
                + "  Gesture Monitors:\n";
        assertTrue(MouseRouteGuard.matchesAssociationDump(
                new java.io.BufferedReader(new java.io.StringReader(dump)),
                "99208ff4", "local:7046539956884389933", true));
        assertFalse(MouseRouteGuard.matchesAssociationDump(
                new java.io.BufferedReader(new java.io.StringReader(dump)),
                "99208ff4", "local:7046539956884389933", false));
        assertFalse(MouseRouteGuard.matchesAssociationDump(
                new java.io.BufferedReader(new java.io.StringReader(dump)),
                "99208ff4", "local:other", true));
        assertTrue(MouseRouteGuard.matchesAssociationDump(
                new java.io.BufferedReader(new java.io.StringReader(dump)),
                "usb-1/input0", "local:7046539956884389933", false));
        assertFalse(MouseRouteGuard.matchesAssociationDump(
                new java.io.BufferedReader(new java.io.StringReader("Input Manager Service (Java) State:\n")),
                "99208ff4", "local:7046539956884389933", true));
    }
}
