package com.liskovsoft.smartyoutubetv2.tv.mod.wallpaper;

import android.app.Activity;
import android.app.Application.ActivityLifecycleCallbacks;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build.VERSION;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewGroup.LayoutParams;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ImageView.ScaleType;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.exoplayer2.ExoPlaybackException;
import com.google.android.exoplayer2.ExoPlayerFactory;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.source.MediaSource;
import com.google.android.exoplayer2.source.ProgressiveMediaSource;
import com.google.android.exoplayer2.upstream.DefaultDataSourceFactory;
import com.google.android.exoplayer2.video.VideoListener;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.mod.ModPrefs;
import com.liskovsoft.smartyoutubetv2.tv.mod.glass.GlassBackdrop;

import java.io.File;

/**
 * MOD: looping, muted video that plays under the whole browse UI.<br/>
 * The video goes to a SurfaceView, i.e. to its own hardware layer behind the app window. The ui isn't redrawn
 * for every video frame (as it would be with a TextureView), which matters a lot on tv box gpus.<br/>
 * The view is inserted as the first child of the activity content, so every fragment is drawn over it.<br/>
 * The decoder is fully released when the activity stops (video playback, screensaver, app in background).
 * The last frame is kept as a bitmap and shown until the first new frame arrives, so there's no black flash.
 */
