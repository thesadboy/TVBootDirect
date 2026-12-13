package com.local.tvboot;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.UserManager;
import android.text.TextUtils;

/**
 * Lightweight, 100% transparent direct-boot-aware HOME router (CATEGORY_HOME, directBootAware=true).
 *
 * Why a two-activity split:
 * - On cold boot (User 0 locked or new boot), forwards immediately to opaque DirectBootStageActivity
 *   so WindowManagerService dismisses the system boot logo (boot_progress_enable_screen) right away
 *   and displays our smooth 60fps transition animation — completely bypassing JuHaoKan (priority=50)
 *   WITHOUT disabling JuHaoKan or breaking AI SmartImages.
 * - On post-boot remote HOME key presses, stays 100% transparent (windowIsTranslucent +
 *   windowDisablePreview) and forwards immediately to the target launcher via CATEGORY_HOME with
 *   zero dark frame flash and zero duplicate Activity instances.
 */
public class DirectBootHomeActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        routeAndFinish();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        routeAndFinish();
    }

    private void routeAndFinish() {
        if (isUserUnlocked() && BootReceiver.clearTargetIfUninstalled(this)) {
            // Target was uninstalled externally and DirectBootHomeActivity has just been disabled.
            // Re-dispatch standard HOME so the TV cleanly opens its built-in default desktop.
            try {
                Intent defaultHome = new Intent(Intent.ACTION_MAIN);
                defaultHome.addCategory(Intent.CATEGORY_HOME);
                defaultHome.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(defaultHome);
            } catch (Throwable ignored) {
            }
            overridePendingTransition(0, 0);
            finish();
            overridePendingTransition(0, 0);
            return;
        }

        boolean isColdBoot = !isUserUnlocked() || BootReceiver.shouldAutoLaunchForCurrentBoot(this);
        if (isColdBoot && TransitionConfig.isEnabled(this)) {
            Intent stage = new Intent(this, DirectBootStageActivity.class);
            stage.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(stage);
            overridePendingTransition(0, 0);
            finish();
            overridePendingTransition(0, 0);
            return;
        }

        String target = BootReceiver.getTargetPackage(this);
        if (!TextUtils.isEmpty(target) && BootReceiver.launchPackage(this, target)) {
            // Silently restore BootReceiver and self-heal AccessibilityService if a cleaner or
            // forceStopPackage previously wiped them while we were in the background.
            BootReceiver.ensureBootReceiverEnabled(this);
            BootReceiver.trySelfHealAccessibilityAsync(this, null);
            overridePendingTransition(0, 0);
            finish();
            overridePendingTransition(0, 0);
            return;
        }

        Intent main = new Intent(this, MainActivity.class);
        main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(main);
        overridePendingTransition(0, 0);
        finish();
        overridePendingTransition(0, 0);
    }

    private boolean isUserUnlocked() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return true;
        }
        UserManager um = (UserManager) getSystemService(Context.USER_SERVICE);
        return um == null || um.isUserUnlocked();
    }
}
