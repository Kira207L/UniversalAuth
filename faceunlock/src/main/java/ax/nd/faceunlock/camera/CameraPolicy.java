package ax.nd.faceunlock.camera;

/** Frame duration is the sensor's advertised lower bound, not measured throughput. */
public final class CameraPolicy {
    private CameraPolicy() {}

    public static boolean eligible(int width, int height, long durationNs, boolean enroll) {
        // More detail for enrollment. For continuous scans, keep the inference
        // cost bounded and do not trade frame rate for extra pixels.
        int limit = enroll ? 1280 : 800;
        return width >= 640 && width <= limit && (width & 1) == 0 && (height & 1) == 0
                && height * 4 == width * 3 && durationNs > 0
                && durationNs <= (enroll ? 42_000_000L : 34_000_000L);
    }

    public static boolean suitableExposure(int low, int high) {
        // Never force a fixed high frame rate that would underexpose a dark room.
        return high == 30 && low >= 10 && low <= 20;
    }

    /** Undo the analysis rotation for a metering point in the unmirrored sensor buffer. */
    public static float[] sensorPoint(float x, float y, int rotation) {
        if (!(x >= 0 && x <= 1 && y >= 0 && y <= 1)) return null;
        switch (rotation) {
            case 0: return new float[]{x, y};
            case 90: return new float[]{y, 1 - x};
            case 180: return new float[]{1 - x, 1 - y};
            case 270: return new float[]{1 - y, x};
            default: return null;
        }
    }

    public static boolean currentFrame(long capture, long previous, long nowNs, boolean realtime) {
        if (capture <= previous || capture < 0) return false;
        // Only REALTIME timestamps may be compared to elapsedRealtimeNanos.
        return !realtime || (nowNs >= capture && nowNs - capture <= 500_000_000L);
    }
}
