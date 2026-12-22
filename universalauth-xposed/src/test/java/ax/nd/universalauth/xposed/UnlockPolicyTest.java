package ax.nd.universalauth.xposed;

import ax.nd.universalauth.xposed.common.UnlockPolicy;
import org.junit.Test;
import static org.junit.Assert.*;

public class UnlockPolicyTest {
    @Test public void rebootOrMissingSecureLockAlwaysRequiresSystem() {
        assertFalse(UnlockPolicy.canScan(true, false, 1, 1, 10, 100));
        assertFalse(UnlockPolicy.canScan(true, true, 2, 1, 10, 100));
        assertFalse(UnlockPolicy.canScan(false, true, 1, 1, 10, 100));
        assertFalse(UnlockPolicy.canScan(true, true, -1, -1, 10, 100));
        assertFalse(UnlockPolicy.canScan(true, true, 1, 1, 500, 100));
    }

    @Test public void optOutNeverOverridesAndroidOrReusesAnotherBootClock() {
        assertFalse(UnlockPolicy.canScan(true, false, 2, 1, 1000, 2000, false));
        assertFalse(UnlockPolicy.canScan(false, true, 2, 1, 1000, 2000, false));
        assertFalse(UnlockPolicy.canScan(true, true, 2, 1, 1000, 2000, true));
        assertTrue(UnlockPolicy.canScan(true, true, 2, 1, 1000, 2000, false));
        assertFalse(UnlockPolicy.canScan(true, true, 2, 1, 2999999, 3000000, false));
        assertFalse(UnlockPolicy.canScan(true, true, 2, 2, 1, 2700001, false));
    }

    @Test public void fortyFiveMinuteBoundarySurvivesServiceRestart() {
        assertTrue(UnlockPolicy.canScan(true, true, 12, 12, 5, 2700004));
        assertFalse(UnlockPolicy.canScan(true, true, 12, 12, 5, 2700005));
    }

    @Test public void countdownAndAuthorizationExpireAtExactlyFiveSeconds() {
        assertEquals(5000, UnlockPolicy.remainingSwipeMs(500,500));
        assertEquals(1, UnlockPolicy.remainingSwipeMs(500,5499));
        assertEquals(0, UnlockPolicy.remainingSwipeMs(500,5500));
        assertEquals(0, UnlockPolicy.remainingSwipeMs(500,450));
        assertEquals(0, UnlockPolicy.remainingSwipeMs(0,450));
        for (long now = 500; now <= 5600; now++) {
            assertEquals(UnlockPolicy.remainingSwipeMs(500, now) > 0,
                    UnlockPolicy.fresh(500, now, now, 0, true));
        }
    }

    @Test public void swipeGrantExpiresAndCannotBeReissued() {
        assertTrue(UnlockPolicy.fresh(100, 4300, 4400, 90, true));
        assertFalse(UnlockPolicy.fresh(100, 4300, 5100, 90, true));
        assertFalse(UnlockPolicy.fresh(100, 4300, 4400, 90, false));
        assertFalse(UnlockPolicy.fresh(100, 4300, 4400, 100, true));
        assertFalse(UnlockPolicy.fresh(100, 5000, 4900, 90, true));
        assertFalse(UnlockPolicy.fresh(100, 100, 1601, 90, true));
        assertTrue(UnlockPolicy.fresh(100, 100, 200, 90, false));
    }

    @Test public void tapOrHorizontalDragCannotDismiss() {
        assertFalse(UnlockPolicy.upwardSwipe(5, 4, 160));
        assertFalse(UnlockPolicy.upwardSwipe(-60, 4, 160));
        assertFalse(UnlockPolicy.upwardSwipe(55, 85, 160));
        assertTrue(UnlockPolicy.upwardSwipe(55, 8, 160));
    }
}
