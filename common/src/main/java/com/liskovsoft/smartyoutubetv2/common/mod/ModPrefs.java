package com.liskovsoft.smartyoutubetv2.common.mod;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * MOD: all settings of the UI mod live here, apart from the upstream prefs,
 * so merging new upstream versions never touches them.
 */
public class ModPrefs {
    private static final String PREFS_NAME = "mod_prefs";
    private static final String WALLPAPER_ENABLED = "wallpaper_enabled";
    private static final String WALLPAPER_URI = "wallpaper_uri";
    private static final String WALLPAPER_DIM_PERCENT = "wallpaper_dim_percent";
    private static final String GLASS_ENABLED = "glass_enabled";
    private static final String REAL_BLUR_ENABLED = "real_blur_enabled";
    private static final String ACCENT_COLOR = "accent_color";
    private static final String THUMB_MEMORY_CACHE_ENABLED = "thumb_memory_cache_enabled";
    private static final String LAUNCHER_INTEGRATION_ENABLED = "launcher_integration_enabled";
    public static final int DEFAULT_ACCENT_COLOR = 0xFFB45CFF; // purple
    public static final int MAX_DIM_PERCENT = 90;
    private static ModPrefs sInstance;
    private final SharedPreferences mPrefs;

    private ModPrefs(Context context) {
        mPrefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static ModPrefs instance(Context context) {
        if (sInstance == null) {
            sInstance = new ModPrefs(context);
        }

        return sInstance;
    }

    public boolean isWallpaperEnabled() {
        return mPrefs.getBoolean(WALLPAPER_ENABLED, true);
    }

    public void setWallpaperEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(WALLPAPER_ENABLED, enabled).apply();
    }

    /**
     * A content://, file:// or http(s):// uri. Empty when the user hasn't picked anything.
     */
    public String getWallpaperUri() {
        return mPrefs.getString(WALLPAPER_URI, "");
    }

    public void setWallpaperUri(String uri) {
        mPrefs.edit().putString(WALLPAPER_URI, uri != null ? uri : "").apply();
    }

    public int getWallpaperDimPercent() {
        return Math.max(0, Math.min(MAX_DIM_PERCENT, mPrefs.getInt(WALLPAPER_DIM_PERCENT, 0)));
    }

    public void setWallpaperDimPercent(int percent) {
        mPrefs.edit().putInt(WALLPAPER_DIM_PERCENT, percent).apply();
    }

    public boolean isGlassEnabled() {
        return mPrefs.getBoolean(GLASS_ENABLED, true);
    }

    public void setGlassEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(GLASS_ENABLED, enabled).apply();
    }

    public boolean isRealBlurEnabled() {
        return mPrefs.getBoolean(REAL_BLUR_ENABLED, true);
    }

    public void setRealBlurEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(REAL_BLUR_ENABLED, enabled).apply();
    }

    public int getAccentColor() {
        return mPrefs.getInt(ACCENT_COLOR, DEFAULT_ACCENT_COLOR);
    }

    public void setAccentColor(int color) {
        mPrefs.edit().putInt(ACCENT_COLOR, color).apply();
    }

    /**
     * Keep decoded thumbnails in memory. Upstream skips the memory cache to restart animated thumbnails.
     */
    public boolean isThumbMemoryCacheEnabled() {
        return mPrefs.getBoolean(THUMB_MEMORY_CACHE_ENABLED, true);
    }

    public boolean isLauncherIntegrationEnabled() {
        return mPrefs.getBoolean(LAUNCHER_INTEGRATION_ENABLED, false);
    }

    public void setLauncherIntegrationEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(LAUNCHER_INTEGRATION_ENABLED, enabled).apply();
    }
}
