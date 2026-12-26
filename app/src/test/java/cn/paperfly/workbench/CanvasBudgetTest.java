package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public class CanvasBudgetTest {
    @Test public void externalGrowthChargesExistingWindowsAndPreservesBudgetFallback(){
        CanvasBudget budget=new CanvasBudget();
        CanvasSize uhd=CanvasSize.nativeDisplay(3840,2160,384);
        long full=(long)uhd.width*uhd.height,small=1920L*1080;
        for(int i=1;i<=5;i++)assertTrue(budget.reserve(i,small,small));
        for(int i=1;i<=4;i++){
            assertSame(uhd,budget.fitExternal(i,uhd));
            budget.updatePixels(i,full);
        }
        assertTrue(budget.fitExternal(5,uhd).matches(1920,1080,192,false));
        assertFalse(budget.reserve(6,full,small));
        budget.release(1);
        assertSame(uhd,budget.fitExternal(5,uhd));
        assertEquals(1920,budget.fitExternal(6,uhd).width);
    }
    @Test public void windowsKeepTheirInitialQualityWithinTheSession(){
        CanvasBudget budget=new CanvasBudget(1000);
        assertTrue(budget.reserve(1,600,300));
        assertTrue(budget.reserve(1,600,300));
        assertFalse(budget.reserve(2,600,300));
        assertFalse(budget.reserve(2,600,300));
    }
    @Test public void removingAWindowReleasesOnlyItsReservation(){
        CanvasBudget budget=new CanvasBudget(1000);
        assertTrue(budget.reserve(1,600,300));
        assertFalse(budget.reserve(2,600,300));
        budget.release(1);
        assertTrue(budget.reserve(3,600,300));
        budget.release(1);
        assertTrue(budget.reserve(3,600,300));
    }
    @Test public void firstWindowCanAlwaysOpenWhenItsNativeBufferExceedsTheBudget(){
        CanvasBudget budget=new CanvasBudget(1000);
        assertTrue(budget.reserve(1,1200,300));
        assertFalse(budget.reserve(2,600,300));
    }
    @Test public void releasingAFailedWindowFreesBudgetForRetryAndLaterWindows(){
        CanvasBudget budget=new CanvasBudget(1000);
        assertTrue(budget.reserve(1,600,300));
        budget.release(1);
        assertTrue(budget.reserve(2,600,300));
        assertFalse(budget.reserve(1,600,300));
    }
    @Test public void updatingReservationPixelsAdjustsUsedBudgetForSubsequentWindows(){
        CanvasBudget budget=new CanvasBudget(1000);
        assertTrue(budget.reserve(1,500,250));
        // Expanding window 1 (e.g. WeType supersampling) consumes budget so window 2 falls back.
        budget.updatePixels(1,800);
        assertFalse(budget.reserve(2,300,150));
        // Reverting window 1 back to 1:1 releases the delta for window 3.
        budget.updatePixels(1,500);
        assertTrue(budget.reserve(3,300,150));
    }
    @Test public void optionalPhoneCanvasOnlySpendsTheAvailableNativeBudget(){
        CanvasBudget budget=new CanvasBudget(1000);
        assertFalse(budget.canFitNative(1,400));
        assertTrue(budget.reserve(1,300,100));
        assertTrue(budget.reserve(2,200,100));
        assertTrue(budget.canFitNative(1,800));
        assertFalse(budget.canFitNative(1,801));
        budget.updatePixels(1,700);
        assertFalse(budget.reserve(3,500,100));
        assertFalse(budget.canFitNative(1,701));
        budget.release(2);
        assertTrue(budget.canFitNative(1,900));
        assertFalse(budget.canFitNative(3,200));
    }
    @Test public void clearingBudgetReleasesAllReservationsForWorkspaceSwitch(){
        CanvasBudget budget=new CanvasBudget(1000);
        assertTrue(budget.reserve(1,600,300));
        assertFalse(budget.reserve(2,600,300));
        budget.clear();
        // After switching saved workspaces, new windows start with an empty session budget
        // (including first-window native exemption and fresh multi-window allowance).
        assertTrue(budget.reserve(10,1200,300));
        budget.clear();
        assertTrue(budget.reserve(20,500,250));
        assertTrue(budget.reserve(21,500,250));
        assertFalse(budget.reserve(22,500,250));
    }
}
