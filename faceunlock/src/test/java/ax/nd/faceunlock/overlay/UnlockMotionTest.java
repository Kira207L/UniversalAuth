package ax.nd.faceunlock.overlay;

import org.junit.Test;
import static org.junit.Assert.*;

public class UnlockMotionTest {
    @Test public void legacySpringsMoveTogetherFromTheFirstFrameWithoutFastForward() {
        for (int fps : new int[]{60, 90, 120}) {
            Spring morph = new Spring(.30f, .83f, 0);
            Spring swing = new Spring(.34f, .76f, 0);
            Spring lift = new Spring(.26f, .66f, 0);
            morph.setTarget(1); morph.kick(3.2f);
            lift.setTarget(.41f); lift.kick(3);
            swing.setTarget(1); swing.kick(3.5f);
            for (int n=0; n<fps/4; n++) {
                morph.step(1f/fps); lift.step(1f/fps); swing.step(1f/fps);
                if (n==0) {
                    assertTrue(swing.get() > 0 && swing.get() < .2f);
                    assertTrue(morph.get() > 0 && morph.get() < .2f);
                    assertTrue(lift.get() > 0 && lift.get() < .2f);
                }
            }
            assertTrue(swing.get()>.94f);
        }
    }

    @Test public void onlyInwardSwipeOnTheVisibleCapsuleConfirms() {
        assertTrue(CapsuleSwipe.inward(0,3,52,100));
        assertTrue(CapsuleSwipe.inward(1,-50,0,120));
        assertTrue(CapsuleSwipe.inward(2,4,-45,80));
        assertTrue(CapsuleSwipe.inward(3,48,3,90));
        assertFalse(CapsuleSwipe.inward(0,0,0,160));
        assertFalse(CapsuleSwipe.inward(0,12,-52,200));
        assertFalse(CapsuleSwipe.inward(1,-42,44,140));
        assertFalse(CapsuleSwipe.inward(1,-100,2,1));
        assertFalse(CapsuleSwipe.inward(2,1,-90,1900));
        assertFalse(CapsuleSwipe.inward(-1,50,5,100));
    }
}
