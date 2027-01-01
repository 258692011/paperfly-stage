package cn.paperfly.workbench.external;

/**
 * Pure-Java double-tap wake recognizer and window brightness guard for the pitch-black OLED
 * power-save screen. Rejects single taps, long presses, drags, multi-touch/palm contacts, and
 * cancelled gestures so accidental touches during extended gaming sessions never wake the phone
 * or leak clicks into the external output.
 */
public final class BlackoutWakeGesture {
    static final long MAX_TAP_DURATION_MS = 350L;
    static final long DOUBLE_TAP_TIMEOUT_MS = 400L;

    private final float tapSlopSq;
    private final float doubleTapSlopSq;

    private boolean tracking;
    private boolean moved;
    private boolean multiTouch;
    private float downX, downY;
    private long downTime;

    private boolean hasFirstTap;
    private float firstTapX, firstTapY;
    private long firstTapUpTime;

    public BlackoutWakeGesture(float touchSlopPx, float density) {
        float safeDensity = Math.max(1f, density);
        float tapSlop = Math.max(Math.max(0f, touchSlopPx), 12f * safeDensity);
        float doubleTapSlop = Math.max(tapSlop * 2f, 100f * safeDensity);
        this.tapSlopSq = tapSlop * tapSlop;
        this.doubleTapSlopSq = doubleTapSlop * doubleTapSlop;
    }

    public void onDown(float x, float y, int pointerCount, long timeMs) {
        tracking = true;
        downX = x;
        downY = y;
        downTime = timeMs;
        moved = false;
        multiTouch = pointerCount > 1;
        if (multiTouch) {
            hasFirstTap = false;
        }
    }

    public void onPointerDown() {
        multiTouch = true;
        hasFirstTap = false;
    }

    public void onMove(float x, float y) {
        if (!tracking || moved) return;
        float dx = x - downX;
        float dy = y - downY;
        if (dx * dx + dy * dy > tapSlopSq) {
            moved = true;
        }
    }

    /** Returns true when a clean double-tap completes and should wake the local screen. */
    public boolean onUp(float x, float y, long timeMs) {
        if (!tracking) return false;
        onMove(x, y);
        tracking = false;
        long duration = timeMs - downTime;
        if (multiTouch || moved || duration < 0L || duration > MAX_TAP_DURATION_MS) {
            hasFirstTap = false;
            return false;
        }
        if (hasFirstTap) {
            long gap = downTime - firstTapUpTime;
            float dx = downX - firstTapX;
            float dy = downY - firstTapY;
            if (gap >= 0L && gap <= DOUBLE_TAP_TIMEOUT_MS && dx * dx + dy * dy <= doubleTapSlopSq) {
                reset();
                return true;
            }
        }
        hasFirstTap = true;
        firstTapX = downX;
        firstTapY = downY;
        firstTapUpTime = timeMs;
        return false;
    }

    public void onCancel() {
        reset();
    }

    public void reset() {
        tracking = false;
        moved = false;
        multiTouch = false;
        hasFirstTap = false;
        downX = downY = firstTapX = firstTapY = 0f;
        downTime = firstTapUpTime = 0L;
    }

    /**
     * While blackout is active, non-mouse finger touches on the phone screen must stay isolated in
     * the blackout surface so accidental contacts never cancel an ongoing physical mouse drag.
     */
    public static boolean shouldIsolateTouchFromCompanion(boolean blackoutActive, boolean localMouse) {
        return blackoutActive && !localMouse;
    }

    /**
     * Prevents accidental phone-screen finger touches during blackout from cancelling an in-flight
     * phone-IME dismissal and its external focus restoration callback.
     */
    public static boolean shouldCancelTapRecoveryOnPhoneDown(boolean blackoutActive, boolean localMouse) {
        return !blackoutActive || localMouse;
    }

    /** Blocks phone soft-keyboard recovery while blackout is active so the OLED screen stays black. */
    public static boolean allowPhoneImeRecovery(boolean privacyCurtain, boolean reconnecting,
                                                boolean deckAttached, boolean guideVisible,
                                                boolean blackoutActive, boolean editingCompanionText,
                                                boolean usesPhoneKeyboard) {
        return !privacyCurtain && !reconnecting && deckAttached && !guideVisible
                && !blackoutActive && !editingCompanionText && usesPhoneKeyboard;
    }

    /** Determines whether a fallback phone IME that appeared during blackout should be dismissed. */
    public static boolean shouldDismissPhoneImeOnShown(boolean blackoutActive, boolean rebinding,
                                                       boolean externalActive, boolean imeVisible,
                                                       boolean editingCompanionText) {
        return blackoutActive && !rebinding && externalActive && imeVisible && !editingCompanionText;
    }

    /** Exits local blackout whenever the host leaves foreground or opens a local phone dialog. */
    public static boolean shouldExitOnHostInterrupt(boolean blackoutActive, boolean hostInterrupt) {
        return blackoutActive && hostInterrupt;
    }

    /** Pure-Java capture/restore guard for local blackout window brightness. */
    public static final class BrightnessState {
        public static final float OVERRIDE_NONE = -1.0f;
        public static final float OVERRIDE_OFF = 0.0f;

        private boolean applied;
        private float saved = OVERRIDE_NONE;

        public boolean isApplied() {
            return applied;
        }

        /** Captures the pre-blackout brightness on initial entry and returns the blackout level. */
        public float enter(float currentBrightness) {
            if (!applied) {
                saved = currentBrightness > OVERRIDE_OFF && currentBrightness <= 1.0f
                        ? currentBrightness : OVERRIDE_NONE;
                applied = true;
            }
            return OVERRIDE_OFF;
        }

        /** Restores the captured brightness on exit, or returns NaN if blackout was not applied. */
        public float exit() {
            if (!applied) return Float.NaN;
            applied = false;
            float restore = saved;
            saved = OVERRIDE_NONE;
            return restore;
        }
    }
}
