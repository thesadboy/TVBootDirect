package com.local.tvboot;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.ref.SoftReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Dynamically extracts and caches the final frame of the TV's own system boot animation zip
 * (e.g. /system/media/default_bootanimation.zip on Hisense VIDAA TVs) in Device-Protected
 * storage so cold boot transitions seamlessly from the OEM boot animation without bundling
 * any proprietary brand artwork inside the APK.
 */
final class SystemBootFrameLoader {

    private static final String TAG = "TVBoot";
    private static final String CACHE_FILE_NAME = "system_boot_last_frame.img";
    private static final String KEY_SOURCE_SIG = "system_boot_frame_sig";
    private static final int MAX_ENTRY_BYTES = 16 * 1024 * 1024;

    private static final String[] CANDIDATE_PATHS = new String[]{
            "/system/media/default_bootanimation.zip",
            "/product/media/default_bootanimation.zip",
            "/vendor/media/default_bootanimation.zip",
            "/system_ext/media/default_bootanimation.zip",
            "/odm/media/default_bootanimation.zip",
            "/oem/media/default_bootanimation.zip",
            "/system/media/bootanimation.zip",
            "/product/media/bootanimation.zip",
            "/vendor/media/bootanimation.zip",
            "/system_ext/media/bootanimation.zip",
            "/odm/media/bootanimation.zip",
            "/oem/media/bootanimation.zip"
    };

    private static final Object LOCK = new Object();
    private static volatile SoftReference<Bitmap> cachedBitmapRef = null;

    private SystemBootFrameLoader() {
    }

