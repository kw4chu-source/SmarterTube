package com.liskovsoft.smartyoutubetv2.common.mod;

import android.Manifest;
import android.app.Activity;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build.VERSION;
import android.provider.MediaStore;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.liskovsoft.sharedutils.mylogger.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * MOD: lists the video files known to the system media index (internal storage and attached drives).<br/>
 * Tv boxes often ship without the system file picker (DocumentsUI), so ACTION_OPEN_DOCUMENT can't be relied on.
 */
public final class WallpaperFinder {
    private static final String TAG = WallpaperFinder.class.getSimpleName();
    private static final int REQUEST_CODE = 7341;
    private static final int MAX_ITEMS = 300;

    public static final class VideoFile {
        public final Uri uri;
        public final String name;
        public final String folder;
        public final long sizeBytes;
        public final int width;
        public final int height;
        public final long durationMs;

        VideoFile(Uri uri, String name, String folder, long sizeBytes, int width, int height, long durationMs) {
            this.uri = uri;
            this.name = name;
            this.folder = folder;
            this.sizeBytes = sizeBytes;
            this.width = width;
            this.height = height;
            this.durationMs = durationMs;
        }
    }

    private WallpaperFinder() {
    }

    private static String getPermission() {
        // Manifest.permission.READ_MEDIA_VIDEO, API 33+
        return VERSION.SDK_INT >= 33 ? "android.permission.READ_MEDIA_VIDEO" : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    public static boolean hasPermission(Context context) {
        return VERSION.SDK_INT < 23 ||
                ContextCompat.checkSelfPermission(context, getPermission()) == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Shows the system permission dialog. The caller should ask the user to repeat the action afterwards.
     */
    public static void requestPermission(Context context) {
        if (context instanceof Activity) {
            ActivityCompat.requestPermissions((Activity) context, new String[]{getPermission()}, REQUEST_CODE);
        }
    }

    /**
     * Newest first. Empty when there's no permission or no videos.
     */
    public static List<VideoFile> findVideos(Context context) {
        List<VideoFile> result = new ArrayList<>();

        if (!hasPermission(context)) {
            return result;
        }

        // API 29+: every mounted volume, not only the primary one
        Uri collection = VERSION.SDK_INT >= 29 ?
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL) :
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI;

        String folderColumn = VERSION.SDK_INT >= 29 ? MediaStore.Video.Media.RELATIVE_PATH : MediaStore.Video.Media.BUCKET_DISPLAY_NAME;

        String[] projection = {
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                folderColumn,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.WIDTH,
                MediaStore.Video.Media.HEIGHT,
                MediaStore.Video.Media.DURATION
        };

        try (Cursor cursor = context.getContentResolver().query(
                collection, projection, null, null, MediaStore.Video.Media.DATE_MODIFIED + " DESC")) {
            if (cursor == null) {
                return result;
            }

            while (cursor.moveToNext() && result.size() < MAX_ITEMS) {
                String name = cursor.getString(1);

                if (name == null) {
                    continue;
                }

                String folder = cursor.getString(2);

                result.add(new VideoFile(
                        ContentUris.withAppendedId(collection, cursor.getLong(0)),
                        name,
                        folder != null ? folder : "",
                        cursor.getLong(3),
                        cursor.getInt(4),
                        cursor.getInt(5),
                        cursor.getLong(6)));
            }
        } catch (Exception e) { // SecurityException, broken provider on some firmwares
            Log.e(TAG, "Can't list the videos: %s", e.getMessage());
        }

        return result;
    }
}
