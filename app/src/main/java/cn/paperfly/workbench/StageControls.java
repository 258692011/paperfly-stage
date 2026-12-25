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
import cn.paperfly.workbench.model.FloatingHubConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Unified customizable control capsule docked in the open space above the left/right Stage rail
 * (both normal and workspace-fullscreen). Renders the exact same 1..4 actions configured in
 * {@link FloatingHubConfig} — horizontal on wide rails, vertical on narrow portrait rails —
 * without dropping buttons or adding hardcoded navigation extras.
 */
@SuppressLint("ViewConstructor")
final class StageControls extends FrameLayout {
    private static final int STRIP_HEIGHT_DP = 48;
    private static final int VERTICAL_WIDTH_DP = 44;
    private static final int PILL_RADIUS_DP = 18;
    private static final int BUTTON_RADIUS_DP = 15;
    private static final int STRIP_INSET_X_DP = 2;
    private static final int STRIP_INSET_Y_DP = 6;
    private static final int STRIP_PAD_DP = 5;
    private static final int ACTION_SIZE_DP = 38;
    private static final int ICON_DP = 19;

    private final LinearLayout strip;
    private final BiConsumer<FloatingHubConfig.Action, View> onAction;
    private final Consumer<View> onOpenEditor;
    private final int chromeDescendantFocusability = getDescendantFocusability();
    private FloatingHubConfig config = FloatingHubConfig.DEFAULT;
    private List<FloatingHubConfig.Action> builtActions;
    private boolean chromeInteractive = true;
    private boolean verticalLayout;
    private int lastAvailableWidthPx;
    private String currentAppName = "";
    private boolean railActiveOn;
    private boolean railActiveEditable = true;
    private String railActiveDescription = FloatingHubConfig.Action.RAIL_ACTIVE.label;

    StageControls(Context c, BiConsumer<FloatingHubConfig.Action, View> onAction,
                  Consumer<View> onOpenEditor) {
        super(c);
        this.onAction = onAction;
        this.onOpenEditor = onOpenEditor;
        strip = new LinearLayout(c);
        strip.setGravity(Gravity.CENTER);
        strip.setElevation(dp(4));
        addView(strip, new LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP));
        rebuild(false);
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

