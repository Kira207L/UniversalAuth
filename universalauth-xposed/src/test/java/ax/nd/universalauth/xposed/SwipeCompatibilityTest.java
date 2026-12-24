package ax.nd.universalauth.xposed;

import org.junit.Test;
import static org.junit.Assert.*;

public class SwipeCompatibilityTest {
    private static final int UID = 10072;

    @Test public void platformIdentityWorksEvenWithFilteredPackageVisibility() {
        assertEquals(UID, SwipeSender.resolve(UID, UID, SwipeSender.PACKAGE, -1));
        assertEquals(UID, SwipeSender.resolve(UID, UID, SwipeSender.PACKAGE, UID));
    }

    @Test public void olderSystemUsesKnownPackageAndNeverTrustsAnExtraAlone() {
        assertEquals(UID, SwipeSender.resolve(UID, -1, null, UID));
        assertEquals(SwipeSender.UNKNOWN, SwipeSender.resolve(UID, -1, null, -1));
        assertEquals(SwipeSender.UNKNOWN, SwipeSender.resolve(UID, UID, null, -1));
        assertEquals(SwipeSender.UNKNOWN, SwipeSender.resolve(UID, -1, SwipeSender.PACKAGE, -1));
    }

    @Test public void conflictingIdentityIsRejectedEvenWithAnotherValidSource() {
        assertEquals(SwipeSender.CONFLICT, SwipeSender.resolve(-1, UID, SwipeSender.PACKAGE, UID));
        assertEquals(SwipeSender.CONFLICT, SwipeSender.resolve(UID, UID+1, SwipeSender.PACKAGE, UID));
        assertEquals(SwipeSender.CONFLICT, SwipeSender.resolve(UID, UID, "com.example.other", UID));
        assertEquals(SwipeSender.CONFLICT, SwipeSender.resolve(UID, UID, SwipeSender.PACKAGE, UID+1));
    }

    private static class Controller {
        public float getDismissAmount() { return .42f; }
        public boolean getDismissingFromSwipe() { return true; }
        public boolean getShowing() { return true; }
        public boolean getOccluded() { return false; }
    }
    private static class Base { private final Controller keyguardStateController = new Controller(); }
    private static final class Sub extends Base {}
    private static final class Surface { private final Sub mBiometricUnlockController = new Sub(); }
    private static final class Accessor {
        public Controller getKeyguardStateController() { return new Controller(); }
    }

    @Test public void findsInheritedFieldsAndKotlinAccessors() throws Exception {
        for (Object root : new Object[]{new Sub(), new Surface(), new Accessor()}) {
            Object c = SwipeControllerAccess.find(root);
            assertTrue(c instanceof Controller);
            assertEquals(.42f, SwipeControllerAccess.getter(c.getClass(), "getDismissAmount").invoke(c));
            assertEquals(true, SwipeControllerAccess.getter(c.getClass(),
                    "isDismissingFromSwipe", "getDismissingFromSwipe").invoke(c));
        }
    }

    @Test public void absentControllerIsNotAValidSwipe() {
        assertNull(SwipeControllerAccess.find(new Object()));
        assertNull(SwipeControllerAccess.find(null));
        assertThrows(NoSuchMethodException.class, () ->
                SwipeControllerAccess.getter(Object.class, "isDismissingFromSwipe"));
    }
}
