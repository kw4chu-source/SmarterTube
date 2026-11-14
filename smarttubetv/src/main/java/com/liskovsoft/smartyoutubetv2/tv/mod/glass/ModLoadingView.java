package com.liskovsoft.smartyoutubetv2.tv.mod.glass;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

import com.liskovsoft.smartyoutubetv2.common.mod.ModPrefs;

/**
 * MOD: loading indicator. Three arcs of the accent color orbit a pulsing core at different speeds
 * and in different directions; each arc has a bright "comet head".<br/>
 * Pure canvas drawing, animated only while the view is visible and attached.
 */
public class ModLoadingView extends View {
    private static final int SIZE_DP = 84;
    private static final int ARC_COUNT = 3;
    // degrees per second; the sign is the direction
    private static final float[] SPEEDS = {210, -150, 95};
    private static final float[] SWEEPS = {110, 80, 150};
    private static final float[] RADII = {1.00f, 0.74f, 0.48f}; // fraction of the outer radius
    private static final int[] ALPHAS = {255, 200, 150};
    private final Paint mArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mHeadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mOval = new RectF();
    private final float mDensity;
    private final long mStartMs = SystemClock.uptimeMillis();

    public ModLoadingView(Context context) {
        super(context);

        mDensity = context.getResources().getDisplayMetrics().density;

        int accent = ModPrefs.instance(context).getAccentColor();

        mArcPaint.setStyle(Paint.Style.STROKE);
        mArcPaint.setStrokeCap(Paint.Cap.ROUND);
        mArcPaint.setStrokeWidth(4 * mDensity);
        mArcPaint.setColor(accent);

        mHeadPaint.setColor(0xFFFFFFFF);
        mCorePaint.setColor(accent);

        // Dark halo so the indicator stays readable on a bright wallpaper
        mShadowPaint.setColor(0x66000000);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int size = Math.round(SIZE_DP * mDensity);
        setMeasuredDimension(size, size);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float seconds = (SystemClock.uptimeMillis() - mStartMs) / 1_000f;
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float stroke = mArcPaint.getStrokeWidth();
        float outer = Math.min(cx, cy) - stroke * 1.5f;

        canvas.drawCircle(cx, cy, outer + stroke, mShadowPaint);

        for (int i = 0; i < ARC_COUNT; i++) {
            float radius = outer * RADII[i];
            float start = (seconds * SPEEDS[i]) % 360;
            // The arc breathes a little
            float sweep = SWEEPS[i] + 25 * (float) Math.sin(seconds * 2.2 + i * 2.1);

            if (SPEEDS[i] < 0) {
                sweep = -sweep; // the head must lead in the direction of the movement
            }

            mOval.set(cx - radius, cy - radius, cx + radius, cy + radius);
            mArcPaint.setAlpha(ALPHAS[i]);
            canvas.drawArc(mOval, start, sweep, false, mArcPaint);

            double head = Math.toRadians(start + sweep);
            canvas.drawCircle(cx + radius * (float) Math.cos(head), cy + radius * (float) Math.sin(head), stroke * 0.75f, mHeadPaint);
        }

        // Pulsing core
        float pulse = 0.5f + 0.5f * (float) Math.sin(seconds * 4.0);
        mCorePaint.setAlpha(Math.round(150 + 105 * pulse));
        canvas.drawCircle(cx, cy, outer * (0.16f + 0.07f * pulse), mCorePaint);

        if (isShown()) {
            postInvalidateOnAnimation();
        }
    }
}
