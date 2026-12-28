package cn.paperfly.workbench;

import android.annotation.SuppressLint;
import android.util.Log;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Shell-only task visibility transactions for displays already validated by the engine. */
@SuppressLint({"PrivateApi","BlockedPrivateApi"})
final class LiveTaskVisibility implements LiveWindowActivity.Backend {
    private final LiveTaskCompat tasks;
    private final List<LiveTaskCompat.Root> handoffRoots;
    private final LiveTaskTransaction transactions;
    private final Object reclaimedToken;

    LiveTaskVisibility()throws Exception{
        this(null);
    }

    LiveTaskVisibility(Object reclaimedToken)throws Exception{
        this(reclaimedToken, null);
    }

    LiveTaskVisibility(Object reclaimedToken, List<LiveTaskCompat.Root> handoffRoots)throws Exception{
        this.handoffRoots = handoffRoots;
        this.reclaimedToken = reclaimedToken;
        tasks = handoffRoots == null ? LiveTaskCompat.connect() : null;
        transactions = new LiveTaskTransaction();
    }

    @Override public List<LiveWindowActivity.Task> snapshot()throws Exception{
        List<LiveWindowActivity.Task> result=new ArrayList<>();
        for (LiveTaskCompat.Root root : handoffRoots != null ? handoffRoots : tasks.roots(true)) {
            result.add(new LiveWindowActivity.Task(
                    root.id, root.displayId, root.userId, root.token, root.focused, root.topActivity != null, root.visible));
        }
        return result;
    }

    @Override public void apply(List<LiveWindowActivity.Task> tasks,boolean active,Set<Object> inputTokens)throws Exception{
        if(active&&LiveCanvasPolicy.needsTaskRevealTransition(android.os.Build.MANUFACTURER,
                android.os.Build.DEVICE,android.os.Build.VERSION.SDK_INT)){
            Object transaction=transactions.create();
            for(LiveWindowActivity.Task task:tasks)if(inputTokens.contains(task.token))
                transactions.setFocusableIfSupported(transaction,task.token,true);
            transactions.apply(transaction);
            for(LiveWindowActivity.Task task:tasks)transactions.show(task.token,true);
            Log.i("WorkbenchLive","VISIBILITY transition tasks="+tasks.size()+" inputTokens="+inputTokens.size());
            return;
        }
        Object transaction=transactions.create();
        for(LiveWindowActivity.Task task:tasks){
            transactions.setHidden(transaction,task.token,!active);
            if(inputTokens.contains(task.token))transactions.setFocusableIfSupported(transaction,task.token,active);
        }
        if (!active && matchesReclaimedTask(reclaimedToken, tasks)) {
            transactions.applyReclaimedPause(transaction, reclaimedToken);
        } else {
            transactions.apply(transaction);
        }
        Log.i("WorkbenchLive","VISIBILITY active="+active+" tasks="+tasks.size()+" inputTokens="+inputTokens.size());
    }

    // inputTokens tracks focus changes. A verified task may have never received focus.
    static boolean matchesReclaimedTask(Object token, List<LiveWindowActivity.Task> tasks) {
        return token != null && tasks.size() == 1 && token.equals(tasks.get(0).token);
    }
}
