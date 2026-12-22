package ax.nd.faceunlock.camera

import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics as Info
import android.hardware.camera2.CaptureRequest
import android.util.Range
import android.util.Size
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy

/** Probe the actual front camera exposed by the ROM. Never assume a particular Samsung HAL. */
internal class FrontCamera(
    val scanSize: Size = Size(640, 480),
    val enrollSize: Size = Size(640, 480),
    val realtime: Boolean = false,
    private val exposure: Range<Int>? = null,
    private val continuousFocus: Boolean = false
) {
    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    fun configure(builder: ImageAnalysis.Builder, enroll: Boolean) {
        val target = if (enroll) enrollSize else scanSize
        builder.setResolutionSelector(ResolutionSelector.Builder()
            .setResolutionStrategy(ResolutionStrategy(target, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
            .build())
        val request = Camera2Interop.Extender(builder)
        exposure?.let { request.setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
        if (continuousFocus) {
            request.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        }
    }

    companion object {
        @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
        fun probe(info: CameraInfo): FrontCamera {
            val camera = Camera2CameraInfo.from(info)
            val map = camera.getCameraCharacteristic(Info.SCALER_STREAM_CONFIGURATION_MAP)
            val format = ImageFormat.YUV_420_888
            val modes = map?.getOutputSizes(format)?.map { size ->
                size to runCatching { map.getOutputMinFrameDuration(format, size) }.getOrDefault(0L)
            }.orEmpty()
            fun target(enroll: Boolean) = modes.filter { (size, ns) ->
                CameraPolicy.eligible(size.width, size.height, ns, enroll)
            }.maxByOrNull { it.first.width }?.first ?: Size(640, 480)
            val exposure = camera.getCameraCharacteristic(Info.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                ?.filter { CameraPolicy.suitableExposure(it.lower, it.upper) }
                ?.minByOrNull { kotlin.math.abs(it.lower - 15) }
            val autofocus = (camera.getCameraCharacteristic(Info.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f) > 0f &&
                camera.getCameraCharacteristic(Info.CONTROL_AF_AVAILABLE_MODES)
                    ?.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) == true
            return FrontCamera(target(false), target(true),
                camera.getCameraCharacteristic(Info.SENSOR_INFO_TIMESTAMP_SOURCE) == Info.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME,
                exposure, autofocus)
        }
    }
}
