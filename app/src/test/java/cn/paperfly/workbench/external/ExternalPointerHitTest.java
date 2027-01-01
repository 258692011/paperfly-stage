package cn.paperfly.workbench.external;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import cn.paperfly.workbench.external.ExternalPointerTarget.Shape;
import org.junit.Test;

public class ExternalPointerHitTest {
    @Test
    public void blankContainerWithoutPointerIconDoesNotHitAsClickable() {
        assertNull(ExternalPointerHit.fallbackShape(false, false, false, true));
        assertNull(ExternalPointerHit.fallbackShape(false, false, false, false));
    }

    @Test
    public void clickableOrPointerIconLeafReturnsHandOnlyWhenEnabled() {
        assertEquals(Shape.HAND, ExternalPointerHit.fallbackShape(true, false, false, true));
        assertEquals(Shape.HAND, ExternalPointerHit.fallbackShape(false, true, false, true));
        assertEquals(Shape.HAND, ExternalPointerHit.fallbackShape(false, false, true, true));

        assertEquals(Shape.ARROW, ExternalPointerHit.fallbackShape(true, false, true, false));
        assertEquals(Shape.ARROW, ExternalPointerHit.fallbackShape(false, false, true, false));
    }
}
