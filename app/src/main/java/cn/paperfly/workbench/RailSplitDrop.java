package cn.paperfly.workbench;

/** Choose the closest edge in normalized main-card coordinates. */
enum RailSplitDrop {
    LEFT(1,true), RIGHT(1,false), TOP(2,true), BOTTOM(2,false);

    final int axis;
    final boolean before;

    RailSplitDrop(int axis,boolean before){
        this.axis=axis;
        this.before=before;
    }

    static RailSplitDrop at(StageLayout.Bounds area,float x,float y){
        float dx=(x-area.left)/area.width()-.5f;
        float dy=(y-area.top)/area.height()-.5f;
        if(Math.abs(dx)==Math.abs(dy)?area.width()>=area.height():Math.abs(dx)>Math.abs(dy))
            return dx<0?LEFT:RIGHT;
        return dy<0?TOP:BOTTOM;
    }

    StageLayout.Bounds region(StageLayout.Bounds area,int existing,int incoming,float gap){
        boolean horizontal=axis==1;
        int count=existing+incoming;
        float length=horizontal?area.width():area.height();
        float span=(length-gap*(count-1))*incoming/count+gap*(incoming-1);
        float start=before?0:length-span;
        return horizontal
                ?new StageLayout.Bounds(area.left+start,area.top,area.left+start+span,area.bottom)
                :new StageLayout.Bounds(area.left,area.top+start,area.right,area.top+start+span);
    }
}
