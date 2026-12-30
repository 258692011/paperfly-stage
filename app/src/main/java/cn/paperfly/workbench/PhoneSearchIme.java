package cn.paperfly.workbench;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Narrow fallback for a cancelled display-0 IME request after tapping a PC search field. */
final class PhoneSearchIme {
    private PhoneSearchIme() {}

    static boolean affected(String manufacturer, String device, int sdk) {
        return sdk == 37 && "Xiaomi".equalsIgnoreCase(manufacturer) && "venice".equalsIgnoreCase(device);
    }

    // Returning from results can reuse the very same window and field. Only a new input
    // connection may reopen a dismissed keyboard. The focus handoff itself also rebinds,
    // so use the next normal layout report once to remember its new sequence.
    record Editor(int sequence, boolean shown) {}
    static final class Connection {
        private int sequence;
        private boolean settling;

        boolean needsBaseline() { return settling; }

        boolean observe(Editor editor, boolean afterTap) {
            boolean show = afterTap && !settling && editor != null && !editor.shown
                    && editor.sequence != sequence;
            if (editor != null) sequence = editor.sequence;
            settling = show;
            return show;
        }
    }

    // A single bounded IMMS proto snapshot. Never request a text dump or an app's view tree.
    // Ignore unknown fields, reject malformed or ambiguous frames and retain only the input sequence.
    static Editor read(byte[] bytes, int length, int display, int user, String pkg) {
        if (length <= 0 || length > bytes.length || display <= 0 || user < 0 || pkg == null || pkg.isEmpty())
            return null;
        try {
            ByteBuffer trace = ByteBuffer.wrap(bytes, 0, length).order(ByteOrder.LITTLE_ENDIAN);
            if (trace.get() != 9 || trace.getLong() != 0x45434152544d4d49L) return null; // IMMTRACE
            ByteBuffer entry = message(trace, 2);
            ByteBuffer state = message(entry, 3);
            boolean client = false, shown = false;
            int sequence = 0;
            boolean search = false;
            while (state.hasRemaining()) {
                int tag = varint(state);
                switch (tag) {
                    case 26 -> { // cur_client
                        if (client || !matchesClient(string(state), display, user)) return null;
                        client = true;
                    }
                    case 16 -> { // cur_seq
                        if (sequence != 0) return null;
                        sequence = varint(state);
                    }
                    case 58 -> { // cur_attribute
                        if (search || !searchField(block(state), pkg)) return null;
                        search = true;
                    }
                    case 96 -> shown |= varint(state) != 0; // input_shown
                    default -> skip(state, tag);
                }
            }
            return client && sequence > 0 && search ? new Editor(sequence, shown) : null;
        } catch (IllegalArgumentException | java.nio.BufferUnderflowException malformed) {
            return null;
        }
    }

    private static boolean matchesClient(String client, int display, int user) {
        if (!client.endsWith(" mSelfReportedDisplayId=" + display + "}")) return false;
        int start = client.indexOf(" mUid=");
        if (start < 0) return false;
        int end = client.indexOf(' ', start + 6);
        if (end < 0) return false;
        int uid = Integer.parseInt(client.substring(start + 6, end));
        return uid >= 0 && uid / 100000 == user;
    }

    private static boolean searchField(ByteBuffer info, String pkg) {
        boolean text = false, search = false, owner = false;
        while (info.hasRemaining()) {
            int tag = varint(info);
            switch (tag) {
                case 8 -> {
                    int type = varint(info);
                    int variation = type & InputType.TYPE_MASK_VARIATION;
                    text = (type & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT
                            && (variation == InputType.TYPE_TEXT_VARIATION_NORMAL
                            || variation == InputType.TYPE_TEXT_VARIATION_FILTER
                            || variation == InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT);
                }
                case 16 -> search = (varint(info) & EditorInfo.IME_MASK_ACTION) == EditorInfo.IME_ACTION_SEARCH;
                case 34 -> owner = pkg.equals(string(info));
                default -> skip(info, tag);
            }
        }
        return text && search && owner;
    }

    private static ByteBuffer message(ByteBuffer source, int field) {
        ByteBuffer found = null;
        while (source.hasRemaining()) {
            int tag = varint(source);
            if (tag == (field << 3 | 2)) {
                if (found != null) throw new IllegalArgumentException();
                found = block(source);
            } else skip(source, tag);
        }
        if (found == null) throw new IllegalArgumentException();
        return found;
    }

    private static String string(ByteBuffer source) {
        ByteBuffer bytes = block(source);
        return new String(bytes.array(), bytes.arrayOffset(), bytes.remaining(), StandardCharsets.UTF_8);
    }

    private static ByteBuffer block(ByteBuffer source) {
        int size = varint(source);
        if (size < 0 || size > source.remaining()) throw new IllegalArgumentException();
        ByteBuffer child = source.slice();
        child.limit(size);
        source.position(source.position() + size);
        return child;
    }

    private static void skip(ByteBuffer source, int tag) {
        if (tag < 8) throw new IllegalArgumentException();
        switch (tag & 7) {
            case 0 -> varint64(source);
            case 1 -> source.getLong();
            case 2 -> block(source);
            case 5 -> source.getInt();
            default -> throw new IllegalArgumentException();
        }
    }

    private static int varint(ByteBuffer source) {
        long value = varint64(source);
        if (value < Integer.MIN_VALUE || value > 0xffffffffL) throw new IllegalArgumentException();
        return (int) value;
    }

    private static long varint64(ByteBuffer source) {
        long value = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            int b = source.get() & 255;
            if (shift == 63 && b > 1) throw new IllegalArgumentException();
            value |= (long) (b & 127) << shift;
            if (b < 128) return value;
        }
        throw new IllegalArgumentException();
    }
}
