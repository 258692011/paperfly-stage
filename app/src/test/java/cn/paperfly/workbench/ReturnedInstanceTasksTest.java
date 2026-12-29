package cn.paperfly.workbench;

import cn.paperfly.workbench.model.AppTarget;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReturnedInstanceTasksTest {
    private static AppTarget extra() {
        return new AppTarget(UUID.randomUUID().toString(), "example/.Main");
    }

    @Test public void identityIsScopedToWindowComponentUserAndLiveToken() {
        ReturnedInstanceTasks history = new ReturnedInstanceTasks();
        AppTarget first = extra(), second = extra();
        Object token = new Object();
        history.remember(first, 12, token);
        assertTrue(history.lookup(first).matches(12, 0, token));
        assertNull(history.lookup(second));
        assertNull(history.lookup(new AppTarget(first.id, "other/.Main")));
        assertNull(history.lookup(new AppTarget(first.id, first.component, 10)));
        assertTrue(history.reserved(12, 0, token));
        assertFalse(history.reserved(13, 0, token));
        assertFalse(history.reserved(12, 10, token));
        assertFalse(history.reserved(12, 0, new Object()));
        assertFalse(history.reserved(12, 0, null));
    }

    @Test public void bringToFrontOrMoveBetweenLookupAndRestoreInvalidatesTheHint() {
        AppTarget target = extra();
        Object token = new Object();
        ReturnedInstanceTasks.Entry entry = new ReturnedInstanceTasks.Entry(target, 41, token);
        assertTrue(entry.canResume(41, 0, token, 0, false, false));
        assertFalse(entry.canResume(41, 0, token, 0, true, false));
        assertFalse(entry.canResume(41, 0, token, 0, false, true));
        assertFalse(entry.canResume(41, 0, token, 1, false, false));
        assertFalse(entry.canResume(41, 0, new Object(), 0, false, false));
        assertFalse(entry.canResume(41, 999, token, 0, false, false));
    }

    @Test public void normalTasksAndUnverifiableHandoffsAreNeverReserved() {
        ReturnedInstanceTasks history = new ReturnedInstanceTasks();
        AppTarget normal = new AppTarget("example/.Main"), extra = extra();
        history.remember(normal, 1, new Object());
        history.remember(extra, 2, null);
        history.remember(extra, -1, new Object());
        assertNull(history.lookup(normal));
        assertNull(history.lookup(extra));
    }

    @Test public void successfulAttachmentConsumesOnlyThatInstanceAndKeepsSiblings() {
        ReturnedInstanceTasks history = new ReturnedInstanceTasks();
        AppTarget first = extra(), second = extra();
        Object token = new Object(), sibling = new Object();
        history.remember(first, 12, token);
        history.remember(second, 13, sibling);
        history.attached(first, 14, new Object());
        assertNull(history.lookup(first));
        assertFalse(history.reserved(12, 0, token));
        assertTrue(history.reserved(13, 0, sibling));
        history.attached(new AppTarget("example/.Main"), 13, sibling);
        assertNull(history.lookup(second));
    }

    @Test public void helperLifetimeIsBoundedAndDoesNotSurviveRestart() {
        ReturnedInstanceTasks history = new ReturnedInstanceTasks();
        AppTarget first = extra(), last = extra();
        history.remember(first, 0, new Object());
        for (int i = 1; i < ReturnedInstanceTasks.LIMIT; i++) history.remember(extra(), i, new Object());
        history.remember(last, 99, new Object());
        assertNull(history.lookup(first));
        assertNotNull(history.lookup(last));
        assertNull(new ReturnedInstanceTasks().lookup(last));
    }
}
