package ax.nd.faceunlock.service

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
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
import android.view.Choreographer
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
import ax.nd.faceunlock.pref.Prefs
import ax.nd.faceunlock.util.Util
import ax.nd.faceunlock.overlay.SwipePrompt
import ax.nd.faceunlock.overlay.CapsuleGeometry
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
    private var wakeReported = false
    private var lastDisplayState = Display.STATE_UNKNOWN
    private val power by lazy { getSystemService<android.os.PowerManager>() }
    private val probeWake = Runnable { checkWake() }
    private var swipeView: SwipePrompt? = null
    private var pendingDismissal: Dismissal? = null
    private val checkDismissal = Choreographer.FrameCallback { confirmIfUnlocked() }
    private val responseTimeout = Runnable {
        if (pendingDismissal != null) {
            WakeReport.status("لم يؤكد النظام فتح الجهاز ضمن المهلة")
            cancelDismissal()
            hide(animated = true)
        }
    }
    private var bootId = -1
    // A native authenticator may unlock without dismissing Keyguard or
    // broadcasting USER_PRESENT immediately. Yield to the system's own swipe.
    private val checkSwipeLock = object : Runnable {
        override fun run() {
            if (swipeView == null) return
            if (!lockedAndAwake()) {
                WakeReport.status("تغيّرت حالة القفل أثناء انتظار السحب")
                forceImmediateCleanup()
            } else handler?.postDelayed(this, 150L)
        }
    }
    private val swipeTimeout = Runnable {
        if (swipeView != null) {
            WakeReport.status("انتهت مهلة السحب")
            clearSwipe()
            hide(animated = true)
        }
    }

    private fun rememberPresent() {
        if (keyguardManager?.isDeviceLocked != false ||
            getSystemService<android.os.UserManager>()?.isUserUnlocked != true) return
        smartPrefs().edit().putLong(LAST_PRESENT, SystemClock.elapsedRealtime())
            .putInt(PRESENT_BOOT, bootId).remove(SmartFaceEngine.KEY_FAILED_SCANS).apply()
    }

    private fun policyAllowsScan(): Boolean {
        val sp = smartPrefs()
        return UnlockPolicy.canScan(keyguardManager?.isDeviceSecure == true,
            getSystemService<android.os.UserManager>()?.isUserUnlocked == true, bootId,
            sp.getInt(PRESENT_BOOT, -1), sp.getLong(LAST_PRESENT, -1L), SystemClock.elapsedRealtime(), prefs.requireFirstUnlock) &&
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
        if (smartPrefs().getInt(PRESENT_BOOT, -1) != bootId && keyguardManager?.isKeyguardLocked == false) {
            rememberPresent()
        }

        // تحضير النغمة المختارة مسبقاً: أول صوت فتح يُسمع فوراً
        val chime = smartPrefs().getString(SmartFaceEngine.KEY_UNLOCK_CHIME_TYPE, "apple_glass") ?: "apple_glass"
        ChimePlayer.prepare(chime)

    }

    private fun smartPrefs() = getSharedPreferences(SmartFaceEngine.PREFS_NAME, Context.MODE_PRIVATE)

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (connected) return
        connected = true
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
            confirmIfUnlocked()
            // USER_PRESENT may precede the ordered reply.
            if (pendingDismissal != null) rememberPresent()
        } else {
            rememberPresent()
            if (swipeView != null) WakeReport.status("فتح النظام الجهاز أثناء انتظار السحب")
            if (swipeView != null || !showingSuccess) forceImmediateCleanup()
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
    }

    private fun sleep() {
        handler?.removeCallbacks(probeWake)
        cycle.sleep()
        wakeReported = false
        if (active || swipeView != null) WakeReport.status("أُلغي المسح عند إطفاء الشاشة")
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
        displayManager?.unregisterDisplayListener(this)
        unlockReceiver?.let { unregisterReceiver(it) }
        lockStateReceiver?.let { unregisterReceiver(it) }
        unlockReceiver = null
        lockStateReceiver = null
        sleep()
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
                if (lockedAndAwake() && policyAllowsScan() && UnlockPolicy.fresh(verifiedAt, now, now, 0L, false)) {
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
        clearSwipe()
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
            (Build.DEVICE.startsWith("gta4l") || Build.MODEL.startsWith("SM-T505") || Build.MODEL.startsWith("SM-T500"))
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
            val view = FaceUnlockOverlayView(this)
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
        cancelDismissal()
        clearSwipe()
        showingSuccess = false
        if (!overlayAdded) return
        try {
            overlay?.let { WakeReport.frameGap(it.largestGapNanos) }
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

    private fun clearSwipe() {
        handler?.removeCallbacks(swipeTimeout)
        handler?.removeCallbacks(checkSwipeLock)
        val view = swipeView ?: return
        swipeView = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private fun completeScan(verified: Long) {
        active = false
        showingSuccess = true
        sensorManager?.unregisterListener(this)
        clearLight()
        val immediate = prefs.bypassKeyguard
        overlay?.prepareLock(if (immediate) 0L else verified)
        if (immediate) return requestDismissal(verified, false)

        val scan = generation
        val density = resources.displayMetrics.density
        val params = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * .76f).toInt(),
            (68 * density).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = 0
        }
        WakeReport.status("في انتظار سحبة لأعلى من أسفل الشاشة")
        val prompt = SwipePrompt(this, verified) {
            if (scan == generation && showingSuccess && swipeView != null) {
                clearSwipe()
                requestDismissal(verified, true)
            }
        }
        swipeView = prompt
        try {
            checkNotNull(windowManager).addView(prompt, params)
            handler?.postDelayed(checkSwipeLock, 150L)
            handler?.postDelayed(swipeTimeout, UnlockPolicy.remainingSwipeMs(verified, SystemClock.elapsedRealtime()))
        } catch (e: Exception) {
            WakeReport.status("تعذّر تهيئة السحب")
            Log.w(TAG, "Could not display swipe confirmation", e)
            forceImmediateCleanup()
        }
    }

    private fun requestDismissal(verified: Long, swipe: Boolean) {
        val issued = SystemClock.elapsedRealtime()
        if (!lockedAndAwake() || !policyAllowsScan() || !UnlockPolicy.fresh(verified, issued, issued, 0L, swipe)) {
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
        val request = Intent(XposedConstants.ACTION_UNLOCK_DEVICE).apply {
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            setPackage("com.android.systemui")
            putExtra(XposedConstants.EXTRA_ISSUED, issued)
            putExtra(XposedConstants.EXTRA_VERIFIED, verified)
            putExtra(XposedConstants.EXTRA_SWIPE, swipe)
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
                    attempt.acknowledge()
                    confirmIfUnlocked()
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
        Choreographer.getInstance().removeFrameCallback(checkDismissal)
    }

    private fun confirmIfUnlocked() {
        val attempt = pendingDismissal ?: return
        val choreographer = Choreographer.getInstance()
        choreographer.removeFrameCallback(checkDismissal)
        when (attempt.check(SystemClock.elapsedRealtime(), power?.isInteractive == true,
                keyguardManager?.isDeviceLocked != false)) {
            Dismissal.Outcome.WAIT -> choreographer.postFrameCallback(checkDismissal)
            Dismissal.Outcome.CONFIRMED -> {
                cancelDismissal()
                WakeReport.dismissed()
                // Start the motion before audio setup, preference writes or Keyguard's exit animation.
                playConfirmation()
                rememberPresent()
            }
            Dismissal.Outcome.EXPIRED -> responseTimeout.run()
            else -> Unit
        }
    }

    private fun playConfirmation() {
        val view = overlay
        if (capsuleOn && overlayAdded && view != null) {
            view.playSuccess({ WakeReport.openDrawn() }) { if (overlay === view) removeOverlay() }
        } else removeOverlay()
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
        private const val LAST_PRESENT = "last_present_ms"
        private const val PRESENT_BOOT = "last_present_boot"
        private val TAG = LockscreenFaceAuthService::class.simpleName
    }
}
