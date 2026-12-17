package ax.nd.faceunlock.backend.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class LiveCheckTest {
    private final LiveCheck check = new LiveCheck();
    private final float[] owner = {1, 0};
    private boolean frame(long t, float p) { return check.update(t, p, p, owner); }

    @Test public void photoAndWinkDoNotComplete() {
        for (int i = 0; i < 90; i++) assertFalse(frame(i * 40, .9f));
        assertFalse(check.update(3650, .05f, .9f, owner));
        assertFalse(frame(3750, .9f));
    }

    @Test public void bilateralBlinkIsFreshAndSessionBound() {
        assertFalse(frame(0, .95f));
        assertFalse(frame(200, .12f));
        assertTrue(frame(360, .9f));
        assertTrue(frame(500, .8f));
        assertFalse(frame(2000, .8f));
        assertFalse(frame(2200, .1f));
        check.reset();
        assertFalse(frame(2400, .8f));
    }

    @Test public void unknownEyesSubjectChangeAndLongClosuresFail() {
        frame(0, 1);
        frame(180, -1);
        assertFalse(frame(300, 1));
        frame(500, 0);
        assertFalse(check.update(650, 1, 1, new float[]{0, 1}));
        frame(800, 1);
        frame(1000, 0);
        assertFalse(frame(2000, 1));
    }

    @Test public void probabilityRejectsBadValuesAndPreservesLiveScore() {
        assertEquals(.93f, LiveCheck.probability(new float[]{.04f,.93f,.03f}), .00001f);
        assertEquals(-1, LiveCheck.probability(new float[]{0,Float.NaN,1}), 0);
        assertEquals(-1, LiveCheck.probability(new float[]{1,1,0}), 0);
        assertEquals(-1, LiveCheck.probability(new float[]{-1,2,0}), 0);
    }

    @Test public void fourPosesRequireDirectionAndStability() {
        PoseCapture gate = new PoseCapture();
        float[][] poses = {{-17,0}, {17,0}, {0,14}, {0,-14}};
        for (int i = 0; i < poses.length; i++) {
            float x = poses[i][0], y = poses[i][1];
            assertFalse(gate.ready(i, -x, -y, 0));
            assertFalse(gate.ready(i, -x, -y, 150));
            assertFalse(gate.ready(i, x, y, 200));
            assertTrue(gate.ready(i, x, y, 350));
            assertFalse(gate.ready(i, x, y, 1300));
        }
    }
}
