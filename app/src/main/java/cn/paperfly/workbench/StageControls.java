package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;

/** Soft pill navigation fitted to the rail above the app cards, harmonised with the Dock. */
@SuppressLint("ViewConstructor")
final class StageControls extends FrameLayout {
    private static final int STRIP_HEIGHT_DP = 48;
    private static final int PILL_RADIUS_DP = 18;
    private static final int BUTTON_RADIUS_DP = 15;
    private static final int STRIP_INSET_X_DP = 2;
    private static final int STRIP_INSET_Y_DP = 6;
    private static final int STRIP_PAD_X_DP = 5;
    private static final int BUTTON_INSET_X_DP = 2;
    private static final int BUTTON_INSET_Y_DP = 9;
    private static final int ACTION_WIDTH_DP = 38;
    private static final int TWO_BUTTONS_MIN_DP = 84;
    private static final int THREE_BUTTONS_MIN_DP = 112;
    private static final int ICON_DP = 19;

    private final LinearLayout strip;
    private final FrameLayout menuButton;
    private final ImageButton backButton, modeButton;
    private final int chromeDescendantFocusability = getDescendantFocusability();
    private boolean chromeInteractive = true;
    private boolean singleButtonMode;

    StageControls(Context c, Runnable back, Runnable openMenu) {
        this(c, back, openMenu, null);
    }

    StageControls(Context c, Runnable back, Runnable openMenu, Runnable switchMode) {
        super(c);
        strip = new LinearLayout(c);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setBackground(insetChrome(WorkbenchUi.glassBorderless(c, PILL_RADIUS_DP), STRIP_INSET_X_DP, STRIP_INSET_Y_DP));
        // Insets shape the 36dp visual pill while preserving the 48dp touch height.
        strip.setPadding(dp(STRIP_PAD_X_DP), 0, dp(STRIP_PAD_X_DP), 0);
        strip.setElevation(dp(4));

        backButton = WorkbenchUi.iconButton(c, WorkbenchIcon.Kind.BACK, c.getString(R.string.stage_back_home));
        backButton.setBackground(insetChrome(WorkbenchUi.touch(c, 0, BUTTON_RADIUS_DP), BUTTON_INSET_X_DP, BUTTON_INSET_Y_DP));
        backButton.setPadding(dp(9), dp(14), dp(9), dp(14));
        backButton.setOnClickListener(v -> back.run());
        strip.addView(backButton, actionSize());

        boolean modeAvailable = switchMode != null;
        String modeLabel = c.getString(modeAvailable ? R.string.stage_switch_mode : R.string.stage_switch_mode_unavailable);
        modeButton = WorkbenchUi.iconButton(c, WorkbenchIcon.Kind.MULTITASK, modeLabel);
        modeButton.setBackground(insetChrome(WorkbenchUi.touch(c, 0, BUTTON_RADIUS_DP), BUTTON_INSET_X_DP, BUTTON_INSET_Y_DP));
        modeButton.setPadding(dp(9), dp(14), dp(9), dp(14));
        if (modeAvailable) {
            modeButton.setOnClickListener(v -> switchMode.run());
        } else {
            modeButton.setEnabled(false);
            modeButton.setFocusable(false);
            modeButton.setAlpha(.4f);
        }
        strip.addView(modeButton, actionSize());

        menuButton = new FrameLayout(c);
        menuButton.setBackground(insetChrome(WorkbenchUi.touch(c, 0x1cffffff, BUTTON_RADIUS_DP), BUTTON_INSET_X_DP, BUTTON_INSET_Y_DP));
        menuButton.setFocusable(true);
        menuButton.setOnClickListener(v -> openMenu.run());
        menuButton.setContentDescription(c.getString(R.string.stage_menu_description));
        menuButton.setTooltipText(c.getString(R.string.stage_menu_description));
        ImageView icon = WorkbenchUi.icon(c, WorkbenchIcon.Kind.MENU, WorkbenchUi.INK);
        menuButton.addView(icon, new FrameLayout.LayoutParams(dp(ICON_DP), dp(ICON_DP), Gravity.CENTER));
        strip.addView(menuButton, actionSize());
        addView(strip, new LayoutParams(-2, dp(STRIP_HEIGHT_DP), Gravity.CENTER));
    }