    private static Context getDeContext(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            return ctx.createDeviceProtectedStorageContext();
        }
        return ctx.getApplicationContext();
    }

    private static File getCacheFile(Context ctx) {
        return new File(getDeContext(ctx).getCacheDir(), CACHE_FILE_NAME);
    }

    private static SharedPreferences getDePrefs(Context ctx) {
        return getDeContext(ctx).getSharedPreferences(BootReceiver.PREFS_NAME, Context.MODE_PRIVATE);
    }

    static File findReadableBootAnimationZip() {
        for (String path : CANDIDATE_PATHS) {
            try {
                File f = new File(path);
                if (f.exists() && f.isFile() && f.canRead() && f.length() > 0L) {
                    return f;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    static boolean isAvailable(Context ctx) {
        File cached = getCacheFile(ctx);
        if (cached.exists() && cached.isFile() && cached.length() > 0L) {
            return true;
        }
        return findReadableBootAnimationZip() != null;
    }

    static void prewarmCacheAsync(final Context ctx) {
        final Context appCtx = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                loadLastFrameBitmap(appCtx);
            }
        }).start();
    }

    static Bitmap loadLastFrameBitmap(Context ctx) {
        synchronized (LOCK) {
            SoftReference<Bitmap> ref = cachedBitmapRef;
            if (ref != null) {
                Bitmap bmp = ref.get();
                if (bmp != null && !bmp.isRecycled()) {
                    return bmp;
                }
            }

            try {
                File cacheFile = getCacheFile(ctx);
                File sourceZip = findReadableBootAnimationZip();
                String currentSig = sourceZip != null
                        ? (sourceZip.getAbsolutePath() + "|" + sourceZip.length() + "|" + sourceZip.lastModified())
                        : "";
                String savedSig = getDePrefs(ctx).getString(KEY_SOURCE_SIG, "");

                boolean cacheValid = cacheFile.exists() && cacheFile.isFile() && cacheFile.length() > 0L
                        && (TextUtils.isEmpty(currentSig) || currentSig.equals(savedSig));

                if (!cacheValid && sourceZip != null) {
                    if (extractLastFrameToCache(sourceZip, cacheFile)) {
                        getDePrefs(ctx).edit().putString(KEY_SOURCE_SIG, currentSig).apply();
                        cacheValid = true;
                    }
                }

                if (cacheValid) {
                    Bitmap decoded = decodeScaledBitmap(ctx, cacheFile);
                    if (decoded != null) {
                        cachedBitmapRef = new SoftReference<>(decoded);
                        return decoded;
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "Failed to load system boot animation last frame: " + t.getMessage());
            }
            return null;
        }
    }

    private static boolean extractLastFrameToCache(File zipFile, File targetFile) {
        ZipFile zf = null;
        try {
            zf = new ZipFile(zipFile);
            String lastPartDir = parseLastPartDir(zf);

            List<String> partImages = new ArrayList<>();
            List<String> allImages = new ArrayList<>();
            Enumeration<? extends ZipEntry> entries = zf.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry == null || entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                if (!isImageEntry(name)) {
                    continue;
                }
                allImages.add(name);
                if (!TextUtils.isEmpty(lastPartDir) && name.startsWith(lastPartDir + "/")) {
                    partImages.add(name);
                }
            }

            List<String> candidates = !partImages.isEmpty() ? partImages : allImages;
            if (candidates.isEmpty()) {
                return false;
            }
            Collections.sort(candidates);
            String lastEntryName = candidates.get(candidates.size() - 1);
            ZipEntry entry = zf.getEntry(lastEntryName);
            if (entry == null) {
                return false;
            }

            byte[] data = readEntryBytes(zf, entry);
            if (data == null || data.length == 0) {
                return false;
            }

            File parent = targetFile.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            File tmp = new File(targetFile.getAbsolutePath() + ".tmp");
            FileOutputStream fos = null;
            try {
                fos = new FileOutputStream(tmp);
                fos.write(data);
                fos.flush();
            } finally {
                if (fos != null) {
                    try {
                        fos.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (targetFile.exists()) {
                targetFile.delete();
            }
            if (!tmp.renameTo(targetFile)) {
                tmp.delete();
                return false;
            }
            Log.i(TAG, "Cached system boot frame " + lastEntryName + " from " + zipFile.getAbsolutePath());
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "Failed to extract last frame from " + zipFile.getAbsolutePath() + ": " + t.getMessage());
            return false;
        } finally {
            if (zf != null) {
                try {
                    zf.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String parseLastPartDir(ZipFile zf) {
        ZipEntry desc = zf.getEntry("desc.txt");
        if (desc == null) {
            return null;
        }
        String lastPart = null;
        BufferedReader reader = null;
        try {
            reader = new BufferedReader(new InputStreamReader(zf.getInputStream(desc)));
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (TextUtils.isEmpty(trimmed) || trimmed.startsWith("#")) {
                    continue;
                }
                String[] tokens = trimmed.split("\\s+");
                // Standard Android bootanimation desc.txt part line: [p|c|f] <count> <pause> <path>
                if (tokens.length >= 4
                        && ("p".equals(tokens[0]) || "c".equals(tokens[0]) || "f".equals(tokens[0]))) {
                    String dir = tokens[3];
                    while (dir.endsWith("/")) {
                        dir = dir.substring(0, dir.length() - 1);
                    }
                    if (!TextUtils.isEmpty(dir)) {
                        lastPart = dir;
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (reader != null) {
                try {
                    reader.close();
                } catch (Throwable ignored) {
                }
            }
        }
        return lastPart;
    }

    private static boolean isImageEntry(String name) {
        if (TextUtils.isEmpty(name)) {
            return false;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".png")
                || lower.endsWith(".jpg")
                || lower.endsWith(".jpeg")
                || lower.endsWith(".webp");
    }

    private static byte[] readEntryBytes(ZipFile zf, ZipEntry entry) {
        InputStream in = null;
        try {
            in = zf.getInputStream(entry);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int total = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_ENTRY_BYTES) {
                    return null;
                }
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static Bitmap decodeScaledBitmap(Context ctx, File file) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }

        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int maxW = Math.max(dm.widthPixels, 1920);
        int maxH = Math.max(dm.heightPixels, 1080);

        int sampleSize = 1;
        while ((bounds.outWidth / sampleSize) > maxW * 2
                || (bounds.outHeight / sampleSize) > maxH * 2) {
            sampleSize *= 2;
        }

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sampleSize;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
    }
}
