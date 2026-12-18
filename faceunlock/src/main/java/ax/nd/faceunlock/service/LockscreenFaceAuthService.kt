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
    SmartFaceEngine.VerificationFeedbackListener {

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
        getSystemService<android.os.PowerManager>()?.isInteractive == true

    private fun finishFailure() {
        if (!active) return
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
        view?.playReject()
        clearLight()
        if (count >= prefs.getInt(SmartFaceEngine.KEY_MAX_FAILURES, 3).coerceIn(1, 5)) {
            android.widget.Toast.makeText(this, "توقف المسح • افتح الجهاز بالطريقة المعتادة", android.widget.Toast.LENGTH_SHORT).show()
        }
        handler?.postDelayed({ if (overlay === view && !active) hide(animated = true) }, 640L)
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
    private var booted = false
    private var swipeView: SwipePrompt? = null
    private var bootId = -1
    private val swipeTimeout = Runnable { if (swipeView != null) forceImmediateCleanup() }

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
            sp.getInt(PRESENT_BOOT, -1), sp.getLong(LAST_PRESENT, -1L), SystemClock.elapsedRealtime()) &&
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

        prefs.store.registerOnSharedPreferenceChangeListener(hookListener)
        bootId = android.provider.Settings.Global.getInt(contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)
        booted = getSystemService<android.os.UserManager>()?.isUserUnlocked == true
        if (booted) {
            if (smartPrefs().getInt(PRESENT_BOOT, -1) != bootId) rememberPresent()
            reconfigureUnlockHook()
        }
        setupUnlockReceiver()

        // تحضير النغمة المختارة مسبقاً: أول صوت فتح يُسمع فوراً
        val chime = smartPrefs().getString(SmartFaceEngine.KEY_UNLOCK_CHIME_TYPE, "apple_glass") ?: "apple_glass"
        ChimePlayer.prepare(chime)

    }

    private fun smartPrefs() = getSharedPreferences(SmartFaceEngine.PREFS_NAME, Context.MODE_PRIVATE)

    private fun setupUnlockReceiver() {
        val intentFilter = IntentFilter().apply {
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        unlockReceiver = object : BroadcastReceiver() {
            override fun onReceive(p0: Context?, p1: Intent?) {
                when (p1?.action) {
                    Intent.ACTION_USER_PRESENT -> {
                        rememberPresent()
                        if (swipeView != null) forceImmediateCleanup()
                        if (showingSuccess) return
                        if (!booted) {
                            booted = true
                            reconfigureUnlockHook()
                        }
                        forceImmediateCleanup()
                    }
                    Intent.ACTION_SCREEN_OFF -> {
                        forceImmediateCleanup()
                    }
                }
            }
        }
        registerReceiver(unlockReceiver, intentFilter)
    }

    private fun unregisterUnlockReceiver() {
        unlockReceiver?.let {
            unregisterReceiver(it)
            unlockReceiver = null
        }
    }

    private val hookListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (booted && key == ax.nd.faceunlock.pref.PrefKeys.EARLY_UNLOCK_HOOK) reconfigureUnlockHook()
    }

    private fun reconfigureUnlockHook() {
        unregisterLockStateReceiver()
        if (prefs.earlyUnlockHook) registerEarlyUnlockReceiver() else registerNormalReceiver()
    }

    private fun registerNormalReceiver() {
        val intentFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        lockStateReceiver = object : BroadcastReceiver() {
            override fun onReceive(p0: Context?, p1: Intent?) {
                if (!showingSuccess) doubleCheckLockscreenState()
            }
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(lockStateReceiver, intentFilter, RECEIVER_EXPORTED)
        else registerReceiver(lockStateReceiver, intentFilter)
    }

    private fun registerEarlyUnlockReceiver() {
        val intentFilter = IntentFilter().apply {
            addAction(XposedConstants.ACTION_EARLY_UNLOCK)
        }
        lockStateReceiver = object : BroadcastReceiver() {
            override fun onReceive(p0: Context?, p1: Intent) {
                val mode = p1.getBooleanExtra(XposedConstants.EXTRA_EARLY_UNLOCK_MODE, false)
                if (showingSuccess) return
                if (mode) {
                    show()
                } else {
                    hide(animated = true)
                }
            }
        }
        // Only SystemUI can request an early scan.
        val permission = "android.permission.STATUS_BAR_SERVICE"
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(lockStateReceiver, intentFilter, permission, null, RECEIVER_EXPORTED)
        else registerReceiver(lockStateReceiver, intentFilter, permission, null)
    }

    private fun unregisterLockStateReceiver() {
        lockStateReceiver?.let {
            unregisterReceiver(it)
            lockStateReceiver = null
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterLockStateReceiver()
        unregisterUnlockReceiver()
        forceImmediateCleanup()
        prefs.store.unregisterOnSharedPreferenceChangeListener(hookListener)
    }

    private fun doubleCheckLockscreenState() {
        val mainDisplayOn = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.state == Display.STATE_ON
        if (mainDisplayOn && keyguardManager?.isKeyguardLocked == true) {
            show()
        } else {
            forceImmediateCleanup()
        }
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
        if (active || showingSuccess || !lockedAndAwake() || !policyAllowsScan()) return
        sawFace = false
        val scan = ++generation
        controller = FaceAuthServiceController(this, object : FaceAuthServiceCallbacks {
            override fun onAuthed() {
                if (scan != generation || !active) return
                if (lockedAndAwake() && policyAllowsScan()) completeScan() else forceImmediateCleanup()
            }
            override fun onError(errId: Int, message: String) {
                handler?.post {
                    if (scan == generation && active) {
                        if (errId == ax.nd.faceunlock.stub.biometrics.BiometricFaceConstants.FACE_ERROR_TIMEOUT) finishFailure()
                        else hide(animated = true)
                    }
                }
            }
        }, feedback = this)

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

        controller?.start()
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
            o.retract { removeOverlay() }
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

    private fun ensureOverlay() {
        if (overlayAdded) return
        try {
            val sp = smartPrefs()
            val edgeMode = sp.getString(SmartFaceEngine.KEY_CAMERA_EDGE, "auto") ?: "auto"
            val view = FaceUnlockOverlayView(this)
            view.configure(edgeMode, capsuleOn, getCurrentDisplayRotation(), fillStrength)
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
        showingSuccess = false
        if (!overlayAdded) return
        try {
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

    override fun onFrameStats(meanLuma: Float, faceLuma: Float) {
        val scan = generation
        handler?.post {
            if (scan != generation || !active || !nightLightOn || ambient.isLatched()) return@post
            val now = SystemClock.elapsedRealtime()
            ambient.onCameraFrame(now, meanLuma, faceLuma)
            if (ambient.update(now)) latchFillLight()
        }
    }

    override fun onScanningState(faceDetected: Boolean, confidence: Float) {
        val scan = generation
        handler?.post {
            if (scan != generation || !active) return@post
            if (faceDetected) sawFace = true
            if (overlayAdded) overlay?.setEngaged(faceDetected, confidence)
        }
    }

    override fun onVerifyRejected(reasonCode: Int) {
        val scan = generation
        handler?.post {
            if (scan == generation && active) finishFailure()
        }
    }

    // ───────────────────────── النتيجة ─────────────────────────

    private fun clearSwipe() {
        handler?.removeCallbacks(swipeTimeout)
        val view = swipeView ?: return
        swipeView = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private fun completeScan() {
        active = false
        showingSuccess = true
        sensorManager?.unregisterListener(this)
        clearLight()
        val verified = SystemClock.elapsedRealtime()
        if (prefs.bypassKeyguard) return requestDismissal(verified, false)

        val scan = generation
        val density = resources.displayMetrics.density
        val params = WindowManager.LayoutParams(
            (248 * density).toInt(), (60 * density).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (68 * density).toInt()
        }
        val prompt = SwipePrompt(this) {
            if (scan == generation && showingSuccess && swipeView != null) {
                clearSwipe()
                requestDismissal(verified, true)
            }
        }
        swipeView = prompt
        try {
            checkNotNull(windowManager).addView(prompt, params)
            handler?.postDelayed(swipeTimeout, UnlockPolicy.SWIPE_MS)
        } catch (e: Exception) {
            Log.w(TAG, "Could not display swipe confirmation", e)
            forceImmediateCleanup()
        }
    }

    private fun requestDismissal(verified: Long, swipe: Boolean) {
        val issued = SystemClock.elapsedRealtime()
        if (!lockedAndAwake() || !policyAllowsScan() || !UnlockPolicy.fresh(verified, issued, issued, 0L, swipe)) {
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
        val timeout = Runnable {
            if (showingSuccess && scan == generation) removeOverlay()
        }
        handler?.postDelayed(timeout, 2000)
        sendOrderedBroadcast(request, null, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                handler?.removeCallbacks(timeout)
                if (!showingSuccess || scan != generation) return
                if (resultCode == android.app.Activity.RESULT_OK) {
                    // An IPC acknowledgement is not proof that Keyguard actually went away.
                    awaitDismissal(scan, issued + 2000L)
                } else {
                    removeOverlay()
                    android.widget.Toast.makeText(context, "استخدم قفل الجهاز • لم يؤكد النظام طلب الفتح", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }, handler, android.app.Activity.RESULT_CANCELED, null, null)
    }

    private fun awaitDismissal(scan: Int, deadline: Long) {
        if (!showingSuccess || generation != scan) return
        if (keyguardManager?.isDeviceLocked == false && keyguardManager?.isKeyguardLocked == false) {
            rememberPresent()
            playConfirmation()
        } else if (SystemClock.elapsedRealtime() < deadline) {
            handler?.postDelayed({ awaitDismissal(scan, deadline) }, 40L)
        } else {
            forceImmediateCleanup()
            android.widget.Toast.makeText(this, "الجهاز ما زال مقفلًا. استخدم رمز القفل", android.widget.Toast.LENGTH_SHORT).show()
        }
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

        val view = overlay
        if (overlayAdded && view != null) view.playSuccess { removeOverlay() }
        else removeOverlay()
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
