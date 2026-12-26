package cn.paperfly.workbench;

import org.junit.Test;

import static org.junit.Assert.*;

public final class WorkbenchUriDispatchTest {

    @Test public void rejectsForgedUnknownOrBlankTokens() {
        WorkbenchUriDispatch dispatch = new WorkbenchUriDispatch();
        String realToken = dispatch.issue(
                WorkbenchUriPolicy.Command.simple(WorkbenchUriPolicy.Action.ADD_APP),
                null, null, false, 1000L);
        assertNull(dispatch.peek(null, 1000L));
        assertNull(dispatch.peek("", 1000L));
        assertNull(dispatch.peek("forged-token", 1000L));
        assertNull(dispatch.consume("forged-token", 1000L));
        // Forged attempts must not discard the genuine pending command.
        assertNotNull(dispatch.peek(realToken, 1000L));
    }

    @Test public void consumesAtMostOncePreventingRecreationReplay() {
        WorkbenchUriDispatch dispatch = new WorkbenchUriDispatch();
        String token = dispatch.issue(
                WorkbenchUriPolicy.Command.fullscreen(WorkbenchUriPolicy.FullscreenState.TOGGLE),
                "com.gesture.app", null, false, 2000L);
        WorkbenchUriDispatch.Pending first = dispatch.consume(token, 2500L);
        assertNotNull(first);
        assertEquals(WorkbenchUriPolicy.Action.FULLSCREEN, first.command.action);
        assertEquals("com.gesture.app", first.referrerPackage);
        assertNull(dispatch.peek(token, 2501L));
        assertNull(dispatch.consume(token, 2501L));
    }

    @Test public void expiresUsingOriginalIssueTimestampWithoutReset() {
        WorkbenchUriDispatch dispatch = new WorkbenchUriDispatch();
        String token = dispatch.issue(
                WorkbenchUriPolicy.Command.simple(WorkbenchUriPolicy.Action.OPEN_CURRENT),
                null, "com.example.app/com.example.app.Main", false, 5000L);
        assertNotNull(dispatch.peek(token, 5000L + WorkbenchUriPolicy.PENDING_COMMAND_TTL_MS));
        assertNull(dispatch.consume(token, 5000L + WorkbenchUriPolicy.PENDING_COMMAND_TTL_MS + 1L));
        assertNull(dispatch.peek(token, 5000L + WorkbenchUriPolicy.PENDING_COMMAND_TTL_MS));
    }

    @Test public void newerCommandInvalidatesPreviousAndCancelIsScoped() {
        WorkbenchUriDispatch dispatch = new WorkbenchUriDispatch();
        String first = dispatch.issue(
                WorkbenchUriPolicy.Command.simple(WorkbenchUriPolicy.Action.MENU),
                null, null, false, 1000L);
        String second = dispatch.issue(
                WorkbenchUriPolicy.Command.simple(WorkbenchUriPolicy.Action.SHELF),
                null, null, false, 1200L);
        assertNotEquals(first, second);
        assertNull(dispatch.peek(first, 1200L));
        // Cancelling an older token must not wipe out the newer command.
        dispatch.cancel(first);
        assertNotNull(dispatch.peek(second, 1300L));
        dispatch.cancel(second);
        assertNull(dispatch.peek(second, 1300L));
    }

    @Test public void preservesDeferredCurrentLookupFlag() {
        WorkbenchUriDispatch dispatch = new WorkbenchUriDispatch();
        String retainedTimeoutToken = dispatch.issue(
                WorkbenchUriPolicy.Command.simple(WorkbenchUriPolicy.Action.OPEN_CURRENT),
                "com.gesture.app", null, false, 3000L);
        WorkbenchUriDispatch.Pending retained = dispatch.consume(retainedTimeoutToken, 3100L);
        assertNotNull(retained);
        assertNull(retained.resolvedComponent);
        assertFalse(retained.allowDeferredCurrentLookup);

        String coldStartToken = dispatch.issue(
                WorkbenchUriPolicy.Command.simple(WorkbenchUriPolicy.Action.OPEN_CURRENT),
                "com.gesture.app", null, true, 3200L);
        WorkbenchUriDispatch.Pending cold = dispatch.consume(coldStartToken, 3300L);
        assertNotNull(cold);
        assertTrue(cold.allowDeferredCurrentLookup);
    }

    @Test public void coldStartWorkspaceCommandEnforcesOneShotAndTtl() {
        WorkbenchUriDispatch dispatch = new WorkbenchUriDispatch();
        String token = dispatch.issue(
                WorkbenchUriPolicy.Command.workspace("ws-work-1"),
                null, null, false, 10_000L);
        // Still valid before TTL expires.
        WorkbenchUriDispatch.Pending peeked = dispatch.peek(token, 10_000L + WorkbenchUriPolicy.PENDING_COMMAND_TTL_MS);
        assertNotNull(peeked);
        assertEquals(WorkbenchUriPolicy.Action.WORKSPACE, peeked.command.action);
        assertEquals("ws-work-1", peeked.command.workspaceId);

        // Consuming once invalidates subsequent replay on Activity recreation.
        assertNotNull(dispatch.consume(token, 12_000L));
        assertNull(dispatch.consume(token, 12_001L));

        // Waiting past TTL (e.g. slow activation) expires the workspace command.
        String expiredToken = dispatch.issue(
                WorkbenchUriPolicy.Command.workspace("ws-work-2"),
                null, null, false, 20_000L);
        assertNull(dispatch.peek(expiredToken, 20_000L + WorkbenchUriPolicy.PENDING_COMMAND_TTL_MS + 1L));
        assertNull(dispatch.consume(expiredToken, 20_000L + WorkbenchUriPolicy.PENDING_COMMAND_TTL_MS + 1L));
    }
}
