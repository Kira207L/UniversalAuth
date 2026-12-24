package ax.nd.faceunlock.backend.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AmbientLightDeciderTest {

    /** يحاكي جلسة: إطار كاميرا كل frameMs، وفحص دوري كل tickMs. يرجع زمن القفل أو -1. */
    private static long run(AmbientLightDecider d, float[] lumaSeq, float steadyLuma, float faceLuma,
                            long frameMs, long tickMs, long totalMs, float lux, long luxAtMs) {
        d.begin(0);
        long latchedAt = -1;
        long nextFrame = 0;
        int frame = 0;
        boolean luxSent = false;
        for (long t = 0; t <= totalMs; t += tickMs) {
            if (!luxSent && lux >= 0 && t >= luxAtMs) {
                d.onLux(t, lux);
                luxSent = true;
            }
            if (t >= nextFrame) {
                float l = frame < lumaSeq.length ? lumaSeq[frame] : steadyLuma;
                d.onCameraFrame(t, l, faceLuma);
                frame++;
                nextFrame += frameMs;
            }
            if (d.update(t) && latchedAt < 0) latchedAt = t;
        }
        return latchedAt;
    }

    private static final float[] WARMUP_BRIGHT = {6, 14, 30, 55, 85, 110, 118};
    private static final float[] WARMUP_DARK = {3, 5, 9, 14, 17};

    @Test
    public void brightRoomWithExposureWarmupNeverLatches_withSensor() {
        AmbientLightDecider d = new AmbientLightDecider(true);
        assertEquals(-1, run(d, WARMUP_BRIGHT, 120, -1, 100, 40, 4000, 300, 60));
    }

    @Test
    public void brightRoomWithExposureWarmupNeverLatches_noSensor() {
        AmbientLightDecider d = new AmbientLightDecider(false);
        assertEquals(-1, run(d, WARMUP_BRIGHT, 120, -1, 100, 40, 4000, -1, 0));
    }

    @Test
    public void brightRoomWhenSensorIsSilentNeverLatches() {
        AmbientLightDecider d = new AmbientLightDecider(true);
        assertEquals(-1, run(d, WARMUP_BRIGHT, 120, -1, 100, 40, 4000, -1, 0));
    }

    @Test
    public void coveredSensorDoesNotFlashInBrightRoom() {
        AmbientLightDecider d = new AmbientLightDecider(true);
        d.begin(0);
        d.onLux(12, 0f);
        assertFalse(d.update(12));
        assertEquals(-1, run(d, WARMUP_BRIGHT, 110, -1, 60, 10, 1000, 0, 0));
        assertEquals(-1, run(d, WARMUP_DARK, 18, 95, 60, 10, 1000, 0, 0));
    }

    @Test public void darkRoomConfirmedByTwoDistinctFrames() {
        AmbientLightDecider d = new AmbientLightDecider(true);
        d.begin(0);
        d.onLux(10, 1);
        d.onCameraFrame(20, 18, -1);
        assertFalse(d.update(20));
        d.onCameraFrame(20, 18, -1);
        assertFalse(d.update(70));
        d.onCameraFrame(80, 19, -1);
        assertTrue(d.update(80));
    }

    @Test public void initialDarkLuxCanBeCorrectedBySensor() {
        AmbientLightDecider d = new AmbientLightDecider(true);
        d.begin(0);
        d.onLux(5, 0);
        d.onCameraFrame(10, 16, -1);
        assertFalse(d.update(10));
        d.onLux(20, 120);
        d.onCameraFrame(65, 16, -1);
        assertFalse(d.update(65));
    }

    @Test
    public void cameraAloneReactsWithinFirstFewFrames() {
        AmbientLightDecider d = new AmbientLightDecider(false);
        long t = run(d, WARMUP_DARK, 18, -1, 50, 10, 1000, -1, 0);
        assertTrue(t > 0 && t <= 300);
    }

    @Test
    public void dimRoomOver30LuxNeverLatches() {
        AmbientLightDecider d = new AmbientLightDecider(true);
        assertEquals(-1, run(d, WARMUP_DARK, 28, -1, 100, 40, 4000, 45, 80));
    }

    @Test
    public void ambiguousLuxNeedsDarkerCamera() {
        AmbientLightDecider a = new AmbientLightDecider(true);
        assertEquals(-1, run(a, WARMUP_DARK, 33, -1, 100, 40, 4000, 20, 80));
        AmbientLightDecider b = new AmbientLightDecider(true);
        assertTrue(run(b, WARMUP_DARK, 20, -1, 100, 40, 4000, 20, 80) > 0);
    }

    @Test
    public void silentSensorFallsBackToCameraAfterGrace() {
        AmbientLightDecider d = new AmbientLightDecider(true);
        long t = run(d, WARMUP_DARK, 18, -1, 100, 40, 4000, -1, 0);
        assertTrue("must latch via camera-only, got " + t, t > 0);
        assertTrue("not before sensor grace, got " + t, t >= AmbientLightDecider.SENSOR_GRACE_MS);
    }

    @Test
    public void coveredCameraNeverLatches() {
        AmbientLightDecider d = new AmbientLightDecider(true);
        assertEquals(-1, run(d, new float[]{1, 1, 1}, 1.5f, -1, 100, 40, 4000, 0f, 80));
    }

    @Test
    public void brightFaceVetoesEvenIfFrameIsDark() {
        AmbientLightDecider d = new AmbientLightDecider(true);
        assertEquals(-1, run(d, WARMUP_DARK, 25, 95, 100, 40, 4000, 5f, 80));
    }

    @Test
    public void latchIsPermanentUntilNextSession() {
        AmbientLightDecider d = new AmbientLightDecider(true);
        assertTrue(run(d, WARMUP_DARK, 18, -1, 100, 40, 3000, 1f, 80) > 0);
        // النور يعود لكن القفل يبقى (قاعدة: لا إطفاء أثناء المسح)
        d.onLux(5000, 500f);
        d.onCameraFrame(5000, 200f, 200f);
        assertTrue(d.update(5100));
        d.begin(9000);
        assertFalse(d.isLatched());
    }

    @Test
    public void regression_twoStaleTicksOnOneDarkFrameDoNotLatch() {
        // الخلل القديم: إطار أول معتم + تيكان متتاليان على نفس القيمة => قفل مبكر
        AmbientLightDecider d = new AmbientLightDecider(false);
        d.begin(0);
        d.onCameraFrame(0, 10f, -1f);
        for (long t = 0; t <= 1000; t += 160) assertFalse(d.update(t));
    }

    @Test
    public void staleFramesBlockDecision() {
        AmbientLightDecider d = new AmbientLightDecider(false);
        long t = run(d, WARMUP_DARK, 100, -1, 100, 40, 1200, -1, 0); // كاميرا مضيئة
        assertEquals(-1, t);
        assertFalse(d.update(1200 + 2500));
        assertEquals("stale-frames", d.reason());
    }

    @Test public void dimFaceAgainstLighterBackgroundUsesTwoSamplesAndLux() {
        AmbientLightDecider d = new AmbientLightDecider(true);
        for (float lux : new float[]{1, 9, 19, 50}) {
            d.begin(0);
            d.onLux(1,lux);
            d.onCameraFrame(20,60,40);
            assertFalse(d.update(20));
            d.onCameraFrame(120,61,42);
            assertEquals(lux < 12, d.update(120));
        }
    }

    @Test public void noFaceFlashOnRisingExposureBrightBackgroundOrMissingFace() {
        for (float[] next : new float[][]{{58,51},{61,-1},{95,42},{58,110}}) {
            AmbientLightDecider d = new AmbientLightDecider(true);
            d.begin(0);
            d.onLux(1,3);
            d.onCameraFrame(10,58,37);
            d.onCameraFrame(160,next[0],next[1]);
            assertFalse(d.update(160));
        }
    }
}
