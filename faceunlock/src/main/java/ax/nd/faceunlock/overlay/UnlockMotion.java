package ax.nd.faceunlock.overlay;

/** Historical timings shared by the settings preview, overlay and desktop renderer.
 * The visual timeline never delays a request to Android. */
public final class UnlockMotion {
    public static final String KEY_STYLE = "lock_motion_style";
    public static final int CLASSIC = 14, PULSE = 15;
    public final Spring morph, turn;
    public final Spring lift = new Spring(.26f, .66f, 0);
    public final Spring pulse = new Spring(.50f, 1, 0);
    public final Spring stretch = new Spring(.27f, .49f, 0);
    private final boolean quick;
    private float time;
    private int stage;
    private boolean hold;

    public UnlockMotion() { this(CLASSIC); }
    public UnlockMotion(int style) {
        quick = style == PULSE;
        morph = quick ? new Spring(.30f, .83f, 0) : new Spring(.41f, .85f, 0);
        turn = quick ? new Spring(.34f, .76f, 0) : new Spring(.47f, .77f, 0);
    }

    /** Form the body at match, while the system considers the request. */
    public void prepare() {
        if (stage != 0 || morph.target() == 1) return;
        morph.setTarget(1);
        if (quick) morph.kick(3.2f);
        stretch.kick(-2);
    }

    public void start(float ageSeconds, boolean holdForKeyguard) {
        if (stage != 0) return;
        prepare();
        hold = holdForKeyguard;
        // 1.14 uses the live spring position. A late reply must not replay
        // the face or leave a fully formed padlock waiting a second time.
        time = quick ? 0 : -Math.max(0, Math.max(.19f-ageSeconds, (1-morph.get())*.10f));
        stage = 1;
        if (quick) {
            lift.setTarget(.41f);
            lift.kick(3);
            turn.setTarget(1);
            turn.kick(3.5f);
            pulse.setTarget(1);
            stretch.kick(4);
            stage = 3;
        }
    }

    /** Returns true exactly once, at the start of the pull back to the bezel. */
    public boolean step(float dt) {
        if (stage != 0) time += dt;
        if (stage == 1 && time >= 0) {
            lift.setTarget(.41f);
            stretch.kick(5);
            stage++;
        }
        if (stage == 2 && time >= .075f) {
            turn.setTarget(1);
            pulse.setTarget(1);
            stage++;
        }
        if (stage == 3 && time >= (quick ? .165f : .26f)) {
            lift.setTarget(.26f);
            stretch.kick(-2);
            stage++;
        }
        morph.step(dt);
        lift.step(dt);
        turn.step(dt);
        pulse.step(dt);
        stretch.step(dt);
        if (stage == 4 && !hold && time >= (quick ? .32f : .46f)) {
            stage++;
            return true;
        }
        return false;
    }
}
