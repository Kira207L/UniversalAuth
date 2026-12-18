package ax.nd.faceunlock.backend.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class TensorPixelsTest {
    @Test public void bothLayoutsMatchIndividualChannels() {
        java.util.Random random = new java.util.Random(314);
        for (boolean recognition : new boolean[]{true, false}) {
            int side = recognition ? 112 : 80;
            int[] pixels = new int[side * side];
            float[] out = new float[3 * pixels.length];
            for (int i = 0; i < pixels.length; i++) pixels[i] = random.nextInt();
            for (boolean planar : new boolean[]{true, false}) {
                TensorPixels.pack(pixels, out, recognition, planar);
                for (int i = 0; i < pixels.length; i++) {
                    for (int c = 0; c < 3; c++) {
                        float raw = (pixels[i] >>> (8 * (recognition ? 2 - c : c))) & 255;
                        assertEquals(recognition ? (raw - 127.5f) / 128 : raw,
                                out[planar ? i + c * pixels.length : 3 * i + c], 0);
                    }
                }
            }
        }
    }
}
