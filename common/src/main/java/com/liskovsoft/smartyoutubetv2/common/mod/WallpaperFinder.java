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
 * MOD: lists the video and image files known to the system media index (internal storage and attached drives).<br/>
 * Tv boxes often ship without the system file picker (DocumentsUI), so ACTION_OPEN_DOCUMENT can't be relied on.
 */
public final class WallpaperFinder {
    private static final String TAG = WallpaperFinder.class.getSimpleName();
    private static final int REQUEST_CODE = 7341;
    private static final int MAX_ITEMS = 300;

    public static final class MediaFile {
        public final Uri uri;
        public final String name;
        public final String folder;
        public final long sizeBytes;
        public final int width;
        public final int height;
        public final long durationMs;

        MediaFile(Uri uri, String name, String folder, long sizeBytes, int width, int height, long durationMs) {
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

    private static String getPermission(boolean images) {
        if (VERSION.SDK_INT >= 33) {
            // Manifest.permission.READ_MEDIA_IMAGES / READ_MEDIA_VIDEO, API 33+
            return images ? "android.permission.READ_MEDIA_IMAGES" : "android.permission.READ_MEDIA_VIDEO";
        }

        return Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    public static boolean hasPermission(Context context, boolean images) {
        return VERSION.SDK_INT < 23 ||
                ContextCompat.checkSelfPermission(context, getPermission(images)) == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Shows the system permission dialog. The caller should ask the user to repeat the action afterwards.
     */
    public static void requestPermission(Context context, boolean images) {
        if (context instanceof Activity) {
            ActivityCompat.requestPermissions((Activity) context, new String[]{getPermission(images)}, REQUEST_CODE);
        }
    }

    /**
     * Newest first. Empty when there's no permission or no files.
     */
    public static List<MediaFile> find(Context context, boolean images) {
        List<MediaFile> result = new ArrayList<>();

        if (!hasPermission(context, images)) {
            return result;
        }

        // API 29+: every mounted volume, not only the primary one
        Uri collection;

        if (images) {
            collection = VERSION.SDK_INT >= 29 ?
                    MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL) :
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        } else {
            collection = VERSION.SDK_INT >= 29 ?
                    MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL) :
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        }

        // The column names are the same for both collections (MediaStore.MediaColumns)
        String folderColumn = VERSION.SDK_INT >= 29 ? "relative_path" : "bucket_display_name";

        List<String> projection = new ArrayList<>();
        projection.add(MediaStore.MediaColumns._ID);
        projection.add(MediaStore.MediaColumns.DISPLAY_NAME);
        projection.add(folderColumn);
        projection.add(MediaStore.MediaColumns.SIZE);
        projection.add(MediaStore.MediaColumns.WIDTH);
        projection.add(MediaStore.MediaColumns.HEIGHT);

        if (!images) {
            projection.add("duration");
        }

        try (Cursor cursor = context.getContentResolver().query(
                collection, projection.toArray(new String[0]), null, null, MediaStore.MediaColumns.DATE_MODIFIED + " DESC")) {
            if (cursor == null) {
                return result;
            }

            while (cursor.moveToNext() && result.size() < MAX_ITEMS) {
                String name = cursor.getString(1);

                if (name == null) {
                    continue;
                }

                String folder = cursor.getString(2);

                result.add(new MediaFile(
                        ContentUris.withAppendedId(collection, cursor.getLong(0)),
                        name,
                        folder != null ? folder : "",
                        cursor.getLong(3),
                        cursor.getInt(4),
                        cursor.getInt(5),
                        images ? 0 : cursor.getLong(6)));
            }
        } catch (Exception e) { // SecurityException, broken provider on some firmwares
            Log.e(TAG, "Can't list the media: %s", e.getMessage());
        }

        return result;
    }
}
