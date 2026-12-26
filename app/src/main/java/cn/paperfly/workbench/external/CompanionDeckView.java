package cn.paperfly.workbench.external;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import cn.paperfly.workbench.model.WorkspaceMode;
import java.util.EnumMap;
import java.util.Map;

/**
 * Local-screen Companion Input Deck displayed while the Workbench stage runs full-bleed on an
 * external monitor. Provides:
 * 1) Precision touchpad with multi-finger gestures & mouse buttons
 * 2) Local IME text relay (supporting Chinese/voice/emoji) + virtual full keyboard
 * 3) Quick control / macro deck
 * 4) Pure-black OLED power-save touchpad overlay
 */
public final class CompanionDeckView extends FrameLayout {
    public interface Actions {
        void onCursorMove(float x, float y, boolean dragging);
        void onPrimaryClick(float x, float y);
        void onPrimaryDragStart(float x, float y);
        void onPrimaryDragMove(float x, float y);
        void onPrimaryDragEnd(float x, float y, boolean cancel);
        void onSecondaryClick(float x, float y);
        void onScroll(float x, float y, float hScroll, float vScroll);
        void onThreeFingerSwipe(TrackpadEngine.SwipeDirection direction);
        boolean onRelayText(String text, boolean appendEnter);
        void onVirtualKey(int keyCode, int metaState);
        void onBackApp();
        void onCycleWindow(boolean reverse);
        void onToggleFullscreen();
        void onSelectWorkspaceMode(WorkspaceMode mode);
        void onOpenMenu();
        void onPickApp();
        void onOpenCombinations();
        void onOpenAppearance();
        void onOpenExternalSettings();
        void onChangeScale(ExternalDisplayPolicy.DisplayScale scale);
        void onChangeActiveAppScale(ExternalDisplayPolicy.AppScalePreset preset);
        void onTogglePrivacyCurtain();
        void onSwitchToMirror();
        void onLocalImeEditingChanged(boolean editing);
        void onBlackoutChanged(boolean blackout);
    }

    private static final int BG_PAGE = 0xFF0E1014;
    private static final int BG_SURFACE = 0xFF181C23;
    private static final int BG_TILE = 0xFF20252F;
    private static final int BG_PAD = 0xFF14181F;
    private static final int STROKE_SUBTLE = 0x26FFFFFF;
    private static final int ACCENT = 0xFFE7EEFB;
    private static final int ON_ACCENT = 0xFF141820;
    private static final int INK = 0xFFF2F5FA;
    private static final int MUTED = 0xA8C8D0DC;

    private final Actions actions;
    private final TrackpadEngine trackpad;
    private final LinearLayout mainColumn;
    private final TextView displayBadge;
    private final TextView activeAppLabel;
    private final Map<ExternalDisplayPolicy.DeckTab, TextView> tabButtons = new EnumMap<>(ExternalDisplayPolicy.DeckTab.class);
    private final Map<WorkspaceMode, TextView> modeButtons = new EnumMap<>(WorkspaceMode.class);
    private final Map<ExternalDisplayPolicy.DisplayScale, TextView> scaleButtons =
            new EnumMap<>(ExternalDisplayPolicy.DisplayScale.class);
    private final Map<ExternalDisplayPolicy.AppScalePreset, TextView> appScaleButtons =
            new EnumMap<>(ExternalDisplayPolicy.AppScalePreset.class);
    private final FrameLayout contentHost;

    private final LinearLayout touchpadTab;
    private final LinearLayout keyboardTab;
    private final ScrollView shortcutsTab;
    private final FrameLayout blackoutOverlay;

    private TextView privacyButton;
    private TextView appScaleHeading;
    private TextView dragLockButton;
    private TextView touchpadHint;
    private EditText relayInput;
    private PickerSearchInput pickerSearch;
    private boolean pendingDraft;
    private boolean ctrlLocked, altLocked, shiftLocked;
    private TextView ctrlKeyView, altKeyView, shiftKeyView;
    private ExternalDisplayPolicy.DeckTab activeTab = ExternalDisplayPolicy.DeckTab.TOUCHPAD;
    private WorkspaceMode activeWorkspaceMode = WorkspaceMode.PC_DESKTOP;
    private ExternalDisplayPolicy.DisplayScale activeDisplayScale = ExternalDisplayPolicy.DisplayScale.STANDARD;
    private ExternalDisplayPolicy.AppScalePreset activeAppScale = ExternalDisplayPolicy.AppScalePreset.AUTO;
    private boolean privacyCurtainActive;
    private boolean blackoutActive;

