package ax.nd.faceunlock.backend.core;

/** A fresh bilateral blink by one matched identity. Missing estimates are never "closed". */
public final class LiveCheck {
    private long opened = -1, closed = -1, completed = -1;
    private float[] reference;

    public void reset() {
        reference = null;
        opened = closed = completed = -1;
    }

    public boolean update(long now, float left, float right, float[] identity) {
        if (!(left >= 0 && left <= 1 && right >= 0 && right <= 1) || identity == null) {
            reset();
            return false;
        }
        if (reference != null && (!(VerifySession.dot(reference, identity) >= .65f)
                || now < opened || now - opened > 3000
                || (closed >= 0 && completed < 0 && now - closed > 850)
                || (completed >= 0 && now - completed > 1400))) reset();
        boolean open = left >= .6f && right >= .6f;
        if (open && reference == null) {
            opened = now;
            reference = identity;
        } else if (reference != null && closed < 0 && left <= .25f && right <= .25f
                && now - opened >= 45) {
            closed = now;
        } else if (open && closed >= 0 && completed < 0 && now - closed >= 40) {
            completed = now;
        }
        return open && completed >= 0;
    }

    /** Pinned MiniFASNetV2 already includes softmax. Index 1 is live. */
    public static float probability(float[] p) {
        if (p == null || p.length != 3) return -1;
        float sum = 0;
        for (float x : p) {
            if (!(x >= 0 && x <= 1)) return -1;
            sum += x;
        }
        return Math.abs(sum - 1f) < .001f ? p[1] : -1;
    }
}
