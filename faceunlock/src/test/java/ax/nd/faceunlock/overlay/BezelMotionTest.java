package ax.nd.faceunlock.overlay;

import org.junit.Test;
import static org.junit.Assert.*;

public class BezelMotionTest {
    private static void advance(BezelMotion motion, int hz, int count) {
        for (int i = 0; i < count; i++) motion.step(1f / hz);
    }

    @Test public void shouldersTrailTipOnEntryAndLeadOnRetraction() {
        BezelMotion motion = new BezelMotion();
        motion.show();
        advance(motion, 60, 12);
        assertTrue(motion.depth() > motion.spread() + .15f);
        advance(motion, 60, 78);
        assertEquals(1f, motion.depth(), .01f);
        motion.retract();
        advance(motion, 60, 10);
        assertTrue(motion.depth() > motion.spread() + .15f);
        advance(motion, 60, 41);
        assertTrue(motion.hidden());
    }

    @Test public void interruptIsContinuousAtSixtyAndOneTwentyHertz() {
        BezelMotion slow = new BezelMotion(), fast = new BezelMotion();
        slow.show();
        fast.show();
        for (int i = 0; i < 70; i++) {
            if (i == 14) {
                float before = slow.depth();
                slow.retract();
                fast.retract();
                assertEquals(before, slow.depth(), 0);
            }
            advance(slow, 60, 1);
            advance(fast, 120, 2);
            assertEquals(slow.spread(), fast.spread(), .001f);
            assertEquals(slow.depth(), fast.depth(), .001f);
        }
        assertTrue(slow.hidden());
    }
}
