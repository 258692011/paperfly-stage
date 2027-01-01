package cn.paperfly.workbench;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import static cn.paperfly.workbench.WorkbenchUi.dp;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import cn.paperfly.workbench.WorkbenchIcon.Kind;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import cn.paperfly.workbench.model.AppDisplayProfile;
import cn.paperfly.workbench.model.WorkspaceMode;
import java.util.List;
import java.util.function.BooleanSupplier;

/** One anchored surface for all window types. Callbacks are bound to the tapped window. */
final class WindowActionMenu {
    interface Callbacks {
        void toggleEnlarge();
        void replaceTile();
        boolean toggleBackgroundActivity();
        void openOnPhysical();
        void closeWindow();
        default void toggleDirectedSwitch() {}
        default void detachPane() {}
        default void merge() {}
        default boolean requiresNativeCanvas() { return false; }
        default AppDisplayProfile.Mode displayMode() { return AppDisplayProfile.Mode.AUTO; }
        default void setDisplayMode(AppDisplayProfile.Mode mode) {}
        default boolean sliceReady() { return false; }
        default void adjustSlice() {}
        default void toggleSlice() {}
        default boolean togglePin() { return false; }
        default void setWidth(float fraction) {}
        default void move(int delta) {}
        default void minimize() {}
        default void reload() {}
        default void toggleSync(PairSync action, Runnable done) { done.run(); }
        default PairSync sync() { return null; }
        default String desktopRatio() { return "自动"; }
        default void desktopRatios(WorkbenchDialog menu, LinearLayout group) {}
    }

    record Width(float current, boolean previous, boolean next, boolean vertical, boolean pair) {}

    enum AspectOption {
        AUTO(AppDisplayProfile.Mode.AUTO, "自动", R.string.window_mode_auto),
        PORTRAIT(AppDisplayProfile.Mode.PORTRAIT, "9:16", R.string.window_mode_portrait),
        MODERATE(AppDisplayProfile.Mode.MODERATE, "3:4", R.string.window_mode_moderate),
        LANDSCAPE(AppDisplayProfile.Mode.LANDSCAPE, "16:9", R.string.window_mode_landscape),
        FILL(AppDisplayProfile.Mode.FILL, "铺满", R.string.window_mode_fill);

        final AppDisplayProfile.Mode mode;
        final String label;
        final int titleRes;

        AspectOption(AppDisplayProfile.Mode mode, String label, int titleRes) {
            this.mode = mode;
            this.label = label;
            this.titleRes = titleRes;
        }

        boolean fixedRatio() {
            return this != AUTO && this != FILL;
        }

        boolean selected(AppDisplayProfile.Mode current) {
            return current == mode;
        }
    }

    private final WorkbenchDialog dialog;
    private final Context c;
    private final WindowActionSpec spec;
    private final Callbacks actions;
    private final BooleanSupplier valid;
    private final Width width;
    private LinearLayout buttons;
    private TextView replaceKey;

    static WorkbenchDialog create(Activity activity, View anchor, String name, Drawable icon,
                                  WindowActionSpec spec, Width width, Callbacks actions,
                                  BooleanSupplier valid, WindowDpiSection.DpiControl dpi) {
        return new WindowActionMenu(activity, anchor, name, icon, spec, width, actions, valid, dpi).dialog;
    }

    private WindowActionMenu(Activity activity, View anchor, String name, Drawable icon,
                             WindowActionSpec spec, Width width, Callbacks actions,
                             BooleanSupplier valid, WindowDpiSection.DpiControl dpi) {
        this.spec = spec;
        this.actions = actions;
        this.valid = valid;
        this.width = width;
        dialog = new WorkbenchDialog(activity, name, null, 304).menuSurface();
        if (anchor != null) dialog.anchoredBelowCentered(anchor);
        c = dialog.getContext();
        LinearLayout header = row();
        ImageView badge = new ImageView(c);
        StageDock.bindIcon(badge, icon);
        header.addView(badge, dp(c,24), dp(c,24));
        TextView title = WorkbenchUi.text(c, name, 14.5f, WorkbenchUi.INK);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(dp(c,10),0,0,0);
        header.addView(title, new LinearLayout.LayoutParams(0,dp(c,36),1));
        buttons = row();
        for (var command : spec.common()) add(command);
        picture(dpi);
        buttons = null;
        if (width == null || width.previous() || width.next()) {
            for (var command : spec.specific()) add(command);
        }
        WorkbenchUi.space(dialog.body, 10);
        TextView close = text("关闭此窗口", 14);
        close.setTextColor(WorkbenchUi.DANGER);
        close.setBackground(WorkbenchUi.touchBorder(c,WorkbenchUi.DANGER_SURFACE,0x54ff8a80,13));
        close.setOnClickListener(v -> run(actions::closeWindow));
        dialog.body.addView(close,-1,dp(c,44));
    }

