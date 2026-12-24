package ax.nd.faceunlock.service

import android.os.SystemClock

/** Last wake only, main thread only. No images, landmarks, identities or persistent history. */
object WakeReport {
    private var started = -1L
    private var camera = -1L
    private var match = -1L
    private var sent = -1L
    private var confirmed = -1L
    private var drawn = -1L
    private var cameraMode = ""
    private var frames = 0
    private var rotation = -1
    private var stage = ""
    private var exposure = false
    private var largestFrameGap = -1L
    private var result = "لا توجد محاولة منذ تشغيل الخدمة"

    fun start() {
        started = SystemClock.elapsedRealtime()
        camera = -1
        match = -1
        sent = -1
        confirmed = -1
        drawn = -1L
        cameraMode = ""
        frames = 0
        rotation = -1
        stage = ""
        exposure = false
        largestFrameGap = -1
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
    fun requested(at: Long) { sent = at }
    fun dismissed() {
        confirmed = SystemClock.elapsedRealtime()
        result = "أكّد النظام فتح الجهاز"
    }
    fun frameGap(nanos: Long) { largestFrameGap = maxOf(largestFrameGap, nanos) }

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
        interval("من طلب الفتح إلى تأكيد النظام", sent, confirmed)
        interval("من تأكيد الفتح إلى أول رسم لحركة القفل", confirmed, drawn)
        if (largestFrameGap > 0) interval("أطول فاصل بين تحديثات الحركة", 0, largestFrameGap / 1_000_000)
        append("\n\nالقياسات تخص آخر إيقاظ خلال تشغيل الخدمة. لا تُحفظ صور أو سجلات للمحاولات هنا.")
    }
}
