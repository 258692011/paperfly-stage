package cn.paperfly.workbench;

// The existing app-owned session token also receives changes for its own live displays.
oneway interface IStageSession {
    void onScreenOnRequests(in int[] displayIds);
}
