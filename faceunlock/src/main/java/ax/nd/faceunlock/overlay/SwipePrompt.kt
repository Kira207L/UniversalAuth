package ax.nd.faceunlock.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import ax.nd.universalauth.xposed.common.UnlockPolicy
import kotlin.math.max

/** Only this small strip receives gestures. The rest of keyguard stays owned by Android. */
class SwipePrompt(context: Context, private val confirm: () -> Unit) : TextView(context) {
    private val density = resources.displayMetrics.density
    private var downX = 0f
    private var downY = 0f
    private var pointer = -1

    init {
        text = "⌃   تم التعرّف • اسحب لأعلى"
        setTextColor(Color.WHITE)
        textSize = 16f
        gravity = Gravity.CENTER
        filterTouchesWhenObscured = true
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_ASSERTIVE
        background = GradientDrawable().apply {
            cornerRadius = 32f * density
            setColor(0xed101014.toInt())
            setStroke(max(1, density.toInt()), 0x55ffffff)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        alpha = 0f
        translationY = 12f * density
        animate().alpha(1f).translationY(0f).setDuration(210).setInterpolator(DecelerateInterpolator()).start()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            pointer = event.getPointerId(0)
            downX = event.rawX
            downY = event.rawY
            return true
        }
        val rise = (downY - event.rawY) / density
        if (event.actionMasked == MotionEvent.ACTION_CANCEL || event.pointerCount != 1 ||
            event.getPointerId(0) != pointer) {
            pointer = -1
        } else if (event.actionMasked == MotionEvent.ACTION_MOVE) {
            animate().cancel()
            alpha = 1f
            translationY = -rise.coerceIn(0f, 60f) * density * .18f
            return true
        } else if (event.actionMasked == MotionEvent.ACTION_UP) {
            pointer = -1
            if (UnlockPolicy.upwardSwipe(rise, (event.rawX - downX) / density, event.eventTime - event.downTime)) {
                confirm()
                return true
            }
        }
        animate().translationY(0f).setDuration(130).start()
        return true
    }
}
