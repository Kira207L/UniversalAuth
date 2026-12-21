package ax.nd.faceunlock

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.camera.view.PreviewView
import ax.nd.faceunlock.backend.SmartFaceEngine
import ax.nd.faceunlock.overlay.EnrollRingView
import ax.nd.faceunlock.service.FaceAuthServiceCallbacks
import ax.nd.faceunlock.service.FaceAuthServiceController
import ax.nd.faceunlock.util.Util

/** The viewfinder and analyzer are bound together for exactly one visible attempt. */
class FaceEnrollActivity : Activity(), FaceAuthServiceCallbacks {
    private lateinit var scan: FaceAuthServiceController
    private lateinit var preview: PreviewView
    private lateinit var ring: EnrollRingView
    private lateinit var hint: TextView
    private lateinit var counter: TextView
    private lateinit var retry: TextView
    private lateinit var stage: FrameLayout
    private var complete = false
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun label(value: String, size: Float, ink: Int) = TextView(this).apply {
        text = value
        textSize = size
        gravity = Gravity.CENTER
        setTextColor(ink)
        setPadding(dp(10), dp(5), dp(10), dp(5))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val dark = Util.isNightModeEnabled(this)
        val ink = if (dark) Color.WHITE else Color.BLACK
        val blue = if (dark) 0xff64b5ff.toInt() else 0xff005ebe.toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER
            setBackgroundColor(if (dark) Color.BLACK else 0xfff5f5f7.toInt())
            setPadding(dp(14), dp(36), dp(14), dp(30))
        }
        stage = FrameLayout(this)
        root.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))
        preview = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xff19191c.toInt())
            }
            clipToOutline = true
        }
        ring = EnrollRingView(this, dark)
        stage.addView(preview, FrameLayout.LayoutParams(1, 1, Gravity.CENTER))
        stage.addView(ring, FrameLayout.LayoutParams(1, 1, Gravity.CENTER))
        stage.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val size = minOf(stage.width, stage.height, dp(540))
            if (size > dp(36) && ring.layoutParams.width != size) {
                ring.layoutParams = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
                val inner = size - dp(32)
                preview.layoutParams = FrameLayout.LayoutParams(inner, inner, Gravity.CENTER)
            }
        }
        hint = label("", 19f, ink).apply {
            minLines = 2
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        counter = label("", 15f, blue)
        root.addView(hint, -1, -2)
        root.addView(counter, -1, -2)
        val actions = LinearLayout(this).apply { gravity = Gravity.CENTER }
        retry = label("إعادة المحاولة", 17f, Color.WHITE).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(25).toFloat()
                setColor(0xff0065d6.toInt())
            }
            setOnClickListener { begin() }
        }
        actions.addView(retry, dp(160), dp(50))
        actions.addView(label("إلغاء", 17f, ink).apply { setOnClickListener { finish() } }, dp(90), dp(50))
        root.addView(actions, -1, dp(64))
        setContentView(root)
        scan = FaceAuthServiceController(this, this, preview)
    }

    override fun onResume() {
        super.onResume()
        if (complete) finish() else begin()
    }

    override fun onPause() {
        scan.stop()
        super.onPause()
    }

    private fun begin() {
        retry.visibility = View.GONE
        preview.visibility = View.VISIBLE
        ring.update(0, -1, 0f, false)
        hint.text = "جارٍ تشغيل الكاميرا…"
        counter.text = "انظر إلى الشاشة كعادتك"
        scan.start()
    }

    override fun onEnrollmentFrame() {
        val mask = SmartFaceEngine.currentEnrollMask
        ring.update(mask, SmartFaceEngine.currentEnrollTarget, SmartFaceEngine.currentEnrollProgress, false)
        val message = SmartFaceEngine.currentEnrollHint
        if (hint.text != message) hint.text = message
        counter.text = if (SmartFaceEngine.currentEnrollTarget < 0) "تحديد وضعك الطبيعي"
            else "اكتمل ${Integer.bitCount(mask)} من ٤ • يمكنك البدء بأي اتجاه"
    }

    override fun onAuthed(verifiedAt: Long) {
        complete = true
        setResult(RESULT_OK)
        ring.update(15, -1, 1f, false)
        hint.text = "اكتمل إعداد الوجه"
        counter.text = "حُفظت البصمة على جهازك"
        hint.postDelayed({ finish() }, 650)
    }

    override fun onError(errId: Int, message: String) {
        preview.visibility = View.INVISIBLE
        ring.update(0, -1, 0f, true)
        hint.text = message
        counter.text = "لم تُحفظ هذه المحاولة"
        retry.visibility = View.VISIBLE
    }
}
