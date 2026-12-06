package com.local.tvboot;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Direct-boot-aware transition HOME activity (priority=0, directBootAware=true).
 * Displays a cute animated little TV loading screen during Direct Boot and forwards to
 * the configured target app as soon as user 0 is unlocked.
 */
public class DirectBootHomeActivity extends Activity {

    private static final String TAG = "TVBoot";
    private static final int MAX_ATTEMPTS = 40; // ~12 seconds max wait
    private static final long RETRY_DELAY_MS = 300;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Animator> animators = new ArrayList<>();
    private BroadcastReceiver unlockReceiver;
    private boolean dispatched = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildLoadingView());
        registerUnlockReceiverIfNeeded();
        tryDispatchTarget(0);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        dispatched = false;
        tryDispatchTarget(0);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (dispatched && !isFinishing()) {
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

    private View buildLoadingView() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#090D16"));

        LinearLayout centerGroup = new LinearLayout(this);
        centerGroup.setOrientation(LinearLayout.VERTICAL);
        centerGroup.setGravity(Gravity.CENTER_HORIZONTAL);
        centerGroup.setAlpha(0f);
        centerGroup.setTranslationY(dp(12));

        CuteTvLoadingView tvView = new CuteTvLoadingView(this);
        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(dp(190), dp(156));
        tvLp.bottomMargin = dp(8);
        centerGroup.addView(tvView, tvLp);

        TextView label = new TextView(this);
        label.setText("正在启动");
        label.setTextColor(Color.parseColor("#E2E8F0"));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            label.setLetterSpacing(0.2f);
        }
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        labelLp.bottomMargin = dp(12);
        centerGroup.addView(label, labelLp);

        PastelDotsView dotsView = new PastelDotsView(this);
        centerGroup.addView(dotsView, new LinearLayout.LayoutParams(dp(72), dp(22)));

        root.addView(centerGroup, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));

        // Soft entrance fade + upward glide
        ObjectAnimator fadeIn = ObjectAnimator.ofFloat(centerGroup, "alpha", 0f, 1f);
        ObjectAnimator rise = ObjectAnimator.ofFloat(centerGroup, "translationY", dp(12), 0f);
        AnimatorSet entrance = new AnimatorSet();
        entrance.playTogether(fadeIn, rise);
        entrance.setDuration(400);
        entrance.setInterpolator(new DecelerateInterpolator(2.0f));
        entrance.start();
        animators.add(entrance);

        // Smooth 60fps animation driver
        ValueAnimator loop = ValueAnimator.ofFloat(0f, 1f);
        loop.setDuration(2400);
        loop.setRepeatCount(ValueAnimator.INFINITE);
        loop.setInterpolator(new LinearInterpolator());
        loop.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float p = (Float) animation.getAnimatedValue();
                tvView.setProgress(p);
                dotsView.setProgress(p);
                float breath = (float) (0.5 + 0.5 * Math.sin(p * Math.PI * 2.0));
                label.setAlpha(0.70f + 0.30f * breath);
            }
        });
        loop.start();
        animators.add(loop);

        return root;
    }

    private void stopAnimations() {
        for (Animator anim : animators) {
            anim.cancel();
        }
        animators.clear();
    }

    private float dpF(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    private int dp(int value) {
        return Math.round(dpF(value));
    }

    /**
     * Cute bouncing & blinking little TV mascot with swaying rabbit-ear antennas.
     */
    private final class CuteTvLoadingView extends View {
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint antennaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bodyFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bodyStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint screenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint eyePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint cheekPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint smilePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final RectF bodyRect = new RectF();
        private final RectF screenRect = new RectF();
        private final RectF eyeRect = new RectF();
        private final RectF cheekRect = new RectF();
        private final RectF smileRect = new RectF();
        private final RectF shadowRect = new RectF();
        private float progress = 0f;

        CuteTvLoadingView(Context context) {
            super(context);
            shadowPaint.setColor(Color.parseColor("#2A38BDF8"));

            antennaPaint.setColor(Color.parseColor("#7DD3FC"));
            antennaPaint.setStrokeWidth(dpF(3.2f));
            antennaPaint.setStrokeCap(Paint.Cap.ROUND);
            antennaPaint.setStyle(Paint.Style.STROKE);

            bodyFillPaint.setColor(Color.parseColor("#16233A"));
            bodyFillPaint.setStyle(Paint.Style.FILL);

            bodyStrokePaint.setColor(Color.parseColor("#38BDF8"));
            bodyStrokePaint.setStrokeWidth(dpF(2.8f));
            bodyStrokePaint.setStyle(Paint.Style.STROKE);

            screenPaint.setColor(Color.parseColor("#0D1526"));
            screenPaint.setStyle(Paint.Style.FILL);

            eyePaint.setColor(Color.parseColor("#E0F2FE"));
            eyePaint.setStyle(Paint.Style.FILL);

            shinePaint.setColor(Color.WHITE);
            shinePaint.setStyle(Paint.Style.FILL);

            cheekPaint.setColor(Color.parseColor("#88FDA4AF"));
            cheekPaint.setStyle(Paint.Style.FILL);

            smilePaint.setColor(Color.parseColor("#7DD3FC"));
            smilePaint.setStrokeWidth(dpF(2.8f));
            smilePaint.setStrokeCap(Paint.Cap.ROUND);
            smilePaint.setStyle(Paint.Style.STROKE);
        }

        void setProgress(float progress) {
            this.progress = progress;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            glowPaint.setShader(new RadialGradient(
                    cx, cy, Math.min(cx, cy),
                    new int[]{
                            Color.parseColor("#2A38BDF8"),
                            Color.parseColor("#14A78BFA"),
                            Color.TRANSPARENT
                    },
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.5f;
            float baseCy = getHeight() * 0.54f;

            double wave = Math.sin(progress * Math.PI * 4.0); // 2 smooth floats per cycle
            float bobY = (float) (-wave * dpF(6.5f));
            float scaleX = (float) (1.0 - 0.035 * wave);
            float scaleY = (float) (1.0 + 0.035 * wave);
            float sway = (float) (Math.sin(progress * Math.PI * 4.0 - 0.7) * dpF(4.0f));

            // 1. Soft ambient glow
            canvas.drawCircle(cx, baseCy, Math.min(cx, getHeight() * 0.5f), glowPaint);

            // 2. Ground shadow that shrinks gently as the little TV floats up
            float shadowRx = dpF(36f) - (float) (wave * dpF(5f));
            float shadowRy = dpF(6f) - (float) (wave * dpF(1f));
            shadowRect.set(cx - shadowRx, baseCy + dpF(46f) - shadowRy,
                    cx + shadowRx, baseCy + dpF(46f) + shadowRy);
            shadowPaint.setAlpha((int) (46 - 14 * wave));
            canvas.drawOval(shadowRect, shadowPaint);

            // 3. Little TV body with gentle float + squash-and-stretch
            canvas.save();
            canvas.translate(0f, bobY);
            canvas.scale(scaleX, scaleY, cx, baseCy);

            float bodyW = dpF(96f);
            float bodyH = dpF(70f);
            float topY = baseCy - bodyH * 0.5f;

            // Rabbit-ear antennas
            float leftTipX = cx - dpF(24f) + sway;
            float leftTipY = topY - dpF(20f);
            float rightTipX = cx + dpF(24f) + sway;
            float rightTipY = topY - dpF(20f);
            canvas.drawLine(cx - dpF(10f), topY + dpF(2f), leftTipX, leftTipY, antennaPaint);
            canvas.drawLine(cx + dpF(10f), topY + dpF(2f), rightTipX, rightTipY, antennaPaint);

            tipPaint.setColor(Color.parseColor("#38BDF8"));
            canvas.drawCircle(leftTipX, leftTipY, dpF(4.8f), tipPaint);
            tipPaint.setColor(Color.parseColor("#F472B6"));
            canvas.drawCircle(rightTipX, rightTipY, dpF(4.8f), tipPaint);

            // Outer rounded TV shell
            bodyRect.set(cx - bodyW * 0.5f, topY, cx + bodyW * 0.5f, topY + bodyH);
            canvas.drawRoundRect(bodyRect, dpF(20f), dpF(20f), bodyFillPaint);
            canvas.drawRoundRect(bodyRect, dpF(20f), dpF(20f), bodyStrokePaint);

            // Inner screen
            float pad = dpF(8f);
            screenRect.set(bodyRect.left + pad, bodyRect.top + pad,
                    bodyRect.right - pad, bodyRect.bottom - pad);
            canvas.drawRoundRect(screenRect, dpF(13f), dpF(13f), screenPaint);

            // Smooth natural blink between progress 0.76 and 0.85
            float eyeOpen = 1f;
            if (progress >= 0.76f && progress <= 0.85f) {
                float t = (progress - 0.76f) / 0.09f;
                eyeOpen = 1f - 0.88f * (float) Math.sin(t * Math.PI);
            }

            float eyeY = baseCy - dpF(5f);
            float eyeOffsetX = dpF(17f);
            float eyeRx = dpF(5.5f);
            float eyeRy = Math.max(dpF(1.4f), dpF(6.2f) * eyeOpen);

            // Left & right eyes
            eyeRect.set(cx - eyeOffsetX - eyeRx, eyeY - eyeRy, cx - eyeOffsetX + eyeRx, eyeY + eyeRy);
            canvas.drawOval(eyeRect, eyePaint);
            eyeRect.set(cx + eyeOffsetX - eyeRx, eyeY - eyeRy, cx + eyeOffsetX + eyeRx, eyeY + eyeRy);
            canvas.drawOval(eyeRect, eyePaint);

            if (eyeOpen > 0.5f) {
                canvas.drawCircle(cx - eyeOffsetX + dpF(1.8f), eyeY - dpF(2f), dpF(1.8f), shinePaint);
                canvas.drawCircle(cx + eyeOffsetX + dpF(1.8f), eyeY - dpF(2f), dpF(1.8f), shinePaint);
            }

            // Rosy cheeks
            float cheekY = baseCy + dpF(5.5f);
            float cheekOffsetX = dpF(25f);
            cheekRect.set(cx - cheekOffsetX - dpF(5f), cheekY - dpF(2.8f),
                    cx - cheekOffsetX + dpF(5f), cheekY + dpF(2.8f));
            canvas.drawOval(cheekRect, cheekPaint);
            cheekRect.set(cx + cheekOffsetX - dpF(5f), cheekY - dpF(2.8f),
                    cx + cheekOffsetX + dpF(5f), cheekY + dpF(2.8f));
            canvas.drawOval(cheekRect, cheekPaint);

            // Happy little smile
            smileRect.set(cx - dpF(8f), baseCy + dpF(1f), cx + dpF(8f), baseCy + dpF(13f));
            canvas.drawArc(smileRect, 18f, 144f, false, smilePaint);

            canvas.restore();
        }
    }

    /**
     * Three cute pastel dots doing a gentle staggered sine-wave bounce.
     */
    private final class PastelDotsView extends View {
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] colors = new int[]{
                Color.parseColor("#38BDF8"),
                Color.parseColor("#A78BFA"),
                Color.parseColor("#FB7185")
        };
        private float progress = 0f;

        PastelDotsView(Context context) {
            super(context);
            dotPaint.setStyle(Paint.Style.FILL);
        }

        void setProgress(float progress) {
            this.progress = progress;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cy = getHeight() * 0.55f;
            float spacing = dpF(20f);
            float startX = getWidth() * 0.5f - spacing;
            for (int i = 0; i < 3; i++) {
                double phase = progress * Math.PI * 4.0 - i * 0.85;
                float bounce = (float) Math.max(0.0, Math.sin(phase));
                float r = dpF(3.6f) + bounce * dpF(1.2f);
                float y = cy - bounce * dpF(5.5f);
                dotPaint.setColor(colors[i]);
                dotPaint.setAlpha((int) (130 + 125 * bounce));
                canvas.drawCircle(startX + i * spacing, y, r, dotPaint);
            }
        }
    }

    private void registerUnlockReceiverIfNeeded() {
        if (isUserUnlocked() || unlockReceiver != null) {
            return;
        }
        unlockReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                Log.i(TAG, "DirectBootHomeActivity received ACTION_USER_UNLOCKED");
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

        if (isUserUnlocked() && BootReceiver.launchPackageAuto(this, target)) {
            dispatched = true;
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            Log.i(TAG, "DirectBootHomeActivity launched target: " + target);
            // Keep loading animation visible until target covers this activity (onStop),
            // with a safety timeout so this activity never lingers.
            handler.removeCallbacksAndMessages(null);
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing()) {
                        finish();
                    }
                }
            }, 4000);
            return;
        }

        if (attempt < MAX_ATTEMPTS) {
            scheduleRetry(attempt + 1);
        } else {
            Log.w(TAG, "DirectBootHomeActivity timed out waiting for " + target);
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
