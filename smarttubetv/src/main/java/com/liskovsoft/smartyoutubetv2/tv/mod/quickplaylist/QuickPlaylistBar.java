package com.liskovsoft.smartyoutubetv2.tv.mod.quickplaylist;

import android.app.Activity;
import android.app.Application.ActivityLifecycleCallbacks;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewGroup.LayoutParams;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ImageView.ScaleType;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.mod.ModPrefs;
import com.liskovsoft.smartyoutubetv2.common.mod.QuickPlaylist;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.mod.glass.GlassDrawable;

import java.util.List;
import java.util.Locale;

/**
 * MOD: glass strip at the bottom of the screen that is shown while the user is picking videos
 * for the quick playlist: how many, total time and the thumbnails in the playback order.<br/>
 * Display only (not focusable), so the D-pad navigation of the screen isn't affected.
 * Editing is done from the long press menu.
 */
public class QuickPlaylistBar implements ActivityLifecycleCallbacks, Runnable {
    private static final int MAX_THUMBS = 9;
    private static final int THUMB_WIDTH_DP = 80;
    private static final int THUMB_HEIGHT_DP = 45;
    private final Activity mActivity;
    private final QuickPlaylist mQuickPlaylist = QuickPlaylist.instance();
    private LinearLayout mBar;
    private TextView mInfoView;
    private LinearLayout mThumbs;

    private QuickPlaylistBar(Activity activity) {
        mActivity = activity;
    }

    /**
     * Call once, after {@link Activity#setContentView}
     */
    public static void attach(Activity activity) {
        QuickPlaylistBar bar = new QuickPlaylistBar(activity);
        activity.getApplication().registerActivityLifecycleCallbacks(bar);
        bar.mQuickPlaylist.addListener(bar);
        // The views are created on resume: setContentView() clears the content
    }

    /**
     * The quick playlist has changed
     */
    @Override
    public void run() {
        if (!mQuickPlaylist.isSelecting()) {
            if (mBar != null) {
                mBar.setVisibility(View.GONE);
            }
            return;
        }

        createViewsIfNeeded();

        if (mBar == null) {
            return;
        }

        mBar.setVisibility(View.VISIBLE);

        List<Video> items = mQuickPlaylist.getItems();

        mInfoView.setText(formatInfo(items.size(), mQuickPlaylist.getTotalDurationMs()));

        mThumbs.removeAllViews();

        int shown = Math.min(items.size(), MAX_THUMBS);

        for (int i = 0; i < shown; i++) {
            ImageView thumb = new ImageView(mActivity);
            thumb.setScaleType(ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(dp(THUMB_WIDTH_DP), dp(THUMB_HEIGHT_DP));
            params.leftMargin = dp(8);
            mThumbs.addView(thumb, params);

            String url = items.get(i).cardImageUrl;

            if (url != null && !mActivity.isDestroyed()) {
                Glide.with(mActivity).load(url).override(dp(THUMB_WIDTH_DP), dp(THUMB_HEIGHT_DP)).into(thumb);
            }
        }

        if (items.size() > shown) {
            TextView more = createText(14);
            more.setText(String.format(Locale.US, "+%d", items.size() - shown));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            params.leftMargin = dp(10);
            mThumbs.addView(more, params);
        }
    }

    private String formatInfo(int count, long totalMs) {
        String title = mActivity.getString(R.string.mod_quick_playlist_count, count);

        if (totalMs <= 0) {
            return title;
        }

        long seconds = totalMs / 1_000;
        long hours = seconds / 3_600;
        long minutes = (seconds % 3_600) / 60;

        String time = hours > 0 ?
                String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds % 60) :
                String.format(Locale.US, "%d:%02d", minutes, seconds % 60);

        return title + "  •  " + time;
    }

    private void createViewsIfNeeded() {
        if (mBar != null) {
            return;
        }

        ViewGroup content = mActivity.findViewById(android.R.id.content);

        if (content == null) {
            return;
        }

        mBar = new LinearLayout(mActivity);
        mBar.setOrientation(LinearLayout.HORIZONTAL);
        mBar.setGravity(Gravity.CENTER_VERTICAL);
        mBar.setFocusable(false);
        mBar.setPadding(dp(16), dp(8), dp(16), dp(8));
        mBar.setMinimumHeight(dp(THUMB_HEIGHT_DP + 16));

        ModPrefs prefs = ModPrefs.instance(mActivity);
        GlassDrawable glass = new GlassDrawable(mBar, dp(16), dp(1.5f));
        glass.setEdge(prefs.getAccentColor(), dp(1.5f));
        glass.setExtraColor(0x66000000); // the bar lies over the cards, keep the text readable
        glass.setBlurEnabled(prefs.isRealBlurEnabled());
        mBar.setBackground(glass);

        mInfoView = createText(15);
        mBar.addView(mInfoView, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        mThumbs = new LinearLayout(mActivity);
        mThumbs.setOrientation(LinearLayout.HORIZONTAL);
        mThumbs.setGravity(Gravity.CENTER_VERTICAL);
        mBar.addView(mThumbs, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        params.bottomMargin = dp(14);

        // The last child: above every fragment
        content.addView(mBar, params);
    }

    private TextView createText(int sizeSp) {
        TextView view = new TextView(mActivity);
        view.setTextColor(Color.WHITE);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        view.setSingleLine(true);
        return view;
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, mActivity.getResources().getDisplayMetrics()));
    }

    @Override
    public void onActivityDestroyed(@NonNull Activity activity) {
        if (activity == mActivity) {
            mQuickPlaylist.removeListener(this);
            activity.getApplication().unregisterActivityLifecycleCallbacks(this);
            mBar = null;
        }
    }

    @Override
    public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
        // NOP
    }

    @Override
    public void onActivityStarted(@NonNull Activity activity) {
        // NOP
    }

    @Override
    public void onActivityResumed(@NonNull Activity activity) {
        if (activity == mActivity) {
            run(); // the selection could be changed/played on another screen
        }
    }

    @Override
    public void onActivityPaused(@NonNull Activity activity) {
        // NOP
    }

    @Override
    public void onActivityStopped(@NonNull Activity activity) {
        // NOP
    }

    @Override
    public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
        // NOP
    }
}
