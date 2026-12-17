package ax.nd.faceunlock.backend.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class CameraPixelsTest {
    private final byte[] data = {16, 32, 48, 64, 80, 96, 112, 127, -128, -128, -128, -128};

    @Test public void rotationsMatchUprightLandmarks() {
        int[] base = new int[8], dst = new int[8];
        CameraPixels.upright(data, 4, 2, 1, 0, base);
        assertEquals(0xff000000, base[0]);
        assertTrue(base[7] > base[0]);
        int[][] order = {{4,0,5,1,6,2,7,3}, {7,6,5,4,3,2,1,0}, {3,7,2,6,1,5,0,4}};
        for (int r = 1; r <= 3; r++) {
            CameraPixels.upright(data, 4, 2, 1, 90 * r, dst);
            for (int k = 0; k < 8; k++) assertEquals(base[order[r - 1][k]], dst[k]);
        }
        CameraPixels.upright(data, 4, 2, 2, 270, dst);
        assertEquals(base[2], dst[0]);
        assertEquals(base[0], dst[1]);
    }

    @Test public void vBeforeUProducesRed() {
        int[] dst = new int[8];
        data[8] = (byte) 220;
        CameraPixels.upright(data, 4, 2, 1, 0, dst);
        assertTrue(((dst[0] >> 16) & 255) > (dst[0] & 255));
    }

    @Test(expected = IllegalArgumentException.class)
    public void truncatedInputIsRejected() {
        CameraPixels.upright(new byte[8], 4, 2, 1, 0, new int[8]);
    }
}
