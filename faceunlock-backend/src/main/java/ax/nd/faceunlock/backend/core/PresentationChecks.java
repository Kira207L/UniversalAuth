package ax.nd.faceunlock.backend.core;

/** Extra vetoes only. These signals never substitute for neural PAD, identity or attention. */
public final class PresentationChecks {
    private PresentationChecks() {}

    /**
     * Distance from nose to a face-aligned plane in ML Kit mesh coordinates.
     * p is five XYZ triples: nose, left cheek, right cheek, forehead, chin.
     * A tilted flat surface still has zero relief. Z is inferred, not sensed depth.
     */
    public static float relief(float[] p) {
        if (p == null || p.length != 15) return Float.NaN;
        for (float x : p) if (!Float.isFinite(x)) return Float.NaN;
        float ux = p[6] - p[3], uy = p[7] - p[4], uz = p[8] - p[5];
        float vx = p[12] - p[9], vy = p[13] - p[10], vz = p[14] - p[11];
        float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        double normal = Math.sqrt(nx * nx + ny * ny + nz * nz);
        double width = Math.sqrt(ux * ux + uy * uy + uz * uz);
        if (!(normal > 1 && width > 1 && Math.abs(nz) > .35 * normal)) return Float.NaN;
        float dx = (p[3] + p[6] + p[9] + p[12]) * .25f - p[0];
        float dy = (p[4] + p[7] + p[10] + p[13]) * .25f - p[1];
        float dz = (p[5] + p[8] + p[11] + p[14]) * .25f - p[2];
        return (float) ((nx * dx + ny * dy + nz * dz) * Math.signum(nz) / (normal * width));
    }

    /** Compare the existing nose / face-width feature with the matched original template. */
    public static boolean compatible(float measured, float enrolled) {
        return Float.isFinite(measured) && Float.isFinite(enrolled) && enrolled > 0f
                && measured >= .45f * enrolled && measured <= 2.2f * enrolled;
    }

    /**
     * Look for highly periodic fine chroma stripes on BOTH aligned cheeks, with
     * the same period and axis. Skin colour and constant brightness cancel out.
     * This targets some display moire patterns, not all displays or replays.
     */
    public static boolean repeatingChroma(int[] pixels, int side) {
        if (side != 112 || pixels.length != side * side) return false;
        for (int axis = 0; axis < 2; axis++) {
            int across = axis == 0 ? 1 : side;
            int along = axis == 0 ? side : 1;
            for (int period = 2; period <= 7; period++) {
                if (stripes(pixels, 62 * side + 23, across, along, period)
                        && stripes(pixels, 62 * side + 69, across, along, period)) return true;
            }
        }
        return false;
    }

    private static int chroma(int pixel) {
        return (pixel >>> 16 & 255) + (pixel & 255) - 2 * (pixel >>> 8 & 255);
    }

    private static boolean stripes(int[] pixels, int base, int dx, int dy, int period) {
        // First differences reject gradients. Require high contrast and a deep
        // minimum at the repeat lag, across several independent scan lines.
        int votes = 0;
        for (int line = 1; line < 20; line += 3) {
            int start = base + line * dy, power = 0, error = 0;
            for (int i = 0; i < 12; i++) {
                int a = start + i * dx, b = a + period * dx;
                int d = chroma(pixels[a]) - chroma(pixels[a + dx]);
                int e = chroma(pixels[b]) - chroma(pixels[b + dx]);
                power += d * d + e * e;
                error += (d - e) * (d - e);
            }
            if (power >= 24 * 14 * 14 && error * 8 < power) votes++;
        }
        return votes >= 5;
    }
}