    void applyConfig(FloatingHubConfig next) {
        FloatingHubConfig resolved = next == null ? FloatingHubConfig.DEFAULT : next;
        if (resolved.actions.equals(config.actions)) {
            config = resolved;
            return;
        }
        config = resolved;
        if (lastAvailableWidthPx > 0) fit(lastAvailableWidthPx);
        else rebuild(verticalLayout);
    }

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
        currentAppName = name == null ? "" : name;
        for (int i = 0; i < strip.getChildCount(); i++) {
            View child = strip.getChildAt(i);
            if (child.getTag() == FloatingHubConfig.Action.MENU) {
                if (currentAppName.isEmpty()) {
                    child.setContentDescription(getContext().getString(R.string.stage_menu_description));
                    child.setTooltipText(getContext().getString(R.string.stage_menu_description));
                } else {
                    child.setContentDescription(getContext().getString(R.string.stage_menu_current_app, currentAppName));
                    child.setTooltipText(getContext().getString(R.string.stage_menu_tooltip, currentAppName));
                }
            }
        }
    }

    int desiredHeightPx(int availableWidthPx) {
        boolean vertical = shouldStackVertically(availableWidthPx, config.actions.size());
        if (!vertical) return dp(STRIP_HEIGHT_DP);
        int count = config.actions.size();
        return count * dp(ACTION_SIZE_DP) + dp(STRIP_PAD_DP * 2 + 8);
    }

    void fit(int widthPx) {
        lastAvailableWidthPx = widthPx;
        boolean vertical = shouldStackVertically(widthPx, config.actions.size());
        rebuild(vertical);
    }

    private boolean shouldStackVertically(int availableWidthPx, int count) {
        if (count <= 1) return false;
        int neededHorizontal = count * dp(ACTION_SIZE_DP) + dp(STRIP_PAD_DP * 2 + STRIP_INSET_X_DP * 2);
        return availableWidthPx > 0 && availableWidthPx < neededHorizontal;
    }

    private void rebuild(boolean vertical) {
        if (builtActions != null && builtActions.equals(config.actions) && verticalLayout == vertical) {
            return;
        }
        builtActions = new ArrayList<>(config.actions);
        verticalLayout = vertical;
        Context c = getContext();
        strip.removeAllViews();
        strip.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        if (vertical) {
            strip.setBackground(insetChrome(WorkbenchUi.glassBorderless(c, PILL_RADIUS_DP), 0, 2));
            strip.setPadding(dp(3), dp(STRIP_PAD_DP), dp(3), dp(STRIP_PAD_DP));
            strip.setLayoutParams(new LayoutParams(dp(VERTICAL_WIDTH_DP), -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP));
        } else {
            strip.setBackground(insetChrome(WorkbenchUi.glassBorderless(c, PILL_RADIUS_DP), STRIP_INSET_X_DP, STRIP_INSET_Y_DP));
            strip.setPadding(dp(STRIP_PAD_DP), 0, dp(STRIP_PAD_DP), 0);
            strip.setLayoutParams(new LayoutParams(-2, dp(STRIP_HEIGHT_DP), Gravity.CENTER));
        }

        List<FloatingHubConfig.Action> actions = vertical ? config.verticalOrderedActions() : config.actions;
        boolean single = actions.size() == 1;
        int btnW = dp(ACTION_SIZE_DP);
        int btnH = vertical ? dp(ACTION_SIZE_DP) : dp(STRIP_HEIGHT_DP);
        for (int i = 0; i < actions.size(); i++) {
            FloatingHubConfig.Action action = actions.get(i);
            boolean isMenu = action == FloatingHubConfig.Action.MENU;
            FrameLayout btn = new FrameLayout(c);
            btn.setTag(action);
            int fill = (isMenu && !single) ? 0x1cffffff : 0;
            btn.setBackground(vertical
                    ? WorkbenchUi.touch(c, fill, BUTTON_RADIUS_DP)
                    : insetChrome(WorkbenchUi.touch(c, fill, BUTTON_RADIUS_DP), 2, 9));
            btn.setFocusable(true);
            String desc = action.label;
            if (isMenu && !currentAppName.isEmpty()) {
                desc = c.getString(R.string.stage_menu_current_app, currentAppName);
            }
            btn.setContentDescription(desc);
            btn.setTooltipText(action.label);
            ImageView icon = WorkbenchUi.icon(c, WorkbenchFloatingHub.iconFor(action), WorkbenchUi.INK);
            btn.addView(icon, new LayoutParams(dp(ICON_DP), dp(ICON_DP), Gravity.CENTER));
            btn.setOnClickListener(v -> {
                if (onAction != null) onAction.accept(action, strip);
            });
            if (onOpenEditor != null) {
                btn.setOnLongClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    onOpenEditor.accept(strip);
                    return true;
                });
            }
            strip.addView(btn, new LinearLayout.LayoutParams(btnW, btnH));
        }
        applyRailActiveStateToButton();
    }

    void setRailActiveState(boolean active, boolean editable, String description) {
        String resolvedDesc = description == null || description.isEmpty()
                ? FloatingHubConfig.Action.RAIL_ACTIVE.label : description;
        if (railActiveOn == active && railActiveEditable == editable
                && java.util.Objects.equals(railActiveDescription, resolvedDesc)) {
            return;
        }
        railActiveOn = active;
        railActiveEditable = editable;
        railActiveDescription = resolvedDesc;
        applyRailActiveStateToButton();
    }

    private void applyRailActiveStateToButton() {
        Context c = getContext();
        boolean highlighted = railActiveEditable && railActiveOn;
        int tint = highlighted ? WorkbenchUi.ON_ACCENT : WorkbenchUi.INK;
        int fill = highlighted ? WorkbenchUi.ACCENT : 0;
        for (int i = 0; i < strip.getChildCount(); i++) {
            View child = strip.getChildAt(i);
            if (child.getTag() != FloatingHubConfig.Action.RAIL_ACTIVE || !(child instanceof FrameLayout)) continue;
            FrameLayout btn = (FrameLayout) child;
            btn.setBackground(verticalLayout
                    ? WorkbenchUi.touch(c, fill, BUTTON_RADIUS_DP)
                    : insetChrome(WorkbenchUi.touch(c, fill, BUTTON_RADIUS_DP), 2, 9));
            btn.setAlpha(railActiveEditable ? 1f : 0.45f);
            btn.setContentDescription(railActiveDescription);
            btn.setTooltipText(railActiveDescription);
            if (btn.getChildCount() > 0 && btn.getChildAt(0) instanceof ImageView) {
                ((ImageView) btn.getChildAt(0)).setImageDrawable(new WorkbenchIcon(WorkbenchIcon.Kind.LIVE, tint));
            }
        }
    }

    private Drawable insetChrome(Drawable drawable, int insetX, int insetY) {
        return new InsetDrawable(drawable, dp(insetX), dp(insetY), dp(insetX), dp(insetY));
    }

    private int dp(float value) { return WorkbenchUi.dp(getContext(), value); }
}
