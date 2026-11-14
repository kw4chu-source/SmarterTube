package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;
import android.net.Uri;

import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.mod.ModPrefs;
import com.liskovsoft.smartyoutubetv2.common.mod.WallpaperFinder;
import com.liskovsoft.smartyoutubetv2.common.mod.WallpaperFinder.MediaFile;
import com.liskovsoft.smartyoutubetv2.common.utils.SimpleEditDialog;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * MOD: "Appearance (mod)" section: wallpaper (video or image) and the glass look
 */
public class ModSettingsPresenter extends BasePresenter<Void> {
    private final ModPrefs mPrefs;

    private ModSettingsPresenter(Context context) {
        super(context);
        mPrefs = ModPrefs.instance(context);
    }

    public static ModSettingsPresenter instance(Context context) {
        return new ModSettingsPresenter(context);
    }

    public void show() {
        AppDialogPresenter settingsPresenter = AppDialogPresenter.instance(getContext());

        appendWallpaperSwitch(settingsPresenter);
        appendWallpaperFile(settingsPresenter, false);
        appendWallpaperFile(settingsPresenter, true);
        appendWallpaperUrl(settingsPresenter);
        appendDim(settingsPresenter);
        appendAccentColor(settingsPresenter);
        appendGlassSwitches(settingsPresenter);

        settingsPresenter.showDialog(getContext().getString(R.string.mod_settings_title));
    }

    private void appendWallpaperSwitch(AppDialogPresenter settingsPresenter) {
        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.mod_wallpaper_enabled),
                option -> mPrefs.setWallpaperEnabled(option.isSelected()),
                mPrefs.isWallpaperEnabled()));
    }

    /**
     * @param images a still picture (cheapest for the box) or a looping video
     */
    private void appendWallpaperFile(AppDialogPresenter settingsPresenter, boolean images) {
        Context context = getContext();
        String title = context.getString(images ? R.string.mod_wallpaper_image : R.string.mod_wallpaper_file);

        if (!WallpaperFinder.hasPermission(context, images)) {
            // The list can't be built yet. Ask for the access first.
            settingsPresenter.appendSingleButton(UiOptionItem.from(title, option -> {
                WallpaperFinder.requestPermission(getContext(), images);
                MessageHelpers.showLongMessage(getContext(), R.string.mod_wallpaper_grant_access);
                settingsPresenter.closeDialog();
            }));
            return;
        }

        String current = mPrefs.getWallpaperUri();
        List<OptionItem> options = new ArrayList<>();

        if (!images) {
            options.add(UiOptionItem.from(context.getString(R.string.mod_wallpaper_default),
                    option -> mPrefs.setWallpaperUri(""),
                    current.isEmpty()));
        }

        for (MediaFile file : WallpaperFinder.find(context, images)) {
            String uri = file.uri.toString();

            options.add(UiOptionItem.from(formatTitle(file),
                    option -> {
                        mPrefs.setWallpaperUri(uri);
                        mPrefs.setWallpaperEnabled(true);
                    },
                    uri.equals(current)));
        }

        settingsPresenter.appendRadioCategory(title, options);
    }

    private void appendWallpaperUrl(AppDialogPresenter settingsPresenter) {
        settingsPresenter.appendSingleButton(UiOptionItem.from(getContext().getString(R.string.mod_wallpaper_url), option -> {
            String current = mPrefs.getWallpaperUri();

            SimpleEditDialog.show(getContext(),
                    getContext().getString(R.string.mod_wallpaper_url),
                    current.startsWith("http") ? current : "https://",
                    newValue -> {
                        String value = newValue != null ? newValue.trim() : "";
                        String scheme = Uri.parse(value).getScheme();

                        if (!"http".equals(scheme) && !"https".equals(scheme)) {
                            return false; // keep the dialog open
                        }

                        mPrefs.setWallpaperUri(value);
                        return true;
                    });
        }));
    }

    private void appendDim(AppDialogPresenter settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (int percent = 0; percent <= ModPrefs.MAX_DIM_PERCENT; percent += 10) {
            final int value = percent;

            options.add(UiOptionItem.from(String.format(Locale.US, "%d%%", value),
                    option -> mPrefs.setWallpaperDimPercent(value),
                    mPrefs.getWallpaperDimPercent() == value));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.mod_wallpaper_dim), options);
    }

    private void appendAccentColor(AppDialogPresenter settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        int[][] colors = {
                {R.string.mod_color_purple, 0xFFB45CFF},
                {R.string.mod_color_violet, 0xFF7C4DFF},
                {R.string.mod_color_pink, 0xFFFF4FD8},
                {R.string.mod_color_red, 0xFFFF5A5F},
                {R.string.mod_color_blue, 0xFF4FA8FF},
                {R.string.mod_color_cyan, 0xFF35E0E0},
                {R.string.mod_color_white, 0xFFFFFFFF}
        };

        for (int[] pair : colors) {
            options.add(UiOptionItem.from(getContext().getString(pair[0]),
                    option -> mPrefs.setAccentColor(pair[1]),
                    mPrefs.getAccentColor() == pair[1]));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.mod_accent_color), options);
    }

    private void appendGlassSwitches(AppDialogPresenter settingsPresenter) {
        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.mod_glass_enabled),
                option -> mPrefs.setGlassEnabled(option.isSelected()),
                mPrefs.isGlassEnabled()));

        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.mod_real_blur_enabled),
                option -> mPrefs.setRealBlurEnabled(option.isSelected()),
                mPrefs.isRealBlurEnabled()));
    }

    private static String formatTitle(MediaFile file) {
        StringBuilder result = new StringBuilder(file.name);

        if (file.width > 0 && file.height > 0) {
            result.append(String.format(Locale.US, "  •  %dx%d", file.width, file.height));
        }

        if (file.durationMs > 0) {
            long seconds = file.durationMs / 1_000;
            result.append(String.format(Locale.US, "  •  %d:%02d", seconds / 60, seconds % 60));
        }

        if (file.sizeBytes > 0) {
            result.append(String.format(Locale.US, "  •  %d MB", Math.max(1, file.sizeBytes / (1024 * 1024))));
        }

        if (!file.folder.isEmpty()) {
            result.append("  •  ").append(file.folder);
        }

        return result.toString();
    }
}
