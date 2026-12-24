package ax.nd.faceunlock.backend

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.os.Process
import android.os.SystemClock
import android.util.Log
import ax.nd.faceunlock.backend.core.CameraPixels
import ax.nd.faceunlock.backend.core.PresentationChecks
import ax.nd.faceunlock.backend.core.ModelContract
import ax.nd.faceunlock.backend.core.LiveCheck
import ax.nd.faceunlock.backend.core.PoseCapture
import ax.nd.faceunlock.backend.core.OrientationSearch
import org.tensorflow.lite.DataType
import ax.nd.faceunlock.backend.core.SecurityProfile
import ax.nd.faceunlock.backend.core.SimilarityTransform
import ax.nd.faceunlock.backend.core.TemplateCodec
import ax.nd.faceunlock.backend.core.TensorPixels
import ax.nd.faceunlock.backend.core.VerifySession
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import com.google.mlkit.vision.facemesh.FaceMeshDetection
import com.google.mlkit.vision.facemesh.FaceMeshDetectorOptions
import com.megvii.facepp.sdk.UnlockEncryptor
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.channels.FileChannel
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * محرّك التعرّف على الوجه (كاميرا أمامية RGB فقط).
 *
 * أهم ما تغيّر عن الإصدار السابق:
 *  - جلسة تحقق صريحة (VerifySession): أُزيل التجمّد الذي كان يمنع أي نجاح.
 *  - محاذاة قياسية (ArcFace 112×112) بتحويل تشابه من العينين والفم، بدل دوران كامل الصورة بإحداثيات منزاحة.
 *  - التحقق من عقد النماذج (الأشكال) بدل استخدام نموذج غير متوافق بصمت.
 *  - ملف قوالب v7: ترويسة + CRC + تشفير إلزامي (لا حفظ نصّي أبداً) + إعدادات معايرة من التسجيل.
 *  - تدرّج الطبقات: الجودة → الجلد → التطابق → (عمق + مكافحة تزييف بالتوازي) → سلسلة إطارات حيّة.
 *  - عند أي مهلة/خطأ: فشل مغلق (لا فتح أبداً)، لكن بلا احتسابه رفضاً مرئياً.
 */
class SmartFaceEngine(context: Context) {

    interface VerificationFeedbackListener {
        fun onScanningState(faceDetected: Boolean, confidence: Float)
        fun onVerifyRejected(reasonCode: Int)

        /** متوسط سطوع الإطار وسطوع الوجه (سالب إن لا وجه) لكل إطار: تستخدمه الواجهة لقرار الإضاءة الليلية. */
        fun onFrameStats(meanLuma: Float, faceLuma: Float) {}
        fun onMeteringPoint(x: Float, y: Float, rotation: Int) {}
    }

    companion object {
        private const val TAG = "SmartFaceEngine"
        private const val MAX_TEMPLATES = 18
        private const val DB_FILE_NAME = "smart_face_templates_v7.enc"
        private const val DB_FILE_PREFIX = "smart_face_templates_v"
        const val PREFS_NAME = "smart_face_prefs"

        const val KEY_FAILED_SCANS = "failed_scans"
        const val KEY_ADAPTIVE = "adaptive_learning"
        const val KEY_NIGHT_LIGHT = "night_fill_light"
        const val KEY_UNLOCK_CHIME_TYPE = "unlock_chime_type"
        const val KEY_CAPSULE_ANIM = "dynamic_capsule_anim"

        // إعدادات جديدة
        const val KEY_SECURITY_LEVEL = "security_level"
        const val KEY_MAX_FAILURES = "max_failed_scans"
        const val KEY_FILL_STRENGTH = "fill_light_strength"
        const val KEY_CAMERA_EDGE = "camera_edge_mode"
        const val KEY_HAPTICS = "unlock_haptics"
        const val KEY_STAT_LAST_MS = "stat_last_unlock_ms"
        const val KEY_STAT_AVG_MS = "stat_avg_unlock_ms"
        const val KEY_STAT_COUNT = "stat_unlock_count"

        // العمق ثلاثي الأبعاد (لم تُخفَّف: نفس العتبات المعايَرة سابقاً)
        private val PLANE_INDICES = intArrayOf(1, 234, 454, 10, 152)
        private const val MIN_3D_NOSE_PLANE_RATIO = 0.026f
        private const val MIN_3D_VERTICAL_CURVE_RATIO = 0.014f
        private const val MIN_3D_EYE_SOCKET_RATIO = 0.010f

        // نسيج الجلد: الحدّ المطلق 2.6/2.2؛ ويُسمح بالنزول حتى 2.0/1.6 فقط إن كانت كاميرا هذا الجهاز نفسها
        // تُنتج قيماً أقل لوجه حقيقي أثناء التسجيل (معايرة نسبية 62% من مرجع المستخدم، لا تتجاوز الحدّ المطلق أبداً)
        private const val ABS_MIN_SKIN_SHARPNESS = 2.6f
        private const val ABS_MIN_CHROMA_STD = 2.2f
        private const val FLOOR_SKIN_SHARPNESS = 2.0f
        private const val FLOOR_CHROMA_STD = 1.6f
        private const val CALIBRATION_FRACTION = 0.62f

        private const val OPTIMAL_MAX_HEAD_ANGLE = 36f
        /** معامل قصّ سياق الوجه لنموذج MiniFASNet 80×80 (2.7 للنسخة V2؛ 4.0 للنسخة V1SE). */
        private const val SPOOF_CROP_SCALE = 2.7f

        private const val SESSION_GAP_MS = 2500L
        private const val AI_THREAD_PRIORITY = 2

        const val STATE_UNKNOWN = 2
        const val STATE_OK = 1
        const val STATE_MISSING = 0
        const val STATE_INVALID = -1

        @Volatile var currentEnrollHint = "انظر بشكل طبيعي إلى الشاشة"
        @Volatile var currentEnrollMask = 0
        @Volatile var currentEnrollTarget = -1
        @Volatile var currentEnrollProgress = 0f
        @Volatile var currentEnrollError = false

        @Volatile var lastFrameLuma: Float = -1f
        @Volatile var lastFaceLuma: Float = -1f
        @Volatile var frameSeq: Long = 0L

        /** حالة النماذج (للواجهة): نموذج التعرّف ومكافحة التزييف وسبب أي خلل. */
        @Volatile var recognizerState: Int = STATE_UNKNOWN
        @Volatile var spoofState: Int = STATE_UNKNOWN
        @Volatile var modelReason: String = ""

        /** تشخيص آخر إطار (للشاشة الاختبارية): قيم القياس مقابل الحدود. */
        @Volatile var diagSharp: Float = -1f
        @Volatile var diagSharpMin: Float = -1f
        @Volatile var diagChroma: Float = -1f
        @Volatile var diagChromaMin: Float = -1f
        @Volatile var diagMatch: Float = -1f
        @Volatile var diagMatchMin: Float = -1f
        @Volatile var diagDepth: Float = -1f
        @Volatile var diagRelief: Float = -1f
        @Volatile var diagPattern: Int = -1
        @Volatile var diagSpoof: Float = -1f
        @Volatile var diagSpoofMin: Float = -1f
        @Volatile var diagStreak: Int = 0
        @Volatile var diagRotation: Int = -1
        @Volatile var diagStage: String = ""

        const val KEY_REQUIRE_BLINK = "require_blink"
        const val KEY_SCAN_SECONDS = "scan_seconds"
        fun scanDurationMs(context: Context): Long =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_SCAN_SECONDS, 5).coerceIn(3, 8) * 1000L

