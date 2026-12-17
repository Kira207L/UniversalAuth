package ax.nd.faceunlock.backend.core;

/** ML Kit Euler angles from unmirrored NV21. The subject's right is image left. */
public final class PoseCapture {
    private int candidate = -1;
    private long start;
    private float yaw0, pitch0;

    public void reset() { candidate = -1; }

    public boolean ready(int stage, float yaw, float pitch, long now) {
        float angle = stage < 2 ? yaw : pitch;
        if (stage == 0 || stage == 3) angle = -angle;
        boolean inside = stage < 2
                ? angle >= 12 && angle <= 32 && Math.abs(pitch) <= 12
                : angle >= 9 && angle <= 26 && Math.abs(yaw) <= 12;
        if (!inside || stage < 0 || stage > 3) {
            reset();
            return false;
        }
        if (candidate != stage || now - start > 500 || Math.abs(yaw - yaw0) > 5
                || Math.abs(pitch - pitch0) > 5) {
            candidate = stage;
            start = now;
            yaw0 = yaw;
            pitch0 = pitch;
        }
        return now - start >= 110;
    }
}
