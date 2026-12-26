package cn.paperfly.workbench;

import android.graphics.drawable.GradientDrawable;
import android.view.View;

/** Gesture-local geometry. The overlay never intercepts input or resizes live windows. */
final class RailSplitPreview {
    private final View scene;
    private final GradientDrawable highlight=new GradientDrawable();
    private final StageLayout.Bounds area;
    private final int existing,incoming;
    private final float gapX,gapY;
    private RailSplitDrop shown;
    private SplitDrop.Slot insertion;

    RailSplitPreview(View scene,StageLayout.Bounds area,int existing,int incoming,
                     float gapX,float gapY,float density){
        this.scene=scene;
        this.area=area;
        this.existing=existing;
        this.incoming=incoming;
        this.gapX=gapX;
        this.gapY=gapY;
        highlight.setColor(0x504889ff);
        highlight.setStroke(Math.max(1,Math.round(2*density)),0xff4285ff);
        highlight.setCornerRadius(14*density);
    }

    RailSplitDrop at(float x,float y){return RailSplitDrop.at(area,x,y);}

    void show(RailSplitDrop side,SplitDrop.Slot middle){
        if(side==shown&&middle==insertion)return;
        if(side==null){
            scene.getOverlay().remove(highlight);
        }else{
            StageLayout.Bounds b=middle!=null?middle.bounds():side.region(area,existing,incoming,side.axis==1?gapX:gapY);
            highlight.setBounds(Math.round(b.left),Math.round(b.top),Math.round(b.right),Math.round(b.bottom));
            if(shown==null)scene.getOverlay().add(highlight);
        }
        shown=side;
        insertion=middle;
    }
}
