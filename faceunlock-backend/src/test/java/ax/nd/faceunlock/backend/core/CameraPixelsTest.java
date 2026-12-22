package ax.nd.faceunlock.backend.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class CameraPixelsTest {
    private final byte[] data = {16, 32, 48, 64, 80, 96, 112, 127, -128, -128, -128, -128};

    @Test public void sharedChromaMatchesReferenceAcrossRotationAndSampling() {
        java.util.Random rng = new java.util.Random(15);
        for (int w : new int[]{2, 18, 40, 126}) {
            int h = w + 6;
            byte[] source = new byte[w*h*3/2];
            rng.nextBytes(source);
            for (int step : new int[]{1,2}) for (int angle = 0; angle < 360; angle += 90) {
                int width = w/step, height = h/step;
                int[] pixels = new int[width*height];
                CameraPixels.upright(source,w,h,step,angle,pixels);
                for (int j=0; j<height; j++) for (int i=0; i<width; i++) {
                    int y = 1192 * Math.max(0, (source[step*(j*w+i)] & 255)-16);
                    int uv = w*h + ((step*j)/2)*w + ((step*i)&~1);
                    int v = (source[uv]&255)-128, u = (source[uv+1]&255)-128;
                    int out = angle == 0 ? j*width + i : angle == 90 ? i*height + height-1-j :
                            angle == 180 ? width*height-1-(j*width+i) : (width-1-i)*height+j;
                    assertEquals(0xff000000 | bound(y+1634*v)<<16 | bound(y-833*v-400*u)<<8 |
                            bound(y+2066*u), pixels[out]);
                }
            }
        }
    }

    private static int bound(int x) { return Math.min(255,Math.max(0,x>>10)); }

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