public class WallpaperController implements ActivityLifecycleCallbacks, VideoListener, Player.EventListener,
        ViewTreeObserver.OnScrollChangedListener, ViewTreeObserver.OnGlobalFocusChangeListener {
    private static final String TAG = WallpaperController.class.getSimpleName();
    /**
     * Used when the user hasn't picked anything: {@code <external files dir>/wallpaper.mp4}
     */
    private static final String DEFAULT_FILE_NAME = "wallpaper.mp4";
    private static final String USER_AGENT = "SmartTubeMod";
    private static final int LAST_FRAME_WIDTH = 960;
    private static final int LAST_FRAME_HEIGHT = 540;
    // Survives activity recreation. One screen-sized frame at half resolution (~2 MB).
    private static Bitmap sLastFrame;
    private static String sLastFrameUri;
    private final Activity mActivity;
    private final ModPrefs mPrefs;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private FrameLayout mContainer;
    private SurfaceView mSurfaceView;
    private ImageView mLastFrameView;
    private View mDimView;
    private SimpleExoPlayer mPlayer;
    private Uri mCurrentUri;
    private int mVideoWidth;
    private int mVideoHeight;
    private boolean mIsFirstFrameRendered;

    private WallpaperController(Activity activity) {
        mActivity = activity;
        mPrefs = ModPrefs.instance(activity);
    }

    /**
     * Call once, right after {@link Activity#setContentView}. Everything else is driven by the activity lifecycle.
     */
    public static WallpaperController attach(Activity activity) {
        WallpaperController controller = new WallpaperController(activity);
        activity.getApplication().registerActivityLifecycleCallbacks(controller);
        return controller;
    }

    public boolean isPlaying() {
        return mPlayer != null && mIsFirstFrameRendered;
    }

    /**
     * Re-reads the settings. Call after the user changed something.
     */
    public void applySettings() {
        releasePlayer();
        start();
    }

    private void start() {
        Uri uri = mPrefs.isWallpaperEnabled() ? findWallpaperUri() : null;

        if (uri == null) {
            removeViews();
            return;
        }

        createViewsIfNeeded();

        if (mContainer == null) {
            return;
        }

        updateDim();

        if (mPlayer != null && uri.equals(mCurrentUri)) {
            return;
        }

        releasePlayer();

        mCurrentUri = uri;
        mIsFirstFrameRendered = false;

        if (sLastFrame != null && uri.toString().equals(sLastFrameUri)) {
            mLastFrameView.setImageBitmap(sLastFrame);
            mLastFrameView.setVisibility(View.VISIBLE);
        } else {
            mLastFrameView.setVisibility(View.GONE);
        }

        try {
            mPlayer = ExoPlayerFactory.newSimpleInstance(mActivity);
            mPlayer.setVolume(0);
            mPlayer.setRepeatMode(Player.REPEAT_MODE_ONE);
            mPlayer.addVideoListener(this);
            mPlayer.addListener(this);
            mPlayer.setVideoSurfaceView(mSurfaceView);

            MediaSource source = new ProgressiveMediaSource.Factory(new DefaultDataSourceFactory(mActivity, USER_AGENT))
                    .createMediaSource(uri);
            mPlayer.prepare(source);
            mPlayer.setPlayWhenReady(true);
        } catch (Exception e) { // e.g. SecurityException: the persisted uri permission has gone
            Log.e(TAG, "Can't start the wallpaper %s: %s", uri, e.getMessage());
            releasePlayer();
        }
    }

    private void releasePlayer() {
        if (mPlayer == null) {
            return;
        }

        mPlayer.removeVideoListener(this);
        mPlayer.removeListener(this);
        mPlayer.clearVideoSurfaceView(mSurfaceView);
        mPlayer.release(); // frees the decoder
        mPlayer = null;
        mCurrentUri = null;
        mIsFirstFrameRendered = false;

        GlassBackdrop.instance().setSource(null); // the last blurred frame stays
    }

    /**
     * Stores the current frame. It's shown on the next start until the player renders something.
     */
    private void captureLastFrame() {
        if (VERSION.SDK_INT < 24 || !isPlaying() || mSurfaceView == null || !mSurfaceView.getHolder().getSurface().isValid()) {
            return;
        }

        try {
            final Bitmap frame = Bitmap.createBitmap(LAST_FRAME_WIDTH, LAST_FRAME_HEIGHT, Bitmap.Config.ARGB_8888);
            final String uri = mCurrentUri.toString();

            PixelCopy.request(mSurfaceView, frame, result -> {
                if (result == PixelCopy.SUCCESS) {
                    sLastFrame = frame;
                    sLastFrameUri = uri;
                }
            }, mHandler);
        } catch (Exception | OutOfMemoryError e) {
            Log.e(TAG, "Can't capture the last frame: %s", e.getMessage());
        }
    }

    private Uri findWallpaperUri() {
        String uri = mPrefs.getWallpaperUri();

        if (uri != null && !uri.isEmpty()) {
            return Uri.parse(uri);
        }

        File dir = mActivity.getExternalFilesDir(null);
        File file = dir != null ? new File(dir, DEFAULT_FILE_NAME) : null;

        return file != null && file.exists() ? Uri.fromFile(file) : null;
    }

    private void createViewsIfNeeded() {
        if (mContainer != null) {
            return;
        }

        ViewGroup content = mActivity.findViewById(android.R.id.content);

        if (content == null) {
            return;
        }

        mContainer = new FrameLayout(mActivity);
        mContainer.setFocusable(false);

        mSurfaceView = new SurfaceView(mActivity);
        mSurfaceView.setFocusable(false);
        mContainer.addView(mSurfaceView, createFillParams());

        mLastFrameView = new ImageView(mActivity);
        mLastFrameView.setScaleType(ScaleType.FIT_XY); // the frame is a copy of the whole surface
        mLastFrameView.setVisibility(View.GONE);
        mContainer.addView(mLastFrameView, createFillParams());

        mDimView = new View(mActivity);
        mContainer.addView(mDimView, createFillParams());

        content.addView(mContainer, 0, new ViewGroup.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        ViewTreeObserver observer = mContainer.getViewTreeObserver();
        observer.addOnScrollChangedListener(this);
        observer.addOnGlobalFocusChangeListener(this);
        mContainer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updateVideoLayout());
    }

    private static FrameLayout.LayoutParams createFillParams() {
        return new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER);
    }

    private void removeViews() {
        releasePlayer();
        GlassBackdrop.instance().release();

        if (mContainer != null) {
            ViewTreeObserver observer = mContainer.getViewTreeObserver();

            if (observer.isAlive()) {
                observer.removeOnScrollChangedListener(this);
                observer.removeOnGlobalFocusChangeListener(this);
            }

            if (mContainer.getParent() instanceof ViewGroup) {
                ((ViewGroup) mContainer.getParent()).removeView(mContainer);
            }
        }

        mContainer = null;
        mSurfaceView = null;
        mLastFrameView = null;
        mDimView = null;
    }

    private void updateDim() {
        if (mDimView != null) {
            int alpha = Math.round(255 * mPrefs.getWallpaperDimPercent() / 100f);
            mDimView.setBackgroundColor(Color.argb(alpha, 0, 0, 0));
        }
    }

    /**
     * Same as RESIZE_MODE_ZOOM: fill the screen, keep the aspect ratio, crop the rest.<br/>
     * A SurfaceView has no transform, so the view itself is made bigger than its parent and centered.
     */
    private void updateVideoLayout() {
        if (mContainer == null || mSurfaceView == null) {
            return;
        }

        int width = mContainer.getWidth();
        int height = mContainer.getHeight();

        if (width == 0 || height == 0 || mVideoWidth == 0 || mVideoHeight == 0) {
            return;
        }

        float scale = Math.max((float) width / mVideoWidth, (float) height / mVideoHeight);
        final int targetWidth = Math.round(mVideoWidth * scale);
        final int targetHeight = Math.round(mVideoHeight * scale);

        // Not allowed to request a layout from inside a layout pass
        mHandler.post(() -> {
            if (mSurfaceView != null) {
                setSize(mSurfaceView, targetWidth, targetHeight);
                setSize(mLastFrameView, targetWidth, targetHeight);
            }
        });
    }

    private static void setSize(View view, int width, int height) {
        LayoutParams params = view.getLayoutParams();

        if (params.width != width || params.height != height) {
            params.width = width;
            params.height = height;
            view.setLayoutParams(params);
        }
    }

    // VideoListener

    @Override
    public void onVideoSizeChanged(int width, int height, int unappliedRotationDegrees, float pixelWidthHeightRatio) {
        mVideoWidth = Math.round(width * pixelWidthHeightRatio);
        mVideoHeight = height;
        updateVideoLayout();
    }

    @Override
    public void onRenderedFirstFrame() {
        mIsFirstFrameRendered = true;

        if (mLastFrameView != null) {
            mLastFrameView.setVisibility(View.GONE);
        }

        // Feed the glass panels
        GlassBackdrop.instance().setSource(mSurfaceView);
    }

    // Player.EventListener

    @Override
    public void onPlayerError(ExoPlaybackException error) {
        Log.e(TAG, "Wallpaper playback error: %s", error.getMessage());
        // Don't retry in a loop. The last frame (if any) stays on the screen.
        releasePlayer();
    }

    // ViewTreeObserver: the glass panels have to follow their views

    @Override
    public void onScrollChanged() {
        GlassBackdrop.instance().notifyInteraction();
    }

    @Override
    public void onGlobalFocusChanged(View oldFocus, View newFocus) {
        GlassBackdrop.instance().notifyInteraction();
    }

    // ActivityLifecycleCallbacks

    @Override
    public void onActivityStarted(@NonNull Activity activity) {
        if (activity == mActivity) {
            start();
        }
    }

    @Override
    public void onActivityPaused(@NonNull Activity activity) {
        if (activity == mActivity) {
            // Capture while the surface is still alive. The activity might not be stopped at all (e.g. translucent dialog on top).
            captureLastFrame();
        }
    }

    @Override
    public void onActivityStopped(@NonNull Activity activity) {
        if (activity == mActivity) {
            releasePlayer();
        }
    }

    @Override
    public void onActivityDestroyed(@NonNull Activity activity) {
        if (activity == mActivity) {
            removeViews();
            activity.getApplication().unregisterActivityLifecycleCallbacks(this);
        }
    }

    @Override
    public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
        // NOP
    }

    @Override
    public void onActivityResumed(@NonNull Activity activity) {
        if (activity == mActivity) {
            // Back from the settings dialog (the activity wasn't stopped): pick up a new file, dim etc.
            start();
        }
    }

    @Override
    public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
        // NOP
    }
}
