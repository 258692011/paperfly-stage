package cn.paperfly.workbench;

/** One automatic entry per launch intent; explicit management visits never bounce back. */
final class EntryRoute {
    private boolean pending, fallbackReady;
    EntryRoute(boolean pending){this(pending,false);}
    EntryRoute(boolean pending,boolean fallbackReady){
        this.pending=pending;
        this.fallbackReady=pending&&fallbackReady;
    }
    // A child activity returning to Home is still part of the same launch.
    void launch(boolean showHome){pending=!showHome;fallbackReady=false;}
    void allowHomeFallback(){fallbackReady=true;}
    boolean fallbackReady(){return fallbackReady;}
    boolean pending(){return pending;}
    void stayHome(){pending=false;}
    void managementOpened(boolean explicitTarget){
        if(!explicitTarget)stayHome();
    }
    boolean take(boolean active,boolean authorized,boolean loaded,boolean busy,boolean shortcut){
        if(!pending||!active||!authorized||!loaded||busy||shortcut)return false;
        pending=false;return true;
    }
}
