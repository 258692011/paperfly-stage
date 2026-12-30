package cn.paperfly.workbench;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Resolve an unambiguous EventHub port. Never match on a vendor, display name or device index. */
final class MousePorts {
    private final Map<String, String> ports = new HashMap<>();
    private final Set<String> used = new HashSet<>(), shared = new HashSet<>();
    private boolean complete;

    String forDevice(String descriptor) {
        String port = ports.get(descriptor);
        return complete && port != null && !port.isEmpty() && !shared.contains(port) ? port : null;
    }

    static MousePorts parse(String dump) {
        MousePorts result = new MousePorts();
        boolean hub = false, devices = false, cursor = false;
        String descriptor = null;
        for (String line : dump.split("\n")) {
            if (!hub) {
                hub = line.equals("Event Hub State:");
            } else if (!devices) {
                devices = line.equals("  Devices:");
            } else if (line.startsWith("Input Reader State") || line.equals("  Unattached video devices:")) {
                result.complete = true;
                break;
            } else if (line.startsWith("    ") && !line.startsWith("     ")) {
                descriptor = null;
                cursor = false;
            } else if (line.startsWith("      Classes: ")) {
                cursor = line.contains("CURSOR") && line.contains("EXTERNAL") && !line.contains("ALPHAKEY")
                        && !line.contains("TOUCH") && !line.contains("STYLUS");
            } else if (line.startsWith("      Descriptor: ")) {
                descriptor = line.substring(18).trim();
            } else if (line.startsWith("      Location: ")) {
                String port = line.substring(16);
                if (!result.used.add(port)) result.shared.add(port);
                if (descriptor != null && !descriptor.isEmpty()) {
                    if (!cursor || result.ports.containsKey(descriptor)) port = "";
                    if (!port.matches("[a-zA-Z0-9:._/+@-]{1,255}")) port = "";
                    result.ports.put(descriptor, port);
                }
                descriptor = null;
            }
        }
        return result;
    }
}
