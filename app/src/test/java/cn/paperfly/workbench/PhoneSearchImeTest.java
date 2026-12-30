package cn.paperfly.workbench;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.Assert.*;

public class PhoneSearchImeTest {
    private static final String PACKAGE = "example.search";
    private static final byte[] MAGIC = {9, 'I', 'M', 'M', 'T', 'R', 'A', 'C', 'E'};
    private static final byte[] CLIENT = string(3, "ClientState{a mUid=10001 mPid=101 mSelfReportedDisplayId=12}");
    private static final byte[] SEARCH = editor(0x290001, 0x12000003);

    @Test public void onlyVerifiedDeviceAndRelease() {
        assertTrue(PhoneSearchIme.affected("Xiaomi", "venice", 37));
        assertFalse(PhoneSearchIme.affected("Xiaomi", "venice", 36));
        assertFalse(PhoneSearchIme.affected("Xiaomi", "dali", 37));
        assertFalse(PhoneSearchIme.affected("other", "venice", 37));
    }

    @Test public void requiresSearchActionAndOrdinaryText() {
        assertEquals(new PhoneSearchIme.Editor(159, false), read(trace(CLIENT, SEARCH)));
        assertEquals(new PhoneSearchIme.Editor(159, true), read(trace(CLIENT, SEARCH, number(12, 1))));
        assertNotNull(read(trace(CLIENT, editor(0xb1, 3))));
        assertNull(read(trace(CLIENT, editor(1, 6))));
        assertNull(read(trace(CLIENT, editor(0, 3))));
        for (int type : new int[]{0x81, 0x91, 0xe1, 0x12}) assertNull(read(trace(CLIENT, editor(type, 3))));
        assertNull(read(trace(CLIENT)));
    }

    @Test public void requiresMatchingClientDisplayUserAndPackage() {
        byte[] frame = trace(CLIENT, SEARCH);
        assertNull(PhoneSearchIme.read(frame, frame.length, 2, 0, PACKAGE));
        assertNull(PhoneSearchIme.read(frame, frame.length, 12, 10, PACKAGE));
        assertNull(PhoneSearchIme.read(frame, frame.length, 12, 0, "example"));
        assertNull(read(trace(SEARCH)));
        assertNull(read(trace(string(3, "ClientState{mUid=invalid mSelfReportedDisplayId=12}"), SEARCH)));
    }

    @Test public void unknownFieldsSkippedAndIncompleteOrAmbiguousSnapshotsRejected() {
        byte[] frame = trace(CLIENT, SEARCH, string(33, "other"), number(8, 9));
        assertNotNull(read(frame));
        for (int n = 0; n < frame.length; n++) assertNull(PhoneSearchIme.read(frame, n, 12, 0, PACKAGE));
        assertNull(read(trace(CLIENT, SEARCH, CLIENT)));
        assertNull(read(trace(CLIENT, SEARCH, SEARCH)));
        assertNull(read(trace(CLIENT, SEARCH, new byte[]{(byte) 0x82, (byte) 0x80})));
        assertNull(read(trace(CLIENT, SEARCH, new byte[]{10, 100})));
        assertNull(read(join(frame, Arrays.copyOfRange(frame, MAGIC.length, frame.length))));
        frame[1] = 0;
        assertNull(read(frame));
    }

    @Test public void skipsUnknown64BitFieldsButValidatesKnown32BitFields() {
        // Varint 1 << 40, in an extension field and then in the input sequence.
        byte[] wide = {(byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, 32};
        assertNotNull(read(trace(CLIENT, SEARCH, varint(32 << 3), wide)));
        assertNull(read(trace(CLIENT, SEARCH, varint(2 << 3), wide)));
    }

    @Test public void hidesStayHiddenUntilANewInputConnection() {
        PhoneSearchIme.Connection state = new PhoneSearchIme.Connection();
        assertFalse(state.observe(null, true));
        assertTrue(state.observe(new PhoneSearchIme.Editor(55, false), true));
        assertTrue(state.needsBaseline());
        assertFalse(state.observe(new PhoneSearchIme.Editor(58, true), false));
        assertFalse(state.needsBaseline());
        assertFalse(state.observe(new PhoneSearchIme.Editor(58, false), true));
        assertTrue(state.observe(new PhoneSearchIme.Editor(60, false), true));
        // An intervening tap can be the first layout report after the focus handoff.
        assertFalse(state.observe(new PhoneSearchIme.Editor(63, false), true));
        assertFalse(state.observe(new PhoneSearchIme.Editor(64, true), true));
        assertFalse(state.observe(new PhoneSearchIme.Editor(64, false), true));
    }

    private static PhoneSearchIme.Editor read(byte[] bytes) {
        return PhoneSearchIme.read(bytes, bytes.length, 12, 0, PACKAGE);
    }

    private static byte[] trace(byte[]... parts) {
        return join(MAGIC, block(2, block(3, join(join(parts), number(2, 159)))));
    }

    private static byte[] editor(int type, int options) {
        return block(7, join(number(1, type), number(2, options), string(4, PACKAGE)));
    }

    private static byte[] string(int field, String value) {
        return block(field, value.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] block(int field, byte[] value) {
        return join(varint(field << 3 | 2), varint(value.length), value);
    }

    private static byte[] number(int field, int value) {
        return join(varint(field << 3), varint(value));
    }

    private static byte[] varint(int value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (value > 127) {
            out.write(value | 128);
            value >>>= 7;
        }
        out.write(value);
        return out.toByteArray();
    }

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) out.write(part, 0, part.length);
        return out.toByteArray();
    }
}
