package cn.paperfly.workbench;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Insets;
import android.graphics.Rect;
import android.view.*;
import android.widget.*;

/** Bounded menu/form surface, preserving the host's Dialog focus and back handling contract. */
final class WorkbenchDialog extends Dialog {
    final LinearLayout body;
    private final Activity activity;
    private final Panel panel;
    private final LinearLayout heading, headingWords, footer;
    private final ImageButton backButton;
    private final TextView breadcrumbView;
    private final int preferredWidth;
    private View anchor;
    private boolean centerAnchor;
    private Runnable onBack;
    private HostModalSurface hostSurface;
    private boolean previewPeeking;
    private final java.util.List<View> peekDimmedViews=new java.util.ArrayList<>();
    private final java.util.List<Float> peekOriginalAlphas=new java.util.ArrayList<>();
    private final java.util.List<View> peekClearedBgViews=new java.util.ArrayList<>();
    private final java.util.List<android.graphics.drawable.Drawable> peekOriginalBgs=new java.util.ArrayList<>();
    private android.content.DialogInterface.OnDismissListener dismissed;
    WorkbenchDialog(Activity activity,String title,String subtitle,int widthDp){
        super(activity,R.style.WorkbenchDialogTheme);this.activity=activity;preferredWidth=widthDp;requestWindowFeature(Window.FEATURE_NO_TITLE);
        Context c=getContext();panel=new Panel(c);panel.setAccessibilityPaneTitle(title);panel.setOrientation(LinearLayout.VERTICAL);panel.setPadding(dp(16),dp(16),dp(16),dp(16));
        panel.setBackground(WorkbenchUi.glass(c,26));panel.setClipToOutline(true);
        heading=new LinearLayout(c);heading.setGravity(Gravity.CENTER_VERTICAL);heading.setPadding(dp(4),0,0,dp(12));
        backButton=WorkbenchUi.iconButton(c,WorkbenchIcon.Kind.BACK,"返回上一级");
        backButton.setBackground(WorkbenchUi.touch(c,WorkbenchUi.FIELD,20));
        backButton.setVisibility(View.GONE);
        LinearLayout.LayoutParams backLp=new LinearLayout.LayoutParams(dp(40),dp(40));
        backLp.rightMargin=dp(10);
        heading.addView(backButton,backLp);
        headingWords=WorkbenchUi.column(c);
        headingWords.setPadding(dp(4),0,dp(8),0);
        breadcrumbView=WorkbenchUi.text(c,"",11,WorkbenchUi.SCOPE_INK);
        breadcrumbView.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
        breadcrumbView.setPadding(0,0,0,dp(3));
        breadcrumbView.setVisibility(View.GONE);
        headingWords.addView(breadcrumbView);
        TextView name=WorkbenchUi.text(c,title,20,WorkbenchUi.INK);name.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));headingWords.addView(name);
        if(subtitle!=null&&!subtitle.isEmpty()){TextView detail=WorkbenchUi.text(c,subtitle,12,WorkbenchUi.MUTED_READABLE);detail.setPadding(0,dp(5),dp(4),0);detail.setMaxLines(2);detail.setLineSpacing(0f,1.2f);detail.setEllipsize(android.text.TextUtils.TruncateAt.END);headingWords.addView(detail);}
        heading.addView(headingWords,new LinearLayout.LayoutParams(0,-2,1));ImageButton close=WorkbenchUi.iconButton(c,WorkbenchIcon.Kind.CLOSE,"关闭"+title);close.setBackground(WorkbenchUi.touch(c,WorkbenchUi.FIELD,20));close.setOnClickListener(v->dismiss());heading.addView(close,new LinearLayout.LayoutParams(dp(40),dp(40)));panel.addView(heading);
        ScrollView scroll=new ScrollView(c);scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(false);body=WorkbenchUi.column(c);scroll.addView(body);panel.addView(scroll,new LinearLayout.LayoutParams(-1,-2,1));
        footer=new LinearLayout(c);footer.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);footer.setPadding(0,dp(14),0,0);footer.setVisibility(View.GONE);panel.addView(footer);
        setContentView(panel);setCanceledOnTouchOutside(true);
        Window window=getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);window.setDimAmount(.20f);window.setElevation(dp(24));window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        // Contrast comes from the panel and dim layer, not another whole-window blur.
        panel.setOnApplyWindowInsetsListener((v,insets)->{panel.post(this::fit);return insets;});
    }
    WorkbenchDialog anchoredTo(View view){anchor=view;centerAnchor=false;return this;}
    WorkbenchDialog anchoredCenter(View view){anchor=view;centerAnchor=true;return this;}
    WorkbenchDialog backAction(String parentLabel,Runnable action){
        this.onBack=action;
        if(action==null){
            backButton.setVisibility(View.GONE);
            breadcrumbView.setVisibility(View.GONE);
            return this;
        }
        String label=(parentLabel==null||parentLabel.isEmpty())?"上一级":parentLabel;
        backButton.setContentDescription("返回"+label);
        backButton.setTooltipText("返回"+label);
        backButton.setOnClickListener(v->runAfterDismiss(action));
        backButton.setVisibility(View.VISIBLE);
        breadcrumbView.setText(label+" /");
        breadcrumbView.setVisibility(View.VISIBLE);
        return this;
    }
    WorkbenchDialog panelSurface(){panel.setBackground(WorkbenchUi.panel(getContext(),22));return this;}
    WorkbenchDialog customSurface(android.graphics.drawable.Drawable background){panel.setBackground(background);return this;}
    WorkbenchDialog menuSurface(){
        Context c=getContext();
        panel.setBackground(WorkbenchUi.glass(c,24));
        panel.setPadding(dp(14),dp(14),dp(14),dp(14));
        heading.setVisibility(View.GONE);
        footer.setPadding(0,dp(10),0,0);
        return this;
    }
    Button action(String label,boolean primary,Runnable action){Button button=WorkbenchUi.button(getContext(),label,primary);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(48),1);if(footer.getChildCount()>0)lp.leftMargin=dp(10);footer.addView(button,lp);footer.setVisibility(View.VISIBLE);button.setOnClickListener(v->action.run());return button;}
    void runAfterDismiss(Runnable action){dismiss();activity.getWindow().getDecorView().post(action);}
    void row(WorkbenchIcon.Kind icon,String label,String detail,boolean arrow,boolean danger,Runnable action){LinearLayout row=WorkbenchUi.row(getContext(),icon,label,detail,arrow,danger);body.addView(row);row.setOnClickListener(v->runAfterDismiss(action));}
    Switch switchRow(WorkbenchIcon.Kind icon,String label,String detail,boolean checked,Runnable action){
        return switchRow(body,icon,label,detail,checked,action);
    }
    Switch switchRow(LinearLayout target,WorkbenchIcon.Kind icon,String label,String detail,boolean checked,Runnable action){
        Context c=getContext();LinearLayout row=WorkbenchUi.row(c,icon,label,detail,false,false);Switch toggle=new Switch(c);toggle.setShowText(false);toggle.setContentDescription(label);toggle.setChecked(checked);
        WorkbenchUi.styleSwitch(toggle);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.leftMargin=dp(12);row.addView(toggle,lp);target.addView(row);
        row.setOnClickListener(v->{if(toggle.isEnabled())toggle.performClick();});
        if(action!=null)toggle.setOnClickListener(v->runAfterDismiss(action));
        return toggle;
    }
    /** Structured section header with spatial scope pill + rounded frosted group card container. */
    LinearLayout settingsGroup(String title,String scopeTag){
        Context c=getContext();
        LinearLayout header=new LinearLayout(c);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(4),body.getChildCount()==0?dp(4):dp(14),dp(4),dp(7));
        TextView titleView=WorkbenchUi.text(c,title,13,0xeeedf1f7);
        titleView.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
        header.addView(titleView,new LinearLayout.LayoutParams(0,-2,1));
        if(scopeTag!=null&&!scopeTag.isEmpty()){
            TextView badge=WorkbenchUi.text(c,scopeTag,11,WorkbenchUi.SCOPE_INK);
            badge.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
            badge.setPadding(dp(8),dp(3),dp(8),dp(3));
            badge.setBackground(WorkbenchUi.shape(c,WorkbenchUi.SCOPE_BG,99));
            header.addView(badge,new LinearLayout.LayoutParams(-2,-2));
        }
        body.addView(header,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout card=WorkbenchUi.column(c);
        android.graphics.drawable.GradientDrawable bg=WorkbenchUi.shape(c,WorkbenchUi.GROUP_CARD,16);
        bg.setStroke(Math.max(1,dp(.75f)),WorkbenchUi.LINE);
        card.setBackground(bg);
        card.setClipToOutline(true);
        body.addView(card,new LinearLayout.LayoutParams(-1,-2));
        return card;
    }
    /** High-readability Level-2 settings row inside a group card, with optional scope/status pill. */
    LinearLayout settingsRow(LinearLayout group,WorkbenchIcon.Kind icon,String title,String subtitle,
                             String statusPill,boolean statusActive,boolean arrow,boolean dividerBelow,
                             boolean dismissOnClick,Runnable action){
        Context c=getContext();
        LinearLayout row=new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(62));
        row.setPadding(dp(12),dp(11),dp(12),dp(11));
        row.setBackground(WorkbenchUi.touch(c,0,12));
        row.setFocusable(true);
        if(icon!=null){
            FrameLayout badge=new FrameLayout(c);
            badge.setBackground(WorkbenchUi.shape(c,statusActive?0x24ffffff:0x16ffffff,11));
            badge.addView(WorkbenchUi.icon(c,icon,statusActive?WorkbenchUi.INK:WorkbenchUi.ACCENT),
                    new FrameLayout.LayoutParams(dp(18),dp(18),Gravity.CENTER));
            LinearLayout.LayoutParams iconLp=new LinearLayout.LayoutParams(dp(36),dp(36));
            iconLp.rightMargin=dp(12);
            row.addView(badge,iconLp);
        }
        LinearLayout words=WorkbenchUi.column(c);
        LinearLayout topLine=new LinearLayout(c);
        topLine.setGravity(Gravity.CENTER_VERTICAL);
        TextView titleView=WorkbenchUi.text(c,title,15,WorkbenchUi.INK);
        titleView.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
        titleView.setMaxLines(1);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        topLine.addView(titleView,new LinearLayout.LayoutParams(0,-2,1));
        if(statusPill!=null&&!statusPill.isEmpty()){
            TextView pill=WorkbenchUi.text(c,statusPill,11,statusActive?WorkbenchUi.SUCCESS:WorkbenchUi.MUTED_READABLE);
            pill.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
            pill.setPadding(dp(8),dp(3),dp(8),dp(3));
            pill.setBackground(WorkbenchUi.shape(c,statusActive?WorkbenchUi.STATUS_ON_BG:WorkbenchUi.STATUS_OFF_BG,99));
            LinearLayout.LayoutParams pillLp=new LinearLayout.LayoutParams(-2,-2);
            pillLp.leftMargin=dp(8);
            topLine.addView(pill,pillLp);
        }
        words.addView(topLine,new LinearLayout.LayoutParams(-1,-2));
        if(subtitle!=null&&!subtitle.isEmpty()){
            TextView sub=WorkbenchUi.text(c,subtitle,12,WorkbenchUi.MUTED_READABLE);
            sub.setPadding(0,dp(4),0,0);
            sub.setMaxLines(2);
            sub.setLineSpacing(0f,1.22f);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            words.addView(sub,new LinearLayout.LayoutParams(-1,-2));
        }
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        if(arrow){
            LinearLayout.LayoutParams arrowLp=new LinearLayout.LayoutParams(dp(16),dp(16));
            arrowLp.leftMargin=dp(8);
            row.addView(WorkbenchUi.icon(c,WorkbenchIcon.Kind.NEXT,WorkbenchUi.MUTED_READABLE),arrowLp);
        }
        if(action!=null){
            row.setOnClickListener(v->{
                if(dismissOnClick)runAfterDismiss(action);
                else action.run();
            });
        }
        group.addView(row,new LinearLayout.LayoutParams(-1,-2));
        if(dividerBelow)groupDivider(group);
        return row;
    }
    /** In-place toggle row inside a group card: toggles immediately WITHOUT dismissing the dialog. */
    Switch switchRowLive(LinearLayout group,WorkbenchIcon.Kind icon,String title,String subtitle,
                         boolean checked,boolean dividerBelow,java.util.function.Consumer<Boolean> onToggle){
        Context c=getContext();
        LinearLayout row=new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(62));
        row.setPadding(dp(12),dp(11),dp(12),dp(11));
        row.setBackground(WorkbenchUi.touch(c,0,12));
        row.setFocusable(true);
        if(icon!=null){
            FrameLayout badge=new FrameLayout(c);
            badge.setBackground(WorkbenchUi.shape(c,checked?0x24ffffff:0x16ffffff,11));
            badge.addView(WorkbenchUi.icon(c,icon,WorkbenchUi.INK),
                    new FrameLayout.LayoutParams(dp(18),dp(18),Gravity.CENTER));
            LinearLayout.LayoutParams iconLp=new LinearLayout.LayoutParams(dp(36),dp(36));
            iconLp.rightMargin=dp(12);
            row.addView(badge,iconLp);
        }
        LinearLayout words=WorkbenchUi.column(c);
        TextView titleView=WorkbenchUi.text(c,title,15,WorkbenchUi.INK);
        titleView.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
        words.addView(titleView);
        if(subtitle!=null&&!subtitle.isEmpty()){
            TextView sub=WorkbenchUi.text(c,subtitle,12,WorkbenchUi.MUTED_READABLE);
            sub.setPadding(0,dp(4),0,0);
            sub.setMaxLines(2);
            sub.setLineSpacing(0f,1.22f);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            words.addView(sub);
        }
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        Switch toggle=new Switch(c);
        toggle.setShowText(false);
        toggle.setContentDescription(title);
        toggle.setChecked(checked);
        WorkbenchUi.styleSwitch(toggle);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
        lp.leftMargin=dp(12);
        row.addView(toggle,lp);
        row.setOnClickListener(v->toggle.performClick());
        toggle.setOnCheckedChangeListener((buttonView,isChecked)->{
            if(onToggle!=null)onToggle.accept(isChecked);
        });
        group.addView(row,new LinearLayout.LayoutParams(-1,-2));
        if(dividerBelow)groupDivider(group);
        return toggle;
    }
    void groupDivider(LinearLayout group){
        View line=new View(getContext());
        line.setBackgroundColor(WorkbenchUi.LINE);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,Math.max(1,dp(.65f)));
        lp.setMargins(dp(12),0,dp(12),0);
        group.addView(line,lp);
    }
    void divider(){View line=new View(getContext());line.setBackgroundColor(WorkbenchUi.LINE);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));lp.setMargins(dp(12),dp(8),dp(12),dp(8));body.addView(line,lp);}
    /** Stage menus stay in the host window; text editors keep a separate IME-capable window. */
    void preferHostSurface(){if(!hasEditor(panel))hostSurface=new HostModalSurface(activity,panel,this::dismiss,this::fit);}
    void preferHostSurface(android.widget.FrameLayout targetHost){
        if(targetHost==null){preferHostSurface();return;}
        if(!hasEditor(panel))hostSurface=new HostModalSurface(targetHost,activity.getCurrentFocus(),panel,this::dismiss,this::fit);
    }
    private static boolean hasEditor(View view){
        if(view instanceof EditText)return true;
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)if(hasEditor(group.getChildAt(i)))return true;}
        return false;
    }
    boolean inHost(){return hostSurface!=null;}
    void setPreviewPeek(boolean active,View keepVisible){
        if(previewPeeking==active)return;
        previewPeeking=active;
        if(hostSurface!=null)hostSurface.setPreviewPeek(active);
        if(active){
            peekDimmedViews.clear();
            peekOriginalAlphas.clear();
            peekClearedBgViews.clear();
            peekOriginalBgs.clear();
            applyPeekAlpha(panel,keepVisible,0f);
        }else{
            restorePeekAlpha();
        }
    }
    private boolean applyPeekAlpha(View view,View target,float hiddenAlpha){
        if(view==target)return true;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            boolean contains=false;
            for(int i=0;i<group.getChildCount();i++){
                if(containsView(group.getChildAt(i),target)){contains=true;break;}
            }
            if(contains){
                android.graphics.drawable.Drawable bg=view.getBackground();
                if(bg!=null){
                    peekClearedBgViews.add(view);
                    peekOriginalBgs.add(bg);
                    view.setBackground(null);
                }
                for(int i=0;i<group.getChildCount();i++)applyPeekAlpha(group.getChildAt(i),target,hiddenAlpha);
                return true;
            }
        }
        peekDimmedViews.add(view);
        peekOriginalAlphas.add(view.getAlpha());
        view.setAlpha(hiddenAlpha);
        return false;
    }
    private static boolean containsView(View root,View target){
        if(root==target)return true;
        if(!(root instanceof ViewGroup))return false;
        ViewGroup group=(ViewGroup)root;
        for(int i=0;i<group.getChildCount();i++)if(containsView(group.getChildAt(i),target))return true;
        return false;
    }
    private void restorePeekAlpha(){
        for(int i=0;i<peekClearedBgViews.size();i++){
            peekClearedBgViews.get(i).setBackground(peekOriginalBgs.get(i));
        }
        peekClearedBgViews.clear();
        peekOriginalBgs.clear();
        for(int i=0;i<peekDimmedViews.size();i++){
            peekDimmedViews.get(i).setAlpha(peekOriginalAlphas.get(i));
        }
        peekDimmedViews.clear();
        peekOriginalAlphas.clear();
    }
    @Override public boolean isShowing(){return inHost()?hostSurface.isShowing():super.isShowing();}
    @Override public void setOnDismissListener(android.content.DialogInterface.OnDismissListener listener){dismissed=listener;super.setOnDismissListener(listener);}
    @Override public void show(){if(inHost()){hostSurface.show();fit();}else{fitWindow();super.show();}}
    @Override public void dismiss(){
        if(previewPeeking)setPreviewPeek(false,null);
        if(!inHost()){super.dismiss();return;}
        if(!isShowing())return;hostSurface.dismiss();if(dismissed!=null)dismissed.onDismiss(this);
    }
    @Override public void onBackPressed(){
        if(onBack!=null){runAfterDismiss(onBack);return;}
        if(inHost())dismiss();else super.onBackPressed();
    }
    void fit(){
        if(isShowing())fitWindow();
    }
    private void fitWindow(){
        Rect bounds=WindowCompat.currentWindowBounds(activity);
        WindowInsets metricsInsets=WindowCompat.currentWindowInsets(activity,activity.getWindow().getDecorView());
        Insets safe=WindowCompat.systemBarsAndCutoutInsets(metricsInsets);
        WindowInsets root=panel.getRootWindowInsets();int keyboard=WindowCompat.imeInsets(root).bottom;
        if(inHost()){
            Rect usable=hostSurface.isCustomHost()
                    ?hostSurface.available(bounds,Insets.NONE,0)
                    :hostSurface.available(bounds,safe,keyboard);
            int width=Math.max(dp(240),Math.min(dp(preferredWidth),usable.width()-dp(32)));
            panel.maxHeight=Math.max(dp(160),usable.height()-dp(32));
            panel.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(panel.maxHeight,View.MeasureSpec.AT_MOST));
            hostSurface.place(width,panel.getMeasuredHeight(),usable,anchor,centerAnchor);return;
        }
        int available=Math.max(dp(160),bounds.height()-safe.top-Math.max(safe.bottom,keyboard)-dp(32));
        int width=Math.max(dp(240),Math.min(dp(preferredWidth),bounds.width()-safe.left-safe.right-dp(32)));
        boolean resized=panel.maxHeight!=available;panel.maxHeight=available;panel.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(available,View.MeasureSpec.AT_MOST));
        WindowManager.LayoutParams attrs=getWindow().getAttributes();int gravity=Gravity.CENTER,x=0,y=0;
        if(anchor!=null&&anchor.isAttachedToWindow()){
            int[] location=new int[2];anchor.getLocationOnScreen(location);gravity=Gravity.TOP|Gravity.LEFT;
            if(centerAnchor){
                int cx=location[0]+anchor.getWidth()/2-bounds.left-safe.left;
                int cy=location[1]+anchor.getHeight()/2-bounds.top-safe.top;
                x=Math.max(dp(16),Math.min(cx-width/2,bounds.width()-safe.left-safe.right-width-dp(16)));
                y=Math.max(dp(16),Math.min(cy-panel.getMeasuredHeight()/2,bounds.height()-safe.top-safe.bottom-panel.getMeasuredHeight()-dp(16)));
            }else{
                x=Math.max(dp(16),Math.min(location[0]-bounds.left-safe.left,bounds.width()-safe.left-safe.right-width-dp(16)));
                y=Math.max(dp(16),Math.min(location[1]+anchor.getHeight()+dp(8)-bounds.top-safe.top,bounds.height()-safe.top-safe.bottom-panel.getMeasuredHeight()-dp(16)));
            }
        }
        if(attrs.width!=width||attrs.height!=WindowManager.LayoutParams.WRAP_CONTENT||attrs.gravity!=gravity||attrs.x!=x||attrs.y!=y){attrs.width=width;attrs.height=WindowManager.LayoutParams.WRAP_CONTENT;attrs.gravity=gravity;attrs.x=x;attrs.y=y;getWindow().setAttributes(attrs);}
        if(resized)panel.requestLayout();
    }
    private int dp(float value){return WorkbenchUi.dp(getContext(),value);}
    private static final class Panel extends LinearLayout {
        int maxHeight=Integer.MAX_VALUE;
        Panel(Context c){super(c);}
        @Override protected void onMeasure(int width,int height){int limit=Math.min(maxHeight,View.MeasureSpec.getSize(height));super.onMeasure(width,View.MeasureSpec.makeMeasureSpec(limit,View.MeasureSpec.AT_MOST));}
    }
}