    /** Dual pill in phone portrait side rail: fixed menu button + customizable shortcut (auto-orients when wide enough). */
    @SuppressLint("ViewConstructor")
    static final class PhoneActionPair extends LinearLayout {
        private final ImageButton open;
        private final ImageButton secondary;
        private WorkbenchIcon.Kind boundIcon;
        private String boundLabel;
        private boolean boundActive;
        private boolean boundEnabled = true;
        private boolean horizontal;

        PhoneActionPair(Context context, Runnable menu, Runnable secondaryAction, Runnable secondaryLongPress) {
            super(context);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            addActionDivider(this);
            setClipToOutline(true);
            setBackground(WorkbenchUi.glass(context, StageLayout.ACTION_BUTTON_DP / 2f));
            setElevation(WorkbenchUi.dp(context, 4));
            open = action(context, WorkbenchIcon.Kind.MENU, R.string.stage_menu_description, menu);
            secondary = action(context, WorkbenchIcon.Kind.PHYSICAL_SCREEN, R.string.stage_physical, secondaryAction);
            if (secondaryLongPress != null) {
                secondary.setOnLongClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    secondaryLongPress.run();
                    return true;
                });
            }
            addView(open, new LayoutParams(-1, 0, 1));
            addView(secondary, new LayoutParams(-1, 0, 1));
        }

        void setHorizontal(boolean value) {
            if (horizontal == value) return;
            horizontal = value;
            setOrientation(value ? HORIZONTAL : VERTICAL);
            addActionDivider(this);
            updateChildOrientation(open, value);
            updateChildOrientation(secondary, value);
        }

        private static void updateChildOrientation(View child, boolean horizontal) {
            LayoutParams lp = (LayoutParams) child.getLayoutParams();
            int width = horizontal ? 0 : LayoutParams.MATCH_PARENT;
            int height = horizontal ? LayoutParams.MATCH_PARENT : 0;
            if (lp.width != width || lp.height != height || lp.weight != 1f) {
                lp.width = width;
                lp.height = height;
                lp.weight = 1f;
                child.setLayoutParams(lp);
            }
        }

        void bindSecondary(WorkbenchIcon.Kind icon, String label, boolean active, boolean enabled) {
            if (icon == boundIcon && active == boundActive && enabled == boundEnabled
                    && java.util.Objects.equals(label, boundLabel)) {
                return;
            }
            boundIcon = icon;
            boundLabel = label;
            boundActive = active;
            boundEnabled = enabled;
            Context c = getContext();
            int tint = active && enabled ? WorkbenchUi.ON_ACCENT : WorkbenchUi.INK;
            secondary.setImageDrawable(new WorkbenchIcon(icon, tint));
            Drawable bg = active && enabled
                    ? new InsetDrawable(WorkbenchUi.touch(c, WorkbenchUi.ACCENT, 15),
                            WorkbenchUi.dp(c, 5), WorkbenchUi.dp(c, 5), WorkbenchUi.dp(c, 5), WorkbenchUi.dp(c, 5))
                    : WorkbenchUi.touch(c, 0, 20);
            secondary.setBackground(bg);
            secondary.setAlpha(enabled ? 1f : .4f);
            secondary.setContentDescription(label);
            secondary.setTooltipText(label);
        }
    }

    /** Keep both actions inside the rail, including the narrow icon-only layout. */
    static PhoneActionPair phoneActions(Context context, Runnable menu, Runnable secondary) {
        return phoneActions(context, menu, secondary, null);
    }

    static PhoneActionPair phoneActions(Context context, Runnable menu, Runnable secondary, Runnable secondaryLongPress) {
        return new PhoneActionPair(context, menu, secondary, secondaryLongPress);
    }

    static void addActionDivider(LinearLayout pair) {
        Context context = pair.getContext();
        int length = WorkbenchUi.dp(context, 20);
        int thickness = Math.max(1, WorkbenchUi.dp(context, .75f));
        GradientDrawable divider = WorkbenchUi.shape(context, WorkbenchUi.RIM, 1);
        if (pair.getOrientation() == LinearLayout.VERTICAL) divider.setSize(length, thickness);
        else divider.setSize(thickness, length);
        pair.setForegroundGravity(Gravity.CENTER);
        pair.setForeground(divider);
    }

    static ImageButton action(Context context, WorkbenchIcon.Kind icon, int label, Runnable command) {
        ImageButton button = WorkbenchUi.iconButton(context, icon, context.getString(label));
        button.setBackground(WorkbenchUi.touch(context, 0, 20));
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        int padding = WorkbenchUi.dp(context, 10);
        button.setPadding(0, padding, 0, padding);
        button.setOnClickListener(view -> command.run());
        return button;
    }

    View menuAnchor() { return strip; }

    void setChromeInteractive(boolean value) {
        if (chromeInteractive == value) return;
        chromeInteractive = value;
        if (!value) clearFocus();
        setDescendantFocusability(value ? chromeDescendantFocusability : FOCUS_BLOCK_DESCENDANTS);
        setImportantForAccessibility(value ? IMPORTANT_FOR_ACCESSIBILITY_AUTO : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        return chromeInteractive && super.dispatchTouchEvent(event);
    }

    @Override public boolean dispatchGenericMotionEvent(MotionEvent event) {
        return chromeInteractive && super.dispatchGenericMotionEvent(event);
    }

    void appName(String name) {
        menuButton.setContentDescription(getContext().getString(R.string.stage_menu_current_app, name));
        menuButton.setTooltipText(getContext().getString(R.string.stage_menu_tooltip, name));
    }

    void fit(int width) {
        int pad = dp(STRIP_PAD_X_DP);
        int inner = Math.max(dp(36), width - 2 * pad - 2 * dp(STRIP_INSET_X_DP));
        boolean showMode = width >= dp(THREE_BUTTONS_MIN_DP);
        boolean showBack = width >= dp(TWO_BUTTONS_MIN_DP);
        int count = 1 + (showBack ? 1 : 0) + (showMode ? 1 : 0);
        int actionWidth = Math.min(dp(ACTION_WIDTH_DP), inner / count);
        int singleWidth = Math.min(dp(44), inner);

        boolean single = count == 1;
        if (singleButtonMode != single) {
            singleButtonMode = single;
            menuButton.setBackground(insetChrome(WorkbenchUi.touch(getContext(), single ? 0 : 0x1cffffff, BUTTON_RADIUS_DP),
                    BUTTON_INSET_X_DP, BUTTON_INSET_Y_DP));
        }
        backButton.setVisibility(showBack ? VISIBLE : GONE);
        modeButton.setVisibility(showMode ? VISIBLE : GONE);
        setActionWidth(backButton, actionWidth);
        setActionWidth(modeButton, actionWidth);
        setActionWidth(menuButton, single ? singleWidth : actionWidth);
    }

    private LinearLayout.LayoutParams actionSize() {
        return new LinearLayout.LayoutParams(dp(ACTION_WIDTH_DP), dp(STRIP_HEIGHT_DP));
    }

    private Drawable insetChrome(Drawable drawable, int insetX, int insetY) {
        return new InsetDrawable(drawable, dp(insetX), dp(insetY), dp(insetX), dp(insetY));
    }

    private static void setActionWidth(View view, int width) {
        LinearLayout.LayoutParams size = (LinearLayout.LayoutParams) view.getLayoutParams();
        if (size.width == width) return;
        size.width = width;
        view.setLayoutParams(size);
    }

    private int dp(float value) { return WorkbenchUi.dp(getContext(), value); }
}
