package ax.nd.faceunlock.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import ax.nd.universalauth.xposed.common.UnlockPolicy

/** A narrow edge affordance. Leave navigation, notifications and the system lock icon alone. */
class SwipePrompt(
    context: Context,
    private val verifiedAt: Long,
    private val confirm: () -> Unit
) : View(context) {
    private val density = resources.displayMetrics.density
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private var originX = 0f
    private var originY = 0f
    private var pointer = -1
    private var confirmed = false

    init {
        contentDescription = "تم التعرّف. اسحب لأعلى من أسفل الشاشة خلال خمس ثوانٍ"
        filterTouchesWhenObscured = true
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w <= 0) return
        glow.shader = LinearGradient(0f, 0f, w.toFloat(), 0f,
            intArrayOf(0x00ffffff, 0xcdffffff.toInt(), 0x00ffffff), null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val remaining = UnlockPolicy.remainingSwipeMs(verifiedAt, SystemClock.elapsedRealtime())
        if (remaining <= 0 || confirmed) return
        // Keep a visible touch target without drawing over the system's padlock.
        val y = height - 5f * density
        canvas.drawRect(0f, y, width.toFloat(), y + 1.5f * density, glow)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (confirmed || UnlockPolicy.remainingSwipeMs(verifiedAt, SystemClock.elapsedRealtime()) == 0L)
            return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            pointer = event.getPointerId(0)
            originX = event.rawX
            originY = event.rawY
            return true
        }
        if (event.pointerCount == 1 && event.getPointerId(0) == pointer &&
            (event.actionMasked == MotionEvent.ACTION_MOVE || event.actionMasked == MotionEvent.ACTION_UP)) {
            val rise = (originY - event.rawY) / density
            val dx = (event.rawX - originX) / density
            if (UnlockPolicy.upwardSwipe(rise, dx, event.eventTime - event.downTime)) {
                confirmed = true
                post { confirm() }
                return true
            }
            if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                animate().cancel()
                translationY = -rise.coerceIn(0f, 64f) * density * .30f
                return true
            }
        }
        pointer = -1
        animate().translationY(0f).setDuration(110).start()
        return true
    }
}
