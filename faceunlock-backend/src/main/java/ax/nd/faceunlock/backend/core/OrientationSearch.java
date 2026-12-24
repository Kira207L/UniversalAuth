package ax.nd.faceunlock.backend.core;

/**
 * CameraX gives the sensor-to-display rotation, which need not be sensor-to-face.
 * Always try the last successful orientation first. On misses visit the opposite
 * pair then the perpendicular pair, with no more than two detector calls per image.
 */
public final class OrientationSearch {
    private int base = -1, selected = -1, offset;

    public void reset() { base = selected = -1; offset = 0; }

    /** Only the orientation of a recent successful scan is a hint.
     * No detections, identity, liveness or scores survive. */
    public void begin(int lastRotation, long verifiedAt, long now) {
        reset();
        if (verifiedAt >= 0 && now >= verifiedAt && now - verifiedAt <= 120000L
                && lastRotation >= 0 && lastRotation < 360 && lastRotation % 90 == 0) {
            selected = lastRotation;
        }
    }

    public int first(int requested) {
        if (requested != base) {
            base = requested;
            offset = 0;
        }
        int start = selected >= 0 ? selected : base;
        return (start + offset) % 360;
    }

    public int alternate(int first, float roll) {
        // ML Kit positive Euler Z is counterclockwise. Convert back to upright pixels.
        if (Float.isFinite(roll) && Math.abs(roll) > 48) {
            return (first + 360 + 90 * Math.round(roll / 90f)) % 360;
        }
        return (first + 180) % 360;
    }

    public void miss() { offset = 90 - offset; }

    /** A changed orientation breaks any unfinished authentication streak. */
    public boolean found(int rotation) {
        boolean changed = selected >= 0 && selected != rotation;
        selected = rotation;
        offset = 0;
        return changed;
    }
}
