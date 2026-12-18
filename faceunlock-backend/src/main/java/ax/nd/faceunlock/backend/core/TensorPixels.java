package ax.nd.faceunlock.backend.core;

/** Model input contracts. Interleave or separate channels in one traversal before a bulk JNI copy. */
public final class TensorPixels {
    private TensorPixels() {}

    public static void pack(int[] argb, float[] output, boolean recognition, boolean planar) {
        int n = argb.length;
        if (output.length != n * 3) throw new IllegalArgumentException("Incorrect tensor size");
        int stride = planar ? n : 1;
        int next = planar ? 1 : 3;
        for (int i = 0, j = 0; i < n; i++, j += next) {
            int color = argb[i];
            int r = color >>> 16 & 255, g = color >>> 8 & 255, b = color & 255;
            output[j] = recognition ? (r - 127.5f) / 128f : b;
            output[j + stride] = recognition ? (g - 127.5f) / 128f : g;
            output[j + 2 * stride] = recognition ? (b - 127.5f) / 128f : r;
        }
    }
}
