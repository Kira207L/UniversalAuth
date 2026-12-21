package ax.nd.faceunlock.backend.core;

import org.junit.Test;
import java.util.Random;
import static org.junit.Assert.*;

public class PresentationChecksTest {
    @Test public void tiltedPlaneAndRaisedNoseAreDifferent() {
        float[] face = {0,0,0, -50,0,-20, 50,0,20, 0,-60,-10, 0,60,10};
        assertEquals(0f, PresentationChecks.relief(face), 1e-5f);
        face[2] = -16f;
        float relief = PresentationChecks.relief(face);
        assertTrue(relief > .10f && relief < .18f);
        for (int i = 0; i < face.length; i++) face[i] = face[i] * 2.25f + 37;
        assertEquals(relief, PresentationChecks.relief(face), 1e-5f);
    }

    @Test public void degenerateOrUnusableMeshFailsClosed() {
        assertTrue(Float.isNaN(PresentationChecks.relief(new float[15])));
        float[] face = {0,0,0, -50,0,-20, 50,0,20, 0,-60,-10, 0,60,10};
        face[3] = Float.NaN;
        assertTrue(Float.isNaN(PresentationChecks.relief(face)));
        assertTrue(Float.isNaN(PresentationChecks.relief(null)));
    }

    @Test public void originalDepthIsRequired() {
        assertFalse(PresentationChecks.compatible(.12f, Float.NaN));
        assertFalse(PresentationChecks.compatible(.12f, 0));
        assertFalse(PresentationChecks.compatible(.04f, .16f));
        assertFalse(PresentationChecks.compatible(.4f, .15f));
        assertTrue(PresentationChecks.compatible(.12f, .15f));
    }

    private static int[] chart(int period, boolean vertical, boolean both) {
        int[] pixels = new int[112*112];
        for (int i = 0; i < pixels.length; i++) {
            int x = i % 112, y = i / 112;
            int delta = both || x < 56 ? ((vertical ? x : y) % period == 0 ? 28 : -16) : 0;
            pixels[i] = 0xff94735a + (delta << 8);
        }
        return pixels;
    }
    @Test public void repeatingColourInBothCheeksOnEitherAxis() {
        for (int p = 2; p <= 7; p++) {
            assertTrue(PresentationChecks.repeatingChroma(chart(p, true, true), 112));
            assertTrue(PresentationChecks.repeatingChroma(chart(p, false, true), 112));
            assertFalse(PresentationChecks.repeatingChroma(chart(p, true, false), 112));
        }
    }

    @Test public void noiseGradientsAndMonochromeShadowsAreNotScreenEvidence() {
        int[] pixels = new int[112*112];
        Random random = new Random(14);
        for (int base : new int[]{0xff23130e,0xff775544,0xffc48d68}) {
            for (int i = 0; i < pixels.length; i++)
                pixels[i] = base + (i % 112 / 4) * 0x10101 + random.nextInt(15) * 256;
            assertFalse(PresentationChecks.repeatingChroma(pixels, 112));
            for (int i = 0; i < pixels.length; i++) pixels[i] = base + (i % 3) * 0x101010;
            assertFalse(PresentationChecks.repeatingChroma(pixels, 112));
        }
    }
}
