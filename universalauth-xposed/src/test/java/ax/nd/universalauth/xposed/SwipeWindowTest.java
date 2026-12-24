package ax.nd.universalauth.xposed;

import ax.nd.universalauth.xposed.common.SwipeWindow;
import org.junit.Test;
import static org.junit.Assert.*;

public class SwipeWindowTest {
    @Test public void countdownTracksOriginalMatchNotTransportOrFirstGesture() {
        for (long dt = -1; dt <= 5100; dt++) {
            SwipeWindow w = new SwipeWindow(1000,1000,5);
            long now=1000+dt;
            assertEquals(dt>=0 && dt<5000, w.active(now,5));
            assertEquals(dt>=0 && dt<5000, SwipeWindow.remaining(1000,now)>0);
            assertEquals(dt>=0 && dt<5000, w.consume(1000,now,now,5));
            assertFalse(w.consume(1000,now,now,5));
        }
    }

    @Test public void exactDeadlineAndDelayedBroadcastFailClosed() {
        assertEquals(5000,SwipeWindow.remaining(1000,1000));
        assertEquals(1,SwipeWindow.remaining(1000,5999));
        assertEquals(0,SwipeWindow.remaining(1000,6000));
        assertFalse(new SwipeWindow(1000,1020,3).consume(1000,5999,6000,3));
        assertFalse(new SwipeWindow(1000,1020,3).consume(1000,1020,4999,3));
        assertTrue(new SwipeWindow(1000,1020,3).consume(1000,5880,5999,3));
    }

    @Test public void userChangeMismatchAndScreenOffInvalidateRatherThanPause() {
        SwipeWindow changed = new SwipeWindow(500,520,9);
        assertFalse(changed.active(1000,10));
        assertFalse(changed.consume(500,1020,1060,9));
        SwipeWindow slept = new SwipeWindow(500,520,9);
        slept.cancel();
        assertFalse(slept.consume(500,600,610,9));
        SwipeWindow mismatch = new SwipeWindow(500,520,9);
        assertFalse(mismatch.consume(499,550,570,9));
        assertFalse(mismatch.consume(500,551,571,9));
    }

    @Test public void cannotOpenWindowUsingStaleOrUnorderedTimes() {
        assertFalse(new SwipeWindow(0,1,1).active(2,1));
        assertFalse(new SwipeWindow(1,1501,1).active(1501,1));
        assertFalse(new SwipeWindow(2,3,-1).active(4,-1));
        assertFalse(new SwipeWindow(100,90,1).active(110,1));
        assertFalse(new SwipeWindow(100,140,1).consume(100,135,150,1));
        assertFalse(new SwipeWindow(100,140,1).consume(100,161,160,1));
    }

    @Test public void onlyRisingUserDismissalFromVisibleRestCounts() {
        SwipeProgress s = new SwipeProgress();
        assertFalse(s.update(true,true,.7f)); // already mid-gesture when face matched
        assertFalse(s.update(true,false,0));
        assertFalse(s.update(true,true,.04f));
        assertFalse(s.update(true,true,.11f));
        assertTrue(s.update(true,true,.24f));
        assertFalse(s.update(true,true,.91f));
        assertFalse(s.update(true,false,0));
        assertFalse(s.update(true,true,.8f));
    }

    @Test public void programmaticHiddenOrInvalidProgressCannotConfirm() {
        SwipeProgress s = new SwipeProgress();
        for (float a : new float[]{.4f,1,Float.NaN,Float.POSITIVE_INFINITY,-1}) {
            assertFalse(s.update(true,false,0));
            assertFalse(s.update(true,false,a));
            assertFalse(s.update(true,true,.7f));
            assertFalse(s.update(true,false,0));
            assertFalse(s.update(false,true,a));
            assertFalse(s.update(true,true,.8f));
        }
    }
}
