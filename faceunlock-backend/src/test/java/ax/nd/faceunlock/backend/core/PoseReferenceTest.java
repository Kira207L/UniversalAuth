package ax.nd.faceunlock.backend.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class PoseReferenceTest {
    @Test public void offAxisRestPoseUsesTheSameConventionAsEnrollment() {
        for (int x = -18; x <= 18; x++) for (int y = -18; y <= 18; y++) {
            float b = PoseCapture.baseline(x,y);
            assertEquals(4,PoseCapture.bucket(x,y,-1,b));
            assertEquals(0,PoseCapture.bucket(x-13,y,-1,b));
            assertEquals(1,PoseCapture.bucket(x+13,y,-1,b));
            assertEquals(2,PoseCapture.bucket(x,y+11,-1,b));
            assertEquals(3,PoseCapture.bucket(x,y-11,-1,b));
        }
    }

    @Test public void preUpgradeTemplatesKeepTheirSignAndNeutralOrigin() {
        assertEquals(0,PoseCapture.bucket(-14,0,-1,0));
        assertEquals(1,PoseCapture.bucket(-14,0,1,0));
        assertEquals(3,PoseCapture.bucket(-2,-12,-1,0));
        assertEquals(0f,PoseCapture.baseline(Float.NaN,0),0);
        assertEquals(0f,PoseCapture.baseline(19,0),0);
    }
}
