package cn.paperfly.workbench;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.function.IntConsumer;

/** Shared Obsidian Glass primitives, independent of storage and live windows. */
final class WorkbenchUi {
    static final int INK=WorkbenchTokens.INK,MUTED=WorkbenchTokens.SECONDARY,MUTED_READABLE=0xd8e6ebf2,ACCENT=WorkbenchTokens.ACCENT,ON_ACCENT=WorkbenchTokens.ON_ACCENT;
    static final int SURFACE=0xcc16181d,TILE=0x1affffff,FIELD=0x16ffffff,GROUP=0x10ffffff,GROUP_CARD=0x14ffffff;
    static final int LINE=0x22ffffff,RIM=0x38ffffff,DANGER=WorkbenchTokens.DANGER,DANGER_SURFACE=WorkbenchTokens.DANGER_BG,SUCCESS=WorkbenchTokens.SUCCESS;
    static final int SCOPE_BG=WorkbenchTokens.INFO_BG,SCOPE_INK=WorkbenchTokens.INFO,STATUS_ON_BG=WorkbenchTokens.SUCCESS_BG,STATUS_OFF_BG=0x18ffffff;
    private WorkbenchUi(){}
    static int dp(Context c,float value){return Math.round(value*c.getResources().getDisplayMetrics().density);}
    static GradientDrawable shape(Context c,int color,float radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(c,radius));return d;}
    static RippleDrawable touch(Context c,int color,float radius){return new RippleDrawable(ColorStateList.valueOf(0x28ffffff),shape(c,color,radius),shape(c,0xffffffff,radius));}
    static RippleDrawable touchBorder(Context c,int color,int strokeColor,float radius){
        GradientDrawable fill=shape(c,color,radius);
        fill.setStroke(Math.max(1,dp(c,.75f)),strokeColor);
        return new RippleDrawable(ColorStateList.valueOf(0x28ffffff),fill,shape(c,0xffffffff,radius));
    }
    static Drawable glass(Context c,float radius){
        return glass(c,radius,0xd61a1d22,0xe6121418,RIM,0x18ffffff);
    }
    static Drawable glassBorderless(Context c,float radius){
        return glass(c,radius,0xd61a1d22,0xe6121418,0,0x18ffffff);
    }
    static Drawable glassPanel(Context c,float radius,boolean frosted){
        return glass(c,radius,frosted?0xbe1b1e24:0xee191c21,frosted?0xcf13161b:0xf5111317,
                RIM,frosted?0x1cffffff:0x14ffffff);
    }
    private static Drawable glass(Context c,float radius,int startTint,int endTint,int rim,int highlight){
        GradientDrawable base=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{startTint,endTint});
        base.setCornerRadius(dp(c,radius));
        if(rim!=0)base.setStroke(Math.max(1,dp(c,.75f)),rim);
        GradientDrawable sheen=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{highlight,0x06ffffff,0x00ffffff});
        sheen.setCornerRadius(dp(c,radius));
        return new LayerDrawable(new Drawable[]{base,sheen});
    }
    static Drawable panel(Context c,float radius){
        return surface(c,radius,WorkbenchTokens.PANEL_TOP,WorkbenchTokens.PANEL_BOTTOM);
    }
    static Drawable menuPanel(Context c,float radius){
        return surface(c,radius,WorkbenchTokens.POPOVER_TOP,WorkbenchTokens.POPOVER_BOTTOM);
    }
    static Drawable surface(Context c,float radius,int top,int bottom){
        return new WorkbenchSurface(c,radius,top,bottom,WorkbenchTokens.RIM,WorkbenchTokens.HIGHLIGHT);
    }
    static Drawable porcelain(Context c,float radius){
        return new WorkbenchSurface(c,radius,ACCENT,WorkbenchTokens.ACCENT_BOTTOM,ACCENT,ACCENT);
    }
    private static RippleDrawable ripple(Context c,Drawable fill,float radius){
        return new RippleDrawable(ColorStateList.valueOf(0x28ffffff),fill,shape(c,0xffffffff,radius));
    }
    static Drawable keycap(Context c,boolean primary,float radius){
        return ripple(c,primary?porcelain(c,radius):new WorkbenchSurface(c,radius,
                WorkbenchTokens.KEY_TOP,WorkbenchTokens.KEY_BOTTOM,WorkbenchTokens.KEY_RIM,WorkbenchTokens.KEY_RIM),radius);
    }
    static Drawable option(Context c,boolean selected,float radius){
        return ripple(c,selected?new WorkbenchSurface(c,radius,WorkbenchTokens.OPTION_TOP,
                WorkbenchTokens.OPTION_BOTTOM,WorkbenchTokens.OPTION_RIM,WorkbenchTokens.HIGHLIGHT)
                :new WorkbenchSurface(c,radius,WorkbenchTokens.REST_TOP,WorkbenchTokens.REST_BOTTOM,
                WorkbenchTokens.REST_RIM,WorkbenchTokens.KEY_RIM),radius);
    }
    static void styleOption(TextView button,boolean active){
        button.setSelected(active);
        button.setTextColor(active?INK:MUTED);
        button.setBackground(option(button.getContext(),active,12));
    }
    static GradientDrawable segmentedTrack(Context c,float radius){
        GradientDrawable background=shape(c,0x3a000000,radius);
        background.setStroke(Math.max(1,dp(c,.75f)),0x18ffffff);
        return background;
    }
    static GradientDrawable field(Context c,float radius){
        GradientDrawable background=shape(c,FIELD,radius);
        background.setStroke(Math.max(1,dp(c,.75f)),LINE);
        return background;
    }
    static GradientDrawable groupCard(Context c,float radius){
        GradientDrawable background=shape(c,GROUP,radius);
        background.setStroke(Math.max(1,dp(c,.75f)),0x18ffffff);
        return background;
    }
    static TextView text(Context c,String value,int sp,int color){return text(c,value,(float)sp,color);}
    static TextView text(Context c,String value,float sp,int color){TextView t=new TextView(c);t.setText(value);t.setTextSize(Math.max(WorkbenchTokens.MIN_SP,sp));t.setTextColor(color);t.setIncludeFontPadding(false);t.setGravity(Gravity.CENTER_VERTICAL);return t;}
    static LinearLayout column(Context c){LinearLayout b=new LinearLayout(c);b.setOrientation(LinearLayout.VERTICAL);return b;}
    static void space(LinearLayout box,int height){box.addView(new View(box.getContext()),new LinearLayout.LayoutParams(1,dp(box.getContext(),height)));}
    static void section(LinearLayout box,String label){Context c=box.getContext();TextView t=text(c,label,12,MUTED);t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));t.setPadding(dp(c,4),dp(c,18),0,dp(c,8));box.addView(t);}
    static ImageView icon(Context c,WorkbenchIcon.Kind kind,int color){ImageView v=new ImageView(c);v.setImageDrawable(new WorkbenchIcon(kind,color));v.setScaleType(ImageView.ScaleType.FIT_CENTER);v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);return v;}
    static ImageButton iconButton(Context c,WorkbenchIcon.Kind kind,String label){ImageButton b=new ImageButton(c);b.setImageDrawable(new WorkbenchIcon(kind,INK));b.setScaleType(ImageView.ScaleType.FIT_CENTER);b.setPadding(dp(c,12),dp(c,12),dp(c,12),dp(c,12));b.setBackground(touch(c,0,24));b.setContentDescription(label);b.setTooltipText(label);HostPointerIcons.setHand(b);return b;}
    static Button button(Context c,String label,boolean primary){Button b=new Button(c);b.setText(label);b.setTextSize(14);b.setAllCaps(false);b.setIncludeFontPadding(false);b.setGravity(Gravity.CENTER);b.setTextColor(primary?ON_ACCENT:INK);b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));b.setPadding(dp(c,14),dp(c,10),dp(c,14),dp(c,10));b.setMinHeight(dp(c,48));b.setMinimumHeight(dp(c,48));b.setMinWidth(0);b.setMinimumWidth(0);b.setStateListAnimator(null);b.setBackground(keycap(c,primary,14));HostPointerIcons.setHand(b);return b;}
    static LinearLayout row(Context c,WorkbenchIcon.Kind glyph,String label,String detail,boolean arrow,boolean danger){
        LinearLayout row=new LinearLayout(c);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(c,14),dp(c,12),dp(c,14),dp(c,12));row.setMinimumHeight(dp(c,56));row.setBackground(touch(c,0,14));
        if(glyph!=null)row.addView(icon(c,glyph,danger?DANGER:INK),new LinearLayout.LayoutParams(dp(c,22),dp(c,22)));
        LinearLayout words=column(c);TextView title=text(c,label,15,danger?DANGER:INK);title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));words.addView(title);
        if(detail!=null&&!detail.isEmpty()){TextView subtitle=text(c,detail,12,MUTED);subtitle.setPadding(0,dp(c,4),0,0);subtitle.setMaxLines(2);subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);words.addView(subtitle);}
        LinearLayout.LayoutParams wl=new LinearLayout.LayoutParams(0,-2,1);wl.leftMargin=dp(c,glyph==null?0:14);row.addView(words,wl);
        if(arrow){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(c,16),dp(c,16));lp.leftMargin=dp(c,8);row.addView(icon(c,WorkbenchIcon.Kind.NEXT,MUTED),lp);}
        row.setFocusable(true);HostPointerIcons.setHand(row);return row;
    }
    static LinearLayout menuRow(Context c,WorkbenchIcon.Kind glyph,String label,boolean danger){
        LinearLayout row=new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(dp(c,10),dp(c,5),dp(c,10),dp(c,5));
        row.setMinimumHeight(dp(c,48));
        row.setBackground(touch(c,0,11));
        row.setFocusable(true);
        row.setContentDescription(label);
        HostPointerIcons.setHand(row);
        if(glyph!=null){
            row.addView(icon(c,glyph,danger?DANGER:MUTED),new LinearLayout.LayoutParams(dp(c,18),dp(c,18)));
        }
        TextView title=text(c,label,14,danger?DANGER:INK);
        title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
        if(glyph!=null)lp.setMarginStart(dp(c,10));
        row.addView(title,lp);
        return row;
    }
    static EditText input(Context c,String hint){EditText input=new EditText(c);input.setSingleLine();input.setTextSize(16);input.setTextColor(INK);input.setHintTextColor(MUTED);input.setHint(hint);input.setPadding(dp(c,16),dp(c,14),dp(c,16),dp(c,14));input.setBackground(field(c,14));input.setSelectAllOnFocus(true);input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});return input;}
    static Switch toggle(Context c,LinearLayout box,String label,String detail,boolean checked){
        LinearLayout row=row(c,null,label,detail,false,false);Switch toggle=new Switch(c);toggle.setShowText(false);toggle.setContentDescription(label);toggle.setChecked(checked);
        styleSwitch(toggle);
        row.addView(toggle);row.setOnClickListener(v->toggle.setChecked(!toggle.isChecked()));box.addView(row);return toggle;
    }
    static void styleSwitch(Switch toggle){
        Context c=toggle.getContext();
        int trackW=dp(c,46),trackH=dp(c,26),thumbSize=dp(c,20),inset=dp(c,3);
        GradientDrawable trackOn=new GradientDrawable();
        trackOn.setShape(GradientDrawable.RECTANGLE);
        trackOn.setSize(trackW,trackH);
        trackOn.setCornerRadius(trackH/2f);
        trackOn.setColor(SUCCESS);
        trackOn.setPadding(inset,inset,inset,inset);
        GradientDrawable trackOff=new GradientDrawable();
        trackOff.setShape(GradientDrawable.RECTANGLE);
        trackOff.setSize(trackW,trackH);
        trackOff.setCornerRadius(trackH/2f);
        trackOff.setColor(0x28ffffff);
        trackOff.setPadding(inset,inset,inset,inset);
        trackOff.setStroke(Math.max(1,dp(c,1)),0x38ffffff);
        android.graphics.drawable.StateListDrawable track=new android.graphics.drawable.StateListDrawable();
        track.addState(new int[]{android.R.attr.state_checked},trackOn);
        track.addState(new int[]{},trackOff);

        GradientDrawable thumbOnCore=new GradientDrawable();
        thumbOnCore.setShape(GradientDrawable.OVAL);
        thumbOnCore.setSize(thumbSize,thumbSize);
        thumbOnCore.setColor(ON_ACCENT);
        GradientDrawable thumbOffCore=new GradientDrawable();
        thumbOffCore.setShape(GradientDrawable.OVAL);
        thumbOffCore.setSize(thumbSize,thumbSize);
        thumbOffCore.setColor(0xff8a92a0);
        android.graphics.drawable.StateListDrawable thumb=new android.graphics.drawable.StateListDrawable();
        thumb.addState(new int[]{android.R.attr.state_checked},new android.graphics.drawable.InsetDrawable(thumbOnCore,0,inset,0,inset));
        thumb.addState(new int[]{},new android.graphics.drawable.InsetDrawable(thumbOffCore,0,inset,0,inset));

        toggle.setTrackTintList(null);
        toggle.setThumbTintList(null);
        toggle.setTrackDrawable(track);
        toggle.setThumbDrawable(thumb);
        toggle.setSwitchMinWidth(trackW);
        HostPointerIcons.setHand(toggle, toggle.isEnabled());
    }
    static void slider(Context c, LinearLayout box, String label, int initial, int min, int max,
                       int defaultValue, String suffix, IntConsumer onSelect) {
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text(c, label, 15, INK), new LinearLayout.LayoutParams(0, -2, 1));
        TextView reset = text(c, "恢复默认", 12, MUTED_READABLE);
        reset.setGravity(Gravity.CENTER);
        reset.setFocusable(true);
        reset.setBackground(touch(c, 0, 10));
        reset.setMinimumWidth(dp(c, 80));
        reset.setMinimumHeight(dp(c, 40));
        reset.setPadding(dp(c, 8), dp(c, 4), dp(c, 8), dp(c, 4));
        HostPointerIcons.setHand(reset);
        row.addView(reset, new LinearLayout.LayoutParams(-2, -2));
        TextView value = text(c, "", 13, INK);
        value.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        value.setGravity(Gravity.CENTER);
        value.setBackground(shape(c, TILE, 99));
        value.setMinimumWidth(dp(c, 60));
        value.setMinimumHeight(dp(c, 28));
        value.setPadding(dp(c, 6), dp(c, 3), dp(c, 6), dp(c, 3));
        row.addView(value, new LinearLayout.LayoutParams(-2, -2));
        box.addView(row);

        SeekBar bar = new SeekBar(c);
        bar.setMin(min);
        bar.setMax(max);
        bar.setKeyProgressIncrement(1);
        bar.setProgress(initial);
        value.setText(bar.getProgress() + suffix);
        bar.setProgressTintList(ColorStateList.valueOf(INK));
        bar.setThumbTintList(ColorStateList.valueOf(0xffffffff));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0x30ffffff));
        bar.setContentDescription(label);
        HostPointerIcons.setHand(bar);
        box.addView(bar, new LinearLayout.LayoutParams(-1, dp(c, 46)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean tracking;
            @Override public void onStartTrackingTouch(SeekBar s) { tracking = true; }
            @Override public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                value.setText(progress + suffix);
                // Keyboard and accessibility adjustments have no touch release.
                if (fromUser && !tracking) onSelect.accept(progress);
            }
            @Override public void onStopTrackingTouch(SeekBar s) {
                tracking = false;
                onSelect.accept(s.getProgress());
            }
        });
        reset.setOnClickListener(v -> {
            bar.setProgress(defaultValue);
            onSelect.accept(defaultValue);
        });
    }
    static Button optionButton(Context c, String label, boolean active) {
        Button button = new Button(c);
        button.setText(label);
        button.setAllCaps(false);
        button.setIncludeFontPadding(false);
        button.setTextSize(WorkbenchTokens.MIN_SP);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setPadding(dp(c, 3), 0, dp(c, 3), 0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(c, 38));
        button.setMinimumHeight(dp(c, 38));
        button.setStateListAnimator(null);
        styleOption(button, active);
        HostPointerIcons.setHand(button);
        return button;
    }

    static final class Choices extends LinearLayout {
        private int selected;
        private Runnable changed;
        void onChange(Runnable listener) { changed = listener; }

        Choices(Context c, String[] labels, int initial) { this(c, labels, initial, null); }

        Choices(Context c, String[] labels, int initial, IntConsumer onSelect) {
            super(c);
            selected = initial;
            for (int i = 0; i < labels.length; i++) {
                final int index = i;
                Button button = optionButton(c, labels[i], i == initial);
                LayoutParams params = new LayoutParams(0, -2, 1);
                if (i > 0) params.setMarginStart(dp(c, 6));
                addView(button, params);
                button.setOnClickListener(v -> {
                    if (index != selected) {
                        if (selected >= 0 && selected < getChildCount())
                            styleOption((Button) getChildAt(selected), false);
                        selected = index;
                        styleOption(button, true);
                        if (changed != null) changed.run();
                    }
                    if (onSelect != null) onSelect.accept(index);
                });
            }
        }

        int selected() { return selected; }
    }
}
