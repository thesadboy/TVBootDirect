package com.local.tvboot;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.UserManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Receives TV boot broadcasts and provides shared target-app launch helpers.
 */
public class BootReceiver extends BroadcastReceiver {

    private static final String TAG = "TVBoot";
    private static final int LOCAL_ADB_PORT = 5555;
    private static final int LOCAL_ADB_BOOT_TIMEOUT_MS = 10000;
    private static final int LOCAL_ADB_HEAL_TIMEOUT_MS = 5000;
    private static final long AUTO_LAUNCH_COOLDOWN_MS = 15000L;
    public static final String PREFS_NAME = "boot_prefs";
    public static final String KEY_TARGET_PACKAGE = "target_package";
    public static final String KEY_A11Y_DESIRED = "a11y_desired";
    private static final String KEY_LAST_HANDLED_BOOT_COUNT = "last_handled_boot_count";
    private static final long FIRST_RUN_BOOT_WINDOW_MS = 180_000L;
    private static final String HISENSE_TILE_TRANSITION_PKG = "com.hisense.tv.tiletransition";
    private static final String HISENSE_STR_STARTUP_PKG_KEY = "settings_startup_source_custom_pkg_key";
    private static final String HISENSE_DEFAULT_LAUNCHER_PKG = "com.jamdeo.tv.vod";

    private static final AtomicBoolean SELF_HEAL_RUNNING = new AtomicBoolean(false);
    private static final ExecutorService SYSTEM_CONFIG_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Pattern SAFE_SHELL_TOKEN = Pattern.compile("^[A-Za-z0-9._/$:-]+$");
    private static volatile long lastAutoLaunchTimeMs = 0L;
    private static volatile String lastAutoLaunchPackage = "";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        Log.i(TAG, "Received action: " + action);

        // During LOCKED_BOOT_COMPLETED, credential-encrypted storage and normal (non-directBootAware)
        // target launchers are not yet available. DirectBootHomeActivity handles this phase;
        // avoid touching CE storage or launching prematurely here (which previously crashed the
        // process and caused DirectBootHomeActivity to flash/restart).
        if (Intent.ACTION_LOCKED_BOOT_COMPLETED.equals(action) || !isUserUnlocked(context)) {
            Log.i(TAG, "User still locked during " + action + ", deferring to unlock/BOOT_COMPLETED");
            return;
        }

