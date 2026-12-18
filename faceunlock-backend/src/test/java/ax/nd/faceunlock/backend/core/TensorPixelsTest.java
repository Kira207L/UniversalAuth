package ax.nd.faceunlock.backend.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class TensorPixelsTest {
    @Test public void allChannelValuesSurviveBulkTransfer() {
        int[] colors = new int[256];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = (i << 16) | ((255 - i) << 8) | ((i + 97) & 255);
        }
        float[] values = new float[3 * colors.length];
        java.nio.ByteBuffer bytes = java.nio.ByteBuffer.allocateDirect(values.length * 4)
                .order(java.nio.ByteOrder.nativeOrder());
        java.nio.FloatBuffer floats = bytes.asFloatBuffer();
        for (boolean recognition : new boolean[]{true, false, true}) {
            TensorPixels.pack(colors, values, recognition, !recognition);
            floats.rewind();
            floats.put(values);
            assertEquals(0, bytes.position());
            for (int i = 0; i < colors.length; i++) {
                int b = (i + 97) & 255;
                if (recognition) {
                    assertEquals((i - 127.5f) / 128f, bytes.getFloat(i * 12), 0);
                    assertEquals((127.5f - i) / 128f, bytes.getFloat(i * 12 + 4), 0);
                    assertEquals((b - 127.5f) / 128f, bytes.getFloat(i * 12 + 8), 0);
                } else {
                    assertEquals(b, bytes.getFloat(i * 4), 0);
                    assertEquals(255 - i, bytes.getFloat((256 + i) * 4), 0);
                    assertEquals(i, bytes.getFloat((512 + i) * 4), 0);
                }
            }
        }
    }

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
