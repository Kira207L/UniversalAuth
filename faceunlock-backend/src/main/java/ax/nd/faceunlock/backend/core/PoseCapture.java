package ax.nd.faceunlock.backend.core;

/** Displacements from the user's resting pose, in unmirrored camera coordinates. */
public final class PoseCapture {
    private int candidate = -1;
    private long start;
    private float yaw0, pitch0;

    public void reset() { candidate = -1; }

    // The fourth calibration slot was zero in existing registrations.
    // Pack front yaw and pitch to 0.1 degrees, keeping zero for legacy templates.
    public static float baseline(float yaw, float pitch) {
        if (!(Math.abs(yaw) <= 18 && Math.abs(pitch) <= 18)) return 0;
        return 1 + (180 + Math.round(yaw * 10)) * 361 + 180 + Math.round(pitch * 10);
    }

    public static int bucket(float yaw, float pitch, float sign, float baseline) {
        if (baseline >= 1 && baseline <= 361 * 361 && baseline == (int) baseline) {
            int packed = (int) baseline - 1;
            yaw -= (packed / 361 - 180) * .1f;
            pitch -= (packed % 361 - 180) * .1f;
        }
        if (Math.abs(yaw) >= Math.abs(pitch) && Math.abs(yaw) > 11)
            return yaw * (sign == 0 ? 1 : sign) >= 0 ? 0 : 1;
        if (Math.abs(pitch) > 9) return pitch > 0 ? 2 : 3;
        return 4;
    }

    public static float progress(int stage, float yaw, float pitch) {
        switch (stage) {
            case 0: return -yaw / 9f;
            case 1: return yaw / 9f;
            case 2: return pitch / 7f;
            case 3: return -pitch / 7f;
            default: return 0;
        }
    }

    /** Guide toward the first missing arc until the user moves toward another one. */
    public static int target(int mask, float yaw, float pitch) {
        float best = 0;
        int selected = -1;
        for (int i = 0; i < 4; i++) {
            if ((mask & (1 << i)) != 0) continue;
            float value = progress(i, yaw, pitch);
            if (selected < 0 || value > best) {
                selected = i;
                best = Math.max(0, value);
            }
        }
        return selected;
    }

    public boolean ready(int stage, float yaw, float pitch, long now) {
        boolean inside = progress(stage, yaw, pitch) >= 1f && (stage < 2
                ? Math.abs(yaw) <= 34 && Math.abs(pitch) <= 17
                : Math.abs(pitch) <= 29 && Math.abs(yaw) <= 17);
        if (!inside) {
            reset();
            return false;
        }
        if (candidate != stage || now < start || now - start > 700 || Math.abs(yaw - yaw0) > 7
                || Math.abs(pitch - pitch0) > 7) {
            candidate = stage;
            start = now;
            yaw0 = yaw;
            pitch0 = pitch;
        }
        return now - start >= 75;
    }
}
