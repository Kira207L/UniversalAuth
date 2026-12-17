package ax.nd.faceunlock;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;


import ax.nd.faceunlock.backend.SmartFaceEngine;
import ax.nd.faceunlock.camera.CameraFaceEnrollController;
import ax.nd.faceunlock.overlay.EnrollRingView;
import ax.nd.faceunlock.service.FaceAuthService;
import ax.nd.faceunlock.stub.ContextShim;
import ax.nd.faceunlock.stub.biometrics.BiometricFaceConstants;
import ax.nd.faceunlock.stub.face.FaceManager;
import ax.nd.faceunlock.util.SharedUtil;
import ax.nd.faceunlock.util.Util;

import static ax.nd.faceunlock.FaceConstants.MG_UNLOCK_FAILED;

import com.android.internal.util.custom.faceunlock.IFaceService;
import com.android.internal.util.custom.faceunlock.IFaceServiceReceiver;

public class FaceEnrollActivity extends FaceBaseActivity {
    private static final String TAG = FaceEnrollActivity.class.getSimpleName();
    protected Handler mHandler;
    protected HandlerThread mHandlerThread;
    protected CancellationSignal mEnrollmentCancel = new CancellationSignal();
    protected SharedUtil mSharedUtil;
    private TextView mFaceEnrollMsg;
    private TextView mStepBadgeText;
    private EnrollRingView mRingView;
    private int mPrimaryTextColor = Color.BLACK;
    private static final int ERROR_RED = Color.parseColor("#FF3B30");
    private FrameLayout mRootFrame;
    private boolean mHasCameraPermission = false;
    private CameraFaceEnrollController mCameraEnrollService;
    private FaceManager mFaceManager;
    private boolean mIsActivityPaused = false;
    private android.view.SurfaceView mSurface;
    private boolean mIsDarkTheme = false;

    private final CameraFaceEnrollController.CameraCallback mCameraCallback = new CameraFaceEnrollController.CameraCallback() {
        @Override
        public int handleSaveFeature(byte[] bArr, int i, int i2, int i3) {
            return -1;
        }

        @SuppressWarnings("deprecation")
        @Override
        public void setDetectArea(Camera.Size size) {
            if (size == null) return;
            runOnUiThread(() -> {
                if (mSurface == null || mIsActivityPaused) return;
                ViewGroup.LayoutParams lp = mSurface.getLayoutParams();
                int side = Math.min(lp.width, lp.height);
                boolean portrait = mCameraEnrollService != null && mCameraEnrollService.isPortraitPreview();
                int longSide = Math.round(side * (float) size.width / size.height);
                lp.width = portrait ? side : longSide;
                lp.height = portrait ? longSide : side;
                mSurface.setLayoutParams(lp);
            });
        }

        @Override
        public void handleSaveFeatureResult(int error) {
            runOnUiThread(FaceEnrollActivity.this::syncProgressUi);
        }

        @Override
        public void onTimeout() {
            if (!isFinishing() && !isDestroyed()) {
                if (!mIsActivityPaused) {
                    Intent intent = new Intent();
                    intent.setClass(FaceEnrollActivity.this, FaceTryAgain.class);
                    parseIntent(intent);
                    startActivity(intent);
                }
                finish();
            }
        }

        @Override
        public void onCameraError() {
            if (!isFinishing() && !isDestroyed()) {
                if (!mIsActivityPaused) {
                    Intent intent = new Intent();
                    intent.setClass(FaceEnrollActivity.this, FaceTryAgain.class);
                    parseIntent(intent);
                    startActivity(intent);
                }
                finish();
            }
        }

        @Override
        public void onFaceDetected() {
            runOnUiThread(FaceEnrollActivity.this::syncProgressUi);
        }
    };