        const val CODE_SUCCESS = 0
        const val CODE_NO_FACE = 5
        const val CODE_TOO_SMALL = 6
        const val CODE_TOO_LARGE = 7
        const val CODE_MISMATCH = 12
        const val CODE_SPOOF_WARNING = 13
        const val CODE_ROTATED_LEFT = 15
        const val CODE_ROTATED_RIGHT = 17
        const val CODE_KEEP_STILL = 19
        const val CODE_EYES_CLOSED = 22
        const val CODE_MULTI_FACE = 27

        /**
         * يحذف ملفات القوالب القديمة (v6 وما قبلها): بصماتها محسوبة بمحاذاة مختلفة فلا تُطابَق بالنظام الجديد.
         *
         * @return true إذا حُذف قديم ولا توجد قوالب v7، أي يلزم إعادة التسجيل (يمسح التطبيق علامات "مسجَّل").
         */
        @JvmStatic
        fun migrateLegacyFiles(dir: File?): Boolean {
            if (dir == null || !dir.isDirectory) return false
            val current = File(dir, DB_FILE_NAME)
            var removed = false
            val files = dir.listFiles()
            if (files != null) {
                for (f in files) {
                    if (f.name.startsWith(DB_FILE_PREFIX) && f.name.endsWith(".enc") && f.name != DB_FILE_NAME) {
                        if (f.delete()) removed = true
                    }
                }
            }
            return removed && !current.exists()
        }

        /** هل توجد قوالب v7 على القرص؟ (لا تحتاج إنشاء المحرّك). */
        @JvmStatic
        fun hasTemplatesOnDisk(dir: File?): Boolean {
            return dir != null && File(dir, DB_FILE_NAME).isFile
        }

        class LoadedModel(
            val interpreter: Interpreter?,
            val state: Int,
            val reason: String,
            val size: Int,
            val outDim: Int,
            val nchw: Boolean
        )

        private fun loadModel(context: Context, asset: String, recognizer: Boolean, threads: Int): LoadedModel {
            val interp: Interpreter = try {
                val buffer = context.assets.openFd(asset).use { fd ->
                    FileInputStream(fd.fileDescriptor).use { input ->
                        input.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
                    }
                }
                Interpreter(buffer, Interpreter.Options().apply { setNumThreads(threads) })
            } catch (e: Exception) {
                return LoadedModel(null, STATE_MISSING, "$asset: غير موجود أو لا يُحمَّل (${e.javaClass.simpleName})", 0, 0, false)
            }
            return try {
                val inShape = interp.getInputTensor(0).shape()
                val outShape = interp.getOutputTensor(0).shape()
                val outCount = interp.outputTensorCount
                val r = if (recognizer) ModelContract.checkRecognizer(inShape, outShape, outCount)
                else ModelContract.checkSpoof(inShape, outShape, outCount)
                Log.i(TAG, "model $asset in=${inShape.contentToString()} out=${outShape.contentToString()} outputs=$outCount -> ${r.reason}")
                val expected = if (recognizer) r.size == 112 && r.outputDim == 192 else r.size == 80 && r.nchw
                if (r.ok && expected && interp.inputTensorCount == 1 &&
                    interp.getInputTensor(0).dataType() == DataType.FLOAT32 &&
                    interp.getOutputTensor(0).dataType() == DataType.FLOAT32) {
                    LoadedModel(interp, STATE_OK, "ok", r.size, r.outputDim, r.nchw)
                } else {
                    interp.close()
                    LoadedModel(null, STATE_INVALID, "$asset: incompatible tensor type or shape (${r.reason})", 0, 0, false)
                }
            } catch (e: Exception) {
                interp.close()
                LoadedModel(null, STATE_INVALID, "$asset: ${e.javaClass.simpleName}", 0, 0, false)
            }
        }

        private fun applyModelStates(rec: LoadedModel, spf: LoadedModel) {
            recognizerState = rec.state
            spoofState = spf.state
            val parts = ArrayList<String>()
            if (rec.state != STATE_OK) parts.add(rec.reason)
            if (spf.state != STATE_OK) parts.add(spf.reason)
            modelReason = parts.joinToString(" | ")
        }

        private fun calibratedMin(reference: Float, absolute: Float, floor: Float): Float {
            if (reference <= 0f) return absolute
            return (CALIBRATION_FRACTION * reference).coerceIn(floor, absolute)
        }

