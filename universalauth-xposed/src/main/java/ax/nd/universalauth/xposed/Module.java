package ax.nd.universalauth.xposed;

import static ax.nd.universalauth.xposed.common.XposedConstants.EXTRA_BYPASS_KEYGUARD;
import static ax.nd.universalauth.xposed.common.XposedConstants.EXTRA_UNLOCK_MODE;
import static ax.nd.universalauth.xposed.common.XposedConstants.MODE_UNLOCK_FADING;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Objects;

import ax.nd.universalauth.xposed.common.XposedConstants;
import ax.nd.universalauth.xposed.common.UnlockPolicy;
import ax.nd.universalauth.xposed.common.LockInterval;
import ax.nd.universalauth.xposed.common.SwipeWindow;
import ax.nd.universalauth.xposed.common.DeviceLockEvents;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

@SuppressLint("PrivateApi")
public class Module implements IXposedHookLoadPackage {
    private static final String STATUS_BAR_CLASS = "com.android.systemui.statusbar.phone.StatusBar";
    private static final String CENTRAL_SURFACES_CLASS = "com.android.systemui.statusbar.phone.CentralSurfaces";
    private static final String CENTRAL_SURFACES_IMPL_CLASS = "com.android.systemui.statusbar.phone.CentralSurfacesImpl";
    private static final String BIOMETRIC_UNLOCK_SOURCE_CLASS = "com.android.systemui.keyguard.shared.model.BiometricUnlockSource";
    private static final String KEYGUARD_UPDATE_MONITOR_CLASS = "com.android.keyguard.KeyguardUpdateMonitor";
    private static final String STATUS_BAR_STATE_CONTROLLER_CLASS = "com.android.systemui.plugins.statusbar.StatusBarStateController";
    private static final String STATUS_BAR_STATE_CONTROLLER_IMPL_CLASS = "com.android.systemui.statusbar.StatusBarStateControllerImpl";
    private static final String KEYGUARD_UPDATE_MONITOR_LAST_MODE = "ax.nd.universalauth.last-mode";

    private static final int SHADE_LOCKED = 2;
    private final LockInterval interval = new LockInterval();

