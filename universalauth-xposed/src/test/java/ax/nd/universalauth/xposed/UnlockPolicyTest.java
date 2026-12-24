package ax.nd.universalauth.xposed;

import ax.nd.universalauth.xposed.common.LockInterval;
import ax.nd.universalauth.xposed.common.UnlockPolicy;
import org.junit.Test;
import static org.junit.Assert.*;

public class UnlockPolicyTest {
    private static final long LIMIT = UnlockPolicy.MAX_IDLE_MS;
    private final LockInterval clock = new LockInterval();

    private boolean allowed(long now) {
        return UnlockPolicy.canScan(true, true, 7, 7, clock, now, true);
    }

    @Test public void longUnlockedUseNeverConsumesTheNextWindow() {
        clock.unlocked(100, -1, true);
        long day = 86_400_000L;
        assertFalse(clock.expired(day));
        clock.screenOff(day, true);
        assertTrue(allowed(day + LIMIT - 1));
        assertFalse(allowed(day + LIMIT));
    }

    @Test public void everyActualUnlockRestartsTheNextInterval() {
        for (int i = 1; i <= 1000; i++) {
            long start = i * LIMIT;
            clock.screenOff(start, true);
            assertTrue(allowed(start + LIMIT - 1));
            assertTrue(clock.unlocked(start + LIMIT - 1, -1, true));
        }
    }

    @Test public void togglingDisplayAndServiceRestartsCannotRenewLockedTime() {
        clock.screenOff(500, true);
        for (long now=501; now<500+LIMIT; now+=10000) {
            clock.foundLocked(now);
            clock.screenOff(now, false);
            clock.screenOff(now, true);
            clock.restore(7,7,clock.lockedAt(),clock.offAt(),now);
            assertEquals(500,clock.lockedAt());
        }
        assertFalse(allowed(500+LIMIT));
    }

    @Test public void delayedLockStartsAtRealTransition() {
        clock.screenOff(100, false);
        assertFalse(clock.expired(100+LIMIT));
        clock.observedLocked(10000);
        assertTrue(allowed(100+LIMIT));
        assertFalse(allowed(10000+LIMIT));
    }

    @Test public void noCallbackDuringDeepSleepDoesNotStartClockAtWake() {
        clock.screenOff(1000, false);
        clock.screenOff(1800, false);
        clock.restore(7,7,clock.lockedAt(),clock.offAt(),LIMIT+1000);
        clock.foundLocked(LIMIT+1000);
        assertFalse(allowed(LIMIT+1000));
    }

    @Test public void briefSleepWithoutLockCanBeCancelled() {
        clock.screenOff(100, false);
        clock.unlocked(120,-1,true);
        clock.foundLocked(LIMIT+500);
        assertTrue(allowed(LIMIT+501));
    }

    @Test public void afterExpiryOnlyFreshDeviceCredentialResumesScanning() {
        clock.observedLocked(1000);
        long now=LIMIT+1000;
        assertFalse(clock.unlocked(now, -1, true));
        assertFalse(clock.unlocked(now, 999, true));
        assertFalse(clock.unlocked(now, now-1, true));
        assertFalse(clock.unlocked(now, now+1, true));
        clock.foundLocked(now+10);
        assertFalse(allowed(now+11));
        assertTrue(clock.unlocked(now+100, now+90, true));
        clock.foundLocked(now+200);
        assertTrue(allowed(now+201));
    }

    @Test public void rebootDoesNotCarryAnyOldStateOrAuthorizeAFirstUnlock() {
        clock.restore(8,7,10000,-1,100);
        assertEquals(-1,clock.lockedAt());
        clock.foundLocked(100);
        assertFalse(UnlockPolicy.canScan(true, false, 8, 7, clock, 101, false));
        assertFalse(UnlockPolicy.canScan(true, true, 8, 7, clock, 101, true));
        assertTrue(UnlockPolicy.canScan(true, true, 8, 7, clock, 101, false));
        assertFalse(UnlockPolicy.canScan(false, true, 8, 8, clock, 101, false));
        assertFalse(UnlockPolicy.canScan(true, true, -1, -1, clock, 101, false));
    }

    @Test public void duplicateDisplayOffWithALateLockDoesNotRenewTimeout() {
        clock.screenOff(100, false);
        clock.screenOff(100 + LIMIT, true);
        clock.cancelPendingSleep();
        assertFalse(allowed(100 + LIMIT));
    }

    @Test public void unlockedWakeWithoutPresentDoesNotLeaveAStaleStart() {
        clock.screenOff(100, false);
        clock.cancelPendingSleep();
        clock.screenOff(100 + LIMIT, false);
        clock.foundLocked(110 + LIMIT);
        assertTrue(allowed(111 + LIMIT));
    }

    @Test public void missingOrInvalidTimesFailClosed() {
        assertFalse(allowed(123));
        clock.restore(7,7,200,-1,100);
        assertFalse(allowed(123));
        assertFalse(allowed(400));
    }

    @Test public void immediateRequestsCannotBeReplayedOrUseOldSwipeWindow() {
        assertTrue(UnlockPolicy.fresh(100,100,101,0));
        assertFalse(UnlockPolicy.fresh(100,100,1600,0));
        assertFalse(UnlockPolicy.fresh(100,4000,4010,0));
        assertFalse(UnlockPolicy.fresh(100,100,100,100));
        assertFalse(UnlockPolicy.fresh(100,200,110,0));
    }
}
