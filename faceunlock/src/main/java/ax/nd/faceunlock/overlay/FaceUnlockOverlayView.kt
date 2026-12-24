package ax.nd.faceunlock.overlay

import android.content.Context
import android.os.SystemClock
import ax.nd.universalauth.xposed.common.SwipeWindow
import android.view.MotionEvent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.Choreographer
import android.view.View
import android.view.WindowInsets
import kotlin.math.PI
import kotlin.math.sin

/**
 * طبقة واحدة تُرسَم فيها إضاءة الظلام ثم الكبسولة فوقها (ترتيب الرسم = ترتيب الطبقات).
 *
 * لماذا طبقة واحدة؟ في النسخة السابقة كانت لوحة الإضاءة والكبسولة نافذتين منفصلتين، ولوحة الإضاءة تُضاف
 * لاحقاً فتعلو الكبسولة وتغطيها (أبيض 85% فوق كبسولة سوداء). هنا لا يمكن أن يحدث ذلك أبداً.
 * ولأن النافذة واحدة لا يُعدَّل WindowManager أثناء الحركة، فتبقى الحركة سلسة على كل معدّلات التحديث.
 *
 * التصميم أحادي اللون (أبيض #FFFFFF على أسود #000000) وملتصق بحافة الكاميرا (-2px خلف الإطار)،
 * ويأخذ موضع فتحة الكاميرا من القطع (DisplayCutout) تلقائياً مع إمكانية التحديد اليدوي.
 *
 * يجب استدعاء كل الدوال العامة من خيط الواجهة.
 */
class FaceUnlockOverlayView(context: Context) : View(context) {

    private class PathAdapter : PathSink {
        val path = Path()
        override fun moveTo(x: Float, y: Float) {
            path.moveTo(x, y)
        }

        override fun lineTo(x: Float, y: Float) {
            path.lineTo(x, y)
        }

        override fun quadTo(cx: Float, cy: Float, x: Float, y: Float) {
            path.quadTo(cx, cy, x, y)
        }

        override fun cubicTo(c1x: Float, c1y: Float, c2x: Float, c2y: Float, x: Float, y: Float) {
            path.cubicTo(c1x, c1y, c2x, c2y, x, y)
        }

        override fun close() {
            path.close()
        }

        fun reset(): PathAdapter {
            path.rewind()
            return this
        }
    }

    private enum class Phase { IDLE, SCANNING, REJECT, SUCCESS, RETRACT }

    private class Event(val at: Float, val action: () -> Unit)

    private val density = resources.displayMetrics.density

    // ── النوابض (كلها مُطبَّعة 0..1) ──
    private val edgeMotion = BezelMotion()
    private val engage = Spring(0.28f, 1.0f, 0f)      // تشديد أقواس الوجه عند اكتشافه
    private val lockMorph = Spring(0.30f, 0.83f, 0f)   // وجه → قفل
    private val lift = Spring(0.26f, 0.66f, 0f)       // رفع ذراع القفل (ارتداد "نقرة" الإغلاق)
    private val swing = Spring(0.34f, 0.76f, 0f)      // تأرجح الفتح
    private val pulse = Spring(0.50f, 1.0f, 0f)       // نبضة النجاح
    private val fill = Spring(0.13f, 1.0f, 0f)        // إضاءة الشاشة
    private val glide = Spring(0.24f, 0.7f, 0f)       // انزلاق الرفض نحو الحافة

    // ── الحالة ──
    private var phase = Phase.IDLE
    private var retracting = false
    private var retractStartClock = 0f
    private var finishCallback: (() -> Unit)? = null
    private var capsuleEnabled = true
    private var edgeMode = "auto"
    private var surfaceRotation = 0
    private var compactEdge = -1
    private var cutoutRects: Array<IntArray> = emptyArray()
    private var anchor: CapsuleGeometry.Anchor? = null
    private var fillStrength = 0.9f

    private var waitingSince = 0L
    private var onOpenDrawn: (() -> Unit)? = null
    private var clock = 0f
    private val events = ArrayList<Event>()
    private var sweepPhase = 0f
    private var blinkT = -1f
    private var blinkCountdown = 1.2f

