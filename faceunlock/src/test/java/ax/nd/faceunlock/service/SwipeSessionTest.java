package ax.nd.faceunlock.service;

import static ax.nd.faceunlock.service.SwipeSession.State.*;
import static ax.nd.faceunlock.service.SwipeSession.Route.*;
import static org.junit.Assert.*;
import org.junit.Test;

public class SwipeSessionTest {
    private static SwipeSession session() { return new SwipeSession(1000, 1020, 7); }
    private static SwipeSession.State tick(SwipeSession s,long now) {
        return s.update(now,7,true,true,true,true);
    }
    private static void event(SwipeSession s,int code) {
        if (code==0) s.approve();
        if (code==1) s.listening(KEYGUARD);
        if (code==2) s.observed(KEYGUARD);
    }

    @Test public void anyDeliveryOrderNeedsAllThreeEventsAndWorksExactlyOnce() {
        for (int a=0;a<3;a++) for (int b=0;b<3;b++) if (a!=b) {
            SwipeSession s=session();
            event(s,a);
            assertEquals(CONNECTING,tick(s,1100));
            event(s,b);
            assertEquals(a+b==1 ? READY : CONNECTING,tick(s,1120));
            event(s,3-a-b);
            assertEquals(SUBMIT,tick(s,1140));
            s.approve();s.listening(KEYGUARD);s.observed(KEYGUARD);
            assertEquals(END,tick(s,1150));
        }
    }

    @Test public void keyguardStaysVisibleUntilNativeSwipeEvenAfterAnimationEnds() {
        for (long swipeAt : new long[]{1120, 4400, 5999}) {
            SwipeSession s = session();
            s.approve();
            s.listening(KEYGUARD);
            assertEquals(READY, tick(s, 1100));
            assertEquals(KEYGUARD, s.route());
            s.observed(CONTROL);
            assertEquals(READY, tick(s, swipeAt - 1));
            s.observed(KEYGUARD);
            assertEquals(SUBMIT, tick(s, swipeAt));
            assertEquals(END, tick(s, swipeAt));
        }
    }

    @Test public void fallbackRequiresItsOwnSwipeAndKeepsTheOriginalExpiry() {
        for (long swipeAt : new long[]{5999, 6000}) {
            SwipeSession s = session();
            s.listening(KEYGUARD);
            s.approve();
            assertEquals(READY, tick(s, 1100));
            s.listening(CONTROL);
            s.observed(KEYGUARD);
            assertEquals(READY, tick(s, 4500));
            assertEquals(CONTROL, s.route());
            s.observed(CONTROL);
            assertEquals(swipeAt < 6000 ? SUBMIT : END, tick(s, swipeAt));
        }
    }

    @Test public void earlyGestureCannotCarryOverToAnotherRoute() {
        SwipeSession s = session();
        s.listening(KEYGUARD);
        s.observed(KEYGUARD);
        s.listening(CONTROL);
        s.approve();
        assertEquals(READY, tick(s, 1100));
        assertEquals(END, tick(s, 6000));
    }

    @Test public void unsupportedOrRejectedSessionCanNeverSubmit() {
        SwipeSession s=session();
        s.unavailable();
        s.approve();s.listening(KEYGUARD);s.observed(KEYGUARD);
        for(long t=1020;t<6000;t++) assertEquals(UNAVAILABLE,tick(s,t));
        assertEquals(END,tick(s,6000));
    }

    @Test public void losingTheOnlyRouteClosesEvenAnApprovedSession() {
        SwipeSession s=session();
        s.listening(KEYGUARD);s.approve();
        assertEquals(READY,tick(s,1100));
        s.unavailable();
        assertEquals(UNAVAILABLE,tick(s,1101));
        s.observed(KEYGUARD);s.listening(KEYGUARD);s.approve();
        assertEquals(UNAVAILABLE,tick(s,1200));
        s.cancel();
        assertEquals(END,tick(s,1201));
    }

    @Test public void missingReplyCannotGrantAnything() {
        SwipeSession s=session();
        s.observed(KEYGUARD);s.listening(KEYGUARD);
        assertEquals(CONNECTING,tick(s,2499));
        assertEquals(UNAVAILABLE,tick(s,2500));
        s.approve();
        assertEquals(UNAVAILABLE,tick(s,5999));
        assertEquals(END,tick(s,6000));
    }

    @Test public void lateApprovalAfterMainThreadStallCannotReviveHandshake() {
        SwipeSession s=session();
        s.listening(KEYGUARD);s.observed(KEYGUARD);s.approve();
        assertEquals(UNAVAILABLE,tick(s,2500));
        assertEquals(END,tick(s,6000));
    }

    @Test public void acceptedWaitingDoesNotRenewMatchDeadline() {
        for (long time : new long[]{5999,6000,6001}) {
            SwipeSession s=session();
            s.listening(KEYGUARD);s.approve();
            assertEquals(READY,tick(s,1070));
            s.observed(KEYGUARD);
            assertEquals(time < 6000 ? SUBMIT : END,tick(s,time));
        }
    }

    @Test public void nativeUnlockWhileKeyguardShowingRemainsVisualOnly() {
        for (int end=0;end<3;end++) {
            SwipeSession s=session();
            s.approve();s.listening(KEYGUARD);
            assertEquals(READY,tick(s,1110));
            assertEquals(SYSTEM_OPEN,s.update(1120,7,true,true,false,true));
            s.observed(KEYGUARD);s.approve();
            assertEquals(SYSTEM_OPEN,s.update(5999,7,true,true,false,true));
            assertEquals(END,s.update(end==0?6000:5999,7,true,end!=1,end==2,true));
            assertEquals(END,tick(s,5999));
        }
    }

    @Test public void cancelOffSwitchUserHideOrPolicyChangeInvalidatesForever() {
        for(int i=0;i<5;i++) {
            SwipeSession s=session();
            s.approve();s.listening(KEYGUARD);
            assertEquals(READY,tick(s,1100));
            s.observed(KEYGUARD);
            if(i==0)s.cancel();
            assertEquals(END,s.update(1150,i==1?8:7,i!=2,i!=3,true,i!=4));
            assertEquals(END,tick(s,1190));
        }
    }
}
