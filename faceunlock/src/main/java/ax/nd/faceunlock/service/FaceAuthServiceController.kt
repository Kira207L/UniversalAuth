package ax.nd.faceunlock.service

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import ax.nd.faceunlock.camera.CameraPolicy
import ax.nd.faceunlock.camera.FrontCamera
import android.view.Display
import androidx.camera.core.Camera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import ax.nd.faceunlock.backend.SmartFaceEngine
import ax.nd.faceunlock.camera.Nv21
import ax.nd.faceunlock.stub.biometrics.BiometricFaceConstants
import ax.nd.faceunlock.util.Util
import java.util.concurrent.Executors

interface FaceAuthServiceCallbacks {
    fun onAuthed(verifiedAt: Long)
    fun onError(errId: Int, message: String)
    fun onEnrollmentFrame() {}
    fun onFirstFrame(at: Long, mode: String) {}
}

/** One engine on a serial worker. Camera ownership and callbacks change only on main. */
object FaceRuntime {
    val worker = Executors.newSingleThreadExecutor()
    val main = Handler(Looper.getMainLooper())
    private var cached: SmartFaceEngine? = null
    // CameraX retains its own provider. Cache only stream metadata, never an open camera.
    private var cachedInfo: androidx.camera.core.CameraInfo? = null
    private var camera = FrontCamera()

    internal fun cameraProfile(provider: ProcessCameraProvider): FrontCamera {
        val info = CameraSelector.DEFAULT_FRONT_CAMERA.filter(provider.availableCameraInfos).first()
        if (info !== cachedInfo) {
            camera = runCatching { FrontCamera.probe(info) }.getOrDefault(FrontCamera())
            cachedInfo = info
        }
        return camera
    }
    var owner: FaceAuthServiceController.Scan? = null
        internal set

    internal fun engine(context: Context): SmartFaceEngine = cached ?: SmartFaceEngine(context).also {
        it.initStorage(context.getDir("faceunlock_data", 0).absolutePath, null)
        cached = it
    }

    @JvmStatic fun prepare(context: Context) {
        val app = context.applicationContext
        if (ContextCompat.checkSelfPermission(app, android.Manifest.permission.CAMERA)
            == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            runCatching {
                val future = ProcessCameraProvider.getInstance(app)
                future.addListener({ runCatching { cameraProfile(future.get()) } }, ContextCompat.getMainExecutor(app))
            }
        }
        worker.execute {
            runCatching { engine(app).warmUpAsync() }.onFailure { Log.e("FaceRuntime", "Warmup failed", it) }
        }
    }

    fun remove(context: Context, done: (Boolean) -> Unit) {
        val app = context.applicationContext
        owner?.stop()
        worker.execute {
            val ok = runCatching {
                engine(app).deleteAllTemplates()
                check(!SmartFaceEngine.hasTemplatesOnDisk(app.getDir("faceunlock_data", 0)))
                Util.setFaceUnlockAvailable(app)
            }.isSuccess
            main.post { done(ok) }
        }
    }
}

