package ax.nd.universalauth.xposed.common;

/**
 * One user, one verified exposure sequence, one wake. A swipe can only
 * consume an already accepted, signed request. It can never start a scan
 * or create a matching result. All times are elapsedRealtime milliseconds.
 */
public final class SwipeWindow {
    public static final long DURATION_MS = 5000L;
    public final long verifiedAt;
    private final long startedAt;
    private final int user;
    private boolean finished;

    public SwipeWindow(long verifiedAt, long startedAt, int user) {
        this.verifiedAt = verifiedAt;
        this.startedAt = startedAt;
        this.user = user;
        finished = user < 0 || !UnlockPolicy.fresh(verifiedAt, startedAt, startedAt, 0);
    }

    public static long remaining(long verifiedAt, long now) {
        if (verifiedAt <= 0 || now < verifiedAt) return 0;
        return Math.max(0L, DURATION_MS - (now - verifiedAt));
    }

    public boolean active(long now, int currentUser) {
        if (now < startedAt || user != currentUser || remaining(verifiedAt, now) == 0)
            finished = true;
        return !finished;
    }

    public void cancel() { finished = true; }

    public boolean consume(long verified, long issued, long now, int currentUser) {
        boolean ok = active(now, currentUser) && verifiedAt == verified && issued >= startedAt
                && issued <= now && now - issued < 1500L;
        finished = true;
        return ok;
    }
}
