package ax.nd.faceunlock.backend.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class OrientationSearchTest {
    @Test public void allCameraAndHeadCombinationsWithinTwoImages() {
        for (int camera = 0; camera < 360; camera += 90) {
            for (int face = 0; face < 360; face += 90) {
                OrientationSearch tracker = new OrientationSearch();
                for (int i = 0; i < 2; i++) {
                    int primary = tracker.first(camera);
                    if (primary == face || tracker.alternate(primary, 0f) == face) {
                        assertFalse(tracker.found(face));
                        break;
                    }
                    tracker.miss();
                }
                assertEquals(face, tracker.first(camera));
                assertFalse(tracker.found(face));
                assertTrue(tracker.found((face + 90) % 360));
                tracker.reset();
                assertEquals(camera, tracker.first(camera));
            }
        }
    }

    @Test public void rollUsesClockwiseCorrectionWithoutMirroring() {
        OrientationSearch tracker = new OrientationSearch();
        assertEquals(0, tracker.alternate(270, 92));
        assertEquals(270, tracker.alternate(0, -75));
        assertEquals(270, tracker.alternate(90, -178));
    }

    @Test public void displayTurningAloneDoesNotLoseTheFace() {
        OrientationSearch tracker = new OrientationSearch();
        tracker.first(0);
        tracker.found(180);
        assertEquals(180, tracker.first(90));
        tracker.miss();
        assertEquals(270, tracker.first(90));
    }

    @Test public void recentSuccessfulRotationIsOnlyAStartingHint() {
        OrientationSearch tracker = new OrientationSearch();
        tracker.begin(270,100,200);
        assertEquals(270,tracker.first(0));
        tracker.miss();
        assertEquals(0,tracker.first(0));
        assertTrue(tracker.found(0));
        tracker.begin(270,100,120101);
        assertEquals(90,tracker.first(90));
        tracker.begin(180,100,31);
        assertEquals(90,tracker.first(90));
        tracker.begin(-1,-1,0);
        assertEquals(180,tracker.first(180));
    }
}
