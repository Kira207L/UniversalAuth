package ax.nd.faceunlock.service

import android.os.SystemClock

/** Last wake only, main thread only. No images, landmarks, identities or persistent history. */
object WakeReport {
    private var started = -1L
    private var camera = -1L
    private var match = -1L
    private var sent = -1L
    private var accepted = -1L
    private var swipeSupport = ""
    private var gesture = ""
    private var confirmed = -1L
    private var drawn = -1L
    private var cameraMode = ""
    private var frames = 0
    private var rotation = -1
    private var stage = ""
    private var exposure = false
    private var largestFrameGap = -1L
    private var largestOpeningGap = -1L
    private var result = "لا توجد محاولة منذ تشغيل الخدمة"

    fun start() {
        started = SystemClock.elapsedRealtime()
        camera = -1
        match = -1
        sent = -1
        accepted = -1
        swipeSupport = ""
        gesture = ""
        confirmed = -1
        drawn = -1L
        cameraMode = ""
        frames = 0
        rotation = -1
        stage = ""
        exposure = false
        largestFrameGap = -1
        largestOpeningGap = -1
        result = "في انتظار جاهزية القفل"
    }

    fun status(value: String) { result = value }
    fun firstFrame(at: Long, mode: String) {
        if (camera < 0) camera = at
        cameraMode = mode
    }
    fun analysis(step: String, correction: Int) {
        frames++
        if (correction >= 0) rotation = correction
        if (step.isNotEmpty()) stage = step
    }
    fun meteringRequested() { exposure = true }
    fun openDrawn() { drawn = SystemClock.elapsedRealtime() }
    fun matched(at: Long) { match = at }
    fun accepted(at: Long) { accepted = at }
    fun swipeListening(native: Boolean) {
        result = if (native) "تم التعرّف. اسحب شاشة القفل لأعلى خلال ٥ ثوانٍ من المطابقة"
            else "تم التعرّف. اسحب لأعلى من الزر قبل انتهاء العدّاد"
        swipeSupport = if (native) "السحب العادي من شاشة القفل"
            else "زر السحب متاح. إشارة النظام غير متاحة"
    }
    fun swipeUnavailable(reason: String) {
        swipeSupport = "تعذّر الفتح بالسحب. $reason"
        result = swipeSupport
    }
    fun swiped(control: Boolean) {
        gesture = if (control) "تأكّد السحب من زر Astra" else "رصد النظام سحب شاشة القفل"
    }
    fun requested(at: Long) { sent = at }
    fun dismissed() {
        confirmed = SystemClock.elapsedRealtime()
        result = "أكّد النظام فتح الجهاز"
    }
    fun frameGap(nanos: Long, opening: Long) {
        largestFrameGap = maxOf(largestFrameGap, nanos)
        largestOpeningGap = maxOf(largestOpeningGap, opening)
    }

    fun describe() = buildString {
        append(result)
        fun interval(label: String, a: Long, b: Long) {
            if (a >= 0 && b >= a) append("\n").append(label).append("  ").append(b - a).append(" مللي ثانية")
        }
        if (cameraMode.isNotEmpty()) append("\n").append(cameraMode)
        if (frames > 0) append("\nعدد الإطارات المُحلَّلة  ").append(frames)
        if (rotation >= 0) append("\nتصحيح دوران الصورة  ").append(rotation).append("°")
        if (exposure) append("\nطُلب من الكاميرا ضبط التعريض على الوجه")
        if (stage.isNotEmpty() && match < 0) append("\nآخر مرحلة  ").append(stage)
        interval("من إشارة الإيقاظ إلى أول صورة", started, camera)
        interval("من أول صورة إلى المطابقة", camera, match)
        if (swipeSupport.isNotEmpty() && swipeSupport != result) append("\n").append(swipeSupport)
        if (gesture.isNotEmpty()) {
            append("\n").append(gesture)
            interval("انتظار السحب بعد المطابقة", match, sent)
        }
        interval("من طلب الفتح إلى قبول واجهة النظام", sent, accepted)
        if (drawn >= 0 && (accepted < 0 || drawn < accepted))
            interval("من المطابقة إلى حركة الفتح في الكبسولة", match, drawn)
        else interval("من قبول الطلب إلى أول حركة لذراع القفل", accepted, drawn)
        interval("من طلب الفتح إلى تأكيد النظام", sent, confirmed)
        if (drawn >= 0 && confirmed >= 0 && drawn < confirmed)
            interval("تقدّم بدء الحركة على التأكيد النهائي", drawn, confirmed)
        if (largestOpeningGap > 0) interval("أطول فاصل أثناء حركة الفتح", 0, largestOpeningGap / 1_000_000)
        if (largestFrameGap > 0) interval("أطول فاصل بين تحديثات الحركة", 0, largestFrameGap / 1_000_000)
        append("\n\nالقياسات تخص آخر إيقاظ خلال تشغيل الخدمة. لا تُحفظ صور أو سجلات للمحاولات هنا.")
    }
}
