package ax.nd.faceunlock.overlay;

import org.junit.Test;
import static org.junit.Assert.*;

public class UnlockMotionTest {
    @Test public void classicMatches114ForDifferentReplyDelays() {
        for (int fps : new int[]{60, 90, 120}) for(int frames : new int[]{0, 2, 10, 35}) {
            UnlockMotion motion = new UnlockMotion();
            motion.prepare();
            for (int n=0;n<frames;n++) motion.step(1f/fps);
            assertEquals(0,motion.turn.get(),0);
            assertEquals(0,motion.lift.get(),0);
            float lead=Math.max(0,(1-motion.morph.get())*.10f);
            motion.start(1,false);
            int returns=0;
            for (int i=1;i<=fps;i++) {
                float time=(float)i/fps-lead;
                if (motion.step(1f/fps)) {
                    assertTrue(time >= .459f && time <= .461f+1f/fps);
                    returns++;
                }
                if (time<-.001f) assertEquals(0,motion.lift.get(),0);
                if (time>.002f && time<.259f) assertEquals(.41f,motion.lift.target(),0);
                if (time<.074f) assertEquals(0,motion.turn.get(),0);
                if (time>.076f) assertTrue(motion.turn.get()>0);
                if (time>.261f) assertEquals(.26f,motion.lift.target(),0);
                if (time>.44f) assertEquals(1,motion.turn.get(),.04f);
            }
            assertEquals(1,returns);
        }
    }

    @Test public void pulseRestores115WithoutPrematureUnlockFeedback() {
        UnlockMotion motion=new UnlockMotion(UnlockMotion.PULSE);
        motion.prepare();
        for(int i=0;i<120;i++) assertFalse(motion.step(1f/120));
        assertEquals(0,motion.lift.get(),0);
        assertEquals(0,motion.turn.get(),0);
        motion.start(1,false);
        for(int i=1;i<=50;i++) {
            assertEquals(i==39,motion.step(1f/120));
            assertTrue(motion.turn.get()>0);
            assertEquals(i<20?.41f:.26f,motion.lift.target(),0);
        }
    }

    @Test public void noRestartWhenAlreadyOpenAndWaitingForNativeKeyguard() {
        for(int style:new int[]{14,15}) {
            UnlockMotion m = new UnlockMotion(style);
            m.prepare();
            for(int i=0;i<60;i++) m.step(1f/60);
            m.start(1,true);
            m.start(1,false);
            for(int i=0;i<300;i++) assertFalse(m.step(1f/60));
            assertEquals(1,m.turn.get(),.001);
        }
    }

    @Test public void fastMatchWaitsForInitialBezelAndUnconfirmedMatchNeverOpens() {
        UnlockMotion m = new UnlockMotion();
        m.start(.05f,false);
        for(int i=0;i<8;i++) m.step(1f/60);
        assertTrue(m.morph.get()>.4f);
        assertEquals(0,m.lift.get(),0);
        m.step(.017f);
        assertTrue(m.lift.get()>0);
        UnlockMotion waiting = new UnlockMotion();
        waiting.prepare();
        for(int i=0;i<300;i++) assertFalse(waiting.step(1f/60));
        assertEquals(0,waiting.turn.get(),0);
    }
}
