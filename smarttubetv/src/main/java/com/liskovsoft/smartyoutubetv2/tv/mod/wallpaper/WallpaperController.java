package com.liskovsoft.smartyoutubetv2.tv.mod.wallpaper;

import android.app.Activity;
import android.app.Application.ActivityLifecycleCallbacks;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Bundle;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewGroup.LayoutParams;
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

import java.io.File;

/**
 * MOD: looping, muted video that plays under the whole browse UI.<br/>
 * The video layer is inserted as the first child of the activity content, so it sits above the window
 * background (Leanback's BackgroundManager) and below every fragment.<br/>
 * The decoder is fully released when the activity stops (video playback, screensaver, app in background).
 * The last frame is kept as a bitmap and shown until the first new frame arrives, so there's no black flash.
 */
public class WallpaperController implements ActivityLifecycleCallbacks, VideoListener, Player.EventListener {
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
    private static float sLastFrameScaleX = 1;
    private static float sLastFrameScaleY = 1;
    private final Activity mActivity;
    private final ModPrefs mPrefs;
    private final Matrix mTransform = new Matrix();
    private FrameLayout mContainer;
    private TextureView mTextureView;
    private ImageView mLastFrameView;
    private View mDimView;
    private SimpleExoPlayer mPlayer;
    private Uri mCurrentUri;
    private int mVideoWidth;
    private int mVideoHeight;
    private float mVideoScaleX = 1;
    private float mVideoScaleY = 1;
    private boolean mIsFirstFrameRendered;
    private Listener mListener;

    public interface Listener {
        /**
         * The wallpaper started or stopped producing frames
         */
        void onWallpaperStateChanged(boolean isPlaying);
    }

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

    public void setListener(Listener listener) {
        mListener = listener;
    }

    @Nullable
    public TextureView getTextureView() {
        return mTextureView;
    }

    public boolean isPlaying() {
        return mPlayer != null && mIsFirstFrameRendered;
    }

    /**
     * Extra scale that is applied to the video to fill the screen with cropping (1 = no cropping on this axis)
     */
    public float getVideoScaleX() {
        return mVideoScaleX;
    }

    public float getVideoScaleY() {
        return mVideoScaleY;
    }

    /**
     * Re-reads the settings. Call after the user changed something.
     */
    public void applySettings() {
        if (mContainer == null) {
            return;
        }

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
        updateDim();

        if (mPlayer != null && uri.equals(mCurrentUri)) {
            return;
        }

        releasePlayer();

        mCurrentUri = uri;
        mIsFirstFrameRendered = false;

        if (sLastFrame != null && uri.toString().equals(sLastFrameUri)) {
            mLastFrameView.setImageBitmap(sLastFrame);
            mLastFrameView.setScaleX(sLastFrameScaleX); // same crop as the video had
            mLastFrameView.setScaleY(sLastFrameScaleY);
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
            mPlayer.setVideoTextureView(mTextureView);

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

        boolean wasPlaying = isPlaying();

        mPlayer.removeVideoListener(this);
        mPlayer.removeListener(this);
        mPlayer.clearVideoTextureView(mTextureView);
        mPlayer.release(); // frees the decoder
        mPlayer = null;
        mCurrentUri = null;
        mIsFirstFrameRendered = false;

        if (wasPlaying && mListener != null) {
            mListener.onWallpaperStateChanged(false);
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
        mContainer.setBackgroundColor(Color.BLACK); // hide the window background while the video is loading

        mTextureView = new TextureView(mActivity);
        mTextureView.setOpaque(true);
        mTextureView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updateTransform());
        mContainer.addView(mTextureView, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        mLastFrameView = new ImageView(mActivity);
        mLastFrameView.setScaleType(ScaleType.FIT_XY); // the frame is captured from the full screen texture
        mLastFrameView.setVisibility(View.GONE);
        mContainer.addView(mLastFrameView, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        mDimView = new View(mActivity);
        mContainer.addView(mDimView, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        content.addView(mContainer, 0, new ViewGroup.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    private void removeViews() {
        releasePlayer();

        if (mContainer != null && mContainer.getParent() instanceof ViewGroup) {
            ((ViewGroup) mContainer.getParent()).removeView(mContainer);
        }

        mContainer = null;
        mTextureView = null;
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
     * Same as RESIZE_MODE_ZOOM: fill the view, keep the aspect ratio, crop the rest.
     */
    private void updateTransform() {
        if (mTextureView == null) {
            return;
        }

        int viewWidth = mTextureView.getWidth();
        int viewHeight = mTextureView.getHeight();

        if (viewWidth == 0 || viewHeight == 0 || mVideoWidth == 0 || mVideoHeight == 0) {
            return;
        }

        // TextureView stretches the video to the view bounds by default
        float scale = Math.max((float) viewWidth / mVideoWidth, (float) viewHeight / mVideoHeight);
        mVideoScaleX = scale * mVideoWidth / viewWidth;
        mVideoScaleY = scale * mVideoHeight / viewHeight;

        mTransform.setScale(mVideoScaleX, mVideoScaleY, viewWidth / 2f, viewHeight / 2f);
        mTextureView.setTransform(mTransform);
    }

    // VideoListener

    @Override
    public void onVideoSizeChanged(int width, int height, int unappliedRotationDegrees, float pixelWidthHeightRatio) {
        mVideoWidth = Math.round(width * pixelWidthHeightRatio);
        mVideoHeight = height;
        updateTransform();
    }

    @Override
    public void onRenderedFirstFrame() {
        mIsFirstFrameRendered = true;

        if (mLastFrameView != null) {
            mLastFrameView.setVisibility(View.GONE);
        }

        if (mListener != null) {
            mListener.onWallpaperStateChanged(true);
        }
    }

    // Player.EventListener

    @Override
    public void onPlayerError(ExoPlaybackException error) {
        Log.e(TAG, "Wallpaper playback error: %s", error.getMessage());
        // Don't retry in a loop. The last frame (if any) stays on the screen.
        releasePlayer();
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
            // Capture while the texture is still alive. The activity might not be stopped at all (e.g. translucent dialog on top).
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
            mListener = null;
            activity.getApplication().unregisterActivityLifecycleCallbacks(this);
        }
    }

    @Override
    public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
        // NOP
    }

    @Override
    public void onActivityResumed(@NonNull Activity activity) {
        // NOP
    }

    @Override
    public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
        // NOP
    }

    /**
     * Stores the current frame. It's shown on the next start until the player renders something.<br/>
     * NOTE: {@link TextureView#getBitmap} ignores the view transform, so the frame is uncropped.
     */
    private void captureLastFrame() {
        if (!isPlaying() || mTextureView == null || !mTextureView.isAvailable()) {
            return;
        }

        try {
            if (sLastFrame == null) {
                sLastFrame = Bitmap.createBitmap(LAST_FRAME_WIDTH, LAST_FRAME_HEIGHT, Bitmap.Config.ARGB_8888);
            }

            mTextureView.getBitmap(sLastFrame);
            sLastFrameUri = mCurrentUri.toString();
            sLastFrameScaleX = mVideoScaleX;
            sLastFrameScaleY = mVideoScaleY;
        } catch (Exception | OutOfMemoryError e) {
            Log.e(TAG, "Can't capture the last frame: %s", e.getMessage());
        }
    }
}
