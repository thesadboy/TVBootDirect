package com.local.tvboot;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Minimal AccessibilityService bound after boot unlock to launch the configured target app.
 * When transition animation is enabled, also hands off a phase-locked TYPE_ACCESSIBILITY_OVERLAY
 * window to seamlessly cover the target app's cold-start black StartingWindow until its first
 * real window appears, then fades out smoothly.
 */
public class BootAccessibilityService extends AccessibilityService {

    private static final String TAG = "TVBoot";
    private static final long LAUNCH_DEDUP_WINDOW_MS = 6000L;
    private static final long OVERLAY_PRE_LAUNCH_DELAY_MS = 80L;
    private static final long MIN_OVERLAY_VISIBLE_MS = 2800L;
    private static final long TARGET_PAINT_GRACE_MS = 1400L;
    private static final long OVERLAY_MAX_DURATION_MS = 5500L;
    private static final long OVERLAY_FADE_OUT_MS = 420L;

    public static volatile boolean suppressNextAutoLaunch = false;
    private static volatile BootAccessibilityService activeInstance = null;
    private static volatile long lastBootLaunchElapsedMs = 0L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Animator> overlayAnimators = new ArrayList<>();
    private View overlayView = null;
    private String waitingTargetPkg = null;
    private long overlayAttachedElapsedMs = 0L;
    private boolean dismissScheduled = false;

    static boolean isConnected() {
        return activeInstance != null;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        activeInstance = this;
        BootReceiver.ensureBootReceiverEnabled(this);
        if (suppressNextAutoLaunch) {
            suppressNextAutoLaunch = false;
            BootReceiver.markCurrentBootHandled(this);
            setWindowEventListening(false);
            Log.i(TAG, "AccessibilityService connected from in-app setup/self-heal, skipping auto-launch");
            return;
        }
        if (!BootReceiver.shouldAutoLaunchForCurrentBoot(this)) {
            setWindowEventListening(false);
            Log.i(TAG, "AccessibilityService reconnected during same boot (app update/rebind), skipping boot overlay & auto-launch");
            return;
        }
        String target = BootReceiver.getTargetPackage(this);
        if (TextUtils.isEmpty(target)) {
            BootReceiver.markCurrentBootHandled(this);
            setWindowEventListening(false);
            Log.i(TAG, "AccessibilityService connected, no target package configured yet");
            return;
        }
        BootReceiver.markCurrentBootHandled(this);
        Log.i(TAG, "AccessibilityService connected on new boot, dispatching " + target);
        launchTargetWithSeamlessOverlay(this, target);
        if (!TransitionConfig.isEnabled(this)) {
            setWindowEventListening(false);
        }
        BootReceiver.syncSystemBootConfigAsync(this, target, null);
    }

