package com.local.tvboot;

import android.animation.Animator;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.UserManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Opaque direct-boot-aware animation stage activity (directBootAware=true, no CATEGORY_HOME).
 * Launched by DirectBootHomeActivity during cold boot so WindowManagerService immediately
 * dismisses the system boot logo (boot_progress_enable_screen) and renders our 60fps transition
 * animation, then hands off seamlessly to BootAccessibilityService's overlay once unlocked.
 */
public class DirectBootStageActivity extends Activity {

    private static final String TAG = "TVBoot";
    private static final int MAX_ATTEMPTS = 40; // ~12 seconds max wait
    private static final long RETRY_DELAY_MS = 300;
    private static final long WAIT_FOR_A11Y_AFTER_UNLOCK_MS = 2500L;
    private static final long WAIT_FOR_SELF_HEAL_A11Y_MS = 3500L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Animator> animators = new ArrayList<>();
    private BroadcastReceiver unlockReceiver;
    private boolean dispatched = false;
    private boolean unlockSelfHealChecked = false;
    private boolean selfHealTriggered = false;
    private long unlockedAtElapsedMs = 0L;

    protected boolean isPreviewMode() {
        return false;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildRootView());
        if (!isPreviewMode()) {
            registerUnlockReceiverIfNeeded();
            tryDispatchTarget(0);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!isPreviewMode()) {
            dispatched = false;
            unlockSelfHealChecked = false;
            selfHealTriggered = false;
            unlockedAtElapsedMs = 0L;
            tryDispatchTarget(0);
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (isPreviewMode() && (keyCode == KeyEvent.KEYCODE_BACK
                || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER)) {
            // Consume ACTION_DOWN without finishing yet; finishing on ACTION_DOWN allows
            // the trailing ACTION_UP to leak to the underlying settings dialog / MainActivity.
            event.startTracking();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (isPreviewMode() && (keyCode == KeyEvent.KEYCODE_BACK
                || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER)) {
            finish();
            overridePendingTransition(0, 0);
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        if (isPreviewMode()) {
            finish();
            overridePendingTransition(0, 0);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isPreviewMode() && dispatched && !isFinishing()) {
            finish();
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        stopAnimations();
        unregisterUnlockReceiver();
        super.onDestroy();
    }

    private View buildRootView() {
        if (!isPreviewMode() && !TransitionConfig.isEnabled(this)) {
            FrameLayout silentStage = new FrameLayout(this);
            silentStage.setBackgroundColor(Color.BLACK);
            return silentStage;
        }
        long startClock = 0L;
        boolean withEntrance = true;
        if (!isPreviewMode()) {
            long now = SystemClock.elapsedRealtime();
            if (TransitionStageFactory.sharedAnimStartMs == 0L
                    || now - TransitionStageFactory.sharedAnimStartMs > 15000L) {
                TransitionStageFactory.sharedAnimStartMs = now;
            } else {
                // Already playing during this boot sequence; skip fade-in to avoid blink
                withEntrance = false;
            }
            startClock = TransitionStageFactory.sharedAnimStartMs;
        }
        FrameLayout root = TransitionStageFactory.buildTransitionStage(
                this, animators, withEntrance, startClock);

        if (isPreviewMode()) {
            TextView hint = new TextView(this);
            hint.setText("预览模式 · 按返回键或确认键返回设置");
            hint.setTextColor(Color.parseColor("#CBD5E1"));
            hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            hint.setBackgroundColor(Color.parseColor("#66000000"));
            hint.setPadding(
                    TransitionStageFactory.dp(this, 18),
                    TransitionStageFactory.dp(this, 8),
                    TransitionStageFactory.dp(this, 18),
                    TransitionStageFactory.dp(this, 8));
            FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            hintLp.bottomMargin = TransitionStageFactory.dp(this, 28);
            root.addView(hint, hintLp);
        }

        return root;
    }

    private void stopAnimations() {
        for (Animator anim : animators) {
            anim.cancel();
        }
        animators.clear();
    }

    private void registerUnlockReceiverIfNeeded() {
        if (isUserUnlocked() || unlockReceiver != null) {
            return;
        }
        unlockReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                Log.i(TAG, "DirectBootStageActivity received ACTION_USER_UNLOCKED");
                tryDispatchTarget(0);
            }
        };
        IntentFilter filter = new IntentFilter(Intent.ACTION_USER_UNLOCKED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(unlockReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(unlockReceiver, filter);
        }
    }

    private void unregisterUnlockReceiver() {
        if (unlockReceiver != null) {
            try {
                unregisterReceiver(unlockReceiver);
            } catch (IllegalArgumentException ignored) {
            }
            unlockReceiver = null;
        }
    }

    private boolean isUserUnlocked() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return true;
        }
        UserManager um = (UserManager) getSystemService(Context.USER_SERVICE);
        return um == null || um.isUserUnlocked();
    }

