package ax.nd.faceunlock.overlay;

/**
 * The middle pulls away from the bezel first. Tension propagates toward
 * the shoulders, which recover first on release. Positions and velocities
 * stay continuous even if a scan is interrupted while the edge is moving.
 */
public final class BezelMotion {
    private final Spring tip = new Spring(.73f, .70f, 0);
    private final Spring shoulders = new Spring(.40f, .83f, 0);
    private final Spring returnTip = new Spring(.61f, .94f, 0);
    private boolean closing;
    private float tension;

    public void show() {
        if (closing) {
            tip.snapTo(returnTip.get());
            tip.kick(returnTip.velocity());
        }
        closing = false;
        tip.setTarget(1);
    }

    public void retract() {
        if (closing) return;
        closing = true;
        returnTip.snapTo(tip.get());
        returnTip.kick(tip.velocity());
        tension = tip.get() > .92f ? .055f : 0f;
        returnTip.setTarget(tension > 0 ? 1.115f : 0f);
        shoulders.setTarget(0);
    }

    public void step(float seconds) {
        if (!(seconds > 0f)) return;
        float dt = Math.min(seconds, .064f);
        int n = Math.max(1, Math.round(dt * 240));
        float h = dt / n;
        for (int i = 0; i < n; i++) {
            if (closing) {
                if (tension <= 0f) returnTip.setTarget(0f);
                tension -= h;
                returnTip.step(h);
            } else {
                tip.step(h);
                shoulders.setTarget(tip.get());
            }
            shoulders.step(h);
        }
    }

    public float depth() { return Math.max(0, closing ? returnTip.get() : tip.get()); }
    public float spread() { return CapsuleGeometry.clamp01(shoulders.get()); }
    public boolean hidden() { return closing && depth() < .007f && spread() < .01f; }
}