        ensureBootReceiverEnabled(context);
        String target = getTargetPackage(context);
        if (!TextUtils.isEmpty(target) && shouldAutoLaunchForCurrentBoot(context)) {
            markCurrentBootHandled(context);
            BootAccessibilityService.launchTargetWithSeamlessOverlay(context, target);
        }
        trySelfHealAccessibilityAsync(context, null);
    }

    static int getCurrentBootCount(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                return Settings.Global.getInt(
                        context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
            } catch (Throwable ignored) {
                return -1;
            }
        }
        return -1;
    }

    public static void markCurrentBootHandled(Context context) {
        int bootCount = getCurrentBootCount(context);
        if (bootCount >= 0) {
            getPrefs(context)
                    .edit()
                    .putInt(KEY_LAST_HANDLED_BOOT_COUNT, bootCount)
                    .apply();
        }
    }

    public static boolean shouldAutoLaunchForCurrentBoot(Context context) {
        int current = getCurrentBootCount(context);
        if (current >= 0) {
            int last = getPrefs(context).getInt(KEY_LAST_HANDLED_BOOT_COUNT, -1);
            if (last == current) {
                return false;
            }
            if (last < 0) {
                // First time recording boot_count (e.g. right after upgrading from an older version):
                // only treat as a real boot if system uptime is still within 3 minutes.
                boolean nearBoot = android.os.SystemClock.elapsedRealtime() < FIRST_RUN_BOOT_WINDOW_MS;
                if (!nearBoot) {
                    markCurrentBootHandled(context);
                }
                return nearBoot;
            }
            return true;
        }
        return android.os.SystemClock.elapsedRealtime() < FIRST_RUN_BOOT_WINDOW_MS;
    }

    private static boolean isUserUnlocked(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return true;
        }
        UserManager um = (UserManager) context.getSystemService(Context.USER_SERVICE);
        return um == null || um.isUserUnlocked();
    }

    private static SharedPreferences getPrefs(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            Context deContext = context.createDeviceProtectedStorageContext();
            SharedPreferences dePrefs = deContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            if (!dePrefs.contains(KEY_TARGET_PACKAGE) || !dePrefs.contains(KEY_A11Y_DESIRED)) {
                try {
                    SharedPreferences cePrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                    SharedPreferences.Editor editor = dePrefs.edit();
                    boolean changed = false;
                    if (!dePrefs.contains(KEY_TARGET_PACKAGE)) {
                        String legacy = cePrefs.getString(KEY_TARGET_PACKAGE, "");
                        if (!TextUtils.isEmpty(legacy)) {
                            editor.putString(KEY_TARGET_PACKAGE, legacy);
                            changed = true;
                        }
                    }
                    if (!dePrefs.contains(KEY_A11Y_DESIRED) && cePrefs.contains(KEY_A11Y_DESIRED)) {
                        editor.putBoolean(KEY_A11Y_DESIRED, cePrefs.getBoolean(KEY_A11Y_DESIRED, false));
                        changed = true;
                    }
                    if (changed) {
                        editor.apply();
                    }
                } catch (IllegalStateException ignored) {
                    // Credential-encrypted storage unavailable during direct boot.
                }
            }
            return dePrefs;
        }
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static String getTargetPackage(Context context) {
        SharedPreferences prefs = getPrefs(context);
        String pkg = prefs.getString(KEY_TARGET_PACKAGE, "");
        return pkg != null ? pkg.trim() : "";
    }

    public static void setTargetPackage(Context context, String packageName) {
        String normalized = packageName != null ? packageName.trim() : "";
        getPrefs(context)
                .edit()
                .putString(KEY_TARGET_PACKAGE, normalized)
                .apply();
        syncDirectBootHomeComponent(context, normalized);
    }

    /**
     * Re-enables BootReceiver if Hisense's system optimizer silently placed it into disabledComponents.
     */
    public static void ensureBootReceiverEnabled(Context context) {
        try {
            ComponentName component = new ComponentName(context, BootReceiver.class);
            PackageManager pm = context.getPackageManager();
            int state = pm.getComponentEnabledSetting(component);
            if (state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    || state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER) {
                pm.setComponentEnabledSetting(
                        component,
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP);
                Log.i(TAG, "Restored BootReceiver enabled state");
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to restore BootReceiver state: " + e.getMessage());
        }
    }

    /**
     * Checks whether a package is currently installed (requires unlocked user for CE apps).
     */
    public static boolean isPackageInstalled(Context context, String packageName) {
        if (TextUtils.isEmpty(packageName)) {
            return false;
        }
        try {
            context.getPackageManager().getPackageInfo(packageName, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (Throwable ignored) {
            return true;
        }
    }

    /**
     * If the user is unlocked and the saved boot target package was uninstalled externally,
     * automatically clears the stale target, disables DirectBootHomeActivity, and cleans up
     * system boot/HOME properties so the TV falls back cleanly to its default desktop.
     *
     * @return true if a stale uninstalled target was detected and cleared.
     */
    public static boolean clearTargetIfUninstalled(Context context) {
        if (!isUserUnlocked(context)) {
            return false;
        }
        String target = getTargetPackage(context);
        if (TextUtils.isEmpty(target)) {
            return false;
        }
        if (!isPackageInstalled(context, target)) {
            Log.i(TAG, "Configured target package no longer installed (" + target + "), clearing stale config");
            setTargetPackage(context, "");
            syncSystemBootConfigAsync(context, "", target);
            return true;
        }
        return false;
    }

    /**
     * Enables DirectBootHomeActivity only when a launcher target package is configured
     * AND transition animation is enabled, so installing the app, clearing the target,
     * selecting a regular non-launcher app, or turning off transition animation never
     * hijacks HOME/boot.
     */
    public static void syncDirectBootHomeComponent(Context context, String targetPackage) {
        if (!isUserUnlocked(context)) {
            return;
        }
        try {
            ComponentName component = new ComponentName(context, DirectBootHomeActivity.class);
            boolean isLauncherTarget = !TextUtils.isEmpty(targetPackage)
                    && !TextUtils.isEmpty(findHomeActivityComponent(context, targetPackage));
            boolean shouldEnable = isLauncherTarget && TransitionConfig.isEnabled(context);
            int desiredState = shouldEnable
                    ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
            PackageManager pm = context.getPackageManager();
            if (pm.getComponentEnabledSetting(component) != desiredState) {
                pm.setComponentEnabledSetting(component, desiredState, PackageManager.DONT_KILL_APP);
                Log.i(TAG, "Set DirectBootHomeActivity enabled=" + shouldEnable);
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to update DirectBootHomeActivity state: " + e.getMessage());
        }
    }

    public static boolean isAccessibilityDesired(Context context) {
        return getPrefs(context).getBoolean(KEY_A11Y_DESIRED, false);
    }

    public static void setAccessibilityDesired(Context context, boolean desired) {
        getPrefs(context)
                .edit()
                .putBoolean(KEY_A11Y_DESIRED, desired)
                .apply();
    }

    /**
     * Strict whitelist check for package/component/settings tokens interpolated into local ADB shell commands.
     */
    public static boolean isSafeShellToken(String value) {
        return !TextUtils.isEmpty(value) && SAFE_SHELL_TOKEN.matcher(value).matches();
    }

    public static boolean isAccessibilityServiceEnabled(Context context) {
        String enabledServices = Settings.Secure.getString(
                context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        );
        if (TextUtils.isEmpty(enabledServices)) {
            return false;
        }
        String pkg = context.getPackageName();
        String full = pkg + "/" + BootAccessibilityService.class.getName();
        String shortName = pkg + "/.BootAccessibilityService";
        for (String part : enabledServices.split(":")) {
            String trimmed = part != null ? part.trim() : "";
            if (full.equals(trimmed) || shortName.equals(trimmed)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Deduplicates existing enabled_accessibility_services entries and appends targetComponent.
     */
    public static String mergeAccessibilityServices(String current, String pkg, String fullComponent) {
        String shortComponent = pkg + "/.BootAccessibilityService";
        Set<String> unique = new LinkedHashSet<>();
        if (!TextUtils.isEmpty(current) && !"null".equals(current)) {
            String[] parts = current.split(":");
            for (String part : parts) {
                String trimmed = part != null ? part.trim() : "";
                if (TextUtils.isEmpty(trimmed) || "null".equals(trimmed)) {
                    continue;
                }
                if (trimmed.equals(fullComponent) || trimmed.equals(shortComponent)) {
                    continue;
                }
                unique.add(trimmed);
            }
        }
        unique.add(fullComponent);

        StringBuilder sb = new StringBuilder();
        for (String item : unique) {
            if (sb.length() > 0) {
                sb.append(':');
            }
            sb.append(item);
        }
        return sb.toString();
    }

    /**
     * Hardens background/Doze permissions and enables BootAccessibilityService via an active LocalAdbClient.
     */
    public static void hardenAndEnableAccessibility(
            LocalAdbClient adb, Context context, boolean suppressNextAutoLaunch) throws Exception {
        String pkg = context.getPackageName();
        String serviceComponent = pkg + "/" + BootAccessibilityService.class.getName();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            adb.runShell("appops set " + pkg + " ACCESS_RESTRICTED_SETTINGS allow");
        }
        // Background & Doze whitelist hardening to minimize system kills.
        adb.runShell("dumpsys deviceidle whitelist +" + pkg);
        adb.runShell("appops set " + pkg + " RUN_IN_BACKGROUND allow");
        adb.runShell("appops set " + pkg + " RUN_ANY_IN_BACKGROUND allow");
        adb.runShell("am set-standby-bucket " + pkg + " active");
        adb.runShell("setprop persist.vt.hi_intercept_proc 0");
        ensureBootReceiverEnabled(context);

        String current = adb.runShell("settings get secure enabled_accessibility_services");
        String updated = mergeAccessibilityServices(current, pkg, serviceComponent);
        if (!isSafeShellToken(updated)) {
            throw new IllegalStateException("检测到异常的无障碍服务配置值，已中止写入");
        }

        if (suppressNextAutoLaunch) {
            BootAccessibilityService.suppressNextAutoLaunch = true;
        }
        try {
            adb.runShell("settings put secure enabled_accessibility_services '" + updated + "'");
            adb.runShell("settings put secure accessibility_enabled 1");

            String verify = adb.runShell("settings get secure enabled_accessibility_services");
            String shortComponent = pkg + "/.BootAccessibilityService";
            boolean verified = false;
            if (!TextUtils.isEmpty(verify)) {
                for (String part : verify.split(":")) {
                    String trimmed = part != null ? part.trim() : "";
                    if (serviceComponent.equals(trimmed) || shortComponent.equals(trimmed)) {
                        verified = true;
                        break;
                    }
                }
            }
            if (!verified) {
                throw new IllegalStateException("系统未允许开启无障碍服务（当前值：" + verify + "）");
            }
        } catch (Exception e) {
            if (suppressNextAutoLaunch) {
                BootAccessibilityService.suppressNextAutoLaunch = false;
            }
            throw e;
        }
    }

    /**
     * Blocking variant of trySelfHealAccessibilityAsync for use inside goAsync() worker threads.
     */
    static void trySelfHealAccessibilityBlocking(final Context context) {
        final Context appCtx = context.getApplicationContext();
        if (!isAccessibilityDesired(appCtx) || isAccessibilityServiceEnabled(appCtx)) {
            return;
        }
        if (Settings.Global.getInt(appCtx.getContentResolver(), Settings.Global.ADB_ENABLED, 0) != 1) {
            return;
        }
        if (!SELF_HEAL_RUNNING.compareAndSet(false, true)) {
            return;
        }
        LocalAdbClient adb = null;
        try {
            adb = new LocalAdbClient(appCtx);
            adb.connect("127.0.0.1", LOCAL_ADB_PORT, LOCAL_ADB_HEAL_TIMEOUT_MS);
            hardenAndEnableAccessibility(adb, appCtx, true);
            Log.i(TAG, "Self-healed accessibility service via local ADB");
        } catch (Exception e) {
            Log.w(TAG, "Self-heal accessibility skipped/failed: " + e.getMessage());
        } finally {
            SELF_HEAL_RUNNING.set(false);
            if (adb != null) {
                adb.close();
            }
        }
    }

    /**
     * Silently re-enables accessibility if the user had enabled it previously and the system dropped it.
     */
    public static void trySelfHealAccessibilityAsync(final Context context, final Runnable onHealed) {
        final Context appCtx = context.getApplicationContext();
        if (!isAccessibilityDesired(appCtx) || isAccessibilityServiceEnabled(appCtx)) {
            return;
        }
        if (Settings.Global.getInt(appCtx.getContentResolver(), Settings.Global.ADB_ENABLED, 0) != 1) {
            return;
        }
        if (!SELF_HEAL_RUNNING.compareAndSet(false, true)) {
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                LocalAdbClient adb = null;
                try {
                    adb = new LocalAdbClient(appCtx);
                    adb.connect("127.0.0.1", LOCAL_ADB_PORT, LOCAL_ADB_HEAL_TIMEOUT_MS);
                    hardenAndEnableAccessibility(adb, appCtx, true);
                    Log.i(TAG, "Self-healed accessibility service via local ADB");
                    if (onHealed != null) {
                        onHealed.run();
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Self-heal accessibility skipped/failed: " + e.getMessage());
                } finally {
                    SELF_HEAL_RUNNING.set(false);
                    if (adb != null) {
                        adb.close();
                    }
                }
            }
        }).start();
    }

    public static boolean launchTargetApp(Context context) {
        return launchPackageAuto(context, getTargetPackage(context));
    }

    /**
     * Auto-launch helper with a short cooldown to avoid duplicate launches across
     * DirectBootHomeActivity, BootAccessibilityService, and BootReceiver.
     */
    public static boolean launchPackageAuto(Context context, String packageName) {
        if (TextUtils.isEmpty(packageName)) {
            return false;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        if (packageName.equals(lastAutoLaunchPackage)
                && (now - lastAutoLaunchTimeMs) < AUTO_LAUNCH_COOLDOWN_MS) {
            Log.i(TAG, "Skipping duplicate auto-launch for " + packageName);
            return true;
        }
        boolean ok = launchPackage(context, packageName);
        if (ok) {
            lastAutoLaunchPackage = packageName;
            lastAutoLaunchTimeMs = now;
        }
        return ok;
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

        // For launcher targets (CATEGORY_HOME), prefer launching via CATEGORY_HOME so cold boot
        // and post-boot Home key presses share the exact same single task without re-creating
        // a second Activity instance or flashing on the first Home press.
        String homeComp = findHomeActivityComponent(context, packageName);
        if (!TextUtils.isEmpty(homeComp)) {
            Intent homeIntent = new Intent(Intent.ACTION_MAIN);
            homeIntent.addCategory(Intent.CATEGORY_HOME);
            homeIntent.setPackage(packageName);
            homeIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            try {
                context.startActivity(homeIntent);
                Log.i(TAG, "Successfully launched launcher via CATEGORY_HOME: " + packageName);
                return true;
            } catch (Exception e) {
                Log.w(TAG, "CATEGORY_HOME launch failed for " + packageName
                        + ", falling back to launcher intent: " + e.getMessage());
            }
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
     * Synchronizes system boot/STR/HOME properties via local ADB.
     *
     * When transition animation is enabled, sets DirectBootHomeActivity (directBootAware=true,
     * transparent two-activity split) as both system HOME and Hisense's persist.vt.use_home_pkg.
     * This ensures cold boot ALWAYS bypasses JuHaoKan (without disabling JuHaoKan or breaking
     * AI SmartImages) and stays 100% resilient against any memory cleaner, forceStopPackage,
     * or sudden power loss.
     */
    public static void syncSystemBootConfigAsync(
            final Context context,
            final String targetPackage,
            final String previousTargetPackage) {
        if (Settings.Global.getInt(context.getContentResolver(), Settings.Global.ADB_ENABLED, 0) != 1) {
            return;
        }
        final Context appCtx = context.getApplicationContext();
        SYSTEM_CONFIG_EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                syncSystemBootConfigNow(appCtx, targetPackage, previousTargetPackage);
            }
        });
    }

    /**
     * Submits boot config sync on the single-threaded executor and blocks until completion.
     */
    static void syncSystemBootConfigBlocking(
            final Context context,
            final String targetPackage,
            final String previousTargetPackage) {
        if (Settings.Global.getInt(context.getContentResolver(), Settings.Global.ADB_ENABLED, 0) != 1) {
            return;
        }
        final Context appCtx = context.getApplicationContext();
        try {
            SYSTEM_CONFIG_EXECUTOR.submit(new Runnable() {
                @Override
                public void run() {
                    syncSystemBootConfigNow(appCtx, targetPackage, previousTargetPackage);
                }
            }).get();
        } catch (Exception e) {
            Log.w(TAG, "Blocking boot config sync failed: " + e.getMessage());
        }
    }

    private static void syncSystemBootConfigNow(
            final Context appCtx,
            final String targetPackage,
            final String previousTargetPackage) {
        final String homeComponent = findHomeActivityComponent(appCtx, targetPackage);
        LocalAdbClient adb = null;
        try {
            adb = new LocalAdbClient(appCtx);
            adb.connect("127.0.0.1", LOCAL_ADB_PORT, LOCAL_ADB_BOOT_TIMEOUT_MS);

            String tileTransitionPath = adb.runShell("pm path " + HISENSE_TILE_TRANSITION_PKG);
            boolean hasHisenseTileTransition = tileTransitionPath != null
                    && tileTransitionPath.contains("package:");

            if (TextUtils.isEmpty(targetPackage)) {
                adb.runShell("setprop persist.sys.boot.source_pkg ''");
                String currentHomeProp = adb.runShell("getprop persist.vt.use_home_pkg");
                if (appCtx.getPackageName().equals(currentHomeProp)
                        || (!TextUtils.isEmpty(previousTargetPackage)
                        && previousTargetPackage.equals(currentHomeProp))) {
                    adb.runShell("setprop persist.vt.use_home_pkg ''");
                }
                if (hasHisenseTileTransition) {
                    String rawStrPkg = adb.runShell("settings get system " + HISENSE_STR_STARTUP_PKG_KEY);
                    String currentStrPkg = rawStrPkg != null ? rawStrPkg.trim() : "";
                    if ("HOME".equals(currentStrPkg)
                            || (!TextUtils.isEmpty(previousTargetPackage)
                            && previousTargetPackage.equals(currentStrPkg))) {
                        String vodPath = adb.runShell("pm path " + HISENSE_DEFAULT_LAUNCHER_PKG);
                        if (vodPath != null && vodPath.contains("package:")) {
                            adb.runShell("settings put system " + HISENSE_STR_STARTUP_PKG_KEY
                                    + " " + HISENSE_DEFAULT_LAUNCHER_PKG);
                        } else {
                            adb.runShell("settings delete system " + HISENSE_STR_STARTUP_PKG_KEY);
                        }
                    }
                }
                Log.i(TAG, "Cleared system boot properties");
            } else if (!isSafeShellToken(targetPackage)) {
                Log.w(TAG, "Skipping boot config sync for unsafe package token: " + targetPackage);
            } else {
                // Allow 3rd-party boot/accessibility processes on Android 14 Hisense TVs
                adb.runShell("setprop persist.vt.hi_intercept_proc 0");
                // Native STR standby-wakeup boot target (works for any app)
                adb.runShell("setprop persist.sys.boot.source_pkg " + targetPackage);

                boolean transitionEnabled = TransitionConfig.isEnabled(appCtx);
                if (transitionEnabled && !TextUtils.isEmpty(homeComponent)) {
                    syncDirectBootHomeComponent(appCtx, targetPackage);
                    String directBootHome = appCtx.getPackageName() + "/"
                            + DirectBootHomeActivity.class.getName();
                    adb.runShell("setprop persist.vt.use_home_pkg " + appCtx.getPackageName());
                    adb.runShell("cmd package set-home-activity " + directBootHome);
                    if (hasHisenseTileTransition) {
                        // Delegate Hisense STR wakeup to CATEGORY_HOME so wakeup lands on
                        // our transparent router -> target launcher (and falls back cleanly
                        // to JuHaoKan if this app is ever uninstalled).
                        adb.runShell("settings put system " + HISENSE_STR_STARTUP_PKG_KEY + " HOME");
                    }
                    Log.i(TAG, "Synced DirectBoot HOME for " + targetPackage
                            + " (HOME=" + directBootHome
                            + ", use_home_pkg=" + appCtx.getPackageName() + ")");
                } else if (!TextUtils.isEmpty(homeComponent) && isSafeShellToken(homeComponent)) {
                    adb.runShell("setprop persist.vt.use_home_pkg " + targetPackage);
                    adb.runShell("cmd package set-home-activity " + homeComponent);
                    if (hasHisenseTileTransition) {
                        adb.runShell("settings put system " + HISENSE_STR_STARTUP_PKG_KEY + " HOME");
                    }
                    Log.i(TAG, "Synced native HOME for " + targetPackage
                            + " (HOME=" + homeComponent + ")");
                } else {
                    // Regular non-launcher target: never hijack system HOME key
                    syncDirectBootHomeComponent(appCtx, targetPackage);
                    String currentHomeProp = adb.runShell("getprop persist.vt.use_home_pkg");
                    if (appCtx.getPackageName().equals(currentHomeProp)
                            || (!TextUtils.isEmpty(previousTargetPackage)
                            && previousTargetPackage.equals(currentHomeProp))) {
                        adb.runShell("setprop persist.vt.use_home_pkg ''");
                    }
                    if (hasHisenseTileTransition) {
                        adb.runShell("settings put system " + HISENSE_STR_STARTUP_PKG_KEY
                                + " " + targetPackage);
                    }
                    Log.i(TAG, "Synced system boot config for non-HOME target " + targetPackage);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "System boot config sync skipped/failed: " + e.getMessage());
        } finally {
            if (adb != null) {
                adb.close();
            }
        }
    }
}
