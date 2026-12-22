package ax.nd.universalauth.xposed.common;

/** Times are elapsed-realtime milliseconds. Wall-clock changes cannot extend a grant. */
public final class UnlockPolicy {
    public static final long MAX_IDLE_MS = 45 * 60_000L;
    public static final long SWIPE_MS = 5000L;
    private static final long IPC_MS = 1500L;

    private UnlockPolicy() {}

    public static boolean canScan(boolean secure, boolean unlockedSinceBoot, int boot, int savedBoot,
                                  long lastPresent, long now) {
        return canScan(secure, unlockedSinceBoot, boot, savedBoot, lastPresent, now, true);
    }

    public static boolean canScan(boolean secure, boolean unlockedSinceBoot, int boot, int savedBoot,
                                  long lastPresent, long now, boolean requireObservedUnlock) {
        if (!secure || !unlockedSinceBoot || boot < 0 || now < 0) return false;
        // When Android has unlocked this user but the service missed USER_PRESENT,
        // even the opt-out may only use time since boot, never a previous boot's clock.
        if (boot != savedBoot) return !requireObservedUnlock && now < MAX_IDLE_MS;
        return lastPresent > 0 && lastPresent <= now && now - lastPresent < MAX_IDLE_MS;
    }

    public static boolean fresh(long verified, long issued, long now, long lastIssued, boolean swipe) {
        return verified > 0 && verified > lastIssued && verified <= issued && issued <= now
                && now - issued <= IPC_MS && now - verified < (swipe ? SWIPE_MS : IPC_MS);
    }

    public static long remainingSwipeMs(long verifiedAt, long now) {
        if (verifiedAt <= 0 || now < verifiedAt) return 0;
        return Math.max(0L, SWIPE_MS - (now - verifiedAt));
    }

    public static boolean upwardSwipe(float riseDp, float driftDp, long durationMs) {
        return durationMs >= 40 && durationMs <= 1800 && riseDp >= 40 && riseDp > Math.abs(driftDp) * 1.25f;
    }
}