    private Method isUserInLockdownMethod;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (Objects.equals(lpparam.packageName, "com.android.systemui")) {
            Class<?> kumClazz = lpparam.classLoader.loadClass(KEYGUARD_UPDATE_MONITOR_CLASS);
            isUserInLockdownMethod = getIsUserInLockdownMethod(kumClazz);

            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    Class<?> statusBarClass = lpparam.classLoader.loadClass(CENTRAL_SURFACES_IMPL_CLASS);
                    hookStatusBar(lpparam, statusBarClass);
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) {
                    Class<?> statusBarClass = lpparam.classLoader.loadClass(CENTRAL_SURFACES_CLASS);
                    hookStatusBar(lpparam, statusBarClass);
                } else {
                    Class<?> statusBarClass = lpparam.classLoader.loadClass(STATUS_BAR_CLASS);
                    hookStatusBar(lpparam, statusBarClass);
                }
            } catch (Throwable th) {
                XposedBridge.log("failed to load status bar class");
                XposedBridge.log(th);
            }

            try {
                addHookEarlyUnlock(kumClazz, lpparam);
            } catch (Throwable th) {
                XposedBridge.log("Failed to hook early unlock, early unlock hook will not work:");
                XposedBridge.log(th);
            }
        }
    }

    private void hookStatusBar(XC_LoadPackage.LoadPackageParam lpparam, Class<?> statusBarClass) {
        XposedHelpers.findAndHookMethod(statusBarClass, "start", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                hookStatusBar(statusBarClass, lpparam.classLoader, param);
            }
        });
    }

    private Method getIsUserInLockdownMethod(Class<?> kumClazz) {
        try {
            return asAccessible(kumClazz.getDeclaredMethod("isUserInLockdown", int.class));
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private boolean isUserInLockdown(Object kum) throws InvocationTargetException, IllegalAccessException {
        return isUserInLockdownMethod != null && (boolean) isUserInLockdownMethod.invoke(kum, Util.INSTANCE.getCurrentUser());
    }

    private void addHookEarlyUnlock(Class<?> kumClazz, XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        Field mStatusBarStateControllerField = asAccessible(kumClazz.getDeclaredField("mStatusBarStateController"));
        Field mKeyguardIsVisibleField;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            mKeyguardIsVisibleField = asAccessible(kumClazz.getDeclaredField("mKeyguardShowing"));
        } else {
            mKeyguardIsVisibleField = asAccessible(kumClazz.getDeclaredField("mKeyguardIsVisible"));
        }
        Field mDeviceInteractiveField = asAccessible(kumClazz.getDeclaredField("mDeviceInteractive"));
        Field mGoingToSleepField = asAccessible(kumClazz.getDeclaredField("mGoingToSleep"));
        Field mContextField = asAccessible(kumClazz.getDeclaredField("mContext"));

        Class<?> sbscClazz;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            sbscClazz = lpparam.classLoader.loadClass(STATUS_BAR_STATE_CONTROLLER_IMPL_CLASS);
        } else {
            sbscClazz = lpparam.classLoader.loadClass(STATUS_BAR_STATE_CONTROLLER_CLASS);
        }
        Method getStateMethod = asAccessible(sbscClazz.getDeclaredMethod("getState"));

        XC_MethodHook hook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                Object kum = param.thisObject;
                if (isUserInLockdown(kum)) {
                    return;
                }

                Object sbsc = mStatusBarStateControllerField.get(kum);
                boolean mKeyguardIsVisible = mKeyguardIsVisibleField.getBoolean(kum);
                boolean mDeviceInteractive = mDeviceInteractiveField.getBoolean(kum);
                boolean mGoingToSleep = mGoingToSleepField.getBoolean(kum);
                int sbscState = (int) getStateMethod.invoke(sbsc);

                final boolean statusBarShadeLocked = sbscState == SHADE_LOCKED;
                final boolean awakeKeyguard = mKeyguardIsVisible && mDeviceInteractive && !mGoingToSleep && !statusBarShadeLocked;

                Object prevAwakeKeyguard = XposedHelpers.setAdditionalInstanceField(kum, KEYGUARD_UPDATE_MONITOR_LAST_MODE, awakeKeyguard);

                if (!Objects.equals(prevAwakeKeyguard, awakeKeyguard)) {
                    Context mContext = (Context) mContextField.get(kum);
                    hookEarlyUnlock(mContext, awakeKeyguard);
                }
            }
        };

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) {
            try {
                XposedHelpers.findAndHookMethod(kumClazz, "updateFaceListeningState", int.class, hook);
            } catch (Throwable th) {
                XposedHelpers.findAndHookMethod(kumClazz, "updateFingerprintListeningState", int.class, hook);
            }
        } else {
            XposedHelpers.findAndHookMethod(kumClazz, "updateFaceListeningState", hook);
        }
    }

    private void hookEarlyUnlock(Context context, boolean awake) {
        context.sendBroadcast(new Intent(XposedConstants.ACTION_EARLY_UNLOCK)
                .setPackage("ax.nd.faceunlock")
                .putExtra(XposedConstants.EXTRA_EARLY_UNLOCK_MODE, awake && !interval.expired(SystemClock.elapsedRealtime())));
    }

    private <T extends AccessibleObject> T asAccessible(T a) {
        a.setAccessible(true);
        return a;
    }

    @SuppressLint("PrivateApi")
    private void hookStatusBar(Class<?> statusBarClass, ClassLoader classLoader, XC_MethodHook.MethodHookParam param) throws Throwable {
        Object statusBar = param.thisObject;

        Context context = (Context) XposedHelpers.getObjectField(statusBar, "mContext");
        Object kum = XposedHelpers.getObjectField(statusBar, "mKeyguardUpdateMonitor");

        android.app.KeyguardManager keyguard = context.getSystemService(android.app.KeyguardManager.class);
        android.os.PowerManager power = context.getSystemService(android.os.PowerManager.class);
        // Track elapsed time only while locked. The app also persists its boot-bound
        // interval and verifies the last device credential after expiry.
        if (keyguard.isDeviceLocked()) interval.foundLocked(SystemClock.elapsedRealtime());
        KeyguardSwipeObserver swipe = new KeyguardSwipeObserver();
        android.content.IntentFilter screens = new android.content.IntentFilter(Intent.ACTION_USER_PRESENT);
        screens.addAction(Intent.ACTION_SCREEN_OFF);
        screens.addAction(Intent.ACTION_SCREEN_ON);
        context.registerReceiver(new android.content.BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent event) {
                long now = SystemClock.elapsedRealtime();
                boolean locked = keyguard.isDeviceLocked();
                if (kum != null && (Intent.ACTION_SCREEN_OFF.equals(event.getAction())
                        || Intent.ACTION_USER_PRESENT.equals(event.getAction()))) {
                    // The early wake hint is optional and must never prevent session cleanup.
                    try {
                        XposedHelpers.setAdditionalInstanceField(kum, KEYGUARD_UPDATE_MONITOR_LAST_MODE, false);
                    } catch (RuntimeException | LinkageError unavailable) {
                        XposedBridge.log(unavailable);
                    }
                }
                if (Intent.ACTION_SCREEN_OFF.equals(event.getAction())) {
                    swipe.clear();
                    interval.screenOff(now, locked);
                } else if (Intent.ACTION_USER_PRESENT.equals(event.getAction())) {
                    swipe.clear();
                    if (!locked) interval.unlocked(now, -1, false);
                    else {
                        // AOSP may publish USER_PRESENT before the binder snapshot changes.
                        new android.os.Handler(context.getMainLooper()).postDelayed(() -> {
                            if (power.isInteractive() && !keyguard.isDeviceLocked()) {
                                interval.unlocked(SystemClock.elapsedRealtime(), -1, false);
                            }
                        }, 240L);
                    }
                } else if (locked) {
                    interval.foundLocked(now);
                } else {
                    // Allow Keyguard time to settle on a non-locking short sleep.
                    long pending = interval.offAt();
                    if (pending != LockInterval.NONE) new android.os.Handler(context.getMainLooper()).postDelayed(() -> {
                        if (interval.offAt() == pending && power.isInteractive()
                                && !keyguard.isDeviceLocked() && !keyguard.isKeyguardLocked()) {
                            interval.cancelPendingSleep();
                        }
                    }, 1600L);
                }
            }
        }, screens);
        DeviceLockEvents.subscribe(context, () -> {
            long now = SystemClock.elapsedRealtime();
            if (keyguard.isDeviceLocked()) {
                interval.observedLocked(now);
                context.sendBroadcast(new Intent(XposedConstants.ACTION_EARLY_UNLOCK)
                        .setPackage("ax.nd.faceunlock")
                        .putExtra(XposedConstants.EXTRA_LOCKED_AT, interval.lockedAt()));
            } else {
                swipe.clear();
                interval.unlocked(now, -1, false);
            }
        });

        // The signed app performs matching, eye checks, PAD and mesh on the SAME frames.
        // Never grant persistent trust or mark RGB face authentication as strong.
        UnlockReceiver.INSTANCE.setup(context, statusBar, (intent, receiver) -> {
            try {
                int user = Util.INSTANCE.getCurrentUser();
                long issued = intent.getLongExtra(XposedConstants.EXTRA_ISSUED, -1L);
                long now = SystemClock.elapsedRealtime();
                long verified = intent.getLongExtra(XposedConstants.EXTRA_VERIFIED, -1L);
                boolean waiting = XposedConstants.ACTION_WAIT_FOR_SWIPE.equals(intent.getAction());
                boolean confirming = XposedConstants.ACTION_CONFIRM_SWIPE.equals(intent.getAction());
                if (confirming) {
                    if (!swipe.consume(verified, issued, now, user)) return false;
                } else if (!UnlockPolicy.fresh(verified, issued, now, lastIssued)) return false;
                if (!intent.hasExtra(EXTRA_BYPASS_KEYGUARD)
                        || waiting == intent.getBooleanExtra(EXTRA_BYPASS_KEYGUARD, false)
                        || !context.getSystemService(android.os.UserManager.class).isUserUnlocked()
                        || !keyguard.isDeviceSecure()
                        || intent.getIntExtra(XposedConstants.EXTRA_USER, -1) != user
                        || !power.isInteractive() || !keyguard.isDeviceLocked() || !keyguard.isKeyguardLocked()
                        || isUserInLockdown(kum)) return false;
                interval.foundLocked(now);
                if (interval.expired(now)) return false;
                Object allowed = XposedHelpers.callMethod(kum, "isUnlockingWithBiometricAllowed", false);
                if (!Boolean.TRUE.equals(allowed)) return false;
                if (waiting) {
                    android.os.ResultReceiver callback = Build.VERSION.SDK_INT >= 34
                            ? intent.getParcelableExtra(XposedConstants.EXTRA_SWIPE_CALLBACK, android.os.ResultReceiver.class)
                            : intent.getParcelableExtra(XposedConstants.EXTRA_SWIPE_CALLBACK);
                    if (callback == null) return false;
                    lastIssued = issued;
                    int controlUid = SwipeSender.DISABLED;
                    if (intent.getBooleanExtra(XposedConstants.EXTRA_SWIPE_CONTROL, false)) {
                        int senderUid = -1;
                        String senderName = null;
                        if (Build.VERSION.SDK_INT >= 34) {
                            try {
                                senderUid = receiver.getSentFromUid();
                                senderName = receiver.getSentFromPackage();
                            } catch (SecurityException | LinkageError unavailable) {
                                // A ROM without sender metadata still requires a verified package UID.
                            }
                        }
                        int installedUid = -1;
                        try {
                            installedUid = context.getPackageManager().getPackageUid(SwipeSender.PACKAGE, 0);
                        } catch (android.content.pm.PackageManager.NameNotFoundException | SecurityException ignored) {
                            // On a filtered ROM the OS-provided package AND uid must both match.
                        }
                        controlUid = SwipeSender.resolve(
                                intent.getIntExtra(XposedConstants.EXTRA_CONTROL_UID, -1),
                                senderUid, senderName, installedUid);
                        if (controlUid == SwipeSender.CONFLICT) {
                            swipe.clear();
                            callback.send(XposedConstants.SWIPE_UNAVAILABLE,
                                    KeyguardSwipeObserver.capabilities(controlUid));
                            return false;
                        }
                    }
                    swipe.watch(statusBar, new SwipeWindow(verified, issued, user), callback, controlUid);
                    return true;
                }
                swipe.clear();
                lastIssued = issued;
                hookStatusBarBiometricUnlock(classLoader, statusBar, statusBarClass).unlock(intent);
            } catch (Throwable error) {
                XposedBridge.log(error);
                return false;
            }
            return true;
        });
    }

    private long lastIssued;

    public interface UnlockMethod {
        void unlock(Intent t) throws Throwable;
    }

    private Object getBiometricUnlockControllerFromStatusBar(Object statusBar, Class<?> statusBarClass) throws NoSuchFieldException, IllegalAccessException {
        return XposedHelpers.getObjectField(statusBar, "mBiometricUnlockController");
    }

    private UnlockMethod hookStatusBarBiometricUnlock(ClassLoader classLoader, Object statusBar, Class<?> statusBarClass) throws Throwable {
        Object biometricUnlockController = getBiometricUnlockControllerFromStatusBar(statusBar, statusBarClass);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            Class<?> biometricUnlockScoreClass = classLoader.loadClass(BIOMETRIC_UNLOCK_SOURCE_CLASS);
            Method startWakeAndUnlock = asAccessible(biometricUnlockController.getClass().getDeclaredMethod("startWakeAndUnlock", int.class, biometricUnlockScoreClass));

            return intent -> {
                if (intent.getBooleanExtra(EXTRA_BYPASS_KEYGUARD, true)) {
                    int unlockMode = intent.getIntExtra(EXTRA_UNLOCK_MODE, MODE_UNLOCK_FADING);
                    startWakeAndUnlock.invoke(biometricUnlockController, unlockMode, null);
                }
            };
        }
        Method startWakeAndUnlock = asAccessible(biometricUnlockController.getClass().getDeclaredMethod("startWakeAndUnlock", int.class));

        return intent -> {
            if (intent.getBooleanExtra(EXTRA_BYPASS_KEYGUARD, true)) {
                int unlockMode = intent.getIntExtra(EXTRA_UNLOCK_MODE, MODE_UNLOCK_FADING);
                startWakeAndUnlock.invoke(biometricUnlockController, unlockMode);
            }
        };
    }
}
