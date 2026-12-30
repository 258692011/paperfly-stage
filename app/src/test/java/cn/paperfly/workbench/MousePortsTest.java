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
}
