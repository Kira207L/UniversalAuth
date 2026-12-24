package ax.nd.faceunlock.overlay;

import org.junit.Test;
import static org.junit.Assert.*;

public class UnlockMotionTest {
    @Test public void openingIsVisibleAtConfirmationWithoutAnExtraFrame() {
        for (int wait : new int[]{0, 16, 65, 130, 300, 1500}) {
            Spring morph = new Spring(.22f,.83f,0);
            Spring swing = new Spring(.22f,.78f,0);
            Spring lift = new Spring(.20f,.72f,0);
            morph.setTarget(.78f);
            for (int i=0; i<10; i++) morph.step(1f/60);
            assertEquals(0f,swing.get(),0);
            assertEquals(0f,lift.get(),0);
            float progress = UnlockMotion.confirm(morph,lift,swing,wait);
            assertTrue(morph.get()>.80f);
            assertTrue(swing.get()>.4f && swing.get()<1.1f);
            assertTrue(lift.get()>.15f && lift.get()<.5f);
            assertTrue(progress>=.048f && progress<=.108f);
        }
    }
}
