package com.local.tvboot;

import android.accessibilityservice.AccessibilityService;
import android.text.TextUtils;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

/**
 * Minimal AccessibilityService bound by the system after boot unlock to launch the configured app.
 */
public class BootAccessibilityService extends AccessibilityService {

    private static final String TAG = "TVBoot";
    public static volatile boolean suppressNextAutoLaunch = false;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        if (suppressNextAutoLaunch) {
            suppressNextAutoLaunch = false;
            Log.i(TAG, "AccessibilityService connected from in-app setup, skipping auto-launch");
            return;
        }
        String target = BootReceiver.getTargetPackage(this);
        if (TextUtils.isEmpty(target)) {
            Log.i(TAG, "AccessibilityService connected, no target package configured yet");
            return;
        }
        Log.i(TAG, "AccessibilityService connected, launching " + target);
        BootReceiver.launchPackageAuto(this, target);
        BootReceiver.syncSystemBootConfigAsync(this, target, null);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // No-op: only used for boot-time launch in onServiceConnected.
    }

    @Override
    public void onInterrupt() {
        // No-op.
    }
}
