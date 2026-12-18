package cn.paperfly.workbench;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class StageKeyboardTest {
    private final StageKeyboard.Chord<String> chord=new StageKeyboard.Chord<>();
    private final List<String> sent=new ArrayList<>();
    private void modifiers(){
        chord.target(2);
        chord.defer(113,"Ctrl");
        chord.defer(57,"Alt");
    }

    @Test public void hostPickerDoesNotSendModifiersOrTheirReleasesToApps(){
        modifiers();
        chord.command(42);
        chord.flush(sent::add);
        assertTrue(sent.isEmpty());
        assertTrue(chord.consumed(113,true,false));
        assertTrue(chord.consumed(57,true,false));
        assertTrue(chord.consumed(42,true,false));
    }

    @Test public void appChordReplaysOriginalDownsInOrderOnlyOnce(){
        modifiers();
        chord.defer(113,"repeat");
        chord.flush(sent::add);
        chord.flush(sent::add);
        assertEquals(Arrays.asList("Ctrl","Alt"),sent);
        assertFalse(chord.consumed(113,true,false));
    }

    @Test public void focusChangeCannotLeakBufferedModifiersIntoAnotherApp(){
        modifiers();
        chord.target(3);
        chord.flush(sent::add);
        assertTrue(sent.isEmpty());
        assertTrue(chord.consumed(113,false,false));
        assertTrue(chord.consumed(113,true,false));
    }

    @Test public void newPressClearsCommandWhenDialogTookThePreviousKeyUp(){
        modifiers();
        chord.discard();
        assertFalse(chord.consumed(113,false,true));
        chord.defer(113,"new");
        chord.flush(sent::add);
        assertEquals(Arrays.asList("new"),sent);
        assertFalse(chord.consumed(113,true,false));
    }

    @Test public void cancellationOnlyReachesAnAppThatStillHoldsTheKey(){
        modifiers();
        assertTrue(chord.cancel(113,false));
        assertTrue(chord.cancel(57,false));
        chord.flush(sent::add);
        assertTrue(sent.isEmpty());
        assertFalse(chord.cancel(31,true));
        assertTrue(chord.cancel(31,false));
    }

    @Test public void hostOverlayTakingKeyUpClearsPendingKeysOnTheSameDisplay(){
        modifiers();
        chord.discard();
        chord.target(2);
        assertFalse(chord.consumed(29,false,true));
        chord.flush(sent::add);
        assertTrue(sent.isEmpty());
        assertFalse(chord.consumed(113,false,true));
    }
}