class FaceAuthServiceController(
    context: Context,
    private val cb: FaceAuthServiceCallbacks,
    private val preview: PreviewView? = null,
    private val feedback: SmartFaceEngine.VerificationFeedbackListener? = null
) {
    private val app = context.applicationContext
    private val main = FaceRuntime.main
    private val displays = app.getSystemService(DisplayManager::class.java)
    private var current: Scan? = null

    fun start() {
        stop()
        if (ContextCompat.checkSelfPermission(app, android.Manifest.permission.CAMERA)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            cb.onError(5, "اسمح للتطبيق باستخدام الكاميرا وأعد المحاولة")
            return
        }
        if (Util.isFaceUnlockDisabledByDPM(app)) {
            cb.onError(5, "التعرّف معطّل بسياسة الجهاز")
            return
        }
        FaceRuntime.owner?.fail("توقفت الجلسة لبدء مسح جديد")
        val scan = Scan()
        current = scan
        FaceRuntime.owner = scan
        scan.open()
    }

    fun stop() { current?.stop() }

    inner class Scan : LifecycleOwner, DisplayManager.DisplayListener {
        private val registry = LifecycleRegistry(this)
        override fun getLifecycle(): Lifecycle = registry
        private val started = SystemClock.elapsedRealtime()
        private var provider: ProcessCameraProvider? = null
        private var analysis: ImageAnalysis? = null
        private var camera: Camera? = null
        private var metered = false
        private var livePreview: Preview? = null
        private var pixels = ByteArray(0)
        private var retried = false
        @Volatile private var running = true
        @Volatile private var lastFrame = 0L
        private var waitingSince = 0L
        @Volatile private var binding = 0
        @Volatile private var previewReady = false
        private var prepared = false
        private var lastCaptureNanos = -1L
        @Volatile private var profile = FrontCamera()
        @Volatile private var reportedFrame = false
        @Volatile private var finished = false
        private val timeout = Runnable {
            if (running) fail("انتهت المهلة", BiometricFaceConstants.FACE_ERROR_TIMEOUT)
        }
        private val watchdog = object : Runnable {
            override fun run() {
                if (!running || finished) return
                val now = SystemClock.elapsedRealtime()
                val ready = preview == null || preview.previewStreamState.value == PreviewView.StreamState.STREAMING
                if (ready) waitingSince = now
                // A stuck camera on rapid relock should be retried within even
                // the three-second budget. Do not restart a slow running model.
                val stalled = if (preview == null && !reportedFrame) 1050L else 2200L
                if (now - lastFrame >= stalled || now - waitingSince >= 2200) retryOrFail()
                else main.postDelayed(this, 300)
            }
        }

        private fun retryOrFail() {
            if (retried) return fail("تعذّر بدء الكاميرا. أغلق أي تطبيق يستخدمها ثم أعد المحاولة")
            retried = true
            detachCamera()
            // A rebound camera must not inherit a partial match or an unfinished blink.
            FaceRuntime.worker.execute {
                if (prepared) FaceRuntime.engine(app).endScan()
                prepared = false
                lastCaptureNanos = -1L
                reportedFrame = false
            }
            main.postDelayed({ if (running) bindCamera() }, 180)
        }

        fun open() {
            registry.currentState = Lifecycle.State.RESUMED
            displays.registerDisplayListener(this, main)
            main.postDelayed(timeout, if (preview == null) SmartFaceEngine.scanDurationMs(app) else 90_000L)
            val future = runCatching { ProcessCameraProvider.getInstance(app) }.getOrElse {
                return fail("تعذّر الاتصال بالكاميرا")
            }
            future.addListener({
                if (!running) return@addListener
                try {
                    provider = future.get()
                    bindCamera()
                } catch (e: Exception) {
                    Log.w("FaceScan", "Camera initialization failed", e)
                    fail("تعذّر تشغيل الكاميرا")
                }
            }, ContextCompat.getMainExecutor(app))
        }

        private fun rotation() = displays.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: 0

        @Suppress("DEPRECATION")
        private fun bindCamera() {
            val id = ++binding
            lastFrame = SystemClock.elapsedRealtime()
            waitingSince = lastFrame
            profile = if (retried) FrontCamera() else
                runCatching { FaceRuntime.cameraProfile(checkNotNull(provider)) }.getOrDefault(FrontCamera())
            val stream = try {
                val builder = ImageAnalysis.Builder()
                    .setTargetRotation(rotation())
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                profile.configure(builder, preview != null)
                builder.build()
            } catch (e: Exception) {
                Log.w("FaceScan", "Unsupported stream configuration", e)
                return retryOrFail()
            }
            analysis = stream
            val uses = mutableListOf<UseCase>(stream)
            if (preview != null) {
                preview.previewStreamState.observe(this) { state ->
                    previewReady = state == PreviewView.StreamState.STREAMING
                }
                livePreview = Preview.Builder().setTargetRotation(rotation()).build().also {
                    it.setSurfaceProvider(preview.surfaceProvider)
                    uses.add(it)
                }
            }
            stream.setAnalyzer(FaceRuntime.worker) { image ->
                try {
                    if (running && id == binding && !finished) {
                        if (preview == null || previewReady) process(image, id)
                    }
                } catch (e: Exception) {
                    Log.e("FaceScan", "Frame processing failed", e)
                    main.post { if (id == binding) fail("تعذّر تحليل الصورة. أعد المحاولة") }
                } finally {
                    image.close()
                }
            }
            try {
                camera = provider!!.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, *uses.toTypedArray())
                main.postDelayed(watchdog, if (preview == null) 1080 else 1800)
            } catch (e: Exception) {
                Log.w("FaceScan", "Binding failed", e)
                retryOrFail()
            }
        }

        // One AE region per binding. Leave focus alone, including fixed-focus tablets.
        // No gain, skin smoothing or generated detail is applied to model inputs.
        private fun meterFace(x: Float, y: Float, rotation: Int, id: Int) {
            if (!running || id != binding || finished || metered || retried) return
            val device = camera ?: return
            val stream = analysis ?: return
            val point = CameraPolicy.sensorPoint(x, y, rotation) ?: return
            metered = true
            runCatching {
                val factory = SurfaceOrientedMeteringPointFactory(1f, 1f, stream)
                val action = FocusMeteringAction.Builder(factory.createPoint(point[0], point[1], .30f),
                    FocusMeteringAction.FLAG_AE).build()
                if (device.cameraInfo.isFocusMeteringSupported(action)) {
                    device.cameraControl.startFocusAndMetering(action)
                    if (feedback != null) WakeReport.meteringRequested()
                }
            }
        }

        private fun process(frame: ImageProxy, id: Int) {
            val timestamp = frame.imageInfo.timestamp
            if (!CameraPolicy.currentFrame(timestamp, lastCaptureNanos,
                    SystemClock.elapsedRealtimeNanos(), profile.realtime)) return
            lastCaptureNanos = timestamp
            val at = SystemClock.elapsedRealtime()
            lastFrame = at
            if (!reportedFrame) {
                reportedFrame = true
                val mode = "دقة التحليل الفعلية  ${frame.width} × ${frame.height}" +
                    if (retried) " • إعدادات احتياطية" else ""
                main.post { if (running && id == binding) cb.onFirstFrame(at, mode) }
            }
            val engine = FaceRuntime.engine(app)
            if (!prepared) {
                if (!engine.isOperational() || (preview == null && !engine.hasEnrolledFace())) {
                    finished = true
                    main.post { fail("تحقّق من النماذج وبيانات الوجه في الإعدادات") }
                    return
                }
                engine.onScanStart(started)
                engine.feedbackListener = feedback?.let { listener ->
                    object : SmartFaceEngine.VerificationFeedbackListener {
                        override fun onScanningState(faceDetected: Boolean, confidence: Float) {
                            if (running && binding == id) listener.onScanningState(faceDetected, confidence)
                        }
                        override fun onFrameStats(meanLuma: Float, faceLuma: Float) {
                            if (running && binding == id) listener.onFrameStats(meanLuma, faceLuma)
                        }
                        override fun onMeteringPoint(x: Float, y: Float, rotation: Int) {
                            main.post { meterFace(x, y, rotation, id) }
                        }
                        override fun onVerifyRejected(reasonCode: Int) {
                            if (running && binding == id) listener.onVerifyRejected(reasonCode)
                        }
                    }
                }
                prepared = true
            }
            val w = frame.width
            val h = frame.height
            val area = w * h
            if (pixels.size != area * 3 / 2) pixels = ByteArray(area * 3 / 2)
            frame.planes.forEachIndexed { i, plane ->
                val step = if (i == 0) 1 else 2
                Nv21.plane(plane.buffer, plane.rowStride, plane.pixelStride, w / step, h / step,
                    pixels, if (i == 0) 0 else area + 2 - i, step)
            }
            val rotation = frame.imageInfo.rotationDegrees
            val result = if (preview != null) {
                engine.enrollFrame(pixels, w, h, rotation) { running && id == binding }
            } else engine.verifyFrame(pixels, w, h, rotation) { running && binding == id }
            if (id != binding || !running) return
            if (feedback != null && preview == null) {
                val stage = SmartFaceEngine.diagStage
                val rotationCorrection = SmartFaceEngine.diagRotation
                main.post {
                    if (running && id == binding) WakeReport.analysis(stage, rotationCorrection)
                }
            }
            if (result == SmartFaceEngine.CODE_SUCCESS) {
                val verifiedAt = SystemClock.elapsedRealtime()
                finished = true
                if (preview != null) Util.setFaceUnlockAvailable(app)
                main.post {
                    if (running && id == binding) {
                        // Dispatch once before synchronous CameraX teardown. finished
                        // already prevents any further frames from being accepted.
                        if (preview == null && feedback != null) {
                            try { cb.onAuthed(verifiedAt) } finally { stop() }
                        } else {
                            stop()
                            cb.onAuthed(verifiedAt)
                        }
                    }
                }
            } else if (preview != null && SmartFaceEngine.currentEnrollError) {
                finished = true
                main.post { fail(SmartFaceEngine.currentEnrollHint) }
            } else if (preview != null) {
                main.post { if (running) cb.onEnrollmentFrame() }
            }
        }

        fun fail(message: String, code: Int = 5) {
            if (!running) return
            stop()
            cb.onError(code, message)
        }

        private fun detachCamera() {
            binding++
            main.removeCallbacks(watchdog)
            preview?.previewStreamState?.removeObservers(this)
            previewReady = false
            runCatching {
                analysis?.clearAnalyzer()
                provider?.unbind(*listOfNotNull<UseCase>(analysis, livePreview).toTypedArray())
            }.onFailure { Log.w("FaceScan", "Camera detach failed", it) }
            analysis = null
            camera = null
            metered = false
            livePreview = null
        }

        fun stop() {
            if (!running) return
            running = false
            main.removeCallbacks(timeout)
            displays.unregisterDisplayListener(this)
            detachCamera()
            registry.currentState = Lifecycle.State.DESTROYED
            if (FaceRuntime.owner === this) FaceRuntime.owner = null
            current = null
            FaceRuntime.worker.execute {
                pixels.fill(0)
                if (prepared) {
                    val engine = FaceRuntime.engine(app)
                    engine.endScan()
                }
            }
        }

        override fun onDisplayChanged(id: Int) {
            if (id == Display.DEFAULT_DISPLAY && running) {
                val angle = rotation()
                analysis?.let { if (it.targetRotation != angle) it.targetRotation = angle }
                livePreview?.let { if (it.targetRotation != angle) it.targetRotation = angle }
            }
        }
        override fun onDisplayAdded(id: Int) {}
        override fun onDisplayRemoved(id: Int) {}
    }
}
