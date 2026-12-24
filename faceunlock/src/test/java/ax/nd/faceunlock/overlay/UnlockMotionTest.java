package ax.nd.faceunlock.overlay;

import org.junit.Test;
import static org.junit.Assert.*;

public class UnlockMotionTest {
    @Test public void originalSequenceHasDistinctLiftTurnSettleAndReturnAtEveryRefreshRate() {
        for (int fps : new int[]{60, 90, 120}) {
            UnlockMotion m = new UnlockMotion();
            m.start(1, false);
            int returns = 0;
            for (int i = 1; i <= 2*fps; i++) {
                float t = (float)i/fps;
                if (m.step(1f/fps)) {
                    assertTrue(t >= .909f && t <= .911f + 1f/fps);
                    returns++;
                }
                if (i == 1) assertTrue(m.morph.get() > 0 && m.morph.get() < .10f);
                if (t < .209f) assertEquals(0, m.lift.get(), 0);
                if (t > .23f && t < .54f) assertEquals(.41f, m.lift.target(), 0);
                if (t < .319f) assertEquals(0, m.turn.get(), 0);
                if (t > .35f) assertTrue(m.turn.get() > 0);
                if (t > .59f) assertEquals(.26f, m.lift.target(), 0);
                if (t > .70f) assertEquals(1, m.turn.get(), .04f);
            }
            assertEquals(1, returns);
        }
    }

    @Test public void fastRecognitionAllowsBezelToExpand() {
        UnlockMotion m = new UnlockMotion();
        m.start(.15f, false);
        for (int i=0;i<10;i++) m.step(1f/60);
        assertEquals(0,m.morph.get(),0);
        for (int i=0;i<4;i++) m.step(1f/60);
        assertTrue(m.morph.get() > 0);
    }

    @Test public void readyLockDoesNotMorphBackToFaceOrPlayTwice() {
        for (boolean nativeOpen : new boolean[]{true,false}) {
            UnlockMotion m = new UnlockMotion();
            m.prepare();
            for (int i=0;i<60;i++) assertFalse(m.step(1f/60));
            assertEquals(1, m.morph.get(), .01f);
            assertEquals(0, m.turn.get(), 0);
            m.start(1, nativeOpen);
            assertFalse(m.step(.016f));
            assertTrue(m.lift.get() > 0 && m.turn.get() == 0);
            m.start(1, !nativeOpen);
            int count=0;
            for (int i=0;i<300;i++) if (m.step(1f/60)) count++;
            assertEquals(nativeOpen ? 0 : 1, count);
            assertEquals(1,m.turn.get(),.001);
        }
    }
}