        private fun median(values: List<Float>): Float {
            if (values.isEmpty()) return 0f
            val s = values.sorted()
            return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) * 0.5f
        }
    }

    /** poseId: 0=يمين 1=يسار 2=أعلى 3=أسفل 4=أمامي/مركزي؛ +10 = قالب تكيّفي مُتعلَّم أثناء الاستخدام. */
    class FaceTemplate(val poseId: Int, val embedding: FloatArray, val noseRatio: Float)

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val aiExecutor = Executors.newFixedThreadPool(3, ThreadFactory { runnable ->
        Thread({
            Process.setThreadPriority(AI_THREAD_PRIORITY)
            runnable.run()
        }, "SmartFace-AI")
    })

    private val faceDetector: FaceDetector
    private val meshDetector = FaceMeshDetection.getClient(
        FaceMeshDetectorOptions.Builder()
            .setUseCase(FaceMeshDetectorOptions.FACE_MESH)
            .build()
    )

    private var recognizerInterpreter: Interpreter? = null
    private var antiSpoofInterpreter: Interpreter? = null
    private var recInputSize = 112
    private var recOutputSize = 192
    private var spoofInputSize = 80
    private var spoofNchw = false
    private val recLock = Any()
    private val spoofLock = Any()

    @Volatile private var templates: List<FaceTemplate> = emptyList()
    /** [0]=مرجع حدّة الجلد، [1]=مرجع تباين اللون، [2]=إشارة اتجاه اليمين في التسجيل، [3]=زاويتا التسجيل الأمامي. */
    @Volatile private var calibration = floatArrayOf(0f, 0f, 1f, 0f)
    private val storeLock = Any()
    private var storageDir: File? = null
    private var encryptor: UnlockEncryptor? = null
    @Volatile private var warmedUp = false

    private var argbCache = IntArray(0)
    private val alignPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val cropPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private val orientations = OrientationSearch()
    private var lastVerifiedRotation = -1
    private var lastVerifiedAt = -1L
    private val session = VerifySession()
    private var lastVerifyFrameMs = 0L
    @Volatile private var scanBeginMs = 0L

    // تسجيل: قائمة مؤقتة تُستبدل بها القوالب القديمة ذرّياً عند الاكتمال فقط
    private val enrollBuffer = ArrayList<FaceTemplate>()
    private val enrollSharp = ArrayList<Float>()
    private val enrollChroma = ArrayList<Float>()
    var feedbackListener: VerificationFeedbackListener? = null
    private var originYaw = 0f
    private var originPitch = 0f
    private var frontalCapturedInSession = false
    private val stage0YawSign = -1f
    private val poseCapture = PoseCapture()
    private val live = LiveCheck()

    init {

        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.10f)
            .build()
        faceDetector = FaceDetection.getClient(options)

        val rec = loadModel(appContext, "face_recognition.tflite", true, 3)
        val spf = loadModel(appContext, "minifasnet.tflite", false, 2)
        recognizerInterpreter = rec.interpreter
        if (rec.state == STATE_OK) {
            recInputSize = rec.size
            recOutputSize = rec.outDim
        }
        antiSpoofInterpreter = spf.interpreter
        if (spf.state == STATE_OK) {
            spoofInputSize = spf.size
            spoofNchw = spf.nchw
        }
        applyModelStates(rec, spf)
        if (rec.state != STATE_OK || spf.state != STATE_OK) {
            Log.e(TAG, "MODEL PROBLEM: $modelReason")
        }
    }

    // ───────────────────────── التخزين والحالة ─────────────────────────

    fun initStorage(path: String?, customEncryptor: UnlockEncryptor?) {
        if (path != null) {
            storageDir = File(path).apply { if (!exists()) mkdirs() }
        }
        encryptor = customEncryptor ?: CustomUnlockEncryptor()
        loadTemplates()
    }

    fun hasEnrolledFace(): Boolean = templates.isNotEmpty()

    fun isOperational() = recognizerInterpreter != null && antiSpoofInterpreter != null

    /** يُستدعى عند بدء كل مسح (تحقق أو تسجيل): جلسة نظيفة تماماً. */
    fun onScanStart(start: Long = SystemClock.elapsedRealtime()) {
        val now = SystemClock.elapsedRealtime()
        live.reset()
        session.begin(now)
        scanBeginMs = start
        lastVerifyFrameMs = 0L
        orientations.begin(lastVerifiedRotation, lastVerifiedAt, now)
        diagRotation = -1
        diagStage = ""
        diagStreak = 0
        diagSharp = -1f
        diagChroma = -1f
        diagDepth = -1f
        diagRelief = -1f
        diagPattern = -1
        diagMatch = -1f
        diagSpoof = -1f
        resetEnrollProgress()
    }

    fun resetEnrollProgress() {
        enrollBuffer.clear()
        enrollSharp.clear()
        enrollChroma.clear()
        frontalCapturedInSession = false
        currentEnrollTarget = -1
        currentEnrollMask = 0
        currentEnrollProgress = 0f
        currentEnrollError = false
        poseCapture.reset()
        currentEnrollHint = "انظر بشكل طبيعي إلى الشاشة"
    }

    fun endScan() {
        feedbackListener = null
        live.reset()
        session.begin(SystemClock.elapsedRealtime())
        resetEnrollProgress()
        argbCache.fill(0)
        skinPixels.fill(0)
        synchronized(recLock) { faceInput.wipe() }
        synchronized(spoofLock) { padInput.wipe() }
    }

    fun deleteAllTemplates() {
        synchronized(storeLock) {
            templates = emptyList()
            calibration = floatArrayOf(0f, 0f, 1f, 0f)
            storageDir?.let { File(it, DB_FILE_NAME).delete() }
        }
        resetEnrollProgress()
        session.begin(SystemClock.elapsedRealtime())
    }

    /** تسخين النماذج في خيط خلفي كي لا يدفع أول فتح تكلفة التهيئة الباردة. */
    fun warmUpAsync() {
        if (warmedUp) return
        aiExecutor.execute { warmUp() }
    }

    private fun warmUp() {
        if (warmedUp) return
        try {
            val t0 = SystemClock.elapsedRealtime()
            val w = 640
            val h = 480
            val gray = ByteArray(w * h * 3 / 2) { 128.toByte() }
            runCatching {
                Tasks.await(faceDetector.process(InputImage.fromByteArray(gray, w, h, 0, InputImage.IMAGE_FORMAT_NV21)), 6000, TimeUnit.MILLISECONDS)
            }
            val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(0xFF808080.toInt())
            runCatching {
                Tasks.await(meshDetector.process(InputImage.fromBitmap(bmp, 0)), 6000, TimeUnit.MILLISECONDS)
            }
            if (recognizerInterpreter != null) {
                runCatching { extractEmbedding(Bitmap.createBitmap(recInputSize, recInputSize, Bitmap.Config.ARGB_8888)) }
            }
            if (antiSpoofInterpreter != null) {
                runCatching { runAntiSpoofing(Bitmap.createBitmap(spoofInputSize, spoofInputSize, Bitmap.Config.ARGB_8888)) }
            }
            Log.i(TAG, "warm-up done in ${SystemClock.elapsedRealtime() - t0} ms")
        } catch (e: Exception) {
            Log.w(TAG, "warm-up failed", e)
        } finally {
            warmedUp = true
        }
    }

    // ───────────────────────── التسجيل ─────────────────────────

    /**
     * تسجيل من 4 اتجاهات (يمين، يسار، فوق، تحت) + التقاط مرجع أمامي تلقائي.
     * القوالب القديمة تبقى صالحة حتى يكتمل التسجيل الجديد وتُحفظ بأمان، ثم تُستبدل دفعة واحدة.
     */
    fun enrollFrame(nv21: ByteArray, width: Int, height: Int, rotation: Int, canCommit: () -> Boolean): Int {
        try {
            return enrollFrameInternal(nv21, width, height, rotation, canCommit)
        } catch (e: Exception) {
            currentEnrollHint = "لم تتضح الصورة. ثبّت الجهاز لحظة"
            Log.e(TAG, "enrollFrame failed", e)
            return CODE_KEEP_STILL
        } catch (e: OutOfMemoryError) {
            Log.e(TAG, "enrollFrame OOM", e)
            return CODE_KEEP_STILL
        }
    }

    private fun enrollFrameInternal(nv21: ByteArray, width: Int, height: Int, rotation: Int, canCommit: () -> Boolean): Int {
        currentEnrollProgress = 0f
        val detected = detectFastNV21(nv21, width, height, rotation) ?: run {
            poseCapture.reset()
            currentEnrollHint = "ضع وجهك داخل الدائرة"
            return CODE_NO_FACE
        }
        if (detected.allFacesCount != 1) {
            poseCapture.reset()
            currentEnrollHint = "تأكّد من ظهور وجهك وحده"
            return CODE_MULTI_FACE
        }
        val widthPx = detected.scaledBox.width() / detected.invScale
        if (widthPx < 100) {
            currentEnrollHint = "اقترب قليلاً حتى تتضح ملامحك"
            return CODE_TOO_SMALL
        }
        val box = detected.scaledBox
        if (box.left < 0 || box.top < 0 || box.right > detected.bitmap.width || box.bottom > detected.bitmap.height) {
            currentEnrollHint = "حرّك الجهاز ليظهر وجهك بالكامل"
            return CODE_TOO_LARGE
        }
        val yaw = detected.yaw
        val pitch = detected.pitch
        if (abs(detected.roll) > 48f || abs(yaw) > 34f || abs(pitch) > 31f) {
            currentEnrollHint = "ارجع قليلاً نحو المنتصف"
            poseCapture.reset()
            return CODE_KEEP_STILL
        }

        val front = !frontalCapturedInSession
        if (front) {
            if (abs(yaw) > 18f || abs(pitch) > 18f || !LiveCheck.attentive(detected.leftEyeOpen, detected.rightEyeOpen)) {
                currentEnrollHint = "انظر نحو الشاشة بعينين مفتوحتين"
                return CODE_KEEP_STILL
            }
        } else {
            val dx = yaw - originYaw
            val dy = pitch - originPitch
            val target = PoseCapture.target(currentEnrollMask, dx, dy)
            currentEnrollTarget = target
            currentEnrollProgress = PoseCapture.progress(target, dx, dy).coerceIn(0f, 1f)
            currentEnrollHint = if (currentEnrollProgress >= 1f) "ثبّت رأسك لحظة" else poseHint(target)
            if (!poseCapture.ready(target, dx, dy, SystemClock.elapsedRealtime())) return CODE_KEEP_STILL
        }
        currentEnrollHint = "أظهر عينيك وأنفك وفمك بوضوح"
        val aligned = alignFace(detected, recInputSize) ?: return CODE_KEEP_STILL
        val embedding = extractEmbedding(aligned) ?: return CODE_KEEP_STILL
        if (!front && !(dot(enrollBuffer.first().embedding, embedding) >= SecurityProfile.forLevel(0).matchCombined)) {
            currentEnrollHint = "لم تتطابق اللقطة. خفّف زاوية الحركة قليلاً"
            return CODE_KEEP_STILL
        }
        val quality = measureSkin(aligned)
        if (quality == null || quality.luma !in 20f..245f ||
            quality.sharpness < FLOOR_SKIN_SHARPNESS || quality.chroma < FLOOR_CHROMA_STD) {
            currentEnrollHint = "ثبّت الجهاز وتأكد من إضاءة وجهك بوضوح"
            return CODE_KEEP_STILL
        }
        if (quality.repeatingChroma || !passesPad(detected)) {
            currentEnrollHint = "تعذّر تأكيد الحيوية. واجه ضوءًا ناعمًا وتجنّب الانعكاس"
            return CODE_KEEP_STILL
        }
        val geometry = measureGeometry(detected)
        if (geometry == null || !geometry.plausible) {
            currentEnrollHint = "قرّب الجهاز قليلًا حتى تتضح ملامحك"
            return CODE_KEEP_STILL
        }
        val pose = if (front) 4 else currentEnrollTarget
        enrollBuffer.add(FaceTemplate(pose, embedding, geometry.nosePlaneRatio))
        enrollSharp.add(quality.sharpness)
        enrollChroma.add(quality.chroma)
        if (front) {
            originYaw = yaw
            originPitch = pitch
            frontalCapturedInSession = true
        } else {
            currentEnrollMask = currentEnrollMask or (1 shl pose)
        }
        poseCapture.reset()
        currentEnrollProgress = 0f
        currentEnrollTarget = PoseCapture.target(currentEnrollMask, 0f, 0f)
        if (currentEnrollMask != 15) {
            currentEnrollHint = poseHint(currentEnrollTarget)
            return CODE_KEEP_STILL
        }

        // اكتمل: مركز البصمات + حفظ آمن + استبدال ذرّي للقوالب القديمة
        val finalList = ArrayList<FaceTemplate>(enrollBuffer.size + 1)
        val centroid = centroidOf(enrollBuffer)
        if (centroid != null) {
            val avgNose = enrollBuffer.map { it.noseRatio }.average().toFloat()
            finalList.add(FaceTemplate(4, centroid, avgNose))
        }
        finalList.addAll(enrollBuffer)

        val cal = floatArrayOf(
            if (enrollSharp.size >= 3) median(enrollSharp) else 0f,
            if (enrollChroma.size >= 3) median(enrollChroma) else 0f,
            stage0YawSign,
            PoseCapture.baseline(originYaw, originPitch)
        )

        val committed = synchronized(storeLock) {
            if (!canCommit() || !saveTemplates(finalList, cal, canCommit)) false else {
                templates = finalList
                calibration = cal
                true
            }
        }
        if (committed) {
            currentEnrollHint = "اكتمل إعداد الوجه"
            return CODE_SUCCESS
        }
        resetEnrollProgress()
        currentEnrollError = true
        currentEnrollHint = "تعذّر حفظ البصمة بأمان على هذا الجهاز"
        return CODE_KEEP_STILL
    }

    private fun poseHint(target: Int) = when (target) {
        0 -> "أدر رأسك قليلاً إلى اليمين"
        1 -> "أدر رأسك قليلاً إلى اليسار"
        2 -> "ارفع ذقنك قليلاً"
        else -> "اخفض ذقنك قليلاً"
    }

    /**
     * التحقق من إطار كاميرا. يُرجع CODE_SUCCESS فقط عند اكتمال سلسلة الإطارات الحيّة المتسقة
     * (عدد الإطارات حسب مستوى الأمان) بعد اجتياز كل الطبقات. أي مهلة أو خطأ => لا فتح (فشل مغلق).
     */
    fun verifyFrame(nv21: ByteArray, width: Int, height: Int, rotation: Int, active: () -> Boolean): Int {
        try {
            return verifyFrameInternal(nv21, width, height, rotation, active)
        } catch (e: Exception) {
            live.reset()
            session.onInconclusive()
            Log.e(TAG, "verifyFrame failed (fail-closed)", e)
            return CODE_KEEP_STILL
        } catch (e: OutOfMemoryError) {
            live.reset()
            session.onInconclusive()
            Log.e(TAG, "verifyFrame OOM (fail-closed)", e)
            return CODE_KEEP_STILL
        }
    }

    private fun passesPad(d: DetectedFrame): Boolean {
        val crop = cropSquare(d.bitmap, d.scaledBox, SPOOF_CROP_SCALE, spoofInputSize, roll = d.roll)
        return runAntiSpoofing(crop) >= SecurityProfile.forLevel(0).spoofReal
    }

    private fun notifyStats(meanLuma: Float, faceLuma: Float) {
        lastFaceLuma = faceLuma
        feedbackListener?.onFrameStats(meanLuma, faceLuma)
    }

    private fun reject(now: Long, code: Int, stage: String): Int {
        live.reset()
        diagStage = "رفض: $stage"
        feedbackListener?.onScanningState(false, 0f)
        if (session.onHardReject(now)) {
            feedbackListener?.onVerifyRejected(code)
        }
        return code
    }

    private fun verifyFrameInternal(nv21: ByteArray, width: Int, height: Int, rotation: Int, active: () -> Boolean): Int {
        if (!active()) return CODE_KEEP_STILL
        val now = SystemClock.elapsedRealtime()
        if (lastVerifyFrameMs != 0L && now - lastVerifyFrameMs > SESSION_GAP_MS) {
            // احتياط: لو لم يصل onScanStart (تغيّرت الحالة)، فجوة طويلة بلا إطارات تعني مسحاً جديداً
            live.reset()
            session.begin(now)
            scanBeginMs = now
        }
        lastVerifyFrameMs = now
        session.onFrame(now)
        val meanLuma = updateSceneLuma(nv21, width, height)

        val snapshot = templates
        if (snapshot.isEmpty()) {
            notifyStats(meanLuma, -1f)
            diagStage = "لا توجد قوالب"
            return CODE_MISMATCH
        }
        if (recognizerInterpreter == null) {
            notifyStats(meanLuma, -1f)
            diagStage = "نموذج التعرّف غير صالح"
            return CODE_KEEP_STILL
        }
        if (antiSpoofInterpreter == null) {
            notifyStats(meanLuma, -1f)
            return reject(now, CODE_SPOOF_WARNING, "نموذج مكافحة التزييف")
        }

        val profile = SecurityProfile.forLevel(prefs.getInt(KEY_SECURITY_LEVEL, SecurityProfile.LEVEL_BALANCED))
        val requireBlink = prefs.getBoolean(KEY_REQUIRE_BLINK, false)
        val adaptiveLearning = requireBlink && prefs.getBoolean(KEY_ADAPTIVE, false)

        val warming = !requireBlink && !session.isExposureSettled(now)
        val detected = detectFastNV21(nv21, width, height, rotation, warming, active)
        if (!active()) return CODE_KEEP_STILL
        if (warming) {
            notifyStats(meanLuma, -1f)
            diagStage = "ضبط التعريض واتجاه الوجه"
            return CODE_KEEP_STILL
        }
        if (detected == null) {
            live.reset()
            session.onNoFace(now)
            notifyStats(meanLuma, -1f)
            feedbackListener?.onScanningState(faceDetected = false, confidence = 0f)
            diagStage = "لا وجه"
            return CODE_NO_FACE
        }
        feedbackListener?.onScanningState(faceDetected = true, confidence = 0.40f)

        if (detected.allFacesCount > 1) {
            session.onInconclusive()
            live.reset()
            notifyStats(meanLuma, -1f)
            diagStage = "أكثر من وجه"
            return CODE_MULTI_FACE
        }

        if (detected.scaledBox.width() / detected.invScale < 88) {
            live.reset()
            session.onInconclusive()
            notifyStats(meanLuma, -1f)
            diagStage = "اقترب قليلاً حتى تتضح العينان"
            return CODE_TOO_SMALL
        }
        if (abs(detected.pitch) > OPTIMAL_MAX_HEAD_ANGLE || abs(detected.yaw) > OPTIMAL_MAX_HEAD_ANGLE || abs(detected.roll) > 48f) {
            notifyStats(meanLuma, -1f)
            session.onInconclusive()
            diagStage = "الرأس مائل"
            return if (detected.yaw > 0) CODE_ROTATED_LEFT else CODE_ROTATED_RIGHT
        }
        val aligned = alignFace(detected, recInputSize)
        if (aligned == null) {
            notifyStats(meanLuma, -1f)
            session.onInconclusive()
            diagStage = "معالم الوجه ناقصة، عدّل زاوية الرأس"
            return CODE_KEEP_STILL
        }
        val skin = measureSkin(aligned)
        if (skin == null) {
            session.onInconclusive()
            notifyStats(meanLuma, -1f)
            return CODE_KEEP_STILL
        }
        notifyStats(meanLuma, skin.luma)
        if (skin.luma in 5f..67f) {
            // Expose subsequent sensor frames for the actual face, not a bright wall.
            feedbackListener?.onMeteringPoint(
                detected.scaledBox.exactCenterX() / detected.bitmap.width,
                detected.scaledBox.exactCenterY() / detected.bitmap.height,
                (rotation + diagRotation) % 360)
        }

        // إطار معتم/محترق جداً: غير حاسم (تتكفل الإضاءة الليلية بالمعتم)، ولا يُعدّ رفضاً
        if (skin.luma < 20f || skin.luma > 245f) {
            session.onInconclusive()
            diagStage = if (skin.luma > 245f) "إضاءة الوجه قوية جدًا" else "إضاءة غير كافية"
            return CODE_KEEP_STILL
        }

        // الطبقة 1: نسيج الجلد (معايَر نسبياً بكاميرا هذا الجهاز)
        diagPattern = if (skin.repeatingChroma) 1 else 0
        if (skin.repeatingChroma) {
            return reject(now, CODE_SPOOF_WARNING, "نمط لوني متكرر على الخدّين")
        }
        val cal = calibration
        val sharpMin = calibratedMin(cal[0], ABS_MIN_SKIN_SHARPNESS, FLOOR_SKIN_SHARPNESS)
        val chromaMin = calibratedMin(cal[1], ABS_MIN_CHROMA_STD, FLOOR_CHROMA_STD)
        diagSharp = skin.sharpness
        diagSharpMin = sharpMin
        diagChroma = skin.chroma
        diagChromaMin = chromaMin
        if (skin.sharpness < sharpMin || skin.chroma < chromaMin) {
            return reject(now, CODE_SPOOF_WARNING, if (skin.luma < 60f) "تفاصيل الجلد غير واضحة في الضوء الضعيف" else "نسيج الجلد")
        }

        if (!active()) return CODE_KEEP_STILL
        // On attentive, quality-checked input start the mesh without waiting
        // for the embedding. Both must pass on this exact exposure.
        val earlyMesh = if (!requireBlink &&
            LiveCheck.attentive(detected.leftEyeOpen, detected.rightEyeOpen)) {
            submitMesh(detected, active)
        } else null
        val embedding = try { extractEmbedding(aligned) } catch (error: Throwable) {
            earlyMesh?.cancel(false)
            throw error
        }
        if (embedding == null) {
            session.onInconclusive()
            diagStage = "تعذّر استخراج البصمة"
            earlyMesh?.cancel(false)
            return CODE_KEEP_STILL
        }
        val targetPose = inferPoseBucket(detected.yaw, detected.pitch)
        val match = matchScore(embedding, targetPose, snapshot)
        diagMatch = match.combined
        diagMatchMin = profile.matchCombined
        if (!(match.combined >= profile.matchCombined && match.max >= profile.matchSingleMax)) {
            earlyMesh?.cancel(false)
            return reject(now, CODE_MISMATCH, "المطابقة")
        }
        // Learn open eyes during auto-exposure so a natural first blink isn't missed.
        // VerifySession still excludes warm-up frames from any acceptance streak.
        if (requireBlink && !live.update(now, detected.leftEyeOpen, detected.rightEyeOpen, embedding)) {
            session.onInconclusive()
            diagStage = "ارمش بكلتا عينيك ثم افتحهما"
            feedbackListener?.onScanningState(true, .7f)
            earlyMesh?.cancel(false)
            return CODE_KEEP_STILL
        }
        if (!LiveCheck.attentive(detected.leftEyeOpen, detected.rightEyeOpen)) {
            session.onInconclusive()
            diagStage = if (abs(detected.yaw) > 18f) "قرّب اتجاه وجهك من الشاشة حتى تتضح العينان"
                else "افتح عينيك وانظر إلى الشاشة"
            earlyMesh?.cancel(false)
            return CODE_KEEP_STILL
        }
        feedbackListener?.onScanningState(faceDetected = true, confidence = 0.85f)

        // الطبقتان 3 و4: العمق ثلاثي الأبعاد ومكافحة التزييف العصبي بالتوازي، بمهلة إجمالية
        if (!active()) {
            earlyMesh?.cancel(false)
            return CODE_KEEP_STILL
        }
        val deadline = SystemClock.elapsedRealtime() + (if (warmedUp) 450L else 1800L)
        val meshFuture = earlyMesh ?: submitMesh(detected, active)
        val spoofFuture = aiExecutor.submit(Callable<Float> {
            runAntiSpoofing(cropSquare(detected.bitmap, detected.scaledBox, SPOOF_CROP_SCALE, spoofInputSize, roll = detected.roll))
        })
        val depth3D = awaitResult(meshFuture, deadline)
        val realScore = awaitResult(spoofFuture, deadline) ?: -1f
        if (!active()) return CODE_KEEP_STILL

        // العمق: فشل مغلق (مهلة/فشل => لا فتح، وليس رفضاً مرئياً)
        if (depth3D == null) {
            session.onInconclusive()
            diagStage = "تعذّر تقدير هندسة الوجه"
            return CODE_KEEP_STILL
        }
        diagDepth = depth3D.nosePlaneRatio
        diagRelief = depth3D.relief
        if (!depth3D.plausible || !PresentationChecks.compatible(depth3D.nosePlaneRatio, match.noseRatio)) {
            return reject(now, CODE_SPOOF_WARNING, "هندسة الوجه")
        }

        run {
            diagSpoof = realScore
            diagSpoofMin = profile.padThreshold(requireBlink)
            if (realScore < 0f) {
                session.onInconclusive()
                diagStage = "مكافحة التزييف: لا نتيجة"
                return CODE_KEEP_STILL
            }
            if (!(realScore >= diagSpoofMin)) {
                return reject(now, CODE_SPOOF_WARNING, "مكافحة التزييف")
            }
        }

        // الطبقة 5: سلسلة إطارات حيّة متسقة زمنياً
        // Close calls require another independently checked exposure. Never
        // relax either threshold or replace a failed model result with motion.
        val borderline = !requireBlink && (realScore < profile.padThreshold(false) + .08f ||
                match.combined < profile.matchCombined + .025f)
        val outcome = session.onGoodFrame(now, embedding, depth3D.nosePlaneRatio, profile, borderline)
        if (outcome == VerifySession.Outcome.NEED_MORE) {
            diagStreak = session.goodStreak()
            if (diagStreak > 0) feedbackListener?.onScanningState(true, .95f)
            diagStage = "إطار ${session.goodStreak()}/${session.requiredFrames()}"
            return CODE_KEEP_STILL
        }
        if (outcome == VerifySession.Outcome.REJECT_STATIC) {
            return reject(now, CODE_SPOOF_WARNING, "صورة ثابتة")
        }

        // نجاح مؤكد
        diagStreak = session.goodStreak()
        diagStage = "نجاح"
        lastVerifiedRotation = (rotation + diagRotation) % 360
        lastVerifiedAt = SystemClock.elapsedRealtime()
        session.onAccepted()
        recordUnlockTime(SystemClock.elapsedRealtime())

        if (adaptiveLearning && profile.level < SecurityProfile.LEVEL_MAXIMUM &&
            match.max >= profile.matchSingleMax + 0.06f && match.max <= 0.88f
        ) {
            learnAdaptive(snapshot, targetPose, embedding, depth3D.nosePlaneRatio)
        }

        return CODE_SUCCESS
    }

    private fun recordUnlockTime(now: Long) {
        val begin = scanBeginMs
        if (begin <= 0L) return
        val elapsed = (now - begin).coerceIn(0L, 60_000L)
        val count = prefs.getInt(KEY_STAT_COUNT, 0)
        val avg = prefs.getLong(KEY_STAT_AVG_MS, 0L)
        val newAvg = if (count == 0) elapsed else ((avg * 0.8) + (elapsed * 0.2)).toLong()
        prefs.edit()
            .putLong(KEY_STAT_LAST_MS, elapsed)
            .putLong(KEY_STAT_AVG_MS, newAvg)
            .putInt(KEY_STAT_COUNT, min(count + 1, 1_000_000))
            .apply()
    }

    private fun learnAdaptive(snapshot: List<FaceTemplate>, targetPose: Int, emb: FloatArray, nose: Float) {
        val list = ArrayList<FaceTemplate>(snapshot)
        if (list.size >= MAX_TEMPLATES) {
            val oldest = list.indexOfFirst { it.poseId >= 10 }
            if (oldest < 0) return
            list.removeAt(oldest)
        }
        list.add(FaceTemplate(10 + targetPose, emb, nose))
        // A queued learning job must never restore deleted or replaced templates.
        aiExecutor.execute {
            synchronized(storeLock) {
                if (templates === snapshot && saveTemplates(list, calibration)) templates = list
            }
        }
    }

    private fun <T> awaitResult(future: Future<T>, deadlineMs: Long): T? {
        val remaining = max(1L, deadlineMs - SystemClock.elapsedRealtime())
        return try {
            future.get(remaining, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            future.cancel(false)
            null
        }
    }

    private class MatchResult(val combined: Float, val max: Float, val noseRatio: Float)

    private fun matchScore(emb: FloatArray, targetPose: Int, list: List<FaceTemplate>): MatchResult {
        var maxScore = -1f
        var poseBest = 0f
        var originalBest = 0f
        var originalRatio = Float.NaN
        var first = -1f
        var second = -1f
        for (t in list) {
            val s = dot(emb, t.embedding)
            if (s > maxScore) maxScore = s
            if (t.poseId < 10 && s > originalBest) {
                originalBest = s
                originalRatio = t.noseRatio
            }
            val base = t.poseId % 10
            if ((base == targetPose || base == 4) && s > poseBest) poseBest = s
            if (s > first) {
                second = first
                first = s
            } else if (s > second) {
                second = s
            }
        }
        val top2 = if (second < 0f) 0f else (first + second) * 0.5f
        val combined = maxScore * 0.35f + poseBest * 0.30f + top2 * 0.35f
        return MatchResult(combined, originalBest, originalRatio)
    }

    private fun inferPoseBucket(yaw: Float, pitch: Float): Int {
        val reference = calibration
        return PoseCapture.bucket(yaw, pitch, reference[2], reference[3])
    }

    // ───────────────────────── العمق ثلاثي الأبعاد ─────────────────────────

    class FaceGeometry(
        val nosePlaneRatio: Float,
        val relief: Float,
        val plausible: Boolean
    )

    private fun submitMesh(d: DetectedFrame, active: () -> Boolean): Future<FaceGeometry?> =
        aiExecutor.submit(Callable<FaceGeometry?> { if (active()) measureGeometry(d) else null })

    private fun measureGeometry(d: DetectedFrame): FaceGeometry? {
        // ML Kit mesh expects a selfie-sized face. Transform the detection into the same crop.
        val box = Rect()
        val bitmap = cropSquare(d.bitmap, d.scaledBox, 1.58f, 256, box, d.roll)
        val timeout = if (warmedUp) 380L else 1500L
        val meshes = runCatching {
            Tasks.await(meshDetector.process(InputImage.fromBitmap(bitmap, 0)), timeout, TimeUnit.MILLISECONDS)
        }.getOrNull() ?: return null

        if (meshes.size != 1 || !box.contains(meshes[0].boundingBox.centerX(), meshes[0].boundingBox.centerY())) return null
        val pts = meshes[0].allPoints
        if (pts.size < 468) return null

        val faceWidth = max(1f, box.width().toFloat())
        val noseTipZ = pts[1].position.z
        val leftCheekZ = pts[234].position.z
        val rightCheekZ = pts[454].position.z
        val foreheadZ = pts[10].position.z
        val chinZ = pts[152].position.z
        val leftEyeZ = pts[33].position.z
        val rightEyeZ = pts[263].position.z

        val horizontalPlaneZ = (leftCheekZ + rightCheekZ) * 0.5f
        val horizontalRatio = (horizontalPlaneZ - noseTipZ) / faceWidth

        val verticalPlaneZ = (foreheadZ + chinZ) * 0.5f
        val verticalRatio = (verticalPlaneZ - noseTipZ) / faceWidth

        val eyeSocketRatio = (((leftEyeZ + rightEyeZ) * 0.5f) - noseTipZ) / faceWidth

        val plane = FloatArray(15)
        for (i in PLANE_INDICES.indices) {
            val point = pts[PLANE_INDICES[i]].position
            plane[3 * i] = point.x
            plane[3 * i + 1] = point.y
            plane[3 * i + 2] = point.z
        }
        val relief = PresentationChecks.relief(plane)
        val plausible = relief in .018f..0.65f && horizontalRatio >= MIN_3D_NOSE_PLANE_RATIO &&
                verticalRatio >= MIN_3D_VERTICAL_CURVE_RATIO &&
                eyeSocketRatio >= MIN_3D_EYE_SOCKET_RATIO

        return FaceGeometry(horizontalRatio, relief, plausible)
    }

    // ───────────────────────── نسيج الجلد والإضاءة ─────────────────────────

    private class SkinStats(val sharpness: Float, val chroma: Float, val luma: Float, val repeatingChroma: Boolean)

    private val skinPixels by lazy { IntArray(recInputSize * recInputSize) }

    private fun measureSkin(bitmap: Bitmap): SkinStats? {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = skinPixels
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        var laplacianSum = 0.0
        var count = 0
        var cbSum = 0.0
        var cbSqSum = 0.0
        var crSum = 0.0
        var crSqSum = 0.0
        var lumaSum = 0.0

        val startX = (w * 0.18f).toInt()
        val endX = (w * 0.82f).toInt()
        val startY = (h * 0.18f).toInt()
        val endY = (h * 0.82f).toInt()

        for (y in startY until endY step 2) {
            for (x in startX until endX step 2) {
                val p = pixels[y * w + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF

                val l = (pixels[y * w + (x - 1)] shr 8) and 0xFF
                val ri = (pixels[y * w + (x + 1)] shr 8) and 0xFF
                val t = (pixels[(y - 1) * w + x] shr 8) and 0xFF
                val bo = (pixels[(y + 1) * w + x] shr 8) and 0xFF
                laplacianSum += abs(4 * g - l - ri - t - bo)

                val cb = 128.0 - 0.168736 * r - 0.331264 * g + 0.5 * b
                val cr = 128.0 + 0.5 * r - 0.418688 * g - 0.081312 * b
                cbSum += cb
                cbSqSum += cb * cb
                crSum += cr
                crSqSum += cr * cr
                lumaSum += 0.299 * r + 0.587 * g + 0.114 * b
                count++
            }
        }

        if (count == 0) return null
        val sharpness = (laplacianSum / count).toFloat()
        val cbVar = max(0.0, (cbSqSum / count) - (cbSum / count).pow(2))
        val crVar = max(0.0, (crSqSum / count) - (crSum / count).pow(2))
        val chromaStd = sqrt((cbVar + crVar) * 0.5).toFloat()
        return SkinStats(sharpness, chromaStd, (lumaSum / count).toFloat(),
            PresentationChecks.repeatingChroma(pixels, w))
    }

    private fun updateSceneLuma(nv21: ByteArray, width: Int, height: Int): Float {
        val frameSize = width * height
        if (nv21.size < frameSize || frameSize <= 0) return lastFrameLuma
        var sum = 0L
        var samples = 0
        val step = 16
        var i = 0
        while (i < frameSize) {
            sum += (nv21[i].toInt() and 0xFF)
            samples++
            i += step
        }
        if (samples > 0) {
            lastFrameLuma = sum.toFloat() / samples.toFloat()
        }
        frameSeq++
        return lastFrameLuma
    }

    // ───────────────────────── الكشف والمحاذاة ─────────────────────────

    private class DetectedFrame(
        val bitmap: Bitmap,
        val scaledBox: Rect,
        val face: Face,
        val invScale: Float,
        val yaw: Float,
        val pitch: Float,
        val roll: Float,
        val leftEyeOpen: Float,
        val rightEyeOpen: Float,
        val allFacesCount: Int
    )

    private fun detectFastNV21(nv21: ByteArray, width: Int, height: Int, requestedRotation: Int,
                               locateOnly: Boolean = false, active: () -> Boolean = { true }): DetectedFrame? {
        fun locate(angle: Int): List<Face> {
            val input = InputImage.fromByteArray(nv21, width, height, angle, InputImage.IMAGE_FORMAT_NV21)
            return Tasks.await(faceDetector.process(input), if (warmedUp) 500L else 2000L, TimeUnit.MILLISECONDS)
        }
        var rot = orientations.first(requestedRotation)
        var faces = locate(rot)
        if (!active()) return null
        // Only a missing or sideways detection warrants another probe. Never shop
        // for a better score after a mismatch, multiple faces or a failed PAD check.
        val roll = faces.singleOrNull()?.headEulerAngleZ ?: 0f
        if (faces.isEmpty() || (faces.size == 1 && abs(roll) > 48f)) {
            rot = orientations.alternate(rot, roll)
            faces = locate(rot)
            if (!active()) return null
        }
        if (faces.isEmpty() || (faces.size == 1 && !(abs(faces.first().headEulerAngleZ) <= 48f))) {
            orientations.miss()
            return null
        }
        if (faces.size == 1) {
            if (orientations.found(rot)) {
                live.reset()
                session.onInconclusive()
                poseCapture.reset()
            }
            diagRotation = (rot - requestedRotation + 360) % 360
        }
        if (locateOnly) return null
        val primaryFace = faces.first()
        val step = if (primaryFace.boundingBox.width() >= 224) 2 else 1
        val pixels = (width / step) * (height / step)
        if (argbCache.size < pixels) argbCache = IntArray(pixels)
        CameraPixels.upright(nv21, width, height, step, rot, argbCache)
        val uprightWidth = (if (rot == 90 || rot == 270) height else width) / step
        val rotated = Bitmap.createBitmap(argbCache, uprightWidth, pixels / uprightWidth, Bitmap.Config.ARGB_8888)
        val invScale = 1f / step.toFloat()

        val b = primaryFace.boundingBox
        val scaledBox = Rect(
            (b.left * invScale).toInt(),
            (b.top * invScale).toInt(),
            (b.right * invScale).toInt(),
            (b.bottom * invScale).toInt()
        )
        return DetectedFrame(
            bitmap = rotated,
            scaledBox = scaledBox,
            face = primaryFace,
            invScale = invScale,
            yaw = primaryFace.headEulerAngleY,
            pitch = primaryFace.headEulerAngleX,
            roll = primaryFace.headEulerAngleZ,
            leftEyeOpen = primaryFace.leftEyeOpenProbability ?: -1f,
            rightEyeOpen = primaryFace.rightEyeOpenProbability ?: -1f,
            allFacesCount = faces.size
        )

    }

    /**
     * محاذاة قياسية: تحويل تشابه يُرسَم مباشرة في صورة size×size (لا دوران للصورة كاملة ولا انزياح).
     * العينان تُرتَّبان بحسب الإحداثي x لا بحسب اسم المعلم، فلا ينقلب الوجه أبداً.
     */
    private fun alignFace(d: DetectedFrame, size: Int): Bitmap? {
        val f = d.face
        val le = f.getLandmark(FaceLandmark.LEFT_EYE)?.position ?: return null
        val re = f.getLandmark(FaceLandmark.RIGHT_EYE)?.position ?: return null
        val ml = f.getLandmark(FaceLandmark.MOUTH_LEFT)?.position
        val mr = f.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position
        val inv = d.invScale

        val mouth: PointF? = if (ml != null && mr != null) {
            PointF((ml.x + mr.x) * 0.5f * inv, (ml.y + mr.y) * 0.5f * inv)
        } else null

        val t = SimilarityTransform.alignToArcFace(
            le.x * inv, le.y * inv, re.x * inv, re.y * inv,
            mouth != null, mouth?.x ?: 0f, mouth?.y ?: 0f
        ) ?: return null

        val m = Matrix()
        m.setValues(t.toMatrixValues())
        if (size != 112) m.postScale(size / 112f, size / 112f)

        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(d.bitmap, m, alignPaint)
        return out
    }

    /** قصّ مربع حول مركز الصندوق بمعامل scale، مرسوماً مباشرة في target×target. */
    private fun cropSquare(source: Bitmap, box: Rect, scale: Float, target: Int, mapped: Rect? = null, roll: Float = 0f): Bitmap {
        // Keep real context around the face. Black padding can dominate the PAD input.
        val side = min(min(source.width, source.height).toFloat(), max(box.width(), box.height()) * scale)
        val left = (box.exactCenterX() - side * .5f).coerceIn(0f, source.width - side)
        val top = (box.exactCenterY() - side * .5f).coerceIn(0f, source.height - side)
        val m = Matrix()
        m.postTranslate(-left, -top)
        val s = target / max(1f, side)
        m.postScale(s, s)
        // Roll about the face centre. Mirror edge samples outside the image,
        // avoiding artificial black wedges in the liveness crop.
        val tilted = abs(roll) >= 12f
        if (tilted) m.postRotate(roll, (box.exactCenterX() - left) * s, (box.exactCenterY() - top) * s)
        mapped?.set(((box.left-left)*s).toInt(), ((box.top-top)*s).toInt(),
            ((box.right-left)*s).toInt(), ((box.bottom-top)*s).toInt())
        val out = Bitmap.createBitmap(target, target, Bitmap.Config.ARGB_8888)
        if (tilted) {
            val mirror = android.graphics.Shader.TileMode.MIRROR
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            paint.shader = android.graphics.BitmapShader(source, mirror, mirror).apply { setLocalMatrix(m) }
            Canvas(out).drawPaint(paint)
        } else {
            Canvas(out).drawBitmap(source, m, cropPaint)
        }
        return out
    }

    private fun centroidOf(list: List<FaceTemplate>): FloatArray? {
        if (list.isEmpty()) return null
        val dim = list[0].embedding.size
        val sum = FloatArray(dim)
        for (tpl in list) {
            if (tpl.embedding.size == dim) {
                for (i in 0 until dim) sum[i] += tpl.embedding[i]
            }
        }
        return l2Normalize(sum)
    }

    // ───────────────────────── النماذج ─────────────────────────

    private fun runAntiSpoofing(bitmap: Bitmap): Float {
        val interpreter = antiSpoofInterpreter ?: return -1.0f
        val output = Array(1) { FloatArray(3) }
        synchronized(spoofLock) {
            interpreter.run(bitmapToFloatBuffer(bitmap, mode = 0, nchw = spoofNchw), output)
        }

        return LiveCheck.probability(output[0])
    }

    private fun extractEmbedding(bitmap: Bitmap): FloatArray? {
        val interpreter = recognizerInterpreter ?: return null
        val output = Array(1) { FloatArray(recOutputSize) }
        synchronized(recLock) {
            interpreter.run(bitmapToFloatBuffer(bitmap, mode = 2, nchw = false), output)
        }
        if (!output[0].all { it.isFinite() }) return null
        return l2Normalize(output[0])
    }

    /**
     * mode 2: RGB مطبَّع (x-127.5)/128 (نماذج MobileFaceNet). mode 0: BGR خام 0..255 (MiniFASNet).
     * nchw=true: مخطط قنوات متتالية [1,3,S,S] بدل [1,S,S,3].
     */
    private class Input(val side: Int) {
        val buffer: ByteBuffer = ByteBuffer.allocateDirect(12 * side * side).order(ByteOrder.nativeOrder())
        val pixels = IntArray(side * side)
        val values = FloatArray(3 * pixels.size)
        val floats = buffer.asFloatBuffer()

        fun wipe() {
            pixels.fill(0)
            values.fill(0f)
            floats.rewind()
            floats.put(values)
        }
    }
    private val padInput by lazy { Input(spoofInputSize) }
    private val faceInput by lazy { Input(recInputSize) }

    private fun bitmapToFloatBuffer(bitmap: Bitmap, mode: Int, nchw: Boolean): ByteBuffer {
        val size = bitmap.width
        val scratch = if (mode == 2) faceInput else padInput
        val buffer = scratch.buffer
        buffer.clear()
        val pixels = scratch.pixels
        bitmap.getPixels(pixels, 0, size, 0, 0, size, size)

        TensorPixels.pack(pixels, scratch.values, mode == 2, nchw)
        scratch.floats.rewind()
        scratch.floats.put(scratch.values)
        return buffer
    }

    private fun l2Normalize(vec: FloatArray): FloatArray {
        var s = 0.0
        for (v in vec) s += v.toDouble() * v
        val norm = sqrt(s).toFloat()
        return if (norm > 0f) FloatArray(vec.size) { vec[it] / norm } else vec
    }

    private fun dot(a: FloatArray, b: FloatArray): Float = VerifySession.dot(a, b)

    // ───────────────────────── تخزين القوالب (مشفّر إلزامياً) ─────────────────────────

    /** @return true فقط إذا كُتب الملف مشفّراً بنجاح. لا حفظ نصّي أبداً. */
    private fun saveTemplates(list: List<FaceTemplate>, stats: FloatArray, canCommit: () -> Boolean = { true }): Boolean {
        val dir = storageDir ?: return false
        val enc = encryptor ?: return false
        val saved: Boolean = synchronized(storeLock) {
            try {
                val raw = TemplateCodec.encode(
                    list.map { TemplateCodec.Entry(it.poseId, it.noseRatio, it.embedding) },
                    stats
                )
                val encrypted = try { enc.encrypt(raw) } finally { raw.fill(0) }
                if (encrypted == null || encrypted.isEmpty()) {
                    Log.e(TAG, "encryption unavailable: refusing to store templates in plaintext")
                    false
                } else {
                    writeAtomically(File(dir, DB_FILE_NAME), encrypted, canCommit)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save templates", e)
                false
            }
        }
        return saved
    }

    private fun writeAtomically(target: File, bytes: ByteArray, canCommit: () -> Boolean): Boolean {
        val tmp = File(target.parentFile, target.name + ".tmp")
        try {
            tmp.outputStream().use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            if (!canCommit()) return false
            android.system.Os.rename(tmp.absolutePath, target.absolutePath)
            return true
        } finally {
            tmp.delete()
        }
    }

    private fun loadTemplates() {
        val dir = storageDir ?: return
        migrateLegacyFiles(dir)
        val file = File(dir, DB_FILE_NAME)
        synchronized(storeLock) {
            if (!file.exists()) {
                templates = emptyList()
                return
            }
            try {
                val raw = encryptor?.decrypt(file.readBytes())
                if (raw == null || raw.isEmpty()) {
                    Log.e(TAG, "templates unreadable (decrypt failed): re-enrollment required")
                    templates = emptyList()
                    return
                }
                val decoded = try { TemplateCodec.decode(raw) } finally { raw.fill(0) }
                if (recognizerInterpreter != null && decoded.entries[0].embedding.size != recOutputSize) {
                    Log.e(TAG, "templates dim != model dim: re-enrollment required")
                    templates = emptyList()
                    return
                }
                templates = decoded.entries.map { FaceTemplate(it.poseId, it.embedding, it.noseRatio) }
                calibration = decoded.stats
            } catch (e: Exception) {
                // فشل مغلق: ملف تالف/معبوث به => لا قوالب (لا قبول جزئي أبداً)
                Log.e(TAG, "Failed to load templates (fail-closed)", e)
                templates = emptyList()
            }
        }
    }
}
