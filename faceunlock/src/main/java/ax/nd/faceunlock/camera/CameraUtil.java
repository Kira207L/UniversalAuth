package ax.nd.faceunlock.camera;

import android.content.Context;
import android.hardware.Camera;

import ax.nd.faceunlock.R;

import java.util.ArrayList;
import java.util.List;

public class CameraUtil {
    @SuppressWarnings("deprecation")
    public static Camera.Size calBestPreviewSize(Camera.Parameters parameters, final int i, final int i2) {
        List<Camera.Size> supportedPreviewSizes = parameters.getSupportedPreviewSizes();
        ArrayList<Camera.Size> arrayList = new ArrayList<>();
        for (Camera.Size size : supportedPreviewSizes) {
            if (size.width > size.height) {
                arrayList.add(size);
            }
        }
        arrayList.sort((size, size2) -> Math.abs((size.width * size.height) - (i * i2)) - Math.abs((size2.width * size2.height) - (i * i2)));
        return arrayList.get(0);
    }

    @SuppressWarnings("deprecation")
    public static int imageRotation(Context context, int id) {
        Camera.CameraInfo info = new Camera.CameraInfo();
        Camera.getCameraInfo(id, info);
        int rotation = context.getSystemService(android.view.WindowManager.class)
                .getDefaultDisplay().getRotation() * 90;
        return (info.orientation + rotation) % 360;
    }

    @SuppressWarnings("deprecation")
    public static int getFrontFacingCameraId(Context context) {
        int overrideCamId = context.getResources().getInteger(R.integer.override_front_cam_id);
        if (overrideCamId != -1){
            return overrideCamId;
        }
        // Camera.open(int) requires legacy numeric IDs, not camera2 logical IDs.
        Camera.CameraInfo info = new Camera.CameraInfo();
        for (int id = 0; id < Camera.getNumberOfCameras(); id++) {
            Camera.getCameraInfo(id, info);
            if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) return id;
        }
        return -1;
    }
}
