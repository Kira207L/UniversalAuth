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
        // A 2 x 2 block shares one chroma pair. Evaluate the colour offsets
        // once, including when transposing for a portrait front camera.
        if (step == 2) {
            for (int j = 0; j < h; j += 2, row += dy) {
                int uv = w * h + (j >> 1) * w;
                int out = row;
                for (int i = 0; i < w; i += 2, out += dx) {
                    int v = (nv21[uv + i] & 255) - 128;
                    int u = (nv21[uv + i + 1] & 255) - 128;
                    argb[out] = colour(nv21[j * w + i], 1634 * v, -833 * v - 400 * u, 2066 * u);
                }
            }
            return;
        }
        for (int j = 0; j < h; j += 2, row += 2 * dy) {
            int uv = w * h + (j >> 1) * w;
            int out = row;
            for (int i = 0; i < w; i += 2, out += 2 * dx) {
                int v = (nv21[uv + i] & 255) - 128;
                int u = (nv21[uv + i + 1] & 255) - 128;
                int r = 1634 * v, g = -833 * v - 400 * u, b = 2066 * u;
                int y = j * w + i;
                argb[out] = colour(nv21[y], r, g, b);
                argb[out + dx] = colour(nv21[y + 1], r, g, b);
                argb[out + dy] = colour(nv21[y + w], r, g, b);
                argb[out + dx + dy] = colour(nv21[y + w + 1], r, g, b);
            }
        }
    }

    private static int colour(byte luma, int red, int green, int blue) {
        int y = Math.max(0, (luma & 255) - 16) * 1192;
        return 0xff000000 | clamp(y + red) << 16 | clamp(y + green) << 8 | clamp(y + blue);
    }

    private static int clamp(int x) { return Math.max(0, Math.min(x >> 10, 255)); }
}
