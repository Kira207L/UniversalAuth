package ax.nd.universalauth.xposed;

import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.os.SystemClock;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import ax.nd.universalauth.xposed.common.SwipeWindow;
import ax.nd.universalauth.xposed.common.XposedConstants;
import de.robv.android.xposed.XposedHelpers;

/**
 * Read-only SystemUI animation observer. Uses the controller's existing callback
 * contract when available. Never observes input events or credential UI, modifies
 * lock state, changes callback results or sends a dismissal request.
 */
final class KeyguardSwipeObserver {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable expiry = this::clear;
    private SwipeWindow window;
    private long observedAt = -1;
    private Runnable detach;

    void clear() {
        main.removeCallbacks(expiry);
        if (window != null) window.cancel();
        window = null;
        observedAt = -1;
        removeListener();
    }

    private void removeListener() {
        Runnable remove = detach;
        detach = null;
        if (remove != null) main.post(remove);
    }

    boolean consume(long verified, long issued, long now, int user) {
        // The app cannot confirm on its own. We must also have seen the
        // current gesture on the visible system keyguard in this same window.
        boolean result = observedAt >= 0 && issued >= observedAt && window != null
                && window.consume(verified, issued, now, user);
        clear();
        return result;
    }

    private static Object field(Object host, String name) {
        if (host == null) return null;
        try { return XposedHelpers.getObjectField(host, name); }
        catch (Throwable unavailable) { return null; }
    }

    private static Method callbackMethod(Class<?> type, String name, Class<?> callback) throws NoSuchMethodException {
        for (Method m : type.getMethods()) {
            if (m.getName().equals(name) && m.getParameterTypes().length == 1
                    && m.getParameterTypes()[0].isAssignableFrom(callback)) return m;
        }
        throw new NoSuchMethodException(name);
    }

    void watch(Object statusBar, SwipeWindow request, ResultReceiver result) {
        clear();
        window = request;
        main.postDelayed(expiry, SwipeWindow.remaining(request.verifiedAt, SystemClock.elapsedRealtime()));
        try {
            Object controller = field(statusBar, "mKeyguardStateController");
            if (controller == null) {
                controller = field(field(statusBar, "mBiometricUnlockController"), "mKeyguardStateController");
            }
            subscribe(controller, request, result);
            if (detach != null) result.send(XposedConstants.SWIPE_LISTENING, null);
        } catch (Throwable unsupported) {
            // Incompatible ROM. No input interception or alternative trust path.
            clear();
            result.send(XposedConstants.SWIPE_UNAVAILABLE, null);
        }
    }

    private void subscribe(Object controller, SwipeWindow request, ResultReceiver result) throws Exception {
        if (controller == null) throw new NoSuchMethodException();
        ClassLoader loader = controller.getClass().getClassLoader();
        Class<?> type = loader.loadClass("com.android.systemui.statusbar.policy.KeyguardStateController");
        Class<?> callback = loader.loadClass(type.getName() + "$Callback");
        callback.getMethod("onKeyguardDismissAmountChanged");
        Method add = callbackMethod(type, "addCallback", callback);
        Method remove = callbackMethod(type, "removeCallback", callback);
        Method amount = type.getMethod("getDismissAmount");
        Method gesture = type.getMethod("isDismissingFromSwipe");
        Method showing = type.getMethod("isShowing");
        Method occluded = type.getMethod("isOccluded");
        SwipeProgress progress = new SwipeProgress();
        Runnable sample = () -> {
            if (window != request || detach == null) return;
            try {
                long now = SystemClock.elapsedRealtime();
                if (SwipeWindow.remaining(request.verifiedAt, now) == 0) { clear(); return; }
                boolean visible = Boolean.TRUE.equals(showing.invoke(controller))
                        && Boolean.FALSE.equals(occluded.invoke(controller));
                if (progress.update(visible, Boolean.TRUE.equals(gesture.invoke(controller)),
                        ((Number) amount.invoke(controller)).floatValue())) {
                    observedAt = now;
                    removeListener();
                    result.send(XposedConstants.SWIPE_OBSERVED, null);
                }
            } catch (Throwable unavailable) {
                clear();
                result.send(XposedConstants.SWIPE_UNAVAILABLE, null);
            }
        };
        Object listener = Proxy.newProxyInstance(loader, new Class<?>[]{callback}, (proxy, m, args) -> {
            switch (m.getName()) {
                case "hashCode": return System.identityHashCode(proxy);
                case "equals": return args != null && args.length == 1 && args[0] == proxy;
                case "toString": return "AstraSwipeObserver";
                case "onKeyguardDismissAmountChanged":
                    if (Looper.myLooper() == main.getLooper()) sample.run();
                    else main.post(sample);
                    break;
            }
            return null;
        });
        detach = () -> {
            try { remove.invoke(controller, listener); } catch (Throwable ignored) {}
        };
        add.invoke(controller, listener);
        sample.run();
    }
}
