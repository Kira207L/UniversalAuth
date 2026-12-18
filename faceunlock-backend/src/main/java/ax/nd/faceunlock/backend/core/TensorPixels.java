package ax.nd.faceunlock.backend.core;

/** Convert ARGB into the models' channel order before a single bulk buffer write. */
public final class TensorPixels {
    private TensorPixels() {}

    private static final float[] NORMALIZED = new float[256];
    static {
        for (int i = 0; i < NORMALIZED.length; i++) NORMALIZED[i] = (i - 127.5f) / 128f;
    }

    public static void pack(int[] argb, float[] output, boolean recognition, boolean planar) {
        int n = argb.length;
        if (output.length != n * 3) throw new IllegalArgumentException("Incorrect tensor size");
        // Select the channel order once per image. Both model layouts can use
        // contiguous writes, without checking the tensor type inside the loop.
        if (recognition && !planar) {
            int j = 0;
            for (int color : argb) {
                output[j++] = NORMALIZED[color >>> 16 & 255];
                output[j++] = NORMALIZED[color >>> 8 & 255];
                output[j++] = NORMALIZED[color & 255];
            }
        } else if (!recognition && planar) {
            for (int i = 0; i < n; i++) {
                int color = argb[i];
                output[i] = color & 255;
                output[i + n] = color >>> 8 & 255;
                output[i + 2 * n] = color >>> 16 & 255;
            }
        } else if (recognition) {
            for (int i = 0; i < n; i++) {
                int color = argb[i];
                output[i] = NORMALIZED[color >>> 16 & 255];
                output[i + n] = NORMALIZED[color >>> 8 & 255];
                output[i + 2 * n] = NORMALIZED[color & 255];
            }
        } else {
            int j = 0;
            for (int color : argb) {
                output[j++] = color & 255;
                output[j++] = color >>> 8 & 255;
                output[j++] = color >>> 16 & 255;
            }
        }
    }
}
