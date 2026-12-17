package ax.nd.faceunlock.overlay;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
import android.view.View;

/** Four continuous arcs follow the accepted enrollment poses. */
public class EnrollRingView extends View {

    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final int inactiveColor;
    private final int activeColor;
    private final int doneColor;
    private final int errorColor;

    private int stage = -1;
    private int mask;
    private boolean error = false;

    private final Spring progress = new Spring(0.20f, 0.9f, 0f);
    private final Spring faceVisible = new Spring(0.30f, 1.0f, 0f);
    private final Spring pop = new Spring(0.26f, 0.5f, 0f);
    private final Spring[] done = new Spring[EnrollRingGeometry.STAGES];
    private float wave = 0f;

    private final float[] ends = new float[4];
    private boolean running = false;
    private long lastFrameNanos = 0L;

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!running) return;
            float dt = lastFrameNanos == 0L ? (1f / 60f)
                    : Math.min(0.05f, (frameTimeNanos - lastFrameNanos) / 1_000_000_000f);
            lastFrameNanos = frameTimeNanos;
            stepAll(dt);
            invalidate();
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    public EnrollRingView(Context ctx, boolean dark) {
        super(ctx);
        density = ctx.getResources().getDisplayMetrics().density;
        inactiveColor = dark ? Color.parseColor("#3A3A3C") : Color.parseColor("#C7C7CC");
        activeColor = dark ? Color.parseColor("#0A84FF") : Color.parseColor("#007AFF");
        doneColor = dark ? Color.parseColor("#30D158") : Color.parseColor("#34C759");
        errorColor = dark ? Color.parseColor("#FF453A") : Color.parseColor("#FF3B30");
        for (int i = 0; i < done.length; i++) {
            done[i] = new Spring(0.34f, 0.9f, 0f);
        }
        faceVisible.snapTo(0f);
        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);
        tickPaint.setStrokeWidth(3.2f * density);
    }

    public void update(int accepted, int target, float amount, boolean error) {
        this.error = error;
        if (target != stage) progress.snapTo(0f);
        stage = target;
        if ((accepted & ~mask) != 0) {
            pop.kick(accepted == 15 ? 5f : 3.2f);
            haptic(accepted == 15);
        }
        mask = accepted;
        for (int i = 0; i < done.length; i++) {
            done[i].setTarget((mask & (1 << i)) != 0 ? 1f : 0f);
        }
        faceVisible.setTarget(target >= 0 ? 1f : 0f);
        progress.setTarget(amount);
    }

    private void haptic(boolean strong) {
        try {
            int c;
            if (Build.VERSION.SDK_INT >= 30) {
                c = strong ? HapticFeedbackConstants.CONFIRM : HapticFeedbackConstants.CLOCK_TICK;
            } else {
                c = HapticFeedbackConstants.VIRTUAL_KEY;
            }
            performHapticFeedback(c);
        } catch (Exception ignored) {
        }
    }

    private void stepAll(float dt) {
        progress.step(dt);
        faceVisible.step(dt);
        pop.step(dt);
        for (Spring s : done) {
            s.step(dt);
        }
        wave = (wave + dt / 1.6f) % 1f;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        lastFrameNanos = 0L;
        Choreographer.getInstance().postFrameCallback(frameCallback);
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        Choreographer.getInstance().removeFrameCallback(frameCallback);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        final float w = getWidth();
        final float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float r = Math.min(w, h) * .5f - 7.5f * density;
        float cx = w * .5f, cy = h * .5f;
        for (int i = 0; i < done.length; i++) {
            float center = EnrollRingGeometry.tickAngleDeg(i, EnrollRingGeometry.TICKS_PER_STAGE / 2);
            float completed = clamp01(done[i].get());
            boolean current = i == stage;
            float attention = current ? .6f + .4f * progress.get() : 0;
            int base = mix(inactiveColor, error ? errorColor : activeColor, attention);
            tickPaint.setColor(mix(base, doneColor, completed));
            if (!current && (mask & (1 << i)) == 0) tickPaint.setAlpha(110);
            float breath = (float) Math.sin(wave * 2 * Math.PI);
            float width = current ? 6 + breath + 2 * faceVisible.get() : 4 + 2 * completed;
            tickPaint.setStrokeWidth((width + pop.get()) * density);
            float sweep = current ? 58 + progress.get() * 18 : 76;
            canvas.drawArc(cx-r, cy-r, cx+r, cy+r, center-sweep/2, sweep, false, tickPaint);
        }
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static int mix(int a, int b, float t) {
        float k = clamp01(t);
        int r = (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * k);
        int g = (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * k);
        int bl = (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * k);
        return Color.rgb(r, g, bl);
    }
}
