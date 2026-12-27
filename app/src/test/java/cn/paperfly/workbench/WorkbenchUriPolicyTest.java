package cn.paperfly.workbench;

import cn.paperfly.workbench.model.WorkspaceMode;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

import static org.junit.Assert.*;

public final class WorkbenchUriPolicyTest {
    @Test public void desktopShortcutIsExplicitAndDoesNotDependOnAStoredRecipeOrAppList() {
        WorkbenchUriPolicy.Command desktop = WorkbenchUriPolicy.Command.mode(WorkspaceMode.PC_DESKTOP);
        assertEquals("paperfly://mode?name=desktop", desktop.toCanonicalUri());
        assertTrue(desktop.suppressesEmptyColdPicker());
        assertEquals(desktop, WorkbenchUriPolicy.parse(desktop.toCanonicalUri()).command);
    }


    @Test public void parsesCoreCommandsAndAliases() {
        assertEquals(WorkbenchUriPolicy.Command.simple(WorkbenchUriPolicy.Action.OPEN),
                WorkbenchUriPolicy.parse("paperfly://").command);
        assertEquals(WorkbenchUriPolicy.Command.simple(WorkbenchUriPolicy.Action.OPEN),
                WorkbenchUriPolicy.parse("paperfly://open").command);
        assertEquals(WorkbenchUriPolicy.Command.simple(WorkbenchUriPolicy.Action.OPEN),
                WorkbenchUriPolicy.parse("PAPERFLY://workbench/open").command);
        assertEquals(WorkbenchUriPolicy.Command.simple(WorkbenchUriPolicy.Action.OPEN_CURRENT),
                WorkbenchUriPolicy.parse("paperfly://open-current").command);
        assertEquals(WorkbenchUriPolicy.Command.simple(WorkbenchUriPolicy.Action.OPEN_CURRENT),
                WorkbenchUriPolicy.parse("paperfly://current").command);
        assertEquals(WorkbenchUriPolicy.Command.fullscreen(WorkbenchUriPolicy.FullscreenState.TOGGLE),
                WorkbenchUriPolicy.parse("paperfly://fullscreen").command);
        assertEquals(WorkbenchUriPolicy.Command.fullscreen(WorkbenchUriPolicy.FullscreenState.ON),
                WorkbenchUriPolicy.parse("paperfly://fullscreen?state=on").command);
        assertEquals(WorkbenchUriPolicy.Command.fullscreen(WorkbenchUriPolicy.FullscreenState.OFF),
                WorkbenchUriPolicy.parse("paperfly://fullscreen?state=off").command);
        assertEquals(WorkbenchUriPolicy.Command.simple(WorkbenchUriPolicy.Action.ADD_APP),
                WorkbenchUriPolicy.parse("paperfly://add-app").command);
        assertEquals(WorkbenchUriPolicy.Command.openApp("com.example.notes"),
                WorkbenchUriPolicy.parse("paperfly://add-app?pkg=com.example.notes").command);
        assertEquals(WorkbenchUriPolicy.Command.openApp("com.example.notes"),
                WorkbenchUriPolicy.parse("paperfly://open-app?pkg=com.example.notes").command);
        assertEquals(WorkbenchUriPolicy.Command.simple(WorkbenchUriPolicy.Action.SHELF),
                WorkbenchUriPolicy.parse("paperfly://shelf").command);
        assertEquals(WorkbenchUriPolicy.Command.simple(WorkbenchUriPolicy.Action.MENU),
                WorkbenchUriPolicy.parse("paperfly://menu").command);
        assertEquals(WorkbenchUriPolicy.Command.simple(WorkbenchUriPolicy.Action.HOME),
                WorkbenchUriPolicy.parse("paperfly://home").command);
    }

