package ax.nd.faceunlock.service;

import static ax.nd.faceunlock.service.SwipeSession.State.*;
import static org.junit.Assert.*;
import org.junit.Test;

public class SwipeSessionTest {
    private static SwipeSession session() { return new SwipeSession(1000, 1020, 7); }
    private static SwipeSession.State tick(SwipeSession s,long now) {
        return s.update(now,7,true,true,true,true);
    }
    private static void event(SwipeSession s,int code) {
        if (code==0) s.approve();
        if (code==1) s.listening();
        if (code==2) s.observed();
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
            s.approve();s.listening();s.observed();
            assertEquals(END,tick(s,1150));
        }
    }

    @Test public void unsupportedOrRejectedSessionCanNeverSubmit() {
        SwipeSession s=session();
        s.unavailable();
        s.approve();s.listening();s.observed();
        for(long t=1020;t<6000;t++) assertEquals(UNAVAILABLE,tick(s,t));
        assertEquals(END,tick(s,6000));
    }

    @Test public void losingTheOnlyRouteClosesEvenAnApprovedSession() {
        SwipeSession s=session();
        s.listening();s.approve();
        assertEquals(READY,tick(s,1100));
        s.unavailable();
        assertEquals(UNAVAILABLE,tick(s,1101));
        s.observed();s.listening();s.approve();
        assertEquals(UNAVAILABLE,tick(s,1200));
        s.cancel();
        assertEquals(END,tick(s,1201));
    }

    @Test public void missingReplyCannotGrantAnything() {
        SwipeSession s=session();
        s.observed();s.listening();
        assertEquals(CONNECTING,tick(s,2499));
        assertEquals(UNAVAILABLE,tick(s,2500));
        s.approve();
        assertEquals(UNAVAILABLE,tick(s,5999));
        assertEquals(END,tick(s,6000));
    }

    @Test public void lateApprovalAfterMainThreadStallCannotReviveHandshake() {
        SwipeSession s=session();
        s.listening();s.observed();s.approve();
        assertEquals(UNAVAILABLE,tick(s,2500));
        assertEquals(END,tick(s,6000));
    }

    @Test public void acceptedWaitingDoesNotRenewMatchDeadline() {
        for (long time : new long[]{5999,6000,6001}) {
            SwipeSession s=session();
            s.listening();s.approve();
            assertEquals(READY,tick(s,1070));
            s.observed();
            assertEquals(time < 6000 ? SUBMIT : END,tick(s,time));
        }
    }

    @Test public void nativeUnlockWhileKeyguardShowingRemainsVisualOnly() {
        for (int end=0;end<3;end++) {
            SwipeSession s=session();
            s.approve();s.listening();
            assertEquals(READY,tick(s,1110));
            assertEquals(SYSTEM_OPEN,s.update(1120,7,true,true,false,true));
            s.observed();s.approve();
            assertEquals(SYSTEM_OPEN,s.update(5999,7,true,true,false,true));
            assertEquals(END,s.update(end==0?6000:5999,7,true,end!=1,end==2,true));
            assertEquals(END,tick(s,5999));
        }
    }

    @Test public void cancelOffSwitchUserHideOrPolicyChangeInvalidatesForever() {
        for(int i=0;i<5;i++) {
            SwipeSession s=session();
            s.approve();s.listening();
            assertEquals(READY,tick(s,1100));
            s.observed();
            if(i==0)s.cancel();
            assertEquals(END,s.update(1150,i==1?8:7,i!=2,i!=3,true,i!=4));
            assertEquals(END,tick(s,1190));
        }
    }
}
