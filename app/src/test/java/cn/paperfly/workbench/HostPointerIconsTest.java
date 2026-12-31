package cn.paperfly.workbench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.view.PointerIcon;
import cn.paperfly.workbench.DesktopModeController.Hit;
import cn.paperfly.workbench.external.ExternalPointerTarget.Shape;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

public class HostPointerIconsTest {
    @Test
    public void mapsEveryShapeToMatchingSystemPointerType() {
        assertEquals(PointerIcon.TYPE_ARROW, HostPointerIcons.systemType(Shape.ARROW));
        assertEquals(PointerIcon.TYPE_HAND, HostPointerIcons.systemType(Shape.HAND));
        assertEquals(PointerIcon.TYPE_GRAB, HostPointerIcons.systemType(Shape.GRAB));
        assertEquals(PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW, HostPointerIcons.systemType(Shape.HORIZONTAL));
        assertEquals(PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW, HostPointerIcons.systemType(Shape.VERTICAL));
        assertEquals(PointerIcon.TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW, HostPointerIcons.systemType(Shape.DIAGONAL_DOWN));
        assertEquals(PointerIcon.TYPE_TOP_RIGHT_DIAGONAL_DOUBLE_ARROW, HostPointerIcons.systemType(Shape.DIAGONAL_UP));
        assertEquals(HostPointerIcons.NO_TYPE, HostPointerIcons.systemType(null));
    }

    @Test
    public void cacheCreatesAtMostOncePerShapeAndSkipsNull() {
        HostPointerIcons.Cache<String> cache = new HostPointerIcons.Cache<>();
        AtomicInteger calls = new AtomicInteger();

        assertNull(cache.getOrCreate(null, type -> {
            calls.incrementAndGet();
            return "type:" + type;
        }));
        assertEquals(0, calls.get());

        String firstHand = cache.getOrCreate(Shape.HAND, type -> {
            calls.incrementAndGet();
            return "type:" + type;
        });
        String secondHand = cache.getOrCreate(Shape.HAND, type -> {
            calls.incrementAndGet();
            return "unexpected:" + type;
        });
        assertSame(firstHand, secondHand);
        assertEquals("type:" + PointerIcon.TYPE_HAND, firstHand);
        assertEquals(1, calls.get());

        String grab = cache.getOrCreate(Shape.GRAB, type -> {
            calls.incrementAndGet();
            return "type:" + type;
        });
        assertEquals("type:" + PointerIcon.TYPE_GRAB, grab);
        assertEquals(2, calls.get());
    }

    @Test
    public void desktopFrameHitsMapConsistentlyToNativePointerTypes() {
        assertEquals(HostPointerIcons.NO_TYPE,
                HostPointerIcons.systemType(Hit.NONE.pointer(DesktopSession.EDGE_NONE)));
        assertEquals(PointerIcon.TYPE_ARROW,
                HostPointerIcons.systemType(Hit.MARGIN.pointer(DesktopSession.EDGE_NONE)));
        assertEquals(PointerIcon.TYPE_GRAB,
                HostPointerIcons.systemType(Hit.MOVE.pointer(DesktopSession.EDGE_NONE)));
        assertEquals(PointerIcon.TYPE_HAND,
                HostPointerIcons.systemType(Hit.MENU.pointer(DesktopSession.EDGE_NONE)));
        assertEquals(PointerIcon.TYPE_HAND,
                HostPointerIcons.systemType(Hit.MINIMIZE.pointer(DesktopSession.EDGE_NONE)));
        assertEquals(PointerIcon.TYPE_HAND,
                HostPointerIcons.systemType(Hit.MAXIMIZE.pointer(DesktopSession.EDGE_NONE)));
        assertEquals(PointerIcon.TYPE_HAND,
                HostPointerIcons.systemType(Hit.CLOSE.pointer(DesktopSession.EDGE_NONE)));

        assertEquals(PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW,
                HostPointerIcons.systemType(Hit.RESIZE.pointer(DesktopSession.EDGE_LEFT)));
        assertEquals(PointerIcon.TYPE_HORIZONTAL_DOUBLE_ARROW,
                HostPointerIcons.systemType(Hit.RESIZE.pointer(DesktopSession.EDGE_RIGHT)));
        assertEquals(PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW,
                HostPointerIcons.systemType(Hit.RESIZE.pointer(DesktopSession.EDGE_TOP)));
        assertEquals(PointerIcon.TYPE_VERTICAL_DOUBLE_ARROW,
                HostPointerIcons.systemType(Hit.RESIZE.pointer(DesktopSession.EDGE_BOTTOM)));
        assertEquals(PointerIcon.TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW,
                HostPointerIcons.systemType(Hit.RESIZE.pointer(DesktopSession.EDGE_LEFT | DesktopSession.EDGE_TOP)));
        assertEquals(PointerIcon.TYPE_TOP_LEFT_DIAGONAL_DOUBLE_ARROW,
                HostPointerIcons.systemType(Hit.RESIZE.pointer(DesktopSession.EDGE_RIGHT | DesktopSession.EDGE_BOTTOM)));
        assertEquals(PointerIcon.TYPE_TOP_RIGHT_DIAGONAL_DOUBLE_ARROW,
                HostPointerIcons.systemType(Hit.RESIZE.pointer(DesktopSession.EDGE_RIGHT | DesktopSession.EDGE_TOP)));
        assertEquals(PointerIcon.TYPE_TOP_RIGHT_DIAGONAL_DOUBLE_ARROW,
                HostPointerIcons.systemType(Hit.RESIZE.pointer(DesktopSession.EDGE_LEFT | DesktopSession.EDGE_BOTTOM)));
    }

    @Test
    public void nonClickableOrDisabledViewsDoNotReceiveHandIcon() {
        assertTrue(HostPointerIcons.shouldSetHand(true, true));
        assertFalse(HostPointerIcons.shouldSetHand(false, true));
        assertFalse(HostPointerIcons.shouldSetHand(true, false));
        assertFalse(HostPointerIcons.shouldSetHand(false, false));
    }
}
