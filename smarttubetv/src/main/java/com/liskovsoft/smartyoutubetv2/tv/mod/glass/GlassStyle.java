package com.liskovsoft.smartyoutubetv2.tv.mod.glass;

import android.os.Build.VERSION;
import android.graphics.drawable.ColorDrawable;
import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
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
    private static final int EDGE_ALPHA = 0xB3; // the accent color at 70% around every card
    private static final float EDGE_WIDTH_DP = 1.5f;
    private static final float FOCUS_FRAME_WIDTH_DP = 3;
    private static final float SIDEBAR_RADIUS_DP = 20;
    private static final int DIALOG_EXTRA_TINT = 0x73000000; // black 45%
    // Cached values of the settings. Reading SharedPreferences for every card is a waste.
    private static Boolean sIsEnabled;
    private static int sAccentColor;
    private static boolean sIsRealBlurEnabled;

    private GlassStyle() {
    }

    public static boolean isEnabled(Context context) {
        if (sIsEnabled == null) {
            ModPrefs prefs = ModPrefs.instance(context);
            sIsEnabled = prefs.isGlassEnabled();
            sAccentColor = prefs.getAccentColor();
            sIsRealBlurEnabled = prefs.isRealBlurEnabled();
        }

        return sIsEnabled;
    }

    public static int getAccentColor(Context context) {
        isEnabled(context); // fills the cache
        return sAccentColor;
    }

    /**
     * Call when the browse screen is (re)created so the changed settings are picked up
     */
    public static void invalidateSettings() {
        sIsEnabled = null;
    }

    /**
     * Glass info panel under the thumbnail and an accent colored border. Does the work only once per card.
     */
    public static void styleCard(FrameLayout card) {
        if (card.getTag(R.id.info_field) != null) {
            return; // already styled
        }

        Context context = card.getContext();
        isEnabled(context); // make sure the cache is filled

        card.setBackgroundColor(Color.TRANSPARENT);

        float radius = getCornerRadius(context);
        View info = card.findViewById(R.id.info_field);

        if (info != null) {
            // The border around the whole card is drawn by the card foreground, see below
            GlassDrawable glass = new GlassDrawable(info, 0, 0, radius, radius, 0);
            glass.setBlurEnabled(sIsRealBlurEnabled);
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

        int edgeColor = (sAccentColor & 0x00FFFFFF) | (EDGE_ALPHA << 24);

        Drawable[] frames = {
                createFrame(radius, dp(context, EDGE_WIDTH_DP), edgeColor),         // normal
                createFrame(radius, dp(context, FOCUS_FRAME_WIDTH_DP), sAccentColor) // focused
        };

        card.setTag(R.id.info_field, frames);
        card.setForeground(frames[0]);
    }

    /**
     * Thicker and brighter frame around the focused card. The zoom itself is done by Leanback.
     */
    public static void selectCard(FrameLayout card, boolean selected) {
        Object frames = card.getTag(R.id.info_field);

        if (frames instanceof Drawable[]) {
            card.setForeground(((Drawable[]) frames)[selected ? 1 : 0]);
        }
    }

    private static Drawable createFrame(float radius, float width, int color) {
        GradientDrawable frame = new GradientDrawable();
        frame.setColor(Color.TRANSPARENT);
        frame.setCornerRadius(radius);
        frame.setStroke(Math.max(1, Math.round(width)), color);
        return frame;
    }

    /**
     * For texts that lie directly on the wallpaper (row headers, clock etc)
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

    /**
     * Glass instead of the solid brand color behind the side menu. Only the background changes:
     * position, items, focus handling and the collapse animation stay as they are.
     *
     * @return false if the menu isn't created yet
     */
    public static boolean styleSidebar(View root) {
        if (root == null || !isEnabled(root.getContext())) {
            return true;
        }

        View list = root.findViewById(androidx.leanback.R.id.browse_headers);

        if (list == null) {
            return false;
        }

        if (!(list.getBackground() instanceof GlassDrawable)) {
            Context context = root.getContext();
            float radius = dp(context, SIDEBAR_RADIUS_DP);
            float edge = dp(context, EDGE_WIDTH_DP);
            // Rounded on the side of the content
            GlassDrawable glass = new GlassDrawable(list, 0, radius, radius, 0, edge);
            glass.setEdge((sAccentColor & 0x00FFFFFF) | (EDGE_ALPHA << 24), edge);
            glass.setBlurEnabled(sIsRealBlurEnabled);
            list.setBackground(glass);
        }

        // The gradient that fades the menu into the brand color
        View fade = root.findViewById(androidx.leanback.R.id.fade_out_edge);

        if (fade != null) {
            fade.setVisibility(View.GONE);
        }

        return true;
    }

    /**
     * Glass instead of the solid panel of the settings dialog (the pane on the right).
     *
     * @param fragmentView root view of one screen of the dialog
     */
    public static void styleDialog(Activity activity, View fragmentView) {
        if (activity == null || fragmentView == null || !isEnabled(activity)) {
            return;
        }

        View main = fragmentView.findViewById(R.id.main_frame);

        if (main == null || main.getBackground() instanceof GlassDrawable) {
            return;
        }

        Drawable current = main.getBackground();

        if (current instanceof ColorDrawable && Color.alpha(((ColorDrawable) current).getColor()) == 0) {
            return; // upstream "transparent dialog" mode (overlays in the player), leave it alone
        }

        float radius = dp(activity, SIDEBAR_RADIUS_DP);
        float edge = dp(activity, EDGE_WIDTH_DP);
        // Rounded on the side of the content
        GlassDrawable glass = new GlassDrawable(main, radius, 0, 0, radius, edge);
        glass.setEdge((sAccentColor & 0x00FFFFFF) | (EDGE_ALPHA << 24), edge);
        glass.setExtraColor(DIALOG_EXTRA_TINT); // long lists of text must stay readable
        glass.setBlurEnabled(sIsRealBlurEnabled);
        main.setBackground(glass);

        View title = fragmentView.findViewById(R.id.decor_title_container);

        if (title != null) {
            title.setBackgroundColor(Color.TRANSPARENT);

            if (VERSION.SDK_INT >= 21) {
                title.setElevation(0); // its shadow would be visible through the glass
            }
        }

        // The pane that hosts the screens: no solid color and no shadow of its own
        View pane = activity.findViewById(R.id.settings_preference_fragment_container);

        if (pane != null) {
            pane.setBackground(null);

            if (VERSION.SDK_INT >= 21) {
                // Not setOutlineProvider(null): OutlineOnlyWithChildrenFrameLayout calls the provider without a null check
                pane.setElevation(0);
            }
        }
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
