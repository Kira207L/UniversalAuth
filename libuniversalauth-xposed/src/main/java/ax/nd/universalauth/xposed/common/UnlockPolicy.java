package ax.nd.universalauth.xposed.common;

/** Times are elapsed-realtime milliseconds. Wall-clock changes cannot extend a grant. */
public final class UnlockPolicy {
    public static final long MAX_IDLE_MS = 45 * 60_000L;
    public static final long SWIPE_MS = 5000L;
    private static final long IPC_MS = 1500L;

    private UnlockPolicy() {}

    public static boolean canScan(boolean secure, boolean unlockedSinceBoot, int boot, int savedBoot,
                                  long lastPresent, long now) {
        return secure && unlockedSinceBoot && boot >= 0 && boot == savedBoot
                && lastPresent > 0 && lastPresent <= now && now - lastPresent < MAX_IDLE_MS;
    }

    public static boolean fresh(long verified, long issued, long now, long lastIssued, boolean swipe) {
        return verified > 0 && verified > lastIssued && verified <= issued && issued <= now
                && now - issued <= IPC_MS && now - verified < (swipe ? SWIPE_MS : IPC_MS);
    }

    public static boolean upwardSwipe(float riseDp, float driftDp, long durationMs) {
        return durationMs >= 40 && durationMs <= 1800 && riseDp >= 40 && riseDp > Math.abs(driftDp) * 1.25f;
    }
}
