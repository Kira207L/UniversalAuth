package ax.nd.universalauth.xposed;

import android.os.Bundle;
import android.os.Handler;
import android.os.Messenger;
import android.os.Looper;
import android.os.ResultReceiver;
import android.os.SystemClock;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import ax.nd.universalauth.xposed.common.SwipeWindow;
import ax.nd.universalauth.xposed.common.XposedConstants;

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
    private Runnable poll;
    private Bundle control;

    static Bundle capabilities(int appUid) {
        Bundle info = new Bundle();
        info.putInt(XposedConstants.EXTRA_SWIPE_PROTOCOL, XposedConstants.SWIPE_PROTOCOL);
        int status = appUid >= 0 ? XposedConstants.CONTROL_VERIFIED
                : appUid == SwipeSender.DISABLED ? XposedConstants.CONTROL_OFF
                : appUid == SwipeSender.CONFLICT ? XposedConstants.CONTROL_CONFLICT
                : XposedConstants.CONTROL_UNKNOWN;
        info.putInt(XposedConstants.EXTRA_CONTROL_STATUS, status);
        return info;
    }

    void clear() {
        main.removeCallbacks(expiry);
        if (window != null) window.cancel();
        window = null;
        control = null;
        observedAt = -1;
        removeListener();
    }

    private void removeListener() {
        if (poll != null) main.removeCallbacks(poll);
        poll = null;
        Runnable remove = detach;
        detach = null;
        if (remove != null) main.post(remove);
    }

    boolean consume(long verified, long issued, long now, int user) {
        // A confirmation broadcast alone is never sufficient. The gesture
        // also has to arrive on this particular match's observation channel.
        boolean result = observedAt >= 0 && issued >= observedAt && window != null
                && window.consume(verified, issued, now, user);
        clear();
        return result;
    }

    private static Method callbackMethod(Class<?> type, String name, Class<?> callback) throws NoSuchMethodException {
        for (Method m : type.getMethods()) {
            if (m.getName().equals(name) && m.getParameterTypes().length == 1
                    && m.getParameterTypes()[0].isAssignableFrom(callback)) return m;
        }
        throw new NoSuchMethodException(name);
    }

    private void observed(SwipeWindow request, ResultReceiver result, int kind) {
        if (window != request || observedAt >= 0) return;
        long now = SystemClock.elapsedRealtime();
        if (SwipeWindow.remaining(request.verifiedAt, now) == 0) { clear(); return; }
        observedAt = now;
        control = null;
        removeListener();
        result.send(kind, null);
    }

    private void unsupported(SwipeWindow request, ResultReceiver result) {
        if (window != request || observedAt >= 0) return;
        removeListener();
        Bundle info = control;
        if (info != null && info.containsKey(XposedConstants.EXTRA_SWIPE_CONTROL)) {
            result.send(XposedConstants.SWIPE_CONTROL_ONLY, info);
        } else {
            clear();
            result.send(XposedConstants.SWIPE_UNAVAILABLE, info);
        }
    }

    void watch(Object statusBar, SwipeWindow request, ResultReceiver result, int appUid) {
        clear();
        window = request;
        main.postDelayed(expiry, SwipeWindow.remaining(request.verifiedAt, SystemClock.elapsedRealtime()));
        // A private Binder endpoint is returned only to the approved, signed app.
        // A previous wake's endpoint cannot act on a replacement session.
        control = capabilities(appUid);
        if (appUid >= 0) {
            Messenger channel = new Messenger(new Handler(main.getLooper(), message -> {
                if (message.sendingUid == appUid && message.what == XposedConstants.SWIPE_CONTROL_UP)
                    observed(request, result, XposedConstants.SWIPE_CONTROL_OBSERVED);
                return true;
            }));
            control.putParcelable(XposedConstants.EXTRA_SWIPE_CONTROL, channel);
        }
        try {
            subscribe(SwipeControllerAccess.find(statusBar), request, result);
            if (poll != null) result.send(XposedConstants.SWIPE_LISTENING, control);
        } catch (Throwable unavailable) {
            unsupported(request, result);
        }
    }

    private void subscribe(Object controller, SwipeWindow request, ResultReceiver result) throws Exception {
        if (controller == null) throw new NoSuchMethodException();
        ClassLoader loader = controller.getClass().getClassLoader();
        Class<?> type = controller.getClass();
        Method amount = SwipeControllerAccess.getter(type, "getDismissAmount");
        Method gesture = SwipeControllerAccess.getter(type, "isDismissingFromSwipe", "getDismissingFromSwipe");
        Method showing = SwipeControllerAccess.getter(type, "isShowing", "getShowing");
        Method occluded = SwipeControllerAccess.getter(type, "isOccluded", "getOccluded");
        SwipeProgress progress = new SwipeProgress();
        Runnable sample = () -> {
            if (window != request || poll == null) return;
            try {
                long now = SystemClock.elapsedRealtime();
                if (SwipeWindow.remaining(request.verifiedAt, now) == 0) { clear(); return; }
                boolean visible = Boolean.TRUE.equals(showing.invoke(controller))
                        && Boolean.FALSE.equals(occluded.invoke(controller));
                if (progress.update(visible, Boolean.TRUE.equals(gesture.invoke(controller)),
                        ((Number) amount.invoke(controller)).floatValue())) {
                    observed(request, result, XposedConstants.SWIPE_OBSERVED);
                }
            } catch (Throwable unavailable) {
                unsupported(request, result);
            }
        };
        // Some ROMs expose the gesture properties but do not dispatch the
        // optional callback. Sample only these local animation values while
        // this session is live. Never infer a swipe from an ordinary transition.
        poll = new Runnable() {
            @Override public void run() {
                if (poll != this || window != request) return;
                sample.run();
                if (poll == this) main.postDelayed(this, 48L);
            }
        };
        try {
            Class<?> api = loader.loadClass("com.android.systemui.statusbar.policy.KeyguardStateController");
            if (api.isInstance(controller)) subscribeCallback(controller, api, loader, sample);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError noCallback) {
            // Keep the passive sampler. If registration partially succeeded,
            // detach still holds the corresponding cleanup operation.
        }
        if (poll != null) poll.run();
    }

    private void subscribeCallback(Object controller, Class<?> type, ClassLoader loader, Runnable sample)
            throws ReflectiveOperationException {
        Class<?> callback = loader.loadClass(type.getName() + "$Callback");
        callback.getMethod("onKeyguardDismissAmountChanged");
        Method add = callbackMethod(type, "addCallback", callback);
        Method remove = callbackMethod(type, "removeCallback", callback);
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
    }
}
