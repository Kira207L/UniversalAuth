package ax.nd.faceunlock.overlay;

import org.junit.Test;
import static org.junit.Assert.*;

public class UpwardGestureTest {
    private final UpwardGesture gesture = new UpwardGesture();

    @Test public void aSingleUpwardReleaseConfirmsOnce() {
        assertTrue(gesture.begin(3,1000,105,400));
        assertFalse(gesture.update(3,1050,112,365,false));
        assertFalse(gesture.update(3,1090,110,313,false));
        assertTrue(gesture.update(3,1100,111,300,true));
        assertFalse(gesture.update(3,1101,111,290,true));
    }

    @Test public void rejectTapsShortDragsAndWrongDirections() {
        for (float[] end : new float[][]{{10,100},{10,60},{60,100},{20,201},{44,58},{Float.NaN,10}}) {
            gesture.begin(0,5,10,100);
            assertFalse(gesture.update(0,85,end[0],end[1],true));
        }
    }

    @Test public void rejectDifferentFingerCancellationAndInvalidTime() {
        for(long delay : new long[]{-1,0,39,1501,5000}) {
            gesture.begin(4,100,30,130);
            assertFalse(gesture.update(4,100+delay,30,40,true));
        }
        gesture.begin(4,200,30,130);
        assertFalse(gesture.update(1,280,30,50,true));
        assertFalse(gesture.update(4,290,30,42,true));
        gesture.begin(2,200,30,130);
        gesture.cancel();
        assertFalse(gesture.update(2,340,30,35,true));
    }

    @Test public void rejectSidewaysGestureThatLaterCurvesUp() {
        gesture.begin(0,200,30,130);
        assertFalse(gesture.update(0,245,78,120,false));
        assertFalse(gesture.update(0,300,42,20,true));
    }
}