    public CompanionDeckView(Context context, Actions actions) {
        super(context);
        this.actions = actions;
        setBackgroundColor(BG_PAGE);
        setClickable(true);
        setFocusableInTouchMode(true);

        float density = context.getResources().getDisplayMetrics().density;
        int slop = ViewConfiguration.get(context).getScaledTouchSlop();
        this.trackpad = new TrackpadEngine(slop, density, new TrackpadEngine.Listener() {
            @Override public void onCursorMoved(float x, float y, boolean dragging) {
                actions.onCursorMove(x, y, dragging);
            }
            @Override public void onPrimaryClick(float x, float y) { actions.onPrimaryClick(x, y); }
            @Override public void onPrimaryDragStart(float x, float y) {
                updateDragLockVisual();
                actions.onPrimaryDragStart(x, y);
            }
            @Override public void onPrimaryDragMove(float x, float y) { actions.onPrimaryDragMove(x, y); }
            @Override public void onPrimaryDragEnd(float x, float y, boolean cancel) {
                updateDragLockVisual();
                actions.onPrimaryDragEnd(x, y, cancel);
            }
            @Override public void onSecondaryClick(float x, float y) { actions.onSecondaryClick(x, y); }
            @Override public void onScroll(float x, float y, float hScroll, float vScroll) {
                actions.onScroll(x, y, hScroll, vScroll);
            }
            @Override public void onThreeFingerSwipe(TrackpadEngine.SwipeDirection direction) {
                actions.onThreeFingerSwipe(direction);
            }
        });

        mainColumn = new LinearLayout(context);
        mainColumn.setOrientation(LinearLayout.VERTICAL);
        addView(mainColumn, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Top header bar (monitor status + quick buttons)
        LinearLayout topBar = new LinearLayout(context);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(14), dp(10), dp(14), dp(8));

        LinearLayout titleCol = new LinearLayout(context);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        displayBadge = label("外接显示器 · 已连接", 14, INK, true);
        displayBadge.setSingleLine(true);
        displayBadge.setEllipsize(TextUtils.TruncateAt.END);
        activeAppLabel = label("当前应用：工作台", 11, MUTED, false);
        activeAppLabel.setSingleLine(true);
        activeAppLabel.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(displayBadge);
        titleCol.addView(activeAppLabel);
        topBar.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        privacyButton = pillButton("遮屏", BG_TILE, INK, actions::onTogglePrivacyCurtain);
        topBar.addView(privacyButton, marginLeft(dp(6)));
        topBar.addView(pillButton("省电", BG_TILE, INK, () -> setBlackout(true)), marginLeft(dp(6)));
        topBar.addView(pillButton("设置", BG_TILE, INK, actions::onOpenExternalSettings), marginLeft(dp(6)));
        topBar.addView(pillButton("退回", 0x33FF8C82, 0xFFFFB2AA, actions::onSwitchToMirror), marginLeft(dp(6)));
        mainColumn.addView(topBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Mode tabs (Touchpad / Keyboard / Shortcuts)
        LinearLayout tabRow = new LinearLayout(context);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(dp(14), dp(2), dp(14), dp(8));
        for (ExternalDisplayPolicy.DeckTab tab : ExternalDisplayPolicy.DeckTab.values()) {
            TextView tabView = pillButton(tab.label, BG_SURFACE, MUTED, () -> selectTab(tab));
            tabView.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(36), 1f);
            if (tabRow.getChildCount() > 0) lp.leftMargin = dp(8);
            tabRow.addView(tabView, lp);
            tabButtons.put(tab, tabView);
        }
        mainColumn.addView(tabRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        contentHost = new FrameLayout(context);
        mainColumn.addView(contentHost, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        touchpadTab = buildTouchpadTab(context);
        keyboardTab = buildKeyboardTab(context);
        shortcutsTab = buildShortcutsTab(context);
        contentHost.addView(touchpadTab, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        contentHost.addView(keyboardTab, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        contentHost.addView(shortcutsTab, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        blackoutOverlay = buildBlackoutOverlay(context);
        blackoutOverlay.setVisibility(GONE);
        addView(blackoutOverlay, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setOnApplyWindowInsetsListener((v, insets) -> {
            applyInsets(insets);
            return insets;
        });

        selectTab(ExternalDisplayPolicy.DeckTab.TOUCHPAD);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        WindowInsets rootInsets = getRootWindowInsets();
        if (rootInsets != null) applyInsets(rootInsets);
        requestApplyInsets();
    }

    private void applyInsets(WindowInsets insets) {
        int left, top, right, bottom;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            android.graphics.Insets bars = insets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
            left = bars.left;
            top = Math.max(bars.top, dp(32));
            right = bars.right;
            bottom = Math.max(bars.bottom, ime.bottom);
        } else {
            left = insets.getSystemWindowInsetLeft();
            top = Math.max(insets.getSystemWindowInsetTop(), dp(32));
            right = insets.getSystemWindowInsetRight();
            bottom = insets.getSystemWindowInsetBottom();
        }
        mainColumn.setPadding(left, top, right, bottom);
    }

    public void updateDisplayInfo(ExternalDisplayPolicy.DisplayInfo info, float sensitivity, boolean naturalScroll) {
        if (info != null) {
            displayBadge.setText("外接大屏 · " + info.summary());
            trackpad.setDisplaySize(info.width, info.height);
        }
        trackpad.setSensitivity(sensitivity);
        trackpad.setNaturalScroll(naturalScroll);
    }

    public void updateActiveApp(String appName) {
        updateActiveApp(appName, activeAppScale);
    }

    public void updateActiveApp(String appName, ExternalDisplayPolicy.AppScalePreset preset) {
        activeAppScale = preset == null ? ExternalDisplayPolicy.AppScalePreset.AUTO : preset;
        activeAppLabel.setText(TextUtils.isEmpty(appName) ? "当前焦点：工作台" : "当前焦点：" + appName);
        if (appScaleHeading != null) {
            appScaleHeading.setText(TextUtils.isEmpty(appName)
                    ? "当前应用独立缩放（打开应用后生效）"
                    : "当前应用独立缩放 · " + appName);
        }
        refreshAppScaleButtons();
    }

    public void updateWorkspaceMode(WorkspaceMode mode) {
        if (mode == null) return;
        activeWorkspaceMode = mode;
        for (Map.Entry<WorkspaceMode, TextView> entry : modeButtons.entrySet()) {
            boolean selected = entry.getKey() == mode;
            entry.getValue().setBackground(rounded(selected ? ACCENT : BG_TILE, selected ? 0x66FFFFFF : STROKE_SUBTLE, 14));
            entry.getValue().setTextColor(selected ? ON_ACCENT : INK);
        }
    }

    public void updateDisplayScale(ExternalDisplayPolicy.DisplayScale scale) {
        activeDisplayScale = scale == null ? ExternalDisplayPolicy.DisplayScale.STANDARD : scale;
        for (Map.Entry<ExternalDisplayPolicy.DisplayScale, TextView> entry : scaleButtons.entrySet()) {
            boolean selected = entry.getKey() == activeDisplayScale;
            entry.getValue().setBackground(rounded(selected ? ACCENT : BG_TILE, selected ? 0x66FFFFFF : STROKE_SUBTLE, 14));
            entry.getValue().setTextColor(selected ? ON_ACCENT : INK);
        }
    }

    public void updatePrivacyCurtain(boolean enabled) {
        privacyCurtainActive = enabled;
        if (privacyButton != null) {
            privacyButton.setText(enabled ? "已遮屏" : "遮屏");
            privacyButton.setBackground(rounded(enabled ? ACCENT : BG_TILE, enabled ? 0x66FFFFFF : STROKE_SUBTLE, 18));
            privacyButton.setTextColor(enabled ? ON_ACCENT : INK);
        }
    }

    private void refreshAppScaleButtons() {
        for (Map.Entry<ExternalDisplayPolicy.AppScalePreset, TextView> entry : appScaleButtons.entrySet()) {
            boolean selected = entry.getKey() == activeAppScale;
            entry.getValue().setBackground(rounded(selected ? ACCENT : BG_TILE, selected ? 0x66FFFFFF : STROKE_SUBTLE, 12));
            entry.getValue().setTextColor(selected ? ON_ACCENT : INK);
        }
    }

    public boolean isBlackout() {
        return blackoutActive;
    }

    public void setBlackout(boolean enabled) {
        if (blackoutActive == enabled) return;
        blackoutActive = enabled;
        if (enabled) clearLocalImeFocus();
        blackoutOverlay.setVisibility(enabled ? VISIBLE : GONE);
        actions.onBlackoutChanged(enabled);
    }

    public boolean isLocalImeFocused() {
        return (relayInput != null && relayInput.hasFocus()) || (pickerSearch != null && pickerSearch.phone.hasFocus());
    }

    public boolean hasPendingDraft() {
        return pendingDraft && !blackoutActive && activeTab == ExternalDisplayPolicy.DeckTab.KEYBOARD
                && relayInput.length() > 0;
    }

    public void resumeDraft() {
        if (hasPendingDraft()) relayInput.requestFocus();
    }

    /** The app picker owns its query. Keep it separate from any unsent manual text. */
    public void setPickerSearch(EditText target) {
        if (target == null && isLocalImeFocused()) {
            // Dismiss the keyboard with the picker. Further hardware keys must not go to
            // the app behind a still-visible, unsent draft.
            if (relayInput.hasFocus()) pendingDraft = relayInput.length() > 0;
            clearLocalImeFocus();
        }
        if (pickerSearch != null) {
            if (pickerSearch.monitor == target) return;
            if (pickerSearch.phone.hasFocus()) clearLocalImeFocus();
            pickerSearch.detach();
            touchpadTab.removeView(pickerSearch.phone);
            pickerSearch = null;
        }
        if (target == null) return;
        pickerSearch = new PickerSearchInput(getContext(), target, () -> {
            if (activeTab != ExternalDisplayPolicy.DeckTab.TOUCHPAD) selectTab(ExternalDisplayPolicy.DeckTab.TOUCHPAD);
        });
        EditText phone = pickerSearch.phone;
        phone.setOnFocusChangeListener(this::onEditorFocusChanged);
        phone.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId != EditorInfo.IME_ACTION_SEARCH) return false;
            clearLocalImeFocus();
            return true;
        });
        phone.setBackground(rounded(BG_SURFACE, STROKE_SUBTLE, 15));
        phone.setTextColor(INK);
        phone.setHintTextColor(MUTED);
        phone.setPadding(dp(14), 0, dp(14), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(44));
        lp.bottomMargin = dp(8);
        touchpadTab.addView(phone, 1, lp);
    }

    private void onEditorFocusChanged(View view, boolean focused) {
        actions.onLocalImeEditingChanged(focused);
        if (focused) PickerSearchInput.showKeyboard((EditText) view);
    }

    public void clearLocalImeFocus() {
        if (!isLocalImeFocused()) return;
        requestFocus();
        InputMethodManager imm = getContext().getSystemService(InputMethodManager.class);
        if (imm != null) imm.hideSoftInputFromWindow(getWindowToken(), 0);
    }

    public void releaseSession() {
        if (blackoutActive) setBlackout(false);
        clearLocalImeFocus();
        setPickerSearch(null);
        trackpad.setDragLocked(false);
        trackpad.onCancel();
    }

    private void selectTab(ExternalDisplayPolicy.DeckTab tab) {
        activeTab = tab;
        if (tab != ExternalDisplayPolicy.DeckTab.KEYBOARD) clearLocalImeFocus();
        touchpadTab.setVisibility(tab == ExternalDisplayPolicy.DeckTab.TOUCHPAD ? VISIBLE : GONE);
        keyboardTab.setVisibility(tab == ExternalDisplayPolicy.DeckTab.KEYBOARD ? VISIBLE : GONE);
        shortcutsTab.setVisibility(tab == ExternalDisplayPolicy.DeckTab.SHORTCUTS ? VISIBLE : GONE);
        for (Map.Entry<ExternalDisplayPolicy.DeckTab, TextView> entry : tabButtons.entrySet()) {
            boolean selected = entry.getKey() == tab;
            entry.getValue().setBackground(rounded(selected ? ACCENT : BG_SURFACE, selected ? 0x55FFFFFF : STROKE_SUBTLE, 18));
            entry.getValue().setTextColor(selected ? ON_ACCENT : MUTED);
        }
    }

    private LinearLayout buildTouchpadTab(Context context) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(14), 0, dp(14), dp(12));

        // Quick action ribbon above touchpad
        HorizontalScrollView stripScroll = new HorizontalScrollView(context);
        stripScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(context);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        addStripAction(strip, "返回", actions::onBackApp);
        addStripAction(strip, "上个应用", () -> actions.onCycleWindow(true));
        addStripAction(strip, "下个应用", () -> actions.onCycleWindow(false));
        addStripAction(strip, "全屏", actions::onToggleFullscreen);
        addStripAction(strip, "菜单", actions::onOpenMenu);
        addStripAction(strip, "添加应用", actions::onPickApp);
        addStripAction(strip, "复制", () -> actions.onVirtualKey(ExternalInputCodec.KEYCODE_C, ExternalInputCodec.META_CTRL_ON));
        addStripAction(strip, "粘贴", () -> actions.onVirtualKey(ExternalInputCodec.KEYCODE_V, ExternalInputCodec.META_CTRL_ON));
        addStripAction(strip, "撤销", () -> actions.onVirtualKey(ExternalInputCodec.KEYCODE_Z, ExternalInputCodec.META_CTRL_ON));
        stripScroll.addView(strip);
        LinearLayout.LayoutParams stripLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stripLp.bottomMargin = dp(8);
        column.addView(stripScroll, stripLp);

        // Touchpad surface
        FrameLayout padFrame = new FrameLayout(context);
        padFrame.setBackground(rounded(BG_PAD, STROKE_SUBTLE, 22));
        padFrame.setClipToOutline(true);
        TouchpadSurfaceView padSurface = new TouchpadSurfaceView(context, trackpad, false);
        padFrame.addView(padSurface, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        touchpadHint = label("单指移动/轻点 · 双击拖移 · 双指右键/滚动 · 三指切窗", 11, 0x66C8D0DC, false);
        touchpadHint.setGravity(Gravity.CENTER);
        LayoutParams hintLp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hintLp.bottomMargin = dp(12);
        padFrame.addView(touchpadHint, hintLp);

        column.addView(padFrame, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom mouse buttons row
        LinearLayout buttonRow = new LinearLayout(context);
        buttonRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        rowLp.topMargin = dp(10);

        TextView leftBtn = mouseButton("左键", BG_TILE, INK, trackpad::triggerPrimaryClick);
        dragLockButton = mouseButton("拖动锁定", BG_SURFACE, MUTED, () -> {
            trackpad.setDragLocked(!trackpad.isDragLocked());
            updateDragLockVisual();
        });
        TextView rightBtn = mouseButton("右键", BG_TILE, INK, trackpad::triggerSecondaryClick);

        buttonRow.addView(leftBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.2f));
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.9f);
        midLp.leftMargin = dp(8);
        midLp.rightMargin = dp(8);
        buttonRow.addView(dragLockButton, midLp);
        buttonRow.addView(rightBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.2f));
        column.addView(buttonRow, rowLp);

