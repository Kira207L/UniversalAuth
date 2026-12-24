package ax.nd.faceunlock.overlay;

/** Original Astra 1.13 springs and choreography, shared with the desktop preview.
 * The clock drives visual events only. Authentication never waits for a frame. */
public final class UnlockMotion {
    public final Spring morph = new Spring(.41f, .85f, 0);
    public final Spring lift = new Spring(.26f, .66f, 0);
    public final Spring turn = new Spring(.47f, .77f, 0);
    public final Spring pulse = new Spring(.50f, 1, 0);
    public final Spring stretch = new Spring(.27f, .49f, 0);
    private float time;
    private int stage;
    private boolean hold;

    public void prepare() {
        if (stage != 0) return;
        morph.setTarget(1);
        stretch.kick(-3);
    }

    public void start(float ageSeconds, boolean holdForKeyguard) {
        if (stage != 0) return;
        hold = holdForKeyguard;
        // A visible countdown has already formed the padlock. Do not play
        // that part twice or snap back to a face on a very early swipe.
        time = -Math.max(0, .35f - ageSeconds);
        if (morph.target() == 1) {
            time += .21f * Math.max(0, Math.min(1, morph.get()));
            stage = 2;
        } else stage = 1;
    }

    /** Returns true exactly once, at the start of the pull back to the bezel. */
    public boolean step(float dt) {
        if (stage != 0) time += dt;
        if (stage == 1 && time >= 0) {
            morph.setTarget(1);
            stretch.kick(-3);
            stage++;
        }
        if (stage == 2 && time >= .21f) {
            lift.setTarget(.41f);
            stretch.kick(6);
            stage++;
        }
        if (stage == 3 && time >= .32f) {
            turn.setTarget(1);
            pulse.setTarget(1);
            stage++;
        }
        if (stage == 4 && time >= .56f) {
            lift.setTarget(.26f);
            stretch.kick(-3);
            stage++;
        }
        morph.step(dt);
        lift.step(dt);
        turn.step(dt);
        pulse.step(dt);
        stretch.step(dt);
        if (stage == 5 && !hold && time >= .91f) {
            stage++;
            return true;
        }
        return false;
    }
}