    private void run(Runnable task) {
        dialog.runAfterDismiss(() -> { if (valid.getAsBoolean()) task.run(); });
    }

    private TextView text(String label, int size) {
        TextView view = WorkbenchUi.text(c,label,size,WorkbenchUi.INK);
        view.setGravity(Gravity.CENTER);
        view.setFocusable(true);
        HostPointerIcons.setHand(view);
        return view;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        if (dialog.body.getChildCount()>0) WorkbenchUi.space(dialog.body,7);
        dialog.body.addView(row,-1,-2);
        return row;
    }

    private void styleKey(TextView key, Kind glyph, boolean selected) {
        int color = selected ? WorkbenchUi.SUCCESS : WorkbenchUi.INK;
        key.setSelected(selected);
        key.setTextColor(color);
        key.setBackground(selected ? WorkbenchUi.touchBorder(c,WorkbenchUi.STATUS_ON_BG,0x665ce0a0,12)
                : WorkbenchUi.keycap(c,false,12));
        WorkbenchIcon icon = new WorkbenchIcon(glyph,color);
        icon.setBounds(0,0,dp(c,19),dp(c,19));
        key.setCompoundDrawables(null,icon,null,null);
        key.setCompoundDrawablePadding(dp(c,3));
    }

    private TextView key(String label, Kind glyph, boolean selected, boolean enabled, Runnable task) {
        if (buttons==null) buttons=row();
        TextView key=text(label,12);
        styleKey(key,glyph,selected);
        key.setEnabled(enabled);
        key.setAlpha(enabled ? 1 : .44f);
        if(task!=null) key.setOnClickListener(v -> run(task));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(c,54),1);
        if(buttons.getChildCount()>0) lp.setMarginStart(dp(c,5));
        buttons.addView(key,lp);
        return key;
    }

    private void add(WindowActionSpec.Command command) {
        boolean tile = spec.mode()==WorkspaceMode.PARALLEL;
        switch (command) {
            case ENLARGE -> key(spec.enlarged()?"还原":"放大",spec.enlarged()?Kind.COLLAPSE:Kind.ENLARGE,
                    false,true,actions::toggleEnlarge);
            case REPLACE -> replaceKey=key("替换",Kind.APPS,false,!tile||!spec.pinned(),actions::replaceTile);
            case ACTIVE -> {
                TextView key=key("后台活跃",Kind.LIVE,spec.keepActive(),true,null);
                key.setOnClickListener(v -> {
                    if(valid.getAsBoolean()) styleKey(key,Kind.LIVE,actions.toggleBackgroundActivity());
                });
            }
            case PHYSICAL -> key("切回原屏",Kind.PHYSICAL_SCREEN,false,spec.physical(),actions::openOnPhysical);
            case PIN -> {
                if(tile) {
                    Switch pin=WorkbenchUi.toggle(c,dialog.body,"固定此格",null,spec.pinned());
                    pin.setOnClickListener(v -> {
                        if(valid.getAsBoolean()) {
                            pin.setChecked(actions.togglePin());
                            replaceKey.setEnabled(!pin.isChecked());
                            replaceKey.setAlpha(pin.isChecked()?.44f:1f);
                        }
                    });
                    ((View)pin.getParent()).setOnClickListener(v -> pin.performClick());
                } else {
                    TextView key=key("置顶",Kind.PIN,spec.pinned(),true,null);
                    key.setOnClickListener(v -> {
                        if(valid.getAsBoolean()) styleKey(key,Kind.PIN,actions.togglePin());
                    });
                }
            }
            case SYNC_SCROLL, SYNC_TAP -> {
                boolean scroll=command==WindowActionSpec.Command.SYNC_SCROLL;
                PairSync state=actions.sync();
                Switch toggle=WorkbenchUi.toggle(c,dialog.body,scroll?"同步滑动":"同步点击",null,
                        state!=null&&(scroll?state.scroll:state.tap));
                View row=(View)toggle.getParent();
                boolean available=state!=null&&(scroll||android.os.Build.VERSION.SDK_INT>=30);
                row.setEnabled(available);
                row.setAlpha(available?1:.45f);
                toggle.setEnabled(available);
                toggle.setOnClickListener(v -> {
                    if(!valid.getAsBoolean()) return;
                    row.setEnabled(false);
                    toggle.setEnabled(false);
                    actions.toggleSync(scroll?PairSync.SCROLL:PairSync.TAP, () -> {
                        if(!valid.getAsBoolean()) return;
                        PairSync current=actions.sync();
                        toggle.setChecked(current!=null&&(scroll?current.scroll:current.tap));
                        toggle.setEnabled(current!=null);
                        row.setEnabled(current!=null);
                    });
                });
                row.setOnClickListener(v -> toggle.performClick());
            }
            case WIDTH -> widthOptions();
            case MOVE -> {
                boolean vertical=width.vertical();
                key(vertical?"上移":"左移",Kind.BACK,false,width.previous(),()->actions.move(-1));
                key(vertical?"下移":"右移",Kind.NEXT,false,width.next(),()->actions.move(1));
            }
            case SLICE -> key(spec.cropped()?"调整裁切":"拼装",Kind.CROP_CAPTURE,false,actions.sliceReady(),actions::adjustSlice);
            case RESTORE_SLICE -> key("还原窗口",Kind.RESET,false,true,actions::toggleSlice);
            case MINIMIZE -> key("最小化",Kind.COLLAPSE,false,true,actions::minimize);
            case RELOAD -> key("重载",Kind.REFRESH,false,true,actions::reload);
            case BACK_TO_RAIL, SWAP_SIDE -> key(tileLabel(),Kind.SWAP_SIDE,false,true,actions::detachPane);
            case MERGE -> key(spec.split()?"分屏管理":"合并分屏",Kind.SPLIT,false,true,actions::merge);
            case DIRECTED -> key(spec.directed()?"整组切换":"定向切换",Kind.SWITCH_MODE,
                    spec.directed(),true,actions::toggleDirectedSwitch);
        }
    }

    private String tileLabel() { return spec.mode()==WorkspaceMode.ONE_STEP?"调换位置":"放回侧栏"; }

    private void widthOptions() {
        boolean ribbon=spec.mode()==WorkspaceMode.WORKBENCH_WINDOWS;
        LinearLayout row=row();
        row.addView(WorkbenchUi.text(c,ribbon?"窗宽":"宽度",13,WorkbenchUi.MUTED),dp(c,36),-2);
        String[] names=ribbon?new String[]{"半屏","宽屏","主窗","全宽"}:
                width.pair()?new String[]{"半屏","宽屏","满宽"}:new String[]{"标准","展开"};
        float[] values=ribbon?new float[]{.5f,2f/3f,.8f,HyperRibbonSession.PRESET_FULL}:
                width.pair()?new float[]{.5f,.67f,1f}:new float[]{.5f,1f};
        for(int i=0;i<values.length;i++){
            float value=values[i];
            TextView cell=text(names[i],12);
            cell.setBackground(WorkbenchUi.option(c,Math.abs(width.current()-value)<.025f,9));
            cell.setOnClickListener(v -> run(()->actions.setWidth(value)));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(c,40),1);
            lp.setMarginStart(dp(c,4));
            row.addView(cell,lp);
        }
    }

    private void picture(WindowDpiSection.DpiControl dpi) {
        if(actions.requiresNativeCanvas()&&dpi==null)return;
        LinearLayout summary=row();
        summary.setBackground(WorkbenchUi.keycap(c,false,12));
        summary.setPadding(dp(c,12),0,dp(c,8),0);
        summary.addView(WorkbenchUi.text(c,"画面",14,WorkbenchUi.INK),new LinearLayout.LayoutParams(0,dp(c,46),1));
        TextView pill=text("",12);
        pill.setFocusable(false);
        pill.setBackground(WorkbenchUi.shape(c,WorkbenchUi.TILE,99));
        pill.setPadding(dp(c,10),0,dp(c,10),0);
        summary.addView(pill,-2,dp(c,30));
        LinearLayout detail=WorkbenchUi.column(c);
        detail.setVisibility(View.GONE);
        dialog.body.addView(detail,-1,-2);
        String ratio="自动";
        if(!actions.requiresNativeCanvas()){
            detail.addView(WorkbenchUi.text(c,"比例",13,WorkbenchUi.MUTED),-1,dp(c,32));
            if(spec.mode()==WorkspaceMode.PC_DESKTOP){
                ratio=actions.desktopRatio();
                actions.desktopRatios(dialog,detail);
            }else{
                LinearLayout strip=new LinearLayout(c);
                strip.setBaselineAligned(false);
                for(AspectOption option:AspectOption.values()){
                    TextView choice=text(option.label,12);
                    boolean selected=option.selected(actions.displayMode());
                    if(selected)ratio=option.label;
                    choice.setBackground(WorkbenchUi.option(c,selected,9));
                    choice.setOnClickListener(v -> run(()->actions.setDisplayMode(option.mode)));
                    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(c,38),1);
                    if(strip.getChildCount()>0)lp.setMarginStart(dp(c,4));
                    strip.addView(choice,lp);
                }
                detail.addView(strip,-1,-2);
            }
        }
        if(dpi!=null)WindowDpiSection.addToGroupCard(detail,c,valid,dpi);
        String prefix=ratio+" · ";
        pill.setText(prefix+WindowDpiSection.summary(dpi)+" ▾");
        HostPointerIcons.setHand(summary);
        summary.setOnClickListener(v -> {
            boolean expand=detail.getVisibility()!=View.VISIBLE;
            detail.setVisibility(expand?View.VISIBLE:View.GONE);
            pill.setText(expand?"收起 ▴":prefix+WindowDpiSection.summary(dpi)+" ▾");
        });
    }
}
