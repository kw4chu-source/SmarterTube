package com.liskovsoft.smartyoutubetv2.tv.mod.glass;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.leanback.widget.ListRowPresenter;
import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.RowHeaderPresenter;
import androidx.leanback.widget.VerticalGridPresenter;

import com.liskovsoft.smartyoutubetv2.common.mod.ModPrefs;
import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * MOD: the "A - Glass" look. Every entry point checks the setting, so the original look stays one switch away.
 */
public final class GlassStyle {
    public static final int TITLE_COLOR = Color.WHITE;
    public static final int SUBTITLE_COLOR = 0xFFC9C9D1;
    private static final int TEXT_SHADOW_COLOR = 0xBF000000; // black 75%
    private static final float EDGE_WIDTH_DP = 1;
    private static final float FOCUS_FRAME_WIDTH_DP = 3;

    private GlassStyle() {
    }

    public static boolean isEnabled(Context context) {
        return ModPrefs.instance(context).isGlassEnabled();
    }

    /**
     * Glass info panel under the thumbnail. Safe to call many times.
     */
    public static void styleCard(FrameLayout card) {
        Context context = card.getContext();

        card.setBackgroundColor(Color.TRANSPARENT);

        View info = card.findViewById(R.id.info_field);

        if (info != null && !(info.getBackground() instanceof GlassDrawable)) {
            float radius = getCornerRadius(context);
            GlassDrawable glass = new GlassDrawable(info, 0, 0, radius, radius, dp(context, EDGE_WIDTH_DP));
            glass.setBlurEnabled(ModPrefs.instance(context).isRealBlurEnabled());
            glass.setSquareFill(true); // the card is clipped to a rounded outline by Leanback
            info.setBackground(glass);
        }

        TextView title = card.findViewById(R.id.title_text);

        if (title != null) {
            title.setTextColor(TITLE_COLOR);
            title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }

        TextView content = card.findViewById(R.id.content_text);

        if (content != null) {
            content.setTextColor(SUBTITLE_COLOR);
        }
    }

    /**
     * White frame around the focused card. The zoom itself is done by Leanback.
     */
    public static void selectCard(FrameLayout card, boolean selected) {
        if (!selected) {
            card.setForeground(null);
            return;
        }

        Context context = card.getContext();
        GradientDrawable frame = new GradientDrawable();
        frame.setColor(Color.TRANSPARENT);
        frame.setCornerRadius(getCornerRadius(context));
        frame.setStroke(Math.round(dp(context, FOCUS_FRAME_WIDTH_DP)), Color.WHITE);
        card.setForeground(frame);
    }

    /**
     * For texts that lie directly on the video (row headers, clock etc)
     */
    public static void addTextShadow(TextView view) {
        if (view != null) {
            view.setShadowLayer(dp(view.getContext(), 3), 0, dp(view.getContext(), 1), TEXT_SHADOW_COLOR);
        }
    }

    /**
     * No elevation shadows (they shine through the translucent panels) and readable row titles
     */
    public static void styleRows(Context context, ListRowPresenter presenter) {
        if (context == null || !isEnabled(context)) {
            return;
        }

        presenter.setShadowEnabled(false);
        presenter.setHeaderPresenter(new RowHeaderPresenter() {
            @Override
            public Presenter.ViewHolder onCreateViewHolder(ViewGroup parent) {
                Presenter.ViewHolder holder = super.onCreateViewHolder(parent);
                addTextShadow(holder.view.findViewById(androidx.leanback.R.id.row_header));
                return holder;
            }
        });
    }

    public static void styleGrid(Context context, VerticalGridPresenter presenter) {
        if (context == null || !isEnabled(context)) {
            return;
        }

        presenter.setShadowEnabled(false);
    }

    public static float getCornerRadius(Context context) {
        return context.getResources().getDimension(R.dimen.lb_rounded_rect_corner_radius);
    }

    static float dp(Context context, float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics());
    }
}
