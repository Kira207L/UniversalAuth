package ax.nd.faceunlock.service;

import ax.nd.universalauth.xposed.common.SwipeWindow;
import ax.nd.universalauth.xposed.common.UnlockPolicy;

/**
 * Main-thread lifetime of the ring. Its display can outlive the permission to
 * submit a match. Only a fresh, approved request AND a SystemUI swipe can use it.
 */
public final class SwipeSession {
    public enum State { CONNECTING, READY, UNAVAILABLE, SYSTEM_OPEN, SUBMIT, END }

    public final long verifiedAt;
    private final long startedAt;
    private final int user;
    private final SwipeWindow ticket;
    private boolean approved, listening, gesture;
    private State state = State.CONNECTING;

    public SwipeSession(long verifiedAt, long issued, int user) {
        this.verifiedAt = verifiedAt;
        this.startedAt = issued;
        this.user = user;
        ticket = new SwipeWindow(verifiedAt, issued, user);
        if (!ticket.active(issued, user)) cancel();
    }

    public State state() { return state; }
    public void approve() { approved = true; }
    public void listening() { listening = true; }
    public void observed() { gesture = true; }

    public void unavailable() {
        if (state == State.CONNECTING || state == State.READY) finish(State.UNAVAILABLE);
    }

    private State finish(State next) {
        ticket.cancel();
        return state = next;
    }

    public void cancel() { finish(State.END); }

    public State update(long now, int currentUser, boolean interactive, boolean keyguardShowing,
                        boolean deviceLocked, boolean policyValid) {
        if (state == State.END || state == State.SUBMIT || now < startedAt ||
                user != currentUser || !interactive || !keyguardShowing || !policyValid ||
                SwipeWindow.remaining(verifiedAt, now) == 0) return finish(State.END);
        // System-authenticated, but the OS still wants a swipe. Never reuse
        // our old approval, even if the device re-locks before the deadline.
        if (!deviceLocked) return finish(State.SYSTEM_OPEN);
        if (state == State.SYSTEM_OPEN) return finish(State.END);
        if (state == State.UNAVAILABLE) return state;
        // A late Binder reply cannot arm an expired handshake, even when the
        // UI thread missed its scheduled timeout during an extended stall.
        if (state == State.CONNECTING && !UnlockPolicy.fresh(verifiedAt, startedAt, now, 0))
            return finish(State.UNAVAILABLE);
        if (approved && listening) {
            state = State.READY;
            if (gesture) return finish(ticket.consume(verifiedAt, now, now, user)
                    ? State.SUBMIT : State.END);
        }
        return state;
    }
}
