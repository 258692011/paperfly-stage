package cn.paperfly.workbench;

import java.util.function.Predicate;

/** Where Android should render the keyboard. The app always owns the input connection. */
enum LiveImePolicy {
    SYSTEM(-1), LOCAL(0), PHONE(1);

    // The service may update some displays and fail on others in the same session.
    static final int CHANGED = 1;
    static final int FAILED = 2;
    final int value;

    LiveImePolicy(int value) {
        this.value = value;
    }

    static LiveImePolicy forDisplay(boolean trusted, boolean stableCanvas, boolean extended) {
        if (!trusted) return SYSTEM;
        return stableCanvas || extended ? PHONE : LOCAL;
    }

    // Both new windows and replacement displays are configured before a task can bind input.
    static LiveImePolicy configure(boolean trusted, boolean extended, Predicate<LiveImePolicy> apply) {
        LiveImePolicy policy = forDisplay(trusted, false, extended);
        if (policy == SYSTEM || apply.test(policy)) return policy;
        if (policy == PHONE) apply.test(LOCAL);
        return LOCAL;
    }

    int change(boolean stableCanvas, boolean extended, Predicate<LiveImePolicy> apply) {
        LiveImePolicy next = forDisplay(this != SYSTEM, stableCanvas, extended);
        if (next == this) return 0;
        return apply.test(next) ? CHANGED : FAILED;
    }

    boolean phoneImeFailed(boolean extended) {
        return extended && this == LOCAL;
    }

    static boolean needsRebind(int result, boolean extended) {
        // Even a rejected restore can leave the phone keyboard over the local workspace.
        return (result & CHANGED) != 0 || (!extended && (result & FAILED) != 0);
    }

    int keyboardDisplay(int appDisplay) {
        return this == PHONE ? 0 : appDisplay;
    }

    int layoutDisplay(int appDisplay, boolean extended) {
        // The phone keyboard never covers content on the external monitor.
        return extended ? appDisplay : keyboardDisplay(appDisplay);
    }

    boolean settleFocus(boolean extended) {
        // A touchpad tap also transfers shared focus from the phone back to the app.
        return this == LOCAL || extended;
    }
}