        return column;
    }

    private LinearLayout buildKeyboardTab(Context context) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(14), 0, dp(14), dp(12));

        // Local IME relay bar (supports Sogou / WeChat / Gboard / Chinese / Voice input)
        LinearLayout relayCard = new LinearLayout(context);
        relayCard.setOrientation(LinearLayout.HORIZONTAL);
        relayCard.setGravity(Gravity.CENTER_VERTICAL);
        relayCard.setPadding(dp(10), dp(8), dp(10), dp(8));
        relayCard.setBackground(rounded(BG_SURFACE, STROKE_SUBTLE, 18));

        relayInput = new EditText(context);
        relayInput.setHint("用本机输入法输入中文/英文，发送至外屏焦点应用…");
        relayInput.setHintTextColor(MUTED);
        relayInput.setTextColor(INK);
        relayInput.setTextSize(14);
        relayInput.setBackground(null);
        relayInput.setSingleLine(true);
        relayInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        relayInput.setImeOptions(EditorInfo.IME_ACTION_SEND);
        relayInput.setOnFocusChangeListener(this::onEditorFocusChanged);
        relayInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                if (hasPendingDraft()) {
                    Toast.makeText(context, "输入目标已切换，请点「发送」确认", Toast.LENGTH_SHORT).show();
                    return true;
                }
                submitRelayText(false);
                return true;
            }
            return false;
        });
        relayCard.addView(relayInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        relayCard.addView(pillButton("发送", ACCENT, ON_ACCENT, () -> submitRelayText(false)), marginLeft(dp(6)));
        relayCard.addView(pillButton("发送↵", BG_TILE, INK, () -> submitRelayText(true)), marginLeft(dp(6)));
        LinearLayout.LayoutParams relayLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        relayLp.bottomMargin = dp(8);
        column.addView(relayCard, relayLp);

        // Quick edit shortcut strip
        HorizontalScrollView editScroll = new HorizontalScrollView(context);
        editScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout editStrip = new LinearLayout(context);
        editStrip.setOrientation(LinearLayout.HORIZONTAL);
        for (ExternalInputCodec.ShortcutSpec spec : ExternalInputCodec.quickEditShortcuts()) {
            addStripAction(editStrip, spec.label, () -> actions.onVirtualKey(spec.keyCode, spec.metaState));
        }
        editScroll.addView(editStrip);
        LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        editLp.bottomMargin = dp(8);
        column.addView(editScroll, editLp);

        // Compact virtual full keyboard
        ScrollView keysScroll = new ScrollView(context);
        keysScroll.setVerticalScrollBarEnabled(false);
        LinearLayout board = new LinearLayout(context);
        board.setOrientation(LinearLayout.VERTICAL);

        // Function & modifier row
        LinearLayout modRow = keyRow(context);
        addKey(modRow, "Esc", 1f, () -> sendVirtualKey(ExternalInputCodec.KEYCODE_ESCAPE));
        addKey(modRow, "Tab", 1f, () -> sendVirtualKey(ExternalInputCodec.KEYCODE_TAB));
        ctrlKeyView = addStickyModifier(modRow, "Ctrl", () -> { ctrlLocked = !ctrlLocked; refreshModifiers(); });
        altKeyView = addStickyModifier(modRow, "Alt", () -> { altLocked = !altLocked; refreshModifiers(); });
        shiftKeyView = addStickyModifier(modRow, "Shift", () -> { shiftLocked = !shiftLocked; refreshModifiers(); });
        addKey(modRow, "Home", 1f, () -> sendVirtualKey(ExternalInputCodec.KEYCODE_MOVE_HOME));
        addKey(modRow, "End", 1f, () -> sendVirtualKey(ExternalInputCodec.KEYCODE_MOVE_END));
        addKey(modRow, "Del", 1f, () -> sendVirtualKey(ExternalInputCodec.KEYCODE_FORWARD_DEL));
        board.addView(modRow);

        // Number row
        board.addView(asciiRow(context, "1234567890"));
        // QWERTY rows
        board.addView(asciiRow(context, "QWERTYUIOP"));
        board.addView(asciiRow(context, "ASDFGHJKL"));

        LinearLayout bottomAlphaRow = keyRow(context);
        for (int i = 0; i < "ZXCVBNM".length(); i++) {
            final char c = "ZXCVBNM".charAt(i);
            addKey(bottomAlphaRow, String.valueOf(c), 1f, () -> sendAsciiChar(c));
        }
        addKey(bottomAlphaRow, "⌫", 1.5f, () -> sendVirtualKey(ExternalInputCodec.KEYCODE_DEL));
        board.addView(bottomAlphaRow);

        // Space + Enter + Arrow cluster
        LinearLayout bottomRow = keyRow(context);
        addKey(bottomRow, "返回", 1.1f, actions::onBackApp);
        addKey(bottomRow, "空格", 2.8f, () -> sendVirtualKey(ExternalInputCodec.KEYCODE_SPACE));
        addKey(bottomRow, "回车", 1.4f, () -> sendVirtualKey(ExternalInputCodec.KEYCODE_ENTER));
        addKey(bottomRow, "←", 0.9f, () -> sendVirtualKey(ExternalInputCodec.KEYCODE_DPAD_LEFT));
        addKey(bottomRow, "↑", 0.9f, () -> sendVirtualKey(ExternalInputCodec.KEYCODE_DPAD_UP));
        addKey(bottomRow, "↓", 0.9f, () -> sendVirtualKey(ExternalInputCodec.KEYCODE_DPAD_DOWN));
        addKey(bottomRow, "→", 0.9f, () -> sendVirtualKey(ExternalInputCodec.KEYCODE_DPAD_RIGHT));
        board.addView(bottomRow);

        keysScroll.addView(board);
        column.addView(keysScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return column;
    }

    private ScrollView buildShortcutsTab(Context context) {
        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(14), dp(2), dp(14), dp(14));

        column.addView(sectionHeading("外屏工作台模式（七大模式无缝切换）"));
        WorkspaceMode[] allModes = new WorkspaceMode[] {
                WorkspaceMode.PC_DESKTOP, WorkspaceMode.SPATIAL_CANVAS, WorkspaceMode.WORKBENCH_WINDOWS,
                WorkspaceMode.OPEN_CANVAS, WorkspaceMode.STAGE, WorkspaceMode.PARALLEL, WorkspaceMode.ONE_STEP
        };
        String[] modeLabels = new String[] {
                "PC 多窗口", "星图白板", "连排分屏", "全景屏", "台前调度", "平铺多窗", "一步模式"
        };
        for (int start = 0; start < allModes.length; start += 4) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            int end = Math.min(allModes.length, start + 4);
            for (int i = start; i < end; i++) {
                final WorkspaceMode m = allModes[i];
                TextView chip = mouseButton(modeLabels[i], BG_TILE, INK, () -> actions.onSelectWorkspaceMode(m));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1f);
                if (row.getChildCount() > 0) lp.leftMargin = dp(6);
                row.addView(chip, lp);
                modeButtons.put(m, chip);
            }
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = dp(6);
            column.addView(row, rowLp);
        }
        updateWorkspaceMode(activeWorkspaceMode);

        column.addView(sectionHeading("工作台快捷控制"));
        column.addView(deckTileRow(context,
                tileSpec("工作台全屏", "外屏收起 Dock 铺满主区", actions::onToggleFullscreen),
                tileSpec("添加应用", "打开应用选择器", actions::onPickApp),
                tileSpec("工作台菜单", "打开完整控制菜单", actions::onOpenMenu)));
        column.addView(deckTileRow(context,
                tileSpec("应用组合", "一键切换已保存组合", actions::onOpenCombinations),
                tileSpec("外观与比例", "侧栏档位与壁纸设置", actions::onOpenAppearance),
                tileSpec("返回应用", "向焦点应用发送返回", actions::onBackApp)));
        column.addView(deckTileRow(context,
                tileSpec("切换上一个", "切到前一张应用卡片", () -> actions.onCycleWindow(true)),
                tileSpec("切换下一个", "切到下一张应用卡片", () -> actions.onCycleWindow(false)),
                tileSpec("隐私遮屏", "一键隐藏/恢复外屏画面", actions::onTogglePrivacyCurtain)));

        column.addView(sectionHeading("外屏桌面缩放（实时铺满）"));
        LinearLayout scaleRow = new LinearLayout(context);
        scaleRow.setOrientation(LinearLayout.HORIZONTAL);
        for (ExternalDisplayPolicy.DisplayScale scale : ExternalDisplayPolicy.DisplayScale.values()) {
            TextView chip = mouseButton(scale.label + " (" + Math.round(scale.factor * 100) + "%)",
                    BG_TILE, INK, () -> actions.onChangeScale(scale));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            if (scaleRow.getChildCount() > 0) lp.leftMargin = dp(6);
            scaleRow.addView(chip, lp);
            scaleButtons.put(scale, chip);
        }
        column.addView(scaleRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        updateDisplayScale(activeDisplayScale);

        appScaleHeading = sectionHeading("当前应用独立缩放");
        column.addView(appScaleHeading);
        LinearLayout appScaleRow = new LinearLayout(context);
        appScaleRow.setOrientation(LinearLayout.HORIZONTAL);
        for (ExternalDisplayPolicy.AppScalePreset preset : ExternalDisplayPolicy.AppScalePreset.values()) {
            TextView chip = mouseButton(preset.label, BG_TILE, INK, () -> actions.onChangeActiveAppScale(preset));
            chip.setTextSize(11);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(38), 1f);
            if (appScaleRow.getChildCount() > 0) lp.leftMargin = dp(5);
            appScaleRow.addView(chip, lp);
            appScaleButtons.put(preset, chip);
        }
        column.addView(appScaleRow, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        refreshAppScaleButtons();

        column.addView(sectionHeading("本机屏幕与投屏模式"));
        column.addView(deckTileRow(context,
                tileSpec("纯黑省电触控", "熄暗本机防烧屏，继续触控", () -> setBlackout(true)),
                tileSpec("外接屏设置", "分辨率上限与触控板手感", actions::onOpenExternalSettings),
                tileSpec("切回镜像模式", "恢复本机直控画面", actions::onSwitchToMirror)));

        scroll.addView(column);
        return scroll;
    }

    private FrameLayout buildBlackoutOverlay(Context context) {
        FrameLayout overlay = new FrameLayout(context);
        overlay.setBackgroundColor(Color.BLACK);
        TouchpadSurfaceView pad = new TouchpadSurfaceView(context, trackpad, true);
        overlay.addView(pad, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView wakePill = pillButton("纯黑省电触控中 · 点此唤醒本机屏幕", 0x1AFFFFFF, 0x66FFFFFF, () -> setBlackout(false));
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        lp.topMargin = dp(28);
        overlay.addView(wakePill, lp);
        return overlay;
    }

    private void submitRelayText(boolean appendEnter) {
        if (relayInput == null) return;
        String text = relayInput.getText() == null ? "" : relayInput.getText().toString();
        if (text.isEmpty() && !appendEnter) return;
        if (actions.onRelayText(text, appendEnter)) {
            pendingDraft = false;
            relayInput.setText("");
        }
    }

    private void sendAsciiChar(char upper) {
        int code = ExternalInputCodec.keyCodeForAscii(upper);
        if (code < 0) return;
        sendVirtualKey(code);
    }

    private void sendVirtualKey(int keyCode) {
        int meta = 0;
        if (ctrlLocked) meta |= ExternalInputCodec.META_CTRL_ON;
        if (altLocked) meta |= ExternalInputCodec.META_ALT_ON;
        if (shiftLocked) meta |= ExternalInputCodec.META_SHIFT_ON;
        actions.onVirtualKey(keyCode, meta);
        if (ctrlLocked || altLocked || shiftLocked) {
            ctrlLocked = false;
            altLocked = false;
            shiftLocked = false;
            refreshModifiers();
        }
    }

    private void refreshModifiers() {
        styleModifier(ctrlKeyView, ctrlLocked);
        styleModifier(altKeyView, altLocked);
        styleModifier(shiftKeyView, shiftLocked);
    }

    private void styleModifier(TextView view, boolean active) {
        if (view == null) return;
        view.setBackground(rounded(active ? ACCENT : BG_TILE, active ? 0x66FFFFFF : STROKE_SUBTLE, 10));
        view.setTextColor(active ? ON_ACCENT : INK);
    }

    private void updateDragLockVisual() {
        if (dragLockButton == null) return;
        boolean dragging = trackpad.isDragging();
        dragLockButton.setText(trackpad.isDragLocked() ? "拖移中(点释放)" : "拖动锁定");
        dragLockButton.setBackground(rounded(dragging ? ACCENT : BG_SURFACE, dragging ? 0x66FFFFFF : STROKE_SUBTLE, 14));
        dragLockButton.setTextColor(dragging ? ON_ACCENT : MUTED);
    }

    private LinearLayout asciiRow(Context context, String chars) {
        LinearLayout row = keyRow(context);
        for (int i = 0; i < chars.length(); i++) {
            final char c = chars.charAt(i);
            addKey(row, String.valueOf(c), 1f, () -> sendAsciiChar(c));
        }
        return row;
    }

    private LinearLayout keyRow(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        lp.bottomMargin = dp(6);
        row.setLayoutParams(lp);
        return row;
    }

    private TextView addStickyModifier(LinearLayout row, String title, Runnable onClick) {
        TextView btn = makeKeyView(title, onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.05f);
        if (row.getChildCount() > 0) lp.leftMargin = dp(4);
        row.addView(btn, lp);
        return btn;
    }

    private void addKey(LinearLayout row, String title, float weight, Runnable onClick) {
        TextView btn = makeKeyView(title, onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        if (row.getChildCount() > 0) lp.leftMargin = dp(4);
        row.addView(btn, lp);
    }

    private TextView makeKeyView(String title, Runnable onClick) {
        TextView tv = label(title, 13, INK, true);
        tv.setGravity(Gravity.CENTER);
        tv.setBackground(rounded(BG_TILE, STROKE_SUBTLE, 10));
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    private void addStripAction(LinearLayout strip, String title, Runnable onClick) {
        TextView btn = pillButton(title, BG_TILE, INK, onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
        if (strip.getChildCount() > 0) lp.leftMargin = dp(6);
        strip.addView(btn, lp);
    }

    private TextView sectionHeading(String title) {
        TextView heading = label(title, 12, MUTED, true);
        heading.setPadding(dp(4), dp(10), dp(4), dp(6));
        return heading;
    }

    private static final class TileSpec {
        final String title, subtitle;
        final Runnable action;
        TileSpec(String title, String subtitle, Runnable action) {
            this.title = title; this.subtitle = subtitle; this.action = action;
        }
    }

    private static TileSpec tileSpec(String title, String subtitle, Runnable action) {
        return new TileSpec(title, subtitle, action);
    }

    private LinearLayout deckTileRow(Context context, TileSpec... specs) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = dp(8);
        row.setLayoutParams(rowLp);
        for (TileSpec spec : specs) {
            LinearLayout card = new LinearLayout(context);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(12), dp(12), dp(12), dp(12));
            card.setBackground(rounded(BG_TILE, STROKE_SUBTLE, 16));
            card.addView(label(spec.title, 14, INK, true));
            TextView sub = label(spec.subtitle, 11, MUTED, false);
            sub.setPadding(0, dp(3), 0, 0);
            sub.setMaxLines(2);
            card.addView(sub);
            card.setOnClickListener(v -> spec.action.run());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(74), 1f);
            if (row.getChildCount() > 0) lp.leftMargin = dp(8);
            row.addView(card, lp);
        }
        return row;
    }

    private TextView pillButton(String text, int fill, int textColor, Runnable onClick) {
        TextView btn = label(text, 12, textColor, true);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(12), dp(7), dp(12), dp(7));
        btn.setBackground(rounded(fill, STROKE_SUBTLE, 18));
        btn.setOnClickListener(v -> onClick.run());
        return btn;
    }

    private TextView mouseButton(String text, int fill, int textColor, Runnable onClick) {
        TextView btn = label(text, 13, textColor, true);
        btn.setGravity(Gravity.CENTER);
        btn.setBackground(rounded(fill, STROKE_SUBTLE, 14));
        btn.setOnClickListener(v -> onClick.run());
        return btn;
    }

    private TextView label(String text, int sp, int color, boolean medium) {
        TextView tv = new TextView(getContext());
        tv.setText(text);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (medium) tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return tv;
    }

    private GradientDrawable rounded(int fill, int stroke, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        d.setStroke(Math.max(1, dp(1)), stroke);
        return d;
    }

    private LinearLayout.LayoutParams marginLeft(int px) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = px;
        return lp;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static final class TouchpadSurfaceView extends View {
        private final TrackpadEngine engine;
        private final boolean blackout;
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float spacingPx;
        private final float dotRadiusPx;
        private final float[] centroidBuf = new float[2];

        TouchpadSurfaceView(Context context, TrackpadEngine engine, boolean blackout) {
            super(context);
            this.engine = engine;
            this.blackout = blackout;
            float density = context.getResources().getDisplayMetrics().density;
            this.spacingPx = 28f * density;
            this.dotRadiusPx = 1.1f * density;
            dotPaint.setColor(0x16FFFFFF);
            dotPaint.setStyle(Paint.Style.FILL);
            setContentDescription("外接显示器触控板区域");
        }

        @Override protected void onDraw(Canvas canvas) {
            if (blackout) return;
            int w = getWidth(), h = getHeight();
            for (float y = spacingPx; y < h - spacingPx * 0.5f; y += spacingPx) {
                for (float x = spacingPx; x < w - spacingPx * 0.5f; x += spacingPx) {
                    canvas.drawCircle(x, y, dotRadiusPx, dotPaint);
                }
            }
        }

        @Override public boolean performClick() {
            return super.performClick();
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            int count = event.getPointerCount();
            long time = event.getEventTime();
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    requestUnbufferedDispatch(event);
                    engine.onDown(event.getX(0), event.getY(0), 1, time);
                    return true;
                case MotionEvent.ACTION_POINTER_DOWN: {
                    computeCentroid(event, -1, centroidBuf);
                    engine.onPointerCountChanged(centroidBuf[0], centroidBuf[1], count, time);
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    computeCentroid(event, -1, centroidBuf);
                    engine.onMove(centroidBuf[0], centroidBuf[1], count, time);
                    return true;
                }
                case MotionEvent.ACTION_POINTER_UP: {
                    int upIndex = event.getActionIndex();
                    computeCentroid(event, upIndex, centroidBuf);
                    engine.onPointerCountChanged(centroidBuf[0], centroidBuf[1], Math.max(1, count - 1), time);
                    return true;
                }
                case MotionEvent.ACTION_UP:
                    engine.onUp(time);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    engine.onCancel();
                    return true;
                default:
                    return true;
            }
        }

        private static void computeCentroid(MotionEvent event, int excludeIndex, float[] out) {
            float sx = 0f, sy = 0f;
            int n = 0;
            int count = event.getPointerCount();
            for (int i = 0; i < count; i++) {
                if (i == excludeIndex) continue;
                sx += event.getX(i);
                sy += event.getY(i);
                n++;
            }
            out[0] = n == 0 ? 0f : sx / n;
            out[1] = n == 0 ? 0f : sy / n;
        }
    }
}
