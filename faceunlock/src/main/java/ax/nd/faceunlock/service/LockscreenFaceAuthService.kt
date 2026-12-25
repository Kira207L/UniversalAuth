package ax.nd.faceunlock.service

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.Surface
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.getSystemService
import ax.nd.faceunlock.FaceApplication
import ax.nd.faceunlock.backend.SmartFaceEngine
import ax.nd.faceunlock.backend.core.AmbientLightDecider
import ax.nd.faceunlock.overlay.ChimePlayer
import ax.nd.faceunlock.overlay.FaceUnlockOverlayView
import ax.nd.faceunlock.overlay.UnlockMotion
import ax.nd.faceunlock.overlay.SwipeControl
import ax.nd.faceunlock.pref.Prefs
import ax.nd.faceunlock.util.Util
import ax.nd.universalauth.xposed.common.DeviceLockEvents
import ax.nd.universalauth.xposed.common.LockInterval
import ax.nd.faceunlock.overlay.CapsuleGeometry
import ax.nd.faceunlock.service.SwipeSession.Route
import ax.nd.faceunlock.service.SwipeSession.State
import ax.nd.universalauth.xposed.common.SwipeWindow
import ax.nd.universalauth.xposed.common.UnlockPolicy
import ax.nd.universalauth.xposed.common.XposedConstants

/**
 * خدمة إمكانية الوصول التي تعرض طبقة التعرّف على الوجه فوق شاشة القفل وتُشغّل المسح.
 *
 * التغييرات الجوهرية:
 *  - نافذة overlay واحدة ([FaceUnlockOverlayView]) تحوي إضاءة الظلام ثم الكبسولة بترتيب رسم ثابت،
 *    فلا تغطي الإضاءة الكبسولة أبداً، ولا يُحدَّث WindowManager أثناء الحركة.
 *  - قرار الإضاءة الليلية في [AmbientLightDecider] (يتجاهل إحماء تعريض الكاميرا، ويعتمد حساس الضوء أولاً).
 *  - اهتزاز خفيف عند النجاح (اختياري) وإعدادات الكاميرا/الإضاءة الجديدة.
 *  - إرسال نتيجة التحقق إلى SystemUI بإذن مرتبط بتوقيع التطبيق.
 */
