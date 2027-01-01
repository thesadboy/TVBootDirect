package com.local.tvboot;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Zero-dependency GitHub Releases updater using HttpURLConnection + Android PackageInstaller.
 */
final class AppUpdater {

    static final String ACTION_INSTALL_COMMIT = "com.local.tvboot.ACTION_INSTALL_COMMIT";
    private static final String TAG = "TVBoot";
    private static final String GH_PROXY_PREFIX = "https://gh-proxy.com/";
    private static final String LATEST_RELEASE_API =
            "https://api.github.com/repos/thesadboy/TVBootDirect/releases/latest";
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 15000;
    private static final int MAX_REDIRECTS = 6;

    static final class ReleaseInfo {
        final String tagName;
        final String versionName;
        final String releaseNotes;
        final String apkUrl;
        final long apkSize;

        ReleaseInfo(String tagName, String versionName, String releaseNotes, String apkUrl, long apkSize) {
            this.tagName = tagName;
            this.versionName = versionName;
            this.releaseNotes = releaseNotes;
            this.apkUrl = apkUrl;
            this.apkSize = apkSize;
        }
    }

    static final class DownloadCancelledException extends IOException {
        DownloadCancelledException() {
            super("下载已取消");
        }
    }

    interface ProgressListener {
        void onProgress(long downloadedBytes, long totalBytes);
    }

    private AppUpdater() {}

    static String getCurrentVersionName() {
        return BuildConfig.VERSION_NAME;
    }

    private static String buildProxyUrl(String url) {
        if (TextUtils.isEmpty(url)) {
            return null;
        }
        if (url.startsWith(GH_PROXY_PREFIX)) {
            return null;
        }
        if (url.startsWith("https://github.com/") || url.startsWith("https://api.github.com/")) {
            return GH_PROXY_PREFIX + url;
        }
        return null;
    }

    static ReleaseInfo fetchLatestRelease() throws Exception {
        String proxyUrl = buildProxyUrl(LATEST_RELEASE_API);
        if (proxyUrl != null) {
            try {
                return fetchLatestReleaseFromUrl(proxyUrl);
            } catch (Exception proxyErr) {
                Log.w(TAG, "Proxy release check failed, falling back to direct GitHub API: "
                        + proxyErr.getMessage());
            }
        }
        return fetchLatestReleaseFromUrl(LATEST_RELEASE_API);
    }

