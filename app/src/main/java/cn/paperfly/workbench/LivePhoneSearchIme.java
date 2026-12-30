package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.os.Build;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;

/** Service-side check, only on the layout worker after a tap in an owned, focused window. */
final class LivePhoneSearchIme {
    private LivePhoneSearchIme() {}

    @SuppressLint("PrivateApi")
    static PhoneSearchIme.Editor read(int display, int user, String pkg) {
        if (!PhoneSearchIme.affected(Build.MANUFACTURER, Build.DEVICE, Build.VERSION.SDK_INT)) return null;
        try {
            IBinder imms = (IBinder) Class.forName("android.os.ServiceManager")
                    .getMethod("getService", String.class).invoke(null, "input_method");
            if (imms == null) return null;
            ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
            try (ParcelFileDescriptor reader = pipe[0]) {
                try (ParcelFileDescriptor writer = pipe[1]) {
                    imms.dumpAsync(writer.getFileDescriptor(), new String[]{"--proto"});
                }
                StructPollfd poll = new StructPollfd();
                poll.fd = reader.getFileDescriptor();
                poll.events = (short) OsConstants.POLLIN;
                if (Os.poll(new StructPollfd[]{poll}, 40) != 1) return null;
                // One small snapshot fits in an atomic pipe write. Fail closed on larger replies.
                byte[] bytes = new byte[4096];
                int count = Os.read(poll.fd, bytes, 0, bytes.length);
                return count < bytes.length ? PhoneSearchIme.read(bytes, count, display, user, pkg) : null;
            }
        } catch (Exception | LinkageError unsupported) {
            return null;
        }
    }
}
