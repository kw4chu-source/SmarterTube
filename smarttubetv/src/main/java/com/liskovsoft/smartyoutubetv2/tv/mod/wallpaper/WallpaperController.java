package com.liskovsoft.smartyoutubetv2.tv.mod.wallpaper;

import android.app.Activity;
import android.app.Application.ActivityLifecycleCallbacks;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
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

import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.ExoPlaybackException;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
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
import java.util.Locale;

/**
 * MOD: wallpaper under the whole browse UI: a looping muted video or a still picture.<br/>
 * Video goes to a SurfaceView, i.e. to its own hardware layer behind the app window. The ui isn't redrawn
 * for every video frame (as it would be with a TextureView), which matters a lot on tv box gpus.<br/>
 * A picture is the cheapest option: no decoder, no extra layer, the blur is computed once.<br/>
 * The views are inserted as the first child of the activity content, so every fragment is drawn over them.<br/>
 * The decoder is fully released when the activity stops (video playback, screensaver, app in background).
 * The last frame is kept as a bitmap and shown until the first new frame arrives, so there's no black flash.<br/>
 * Performance: while the wallpaper is on the screen, the window background (theme color and the Leanback
 * background manager) is removed. It's fully covered by the wallpaper but would still be filled by the gpu
 * on every frame (on a Mali-G31 a full screen layer costs 2-3 ms of the 16.7 ms frame budget).
 * For the same reason the dim layer exists only when the dim is not zero, and a still picture is dimmed by its
 * own color filter (one pass) instead of a separate layer.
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
    private ImageView mImageView; // the still wallpaper or the last video frame
    private View mDimView;
    private SimpleExoPlayer mPlayer;
    private Uri mCurrentUri;
    private CustomTarget<Bitmap> mImageTarget;
    private Bitmap mImage;
    private int mVideoWidth;
    private int mVideoHeight;
    private boolean mIsFirstFrameRendered;
    private boolean mIsImage;
    private Drawable mSavedWindowBackground;
    private boolean mIsWindowBackgroundRemoved;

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
        removeWindowBackground();

        // This screen is on top now: its panels are fed by this wallpaper
        GlassBackdrop.instance().activate(this);

        if (uri.equals(mCurrentUri) && (mPlayer != null || mImageTarget != null)) {
            // already showing it
            if (isPlaying()) {
                GlassBackdrop.instance().setSource(this, mSurfaceView);
            } else {
                updateStaticBackdrop();
            }
            return;
        }

        releasePlayer();
        clearImage();

        mCurrentUri = uri;

        if (isImage(uri)) {
            startImage(uri);
        } else {
            startVideo(uri);
        }
    }

    private void startVideo(Uri uri) {
        mIsFirstFrameRendered = false;
        mIsImage = false;
        updateDim();
        mSurfaceView.setVisibility(View.VISIBLE);

        if (sLastFrame != null && uri.toString().equals(sLastFrameUri)) {
            mImageView.setImageBitmap(sLastFrame);
            mImageView.setVisibility(View.VISIBLE);
        } else {
            mImageView.setVisibility(View.GONE);
        }

        try {
            DefaultTrackSelector trackSelector = new DefaultTrackSelector();
            mPlayer = ExoPlayerFactory.newSimpleInstance(mActivity, trackSelector);

            // Video only. A muted audio track would still be decoded and keep the audio output open
            // (on Amlogic boxes the audio hal then floods the system log).
            DefaultTrackSelector.ParametersBuilder parameters = trackSelector.buildUponParameters();

            for (int i = 0; i < mPlayer.getRendererCount(); i++) {
                if (mPlayer.getRendererType(i) != C.TRACK_TYPE_VIDEO) {
                    parameters.setRendererDisabled(i, true);
                }
            }

            trackSelector.setParameters(parameters);
            mPlayer.setVolume(0);
            mPlayer.setRepeatMode(Player.REPEAT_MODE_ONE);
            mPlayer.addVideoListener(this);
            mPlayer.addListener(this);
            mPlayer.setVideoSurfaceView(mSurfaceView);

            MediaSource source = new ProgressiveMediaSource.Factory(new DefaultDataSourceFactory(mActivity, USER_AGENT))
                    .createMediaSource(uri);
            mPlayer.prepare(source);
            mPlayer.setPlayWhenReady(true);
        } catch (Exception e) { // e.g. SecurityException: no access to the file anymore
            Log.e(TAG, "Can't start the wallpaper %s: %s", uri, e.getMessage());
            releasePlayer();
        }
    }

    private void startImage(Uri uri) {
        // No video layer at all: the window stays opaque for the compositor
        mSurfaceView.setVisibility(View.GONE);
        setSize(mImageView, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
        mIsImage = true;
        updateDim();
        mImageView.setImageDrawable(null);
        mImageView.setVisibility(View.VISIBLE);

        int width = mContainer.getWidth() > 0 ? mContainer.getWidth() : mActivity.getResources().getDisplayMetrics().widthPixels;
        int height = mContainer.getHeight() > 0 ? mContainer.getHeight() : mActivity.getResources().getDisplayMetrics().heightPixels;

        mImageTarget = new CustomTarget<Bitmap>(width, height) {
            @Override
            public void onResourceReady(@NonNull Bitmap resource, @Nullable Transition<? super Bitmap> transition) {
                if (mImageView == null || mImageTarget != this) {
                    return;
                }

                // Already cropped to the screen aspect, so the picture maps 1:1 to the view
                mImage = resource;
                mImageView.setImageBitmap(resource);
                updateStaticBackdrop();
            }

            @Override
            public void onLoadFailed(@Nullable Drawable errorDrawable) {
                Log.e(TAG, "Can't load the wallpaper image");
            }

            @Override
            public void onLoadCleared(@Nullable Drawable placeholder) {
                if (mImageView != null && mImageTarget == this) {
                    mImageView.setImageDrawable(null);
                }
            }
        };

        try {
            Glide.with(mActivity.getApplicationContext())
                    .asBitmap()
                    .load(uri)
                    .centerCrop()
                    .into(mImageTarget);
        } catch (Exception e) {
            Log.e(TAG, "Can't start the wallpaper %s: %s", uri, e.getMessage());
        }
    }

    private void updateStaticBackdrop() {
        if (mImage != null && mImageView != null) {
            GlassBackdrop.instance().setStaticImage(this, mImage, mImageView);
        }
    }

    private void clearImage() {
        if (mImageTarget != null) {
            CustomTarget<Bitmap> target = mImageTarget;
            mImageTarget = null;
            mImage = null;

            if (mImageView != null) {
                mImageView.setImageDrawable(null);
            }

            Glide.with(mActivity.getApplicationContext()).clear(target);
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

        GlassBackdrop.instance().setSource(this, null); // the last blurred frame stays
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

    private boolean isImage(Uri uri) {
        String type = null;

        if ("content".equals(uri.getScheme())) {
            try {
                type = mActivity.getContentResolver().getType(uri);
            } catch (Exception e) {
                // unknown provider, fall back to the extension
            }
        }

        if (type != null) {
            return type.startsWith("image/");
        }

        String path = uri.getPath() != null ? uri.getPath().toLowerCase(Locale.US) : "";

        return path.endsWith(".jpg") || path.endsWith(".jpeg") || path.endsWith(".png") || path.endsWith(".webp");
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

        mImageView = new ImageView(mActivity);
        mImageView.setScaleType(ScaleType.FIT_XY); // the bitmap always has the aspect of the view
        mImageView.setVisibility(View.GONE);
        mContainer.addView(mImageView, createFillParams());

        mDimView = new View(mActivity);
        mContainer.addView(mDimView, createFillParams());

        content.addView(mContainer, 0, new ViewGroup.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        ViewTreeObserver observer = mContainer.getViewTreeObserver();
        observer.addOnScrollChangedListener(this);
        observer.addOnGlobalFocusChangeListener(this);
        mContainer.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            updateVideoLayout();
            updateStaticBackdrop();
        });
    }

    private static FrameLayout.LayoutParams createFillParams() {
        return new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER);
    }

    private void removeViews() {
        restoreWindowBackground();
        releasePlayer();
        clearImage();
        mCurrentUri = null;
        GlassBackdrop.instance().release(this);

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
        mImageView = null;
        mDimView = null;
    }

    private void updateDim() {
        if (mDimView == null || mImageView == null) {
            return;
        }

        int alpha = Math.round(255 * mPrefs.getWallpaperDimPercent() / 100f);
        int dim = Color.argb(alpha, 0, 0, 0);

        if (mIsImage) {
            // Still picture: dimmed while it's drawn, no extra full screen layer
            mDimView.setVisibility(View.GONE);
            if (alpha > 0) {
                mImageView.setColorFilter(dim, PorterDuff.Mode.SRC_ATOP);
            } else {
                mImageView.clearColorFilter();
            }
        } else {
            // Video: the frames go straight to the display, the dim has to be a layer over them.
            // The last frame bitmap (shown until the video starts) is dimmed the same way.
            mImageView.clearColorFilter();
            mDimView.setBackgroundColor(dim);
            mDimView.setVisibility(alpha > 0 ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * The window background is fully covered by the wallpaper, but the gpu would still fill it on every frame.
     * Called on every start: the Leanback background manager sets it again when it's re-attached.
     */
    private void removeWindowBackground() {
        View decor = mActivity.getWindow().getDecorView();
        Drawable background = decor.getBackground();

        if (background != null) {
            mSavedWindowBackground = background;
            decor.setBackground(null);
        }

        mIsWindowBackgroundRemoved = true;
    }

    private void restoreWindowBackground() {
        if (!mIsWindowBackgroundRemoved) {
            return;
        }

        mIsWindowBackgroundRemoved = false;

        View decor = mActivity.getWindow().getDecorView();

        if (decor.getBackground() == null && mSavedWindowBackground != null) {
            decor.setBackground(mSavedWindowBackground);
        }

        mSavedWindowBackground = null;
    }

    /**
     * Same as RESIZE_MODE_ZOOM: fill the screen, keep the aspect ratio, crop the rest.<br/>
     * A SurfaceView has no transform, so the view itself is made bigger than its parent and centered.
     */
    private void updateVideoLayout() {
        if (mContainer == null || mSurfaceView == null || mPlayer == null) {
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
            if (mSurfaceView != null && mPlayer != null) {
                setSize(mSurfaceView, targetWidth, targetHeight);
                setSize(mImageView, targetWidth, targetHeight);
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

        if (mImageView != null) {
            mImageView.setVisibility(View.GONE);
        }

        // Feed the glass panels
        GlassBackdrop.instance().setSource(this, mSurfaceView);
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
    public void onActivityResumed(@NonNull Activity activity) {
        if (activity == mActivity) {
            // Back from the settings dialog (the activity wasn't stopped): pick up a new file, dim etc.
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
            releasePlayer(); // a still picture stays as is, it costs nothing
            // Nothing behind the panels anymore, unless another screen with a wallpaper has taken over
            GlassBackdrop.instance().deactivate(this);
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
    public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
        // NOP
    }
}
