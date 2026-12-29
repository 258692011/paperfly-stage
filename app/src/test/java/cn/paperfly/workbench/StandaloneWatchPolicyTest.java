package cn.paperfly.workbench;

import org.junit.Test;
import static org.junit.Assert.*;

public class StandaloneWatchPolicyTest {
    @Test public void detachedPollingKeepsFastDiscoveryAndSlowsOnScreenOff(){
        StandaloneWatchPolicy policy=new StandaloneWatchPolicy();
        assertEquals(1000L,policy.onSuccess(false));
        assertEquals(1000L,policy.onSuccess(false,true));
        assertEquals(30000L,policy.onSuccess(false,false));
    }

    @Test public void attachedPollingUsesSteadyIntervalAndDetachRestoresDiscovery(){
        StandaloneWatchPolicy policy=new StandaloneWatchPolicy();
        assertEquals(15000L,policy.onSuccess(true));
        assertEquals(15000L,policy.onSuccess(true,true));
        assertEquals(60000L,policy.onSuccess(true,false));
        assertEquals(1000L,policy.onSuccess(false));
    }

    @Test public void failuresUseBoundedExponentialBackoff(){
        StandaloneWatchPolicy policy=new StandaloneWatchPolicy();
        assertEquals(1000L,policy.onFailure());
        assertEquals(2000L,policy.onFailure());
        assertEquals(4000L,policy.onFailure());
        assertEquals(8000L,policy.onFailure());
        assertEquals(16000L,policy.onFailure());
        assertEquals(30000L,policy.onFailure());
        assertEquals(30000L,policy.onFailure());
    }

    @Test public void failureLogsAreRateLimited(){
        StandaloneWatchPolicy policy=new StandaloneWatchPolicy();
        policy.onFailure();
        assertTrue(policy.shouldLogFailure(1000L));
        policy.onFailure();
        assertFalse(policy.shouldLogFailure(30999L));
        policy.onFailure();
        assertTrue(policy.shouldLogFailure(31000L));
    }

    @Test public void successfulRecoveryResetsBackoffAndLogEpisode(){
        StandaloneWatchPolicy policy=new StandaloneWatchPolicy();
        policy.onFailure();
        assertTrue(policy.shouldLogFailure(1000L));
        policy.onFailure();
        policy.onFailure();
        assertEquals(15000L,policy.onSuccess(true));
        assertEquals(1000L,policy.onFailure());
        assertTrue(policy.shouldLogFailure(2000L));
        assertEquals(1000L,policy.onSuccess(false));
        assertEquals(1000L,policy.onFailure());
    }

    @Test public void onlyTransitionsIntoStateOnWakeDetachedScreenOffSleep(){
        final int STATE_UNKNOWN = 0;
        final int STATE_OFF = 1;
        final int STATE_ON = 2;
        final int STATE_DOZE = 3;
        final int STATE_DOZE_SUSPEND = 4;
        assertTrue(StandaloneWatchPolicy.isScreenOnTransition(STATE_OFF, STATE_ON, STATE_ON));
        assertTrue(StandaloneWatchPolicy.isScreenOnTransition(STATE_DOZE, STATE_ON, STATE_ON));
        assertTrue(StandaloneWatchPolicy.isScreenOnTransition(STATE_DOZE_SUSPEND, STATE_ON, STATE_ON));
        assertTrue(StandaloneWatchPolicy.isScreenOnTransition(STATE_UNKNOWN, STATE_ON, STATE_ON));
        assertFalse(StandaloneWatchPolicy.isScreenOnTransition(STATE_ON, STATE_ON, STATE_ON));
        assertFalse(StandaloneWatchPolicy.isScreenOnTransition(STATE_ON, STATE_OFF, STATE_ON));
        assertFalse(StandaloneWatchPolicy.isScreenOnTransition(STATE_OFF, STATE_OFF, STATE_ON));
        assertFalse(StandaloneWatchPolicy.isScreenOnTransition(STATE_OFF, STATE_DOZE, STATE_ON));
    }
}
