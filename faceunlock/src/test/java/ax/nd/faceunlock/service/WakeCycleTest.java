package ax.nd.faceunlock.service;

import org.junit.Test;
import static org.junit.Assert.*;

public class WakeCycleTest {
    @Test public void screenCanWakeBeforeDisplayAndKeyguard() {
        WakeCycle c = new WakeCycle();
        c.wake();
        assertTrue(c.probe(false, false) > 0);
        assertTrue(c.probe(true, false) > 0);
        assertEquals(0, c.probe(true, true));
        assertFalse(c.pending());
    }

    @Test public void rapidCyclesDoNotInheritOldAttempts() {
        WakeCycle c = new WakeCycle();
        for (int i = 0; i < 1000; i++) {
            c.wake();
            assertEquals(24, c.probe(false, false));
            if (i % 2 == 0) {
                assertEquals(0, c.probe(true, true));
                c.wake();
                assertEquals(-1, c.probe(true, true));
            }
            c.sleep();
            assertEquals(-1, c.probe(true, true));
        }
    }

    @Test public void exhaustedRetriesAreBoundedAndRealWakeCanResume() {
        WakeCycle c = new WakeCycle();
        c.wake();
        int total = 0;
        while (c.pending()) {
            int delay = c.probe(false, false);
            assertNotEquals(0, delay);
            total += Math.max(0,delay);
            assertTrue(total < 1600);
        }
        c.wake();
        assertEquals(0, c.probe(true, true));
    }

    @Test public void userPresentAndDuplicateSignalsNeverStartALateScan() {
        WakeCycle c = new WakeCycle();
        c.wake();
        c.finish();
        c.wake();
        assertEquals(-1, c.probe(true, true));
        c.sleep();
        c.wake();
        assertEquals(0, c.probe(true, true));
    }
}
