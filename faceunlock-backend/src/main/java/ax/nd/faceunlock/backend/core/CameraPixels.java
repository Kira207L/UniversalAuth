package ax.nd.faceunlock.backend.core;

/** Convert NV21 and apply CameraX clockwise rotation in one pass. No horizontal mirroring. */
public final class CameraPixels {
    private CameraPixels() {}

    public static void upright(byte[] nv21, int w, int h, int step, int rotation, int[] argb) {
        if (w <= 0 || h <= 0 || (w & 1) != 0 || (h & 1) != 0 || (step != 1 && step != 2)
                || nv21.length < (long) w * h * 3 / 2 || argb.length < (w / step) * (h / step))
            throw new IllegalArgumentException("Invalid NV21 frame");
        int width = w / step, height = h / step;
        int row, dx, dy;
        switch (rotation) {
            case 0: row = 0; dx = 1; dy = width; break;
            case 90: row = height - 1; dx = height; dy = -1; break;
            case 180: row = width * height - 1; dx = -1; dy = -width; break;
            case 270: row = (width - 1) * height; dx = -height; dy = 1; break;
            default: throw new IllegalArgumentException("Invalid rotation");
        }
        for (int j = 0; j < h; j += step, row += dy) {
            int uv = w * h + (j >> 1) * w;
            int out = row;
            for (int i = 0; i < w; i += step, out += dx) {
                int y = Math.max(0, (nv21[j * w + i] & 255) - 16) * 1192;
                int v = (nv21[uv + (i & ~1)] & 255) - 128;
                int u = (nv21[uv + (i & ~1) + 1] & 255) - 128;
                int r = clamp(y + 1634 * v);
                int g = clamp(y - 833 * v - 400 * u);
                int b = clamp(y + 2066 * u);
                argb[out] = 0xff000000 | r << 16 | g << 8 | b;
            }
        }
    }

    private static int clamp(int x) { return Math.max(0, Math.min(x >> 10, 255)); }
}