    private void tryDispatchTarget(final int attempt) {
        if (dispatched || isFinishing()) {
            return;
        }

        String target = BootReceiver.getTargetPackage(this);
        if (TextUtils.isEmpty(target)) {
            if (!isUserUnlocked() && attempt < MAX_ATTEMPTS) {
                scheduleRetry(attempt + 1);
                return;
            }
            openMainFallback();
            return;
        }

        if (isUserUnlocked()) {
            if (unlockedAtElapsedMs == 0L) {
                unlockedAtElapsedMs = SystemClock.elapsedRealtime();
            }

            if (BootReceiver.clearTargetIfUninstalled(this)) {
                dispatched = true;
                BootReceiver.markCurrentBootHandled(this);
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

            // On first unlock tick, restore BootReceiver (in case ROM disabled it) and
            // immediately self-heal AccessibilityService if a cleaner/forceStopPackage erased
            // it from enabled_accessibility_services prior to reboot.
            boolean a11yConfigured = BootReceiver.isAccessibilityServiceEnabled(this);
            boolean a11yDesired = BootReceiver.isAccessibilityDesired(this);
            boolean adbEnabled = Settings.Global.getInt(
                    getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1;
            if (!unlockSelfHealChecked) {
                unlockSelfHealChecked = true;
                BootReceiver.ensureBootReceiverEnabled(this);
                if (!a11yConfigured && a11yDesired && adbEnabled) {
                    selfHealTriggered = true;
                    Log.i(TAG, "AccessibilityService was cleared prior to boot, self-healing immediately...");
                    BootReceiver.trySelfHealAccessibilityAsync(this, new Runnable() {
                        @Override
                        public void run() {
                            handler.post(new Runnable() {
                                @Override
                                public void run() {
                                    tryDispatchTarget(attempt + 1);
                                }
                            });
                        }
                    });
                }
            }

            // Wait briefly for BootAccessibilityService to bind so it can attach
            // TYPE_ACCESSIBILITY_OVERLAY BEFORE launching the target app (completely covering
            // the target's black cold-start window).
            boolean expectA11y = a11yConfigured || (a11yDesired && adbEnabled);
            long waitCapMs = selfHealTriggered ? WAIT_FOR_SELF_HEAL_A11Y_MS : WAIT_FOR_A11Y_AFTER_UNLOCK_MS;
            boolean shouldWaitForOverlay = TransitionConfig.isEnabled(this)
                    && expectA11y
                    && !BootAccessibilityService.isConnected()
                    && (SystemClock.elapsedRealtime() - unlockedAtElapsedMs < waitCapMs);

            if (shouldWaitForOverlay) {
                Log.i(TAG, "User unlocked, waiting briefly for AccessibilityService overlay handoff...");
                scheduleRetry(attempt + 1);
                return;
            }

            if (BootAccessibilityService.launchTargetWithSeamlessOverlay(this, target)) {
                dispatched = true;
                BootReceiver.markCurrentBootHandled(this);
                BootReceiver.ensureBootReceiverEnabled(this);
                BootReceiver.trySelfHealAccessibilityAsync(this, null);
                overridePendingTransition(0, 0);
                Log.i(TAG, "DirectBootStageActivity dispatched target: " + target
                        + " (a11yConnected=" + BootAccessibilityService.isConnected() + ")");
                handler.removeCallbacksAndMessages(null);
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!isFinishing()) {
                            finish();
                            overridePendingTransition(0, 0);
                        }
                    }
                }, 4000);
                return;
            }
        }

        if (attempt < MAX_ATTEMPTS) {
            scheduleRetry(attempt + 1);
        } else {
            Log.w(TAG, "DirectBootStageActivity timed out waiting for " + target);
            openMainFallback();
        }
    }

    private void scheduleRetry(final int nextAttempt) {
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                tryDispatchTarget(nextAttempt);
            }
        }, RETRY_DELAY_MS);
    }

    private void openMainFallback() {
        dispatched = true;
        Intent main = new Intent(this, MainActivity.class);
        main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(main);
        finish();
    }
}