    @Test public void parsesAllWorkspaceModesAndWorkspaceIds() {
        assertEquals(WorkbenchUriPolicy.Command.mode(null),
                WorkbenchUriPolicy.parse("paperfly://mode").command);
        for (WorkspaceMode mode : WorkspaceMode.values()) {
            String uri = WorkbenchUriPolicy.Command.mode(mode).toCanonicalUri();
            WorkbenchUriPolicy.ParseResult result = WorkbenchUriPolicy.parse(uri);
            assertTrue("Expected valid mode URI: " + uri, result.ok());
            assertEquals(WorkbenchUriPolicy.Action.MODE, result.command.action);
            assertEquals(mode, result.command.mode);
        }
        WorkbenchUriPolicy.ParseResult ws = WorkbenchUriPolicy.parse("paperfly://workspace?id=ws-123_abc");
        assertTrue(ws.ok());
        assertEquals(WorkbenchUriPolicy.Action.WORKSPACE, ws.command.action);
        assertEquals("ws-123_abc", ws.command.workspaceId);
    }

    @Test public void rejectsInvalidSchemesActionsAndUnsafeParameters() {
        assertFalse(WorkbenchUriPolicy.parse(null).ok());
        assertFalse(WorkbenchUriPolicy.parse("").ok());
        assertFalse(WorkbenchUriPolicy.parse("https://paperfly.cn/open").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://unknown-action").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://fullscreen?state=maybe").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://open-app").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://open-app?pkg=com.example/MainActivity").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://open-app?pkg=singleword").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://workspace?id=../etc/passwd").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://mode?name=nonexistent").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://open-app?pkg=%ZZ").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://open?extra=1").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://open-current?user=10").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://fullscreen?state=on&extra=1").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://open-app?pkg=com.a.b&pkg=com.c.d").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://open-app?pkg=com.a.b&%70kg=com.c.d").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://open-app?pkg=com.a.b&package=com.c.d").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://add-app?pkg=").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://mode?name=stage&mode=parallel").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://mode?name=").ok());
        assertFalse(WorkbenchUriPolicy.parse("paperfly://workspace?id=ws1&extra=2").ok());

        StringBuilder tooLong = new StringBuilder("paperfly://open?x=");
        for (int i = 0; i < 600; i++) tooLong.append('a');
        assertFalse(WorkbenchUriPolicy.parse(tooLong.toString()).ok());
    }

    @Test public void pickCurrentComponentSkipsWorkbenchSystemUiAndReferrerGestureApp() {
        String picked = WorkbenchUriPolicy.pickCurrentComponent(Arrays.asList(
                "cn.paperfly.workbench/.StageActivity",
                "cn.paperfly.workbench.v2/cn.paperfly.workbench.StageActivity",
                "com.gesture.helper/com.gesture.helper.TriggerActivity",
                "com.android.systemui/com.android.systemui.SystemUI",
                "com.example.reader/com.example.reader.MainActivity",
                "com.example.browser/com.example.browser.Main"
        ), "com.gesture.helper");
        assertEquals("com.example.reader/com.example.reader.MainActivity", picked);

        assertNull(WorkbenchUriPolicy.pickCurrentComponent(Collections.singletonList(
                "com.gesture.helper/com.gesture.helper.TriggerActivity"), "com.gesture.helper"));
        assertNull(WorkbenchUriPolicy.pickCurrentComponent(Collections.emptyList(), null));
    }

    @Test public void allPresetsRoundTripThroughParser() {
        assertFalse(WorkbenchUriPolicy.presets().isEmpty());
        for (WorkbenchUriPolicy.Preset preset : WorkbenchUriPolicy.presets()) {
            WorkbenchUriPolicy.ParseResult parsed = WorkbenchUriPolicy.parse(preset.uri);
            assertTrue("Preset failed to parse: " + preset.uri, parsed.ok());
            assertEquals(preset.uri, parsed.command.toCanonicalUri());
        }
    }

    @Test public void pendingCommandExpiryRejectsStaleAndClockRollback() {
        assertFalse(WorkbenchUriPolicy.isExpired(1000L, 1000L));
        assertFalse(WorkbenchUriPolicy.isExpired(1000L, 16_000L));
        assertTrue(WorkbenchUriPolicy.isExpired(1000L, 16_001L));
        assertTrue(WorkbenchUriPolicy.isExpired(1000L, 999L));
    }
}
