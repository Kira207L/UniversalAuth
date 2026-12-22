package ax.nd.faceunlock.camera;

import org.junit.Test;
import static org.junit.Assert.*;

public class CameraPolicyTest {
    @Test public void highDetailIsReservedForSuitableStreams() {
        assertTrue(CameraPolicy.eligible(640,480,33333333,false));
        assertTrue(CameraPolicy.eligible(800,600,33333333,false));
        assertFalse(CameraPolicy.eligible(800,600,40000000,false));
        assertTrue(CameraPolicy.eligible(1280,960,40000000,true));
        assertFalse(CameraPolicy.eligible(1280,960,40000000,false));
        assertFalse(CameraPolicy.eligible(1280,720,33333333,true));
        assertFalse(CameraPolicy.eligible(2592,1944,33333333,true));
        assertFalse(CameraPolicy.eligible(640,480,0,false));
    }

    @Test public void flexibleExposurePreservesLowLightRange() {
        assertTrue(CameraPolicy.suitableExposure(15,30));
        assertFalse(CameraPolicy.suitableExposure(30,30));
        assertFalse(CameraPolicy.suitableExposure(60,60));
        assertFalse(CameraPolicy.suitableExposure(10,15));
    }

    @Test public void rejectStaleOrDuplicateFramesInTheRightClockDomain() {
        long now = 20_000_000_000L;
        assertTrue(CameraPolicy.currentFrame(now-5,now-6,now,true));
        assertFalse(CameraPolicy.currentFrame(now+1,1,now,true));
        assertFalse(CameraPolicy.currentFrame(now-500_000_001L,1,now,true));
        assertTrue(CameraPolicy.currentFrame(435,1,now,false));
        assertFalse(CameraPolicy.currentFrame(435,435,now,false));
        assertFalse(CameraPolicy.currentFrame(-1,-2,now,false));
    }
}
