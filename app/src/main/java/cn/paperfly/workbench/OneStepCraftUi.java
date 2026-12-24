package cn.paperfly.workbench;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;

/**
 * Pure-code nostalgic Smartisan craft primitives for OneStep mode:
 * machined charcoal aluminum rail, 1px top highlight bevels, recessed dark tracks,
 * tactile physical keycaps, bright silver active caps, vermilion accents, and OneStep green drag cue.
 * Zero bitmaps, zero cross-window blur, zero per-frame allocations.
 */
final class OneStepCraftUi {
    static final int CHROME_TOP = 0xFF2B2E35;
    static final int CHROME_MID = 0xFF1F2228;
    static final int CHROME_BOT = 0xFF17191E;
    static final int GROOVE_TOP = 0xFF111318;
    static final int GROOVE_BOT = 0xFF161920;
    static final int KEYCAP_TOP = 0xFF353942;
    static final int KEYCAP_BOT = 0xFF24272E;
    static final int CORNER_TOP = 0xFF3E424C;
    static final int CORNER_BOT = 0xFF282B33;
    static final int SILVER_TOP = 0xFFF3F4F6;
    static final int SILVER_BOT = 0xFFDCDFE5;
    static final int SEAM_DARK = 0xFF0A0C10;
    static final int EMPTY_TOP = 0xFF16181E;
    static final int EMPTY_BOT = 0xFF1B1E25;
    static final int VERMILION = 0xFFE04F44;
    static final int LIVE_GREEN = 0xFF5CE0A0;
    static final int ONESTEP_GREEN = 0xFF2DBE60;
    static final int ONESTEP_GREEN_FILL = 0x2A2DBE60;
    static final int INK = 0xFFF0F2F5;
    static final int MUTED = 0xFF9EA4B0;
    static final int ON_SILVER = 0xFF16181D;

    private OneStepCraftUi() {}

    static Drawable chromeBar(Context c) {
        GradientDrawable base = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {CHROME_TOP, CHROME_MID, CHROME_BOT});
        GradientDrawable topBevel = new GradientDrawable();
        topBevel.setColor(0x22FFFFFF);
        GradientDrawable bottomGroove = new GradientDrawable();
        bottomGroove.setColor(0xC4000000);
        LayerDrawable layer = new LayerDrawable(new Drawable[] {base, topBevel, bottomGroove});
        int px = Math.max(1, dp(c, 0.75f));
        layer.setLayerGravity(1, android.view.Gravity.TOP | android.view.Gravity.FILL_HORIZONTAL);
        layer.setLayerHeight(1, px);
        layer.setLayerGravity(2, android.view.Gravity.BOTTOM | android.view.Gravity.FILL_HORIZONTAL);
        layer.setLayerHeight(2, px);
        return layer;
    }

    static Drawable recessedTrack(Context c, float radiusDp) {
        float r = dp(c, radiusDp);
        GradientDrawable outerCatch = new GradientDrawable();
        outerCatch.setCornerRadius(r);
        outerCatch.setColor(0x14FFFFFF);

        GradientDrawable groove = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {GROOVE_TOP, GROOVE_BOT});
        groove.setCornerRadius(r);
        groove.setStroke(Math.max(1, dp(c, 0.75f)), 0x99000000);

        LayerDrawable layer = new LayerDrawable(new Drawable[] {outerCatch, groove});
        int px = Math.max(1, dp(c, 0.75f));
        layer.setLayerInset(1, 0, 0, 0, px);
        return layer;
    }

    static Drawable keycap(Context c, float radiusDp) {
        return beveledButton(c, KEYCAP_TOP, KEYCAP_BOT, 0x26FFFFFF, 0x99000000, radiusDp);
    }

    static Drawable cornerKeycap(Context c, float radiusDp) {
        return beveledButton(c, CORNER_TOP, CORNER_BOT, 0x33FFFFFF, 0xAA000000, radiusDp);
    }

    static Drawable silverKeycap(Context c, float radiusDp) {
        return beveledButton(c, SILVER_TOP, SILVER_BOT, 0xFFFFFFFF, 0x44000000, radiusDp);
    }

    static Drawable subtleKeycap(Context c, float radiusDp) {
        return beveledButton(c, 0xFF282B33, 0xFF1F2228, 0x1AFFFFFF, 0x80000000, radiusDp);
    }

    static Drawable primaryAppPad(Context c, float radiusDp) {
        GradientDrawable fill = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {0x26FFFFFF, 0x10FFFFFF});
        fill.setCornerRadius(dp(c, radiusDp));
        fill.setStroke(Math.max(1, dp(c, 0.6f)), 0x22FFFFFF);
        return fill;
    }

    static Drawable microBadge(Context c) {
        GradientDrawable fill = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {0xE8262931, 0xF216181E});
        fill.setCornerRadius(dp(c, 5f));
        fill.setStroke(Math.max(1, dp(c, 0.75f)), 0x2EFFFFFF);
        return fill;
    }

    static Drawable addSlotButton(Context c, float radiusDp) {
        return beveledButton(c, 0xFF2D313A, 0xFF20232A, 0x24FFFFFF, 0x88000000, radiusDp);
    }

    static Drawable indicatorPill(Context c, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    static Drawable circleDot(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    static void applyIconClip(ImageView view) {
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setOutlineProvider(ICON_OUTLINE);
        view.setClipToOutline(true);
    }

    private static Drawable beveledButton(Context c, int topColor, int bottomColor,
            int sheenColor, int borderColor, float radiusDp) {
        float r = dp(c, radiusDp);
        GradientDrawable body = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {topColor, bottomColor});
        body.setCornerRadius(r);
        body.setStroke(Math.max(1, dp(c, 0.75f)), borderColor);

        GradientDrawable sheen = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {sheenColor, 0x04FFFFFF, 0x00FFFFFF});
        sheen.setCornerRadius(r);

        LayerDrawable layers = new LayerDrawable(new Drawable[] {body, sheen});
        int inset = Math.max(1, dp(c, 0.75f));
        layers.setLayerInset(1, inset, inset, inset, inset);

        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(r);
        return new RippleDrawable(ColorStateList.valueOf(0x28FFFFFF), layers, mask);
    }

    private static final ViewOutlineProvider ICON_OUTLINE = new ViewOutlineProvider() {
        @Override public void getOutline(View target, Outline outline) {
            int w = target.getWidth();
            int h = target.getHeight();
            if (w <= 0 || h <= 0) return;
            outline.setRoundRect(0, 0, w, h, AppPanelGeometry.iconCornerRadiusPx(w, h));
        }
    };

    private static int dp(Context c, float v) {
        return WorkbenchUi.dp(c, v);
    }
}
