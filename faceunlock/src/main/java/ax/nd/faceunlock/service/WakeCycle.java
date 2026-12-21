package ax.nd.faceunlock.service;

/** One scan per wake. Display, power and keyguard notifications can arrive in any order. */
public final class WakeCycle {
    private static final int[] DELAYS_MS = {24, 42, 70, 110, 160, 240, 360, 480};
    private int retry;
    private boolean armed;
    private boolean consumed;

    public void sleep() {
        armed = false;
        consumed = false;
        retry = 0;
    }

    public void wake() {
        if (!consumed) armed = true;
    }

    public void finish() {
        consumed = true;
        armed = false;
    }

    public boolean pending() { return armed; }

    /** Zero starts a scan, a positive value reschedules the probe, -1 stops probing. */
    public int probe(boolean displayReady, boolean lockedAndInteractive) {
        if (!armed) return -1;
        if (displayReady && lockedAndInteractive) {
            finish();
            return 0;
        }
        if (retry < DELAYS_MS.length) return DELAYS_MS[retry++];
        // A late, real STATE_ON can still arm the cycle. Do not poll indefinitely.
        armed = false;
        return -1;
    }
}
