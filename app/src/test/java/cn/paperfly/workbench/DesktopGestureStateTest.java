package cn.paperfly.workbench;

import cn.paperfly.workbench.model.DesktopGestures;
import org.junit.Test;

import static org.junit.Assert.*;

public class DesktopGestureStateTest {
    @Test public void disconnectClearsStaleActiveAndReattachWaitsUntilApplied() {
        DesktopGestureState state = new DesktopGestureState();
        DesktopGestures both = DesktopGestures.GLOBAL_CORNER_GLOBAL_PINCH;

        int gen1 = state.beginAttach();
        assertEquals("偏好已保存 · 等待生效", state.summary(both, true));
        assertTrue(state.finishApply(gen1, true, true, both));
        assertEquals("全局四指捏合、全局内滑", state.summary(both, true));

        state.disconnected();
        assertEquals("偏好已保存 · 当前未启用", state.summary(both, false));
        // Even before attached() runs on a replacement helper, stale active must stay cleared.
        assertEquals("偏好已保存 · 当前未启用", state.summary(both, true));

        int gen2 = state.beginAttach();
        assertFalse(state.isCurrent(gen1));
        assertTrue(state.isCurrent(gen2));
        assertEquals("偏好已保存 · 等待生效", state.summary(both, true));

        // Load failure or failed IPC leaves summary truthful rather than reusing old helper state.
        state.finishNoop(gen2);
        assertEquals("偏好已保存 · 当前未启用", state.summary(both, true));
    }

    @Test public void staleWorkerCompletionAndMismatchedHelperCannotOverwriteCurrentState() {
        DesktopGestureState state = new DesktopGestureState();
        DesktopGestures both = DesktopGestures.GLOBAL_CORNER_GLOBAL_PINCH;

        int attachGen = state.beginAttach();
        int saveGen = state.beginApply();
        assertFalse(state.isCurrent(attachGen));
        assertTrue(state.isCurrent(saveGen));

        // Outdated attach completion must be rejected and leave state still waiting for saveGen.
        assertFalse(state.finishApply(attachGen, true, true, both));
        assertEquals("偏好已保存 · 等待生效", state.summary(both, true));

        assertTrue(state.finishApply(saveGen, true, true, DesktopGestures.OFF));
        assertEquals("偏好已保存 · 当前未启用", state.summary(both, true));
        assertEquals("已关闭 · 可选三种手势", state.summary(DesktopGestures.OFF, true));

        // New save succeeds first, then a stale earlier attach arrives late and is ignored.
        int oldAttach = state.beginAttach();
        int cornerSave = state.beginApply();
        assertTrue(state.finishApply(cornerSave, true, true, DesktopGestures.GLOBAL_CORNER));
        assertEquals("全局内滑", state.summary(DesktopGestures.GLOBAL_CORNER, true));
        assertFalse(state.finishApply(oldAttach, true, true, both));
        assertEquals("全局内滑", state.summary(DesktopGestures.GLOBAL_CORNER, true));

        // A reply from a replaced helper binder is accepted for this generation as cleared, never active.
        int gen3 = state.beginApply();
        assertTrue(state.finishApply(gen3, false, true, both));
        assertEquals("偏好已保存 · 当前未启用", state.summary(both, true));
    }

    @Test public void orderedDisconnectBeforeReplacementAttachPreservesNewHelperRecovery() {
        DesktopGestureState state = new DesktopGestureState();
        DesktopGestures both = DesktopGestures.GLOBAL_CORNER_GLOBAL_PINCH;

        int oldGen = state.beginAttach();
        assertTrue(state.finishApply(oldGen, true, true, both));

        // Old helper disconnects inside the bridge lock before replacement helper attaches.
        state.disconnected();
        int replacementGen = state.beginAttach();
        assertFalse(state.isCurrent(oldGen));
        assertTrue(state.isCurrent(replacementGen));
        assertEquals("偏好已保存 · 等待生效", state.summary(both, true));

        assertFalse(state.finishApply(oldGen, false, false, DesktopGestures.OFF));
        assertEquals("偏好已保存 · 等待生效", state.summary(both, true));
        assertTrue(state.finishApply(replacementGen, true, true, both));
        assertEquals("全局四指捏合、全局内滑", state.summary(both, true));
    }

    @Test public void narrowerFallbackMessageStillReportedAccurately() {
        DesktopGestureState state = new DesktopGestureState();
        DesktopGestures both = DesktopGestures.GLOBAL_CORNER_GLOBAL_PINCH;
        int gen = state.beginApply();
        assertTrue(state.finishApply(gen, true, true, DesktopGestures.GLOBAL_CORNER_PINCH));
        assertEquals("捏合仅桌面生效 · 内滑全局生效", state.summary(both, true));

        int gen2 = state.beginApply();
        assertTrue(state.finishApply(gen2, true, true, DesktopGestures.CORNER_PINCH));
        assertEquals("全局手势不可用 · 仅桌面生效", state.summary(both, true));
    }
}