    private static ReleaseInfo fetchLatestReleaseFromUrl(String urlStr) throws Exception {
        HttpURLConnection conn = openWithRedirects(urlStr, "application/vnd.github+json");
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code);
            }
            String body = readAll(conn.getInputStream());
            JSONObject root = new JSONObject(body);
            String tagName = root.optString("tag_name", "").trim();
            if (TextUtils.isEmpty(tagName)) {
                throw new IOException("未获取到有效版本信息");
            }
            String versionName = normalizeVersion(tagName);
            String notes = formatReleaseNotes(root.optString("body", ""));

            String apkUrl = null;
            long apkSize = -1;
            JSONArray assets = root.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.optJSONObject(i);
                    if (asset == null) continue;
                    String name = asset.optString("name", "");
                    if (name.toLowerCase().endsWith(".apk")) {
                        apkUrl = asset.optString("browser_download_url", "");
                        apkSize = asset.optLong("size", -1);
                        break;
                    }
                }
            }
            return new ReleaseInfo(tagName, versionName, notes, apkUrl, apkSize);
        } finally {
            conn.disconnect();
        }
    }

    static boolean isNewerVersion(String remoteVersion, String localVersion) {
        int[] r = parseVersionParts(remoteVersion);
        int[] l = parseVersionParts(localVersion);
        int len = Math.max(r.length, l.length);
        for (int i = 0; i < len; i++) {
            int rv = i < r.length ? r[i] : 0;
            int lv = i < l.length ? l[i] : 0;
            if (rv != lv) {
                return rv > lv;
            }
        }
        return false;
    }

    static File downloadApk(Context ctx, String apkUrl, long expectedSize,
                            AtomicBoolean cancelled, ProgressListener listener) throws Exception {
        if (TextUtils.isEmpty(apkUrl)) {
            throw new IOException("当前 Release 未附带 APK 文件");
        }
        if (cancelled != null && cancelled.get()) {
            throw new DownloadCancelledException();
        }
        String proxyUrl = buildProxyUrl(apkUrl);
        if (proxyUrl != null) {
            try {
                return downloadApkFromUrl(ctx, proxyUrl, expectedSize, cancelled, listener);
            } catch (DownloadCancelledException cancelledErr) {
                throw cancelledErr;
            } catch (Exception proxyErr) {
                Log.w(TAG, "Proxy APK download failed, falling back to direct URL: "
                        + proxyErr.getMessage());
                if (cancelled != null && cancelled.get()) {
                    throw new DownloadCancelledException();
                }
                if (listener != null) {
                    listener.onProgress(0, expectedSize);
                }
            }
        }
        return downloadApkFromUrl(ctx, apkUrl, expectedSize, cancelled, listener);
    }

    private static File downloadApkFromUrl(Context ctx, String urlStr, long expectedSize,
                                           AtomicBoolean cancelled, ProgressListener listener) throws Exception {
        if (cancelled != null && cancelled.get()) {
            throw new DownloadCancelledException();
        }
        File outFile = new File(ctx.getCacheDir(), "tvboot_update.apk");
        deleteQuietly(outFile);
        HttpURLConnection conn = openWithRedirects(urlStr, "application/octet-stream");
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("下载失败 (HTTP " + code + ")");
            }
            long contentLength = conn.getContentLengthLong();
            long total = contentLength > 0 ? contentLength : expectedSize;
            long downloaded = 0;
            byte[] buf = new byte[16 * 1024];
            try (InputStream in = conn.getInputStream();
                 OutputStream out = new FileOutputStream(outFile)) {
                int n;
                long lastNotify = 0;
                while ((n = in.read(buf)) != -1) {
                    if (cancelled != null && cancelled.get()) {
                        throw new DownloadCancelledException();
                    }
                    out.write(buf, 0, n);
                    downloaded += n;
                    long now = System.currentTimeMillis();
                    if (listener != null && (now - lastNotify >= 120 || downloaded == total)) {
                        lastNotify = now;
                        listener.onProgress(downloaded, total);
                    }
                }
                out.flush();
            }
            long verifySize = contentLength > 0 ? contentLength : expectedSize;
            if (verifySize > 0 && downloaded != verifySize) {
                throw new IOException("安装包下载不完整，请重试");
            }
            if (downloaded <= 0) {
                throw new IOException("安装包内容为空");
            }
            if (!isValidZipHeader(outFile)) {
                throw new IOException("下载内容不是有效的 APK 安装包");
            }
            if (listener != null) {
                listener.onProgress(downloaded, total > 0 ? total : downloaded);
            }
            return outFile;
        } catch (Exception e) {
            deleteQuietly(outFile);
            throw e;
        } finally {
            conn.disconnect();
        }
    }

    private static boolean isValidZipHeader(File file) {
        try (InputStream in = new FileInputStream(file)) {
            int b0 = in.read();
            int b1 = in.read();
            return b0 == 0x50 && b1 == 0x4B; // 'P', 'K'
        } catch (IOException ignored) {
            return false;
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    static void installApkWithPackageInstaller(Context ctx, File apkFile) throws IOException {
        PackageInstaller installer = ctx.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(ctx.getPackageName());
        params.setSize(apkFile.length());

        int sessionId = installer.createSession(params);
        PackageInstaller.Session session = null;
        try {
            session = installer.openSession(sessionId);
            try (InputStream in = new FileInputStream(apkFile);
                 OutputStream out = session.openWrite("update.apk", 0, apkFile.length())) {
                byte[] buf = new byte[32 * 1024];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
                session.fsync(out);
            }

            Intent callbackIntent = new Intent(ctx, MainActivity.class);
            callbackIntent.setAction(ACTION_INSTALL_COMMIT);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                flags |= PendingIntent.FLAG_MUTABLE;
            }
            PendingIntent pendingIntent = PendingIntent.getActivity(ctx, 1001, callbackIntent, flags);
            session.commit(pendingIntent.getIntentSender());
        } catch (IOException e) {
            Log.e(TAG, "PackageInstaller commit failed", e);
            if (session != null) {
                try {
                    session.abandon();
                } catch (Throwable ignored) {
                }
            }
            throw e;
        } finally {
            if (session != null) {
                try {
                    session.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static HttpURLConnection openWithRedirects(String urlStr, String accept) throws IOException {
        String current = urlStr;
        for (int i = 0; i < MAX_REDIRECTS; i++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "TVBootDirect/" + getCurrentVersionName());
            if (accept != null) {
                conn.setRequestProperty("Accept", accept);
            }
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307
                    || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (TextUtils.isEmpty(location)) {
                    throw new IOException("重定向缺少目标地址");
                }
                current = new URL(new URL(current), location).toString();
                continue;
            }
            return conn;
        }
        throw new IOException("重定向次数过多");
    }

    private static String readAll(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    static String formatReleaseNotes(String raw) {
        if (TextUtils.isEmpty(raw)) {
            return "";
        }
        String[] lines = raw.replace("\r\n", "\n").split("\n");
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.toLowerCase().contains("full changelog")) {
                continue;
            }
            if (trimmed.startsWith("https://github.com/") && trimmed.contains("/compare/")) {
                continue;
            }
            // Strip common Markdown syntax so the TV dialog displays clean, readable text
            String cleaned = line
                    .replaceAll("^\\s*#{1,6}\\s+", "")
                    .replace("**", "")
                    .replace("`", "");
            if (sb.length() == 0 && cleaned.trim().isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(cleaned);
        }
        return sb.toString().trim();
    }

    static String normalizeVersion(String raw) {
        if (raw == null) return "0.0.0";
        String s = raw.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1);
        }
        return s;
    }

    private static int[] parseVersionParts(String version) {
        String clean = normalizeVersion(version);
        int dash = clean.indexOf('-');
        if (dash >= 0) {
            clean = clean.substring(0, dash);
        }
        String[] segs = clean.split("\\.");
        int[] out = new int[segs.length];
        for (int i = 0; i < segs.length; i++) {
            try {
                out[i] = Integer.parseInt(segs[i].replaceAll("[^0-9]", ""));
            } catch (NumberFormatException ignored) {
                out[i] = 0;
            }
        }
        return out;
    }
}