    // ── الأدوات (تُنشأ مرة واحدة: لا تخصيص ذاكرة أثناء الرسم) ──
    private val geo = CapsuleGeometry.Layout()
    private val pillSink = PathAdapter()
    private val bracketsSink = PathAdapter()
    private val eyesSink = PathAdapter()
    private val noseSink = PathAdapter()
    private val mouthSink = PathAdapter()
    private val shackleSink = PathAdapter()
    private val bodySink = PathAdapter()
    private val keyDotSink = PathAdapter()
    private val keyStemSink = PathAdapter()

    private val pillFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.FILL
    }
    private val glyphStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = GlyphPaths.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val glyphFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val keyholeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.FILL
    }
    private val keyholeStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = 0.075f
        strokeCap = Paint.Cap.ROUND
    }
    private val sweepShader = LinearGradient(
        0f, -0.42f, 0f, 0.42f,
        intArrayOf(0x00FFFFFF, -0x1, 0x00FFFFFF),
        floatArrayOf(0f, 0.5f, 1f),
        Shader.TileMode.CLAMP
    )
    private val sweepMatrix = Matrix()
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = GlyphPaths.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        shader = sweepShader
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 0.8f * density
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // ── حلقة الإطارات ──
    private var running = false
    private var lastFrameNanos = 0L
    var largestGapNanos = 0L
        private set
    var openingGapNanos = 0L
        private set
    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            // Avoid a frozen first frame and a large jump if the first camera bind
            // briefly blocks main. Integrate delayed events in display-sized steps.
            if (lastFrameNanos != 0L) {
                val gap = frameTimeNanos - lastFrameNanos
                largestGapNanos = maxOf(largestGapNanos, gap)
                if (phase == Phase.SUCCESS) openingGapNanos = maxOf(openingGapNanos, gap)
            }
            var elapsed = if (lastFrameNanos == 0L) 1f / 120f
            else ((frameTimeNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, .048f)
            lastFrameNanos = frameTimeNanos
            while (elapsed > 0f) {
                val dt = minOf(elapsed, 1f / 120f)
                stepAll(dt)
                elapsed -= dt
            }
            invalidate()

            val cb = takeFinishIfDone()
            if (cb != null) {
                running = false
                lastFrameNanos = 0L
                phase = Phase.IDLE
                cb.invoke()
                return
            }
            if (phase != Phase.IDLE) {
                Choreographer.getInstance().postFrameCallback(this)
            } else {
                running = false
                lastFrameNanos = 0L
            }
        }
    }

    // ───────────────────────── واجهة الاستخدام ─────────────────────────

    /** @param edgeMode auto | top | right | bottom | left */
    fun configure(edgeMode: String, capsuleEnabled: Boolean, surfaceRotation: Int, fillStrength: Float, compactEdge: Int = -1) {
        if (this.compactEdge != compactEdge) pointer = -1
        this.compactEdge = compactEdge
        this.edgeMode = edgeMode
        this.capsuleEnabled = capsuleEnabled
        this.surfaceRotation = surfaceRotation
        this.fillStrength = fillStrength.coerceIn(0.5f, 1f)
        recomputeAnchor()
        invalidate()
    }

    fun show() {
        if (phase == Phase.IDLE || phase == Phase.RETRACT) {
            retracting = false
            finishCallback = null
            phase = Phase.SCANNING
        }
        if (capsuleEnabled) edgeMotion.show()
        ensureRunning()
    }

    private val shake = Spring(.115f, .11f, 0f)
    private val stretch = Spring(.27f, .49f, 0f)
    private var blinkPrompt = false
    fun setEngaged(engaged: Boolean, confidence: Float) {
        if (engaged && confidence == .7f && !blinkPrompt) {
            blinkT = 0f
            stretch.kick(3f)
        }
        if (!engaged || confidence >= .7f) blinkPrompt = engaged && confidence == .7f
        engage.setTarget(if (engaged) 1f else 0f)
        ensureRunning()
    }

    fun setFillLight(on: Boolean) {
        fill.setTarget(if (on) 1f else 0f)
        ensureRunning()
    }

    /** رفض: قفل يرفع ذراعه 10% ثم ينغلق بنقرة، مع انزلاق خفيف نحو الحافة (مرة كل دورتي رفض). */
    fun playReject() {
        if (!capsuleEnabled || phase != Phase.SCANNING || retracting) return
        phase = Phase.REJECT
        schedule(.18f) {
            shake.kick(65f)
            stretch.kick(-7f)
        }
        lockMorph.setTarget(1f)
        lift.setTarget(0.10f)
        glide.setTarget(1f)
        schedule(0.26f) {
            lift.setTarget(0f)
            glide.setTarget(0f)
        }
        schedule(0.85f) { lockMorph.setTarget(0f) }
        schedule(1.25f) { if (phase == Phase.REJECT) phase = Phase.SCANNING }
        ensureRunning()
    }

    private var onSwipe: (() -> Unit)? = null
    private var pointer = -1
    private var downX = 0f
    private var downY = 0f

    // Only compact windows may receive touches. No raw input from the
    // lockscreen, navigation bar or full-screen fill-light surface.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = onSwipe ?: return false
        if (compactEdge < 0 || waitingSince <= 0L ||
            SwipeWindow.remaining(waitingSince, SystemClock.elapsedRealtime()) == 0L) return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            val horizontal = compactEdge == CapsuleGeometry.EDGE_TOP || compactEdge == CapsuleGeometry.EDGE_BOTTOM
            val along = if (horizontal) event.x - width * .5f else event.y - height * .5f
            val depth = when (compactEdge) {
                CapsuleGeometry.EDGE_TOP -> event.y
                CapsuleGeometry.EDGE_BOTTOM -> height - event.y
                CapsuleGeometry.EDGE_LEFT -> event.x
                else -> width - event.x
            }
            if (kotlin.math.abs(along) > 40f * density || depth > 32f * density) return false
            pointer = event.getPointerId(0)
            downX = event.rawX
            downY = event.rawY
            return true
        }
        if (event.pointerCount != 1 || pointer != event.getPointerId(0) ||
            event.actionMasked == MotionEvent.ACTION_CANCEL) {
            pointer = -1
            return false
        }
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            pointer = -1
            if (CapsuleSwipe.inward(compactEdge, (event.rawX - downX) / density,
                    (event.rawY - downY) / density, event.eventTime - event.downTime)) {
                post { if (onSwipe === action) action() }
            }
        }
        return true
    }

    fun stopWaiting() {
        pointer = -1
        onSwipe = null
        waitingSince = 0L
    }

    fun prepareLock(swipeStart: Long, swipe: () -> Unit) {
        if (phase != Phase.SCANNING || !capsuleEnabled || retracting) return
        waitingSince = swipeStart
        filterTouchesWhenObscured = true
        onSwipe = swipe
        engage.setTarget(0f)
        lockMorph.setTarget(1f)
        lockMorph.kick(3.2f)
        stretch.kick(-2f)
        ensureRunning()
    }

    /** نجاح: يتحول الوجه إلى قفل يُفتح بنبضة، ثم تعود الكبسولة إلى الكاميرا وتُستدعى onFinished. */
    fun playOpening(drawn: () -> Unit, onFinished: () -> Unit) {
        if (phase == Phase.SUCCESS || phase == Phase.RETRACT) return
        events.clear()
        stopWaiting()
        onOpenDrawn = drawn
        phase = Phase.SUCCESS
        glide.setTarget(0f)
        engage.setTarget(0f)
        fill.setTarget(0f)
        // Original spring curves. Direct mode goes from face to opening lock
        // in one movement, without pausing on a pre-formed padlock.
        if (lockMorph.target() != 1f) {
            lockMorph.setTarget(1f)
            lockMorph.kick(3.2f)
        }
        lift.setTarget(.41f)
        lift.kick(3f)
        swing.setTarget(1f)
        swing.kick(3.5f)
        pulse.setTarget(1f)
        stretch.kick(4f)
        schedule(.165f) {
            lift.setTarget(.26f)
            stretch.kick(-2f)
        }
        schedule(.32f) { retract(onFinished) }
        ensureRunning()
    }

    /** يُنهي العرض: تعود الكبسولة إلى فتحة الكاميرا (حرج بلا ارتداد) وتخبو الإضاءة، ثم onFinished. */
    fun retract(onFinished: () -> Unit) {
        if (retracting) return
        retracting = true
        stopWaiting()
        phase = Phase.RETRACT
        retractStartClock = clock
        edgeMotion.retract()
        fill.setTarget(0f)
        engage.setTarget(0f)
        finishCallback = onFinished
        ensureRunning()
    }

    fun stopAnimations() {
        onOpenDrawn = null
        stopWaiting()
        running = false
        lastFrameNanos = 0L
        events.clear()
        finishCallback = null
        try {
            Choreographer.getInstance().removeFrameCallback(frameCallback)
        } catch (e: Exception) {
        }
    }

    // ───────────────────────── الحركة ─────────────────────────

    private fun schedule(delaySec: Float, action: () -> Unit) {
        events.add(Event(clock + delaySec, action))
    }

    private fun ensureRunning() {
        if (running) return
        running = true
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun stepAll(dt: Float) {
        clock += dt

        var index = 0
        while (index < events.size) {
            if (events[index].at <= clock) events.removeAt(index).action() else index++
        }

        edgeMotion.step(dt)
        engage.step(dt)
        lockMorph.step(dt)
        lift.step(dt)
        swing.step(dt)
        pulse.step(dt)
        fill.step(dt)
        glide.step(dt)
        shake.step(dt)
        stretch.step(dt)

        sweepPhase = (sweepPhase + dt / 1.25f) % 1f

        // رمشة عفوية كل ~2.5 ثانية تُبقي الوجه "حيّاً"
        if (blinkT < 0f) {
            blinkCountdown -= dt
            if (blinkCountdown <= 0f) blinkT = 0f
        } else {
            blinkT += dt
            if (blinkT > 0.16f) {
                blinkT = -1f
                blinkCountdown = if (blinkPrompt) .78f else 1.8f + ((clock * 7.31f) % 1.6f)
            }
        }
    }

    /** يُرجع دالة الإنهاء إذا اكتمل الاختفاء (أو انتهت مهلة الأمان)، وإلا null. */
    private fun takeFinishIfDone(): (() -> Unit)? {
        if (!retracting) return null
        val cb = finishCallback ?: return null
        val settled = edgeMotion.hidden() && fill.get() < 0.02f
        val timedOut = (clock - retractStartClock) > 0.9f
        if (settled || timedOut) {
            finishCallback = null
            return cb
        }
        return null
    }


    // ───────────────────────── الإحداثيات والقطع ─────────────────────────

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        rootWindowInsets?.let { updateCutouts(it) }
        requestApplyInsets()
    }

    override fun onDetachedFromWindow() {
        stopAnimations()
        super.onDetachedFromWindow()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        updateCutouts(insets)
        return super.onApplyWindowInsets(insets)
    }

    private fun updateCutouts(insets: WindowInsets) {
        if (compactEdge >= 0) return
        val rects = insets.displayCutout?.boundingRects
        cutoutRects = if (rects == null) emptyArray() else Array(rects.size) { i ->
            val r = rects[i]
            intArrayOf(r.left, r.top, r.right, r.bottom)
        }
        recomputeAnchor()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0 || compactEdge >= 0) {
            recomputeAnchor()
            return
        }
        val maxDim = maxOf(w, h).toFloat()
        fillPaint.shader = RadialGradient(
            w * 0.5f, h * 0.42f, maxDim * 0.78f,
            intArrayOf(0xFFFFFCF6.toInt(), 0xFFFFF4E4.toInt(), 0xFFFFEBD0.toInt()),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP
        )
        recomputeAnchor()
    }

    private fun recomputeAnchor() {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) {
            anchor = null
            return
        }
        if (compactEdge >= 0) {
            anchor = CapsuleGeometry.centered(compactEdge, w, h)
            return
        }
        val natural = CapsuleGeometry.naturalEdge(android.os.Build.MODEL, android.os.Build.DEVICE, w, h, surfaceRotation)
        val edge = CapsuleGeometry.rotatedEdge(CapsuleGeometry.parseEdge(edgeMode, natural), surfaceRotation)
        val cutout = CapsuleGeometry.fromCutouts(cutoutRects, w, h)
        anchor = cutout?.takeIf { edgeMode == "auto" || it.edge == edge } ?: CapsuleGeometry.centered(edge, w, h)
    }

    // ───────────────────────── الرسم ─────────────────────────

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return

        // 1) إضاءة الظلام (أسفل)
        val fa = fill.get().coerceIn(0f, 1f)
        if (fa > 0.003f) {
            fillPaint.alpha = (255f * fa * fillStrength).toInt().coerceIn(0, 255)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fillPaint)
        }

        // 2) الكبسولة (أعلى دائماً)
        if (capsuleEnabled) drawCapsule(canvas)
    }

    private fun drawCapsule(canvas: Canvas) {
        val a = anchor ?: return
        val p = edgeMotion.depth()
        if (p <= 0.002f) return

        val remaining = if (waitingSince == 0L) 0f else
            SwipeWindow.remaining(waitingSince, SystemClock.elapsedRealtime()).toFloat() / SwipeWindow.DURATION_MS
        val wave = if (remaining > 0f) sin((1f - remaining) * 10f * PI).toFloat() else 0f
        val breath = sin(clock * 3.9f) * .012f + sin(clock * 6.3f) * .006f + wave * .045f
        val deformation = (breath + stretch.get() * .38f - glide.get() * .05f) * p
        CapsuleGeometry.layout(geo, p, edgeMotion.spread(), a.holeLen, a.holeDepth, density)
        geo.depth += deformation * 28f * density
        geo.glyphV += deformation * 14f * density
        geo.spread = (geo.spread - deformation * .33f + .025f * shake.get()).coerceIn(0f, 1f)

        canvas.save()
        val theta: Float
        when (a.edge) {
            CapsuleGeometry.EDGE_RIGHT -> {
                canvas.translate(width.toFloat(), a.along)
                canvas.rotate(90f)
                theta = 90f
            }
            CapsuleGeometry.EDGE_BOTTOM -> {
                canvas.translate(a.along, height.toFloat())
                canvas.rotate(180f)
                theta = 180f
            }
            CapsuleGeometry.EDGE_LEFT -> {
                canvas.translate(0f, a.along)
                canvas.rotate(-90f)
                theta = -90f
            }
            else -> {
                canvas.translate(a.along, 0f)
                theta = 0f
            }
        }

        pillSink.reset()
        CapsuleGeometry.pill(pillSink, geo, CapsuleGeometry.BEZEL_OVERLAP_PX)
        val pa = geo.pillAlpha.coerceIn(0f, 1f)
        pillFill.alpha = (255f * pa).toInt()
        canvas.drawPath(pillSink.path, pillFill)
        val contentAlpha = geo.contentAlpha.coerceIn(0f, 1f)
        if (contentAlpha > 0.01f) {
            val morph = lockMorph.get().coerceIn(0f, 1f)

            // الأيقونة (تُعاكَس دوران الحافة لتبقى قائمة)
            canvas.save()
            canvas.translate(geo.glyphU, geo.glyphV)
            canvas.rotate(-theta)
            canvas.translate(shake.get() * 4f * density, 0f)
            canvas.rotate(shake.get() * 10f + (1f - morph) * sin(clock * 2.6f) * 3f)
            val radius = geo.glyphR * (1f + stretch.get() * .35f + morph * .17f + wave * .055f)
            canvas.scale(radius, radius)
            drawFaceGlyph(canvas, contentAlpha * (1f - morph), morph)
            drawLockGlyph(canvas, contentAlpha * morph, morph)
            canvas.restore()

            if (remaining > 0f) {
                val r = geo.glyphR * 1.23f
                ringPaint.alpha = (contentAlpha * (178f + 44f * wave)).toInt().coerceIn(0, 255)
                canvas.drawArc(geo.glyphU - r, geo.glyphV - r, geo.glyphU + r, geo.glyphV + r,
                    -90f - theta, 360f * remaining, false, ringPaint)
            }
            if (phase == Phase.SUCCESS && swing.get() > 0f && morph > .01f) {
                onOpenDrawn?.invoke()
                onOpenDrawn = null
            }

            // نبضة النجاح: حلقة تتسع وتخبو حول الرمز
            val pv = pulse.get()
            if (pv > 0.01f && pv < 0.995f) {
                ringPaint.alpha = (255f * 0.38f * (1f - pv)).toInt().coerceIn(0, 255)
                canvas.drawCircle(geo.glyphU, geo.glyphV, geo.glyphR * (1.03f + .40f * pv), ringPaint)
            }
        }
        canvas.restore()
    }

    private fun drawFaceGlyph(canvas: Canvas, alpha: Float, morph: Float) {
        if (alpha <= 0.01f) return
        val inset = 0.02f + 0.12f * engage.get().coerceIn(0f, 1f)
        val blink = if (blinkT < 0f) 0f else sin(PI * blinkT / 0.16f).toFloat()

        bracketsSink.reset()
        GlyphPaths.morphFrame(bracketsSink, inset, morph)
        eyesSink.reset()
        GlyphPaths.eyes(eyesSink, blink)
        noseSink.reset()
        GlyphPaths.nose(noseSink)
        mouthSink.reset()
        GlyphPaths.mouth(mouthSink)

        canvas.save()
        val sc = 1f - 0.06f * morph
        canvas.scale(sc, sc)

        glyphStroke.alpha = (255f * alpha * 0.66f).toInt().coerceIn(0, 255)
        canvas.drawPath(bracketsSink.path, glyphStroke)
        val gaze = sin(clock * 3.1f + sin(clock * 2f)) * .11f * (1f - engage.get())
        canvas.save()
        canvas.translate(gaze, -.04f * engage.get())
        canvas.drawPath(eyesSink.path, glyphStroke)
        canvas.restore()
        canvas.drawPath(noseSink.path, glyphStroke)
        canvas.drawPath(mouthSink.path, glyphStroke)

        // شريط المسح: إبراز متدرّج يمرّ فوق الملامح (shader + مصفوفة محلية، بلا تخصيص ذاكرة)
        val sweepY = (sin(sweepPhase * 2f * PI) * 0.8).toFloat()
        sweepMatrix.setTranslate(0f, sweepY)
        sweepShader.setLocalMatrix(sweepMatrix)
        highlightPaint.alpha = (255f * alpha).toInt().coerceIn(0, 255)
        canvas.drawPath(bracketsSink.path, highlightPaint)
        canvas.save()
        canvas.translate(gaze, -.04f * engage.get())
        canvas.drawPath(eyesSink.path, highlightPaint)
        canvas.restore()
        canvas.drawPath(noseSink.path, highlightPaint)
        canvas.drawPath(mouthSink.path, highlightPaint)
        canvas.restore()
    }

    private fun drawLockGlyph(canvas: Canvas, alpha: Float, morph: Float) {
        if (alpha <= 0.01f) return
        val openAmt = swing.get()
        shackleSink.reset()
        GlyphPaths.lockShackle(shackleSink, lift.get(), 168f * openAmt)
        bodySink.reset()
        GlyphPaths.lockBody(bodySink)
        keyDotSink.reset()
        GlyphPaths.keyholeDot(keyDotSink)
        keyStemSink.reset()
        GlyphPaths.keyholeStem(keyStemSink)

        canvas.save()
        val sc = 0.8f + 0.2f * morph
        canvas.translate(.15f * openAmt, .13f * lift.get())
        canvas.rotate(-3f * swing.velocity().coerceIn(-1f, 1f))
        canvas.scale(sc, sc)
        val a255 = (255f * alpha).toInt().coerceIn(0, 255)
        glyphStroke.alpha = a255
        glyphFill.alpha = a255
        canvas.drawPath(shackleSink.path, glyphStroke)
        canvas.drawPath(bodySink.path, glyphFill)
        keyholeFill.alpha = a255
        keyholeStroke.alpha = a255
        canvas.drawPath(keyDotSink.path, keyholeFill)
        canvas.drawPath(keyStemSink.path, keyholeStroke)
        canvas.restore()
    }
}
