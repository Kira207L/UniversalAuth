package ax.nd.universalauth.xposed;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Read-only adapters for Java and Kotlin variants of the existing Keyguard controller.
 * No user input, biometric state or trust flags are read or written here. */
final class SwipeControllerAccess {
    private SwipeControllerAccess() {}

    static Field findFieldInHierarchy(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> at = type; at != null; at = at.getSuperclass()) {
            try {
                Field field = at.getDeclaredField(name);
                if (Modifier.isStatic(field.getModifiers())) break;
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException missing) {
                // Try the base class.
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object controller(Object host, String name) {
        if (host == null) return null;
        String lower = Character.toLowerCase(name.charAt(0)) + name.substring(1);
        for (String key : new String[]{"m" + name, lower}) {
            try {
                Object value = findFieldInHierarchy(host.getClass(), key).get(host);
                if (value != null) return value;
            } catch (ReflectiveOperationException | RuntimeException ignored) {}
        }
        try {
            return getter(host.getClass(), "get" + name).invoke(host);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    static Object find(Object host) {
        Object value = controller(host, "KeyguardStateController");
        if (value != null) return value;
        for (String owner : new String[]{"BiometricUnlockController", "KeyguardUpdateMonitor"}) {
            value = controller(controller(host, owner), "KeyguardStateController");
            if (value != null) return value;
        }
        return null;
    }

    static Method getter(Class<?> type, String... names) throws NoSuchMethodException {
        for (String name : names) {
            try {
                Method method = type.getMethod(name);
                if (Modifier.isStatic(method.getModifiers())) continue;
                if (!Modifier.isPublic(method.getDeclaringClass().getModifiers())) method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException missing) {
                // A Kotlin property may have a getX rather than isX accessor.
            }
        }
        throw new NoSuchMethodException(names[0]);
    }
}
