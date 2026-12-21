package ax.nd.faceunlock.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import ax.nd.universalauth.xposed.common.UnlockPolicy

/** A small, visible swipe target above navigation. No banners or lock-screen event monitoring. */
class SwipePrompt(context: Context, private val confirm: () -> Unit) : View(context) {
    private val density = resources.displayMetrics.density
    private val chevron = Path().apply {
        moveTo(-10f, 4f)
        lineTo(0f, -3f)
        lineTo(10f, 4f)
    }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private var downX = 0f
    private var downY = 0f
    private var pointer = -1
    private var confirmed = false

    init {
        contentDescription = "تم التعرّف. اسحب السهم لأعلى لإتمام الفتح"
        filterTouchesWhenObscured = true
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }

    override fun onDraw(canvas: Canvas) {
        canvas.translate(width * .5f, height * .5f)
        canvas.scale(density, density)
        stroke.color = 0x66000000
        stroke.strokeWidth = 4.5f
        canvas.drawPath(chevron, stroke)
        stroke.color = Color.WHITE
        stroke.strokeWidth = 2.5f
        canvas.drawPath(chevron, stroke)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        alpha = 0f
        translationY = 6f * density
        animate().alpha(1f).translationY(0f).setDuration(135).start()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (confirmed) return true
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            pointer = event.getPointerId(0)
            downX = event.rawX
            downY = event.rawY
            return true
        }
        val valid = event.pointerCount == 1 && event.getPointerId(0) == pointer
        if (valid && (event.actionMasked == MotionEvent.ACTION_MOVE || event.actionMasked == MotionEvent.ACTION_UP)) {
            val rise = (downY - event.rawY) / density
            val dx = (event.rawX - downX) / density
            if (UnlockPolicy.upwardSwipe(rise, dx, event.eventTime - event.downTime)) {
                confirmed = true
                // Do not remove a window during dispatch of its own touch event.
                post { confirm() }
                return true
            }
            if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                animate().cancel()
                alpha = 1f
                translationY = -rise.coerceIn(0f, 64f) * density * .40f
                return true
            }
        }
        pointer = -1
        animate().alpha(1f).translationY(0f).setDuration(130).start()
        return true
    }
}
