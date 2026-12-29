package cn.paperfly.workbench;

import cn.paperfly.workbench.model.AppTarget;
import org.junit.Test;
import static org.junit.Assert.*;

public class ColdCardFramesTest {
    private final ColdCardFrames.Cache cache = new ColdCardFrames.Cache();
    private final AppTarget app = new AppTarget("example.app/.Main");
    private final ColdCardFrames.Key key = new ColdCardFrames.Key("current", "card", app);
    private final ColdCardFrames.Frame marker = new ColdCardFrames.Frame(null, null);

    @Test public void onlySameWorkspaceCardInstanceAndUserCanRead() {
        cache.reserve(key).frame = marker;
        assertSame(marker, cache.read(new ColdCardFrames.Key("current", "card", new AppTarget(app.component))));
        assertNull(cache.read(new ColdCardFrames.Key("saved", "card", app)));
        assertNull(cache.read(new ColdCardFrames.Key("current", "other", app)));
        assertNull(cache.read(new ColdCardFrames.Key("current", "card", new AppTarget(app.component, 10))));
        assertNull(cache.read(new ColdCardFrames.Key("current", "card", new AppTarget("be120f64-ec32-424f-ba56-e8d85439dba2", app.component))));
    }

    @Test public void lateCompletionCannotRestoreReplacedOrProtectedFrame() {
        ColdCardFrames.Cache.Entry old = cache.reserve(key);
        ColdCardFrames.Cache.Entry fresh = cache.reserve(key);
        old.frame = marker;
        assertNull(cache.read(key));
        cache.forget(key);
        fresh.frame = marker;
        assertNull(cache.read(key));
    }

    @Test public void appLockRevokesOtherCombinationsAndPendingCopiesOnlyForThisUser() {
        ColdCardFrames.Key other = new ColdCardFrames.Key("saved", "second", new AppTarget("example.app/.Other"));
        ColdCardFrames.Key clone = new ColdCardFrames.Key("current", "clone", new AppTarget(app.component, 10));
        ColdCardFrames.Cache.Entry pending = cache.reserve(key);
        cache.reserve(other).frame = marker;
        cache.reserve(clone).frame = marker;
        cache.forgetPackage(0, app.packageName);
        pending.frame = marker;
        assertNull(cache.read(key));
        assertNull(cache.read(other));
        assertSame(marker, cache.read(clone));
    }

    @Test public void pendingCopiesCountTowardsBoundAndCannotUndoEviction() {
        ColdCardFrames.Cache.Entry old = cache.reserve(key);
        for (int i = 0; i < ColdCardFrames.LIMIT; i++)
            cache.reserve(new ColdCardFrames.Key("current", "card" + i, app));
        old.frame = marker;
        assertNull(cache.read(key));
    }
}
