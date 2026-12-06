package com.local.tvboot;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.text.TextUtils;
import android.util.Log;

/**
 * Receives TV boot broadcasts and provides shared target-app launch helpers.
 */
public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "TVBoot";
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
}