    private final FaceManager.EnrollmentCallback mEnrollmentCallback = new FaceManager.EnrollmentCallback() {
        @Override
        public void onEnrollmentProgress(int i) {
            runOnUiThread(() -> {
                if (i == 0) {
                    SmartFaceEngine.currentEnrollPercent = 100f;
                    SmartFaceEngine.currentEnrollStage = 4;
                }
                syncProgressUi();
                if (i == 0) {
                    new Handler(Looper.getMainLooper()).postDelayed(() -> {
                        if (!isDestroyed() && !isFinishing()) {
                            startFinishActivity();
                        }
                    }, 650);
                }
            });
        }

        @Override
        public void onEnrollmentHelp(int i, final CharSequence charSequence) {
            runOnUiThread(FaceEnrollActivity.this::syncProgressUi);
        }

        @Override
        public void onEnrollmentError(int i, CharSequence charSequence) {
            if (!mIsActivityPaused) {
                Intent intent = new Intent();
                intent.setClass(FaceEnrollActivity.this, FaceTryAgain.class);
                if (i != MG_UNLOCK_FAILED) {
                    parseIntent(intent);
                } else {
                    setResult(-1);
                }
                startActivity(intent);
            }
            finish();
        }
    };

    @Override
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        mIsDarkTheme = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        mSharedUtil = new SharedUtil(this);
        SmartFaceEngine.currentEnrollPercent = 0f;
        SmartFaceEngine.currentEnrollStage = 0;
        SmartFaceEngine.currentEnrollHint = "انظر مباشرة إلى الكاميرا";
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);

        int bg = mIsDarkTheme ? Color.parseColor("#000000") : Color.parseColor("#F5F5F7");
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        if (!mIsDarkTheme) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        }

        mHasCameraPermission = false;
        mFaceManager = new ContextShim(this).getSystemService(FaceManager.class);
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != 0) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 0);
            return;
        }
        synchronized (this) {
            mHasCameraPermission = true;
        }
    }

    boolean enrollCalled = false;
    private final ServiceConnection faceAuthConn = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName componentName, IBinder iBinder) {
            IFaceServiceReceiver authCallback = new IFaceServiceReceiver.Stub() {
                @Override
                public void onEnrollResult(int faceId, int userId, int remaining) throws RemoteException {
                    mEnrollmentCallback.onEnrollmentProgress(remaining);
                }

                @Override
                public void onAuthenticated(int faceId, int userId, byte[] token) {
                }

                @Override
                public void onError(int error, int vendorCode) throws RemoteException {
                    int clientErrId = FaceManager.calcClientMsgId(error, vendorCode);
                    String message = FaceManager.getErrorString(FaceEnrollActivity.this, error, vendorCode);
                    mEnrollmentCallback.onEnrollmentError(clientErrId, message);
                }

                @Override
                public void onRemoved(int[] faceIds, int userId) {
                }

                @Override
                public void onEnumerate(int[] faceIds, int userId) {
                }
            };
            IFaceService authBinder = (IFaceService) iBinder;
            try {
                authBinder.setCallback(authCallback);
            } catch (RemoteException e) {
                Log.e(TAG, "Callback setup error!", e);
            }

            if (!enrollCalled) {
                enrollCalled = true;
                try {
                    authBinder.enroll(new byte[]{0}, 90, new int[]{1});
                } catch (RemoteException e) {
                    try {
                        authCallback.onError(BiometricFaceConstants.FACE_ERROR_UNKNOWN, 0);
                    } catch (RemoteException ignored) {
                    }
                }
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName componentName) {
        }
    };

    private void init() {
        int pageBg = mIsDarkTheme ? Color.parseColor("#000000") : Color.parseColor("#F5F5F7");
        int primaryText = mIsDarkTheme ? Color.parseColor("#FFFFFF") : Color.parseColor("#1D1D1F");
        int pillBg = mIsDarkTheme ? Color.parseColor("#1C1C1E") : Color.parseColor("#E5E5EA");
        int appleBlue = mIsDarkTheme ? Color.parseColor("#0A84FF") : Color.parseColor("#007AFF");
        mPrimaryTextColor = primaryText;

        mRootFrame = new FrameLayout(this);
        mRootFrame.setBackgroundColor(pageBg);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(12), dp(36), dp(12), dp(32));
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        View topSpacer = new View(this);
        topSpacer.setLayoutParams(new LinearLayout.LayoutParams(1, 0, 0.75f));
        root.addView(topSpacer);

        android.util.DisplayMetrics screen = getResources().getDisplayMetrics();
        int outerRingSize = Math.min(dp(460), Math.min(screen.widthPixels - dp(24),
                Math.max(dp(182), screen.heightPixels - dp(265))));
        int camCircleSize = outerRingSize - dp(30);

        FrameLayout cameraRingContainer = new FrameLayout(this);
        cameraRingContainer.setLayoutParams(new LinearLayout.LayoutParams(outerRingSize, outerRingSize));

        mSurface = new android.view.SurfaceView(this);
        mSurface.setSecure(true);
        cameraRingContainer.addView(mSurface, new FrameLayout.LayoutParams(
                camCircleSize, camCircleSize * 4 / 3, Gravity.CENTER));

        // قناع خارجي بلون الخلفية لضمان حواف دائرية مثالية دون تصغير الكاميرا
        CircularOuterMaskView maskView = new CircularOuterMaskView(this, pageBg, camCircleSize);
        cameraRingContainer.addView(maskView, new FrameLayout.LayoutParams(outerRingSize, outerRingSize, Gravity.CENTER));

        // حلقة العلامات المتحركة (يمين، يسار، فوق، تحت) تضيء مع حركة الرأس الفعلية
        mRingView = new EnrollRingView(this, mIsDarkTheme);
        cameraRingContainer.addView(mRingView, new FrameLayout.LayoutParams(outerRingSize, outerRingSize, Gravity.CENTER));

        root.addView(cameraRingContainer);

        mFaceEnrollMsg = new TextView(this);
        mFaceEnrollMsg.setText(SmartFaceEngine.currentEnrollHint);
        mFaceEnrollMsg.setTextSize(18f);
        mFaceEnrollMsg.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        mFaceEnrollMsg.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        mFaceEnrollMsg.setTextColor(primaryText);
        mFaceEnrollMsg.setGravity(Gravity.CENTER);
        mFaceEnrollMsg.setPadding(dp(16), dp(26), dp(16), dp(6));
        root.addView(mFaceEnrollMsg);

        mStepBadgeText = new TextView(this);
        mStepBadgeText.setText("الزاوية 1 من 4");
        mStepBadgeText.setTextSize(13.5f);
        mStepBadgeText.setTextColor(appleBlue);
        mStepBadgeText.setGravity(Gravity.CENTER);
        root.addView(mStepBadgeText);

        View bottomSpacer = new View(this);
        bottomSpacer.setLayoutParams(new LinearLayout.LayoutParams(1, 0, 1.0f));
        root.addView(bottomSpacer);

        TextView cancelPillBtn = new TextView(this);
        cancelPillBtn.setText("إلغاء الإعداد");
        cancelPillBtn.setTextSize(15.5f);
        cancelPillBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        cancelPillBtn.setTextColor(primaryText);
        cancelPillBtn.setGravity(Gravity.CENTER);
        cancelPillBtn.setPadding(dp(36), dp(14), dp(36), dp(14));
        GradientDrawable pillDrawable = new GradientDrawable();
        pillDrawable.setColor(pillBg);
        pillDrawable.setCornerRadius(dp(26));
        cancelPillBtn.setBackground(pillDrawable);
        cancelPillBtn.setOnClickListener(v -> {
            setResult(0);
            finish();
        });
        root.addView(cancelPillBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mRootFrame.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(mRootFrame);
        syncProgressUi();

        final View preview = mSurface;
        preview.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!isFinishing() && !isDestroyed() && !mIsActivityPaused && mSurface == preview) {
                    syncProgressUi();
                    preview.postDelayed(this, 100);
                }
            }
        }, 100);

        if (mCameraEnrollService == null) {
            mCameraEnrollService = CameraFaceEnrollController.getInstance();
            mCameraEnrollService.setSurfaceHolder(mSurface.getHolder());
        }

        enrollCalled = false;
        bindService(new Intent(this, FaceAuthService.class), faceAuthConn, Context.BIND_AUTO_CREATE);
        mCameraEnrollService.start(mCameraCallback, 45000);
    }

    private void syncProgressUi() {
        int stage = SmartFaceEngine.currentEnrollStage;

        if (mRingView != null) {
            mRingView.update(stage,
                    SmartFaceEngine.currentEnrollFaceFound,
                    SmartFaceEngine.currentEnrollYaw,
                    SmartFaceEngine.currentEnrollPitch,
                    SmartFaceEngine.currentEnrollYawSign,
                    SmartFaceEngine.currentEnrollError);
        }
        if (mFaceEnrollMsg != null) {
            if (!android.text.TextUtils.equals(mFaceEnrollMsg.getText(), SmartFaceEngine.currentEnrollHint)) {
                mFaceEnrollMsg.setText(SmartFaceEngine.currentEnrollHint);
            }
            mFaceEnrollMsg.setTextColor(SmartFaceEngine.currentEnrollError ? ERROR_RED : mPrimaryTextColor);
        }
        if (mStepBadgeText != null) {
            int step = Math.min(stage + 1, 4);
            mStepBadgeText.setText(stage >= 4 ? "اكتملت الزوايا الأربع" : ("الزاوية " + step + " من 4"));
        }
    }

    private int dp(int val) {
        return (int) (val * getResources().getDisplayMetrics().density);
    }

    private static class CircularOuterMaskView extends View {
        private final Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clipPath = new Path();
        private final float circleDiameter;

        CircularOuterMaskView(Context ctx, int bgColor, float circleDiameter) {
            super(ctx);
            this.circleDiameter = circleDiameter;
            maskPaint.setColor(bgColor);
            maskPaint.setStyle(Paint.Style.FILL);
            clipPath.setFillType(Path.FillType.EVEN_ODD);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            clipPath.reset();
            clipPath.addRect(0f, 0f, w, h, Path.Direction.CW);
            clipPath.addCircle(w * 0.5f, h * 0.5f, circleDiameter * 0.5f, Path.Direction.CW);
            canvas.drawPath(clipPath, maskPaint);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mHandler != null && mHandlerThread != null) {
            mHandler.post(() -> mHandlerThread.quit());
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        mIsActivityPaused = true;
        if (mCameraEnrollService != null) {
            mCameraEnrollService.setSurfaceHolder(null);
            mCameraEnrollService.stop(mCameraCallback);
            mCameraEnrollService = null;
        }
        mEnrollmentCancel.cancel();
        try {
            unbindService(faceAuthConn);
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        mIsActivityPaused = false;
        synchronized (this) {
            if (mHasCameraPermission) {
                init();
            }
        }
    }

    private void showPermissionRequiredDialog() {
        new AlertDialog.Builder(this, R.style.AppTheme_AlertDialog)
                .setTitle(R.string.perm_required_alert_title)
                .setMessage(R.string.perm_required_alert_msg)
                .setPositiveButton(R.string.perm_required_alert_button_app_info,
                        (dialogInterface, i) -> Util.jumpToAppInfo(this, 2)).setOnCancelListener(dialogInterface -> finish()).show();
    }

    private void startFinishActivity() {
        Intent intent = new Intent();
        intent.setClass(this, FaceFinish.class);
        intent.putExtra(SetupFaceIntroActivity.EXTRA_ENROLL_SUCCESS, true);
        startActivityForResult(intent, 1);
    }

    @Override
    protected void onActivityResult(int i, int i2, Intent intent) {
        super.onActivityResult(i, i2, intent);
        if (i == 1) {
            setResult(i2);
            finish();
        } else if (i == 2 && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == 0) {
            synchronized (this) {
                mHasCameraPermission = true;
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int i, String[] strArr, int[] iArr) {
        if (i == 0 && SetupFaceIntroActivity.hasAllPermissionsGranted(iArr)) {
            synchronized (this) {
                mHasCameraPermission = true;
            }
        } else if (!ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.CAMERA)) {
            showPermissionRequiredDialog();
        } else {
            finish();
        }
    }
}
