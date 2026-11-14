package com.liskovsoft.smartyoutubetv2.tv.mod.glass;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.os.Build.VERSION;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import com.liskovsoft.sharedutils.mylogger.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * MOD: one shared blur pipeline for every glass panel on the screen.<br/>
 * The wallpaper frame is read back at a tiny resolution, blurred on the cpu and published as a single bitmap.
 * Each {@link GlassDrawable} draws its own piece of that bitmap.<br/>
 * The readback (PixelCopy) and the blur run off the ui thread; the ui thread only swaps two bitmaps.<br/>
 * The readback still costs gpu time, so it's paused while the user navigates (the panels keep the last frame
 * and only re-position it) and runs at a moderate rate when the ui is idle.<br/>
 * Runs only while there's a live wallpaper AND at least one attached glass panel.
 */
public final class GlassBackdrop {
    private static final String TAG = GlassBackdrop.class.getSimpleName();
    // 1/10 of the 1080p ui. Upscaling with bilinear filtering adds to the blur for free.
    private static final int WIDTH = 192;
    private static final int HEIGHT = 108;
    private static final int BLUR_RADIUS = 3;
    private static final int BLUR_PASSES = 3;
    private static final long IDLE_INTERVAL_MS = 1_000; // a readback of the video layer is very slow on tv boxes (~0.7 s on Amlogic)
    private static final long RECHECK_DELAY_MS = 120;
    private static final long INTERACTION_PAUSE_MS = 1_500;
    private static final GlassBackdrop sInstance = new GlassBackdrop();
    private final List<GlassDrawable> mConsumers = new ArrayList<>();
    private final Matrix mBitmapToScreen = new Matrix();
    private final BoxBlur mBlur = new BoxBlur();
    private final int[] mPixels = new int[WIDTH * HEIGHT];
    private final int[] mLocation = new int[2];
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final Runnable mTick = this::tick;
    private final Runnable mRecheck = this::recheckPositions;
    private boolean mIsRecheckPending;
    private Bitmap mCapture; // worker thread only
    private Bitmap mBack;    // worker thread only (between the swaps)
    private Bitmap mBlurred; // front buffer, ui thread
    private SurfaceView mSource;
    private HandlerThread mWorkerThread;
    private Handler mWorkerHandler;
    private boolean mIsRunning;
    private boolean mIsBusy;
    private boolean mHasFrame;
    private long mBusyStartMs;
    private long mLastInteractionMs;
    // Stats for the diagnostics
    private long mStatsStartMs;
    private long mStatsWorkMs;
    private int mStatsFrames;
    private float mLastFps;
    private float mLastWorkMs;

    private GlassBackdrop() {
    }

    public static GlassBackdrop instance() {
        return sInstance;
    }

    /**
     * @param source live wallpaper surface or null when the wallpaper is gone (the last blurred frame stays)
     */
    public void setSource(@Nullable SurfaceView source) {
        mSource = source;

        updateRunning();
    }

    /**
     * Still wallpaper: blur it once, no periodic work at all.
     *
     * @param image  the picture exactly as it's shown in the view (same aspect)
     * @param anchor the view that shows the picture
     */
    public void setStaticImage(Bitmap image, View anchor) {
        if (image == null || anchor == null || anchor.getWidth() == 0 || anchor.getHeight() == 0) {
            return;
        }

        mSource = null;
        updateRunning();

        try {
            Bitmap small = Bitmap.createScaledBitmap(image, WIDTH, HEIGHT, true);
            int[] pixels = new int[WIDTH * HEIGHT];
            small.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
            new BoxBlur().blur(pixels, WIDTH, HEIGHT, BLUR_RADIUS, BLUR_PASSES);
            Bitmap blurred = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
            blurred.setPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
            mBlurred = blurred; // a fresh bitmap: a pending video frame can't overwrite it
        } catch (Exception | OutOfMemoryError e) {
            Log.e(TAG, "Blur failed: %s", e.getMessage());
            return;
        }

        anchor.getLocationOnScreen(mLocation);
        mBitmapToScreen.setScale((float) anchor.getWidth() / WIDTH, (float) anchor.getHeight() / HEIGHT);
        mBitmapToScreen.postTranslate(mLocation[0], mLocation[1]);

        mHasFrame = true;

        invalidateConsumers();
    }

    /**
     * The user is scrolling or moving the focus. Keep the ui thread and the gpu free:
     * no readbacks for a moment, the panels only re-position the frame they already have.
     */
    public void notifyInteraction() {
        if (!mHasFrame) {
            mLastInteractionMs = SystemClock.uptimeMillis();
            return;
        }

        // Scroll events also come from a marquee title of the focused card (every frame!).
        // Only real movement of the panels counts as an interaction.
        boolean moved = false;

        for (int i = 0; i < mConsumers.size(); i++) {
            moved |= mConsumers.get(i).invalidateIfMoved();
        }

        if (moved) {
            mLastInteractionMs = SystemClock.uptimeMillis();
        }

        scheduleRecheck();
    }

    /**
     * Some movements produce no events at all (the side menu sliding in, the end of a focus zoom)
     */
    private void scheduleRecheck() {
        if (!mIsRecheckPending) {
            mIsRecheckPending = true;
            mMainHandler.postDelayed(mRecheck, RECHECK_DELAY_MS);
        }
    }

    private void recheckPositions() {
        mIsRecheckPending = false;

        if (!mHasFrame) {
            return;
        }

        boolean moved = false;

        for (int i = 0; i < mConsumers.size(); i++) {
            moved |= mConsumers.get(i).invalidateIfMoved();
        }

        if (moved) {
            scheduleRecheck(); // still animating
        }
    }