    /**
     * Dynamically enables TYPE_WINDOW_STATE_CHANGED delivery only during the short (~3s) boot
     * transition overlay window, then disables event delivery (eventTypes=0) during normal TV
     * usage so the system performs zero cross-process Binder wakeups while idle.
     */
    private void setWindowEventListening(boolean enabled) {
        try {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info != null) {
                int desired = enabled ? AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED : 0;
                if (info.eventTypes != desired) {
                    info.eventTypes = desired;
                    setServiceInfo(info);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Deduplicated boot-time launcher entry shared by DirectBootStageActivity and
     * BootAccessibilityService. If transition animation is enabled and the accessibility
     * service is active, shows a phase-locked TYPE_ACCESSIBILITY_OVERLAY first so the target
     * app's black cold-start window opens invisibly behind the animation.
     */
    static boolean launchTargetWithSeamlessOverlay(final Context callerCtx, final String targetPkg) {
        if (TextUtils.isEmpty(targetPkg)) {
            return false;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - lastBootLaunchElapsedMs < LAUNCH_DEDUP_WINDOW_MS) {
            Log.i(TAG, "Skipping duplicate boot launch within dedup window for " + targetPkg);
            return true;
        }
        lastBootLaunchElapsedMs = now;

        final BootAccessibilityService svc = activeInstance;
        if (svc != null
                && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1
                && TransitionConfig.isEnabled(svc)) {
            svc.handler.post(new Runnable() {
                @Override
                public void run() {
                    svc.attachOverlayAndLaunchTarget(targetPkg);
                }
            });
            return true;
        }
        return BootReceiver.launchPackageAuto(callerCtx, targetPkg);
    }

    private void attachOverlayAndLaunchTarget(final String targetPkg) {
        removeOverlayImmediately();

        waitingTargetPkg = targetPkg;
        dismissScheduled = false;

        try {
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (wm == null) {
                BootReceiver.launchPackageAuto(this, targetPkg);
                return;
            }

            long startClock = TransitionStageFactory.sharedAnimStartMs;
            if (startClock <= 0L || SystemClock.elapsedRealtime() - startClock > 15000L) {
                startClock = SystemClock.elapsedRealtime();
                TransitionStageFactory.sharedAnimStartMs = startClock;
            }

            setWindowEventListening(true);
            FrameLayout stage = TransitionStageFactory.buildTransitionStage(
                    this, overlayAnimators, false, startClock);

            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                            | WindowManager.LayoutParams.FLAG_FULLSCREEN,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.CENTER;
            lp.windowAnimations = 0;

            wm.addView(stage, lp);
            overlayView = stage;
            overlayAttachedElapsedMs = SystemClock.elapsedRealtime();
            Log.i(TAG, "Attached seamless boot transition overlay for " + targetPkg);

            // Launch target slightly after attaching overlay so first overlay frame is composited
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    BootReceiver.launchPackageAuto(BootAccessibilityService.this, targetPkg);
                }
            }, OVERLAY_PRE_LAUNCH_DELAY_MS);

            // Ironclad safety fallback so overlay always fades out even if window event is missed
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    fadeOutAndRemoveOverlay("safety-timeout");
                }
            }, OVERLAY_MAX_DURATION_MS);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to attach transition overlay, falling back to direct launch: "
                    + t.getMessage());
            removeOverlayImmediately();
            BootReceiver.launchPackageAuto(this, targetPkg);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (overlayView == null || dismissScheduled || event == null || TextUtils.isEmpty(waitingTargetPkg)) {
            return;
        }
        if (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence pkg = event.getPackageName();
            if (pkg != null && waitingTargetPkg.contentEquals(pkg)) {
                dismissScheduled = true;
                long elapsed = SystemClock.elapsedRealtime() - overlayAttachedElapsedMs;
                boolean isSystemFrame = TransitionConfig.STYLE_SYSTEM_BOOT_FRAME.equals(
                        TransitionConfig.getStyle(this));
                long minVisibleMs = isSystemFrame ? TARGET_PAINT_GRACE_MS : MIN_OVERLAY_VISIBLE_MS;
                long remainingMin = Math.max(0L, minVisibleMs - elapsed);
                long delayMs = Math.max(TARGET_PAINT_GRACE_MS, remainingMin);
                Log.i(TAG, "Target window appeared (" + waitingTargetPkg
                        + ", elapsed=" + elapsed + "ms), scheduling fade-out in " + delayMs + "ms");
                handler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        fadeOutAndRemoveOverlay("target-ready");
                    }
                }, delayMs);
            }
        }
    }

    private void fadeOutAndRemoveOverlay(final String reason) {
        final View view = overlayView;
        if (view == null) {
            return;
        }
        dismissScheduled = true;
        handler.removeCallbacksAndMessages(null);
        Log.i(TAG, "Fading out transition overlay (" + reason + ")");
        view.animate()
                .alpha(0f)
                .setDuration(OVERLAY_FADE_OUT_MS)
                .setInterpolator(new DecelerateInterpolator(1.6f))
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        removeOverlayImmediately();
                    }

                    @Override
                    public void onAnimationCancel(Animator animation) {
                        removeOverlayImmediately();
                    }
                })
                .start();
    }

    private void removeOverlayImmediately() {
        handler.removeCallbacksAndMessages(null);
        for (Animator anim : overlayAnimators) {
            try {
                anim.cancel();
            } catch (Throwable ignored) {
            }
        }
        overlayAnimators.clear();
        if (overlayView != null) {
            try {
                WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
                if (wm != null) {
                    wm.removeViewImmediate(overlayView);
                }
            } catch (Throwable ignored) {
            }
            overlayView = null;
        }
        waitingTargetPkg = null;
        dismissScheduled = false;
        setWindowEventListening(false);
    }

    @Override
    public void onInterrupt() {
        // No-op.
    }

    @Override
    public void onDestroy() {
        removeOverlayImmediately();
        if (activeInstance == this) {
            activeInstance = null;
        }
        super.onDestroy();
    }
}
