package ax.nd.faceunlock.backend.core;

/** Lux alone can be stale or come from a covered bezel. Fast activation
 * requires two consistent exposures. Other cases use a settled three-frame median. */
public final class AmbientLightDecider {

    public static final long SETTLE_MS = 45L;
    public static final int SAMPLES_REQUIRED = 3;

    public static final float LUX_DARK_MAX = 12f;
    public static final float LUX_BRIGHT_MIN = 30f;

    public static final float DARK_LUMA_SENSOR_OK = 38f;
    public static final float DARK_LUMA_AMBIGUOUS = 26f;
    public static final float DARK_LUMA_CAMERA_ONLY = 30f;
    public static final float COVERED_LUMA = 3f;
    public static final float FACE_LUMA_BRIGHT = 80f;

    public static final long SENSOR_GRACE_MS = 180L;
    public static final long DARK_HOLD_MS = 45L;
    private static final long STALE_MS = 1500L;

    private final boolean hasSensor;

    private long beginMs = -1L;
    private long firstFrameMs = -1L;
    private float previous = -1f;
    private long lastFrameMs = -1L;
    private long previousFrameMs = -1L;
    private final float[] ring = new float[SAMPLES_REQUIRED];
    private int ringCount;
    private int ringPos;
    private long lastSettledMs = -1L;
    private float latest = -1f;
    private float lastFaceLuma = -1f;
    private float previousFaceLuma = -1f;
    private float lux = -1f;
    private boolean luxSeen;
    private long darkSinceMs = -1L;
    private boolean latched;
    private String reason = "idle";

    public AmbientLightDecider(boolean hasSensor) {
        this.hasSensor = hasSensor;
    }

    /** جلسة مسح جديدة: يُمسح كل شيء بما فيه القفل. */
    public synchronized void begin(long nowMs) {
        beginMs = nowMs;
        firstFrameMs = -1L;
        previous = -1f;
        previousFrameMs = lastFrameMs = -1L;
        ringCount = 0;
        ringPos = 0;
        lastSettledMs = -1L;
        latest = -1f;
        previousFaceLuma = lastFaceLuma = -1f;
        lux = -1f;
        luxSeen = false;
        darkSinceMs = -1L;
        latched = false;
        reason = "begin";
    }

    public synchronized void onLux(long nowMs, float luxValue) {
        if (!hasSensor || nowMs < beginMs || luxValue < 0f || !Float.isFinite(luxValue)) return;
        lux = luxValue;
        luxSeen = true;
    }

    /**
     * @param meanLuma متوسط سطوع الإطار (0..255)
     * @param faceLuma سطوع منطقة الوجه (0..255) أو سالب إن لم يوجد وجه
     */
    public synchronized void onCameraFrame(long nowMs, float meanLuma, float faceLuma) {
        if (!Float.isFinite(meanLuma) || meanLuma < 0 || meanLuma > 255) return;
        if (nowMs < beginMs || nowMs <= lastFrameMs) return;
        previous = latest;
        previousFrameMs = lastFrameMs;
        latest = meanLuma;
        lastFrameMs = nowMs;
        if (firstFrameMs < 0L) firstFrameMs = nowMs;
        previousFaceLuma = lastFaceLuma;
        lastFaceLuma = faceLuma >= 0f && faceLuma <= 255f ? faceLuma : -1f;
        boolean settled = nowMs - firstFrameMs >= SETTLE_MS;
        if (settled) {
            ring[ringPos] = meanLuma;
            ringPos = (ringPos + 1) % SAMPLES_REQUIRED;
            if (ringCount < SAMPLES_REQUIRED) ringCount++;
            lastSettledMs = nowMs;
        }
    }

    /** @return true إذا وجب (أو سبق) قفل الإضاءة الليلية في هذه الجلسة. */
    public synchronized boolean update(long nowMs) {
        if (latched) return true;

        if (nowMs < lastFrameMs || (lastFrameMs >= 0 && nowMs - lastFrameMs > STALE_MS))
            return hold("stale-frames");
        // A dim face can be underexposed while the rest of the room is visible.
        // Only act on two distinct, settled samples corroborated by the light sensor.
        if (luxSeen && lux < LUX_DARK_MAX && previousFrameMs >= 0 &&
                lastFrameMs - firstFrameMs >= SETTLE_MS && lastFrameMs - previousFrameMs <= 400 &&
                lastFaceLuma >= 8 && lastFaceLuma < 52 && previousFaceLuma >= 8 && previousFaceLuma < 52 &&
                Math.abs(lastFaceLuma - previousFaceLuma) <= 6 &&
                previous >= 12 && latest >= 12 && previous < 76 && latest < 76 &&
                Math.abs(latest - previous) <= 5) {
            latched = true;
            reason = "dim-face";
            return true;
        }
        if (luxSeen && lux <= 2f && lastFaceLuma < 60f &&
                previousFrameMs >= 0 && lastFrameMs - previousFrameMs <= 350 &&
                lastFrameMs - firstFrameMs >= SETTLE_MS &&
                previous >= 12 && latest >= 12 && latest < 34 && previous < 34 &&
                Math.abs(latest - previous) <= 4f) {
            latched = true;
            reason = "confirmed-dark";
            return true;
        }
        if (ringCount < SAMPLES_REQUIRED) {
            return hold("warming-up");
        }
        if (lastSettledMs >= 0L && (nowMs - lastSettledMs) > STALE_MS) {
            return hold("stale-frames");
        }

        float m = median();
        if (m < COVERED_LUMA || latest < COVERED_LUMA) {
            return hold("camera-covered");
        }
        if (lastFaceLuma >= FACE_LUMA_BRIGHT) {
            return hold("face-bright");
        }

        float threshold;
        if (hasSensor) {
            if (luxSeen) {
                if (lux >= LUX_BRIGHT_MIN) {
                    return hold("sensor-bright");
                }
                threshold = lux < LUX_DARK_MAX ? DARK_LUMA_SENSOR_OK : DARK_LUMA_AMBIGUOUS;
            } else {
                if (beginMs >= 0L && (nowMs - beginMs) < SENSOR_GRACE_MS) {
                    return hold("awaiting-sensor");
                }
                threshold = DARK_LUMA_CAMERA_ONLY;
            }
        } else {
            threshold = DARK_LUMA_CAMERA_ONLY;
        }

        // During start-up a rising exposure can look dark for several frames.
        // Only use the camera fallback once the increase slows down.
        if (latest - ring[ringPos] > 5f || latest >= threshold) {
            return hold("exposure-rising");
        }
        if (m >= threshold) {
            return hold("camera-bright");
        }

        if (darkSinceMs < 0L) darkSinceMs = lastSettledMs;
        if ((lastSettledMs - darkSinceMs) >= DARK_HOLD_MS) {
            latched = true;
            reason = "dark-latched";
            return true;
        }
        reason = "dark-pending";
        return false;
    }

    public synchronized boolean isLatched() {
        return latched;
    }

    public synchronized String reason() {
        return reason;
    }

    private boolean hold(String why) {
        darkSinceMs = -1L;
        reason = why;
        return false;
    }

    private float median() {
        float a = ring[0];
        float b = ring[1];
        float c = ring[2];
        float lo = Math.min(a, Math.min(b, c));
        float hi = Math.max(a, Math.max(b, c));
        return a + b + c - lo - hi;
    }
}
