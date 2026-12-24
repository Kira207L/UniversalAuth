package ax.nd.faceunlock.service;

/** One short-lived, one-shot confirmation per request. No lock-screen privileges. */
public final class Dismissal {
    public enum Outcome { WAIT, CONFIRMED, EXPIRED, TERMINAL }
    private final long issued;
    private boolean acknowledged;
    private boolean finished;

    public Dismissal(long issued) { this.issued = issued; }

    /** Start the visual transition once on a positive SystemUI reply.
     * Feedback and the idle clock still require CONFIRMED from check(). */
    public boolean beginTransition(long now, boolean interactive) {
        if (finished || acknowledged || !interactive || now < issued || now - issued >= 2000) return false;
        acknowledged = true;
        return true;
    }
    public void cancel() { finished = true; }

    public Outcome check(long now, boolean interactive, boolean deviceLocked) {
        if (finished) return Outcome.TERMINAL;
        if (!interactive || now < issued || now - issued >= 2000) {
            finished = true;
            return Outcome.EXPIRED;
        }
        // Android may continue showing Keyguard long after it removes the
        // credential requirement. Its visibility is not the lock state.
        if (!acknowledged || deviceLocked) return Outcome.WAIT;
        finished = true;
        return Outcome.CONFIRMED;
    }
}
