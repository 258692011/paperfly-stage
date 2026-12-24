package cn.paperfly.workbench;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class SceneDiagnosticsQueueTest {
    private final ArrayDeque<Runnable> main=new ArrayDeque<>();
    private final List<Integer> snapshots=new ArrayList<>();
    private boolean moving;
    private int scene;
    private final SceneDiagnosticsQueue queue=new SceneDiagnosticsQueue(
            main::add,main::remove,()->moving,()->snapshots.add(scene));

    @Test public void repeatedRequestsCaptureTheLatestSceneOnceAfterDispatch() {
        queue.request();
        scene=1;
        queue.request();
        assertTrue(snapshots.isEmpty());
        assertEquals(1,main.size());
        main.remove().run();
        assertEquals(List.of(1),snapshots);
        queue.scheduleIfIdle();
        assertTrue(main.isEmpty());
    }

    @Test public void animationStartingAfterRequestDefersUntilTheFinalSave() {
        queue.request();
        moving=true;
        main.remove().run();
        for(int i=0;i<20;i++)queue.request();
        assertTrue(main.isEmpty());
        assertTrue(snapshots.isEmpty());
        moving=false;
        scene=2;
        queue.request();
        main.remove().run();
        assertEquals(List.of(2),snapshots);
    }

    @Test public void interruptedAnimationCapturesAfterSnapWithoutAnotherSave() {
        moving=true;
        queue.request();
        assertTrue(main.isEmpty());
        moving=false;
        queue.scheduleIfIdle();
        scene=3;
        queue.scheduleIfIdle();
        assertEquals(1,main.size());
        main.remove().run();
        assertEquals(List.of(3),snapshots);
    }

    @Test public void lifecycleFlushCancelsTheOldCallbackAndAllowsReuse() {
        queue.request();
        moving=true;
        queue.flush();
        queue.flush();
        assertTrue(main.isEmpty());
        assertEquals(List.of(0),snapshots);
        scene=4;
        queue.request();
        queue.flush();
        assertEquals(List.of(0,4),snapshots);
        moving=false;
        queue.scheduleIfIdle();
        assertTrue(main.isEmpty());
        scene=5;
        queue.request();
        main.remove().run();
        assertEquals(List.of(0,4,5),snapshots);
    }
}
