package com.liskovsoft.smartyoutubetv2.common.mod;

import android.content.Context;

import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Playlist;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * MOD: "quick playlist". A temporary list of videos picked right on the browse screens.<br/>
 * Long press OK on a card -> "Quick playlist: select videos". From now on OK marks/unmarks cards instead of
 * playing them. Long press OK again -> play, shuffle, edit, keep for later or clear.<br/>
 * Lives in memory only: it's gone when the app process dies. Nothing is sent to YouTube.
 */
public final class QuickPlaylist {
    private static final QuickPlaylist sInstance = new QuickPlaylist();
    private final List<Video> mItems = new ArrayList<>();
    private final List<Runnable> mListeners = new ArrayList<>();
    private boolean mIsSelecting;

    private QuickPlaylist() {
    }

    public static QuickPlaylist instance() {
        return sInstance;
    }

    /**
     * Called on every change: the ui refreshes the marks on the visible cards and the bottom bar
     */
    public void addListener(Runnable listener) {
        if (listener != null && !mListeners.contains(listener)) {
            mListeners.add(listener);
        }
    }

    public void removeListener(Runnable listener) {
        mListeners.remove(listener);
    }

    public boolean isSelecting() {
        return mIsSelecting;
    }

    public int size() {
        return mItems.size();
    }

    /**
     * @return zero based position or -1
     */
    public int indexOf(Video video) {
        return video != null ? mItems.indexOf(video) : -1;
    }

    public List<Video> getItems() {
        return Collections.unmodifiableList(mItems);
    }

    /**
     * Sum of the known durations. Cards usually carry the duration only as a text badge ("1:02:33").
     */
    public long getTotalDurationMs() {
        long total = 0;

        for (Video video : mItems) {
            long duration = video.getDurationMs();
            total += duration > 0 ? duration : parseDurationMs(video.badge);
        }

        return total;
    }

    public void startSelecting(Video first) {
        mIsSelecting = true;

        if (isPlayable(first) && !mItems.contains(first)) {
            mItems.add(first);
        }

        notifyChanged();
    }

    public void stopSelecting() {
        mIsSelecting = false;
        notifyChanged();
    }

    public void clear() {
        mItems.clear();
        mIsSelecting = false;
        notifyChanged();
    }

    public void remove(Video video) {
        if (mItems.remove(video)) {
            notifyChanged();
        }
    }

    public void moveToTop(Video video) {
        if (mItems.remove(video)) {
            mItems.add(0, video);
            notifyChanged();
        }
    }

    /**
     * Hook for the card click. While selecting, a click marks the video instead of playing it.
     *
     * @return true if the click has been consumed
     */
    public boolean onItemClicked(Context context, Video video) {
        if (!mIsSelecting || !isPlayable(video)) {
            return false;
        }

        if (!mItems.remove(video)) {
            mItems.add(video);
        }

        notifyChanged();

        return true;
    }

    /**
     * Replaces the playback queue with the picked videos and starts the first one. The list itself is kept.
     */
    public void play(Context context, boolean shuffle) {
        if (mItems.isEmpty() || context == null) {
            return;
        }

        mIsSelecting = false;
        notifyChanged();

        List<Video> queue = new ArrayList<>(mItems);

        if (shuffle) {
            Collections.shuffle(queue);
        }

        Playlist playlist = Playlist.instance();
        playlist.clear();
        playlist.addAll(queue);

        Video first = queue.get(0);
        // Don't let the player rebuild the queue around this video
        first.fromQueue = true;

        PlaybackPresenter.instance(context).openVideo(first);
    }

    /**
     * Adds the quick playlist entries to the long press menu of a card
     */
    public void appendMenuItems(Context context, AppDialogPresenter dialog, Video video) {
        if (context == null || dialog == null) {
            return;
        }

        int count = mItems.size();

        if (!mIsSelecting) {
            dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.mod_quick_playlist_select), option -> {
                startSelecting(video);
                dialog.closeDialog();
                MessageHelpers.showLongMessage(context, R.string.mod_quick_playlist_hint);
            }));
        }

        if (count > 0) {
            dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.mod_quick_playlist_play, count), option -> {
                dialog.closeDialog();
                play(context, false);
            }));
        }

        if (count > 1) {
            dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.mod_quick_playlist_shuffle, count), option -> {
                dialog.closeDialog();
                play(context, true);
            }));

            dialog.appendStringsCategory(context.getString(R.string.mod_quick_playlist_move_top), createItemOptions(dialog, true));
        }

        if (count > 0) {
            dialog.appendStringsCategory(context.getString(R.string.mod_quick_playlist_remove), createItemOptions(dialog, false));
        }

        if (mIsSelecting) {
            dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.mod_quick_playlist_save), option -> {
                stopSelecting();
                dialog.closeDialog();
                MessageHelpers.showMessage(context, context.getString(R.string.mod_quick_playlist_saved, mItems.size()));
            }));
        }

        if (count > 0 || mIsSelecting) {
            dialog.appendSingleButton(UiOptionItem.from(context.getString(R.string.mod_quick_playlist_clear), option -> {
                clear();
                dialog.closeDialog();
            }));
        }
    }

    private List<OptionItem> createItemOptions(AppDialogPresenter dialog, boolean moveToTop) {
        List<OptionItem> options = new ArrayList<>();
        int position = 1;

        for (Video item : new ArrayList<>(mItems)) {
            String title = position++ + ". " + (item.getTitle() != null ? item.getTitle() : "");

            options.add(UiOptionItem.from(title, option -> {
                if (moveToTop) {
                    moveToTop(item);
                } else {
                    remove(item);
                }

                dialog.closeDialog();
            }));
        }

        return options;
    }

    private static boolean isPlayable(Video video) {
        return video != null && video.hasVideo();
    }

    /**
     * "12:38" or "1:02:33". Anything else (LIVE, playlist badges etc) counts as zero.
     */
    private static long parseDurationMs(String text) {
        if (text == null) {
            return 0;
        }

        String[] parts = text.trim().split(":");

        if (parts.length < 2 || parts.length > 3) {
            return 0;
        }

        long seconds = 0;

        try {
            for (String part : parts) {
                seconds = seconds * 60 + Integer.parseInt(part.trim());
            }
        } catch (NumberFormatException e) {
            return 0;
        }

        return seconds * 1_000;
    }

    private void notifyChanged() {
        for (Runnable listener : new ArrayList<>(mListeners)) {
            listener.run();
        }
    }
}
