package ax.nd.faceunlock.camera;

import java.nio.ByteBuffer;

/** Pack a YUV_420_888 plane without assuming contiguous rows or interleaved chroma. */
public final class Nv21 {
    private Nv21() {}

    public static void plane(ByteBuffer source, int stride, int pixel, int width, int height,
                             byte[] dest, int offset, int step) {
        ByteBuffer data = source.duplicate();
        if (pixel == 1 && step == 1 && stride == width) {
            data.get(dest, offset, width * height);
            return;
        }
        int start = data.position();
        for (int y = 0; y < height; y++) {
            int row = start + y * stride;
            if (pixel == 1 && step == 1) {
                data.position(row);
                data.get(dest, offset, width);
                offset += width;
            } else {
                for (int x = 0; x < width; x++, offset += step)
                    dest[offset] = data.get(row + x * pixel);
            }
        }
    }
}
