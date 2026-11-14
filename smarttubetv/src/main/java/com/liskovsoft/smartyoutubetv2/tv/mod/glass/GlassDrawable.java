package com.liskovsoft.smartyoutubetv2.tv.mod.glass;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader.TileMode;
import android.graphics.drawable.Drawable;
import android.os.Build.VERSION;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;

/**
 * MOD: "glass" background. Draws the piece of the blurred wallpaper that is behind the host view,
 * then a tint and a thin light edge, all clipped to a rounded rectangle.<br/>
 * Without a blurred frame (wallpaper off, real blur off) only the tint and the edge are drawn.
 */
public class GlassDrawable extends Drawable implements View.OnAttachStateChangeListener {
    public static final int TINT_COLOR = 0x61121420; // rgba(18,20,32,0.38)
    public static final int EDGE_COLOR = 0x38FFFFFF; // white 22%
    private final View mHost;
    private final GlassBackdrop mBackdrop = GlassBackdrop.instance();
    private final Paint mBlurPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint mTintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final Path mEdgePath = new Path();
    private final RectF mRect = new RectF();
    private final Matrix mHostToScreen = new Matrix();
    private final Matrix mScreenToHost = new Matrix();
    private final Matrix mShaderMatrix = new Matrix();
    private final int[] mLocation = new int[2];
    private final float[] mRadii = new float[8];
    private final float[] mEdgeRadii = new float[8];
    // The backdrop swaps two bitmaps, so two shaders are cached
    private BitmapShader mShader;
    private Bitmap mShaderBitmap;
    private BitmapShader mShader2;
    private Bitmap mShaderBitmap2;
    private boolean mIsBlurEnabled = true;
    private int mLastX = Integer.MIN_VALUE;
    private int mLastY = Integer.MIN_VALUE;
    private boolean mIsSquareFill;
    private int mExtraColor;

    /**
     * @param host the view this drawable is the background of
     */
    public GlassDrawable(View host, float topLeft, float topRight, float bottomRight, float bottomLeft, float edgeWidth) {
        mHost = host;

        mRadii[0] = mRadii[1] = topLeft;
        mRadii[2] = mRadii[3] = topRight;
        mRadii[4] = mRadii[5] = bottomRight;
        mRadii[6] = mRadii[7] = bottomLeft;

        for (int i = 0; i < mRadii.length; i++) {
            mEdgeRadii[i] = Math.max(0, mRadii[i] - edgeWidth / 2);
        }

        mTintPaint.setColor(TINT_COLOR);
        mEdgePaint.setStyle(Paint.Style.STROKE);
        mEdgePaint.setStrokeWidth(edgeWidth);
        mEdgePaint.setColor(EDGE_COLOR);

        host.addOnAttachStateChangeListener(this);

        if (ViewCompat.isAttachedToWindow(host)) {
            onViewAttachedToWindow(host);
        }
    }

    public GlassDrawable(View host, float radius, float edgeWidth) {
        this(host, radius, radius, radius, radius, edgeWidth);
    }

    /**
     * Use the blurred wallpaper (true) or the tint only (false)
     */
    public void setBlurEnabled(boolean enabled) {
        if (mIsBlurEnabled != enabled) {
            mIsBlurEnabled = enabled;
            updateConsumer(ViewCompat.isAttachedToWindow(mHost));
            invalidateSelf();
        }
    }

    /**
     * Fill a plain rectangle and leave the rounding to the parent's outline clipping (Leanback cards).
     * Much cheaper for the gpu than an anti-aliased path. The edge is still rounded.
     */
    public void setSquareFill(boolean squareFill) {
        mIsSquareFill = squareFill;
    }

    /**
     * Additional layer over the tint, e.g. white 10% for an active item. Zero to remove.
     */
    public void setExtraColor(int color) {
        if (mExtraColor != color) {
            mExtraColor = color;
            invalidateSelf();
        }
    }

    public void setEdge(int color, float width) {
        mEdgePaint.setColor(color);
        mEdgePaint.setStrokeWidth(width);
        onBoundsChange(getBounds());
        invalidateSelf();
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        mRect.set(bounds);
        mPath.rewind();
        mPath.addRoundRect(mRect, mRadii, Path.Direction.CW);

        float inset = mEdgePaint.getStrokeWidth() / 2;
        mRect.inset(inset, inset);
        mEdgePath.rewind();
        mEdgePath.addRoundRect(mRect, mEdgeRadii, Path.Direction.CW);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Bitmap blurred = mIsBlurEnabled ? mBackdrop.getBitmap() : null;
        boolean isFilled = false;

        if (blurred != null) {
            if (mShaderBitmap != blurred) {
                // Bring the other cached shader to the front or create a new one
                BitmapShader shader = mShaderBitmap2 == blurred ? mShader2 : new BitmapShader(blurred, TileMode.CLAMP, TileMode.CLAMP);
                mShader2 = mShader;
                mShaderBitmap2 = mShaderBitmap;
                mShader = shader;
                mShaderBitmap = blurred;
                mBlurPaint.setShader(mShader);
            }

            // bitmap -> screen -> host. Respects scale and translation of every parent (focus zoom, scrolling).
            computeHostToScreen();

            if (mHostToScreen.invert(mScreenToHost)) {
                mShaderMatrix.set(mBackdrop.getBitmapToScreen());
                mShaderMatrix.postConcat(mScreenToHost);
                mShader.setLocalMatrix(mShaderMatrix);
                fill(canvas, mBlurPaint);
                isFilled = true; // the tint is baked into the backdrop
            }
        }

        if (!isFilled) {
            fill(canvas, mTintPaint);
        }

        if (mExtraColor != 0) {
            int tint = mTintPaint.getColor();
            mTintPaint.setColor(mExtraColor);
            fill(canvas, mTintPaint);
            mTintPaint.setColor(tint);
        }

        if (mEdgePaint.getStrokeWidth() > 0) {
            canvas.drawPath(mEdgePath, mEdgePaint);
        }
    }

    /**
     * Redraw only if the host has moved on the screen since the last check (scrolling, focus zoom).<br/>
     * Scroll events also come from things like a marquee text, which don't move the panels at all.
     *
     * @return true if the panel has moved
     */
    boolean invalidateIfMoved() {
        mHost.getLocationOnScreen(mLocation);

        if (mLocation[0] == mLastX && mLocation[1] == mLastY) {
            return false;
        }

        mLastX = mLocation[0];
        mLastY = mLocation[1];
        invalidateSelf();

        return true;
    }

    private void fill(Canvas canvas, Paint paint) {
        if (mIsSquareFill) {
            canvas.drawRect(getBounds(), paint);
        } else {
            canvas.drawPath(mPath, paint);
        }
    }

    private void computeHostToScreen() {
        mHostToScreen.reset();

        if (VERSION.SDK_INT >= 29) {
            mHost.transformMatrixToGlobal(mHostToScreen);
        } else {
            // Good enough for old devices: position only, ignores the focus zoom
            mHost.getLocationOnScreen(mLocation);
            mHostToScreen.setTranslate(mLocation[0], mLocation[1]);
        }
    }

    private void updateConsumer(boolean attached) {
        if (attached && mIsBlurEnabled) {
            mBackdrop.addConsumer(this);
        } else {
            mBackdrop.removeConsumer(this);
        }
    }

    @Override
    public void onViewAttachedToWindow(View v) {
        updateConsumer(true);
    }

    @Override
    public void onViewDetachedFromWindow(View v) {
        updateConsumer(false);
    }

    @Override
    public void setAlpha(int alpha) {
        // NOP
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        // NOP
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
