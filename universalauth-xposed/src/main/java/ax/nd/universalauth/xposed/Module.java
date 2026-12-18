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
    private static final long INACTIVITY_PIN_TIMEOUT_MS = UnlockPolicy.MAX_IDLE_MS; // 45 دقيقة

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

    private long lastSuccessfulUnlockElapsedMs = 0L;
    private boolean pinRequiredByInactivity = false;

    private boolean isTimedOutRequirePin() {
        if (pinRequiredByInactivity) {
            return true;
        }
        if (lastSuccessfulUnlockElapsedMs > 0L) {
            long elapsedSinceUnlock = SystemClock.elapsedRealtime() - lastSuccessfulUnlockElapsedMs;
            if (elapsedSinceUnlock >= INACTIVITY_PIN_TIMEOUT_MS) {
                pinRequiredByInactivity = true;
                return true;
            }
        }
        return false;
    }

    private void recordSuccessfulUnlock() {
        lastSuccessfulUnlockElapsedMs = SystemClock.elapsedRealtime();
        pinRequiredByInactivity = false;
    }

    private void hookEarlyUnlock(Context context, boolean awake) {
        context.sendBroadcast(new Intent(XposedConstants.ACTION_EARLY_UNLOCK)
                .setPackage("ax.nd.faceunlock")
                .putExtra(XposedConstants.EXTRA_EARLY_UNLOCK_MODE, awake && !isTimedOutRequirePin()));
    }

    private <T extends AccessibleObject> T asAccessible(T a) {
        a.setAccessible(true);
        return a;
    }

    @SuppressLint("PrivateApi")
    private void hookStatusBar(Class<?> statusBarClass, ClassLoader classLoader, XC_MethodHook.MethodHookParam param) throws Throwable {
        Object statusBar = param.thisObject;

        if (lastSuccessfulUnlockElapsedMs == 0L) {
            lastSuccessfulUnlockElapsedMs = SystemClock.elapsedRealtime();
        }

        Context context = (Context) XposedHelpers.getObjectField(statusBar, "mContext");
        Object kum = XposedHelpers.getObjectField(statusBar, "mKeyguardUpdateMonitor");

        android.app.KeyguardManager keyguard = context.getSystemService(android.app.KeyguardManager.class);
        android.os.PowerManager power = context.getSystemService(android.os.PowerManager.class);
        context.registerReceiver(new android.content.BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent event) {
                if (Intent.ACTION_USER_PRESENT.equals(event.getAction())) recordSuccessfulUnlock();
            }
        }, new android.content.IntentFilter(Intent.ACTION_USER_PRESENT));

        // The signed app performs matching, eye checks, PAD and mesh on the SAME frames.
        // Never grant persistent trust or mark RGB face authentication as strong.
        UnlockReceiver.INSTANCE.setup(context, statusBar, intent -> {
            try {
                int user = Util.INSTANCE.getCurrentUser();
                long issued = intent.getLongExtra(XposedConstants.EXTRA_ISSUED, -1L);
                long now = SystemClock.elapsedRealtime();
                long verified = intent.getLongExtra(XposedConstants.EXTRA_VERIFIED, -1L);
                boolean swipe = intent.getBooleanExtra(XposedConstants.EXTRA_SWIPE, false);
                if (!UnlockPolicy.fresh(verified, issued, now, lastIssued, swipe)
                        || !intent.getBooleanExtra(EXTRA_BYPASS_KEYGUARD, false)
                        || !context.getSystemService(android.os.UserManager.class).isUserUnlocked()
                        || !keyguard.isDeviceSecure()
                        || intent.getIntExtra(XposedConstants.EXTRA_USER, -1) != user
                        || !power.isInteractive() || !keyguard.isDeviceLocked() || !keyguard.isKeyguardLocked()
                        || isTimedOutRequirePin() || isUserInLockdown(kum)) return false;
                Object allowed = XposedHelpers.callMethod(kum, "isUnlockingWithBiometricAllowed", false);
                if (!Boolean.TRUE.equals(allowed)) return false;
                lastIssued = issued;
                // Swipe mode submits only after the local, short-lived confirmation.
                // Calling onFaceAuthenticated alone never guarantees dismissal on newer ROMs.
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
