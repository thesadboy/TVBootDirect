package com.local.tvboot;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;
import android.util.Log;

/**
 * Dedicated receiver for MY_PACKAGE_REPLACED (without BOOT_COMPLETED).
 *
 * Kept separate from BootReceiver so Hisense's autostart optimizer (which disables
 * BOOT_COMPLETED receivers) never disables this receiver, ensuring app updates always
 * restore BootReceiver, DirectBootHomeActivity, persist.vt.use_home_pkg, STR wakeup
 * settings, and AccessibilityService cleanly.
 */
public class PackageReplacedReceiver extends BroadcastReceiver {

    private static final String TAG = "TVBoot";
    private static final long POST_REPLACE_SYNC_DELAY_MS = 1200L;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            return;
        }
        Log.i(TAG, "PackageReplacedReceiver received MY_PACKAGE_REPLACED");

        final Context appCtx = context.getApplicationContext();
        BootReceiver.markCurrentBootHandled(appCtx);
        BootReceiver.ensureBootReceiverEnabled(appCtx);
        final String target = BootReceiver.getTargetPackage(appCtx);
        BootReceiver.syncDirectBootHomeComponent(appCtx, target);

        final PendingResult pendingResult = goAsync();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    // Wait briefly so Hisense's PACKAGE_REMOVED/REPLACED receivers finish
                    // before we re-assert persist.vt.use_home_pkg and STR startup settings.
                    Thread.sleep(POST_REPLACE_SYNC_DELAY_MS);
                    if (!TextUtils.isEmpty(target)) {
                        BootReceiver.syncSystemBootConfigBlocking(appCtx, target, null);
                    }
                    BootReceiver.trySelfHealAccessibilityBlocking(appCtx);
                } catch (Throwable t) {
                    Log.w(TAG, "Post-replace sync failed: " + t.getMessage());
                } finally {
                    pendingResult.finish();
                }
            }
        }).start();
    }
}
