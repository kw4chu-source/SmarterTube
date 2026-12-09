package com.liskovsoft.smartyoutubetv2.tv.mod;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * MOD: the test build (package *.test) is a separate app next to the main one. On its first start it takes over
 * the settings of the main app: a copy of the main app's backup is put (over adb) to
 * {@code <external media dir>/import/} with the subfolders {@code shared_prefs} and {@code files}.<br/>
 * Runs from {@code attachBaseContext}, i.e. before anything reads the preferences.
 */
public final class ModTestImport {
    private static final String TAG = "ModTestImport";
    private static final String MARKER = ".mod_test_imported";
    private static final String PREFS_SUFFIX = "_preferences.xml";

    private ModTestImport() {
    }

    public static void runIfNeeded(Context context) {
        try {
            if (!context.getPackageName().endsWith(".test")) {
                return;
            }

            File marker = new File(context.getFilesDir(), MARKER);

            if (marker.exists()) {
                return;
            }

            File[] mediaDirs = context.getExternalMediaDirs();
            File source = mediaDirs != null && mediaDirs.length > 0 && mediaDirs[0] != null ? new File(mediaDirs[0], "import") : null;

            if (source == null || !source.isDirectory()) {
                return; // nothing prepared yet, try again on the next start
            }

            File dataDir = new File(context.getApplicationInfo().dataDir);
            String ownPrefs = context.getPackageName() + PREFS_SUFFIX;

            File[] prefs = new File(source, "shared_prefs").listFiles();

            if (prefs != null) {
                File target = new File(dataDir, "shared_prefs");
                target.mkdirs();

                for (File file : prefs) {
                    String name = file.getName();

                    if (name.endsWith(PREFS_SUFFIX)) {
                        name = ownPrefs; // <main package>_preferences.xml
                    }

                    copy(file, new File(target, name));
                }
            }

            copy(new File(source, "files"), context.getFilesDir());

            marker.createNewFile();
            Log.i(TAG, "Settings of the main app imported");
        } catch (Exception e) {
            Log.e(TAG, "Import failed: " + e.getMessage());
        }
    }

    private static void copy(File from, File to) throws IOException {
        if (from.isDirectory()) {
            to.mkdirs();
            File[] children = from.listFiles();

            if (children != null) {
                for (File child : children) {
                    copy(child, new File(to, child.getName()));
                }
            }
            return;
        }

        if (!from.isFile()) {
            return;
        }

        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            byte[] buffer = new byte[16 * 1024];
            int read;

            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
        }
    }
}
