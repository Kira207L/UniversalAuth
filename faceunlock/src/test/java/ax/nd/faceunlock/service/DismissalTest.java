package ax.nd.faceunlock.service;

import org.junit.Test;
import static org.junit.Assert.*;
import static ax.nd.faceunlock.service.Dismissal.Outcome.*;

public class DismissalTest {
    @Test public void openingTracksAcceptanceEvenWhenConfirmationTakes540ms() {
        Dismissal d = new Dismissal(100);
        assertTrue(d.beginTransition(117, true));
        assertFalse(d.beginTransition(132, true));
        assertEquals(WAIT, d.check(600, true, true));
        assertEquals(CONFIRMED, d.check(640, true, false));
        assertEquals(TERMINAL, d.check(650, true, false));
    }

    @Test public void expiredOrDarkRequestsCannotAnimate() {
        Dismissal d = new Dismissal(100);
        assertFalse(d.beginTransition(99, true));
        assertFalse(d.beginTransition(120, false));
        assertFalse(d.beginTransition(2100, true));
    }

    @Test public void orderedReplyAloneNeverMeansSuccess() {
        Dismissal d = new Dismissal(100);
        d.beginTransition(110, true);
        assertEquals(WAIT, d.check(120, true, true));
        assertEquals(WAIT, d.check(2099, true, true));
        assertEquals(EXPIRED, d.check(2100, true, false));
        assertEquals(TERMINAL, d.check(2110, true, false));
    }

    @Test public void actualUnlockMayPrecedeTheReply() {
        Dismissal d = new Dismissal(100);
        assertEquals(WAIT, d.check(101, true, false));
        d.beginTransition(110, true);
        assertEquals(CONFIRMED, d.check(110, true, false));
        assertEquals(TERMINAL, d.check(111, true, false));
    }

    @Test public void confirmAtFirstUnlockedSampleEvenDuringKeyguardFade() {
        Dismissal d = new Dismissal(100);
        d.beginTransition(110, true);
        assertEquals(WAIT, d.check(115, true, true));
        assertEquals(CONFIRMED, d.check(121, true, false));
    }

    @Test public void cancelOrSleepInvalidatesLateCallbacks() {
        Dismissal old = new Dismissal(100);
        old.cancel();
        assertFalse(old.beginTransition(110, true));
        assertEquals(TERMINAL, old.check(101, true, false));
        Dismissal next = new Dismissal(105);
        next.beginTransition(110, true);
        assertEquals(EXPIRED, next.check(110, false, false));
        assertEquals(TERMINAL, next.check(120, true, false));
    }
}
