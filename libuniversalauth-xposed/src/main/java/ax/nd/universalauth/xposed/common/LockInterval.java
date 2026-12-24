package ax.nd.universalauth.xposed.common;

/**
 * One continuous lock, in elapsedRealtime milliseconds (including deep sleep).
 * A display turning off is only a candidate. Android may delay the actual lock.
 * Keep the original interval across screen toggles, failures and service restarts.
 */
public final class LockInterval {
    public static final long NONE = -1L;
    private long lockedAt = NONE;
    private long offAt = NONE;

    public long lockedAt() { return lockedAt; }
    public long offAt() { return offAt; }

    public void restore(int boot, int savedBoot, long start, long pending, long now) {
        lockedAt = offAt = NONE;
        if (boot < 0 || boot != savedBoot) return;
        // A bad clock must not create a fresh window.
        if (start > now || pending > now || start < NONE || pending < NONE) {
            lockedAt = Long.MAX_VALUE;
            return;
        }
        lockedAt = start;
        if (start == NONE) offAt = pending;
    }

    public void screenOff(long now, boolean locked) {
        if (locked) foundLocked(now);
        else if (lockedAt == NONE && offAt == NONE) offAt = now;
    }

    /** Covers screen wakes that did not require authentication and sent no USER_PRESENT. */
    public void cancelPendingSleep() { offAt = NONE; }

    /** A real lock transition observed by the OS, including a delayed lock. */
    public void observedLocked(long at) {
        if (lockedAt == NONE && at >= 0) lockedAt = at;
        offAt = NONE;
    }

    /** If asleep through the transition use the first screen-off, never the wake time. */
    public void foundLocked(long now) {
        observedLocked(offAt == NONE ? now : offAt);
    }

    public boolean expired(long now) {
        return lockedAt != NONE && (now < lockedAt || now - lockedAt >= UnlockPolicy.MAX_IDLE_MS);
    }

    /** Caller must have checked that the OS really unlocked this user's device. */
    public boolean unlocked(long now, long credentialTime, boolean requireCredentialProof) {
        if (expired(now) && requireCredentialProof &&
                (credentialTime < 0 || credentialTime > now ||
                        (lockedAt <= now && (credentialTime < lockedAt ||
                                credentialTime - lockedAt < UnlockPolicy.MAX_IDLE_MS)))) return false;
        lockedAt = offAt = NONE;
        return true;
    }
}
