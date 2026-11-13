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
import com.liskovsoft.smartyoutubetv2.common.mod.WallpaperFinder.VideoFile;
import com.liskovsoft.smartyoutubetv2.common.utils.SimpleEditDialog;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * MOD: "Appearance (mod)" section: video wallpaper and the glass look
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
        appendWallpaperFile(settingsPresenter);
        appendWallpaperUrl(settingsPresenter);
        appendDim(settingsPresenter);
        appendGlassSwitches(settingsPresenter);

        settingsPresenter.showDialog(getContext().getString(R.string.mod_settings_title));
    }

    private void appendWallpaperSwitch(AppDialogPresenter settingsPresenter) {
        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.mod_wallpaper_enabled),
                option -> mPrefs.setWallpaperEnabled(option.isSelected()),
                mPrefs.isWallpaperEnabled()));
    }

    private void appendWallpaperFile(AppDialogPresenter settingsPresenter) {
        Context context = getContext();

        if (!WallpaperFinder.hasPermission(context)) {
            // The list can't be built yet. Ask for the access first.
            settingsPresenter.appendSingleButton(UiOptionItem.from(context.getString(R.string.mod_wallpaper_file), option -> {
                WallpaperFinder.requestPermission(getContext());
                MessageHelpers.showLongMessage(getContext(), R.string.mod_wallpaper_grant_access);
                settingsPresenter.closeDialog();
            }));
            return;
        }

        String current = mPrefs.getWallpaperUri();
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(context.getString(R.string.mod_wallpaper_default),
                option -> mPrefs.setWallpaperUri(""),
                current.isEmpty()));

        for (VideoFile video : WallpaperFinder.findVideos(context)) {
            String uri = video.uri.toString();

            options.add(UiOptionItem.from(formatTitle(video),
                    option -> mPrefs.setWallpaperUri(uri),
                    uri.equals(current)));
        }

        settingsPresenter.appendRadioCategory(context.getString(R.string.mod_wallpaper_file), options);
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

    private void appendGlassSwitches(AppDialogPresenter settingsPresenter) {
        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.mod_glass_enabled),
                option -> mPrefs.setGlassEnabled(option.isSelected()),
                mPrefs.isGlassEnabled()));

        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.mod_real_blur_enabled),
                option -> mPrefs.setRealBlurEnabled(option.isSelected()),
                mPrefs.isRealBlurEnabled()));
    }

    private static String formatTitle(VideoFile video) {
        StringBuilder result = new StringBuilder(video.name);

        if (video.width > 0 && video.height > 0) {
            result.append(String.format(Locale.US, "  •  %dx%d", video.width, video.height));
        }

        if (video.durationMs > 0) {
            long seconds = video.durationMs / 1_000;
            result.append(String.format(Locale.US, "  •  %d:%02d", seconds / 60, seconds % 60));
        }

        if (video.sizeBytes > 0) {
            result.append(String.format(Locale.US, "  •  %d MB", Math.max(1, video.sizeBytes / (1024 * 1024))));
        }

        if (!video.folder.isEmpty()) {
            result.append("  •  ").append(video.folder);
        }

        return result.toString();
    }
}
