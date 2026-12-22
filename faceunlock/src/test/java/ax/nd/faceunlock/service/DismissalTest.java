package ax.nd.faceunlock.service;

import org.junit.Test;
import static org.junit.Assert.*;
import static ax.nd.faceunlock.service.Dismissal.Outcome.*;

public class DismissalTest {
    @Test public void orderedReplyAloneNeverMeansSuccess() {
        Dismissal d = new Dismissal(100);
        d.acknowledge();
        assertEquals(WAIT, d.check(120, true, true));
        assertEquals(WAIT, d.check(2099, true, true));
        assertEquals(EXPIRED, d.check(2100, true, false));
        assertEquals(TERMINAL, d.check(2110, true, false));
    }

    @Test public void actualUnlockMayPrecedeTheReply() {
        Dismissal d = new Dismissal(100);
        assertEquals(WAIT, d.check(101, true, false));
        d.acknowledge();
        assertEquals(CONFIRMED, d.check(110, true, false));
        assertEquals(TERMINAL, d.check(111, true, false));
    }

    @Test public void confirmAtFirstUnlockedSampleEvenDuringKeyguardFade() {
        Dismissal d = new Dismissal(100);
        d.acknowledge();
        assertEquals(WAIT, d.check(105, true, true));
        assertEquals(CONFIRMED, d.check(121, true, false));
    }

    @Test public void cancelOrSleepInvalidatesLateCallbacks() {
        Dismissal old = new Dismissal(100);
        old.cancel();
        old.acknowledge();
        assertEquals(TERMINAL, old.check(101, true, false));
        Dismissal next = new Dismissal(105);
        next.acknowledge();
        assertEquals(EXPIRED, next.check(110, false, false));
        assertEquals(TERMINAL, next.check(120, true, false));
    }
}
