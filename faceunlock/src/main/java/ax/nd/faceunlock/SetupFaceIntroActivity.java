package ax.nd.faceunlock;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;

import android.os.Bundle;
import android.util.Log;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import ax.nd.faceunlock.util.NotificationUtils;
import ax.nd.faceunlock.util.Util;

public class SetupFaceIntroActivity extends android.app.Activity {
    public static final String EXTRA_ENROLL_SUCCESS = "extra_enroll_success";
    private static final String TAG = SetupFaceIntroActivity.class.getSimpleName();

    public static boolean hasAllPermissionsGranted(int[] iArr) {
        if (iArr.length == 0) return false;
        for (int i : iArr) {
            if (i == -1) {
                return false;
            }
        }
        return true;
    }

    @Override
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        NotificationUtils.cancelNotification(this);
        showGuide();
    }

    private void showGuide() {
        boolean dark = Util.isNightModeEnabled(this);
        int bg = dark ? 0xff000000 : 0xfff5f5f7;
        int ink = dark ? 0xffffffff : 0xff1d1d1f;
        int muted = dark ? 0xffb3b3bd : 0xff555560;
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        if (!dark) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        scroll.setFillViewport(true);
        LinearLayout page = new LinearLayout(this);
        page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER);
        page.setPadding(dp(22), dp(54), dp(22), dp(40));
        scroll.addView(page);
        page.addView(label("◉", 46, 0xff0a84ff));
        page.addView(label("إعداد الوجه", 29, ink));
        page.addView(label("أربع زوايا في إضاءة متوازنة", 16, muted));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(14), dp(18), dp(14));
        card.setBackground(round(dark ? 0xff1c1c1e : 0xffffffff));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(24), 0, dp(20));
        page.addView(card, lp);
        for (String line : new String[]{"١   أمسك الجهاز كعادتك وانظر إلى الشاشة بعينين مفتوحتين.",
                "٢   حرّك رأسك قليلًا يمينًا ويسارًا ولأعلى ولأسفل بأي ترتيب.",
                "٣   ثبّت رأسك لحظة حتى يتحوّل القوس إلى الأخضر. يمكنك تفعيل الرمش عند الفتح من الإعدادات."}) {
            TextView step = label(line, 16, ink);
            step.setGravity(Gravity.START);
            card.addView(step, -1, -2);
        }
        page.addView(label("تُحفظ بصمة وجهك مشفّرة على الجهاز. الكاميرا العادية قد تُخدع بصور أو فيديو.", 14, muted));
        TextView begin = label("بدء التسجيل", 17, Color.WHITE);
        begin.setBackground(round(0xff0066dc));
        begin.setMinHeight(dp(52));
        begin.setOnClickListener(v -> preInit());
        page.addView(begin, -1, -2);
        TextView cancel = label("إلغاء", 16, muted);
        cancel.setMinHeight(dp(50));
        cancel.setOnClickListener(v -> finish());
        page.addView(cancel, -1, -2);
        setContentView(scroll);
    }

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private GradientDrawable round(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(22));
        return shape;
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(this);
        view.setGravity(Gravity.CENTER);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setPadding(dp(4), dp(9), dp(4), dp(9));
        view.setLineSpacing(dp(3), 1f);
        return view;
    }

    private void preInit() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != 0) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 0);
            return;
        }
        init();
    }

    private void init() {
        if (Util.isFaceUnlockDisabledByDPM(this)) {
            showPolicydDialog();
            return;
        }
        Intent intent = new Intent(this, FaceEnrollActivity.class);
        startActivityForResult(intent, 1);
    }

    @Override
    protected void onActivityResult(int i, int i2, Intent intent) {
        if (Util.DEBUG) {
            Log.i(TAG, "requestCode: " + i + ", resultCode: " + i2);
        }
        if (i == 1) {
            if (i2 == -1) {
                setResult(1, null);
                finish();
            }
        } else if (i == 2) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != 0) {
                if (Util.DEBUG) {
                    Log.i(TAG, "REQUEST_CAMERA finish");
                }
                finish();
                return;
            }
            if (Util.DEBUG) {
                Log.i(TAG, "REQUEST_CAMERA init");
            }
            init();
        }
    }

    private void showPermissionRequiredDialog() {
        AlertDialog.Builder message = new AlertDialog.Builder(this, R.style.AppTheme_AlertDialog)
                .setTitle(R.string.perm_required_alert_title)
                .setMessage(R.string.perm_required_alert_msg)
                .setOnCancelListener(dialogInterface -> SetupFaceIntroActivity.this.finish());
        message.setPositiveButton(R.string.perm_required_alert_button_app_info, (dialogInterface, i) -> Util.jumpToAppInfo(SetupFaceIntroActivity.this, 2));
        message.show();
    }

    private void showPolicydDialog() {
        new AlertDialog.Builder(this, R.style.AppTheme_AlertDialog)
                .setMessage(R.string.policy_disabled_alert_msg)
                .setPositiveButton(android.R.string.ok, (dialogInterface, i) -> SetupFaceIntroActivity.this.finish())
                .setOnCancelListener(dialogInterface -> SetupFaceIntroActivity.this.finish()).show();
    }

    @Override
    public void onRequestPermissionsResult(int i, String[] strArr, int[] iArr) {
        if (i == 0 && hasAllPermissionsGranted(iArr)) {
            init();
        } else if (!ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.CAMERA)) {
            showPermissionRequiredDialog();
        } else {
            finish();
        }
    }
}
