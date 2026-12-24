package ax.nd.universalauth.xposed.common;

/** Wall-clock changes cannot extend a device lock interval or an IPC request. */
public final class UnlockPolicy {
    public static final long MAX_IDLE_MS = 45 * 60_000L;
    private static final long IPC_MS = 1500L;

    private UnlockPolicy() {}

    public static boolean canScan(boolean secure, boolean unlockedSinceBoot, int boot, int presentBoot,
                                  LockInterval interval, long now, boolean requireObservedUnlock) {
        return secure && unlockedSinceBoot && boot >= 0 && now >= 0
                && (boot == presentBoot || !requireObservedUnlock)
                && interval.lockedAt() != LockInterval.NONE && !interval.expired(now);
    }

    public static boolean fresh(long verified, long issued, long now, long lastIssued) {
        return verified > 0 && verified > lastIssued && verified <= issued && issued <= now
                && now - verified < IPC_MS;
    }
}
