package com.local.tvboot;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;

import java.util.List;

/**
 * Receives TV boot broadcasts and provides shared target-app launch helpers.
 */
public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "TVBoot";
    private static final int LOCAL_ADB_PORT = 5555;
    private static final int LOCAL_ADB_BOOT_TIMEOUT_MS = 10000;
    public static final String PREFS_NAME = "boot_prefs";
    public static final String KEY_TARGET_PACKAGE = "target_package";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        Log.i(TAG, "Received action: " + action);
        launchTargetApp(context);
    }

    public static String getTargetPackage(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String pkg = prefs.getString(KEY_TARGET_PACKAGE, "");
        return pkg != null ? pkg.trim() : "";
    }

    public static void setTargetPackage(Context context, String packageName) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_TARGET_PACKAGE, packageName)
                .apply();
    }

    public static boolean launchTargetApp(Context context) {
        return launchPackage(context, getTargetPackage(context));
    }

    /**
     * Attempts to launch the specified package via standard or Leanback launcher Intent.
     *
     * @return true if startActivity succeeded, false otherwise.
     */
    public static boolean launchPackage(Context context, String packageName) {
        if (TextUtils.isEmpty(packageName)) {
            Log.w(TAG, "No target package configured");
            return false;
        }

        PackageManager pm = context.getPackageManager();
        Intent launchIntent = pm.getLaunchIntentForPackage(packageName);
        if (launchIntent == null) {
            launchIntent = pm.getLeanbackLaunchIntentForPackage(packageName);
        }

        if (launchIntent == null) {
            Log.e(TAG, "No launchable activity found for " + packageName);
            return false;
        }

        launchIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TOP
                        | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        );

        try {
            context.startActivity(launchIntent);
            Log.i(TAG, "Successfully launched " + packageName);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to launch " + packageName, e);
            return false;
        }
    }

    /**
     * Resolves the HOME activity component ("pkg/cls") if the target package is a launcher.
     * Returns null for regular non-HOME apps.
     */
    public static String findHomeActivityComponent(Context context, String packageName) {
        if (TextUtils.isEmpty(packageName)) {
            return null;
        }
        Intent homeIntent = new Intent(Intent.ACTION_MAIN);
        homeIntent.addCategory(Intent.CATEGORY_HOME);
        homeIntent.setPackage(packageName);
        List<ResolveInfo> list = context.getPackageManager().queryIntentActivities(homeIntent, 0);
        if (list != null) {
            for (ResolveInfo info : list) {
                if (info.activityInfo != null && packageName.equals(info.activityInfo.packageName)) {
                    return info.activityInfo.packageName + "/" + info.activityInfo.name;
                }
            }
        }
        return null;
    }

    /**
     * Best-effort synchronization of system boot/STR/HOME properties via local ADB.
     * Works generically for any target app (both third-party launchers and regular apps).
     */
    public static void syncSystemBootConfigAsync(
            final Context context,
            final String targetPackage,
            final String previousTargetPackage) {
        if (Settings.Global.getInt(context.getContentResolver(), Settings.Global.ADB_ENABLED, 0) != 1) {
            return;
        }
        final Context appCtx = context.getApplicationContext();
        final String homeComponent = findHomeActivityComponent(appCtx, targetPackage);

        new Thread(new Runnable() {
            @Override
            public void run() {
                LocalAdbClient adb = null;
                try {
                    adb = new LocalAdbClient(appCtx);
                    adb.connect("127.0.0.1", LOCAL_ADB_PORT, LOCAL_ADB_BOOT_TIMEOUT_MS);

                    if (TextUtils.isEmpty(targetPackage)) {
                        adb.runShell("setprop persist.sys.boot.source_pkg ''");
                        if (!TextUtils.isEmpty(previousTargetPackage)) {
                            String currentHomeProp = adb.runShell("getprop persist.vt.use_home_pkg");
                            if (previousTargetPackage.equals(currentHomeProp)) {
                                adb.runShell("setprop persist.vt.use_home_pkg ''");
                            }
                        }
                        Log.i(TAG, "Cleared system boot properties");
                    } else {
                        // Allow 3rd-party boot/accessibility processes on Android 14 Hisense TVs
                        adb.runShell("setprop persist.vt.hi_intercept_proc 0");
                        // Native STR standby-wakeup boot target (works for any app)
                        adb.runShell("setprop persist.sys.boot.source_pkg " + targetPackage);
                        // If target is a HOME launcher, also align system HOME role & property
                        if (!TextUtils.isEmpty(homeComponent)) {
                            adb.runShell("cmd package set-home-activity " + homeComponent);
                            adb.runShell("setprop persist.vt.use_home_pkg " + targetPackage);
                        }
                        Log.i(TAG, "Synced system boot config for " + targetPackage
                                + (homeComponent != null ? " (HOME=" + homeComponent + ")" : ""));
                    }
                } catch (Exception e) {
                    Log.w(TAG, "System boot config sync skipped/failed: " + e.getMessage());
                } finally {
                    if (adb != null) {
                        adb.close();
                    }
                }
            }
        }).start();
    }
}