class LockscreenFaceAuthService :
    AccessibilityService(),
    SensorEventListener,
    DisplayManager.DisplayListener {

    private var windowManager: WindowManager? = null

    // نافذة واحدة: [إضاءة الظلام] ثم [الكبسولة] فوقها
    private var overlay: FaceUnlockOverlayView? = null
    private var overlayAdded: Boolean = false
    private var fillStrength: Float = 0.9f
    private val overlayParams = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                or WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
        screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        // يسمح للنافذة بالامتداد تحت فتحة الكاميرا كي تلتصق الكبسولة بالإطار فعلاً
        layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private var active = false
    @Volatile private var generation = 0
    private var sawFace = false
    private var showingSuccess = false

    private fun lockedAndAwake() = keyguardManager?.isDeviceLocked == true &&
        keyguardManager?.isKeyguardLocked == true &&
        power?.isInteractive == true

    private fun finishFailure() {
        if (!active) return
        WakeReport.status(if (sawFace) "لم تكتمل مطابقة الوجه" else "انتهى الوقت دون اكتشاف وجه")
        if (!sawFace) {
            hide(animated = true)
            return
        }
        val prefs = smartPrefs()
        val key = SmartFaceEngine.KEY_FAILED_SCANS
        val count = prefs.getInt(key, 0) + 1
        prefs.edit().putInt(key, count).apply()
        active = false
        controller?.stop()
        sensorManager?.unregisterListener(this)
        val view = overlay
        val failedScan = generation
        view?.playReject()
        clearLight()
        if (count >= prefs.getInt(SmartFaceEngine.KEY_MAX_FAILURES, 3).coerceIn(1, 5)) {
            WakeReport.status("توقف المسح بعد بلوغ حد المحاولات")
        }
        handler?.postDelayed({ if (failedScan == generation && overlay === view && !active) hide(animated = true) }, 640L)
    }
    private var nightLightOn: Boolean = true
    private var capsuleOn: Boolean = true
    private var lockStateReceiver: BroadcastReceiver? = null
    private var unlockReceiver: BroadcastReceiver? = null
    private var controller: FaceAuthServiceController? = null
    private var keyguardManager: KeyguardManager? = null
    private var displayManager: DisplayManager? = null
    private var sensorManager: SensorManager? = null
    private var lightSensor: Sensor? = null
    private var lightStartMs = 0L
    private var handler: Handler? = null
    private lateinit var ambient: AmbientLightDecider

    private lateinit var prefs: Prefs
    private val cycle = WakeCycle()
    private var connected = false
    private var recoveryPrompt: CancellationSignal? = null
    private var wakeReported = false
    private var lastDisplayState = Display.STATE_UNKNOWN
    private val power by lazy { getSystemService<android.os.PowerManager>() }
    private val probeWake = Runnable { checkWake() }
    private val interval = LockInterval()
    private var unsubscribeLock: Runnable? = null
    private var pendingSwipe: SwipeSession? = null
    private var swipeControl: SwipeControl? = null
    private var controlEndpoint: android.os.Messenger? = null
    private var openingFinished = false
    private var pendingDismissal: Dismissal? = null
    // Avoid synchronous Keyguard binder calls on every render frame.
    // USER_PRESENT can still confirm immediately on the main thread.
    private val checkDismissal = Runnable {
        val attempt = pendingDismissal ?: return@Runnable
        val scan = generation
        FaceRuntime.worker.execute {
            val unlocked = runCatching { keyguardManager?.isDeviceLocked == false }.getOrDefault(false)
            handler?.post {
                if (scan == generation && attempt === pendingDismissal) confirmIfUnlocked(unlocked)
            }
        }
    }
    private val responseTimeout = Runnable {
        if (pendingDismissal != null) {
            WakeReport.status("لم يؤكد النظام فتح الجهاز ضمن المهلة")
            forceImmediateCleanup()
        }
    }
    private var bootId = -1
    private fun saveInterval() {
        smartPrefs().edit().putInt(INTERVAL_BOOT, bootId).putLong(LOCKED_AT, interval.lockedAt())
            .putLong(OFF_AT, interval.offAt()).apply()
    }

    private fun recordLock(at: Long = LockInterval.NONE) {
        if (interval.lockedAt() != LockInterval.NONE) return
        val now = SystemClock.elapsedRealtime()
        if (at in 0L..now && at >= interval.offAt()) interval.observedLocked(at)
        else interval.foundLocked(now)
        saveInterval()
    }

    // A biometric or trusted-device unlock must not clear the credential gate.
    // Android 15+ exposes elapsed time for PIN, pattern or password separately.
    private fun lastCredential(): Long {
        if (Build.VERSION.SDK_INT < 35) return -1L
        val manager = getSystemService<BiometricManager>() ?: return -1L
        return runCatching {
            manager.getLastAuthenticationTime(BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        }.getOrDefault(-1L)
    }

    private fun rememberPresent(retry: Int = 0) {
        if (keyguardManager?.isDeviceLocked != false ||
            getSystemService<android.os.UserManager>()?.isUserUnlocked != true) return
        val now = SystemClock.elapsedRealtime()
        val credential = if (interval.expired(now)) lastCredential() else -1L
        if (!interval.unlocked(now, credential, Build.VERSION.SDK_INT >= 35)) {
            // On some builds the keystore timestamp trails USER_PRESENT.
            if (retry < 2) {
                val scan = generation
                handler?.postDelayed({
                    if (scan == generation && connected && power?.isInteractive == true)
                        rememberPresent(retry + 1)
                }, if (retry == 0) 180L else 650L)
            }
            WakeReport.status("انتهت مهلة القفل. افتح الجهاز بالرمز لاستئناف التعرّف")
            return
        }
        savePresent()
    }

    private fun savePresent() {
        smartPrefs().edit().putInt(INTERVAL_BOOT, bootId).remove(LOCKED_AT).remove(OFF_AT)
            .putInt(PRESENT_BOOT, bootId).remove(SmartFaceEngine.KEY_FAILED_SCANS).apply()
    }

    private fun needsCredential() = connected && interval.expired(SystemClock.elapsedRealtime()) &&
        power?.isInteractive == true && keyguardManager?.isDeviceLocked == false &&
        keyguardManager?.isDeviceSecure == true && getSystemService<android.os.UserManager>()?.isUserUnlocked == true

    // On ROMs where credential timestamps are unavailable, only a fresh, explicit
    // DEVICE_CREDENTIAL result in the unlocked settings activity can recover.
    // Nothing in this flow requests dismissal, supplies a PIN or grants system trust.
    @androidx.annotation.RequiresApi(35)
    internal fun confirmCredential(activity: Activity, done: (Boolean) -> Unit) {
        if (recoveryPrompt != null || !needsCredential()) return
        val signal = CancellationSignal()
        recoveryPrompt = signal
        val scan = generation
        val start = interval.lockedAt()
        fun finish(success: Boolean) {
            if (signal !== recoveryPrompt || signal.isCanceled || scan != generation) return
            recoveryPrompt = null
            if (activity.isDestroyed || activity.isFinishing) return
            val now = SystemClock.elapsedRealtime()
            val resumed = success && needsCredential() && interval.lockedAt() == start &&
                interval.unlocked(now, now, true)
            if (resumed) {
                savePresent()
                WakeReport.status("أكّد أندرويد رمز القفل. يمكن بدء مسح جديد عند الإيقاظ")
            }
            done(resumed)
        }
        try {
            BiometricPrompt.Builder(activity)
                .setTitle("تأكيد رمز قفل الجهاز لاستئناف التعرّف")
                .setAllowedAuthenticators(BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                .build().authenticate(signal, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        finish(result.authenticationType == BiometricPrompt.AUTHENTICATION_RESULT_TYPE_DEVICE_CREDENTIAL)
                    }
                    override fun onAuthenticationError(code: Int, message: CharSequence) = finish(false)
                })
        } catch (_: RuntimeException) {
            finish(false)
        }
    }

    private fun policyAllowsScan(): Boolean {
        val sp = smartPrefs()
        return UnlockPolicy.canScan(keyguardManager?.isDeviceSecure == true,
            getSystemService<android.os.UserManager>()?.isUserUnlocked == true, bootId,
            sp.getInt(PRESENT_BOOT, -1), interval, SystemClock.elapsedRealtime(), prefs.requireFirstUnlock) &&
            !Util.isFaceUnlockDisabledByDPM(this) && Util.isFaceUnlockEnrolled(this) &&
            sp.getInt(SmartFaceEngine.KEY_FAILED_SCANS, 0) <
                sp.getInt(SmartFaceEngine.KEY_MAX_FAILURES, 3).coerceIn(1, 5)
    }


    override fun onCreate() {
        super.onCreate()


        prefs = FaceApplication.getApp().prefs

        windowManager = getSystemService()
        keyguardManager = getSystemService()
        displayManager = getSystemService()
        sensorManager = getSystemService()
        lightSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_LIGHT)
        ambient = AmbientLightDecider(lightSensor != null)
        handler = Handler(Looper.getMainLooper())

        bootId = android.provider.Settings.Global.getInt(contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)
        val sp = smartPrefs()
        interval.restore(bootId, sp.getInt(INTERVAL_BOOT, -1), sp.getLong(LOCKED_AT, -1L),
            sp.getLong(OFF_AT, -1L), SystemClock.elapsedRealtime())
        if (keyguardManager?.isDeviceLocked == true) recordLock()
        else if (power?.isInteractive == true && keyguardManager?.isKeyguardLocked == false) rememberPresent()

        // تحضير النغمة المختارة مسبقاً: أول صوت فتح يُسمع فوراً
        val chime = smartPrefs().getString(SmartFaceEngine.KEY_UNLOCK_CHIME_TYPE, "apple_glass") ?: "apple_glass"
        ChimePlayer.prepare(chime)

    }

    private fun smartPrefs() = getSharedPreferences(SmartFaceEngine.PREFS_NAME, Context.MODE_PRIVATE)

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (connected) return
        connected = true
        attached = java.lang.ref.WeakReference(this)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        unlockReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_OFF -> sleep()
                    Intent.ACTION_SCREEN_ON -> wake()
                    Intent.ACTION_USER_PRESENT -> onPresent(generation, 0)
                }
            }
        }
        // These are protected system broadcasts. The optional early signal never
        // replaces them, even on ROMs with no SystemUI face-listening callback.
        registerReceiver(unlockReceiver, filter)
        registerEarlyUnlockReceiver()
        unsubscribeLock = DeviceLockEvents.subscribe(this, Runnable {
            if (!connected) return@Runnable
            if (keyguardManager?.isDeviceLocked == true) recordLock(SystemClock.elapsedRealtime())
            else onPresent(generation, 0)
        })
        displayManager?.registerDisplayListener(this, handler)
        lastDisplayState = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.state ?: Display.STATE_UNKNOWN
        if (lastDisplayState == Display.STATE_ON) wake()
    }

    private fun onPresent(scan: Int, retry: Int) {
        if (!connected || scan != generation || power?.isInteractive != true) return
        // Binder lock state sometimes trails USER_PRESENT. Do not carry this
        // retry or a grant across a screen-off boundary.
        if (keyguardManager?.isDeviceLocked != false) {
            if (retry < 4) handler?.postDelayed({ onPresent(scan, retry + 1) }, 60)
            return
        }
        cycle.finish()
        handler?.removeCallbacks(probeWake)
        if (pendingDismissal != null) {
            confirmIfUnlocked(true)
            // USER_PRESENT may precede the ordered reply.
            if (pendingDismissal != null) rememberPresent()
        } else if (pendingSwipe != null) {
            // A device-unlocked event and removal of Keyguard can be seconds apart.
            refreshSwipe()
        } else {
            rememberPresent()
            if (!showingSuccess) forceImmediateCleanup()
        }
    }

    private fun wake() {
        if (!connected) return
        val pending = cycle.pending()
        cycle.wake()
        if (!pending && cycle.pending()) {
            if (!wakeReported) WakeReport.start()
            wakeReported = true
            checkWake()
        }
    }

    private fun checkWake() {
        if (!connected || !cycle.pending()) return
        val displayOn = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.state == Display.STATE_ON
        val delay = cycle.probe(displayOn, displayOn && lockedAndAwake())
        if (delay == 0) show()
        else if (delay > 0) handler?.postDelayed(probeWake, delay.toLong())
        else if (displayOn && power?.isInteractive == true && keyguardManager?.isDeviceLocked == false &&
            keyguardManager?.isKeyguardLocked == false && interval.offAt() != LockInterval.NONE) {
            interval.cancelPendingSleep()
            saveInterval()
        }
    }

    private fun sleep() {
        handler?.removeCallbacks(probeWake)
        cycle.sleep()
        wakeReported = false
        interval.screenOff(SystemClock.elapsedRealtime(), keyguardManager?.isDeviceLocked == true)
        saveInterval()
        if (active || pendingSwipe != null) WakeReport.status("أُلغي المسح عند إطفاء الشاشة")
        forceImmediateCleanup()
    }

    override fun onDisplayChanged(id: Int) {
        if (!connected || id != Display.DEFAULT_DISPLAY) return
        val display = displayManager?.getDisplay(id) ?: return
        val state = display.state
        if (state != lastDisplayState) {
            lastDisplayState = state
            when (state) {
                Display.STATE_ON -> wake()
                Display.STATE_OFF, Display.STATE_DOZE, Display.STATE_DOZE_SUSPEND -> sleep()
            }
        }
        if (display.rotation != overlayRotation && swipeControl != null) {
            removeControl()
            pendingSwipe?.let {
                if (it.state() == State.READY && it.route() == Route.CONTROL && !showControl(it))
                    endUnavailableSwipe("تعذّر عرض زر السحب بعد التدوير")
            }
        }
        updateOverlayRotation(display.rotation)
    }
    override fun onDisplayAdded(id: Int) {}
    override fun onDisplayRemoved(id: Int) {
        if (id == Display.DEFAULT_DISPLAY) sleep()
    }

    private fun registerEarlyUnlockReceiver() {
        val intentFilter = IntentFilter().apply {
            addAction(XposedConstants.ACTION_EARLY_UNLOCK)
        }
        lockStateReceiver = object : BroadcastReceiver() {
            override fun onReceive(p0: Context?, p1: Intent) {
                val lockedAt = p1.getLongExtra(XposedConstants.EXTRA_LOCKED_AT, -1L)
                if (lockedAt >= 0 && keyguardManager?.isDeviceLocked == true) recordLock(lockedAt)
                if (prefs.earlyUnlockHook && p1.getBooleanExtra(XposedConstants.EXTRA_EARLY_UNLOCK_MODE, false)) {
                    wake()
                }
            }
        }
        // Only SystemUI can request an early scan.
        val permission = "android.permission.STATUS_BAR_SERVICE"
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(lockStateReceiver, intentFilter, permission, null, RECEIVER_EXPORTED)
        else registerReceiver(lockStateReceiver, intentFilter, permission, null)
    }

    private fun disconnect() {
        if (!connected) return
        connected = false
        if (attached?.get() === this) attached = null
        unsubscribeLock?.run()
        unsubscribeLock = null
        displayManager?.unregisterDisplayListener(this)
        unlockReceiver?.let { unregisterReceiver(it) }
        lockStateReceiver?.let { unregisterReceiver(it) }
        unlockReceiver = null
        lockStateReceiver = null
        cycle.sleep()
        forceImmediateCleanup()
        handler?.removeCallbacksAndMessages(null)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun getCurrentDisplayRotation(): Int {
        return try {
            displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        } catch (e: Exception) {
            Surface.ROTATION_0
        }
    }

    // ───────────────────────── دورة العرض ─────────────────────────

    private fun show() {
        if (active || showingSuccess) return
        recordLock()
        if (interval.expired(SystemClock.elapsedRealtime())) {
            WakeReport.status("مرّت ٤٥ دقيقة متواصلة والجهاز مقفل. افتحه بالرمز")
            return
        }
        if (!policyAllowsScan()) {
            WakeReport.status("المسح غير متاح. تحقّق من التسجيل وحدّ المحاولات وافتح الجهاز برمز القفل")
            return
        }
        WakeReport.status("بدء الكاميرا")
        sawFace = false
        val scan = ++generation
        controller = FaceAuthServiceController(this, object : FaceAuthServiceCallbacks {
            override fun onFirstFrame(at: Long, mode: String) {
                if (scan == generation && active) {
                    WakeReport.firstFrame(at, mode)
                    WakeReport.status("جارٍ فحص الوجه")
                }
            }
            override fun onAuthed(verifiedAt: Long) {
                if (scan != generation || !active) return
                val now = SystemClock.elapsedRealtime()
                if (lockedAndAwake() && policyAllowsScan() && UnlockPolicy.fresh(verifiedAt, now, now, 0L)) {
                    WakeReport.matched(verifiedAt)
                    completeScan(verifiedAt)
                } else {
                    WakeReport.status("انتهت صلاحية المطابقة أو تغيّرت حالة القفل")
                    forceImmediateCleanup()
                }
            }
            override fun onError(errId: Int, message: String) {
                handler?.post {
                    if (scan == generation && active) {
                        if (errId == ax.nd.faceunlock.stub.biometrics.BiometricFaceConstants.FACE_ERROR_TIMEOUT) finishFailure()
                        else {
                            WakeReport.status(message)
                            hide(animated = true)
                        }
                    }
                }
            }
        }, feedback = feedbackFor(scan))

        // إن كانت طبقة الجلسة السابقة ما زالت تنسحب، أزِلها فوراً وابدأ جلسة نظيفة
        if (overlayAdded) removeOverlay()

        active = true
        val now = SystemClock.elapsedRealtime()
        lightStartMs = now
        ambient.begin(now)
        SmartFaceEngine.lastFrameLuma = -1f

        val sp = smartPrefs()
        capsuleOn = sp.getBoolean(SmartFaceEngine.KEY_CAPSULE_ANIM, true)
        nightLightOn = sp.getBoolean(SmartFaceEngine.KEY_NIGHT_LIGHT, true)
        fillStrength = (sp.getInt(SmartFaceEngine.KEY_FILL_STRENGTH, 90) / 100f).coerceIn(0.5f, 1f)

        if (capsuleOn) ensureOverlay()
        if (nightLightOn) {
            lightSensor?.let { sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST) }
        }

        // CameraX schedules its hardware work asynchronously.
        if (lockedAndAwake()) controller?.start() else forceImmediateCleanup()
    }

    private fun hide(animated: Boolean) {
        sensorManager?.unregisterListener(this)

        if (active) {
            active = false
            controller?.stop()
        }

        clearLight()
        val o = overlay
        if (animated && overlayAdded && o != null) {
            o.retract { if (overlay === o) removeOverlay() }
        } else {
            removeOverlay()
        }
    }

    private fun forceImmediateCleanup() {
        generation++
        recoveryPrompt?.cancel()
        recoveryPrompt = null
        sensorManager?.unregisterListener(this)
        if (active) {
            active = false
            controller?.stop()
        }
        removeOverlay()
    }

    // ───────────────────────── النافذة الواحدة ─────────────────────────

    private var overlayRotation = -1
    private var overlayEdgeMode = "auto"
    private var fullSurface = false

    // On a bezel-camera Tab A7 the moving object only needs a small surface.
    // A full screen buffer is reserved for actual fill light or display cutouts.
    private fun layoutOverlay(view: FaceUnlockOverlayView, rotation: Int) {
        val metrics = resources.displayMetrics
        val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
        val size = android.graphics.Point()
        @Suppress("DEPRECATION")
        display?.getRealSize(size)
        val width = size.x.takeIf { it > 0 } ?: metrics.widthPixels
        val height = size.y.takeIf { it > 0 } ?: metrics.heightPixels
        val natural = CapsuleGeometry.naturalEdge(Build.MODEL, Build.DEVICE, width, height, rotation)
        val compact = !fullSurface && capsuleOn && display?.cutout == null &&
            (pendingSwipe != null || Build.DEVICE.startsWith("gta4l") || Build.MODEL.startsWith("SM-T505") || Build.MODEL.startsWith("SM-T500"))
        val edge = CapsuleGeometry.rotatedEdge(CapsuleGeometry.parseEdge(overlayEdgeMode, natural), rotation)
        val long = (176 * metrics.density + .5f).toInt()
        val short = (56 * metrics.density + .5f).toInt()
        val horizontal = edge == CapsuleGeometry.EDGE_TOP || edge == CapsuleGeometry.EDGE_BOTTOM
        overlayParams.width = if (!compact) -1 else if (horizontal) long else short
        overlayParams.height = if (!compact) -1 else if (horizontal) short else long
        overlayParams.gravity = if (!compact) Gravity.TOP or Gravity.START else when (edge) {
            CapsuleGeometry.EDGE_TOP -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
            CapsuleGeometry.EDGE_BOTTOM -> Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            CapsuleGeometry.EDGE_LEFT -> Gravity.LEFT or Gravity.CENTER_VERTICAL
            else -> Gravity.RIGHT or Gravity.CENTER_VERTICAL
        }
        // The capsule and the fill light are always FLAG_NOT_TOUCHABLE.
        overlayRotation = rotation
        view.configure(overlayEdgeMode, capsuleOn, rotation, fillStrength, if (compact) edge else -1)
    }

    private fun updateOverlayRotation(rotation: Int) {
        val view = overlay ?: return
        if (rotation == overlayRotation) return
        layoutOverlay(view, rotation)
        runCatching { windowManager?.updateViewLayout(view, overlayParams) }
    }

    private fun ensureOverlay() {
        if (overlayAdded) return
        try {
            val sp = smartPrefs()
            overlayEdgeMode = sp.getString(SmartFaceEngine.KEY_CAMERA_EDGE, "auto") ?: "auto"
            val view = FaceUnlockOverlayView(this, sp.getInt(UnlockMotion.KEY_STYLE, UnlockMotion.CLASSIC))
            fullSurface = !capsuleOn
            layoutOverlay(view, getCurrentDisplayRotation())
            overlayParams.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            windowManager?.addView(view, overlayParams)
            overlay = view
            overlayAdded = true
            view.show()
        } catch (e: Exception) {
            Log.w(TAG, "overlay add failed", e)
            overlay = null
            overlayAdded = false
        }
    }

    private fun removeOverlay() {
        clearSwipe()
        cancelDismissal()
        showingSuccess = false
        detachOverlay()
    }

    // Finishing the match animation must not cancel the pending Keyguard swipe.
    private fun detachOverlay() {
        if (!overlayAdded) return
        try {
            overlay?.let { WakeReport.frameGap(it.largestGapNanos, it.openingGapNanos) }
            overlay?.stopAnimations()
            windowManager?.removeView(overlay)
        } catch (e: Exception) {
        }
        overlay = null
        overlayAdded = false
    }

    private fun clearLight() {
        val view = overlay ?: return
        if (overlayParams.screenBrightness == WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) return
        view.setFillLight(false)
        overlayParams.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        runCatching { windowManager?.updateViewLayout(view, overlayParams) }
    }

    private fun latchFillLight() {
        if (!active || !nightLightOn) return
        sensorManager?.unregisterListener(this)
        if (!overlayAdded) ensureOverlay()
        val view = overlay ?: return
        if (!fullSurface) {
            fullSurface = true
            layoutOverlay(view, getCurrentDisplayRotation())
        }
        overlayParams.screenBrightness = fillStrength
        runCatching { windowManager?.updateViewLayout(view, overlayParams) }
        view.setFillLight(true)
    }

    // ───────────────────────── الحساس والتغذية الراجعة ─────────────────────────

    override fun onSensorChanged(event: SensorEvent?) {
        if (!active || event?.sensor?.type != Sensor.TYPE_LIGHT) return
        val lux = event.values.firstOrNull() ?: return
        if (!nightLightOn || ambient.isLatched()) return
        val now = SystemClock.elapsedRealtime()
        if (event.timestamp > 0 && event.timestamp / 1_000_000 < lightStartMs) return
        ambient.onLux(now, lux)
        if (ambient.update(now)) latchFillLight()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
    }

    override fun onAccessibilityEvent(p0: AccessibilityEvent?) {
    }

    override fun onInterrupt() {
    }

    private fun feedbackFor(scan: Int) = object : SmartFaceEngine.VerificationFeedbackListener {
        override fun onFrameStats(meanLuma: Float, faceLuma: Float) {
            handler?.post {
                if (scan != generation || !active || !nightLightOn || ambient.isLatched()) return@post
                val now = SystemClock.elapsedRealtime()
                ambient.onCameraFrame(now, meanLuma, faceLuma)
                if (ambient.update(now)) latchFillLight()
            }
        }

        override fun onScanningState(faceDetected: Boolean, confidence: Float) {
            handler?.post {
                if (scan != generation || !active) return@post
                if (faceDetected) sawFace = true
                if (overlayAdded) overlay?.setEngaged(faceDetected, confidence)
            }
        }

        override fun onVerifyRejected(reasonCode: Int) {
            handler?.post {
                if (scan == generation && active) finishFailure()
            }
        }
    }

    // ───────────────────────── النتيجة ─────────────────────────

    private fun completeScan(verified: Long) {
        active = false
        showingSuccess = true
        sensorManager?.unregisterListener(this)
        clearLight()
        openingFinished = false
        if (prefs.bypassKeyguard) {
            overlay?.prepareLock()
            requestDismissal(verified)
        } else waitForSwipe(verified)
    }

    private fun removeControl() {
        val control = swipeControl ?: return
        swipeControl = null
        runCatching { windowManager?.removeViewImmediate(control) }
    }

    // An optional, labelled control for ROMs that never publish swipe progress.
    // The window wraps just the visible button. Never watch outside touches,
    // replace navigation gestures, collect credentials or make the capsule touchable.
    private fun showControl(session: SwipeSession): Boolean {
        val endpoint = controlEndpoint ?: return false
        if (swipeControl != null) return true
        val wm = windowManager ?: return false
        val metrics = resources.displayMetrics
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            // Keep away from the navigation bar, keypad and emergency controls.
            y = (metrics.heightPixels * .24f).toInt()
            title = "Astra"
        }
        val control = SwipeControl(this) {
            if (pendingSwipe === session && session.state() == State.READY &&
                endpoint == controlEndpoint && swipeControl != null) {
                removeControl()
                if (!lockedAndAwake() || prefs.bypassKeyguard ||
                    SwipeWindow.remaining(session.verifiedAt, SystemClock.elapsedRealtime()) == 0L ||
                    !policyAllowsScan()) {
                    refreshSwipe()
                } else {
                    try {
                        endpoint.send(android.os.Message.obtain(null, XposedConstants.SWIPE_CONTROL_UP))
                    } catch (_: android.os.RemoteException) {
                        session.unavailable()
                        WakeReport.swipeUnavailable("توقفت قناة التأكيد. تحقّق من تفعيل الوحدة")
                        refreshSwipe()
                    }
                }
            }
        }
        return runCatching {
            wm.addView(control, params)
            swipeControl = control
            true
        }.getOrDefault(false)
    }

    private val checkSwipe = Runnable { refreshSwipe() }

    private fun showFallback(session: SwipeSession): Boolean {
        // A ROM may lose its native observer after the match animation started.
        // Rebuild the countdown from the original verification time in that case.
        if (!capsuleOn) {
            detachOverlay()
            capsuleOn = true
        }
        if (!overlayAdded) ensureOverlay()
        val view = overlay ?: return false
        if (!showControl(session)) return false
        view.prepareLock()
        view.showCountdown(session.verifiedAt)
        return true
    }

    private fun endUnavailableSwipe(reason: String? = null) {
        if (reason != null) WakeReport.swipeUnavailable(reason)
        clearSwipe()
        hide(animated = true)
    }

    private fun refreshSwipe(routeChanged: Boolean = false) {
        val session = pendingSwipe ?: return
        handler?.removeCallbacks(checkSwipe)
        val now = SystemClock.elapsedRealtime()
        val left = SwipeWindow.remaining(session.verifiedAt, now)
        val manager = keyguardManager
        val locked = manager?.isDeviceLocked != false
        val before = session.state()
        val state = session.update(now, Util.getUserId(this), power?.isInteractive == true,
            manager?.isKeyguardLocked == true, locked, !interval.expired(now) && !prefs.bypassKeyguard)
        when (state) {
            State.SUBMIT -> {
                WakeReport.swiped(session.route() == Route.CONTROL)
                clearSwipe()
                requestDismissal(session.verifiedAt, true)
                return
            }
            State.END -> {
                if (!locked && before != State.SYSTEM_OPEN) rememberPresent()
                WakeReport.status(when {
                    !locked -> "فتح أندرويد الجهاز"
                    left == 0L -> "انتهت مهلة السحب"
                    else -> "تغيّرت حالة القفل"
                })
                clearSwipe()
                hide(animated = true)
                return
            }
            State.SYSTEM_OPEN -> {
                // Android already unlocked. Leave dismissal entirely to Keyguard.
                clearSwipe()
                WakeReport.status("فتح أندرويد الجهاز وشاشة القفل تنتظر السحب")
                rememberPresent()
                playOpening()
                if (openingFinished) removeOverlay()
                return
            }
            State.UNAVAILABLE -> {
                // Preserve the actual reason. No five-second timeout on a dead channel.
                endUnavailableSwipe(if (before != state) "تأخّر ردّ واجهة النظام" else null)
                return
            }
            State.READY -> if (before != state || routeChanged) {
                val native = session.route() == Route.KEYGUARD
                if (native) {
                    // As in FaceUnlock 1.10, finish the match feedback now and
                    // leave the notification screen unobstructed until the swipe.
                    removeControl()
                    overlay?.stopWaiting()
                    playOpening()
                } else if (!showFallback(session)) {
                    endUnavailableSwipe("تعذّر عرض زر السحب ولم تصل إشارة من النظام")
                    return
                }
                WakeReport.swipeListening(native)
            }
            else -> Unit
        }
        handler?.postDelayed(checkSwipe, minOf(150L, left))
    }

    private fun clearSwipe() {
        removeControl()
        controlEndpoint = null
        handler?.removeCallbacks(checkSwipe)
        pendingSwipe?.cancel()
        pendingSwipe = null
        overlay?.stopWaiting()
    }

    private fun waitForSwipe(verified: Long) {
        val user = Util.getUserId(this)
        val issued = SystemClock.elapsedRealtime()
        val session = SwipeSession(verified, issued, user)
        val scan = generation
        pendingSwipe = session
        WakeReport.status("تم التعرّف. جارٍ التحقّق من إتاحة السحب")
        val allowControl = smartPrefs().getBoolean(SwipeControl.KEY_ENABLED, true)
        if (capsuleOn && !overlayAdded) ensureOverlay()
        overlay?.prepareLock()
        fun current() = generation == scan && pendingSwipe === session &&
            session.state() != State.SYSTEM_OPEN && session.state() != State.UNAVAILABLE
        fun unavailable(reason: String) {
            session.unavailable()
            WakeReport.swipeUnavailable(reason)
        }
        val callback = object : android.os.ResultReceiver(handler) {
            override fun onReceiveResult(code: Int, data: android.os.Bundle?) {
                if (!current()) return
                val previousRoute = session.route()
                val previousEndpoint = controlEndpoint
                val controlStatus = data?.getInt(XposedConstants.EXTRA_CONTROL_STATUS, -1) ?: -1
                val currentProtocol = data?.getInt(XposedConstants.EXTRA_SWIPE_PROTOCOL) == XposedConstants.SWIPE_PROTOCOL
                when (code) {
                    XposedConstants.SWIPE_LISTENING -> {
                        controlEndpoint = null
                        session.listening(Route.KEYGUARD)
                    }
                    XposedConstants.SWIPE_CONTROL_ONLY -> {
                        @Suppress("DEPRECATION")
                        val channel = if (allowControl) runCatching {
                            data?.getParcelable<android.os.Messenger>(XposedConstants.EXTRA_SWIPE_CONTROL)
                        }.getOrNull() else null
                        if (channel != controlEndpoint) removeControl()
                        controlEndpoint = channel
                        if (channel == null) unavailable("تعذّر استقبال قناة زر السحب")
                        else {
                            if (previousRoute == Route.KEYGUARD && session.state() == State.READY) {
                                detachOverlay()
                                openingFinished = true
                            }
                            session.listening(Route.CONTROL)
                        }
                    }
                    XposedConstants.SWIPE_UNAVAILABLE -> unavailable(when {
                        !currentProtocol -> "لم تؤكّد الوحدة المحمّلة دعم الإصدار الجديد. حدّث الملفين وأعد التشغيل"
                        controlStatus == XposedConstants.CONTROL_OFF -> "لا توجد إشارة سحب من النظام وزر السحب معطّل"
                        controlStatus == XposedConstants.CONTROL_CONFLICT -> "رفضت الوحدة الطلب لاختلاف هوية التطبيق"
                        controlStatus == XposedConstants.CONTROL_UNKNOWN -> "تعذّر تأكيد هوية التطبيق لإنشاء زر السحب"
                        else -> "لا توجد قناة سحب فعّالة"
                    })
                    XposedConstants.SWIPE_OBSERVED -> session.observed(Route.KEYGUARD)
                    XposedConstants.SWIPE_CONTROL_OBSERVED -> if (controlEndpoint != null) {
                        session.observed(Route.CONTROL)
                    }
                    else -> return
                }
                refreshSwipe(previousRoute != session.route() || previousEndpoint != controlEndpoint)
            }
        }
        val response = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (!current()) return
                when (resultCode) {
                    Activity.RESULT_OK -> session.approve()
                    Activity.RESULT_FIRST_USER -> unavailable("رفضت الوحدة الطلب. راجع سياسة القفل وحالة الجهاز")
                    else -> unavailable("لم تردّ وحدة السحب. تحقّق من الإصدار وتفعيل الوحدة وأعد التشغيل")
                }
                refreshSwipe()
            }
        }
        try {
            val request = Intent(XposedConstants.ACTION_WAIT_FOR_SWIPE).apply {
                addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                setPackage("com.android.systemui")
                putExtra(XposedConstants.EXTRA_ISSUED, issued)
                putExtra(XposedConstants.EXTRA_VERIFIED, verified)
                putExtra(XposedConstants.EXTRA_USER, user)
                putExtra(XposedConstants.EXTRA_BYPASS_KEYGUARD, false)
                putExtra(XposedConstants.EXTRA_SWIPE_CONTROL, allowControl)
                putExtra(XposedConstants.EXTRA_CONTROL_UID, android.os.Process.myUid())
                putExtra(XposedConstants.EXTRA_SWIPE_CALLBACK, callback.forSystemUi())
            }
            if (Build.VERSION.SDK_INT >= 34 && allowControl) {
                // Scope the platform-supplied identity to the existing permission-protected
                // SystemUI request. Never derive a Messenger UID from intent extras alone.
                val options = android.app.BroadcastOptions.makeBasic().setShareIdentityEnabled(true)
                sendOrderedBroadcast(request, null, options.toBundle(), response, handler,
                    Activity.RESULT_CANCELED, null, null)
            } else {
                sendOrderedBroadcast(request, null, response, handler, Activity.RESULT_CANCELED, null, null)
            }
        } catch (_: SecurityException) {
            unavailable("رفض أندرويد إذن انتظار السحب")
        } catch (_: RuntimeException) {
            unavailable("تعذّر إرسال طلب السحب إلى واجهة النظام")
        }
        refreshSwipe()
    }

    private fun requestDismissal(verified: Long, afterSwipe: Boolean = false) {
        val issued = SystemClock.elapsedRealtime()
        val valid = if (afterSwipe) SwipeWindow.remaining(verified, issued) > 0L
            else UnlockPolicy.fresh(verified, issued, issued, 0L)
        if (!lockedAndAwake() || !policyAllowsScan() || !valid || afterSwipe == prefs.bypassKeyguard) {
            WakeReport.status("انتهت صلاحية الطلب أو تغيّرت حالة القفل")
            forceImmediateCleanup()
            return
        }
        val unlockAnimation = when (prefs.unlockAnimation) {
            "mode_wake_and_unlock" -> XposedConstants.MODE_WAKE_AND_UNLOCK
            "mode_wake_and_unlock_pulsing" -> XposedConstants.MODE_WAKE_AND_UNLOCK_PULSING
            else -> XposedConstants.MODE_UNLOCK_FADING
        }
        val scan = generation
        val action = if (afterSwipe) XposedConstants.ACTION_CONFIRM_SWIPE else XposedConstants.ACTION_UNLOCK_DEVICE
        val request = Intent(action).apply {
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            setPackage("com.android.systemui")
            putExtra(XposedConstants.EXTRA_ISSUED, issued)
            putExtra(XposedConstants.EXTRA_VERIFIED, verified)
            putExtra(XposedConstants.EXTRA_USER, Util.getUserId(this@LockscreenFaceAuthService))
            putExtra(XposedConstants.EXTRA_UNLOCK_MODE, unlockAnimation)
            putExtra(XposedConstants.EXTRA_BYPASS_KEYGUARD, true)
        }
        WakeReport.requested(issued)
        WakeReport.status("في انتظار تأكيد النظام")
        val attempt = Dismissal(issued)
        pendingDismissal = attempt
        handler?.postDelayed(responseTimeout, 2000L)
        val response = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (!showingSuccess || scan != generation || pendingDismissal !== attempt) return
                if (resultCode == android.app.Activity.RESULT_OK) {
                    val now = SystemClock.elapsedRealtime()
                    if (attempt.beginTransition(now, power?.isInteractive == true)) {
                        WakeReport.accepted(now)
                        playOpening()
                    }
                    handler?.removeCallbacks(checkDismissal)
                    checkDismissal.run()
                } else {
                    WakeReport.status("لم تُجز وحدة النظام الفتح. تحقّق من تفعيل الوحدة وقيود القفل")
                    cancelDismissal()
                    hide(animated = true)
                }
            }
        }
        try {
            sendOrderedBroadcast(request, null, response, handler, android.app.Activity.RESULT_CANCELED, null, null)
        } catch (e: SecurityException) {
            cancelDismissal()
            WakeReport.status("رفض النظام إرسال طلب الفتح")
            hide(animated = true)
        }
    }

    private fun cancelDismissal() {
        pendingDismissal?.cancel()
        pendingDismissal = null
        handler?.removeCallbacks(responseTimeout)
        handler?.removeCallbacks(checkDismissal)
    }

    private fun confirmIfUnlocked(unlocked: Boolean) {
        val attempt = pendingDismissal ?: return
        handler?.removeCallbacks(checkDismissal)
        when (attempt.check(SystemClock.elapsedRealtime(), power?.isInteractive == true, !unlocked)) {
            Dismissal.Outcome.WAIT -> handler?.postDelayed(checkDismissal, 32L)
            Dismissal.Outcome.CONFIRMED -> {
                cancelDismissal()
                WakeReport.dismissed()
                if (openingFinished) removeOverlay()
                playConfirmation()
                rememberPresent()
            }
            Dismissal.Outcome.EXPIRED -> responseTimeout.run()
            else -> Unit
        }
    }

    // The native swipe can arrive during the animation or after it retracts.
    // Neither the swipe nor an independent system unlock should replay it.
    private fun playOpening() {
        if (openingFinished) return
        val view = overlay
        if (capsuleOn && overlayAdded && view != null) {
            view.playOpening({ WakeReport.openDrawn() }) {
                if (overlay === view) {
                    openingFinished = true
                    if (pendingSwipe != null) detachOverlay()
                    else if (pendingDismissal == null) removeOverlay()
                }
            }
        } else openingFinished = true
    }

    private fun playConfirmation() {
        val sp = smartPrefs()
        val chimeType = sp.getString(SmartFaceEngine.KEY_UNLOCK_CHIME_TYPE, "apple_glass") ?: "apple_glass"
        if (chimeType != "none") {
            ChimePlayer.play(chimeType)
        }
        if (sp.getBoolean(SmartFaceEngine.KEY_HAPTICS, true)) {
            vibrateSuccess()
        }
    }

    private fun vibrateSuccess() {
        try {
            val vibrator = getSystemService<Vibrator>() ?: return
            if (!vibrator.hasVibrator()) return
            vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
        } catch (e: Exception) {
        }
    }

    companion object {
        private var attached: java.lang.ref.WeakReference<LockscreenFaceAuthService>? = null
        internal fun awaitingCredential() = attached?.get()?.takeIf {
            Build.VERSION.SDK_INT >= 35 && it.needsCredential()
        }
        private const val INTERVAL_BOOT = "lock_interval_boot"
        private const val LOCKED_AT = "lock_interval_start"
        private const val OFF_AT = "lock_pending_screen_off"
        private const val PRESENT_BOOT = "last_present_boot"
        private val TAG = LockscreenFaceAuthService::class.simpleName
    }
}
