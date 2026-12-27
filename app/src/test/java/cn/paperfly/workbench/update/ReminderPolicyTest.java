package cn.paperfly.workbench.update;

import org.junit.Test;
import static org.junit.Assert.*;

public class ReminderPolicyTest {
    @Test public void releaseNotesArePlainText(){
        assertEquals("新功能\n• 修改布局",ReminderPolicy.readableNotes("## 新功能\n- **修改**`布局`"));
    }
    @Test public void cachedVersionCannotConsumeTodaysPromptBeforeFreshResult(){
        assertFalse(ReminderPolicy.canPrompt("yesterday","yesterday","today"));
        assertFalse(ReminderPolicy.canPrompt("","","today"));
        assertTrue(ReminderPolicy.canPrompt("today","yesterday","today"));
        assertFalse(ReminderPolicy.canPrompt("today","today","today"));
    }
    @Test public void oncePerDayUnlessDisabled(){
        assertTrue(ReminderPolicy.due(true,"","day"));
        assertFalse(ReminderPolicy.due(true,"day","day"));
        assertFalse(ReminderPolicy.due(false,"last","day"));
        assertTrue(ReminderPolicy.due(true,"last","day"));
    }
    @Test public void skipOnlyTheSelectedVersion(){
        assertFalse(ReminderPolicy.available(true,"2.0.3","2.0.4","2.0.4"));
        assertTrue(ReminderPolicy.available(true,"2.0.3","2.0.10","2.0.4"));
        assertFalse(ReminderPolicy.available(false,"2.0.3","2.0.10",""));
        assertFalse(ReminderPolicy.available(true,"2.0.4","2.0.4",""));
        assertFalse(ReminderPolicy.available(true,"2.0.5","2.0.4",""));
        assertFalse(ReminderPolicy.available(true,"2.0.3","invalid",""));
    }
}