    /**
     * Forget everything and free the bitmaps. Use when the wallpaper is turned off or the screen is destroyed.
     */
    public void release() {
        mSource = null;
        updateRunning();
        mHasFrame = false;
        mBlurred = null;
        mBack = null;
        mCapture = null;

        if (mWorkerThread != null) {
            mWorkerThread.quit();
            mWorkerThread = null;
            mWorkerHandler = null;
        }

        mIsBusy = false;

        invalidateConsumers();
    }

    /**
     * @return blurred wallpaper or null when there's nothing to show (draw the tint only)
     */
    @Nullable
    Bitmap getBitmap() {
        return mHasFrame ? mBlurred : null;
    }

    /**
     * Maps the bitmap pixels to the screen pixels
     */
    Matrix getBitmapToScreen() {
        return mBitmapToScreen;
    }

    void addConsumer(GlassDrawable consumer) {
        if (!mConsumers.contains(consumer)) {
            mConsumers.add(consumer);
            updateRunning();
        }
    }

    void removeConsumer(GlassDrawable consumer) {
        if (mConsumers.remove(consumer)) {
            updateRunning();
        }
    }

    public float getFps() {
        return mIsRunning ? mLastFps : 0;
    }

    public float getWorkMs() {
        return mLastWorkMs;
    }

    public int getConsumerCount() {
        return mConsumers.size();
    }

    private void updateRunning() {
        // PixelCopy is API 24+. Older devices get the tint only.
        boolean shouldRun = VERSION.SDK_INT >= 24 && mSource != null && !mConsumers.isEmpty();

        if (shouldRun == mIsRunning) {
            return;
        }

        mIsRunning = shouldRun;
        mMainHandler.removeCallbacks(mTick);

        if (shouldRun) {
            mStatsStartMs = 0;
            mMainHandler.post(mTick);
        }
    }

    private void tick() {
        if (!mIsRunning) {
            return;
        }

        mMainHandler.postDelayed(mTick, IDLE_INTERVAL_MS);

        if (SystemClock.uptimeMillis() - mLastInteractionMs < INTERACTION_PAUSE_MS) {
            return;
        }

        if (VERSION.SDK_INT >= 24) {
            requestFrame();
        }
    }

    /**
     * Readback on the render thread, blur on the worker thread. The ui thread is not blocked.
     */
    @RequiresApi(24)
    private void requestFrame() {
        SurfaceView source = mSource;

        if (mIsBusy || source == null || source.getWidth() == 0 || source.getHeight() == 0 ||
                !source.getHolder().getSurface().isValid()) {
            return;
        }

        if (mWorkerThread == null) {
            mWorkerThread = new HandlerThread("GlassBlur");
            mWorkerThread.start();
            mWorkerHandler = new Handler(mWorkerThread.getLooper());
        }

        if (mCapture == null) {
            mCapture = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        }

        mIsBusy = true;
        mBusyStartMs = SystemClock.uptimeMillis();

        final Bitmap capture = mCapture;
        final Bitmap recycled = mBack;
        mBack = null;

        try {
            PixelCopy.request(source, capture, result -> {
                Bitmap back = null;

                if (result == PixelCopy.SUCCESS) {
                    try {
                        back = recycled != null ? recycled : Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
                        capture.getPixels(mPixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
                        mBlur.blur(mPixels, WIDTH, HEIGHT, BLUR_RADIUS, BLUR_PASSES);
                        back.setPixels(mPixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
                    } catch (Exception | OutOfMemoryError e) {
                        Log.e(TAG, "Blur failed: %s", e.getMessage());
                        back = null;
                    }
                }

                final Bitmap ready = back;
                mMainHandler.post(() -> onFrameReady(ready, recycled));
            }, mWorkerHandler);
        } catch (Exception e) { // IllegalArgumentException: the surface is not valid anymore
            Log.e(TAG, "PixelCopy failed: %s", e.getMessage());
            mBack = recycled;
            mIsBusy = false;
        }
    }

    private void onFrameReady(@Nullable Bitmap ready, @Nullable Bitmap recycled) {
        mIsBusy = false;

        if (ready == null) {
            mBack = recycled;
            return;
        }

        SurfaceView source = mSource;

        if (source == null || source.getWidth() == 0) { // released while the worker was busy
            mBack = ready;
            return;
        }

        // Swap: the old front buffer becomes the next back buffer
        mBack = mBlurred;
        mBlurred = ready;

        // The surface view is laid out at the final (zoomed) size, the copy contains the whole surface
        source.getLocationOnScreen(mLocation);
        mBitmapToScreen.setScale((float) source.getWidth() / WIDTH, (float) source.getHeight() / HEIGHT);
        mBitmapToScreen.postTranslate(mLocation[0], mLocation[1]);

        mHasFrame = true;

        invalidateConsumers();
        updateStats();
    }

    private void invalidateConsumers() {
        for (int i = 0; i < mConsumers.size(); i++) {
            mConsumers.get(i).invalidateSelf();
        }
    }

    private void updateStats() {
        long now = SystemClock.uptimeMillis();

        if (mStatsStartMs == 0) {
            mStatsStartMs = now;
            mStatsWorkMs = 0;
            mStatsFrames = 0;
            return;
        }

        mStatsWorkMs += now - mBusyStartMs;
        mStatsFrames++;

        long elapsed = now - mStatsStartMs;

        if (elapsed >= 2_000) {
            mLastFps = mStatsFrames * 1_000f / elapsed;
            mLastWorkMs = (float) mStatsWorkMs / mStatsFrames;
            Log.d(TAG, "blur fps=%s, latency=%s ms, panels=%s", mLastFps, mLastWorkMs, mConsumers.size());
            mStatsStartMs = now;
            mStatsWorkMs = 0;
            mStatsFrames = 0;
        }
    }
}
