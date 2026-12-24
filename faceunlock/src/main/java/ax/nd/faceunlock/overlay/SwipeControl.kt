package ax.nd.faceunlock.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.TextView

/** Small, labelled Astra control. No window outside this view receives touches on our behalf. */
class SwipeControl(context: Context, private val confirm: () -> Unit) : TextView(context) {
    companion object { const val KEY_ENABLED = "show_swipe_control" }
    private val gesture = UpwardGesture()
    private val density = resources.displayMetrics.density
    private var sent = false

    init {
        text = "اسحب لأعلى للفتح"
        contentDescription = "Astra، اسحب لأعلى للفتح"
        textSize = 15f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textDirection = View.TEXT_DIRECTION_RTL
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setPadding((22 * density).toInt(), 0, (22 * density).toInt(), 0)
        minHeight = (50 * density).toInt()
        filterTouchesWhenObscured = true
        background = GradientDrawable().apply {
            setColor(0xff203957.toInt())
            setStroke(density.toInt().coerceAtLeast(1), 0xff739abc.toInt())
            cornerRadius = density * 25
        }
    }

    override fun onFilterTouchEventForSecurity(event: MotionEvent): Boolean {
        val safe = super.onFilterTouchEventForSecurity(event) &&
            event.flags and MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED == 0
        if (!safe) reset()
        return safe
    }

    private fun reset() {
        gesture.cancel()
        scaleX = 1f
        scaleY = 1f
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (sent || !isShown || !isAttachedToWindow || windowVisibility != VISIBLE ||
            !e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) || e.pointerCount != 1) {
            reset()
            return false
        }
        val x = e.rawX / density
        val y = e.rawY / density
        val id = e.getPointerId(0)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (e.x !in 0f..width.toFloat() || e.y !in 0f..height.toFloat()) return false
                scaleX = .97f
                scaleY = .97f
                return gesture.begin(id, e.eventTime, x, y)
            }
            MotionEvent.ACTION_MOVE -> gesture.update(id, e.eventTime, x, y, false)
            MotionEvent.ACTION_UP -> {
                val matched = gesture.update(id, e.eventTime, x, y, true)
                reset()
                if (matched) {
                    sent = true
                    post { if (isAttachedToWindow && isShown) confirm() }
                }
            }
            else -> reset()
        }
        return true
    }

    override fun onDetachedFromWindow() {
        reset()
        super.onDetachedFromWindow()
    }
}
