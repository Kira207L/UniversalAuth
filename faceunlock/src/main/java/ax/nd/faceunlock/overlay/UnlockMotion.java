package ax.nd.faceunlock.overlay;

/** Pre-shape only the closed lock during verification. Never open it speculatively.
 * Sample the confirmation at the current transition time, including time spent
 * waiting on SystemUI, instead of starting a second timeline on the home screen.
 */
public final class UnlockMotion {
    private UnlockMotion() {}

    public static float confirm(Spring morph, Spring lift, Spring swing, long systemMs) {
        morph.setTarget(1f);
        lift.setTarget(.41f);
        lift.kick(3f);
        swing.setTarget(1f);
        swing.kick(4f);
        int elapsed = (int)Math.min(108L, Math.max(48L, systemMs));
        for (int t = 0; t < elapsed; t += 8) {
            float dt = Math.min(8, elapsed - t) / 1000f;
            if (morph.get() < .98f) morph.step(dt);
            lift.step(dt);
            swing.step(dt);
        }
        return elapsed / 1000f;
    }
}
