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
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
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
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Direct-boot-aware transition HOME activity (priority=0, directBootAware=true, enabled on demand).
 * Displays one of 6 pure-code TV-grade animations with customizable status text during Direct Boot,
 * then forwards cleanly to the configured target app once user 0 unlocks.
 */
public class DirectBootHomeActivity extends Activity {

    private static final String TAG = "TVBoot";
    private static final int MAX_ATTEMPTS = 40; // ~12 seconds max wait
    private static final long RETRY_DELAY_MS = 300;
    private static final long WAIT_FOR_A11Y_AFTER_UNLOCK_MS = 2500L;
    static volatile long sharedAnimStartMs = 0L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Animator> animators = new ArrayList<>();
    private BroadcastReceiver unlockReceiver;
    private boolean dispatched = false;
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
            tryDispatchTarget(0);
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (isPreviewMode() && (keyCode == KeyEvent.KEYCODE_BACK
                || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER)) {
            finish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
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
        long startClock = 0L;
        boolean withEntrance = true;
        if (!isPreviewMode()) {
            long now = SystemClock.elapsedRealtime();
            if (sharedAnimStartMs == 0L || now - sharedAnimStartMs > 15000L) {
                sharedAnimStartMs = now;
            } else {
                // Already playing during this boot sequence; skip fade-in to avoid blink
                withEntrance = false;
            }
            startClock = sharedAnimStartMs;
        }
        FrameLayout root = buildTransitionStage(this, animators, withEntrance, startClock);

        if (isPreviewMode()) {
            TextView hint = new TextView(this);
            hint.setText("预览模式 · 按返回键或确认键返回设置");
            hint.setTextColor(Color.parseColor("#CBD5E1"));
            hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            hint.setBackgroundColor(Color.parseColor("#66000000"));
            hint.setPadding(dp(this, 18), dp(this, 8), dp(this, 18), dp(this, 8));
            FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            hintLp.bottomMargin = dp(this, 28);
            root.addView(hint, hintLp);
        }

        return root;
    }

    /**
     * Builds the full-screen transition stage for both DirectBootHomeActivity and
     * BootAccessibilityService's seamless handoff overlay, phase-locked to startClockMs.
     */
    static FrameLayout buildTransitionStage(
            Context ctx,
            List<Animator> outAnimators,
            boolean withEntrance,
            long startClockMs) {
        FrameLayout root = new FrameLayout(ctx);
        root.setBackgroundColor(Color.parseColor("#080C15"));

        String style = TransitionConfig.getStyle(ctx);
        if (TransitionConfig.STYLE_AURORA_WAVE.equals(style)) {
            attachAuroraWaveStyle(ctx, root, outAnimators, withEntrance, startClockMs);
        } else if (TransitionConfig.STYLE_SOUND_BARS.equals(style)) {
            attachSoundBarsStyle(ctx, root, outAnimators, withEntrance, startClockMs);
        } else if (TransitionConfig.STYLE_RIPPLE_RINGS.equals(style)) {
            attachRippleRingsStyle(ctx, root, outAnimators, withEntrance, startClockMs);
        } else if (TransitionConfig.STYLE_INFINITY_GLOW.equals(style)) {
            attachInfinityGlowStyle(ctx, root, outAnimators, withEntrance, startClockMs);
        } else if (TransitionConfig.STYLE_MINIMAL_PULSE.equals(style)) {
            attachMinimalPulseStyle(ctx, root, outAnimators, withEntrance, startClockMs);
        } else {
            attachOrbitalGlowStyle(ctx, root, outAnimators, withEntrance, startClockMs);
        }
        return root;
    }

    private static void attachOrbitalGlowStyle(
            Context ctx, FrameLayout root, List<Animator> outAnimators,
            boolean withEntrance, long startClockMs) {
        LinearLayout centerGroup = createCenteredGroup(ctx, withEntrance);
        final OrbitalRingView ringView = new OrbitalRingView(ctx);
        addStageAndLabel(ctx, root, centerGroup, ringView, dp(ctx, 172), dp(ctx, 172), dp(ctx, 14),
                1800, outAnimators, withEntrance, startClockMs,
                new ProgressConsumer() {
                    @Override
                    public void onProgress(float p) {
                        ringView.setProgress(p);
                    }
                });
    }

    private static void attachAuroraWaveStyle(
            Context ctx, FrameLayout root, List<Animator> outAnimators,
            boolean withEntrance, long startClockMs) {
        final AuroraWaveView waveView = new AuroraWaveView(ctx);
        root.addView(waveView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout centerGroup = createCenteredGroup(ctx, withEntrance);
        final ShimmerLabelView label = createStatusLabel(ctx, 26);
        if (label != null) {
            centerGroup.addView(label, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            addCentered(ctx, root, centerGroup, outAnimators, withEntrance);
        }

        final long durationMs = 3600;
        ValueAnimator loop = createLoopAnimator(durationMs);
        loop.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float p = (Float) animation.getAnimatedValue();
                waveView.setProgress(p);
                if (label != null) {
                    label.setProgress((p * 1.5f) % 1f);
                }
            }
        });
        long phaseOffset = computePhaseOffset(startClockMs, durationMs);
        float initP = (float) phaseOffset / (float) durationMs;
        waveView.setProgress(initP);
        if (label != null) {
            label.setProgress((initP * 1.5f) % 1f);
        }
        loop.start();
        if (phaseOffset > 0) {
            loop.setCurrentPlayTime(phaseOffset);
        }
        outAnimators.add(loop);
    }

    private static void attachSoundBarsStyle(
            Context ctx, FrameLayout root, List<Animator> outAnimators,
            boolean withEntrance, long startClockMs) {
        LinearLayout centerGroup = createCenteredGroup(ctx, withEntrance);
        final SoundBarsView barsView = new SoundBarsView(ctx);
        addStageAndLabel(ctx, root, centerGroup, barsView, dp(ctx, 160), dp(ctx, 110), dp(ctx, 18),
                1600, outAnimators, withEntrance, startClockMs,
                new ProgressConsumer() {
                    @Override
                    public void onProgress(float p) {
                        barsView.setProgress(p);
                    }
                });
    }

    private static void attachRippleRingsStyle(
            Context ctx, FrameLayout root, List<Animator> outAnimators,
            boolean withEntrance, long startClockMs) {
        LinearLayout centerGroup = createCenteredGroup(ctx, withEntrance);
        final RippleRingsView rippleView = new RippleRingsView(ctx);
        addStageAndLabel(ctx, root, centerGroup, rippleView, dp(ctx, 200), dp(ctx, 200), dp(ctx, 12),
                2600, outAnimators, withEntrance, startClockMs,
                new ProgressConsumer() {
                    @Override
                    public void onProgress(float p) {
                        rippleView.setProgress(p);
                    }
                });
    }

    private static void attachInfinityGlowStyle(
            Context ctx, FrameLayout root, List<Animator> outAnimators,
            boolean withEntrance, long startClockMs) {
        LinearLayout centerGroup = createCenteredGroup(ctx, withEntrance);
        final InfinityGlowView infView = new InfinityGlowView(ctx);
        addStageAndLabel(ctx, root, centerGroup, infView, dp(ctx, 220), dp(ctx, 130), dp(ctx, 16),
                2400, outAnimators, withEntrance, startClockMs,
                new ProgressConsumer() {
                    @Override
                    public void onProgress(float p) {
                        infView.setProgress(p);
                    }
                });
    }

    private static void attachMinimalPulseStyle(
            Context ctx, FrameLayout root, List<Animator> outAnimators,
            boolean withEntrance, long startClockMs) {
        LinearLayout centerGroup = createCenteredGroup(ctx, withEntrance);
        final MinimalPulseView pulseView = new MinimalPulseView(ctx);
        addStageAndLabel(ctx, root, centerGroup, pulseView, dp(ctx, 116), dp(ctx, 116), dp(ctx, 10),
                2200, outAnimators, withEntrance, startClockMs,
                new ProgressConsumer() {
                    @Override
                    public void onProgress(float p) {
                        pulseView.setProgress(p);
                    }
                });
    }

    private static void addStageAndLabel(
            Context ctx,
            FrameLayout root,
            LinearLayout centerGroup,
            View stageView,
            int stageW,
            int stageH,
            int bottomMarginPx,
            long durationMs,
            List<Animator> outAnimators,
            boolean withEntrance,
            long startClockMs,
            final ProgressConsumer consumer) {
        LinearLayout.LayoutParams stageLp = new LinearLayout.LayoutParams(stageW, stageH);
        final ShimmerLabelView label = createStatusLabel(ctx, 22);
        if (label != null) {
            stageLp.bottomMargin = bottomMarginPx;
        }
        centerGroup.addView(stageView, stageLp);
        if (label != null) {
            centerGroup.addView(label, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        addCentered(ctx, root, centerGroup, outAnimators, withEntrance);

        ValueAnimator loop = createLoopAnimator(durationMs);
        loop.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float p = (Float) animation.getAnimatedValue();
                consumer.onProgress(p);
                if (label != null) {
                    label.setProgress(p);
                }
            }
        });
        long phaseOffset = computePhaseOffset(startClockMs, durationMs);
        float initP = (float) phaseOffset / (float) durationMs;
        consumer.onProgress(initP);
        if (label != null) {
            label.setProgress(initP);
        }
        loop.start();
        if (phaseOffset > 0) {
            loop.setCurrentPlayTime(phaseOffset);
        }
        outAnimators.add(loop);
    }

    private static long computePhaseOffset(long startClockMs, long durationMs) {
        if (startClockMs <= 0L || durationMs <= 0L) {
            return 0L;
        }
        long elapsed = SystemClock.elapsedRealtime() - startClockMs;
        return elapsed > 0L ? (elapsed % durationMs) : 0L;
    }

    private static LinearLayout createCenteredGroup(Context ctx, boolean withEntrance) {
        LinearLayout group = new LinearLayout(ctx);
        group.setOrientation(LinearLayout.VERTICAL);
        group.setGravity(Gravity.CENTER_HORIZONTAL);
        if (withEntrance) {
            group.setAlpha(0f);
            group.setTranslationY(dp(ctx, 12));
        }
        return group;
    }

    private static ShimmerLabelView createStatusLabel(Context ctx, int textSizeSp) {
        String text = TransitionConfig.getLabelText(ctx);
        if (TextUtils.isEmpty(text)) {
            return null;
        }
        return new ShimmerLabelView(ctx, text, textSizeSp);
    }

    private static void addCentered(
            Context ctx, FrameLayout root, View centerGroup,
            List<Animator> outAnimators, boolean withEntrance) {
        root.addView(centerGroup, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));

        if (withEntrance) {
            ObjectAnimator fadeIn = ObjectAnimator.ofFloat(centerGroup, "alpha", 0f, 1f);
            ObjectAnimator rise = ObjectAnimator.ofFloat(centerGroup, "translationY", dp(ctx, 12), 0f);
            AnimatorSet entrance = new AnimatorSet();
            entrance.playTogether(fadeIn, rise);
            entrance.setDuration(360);
            entrance.setInterpolator(new DecelerateInterpolator(2.0f));
            entrance.start();
            outAnimators.add(entrance);
        }
    }

    private static ValueAnimator createLoopAnimator(long durationMs) {
        ValueAnimator loop = ValueAnimator.ofFloat(0f, 1f);
        loop.setDuration(durationMs);
        loop.setRepeatCount(ValueAnimator.INFINITE);
        loop.setInterpolator(new LinearInterpolator());
        return loop;
    }

    private void stopAnimations() {
        for (Animator anim : animators) {
            anim.cancel();
        }
        animators.clear();
    }

    private static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    private interface ProgressConsumer {
        void onProgress(float progress);
    }

    private abstract static class BaseStageView extends View {
        BaseStageView(Context context) {
            super(context);
        }

        final float dpF(float value) {
            return value * getResources().getDisplayMetrics().density;
        }
    }

    /**
     * Preset 1: Smooth rotating gradient orbital ring with ambient glow.
     */
    private static final class OrbitalRingView extends BaseStageView {
        private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arcBounds = new RectF();
        private final Matrix sweepMatrix = new Matrix();
        private SweepGradient sweepGradient;
        private float progress = 0f;

        OrbitalRingView(Context context) {
            super(context);
            trackPaint.setStyle(Paint.Style.STROKE);
            trackPaint.setStrokeWidth(dpF(2.2f));
            trackPaint.setColor(Color.parseColor("#1E293B"));

            arcPaint.setStyle(Paint.Style.STROKE);
            arcPaint.setStrokeWidth(dpF(3.6f));
            arcPaint.setStrokeCap(Paint.Cap.ROUND);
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
            float ringRadius = dpF(46f);
            arcBounds.set(cx - ringRadius, cy - ringRadius, cx + ringRadius, cy + ringRadius);

            int[] sweepColors = new int[]{
                    Color.TRANSPARENT,
                    Color.TRANSPARENT,
                    Color.parseColor("#3338BDF8"),
                    Color.parseColor("#CC38BDF8"),
                    Color.parseColor("#FF818CF8"),
                    Color.parseColor("#FFE0F2FE")
            };
            float[] sweepPositions = new float[]{0f, 0.40f, 0.64f, 0.84f, 0.95f, 1f};
            sweepGradient = new SweepGradient(cx, cy, sweepColors, sweepPositions);
            arcPaint.setShader(sweepGradient);

            haloPaint.setShader(new RadialGradient(
                    cx, cy, Math.min(cx, cy),
                    new int[]{
                            Color.parseColor("#2E38BDF8"),
                            Color.parseColor("#146366F1"),
                            Color.TRANSPARENT
                    },
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float breath = (float) (0.5 + 0.5 * Math.sin(progress * Math.PI * 2.0));

            haloPaint.setAlpha((int) (140 + 95 * breath));
            canvas.drawCircle(cx, cy, Math.min(cx, cy) * (0.90f + 0.08f * breath), haloPaint);
            canvas.drawOval(arcBounds, trackPaint);

            if (sweepGradient != null) {
                float angle = progress * 360f;
                sweepMatrix.setRotate(angle, cx, cy);
                sweepGradient.setLocalMatrix(sweepMatrix);
                canvas.drawArc(arcBounds, angle + 150f, 205f, false, arcPaint);
            }
        }
    }

    /**
     * Preset 2: Flowing layered aurora wave ribbons across the dark TV screen.
     */
    private static final class AuroraWaveView extends BaseStageView {
        private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path wavePath = new Path();
        private final int[][] ribbonColors = new int[][]{
                {Color.parseColor("#3838BDF8"), Color.parseColor("#22818CF8")},
                {Color.parseColor("#30A78BFA"), Color.parseColor("#1EF472B6")},
                {Color.parseColor("#2834D399"), Color.parseColor("#1838BDF8")}
        };
        private float progress = 0f;

        AuroraWaveView(Context context) {
            super(context);
            wavePaint.setStyle(Paint.Style.FILL);
        }

        void setProgress(float progress) {
            this.progress = progress;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            double basePhase = progress * Math.PI * 2.0;
            for (int r = 0; r < 3; r++) {
                float centerY = h * (0.46f + r * 0.055f);
                float amp = dpF(26f + r * 10f);
                float bandHalf = dpF(42f + r * 14f);
                double freq = (1.6 + r * 0.45) * Math.PI / w;
                double shift = basePhase * (r % 2 == 0 ? 1.0 : -1.0) + r * 1.4;

                wavePath.reset();
                int steps = 28;
                for (int i = 0; i <= steps; i++) {
                    float x = (w * i) / (float) steps;
                    float y = centerY + (float) (Math.sin(x * freq + shift) * amp) - bandHalf;
                    if (i == 0) wavePath.moveTo(x, y);
                    else wavePath.lineTo(x, y);
                }
                for (int i = steps; i >= 0; i--) {
                    float x = (w * i) / (float) steps;
                    float y = centerY + (float) (Math.sin(x * freq + shift + 0.5) * amp) + bandHalf;
                    wavePath.lineTo(x, y);
                }
                wavePath.close();

                wavePaint.setShader(new LinearGradient(
                        0, centerY - bandHalf, w, centerY + bandHalf,
                        ribbonColors[r][0], ribbonColors[r][1], Shader.TileMode.CLAMP));
                canvas.drawPath(wavePath, wavePaint);
            }
        }
    }

    /**
     * Preset 3: Five sleek rounded gradient equalizer bars flowing in a smooth sine wave.
     */
    private static final class SoundBarsView extends BaseStageView {
        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF barRect = new RectF();
        private float progress = 0f;

        SoundBarsView(Context context) {
            super(context);
            barPaint.setStyle(Paint.Style.FILL);
        }

        void setProgress(float progress) {
            this.progress = progress;
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            barPaint.setShader(new LinearGradient(
                    0, 0, w, h,
                    new int[]{
                            Color.parseColor("#38BDF8"),
                            Color.parseColor("#818CF8"),
                            Color.parseColor("#F472B6")
                    },
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cy = getHeight() * 0.5f;
            float barW = dpF(11f);
            float gap = dpF(15f);
            int count = 5;
            float totalW = count * barW + (count - 1) * gap;
            float startX = (getWidth() - totalW) * 0.5f;
            float minH = dpF(18f);
            float maxH = dpF(76f);

            for (int i = 0; i < count; i++) {
                double phase = progress * Math.PI * 2.0 - i * 0.65;
                float amp = (float) (0.5 + 0.5 * Math.sin(phase));
                // Emphasize middle bars slightly for a balanced silhouette
                float weight = 1f - Math.abs(i - 2) * 0.14f;
                float barH = minH + (maxH - minH) * amp * weight;
                float left = startX + i * (barW + gap);
                barRect.set(left, cy - barH * 0.5f, left + barW, cy + barH * 0.5f);
                barPaint.setAlpha((int) (165 + 90 * amp));
                canvas.drawRoundRect(barRect, barW * 0.5f, barW * 0.5f, barPaint);
            }
        }
    }

    /**
     * Preset 4: Serene concentric expanding luminous ripples.
     */
    private static final class RippleRingsView extends BaseStageView {
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float progress = 0f;

        RippleRingsView(Context context) {
            super(context);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(dpF(2.4f));
            corePaint.setStyle(Paint.Style.FILL);
            corePaint.setColor(Color.parseColor("#7DD3FC"));
        }

        void setProgress(float progress) {
            this.progress = progress;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float maxR = Math.min(cx, cy) * 0.88f;

            for (int i = 0; i < 3; i++) {
                float t = (progress + i / 3.0f) % 1.0f;
                float eased = 1f - (1f - t) * (1f - t);
                float r = dpF(12f) + eased * (maxR - dpF(12f));
                float fade = (float) Math.sin(t * Math.PI);
                ringPaint.setColor(i % 2 == 0 ? Color.parseColor("#38BDF8") : Color.parseColor("#818CF8"));
                ringPaint.setAlpha((int) (200 * fade * (1f - t * 0.45f)));
                canvas.drawCircle(cx, cy, r, ringPaint);
            }

            float breath = (float) (0.5 + 0.5 * Math.sin(progress * Math.PI * 2.0));
            corePaint.setAlpha((int) (170 + 85 * breath));
            canvas.drawCircle(cx, cy, dpF(7f) + dpF(2.5f) * breath, corePaint);
        }
    }

    /**
     * Preset 5: Silky glowing infinity (∞) figure-eight ribbon with trailing light head.
     */
    private static final class InfinityGlowView extends BaseStageView {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path trackPath = new Path();
        private final int[] trailColors = new int[]{
                Color.parseColor("#38BDF8"),
                Color.parseColor("#818CF8"),
                Color.parseColor("#F472B6")
        };
        private float progress = 0f;

        InfinityGlowView(Context context) {
            super(context);
            trackPaint.setStyle(Paint.Style.STROKE);
            trackPaint.setStrokeWidth(dpF(2.5f));
            trackPaint.setColor(Color.parseColor("#1E293B"));
            dotPaint.setStyle(Paint.Style.FILL);
        }

        void setProgress(float progress) {
            this.progress = progress;
            invalidate();
        }

        private float infX(float cx, float scaleX, double t) {
            return cx + (float) (Math.sin(t) * scaleX);
        }

        private float infY(float cy, float scaleY, double t) {
            return cy + (float) (Math.sin(t) * Math.cos(t) * scaleY * 2.0);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float sx = w * 0.38f;
            float sy = h * 0.34f;
            trackPath.reset();
            int samples = 72;
            for (int i = 0; i <= samples; i++) {
                double t = (i / (double) samples) * Math.PI * 2.0;
                float x = infX(cx, sx, t);
                float y = infY(cy, sy, t);
                if (i == 0) trackPath.moveTo(x, y);
                else trackPath.lineTo(x, y);
            }
            trackPath.close();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float sx = getWidth() * 0.38f;
            float sy = getHeight() * 0.34f;

            canvas.drawPath(trackPath, trackPaint);

            double headT = progress * Math.PI * 2.0;
            int tailDots = 24;
            for (int i = tailDots; i >= 0; i--) {
                float frac = 1f - (i / (float) tailDots);
                double t = headT - i * 0.095;
                float x = infX(cx, sx, t);
                float y = infY(cy, sy, t);
                int color = trailColors[(int) (frac * (trailColors.length - 1))];
                dotPaint.setColor(i == 0 ? Color.parseColor("#E0F2FE") : color);
                dotPaint.setAlpha((int) (255 * frac * frac));
                float r = dpF(2.0f) + dpF(4.2f) * frac;
                canvas.drawCircle(x, y, r, dotPaint);
            }
        }
    }

    /**
     * Preset 6: Ultra-minimal breathing luminous orb.
     */
    private static final class MinimalPulseView extends BaseStageView {
        private final Paint outerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float progress = 0f;

        MinimalPulseView(Context context) {
            super(context);
            corePaint.setColor(Color.parseColor("#E0F2FE"));
            corePaint.setStyle(Paint.Style.FILL);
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
            outerPaint.setShader(new RadialGradient(
                    cx, cy, Math.min(cx, cy),
                    new int[]{
                            Color.parseColor("#8838BDF8"),
                            Color.parseColor("#2238BDF8"),
                            Color.TRANSPARENT
                    },
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float breath = (float) (0.5 + 0.5 * Math.sin(progress * Math.PI * 2.0));

            outerPaint.setAlpha((int) (110 + 135 * breath));
            canvas.drawCircle(cx, cy, Math.min(cx, cy) * (0.58f + 0.36f * breath), outerPaint);
            canvas.drawCircle(cx, cy, dpF(8f) + dpF(3f) * breath, corePaint);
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

        if (isUserUnlocked()) {
            if (unlockedAtElapsedMs == 0L) {
                unlockedAtElapsedMs = SystemClock.elapsedRealtime();
            }

            // If transition animation is enabled and our AccessibilityService is enabled in
            // system settings, wait briefly (~0.5s in practice, capped at 2.5s) for
            // BootAccessibilityService to bind so it can attach TYPE_ACCESSIBILITY_OVERLAY
            // BEFORE launching the target app (completely covering the target's black cold-start).
            boolean shouldWaitForOverlay = TransitionConfig.isEnabled(this)
                    && isAccessibilityConfiguredInSystem()
                    && !BootAccessibilityService.isConnected()
                    && (SystemClock.elapsedRealtime() - unlockedAtElapsedMs < WAIT_FOR_A11Y_AFTER_UNLOCK_MS);

            if (shouldWaitForOverlay) {
                Log.i(TAG, "User unlocked, waiting briefly for AccessibilityService overlay handoff...");
                scheduleRetry(attempt + 1);
                return;
            }

            if (BootAccessibilityService.launchTargetWithSeamlessOverlay(this, target)) {
                dispatched = true;
                overridePendingTransition(0, 0);
                Log.i(TAG, "DirectBootHomeActivity dispatched target: " + target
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
            Log.w(TAG, "DirectBootHomeActivity timed out waiting for " + target);
            openMainFallback();
        }
    }

    private boolean isAccessibilityConfiguredInSystem() {
        try {
            String enabled = Settings.Secure.getString(
                    getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return enabled != null && enabled.contains(getPackageName());
        } catch (Throwable ignored) {
            return false;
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

    /**
     * Cinema-grade boot status label: sweeping cyan-white-indigo shimmer gradient text
     * paired with a cleanly tapered luminous hairline beneath it (zero hard-edge clipping).
     */
    private static final class ShimmerLabelView extends View {
        private final String text;
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint lineBasePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint lineGlintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix shimmerMatrix = new Matrix();
        private final Matrix lineMatrix = new Matrix();
        private LinearGradient textShader;
        private LinearGradient lineBaseShader;
        private LinearGradient lineGlintShader;
        private final float density;
        private float progress = 0f;
        private float measuredTextW = 0f;

        ShimmerLabelView(Context ctx, String text, int textSizeSp) {
            super(ctx);
            this.text = text;
            this.density = ctx.getResources().getDisplayMetrics().density;
            float textPx = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP, textSizeSp, ctx.getResources().getDisplayMetrics());
            Typeface tf = Typeface.create("sans-serif-medium", Typeface.BOLD);

            textPaint.setTypeface(tf);
            textPaint.setTextSize(textPx);
            textPaint.setTextAlign(Paint.Align.CENTER);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                textPaint.setLetterSpacing(0.32f);
            }

            lineBasePaint.setStyle(Paint.Style.STROKE);
            lineBasePaint.setStrokeWidth(1.5f * density);
            lineBasePaint.setStrokeCap(Paint.Cap.ROUND);

            lineGlintPaint.setStyle(Paint.Style.STROKE);
            lineGlintPaint.setStrokeWidth(2.0f * density);
            lineGlintPaint.setStrokeCap(Paint.Cap.ROUND);

            measuredTextW = textPaint.measureText(text);
        }

        void setProgress(float p) {
            this.progress = p;
            invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float textH = fm.descent - fm.ascent;
            int w = (int) Math.ceil(Math.max(measuredTextW + 96f * density, 240f * density));
            int h = (int) Math.ceil(textH + 34f * density);
            setMeasuredDimension(
                    resolveSize(w, widthMeasureSpec),
                    resolveSize(h, heightMeasureSpec));
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;

            float cx = w * 0.5f;
            float span = Math.max(measuredTextW * 1.15f, 140f * density);
            textShader = new LinearGradient(
                    -span * 0.5f, 0f, span * 0.5f, 0f,
                    new int[]{
                            0xFF7DD3FC,
                            0xFFA5B4FC,
                            0xFFFFFFFF,
                            0xFFE0F2FE,
                            0xFF38BDF8,
                            0xFFA5B4FC
                    },
                    new float[]{0f, 0.24f, 0.48f, 0.58f, 0.78f, 1f},
                    Shader.TileMode.MIRROR);
            textPaint.setShader(textShader);

            float lineHalf = Math.min(measuredTextW * 0.62f + 24f * density, w * 0.46f);
            lineBaseShader = new LinearGradient(
                    cx - lineHalf, 0f, cx + lineHalf, 0f,
                    new int[]{0x0038BDF8, 0x0038BDF8, 0x4838BDF8, 0x70BAE6FD, 0x48818CF8, 0x00818CF8, 0x00818CF8},
                    new float[]{0f, 0.08f, 0.30f, 0.50f, 0.70f, 0.92f, 1f},
                    Shader.TileMode.CLAMP);
            lineBasePaint.setShader(lineBaseShader);

            float glintHalf = Math.max(lineHalf * 0.34f, 26f * density);
            lineGlintShader = new LinearGradient(
                    -glintHalf, 0f, glintHalf, 0f,
                    new int[]{0x00000000, 0xAA38BDF8, 0xF0FFFFFF, 0x99818CF8, 0x00000000},
                    new float[]{0f, 0.28f, 0.50f, 0.72f, 1f},
                    Shader.TileMode.CLAMP);
            lineGlintPaint.setShader(lineGlintShader);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float cx = w * 0.5f;
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float baseline = (h - 14f * density) * 0.5f - (fm.ascent + fm.descent) * 0.5f;
            float breath = (float) (0.5 + 0.5 * Math.sin(progress * Math.PI * 2.0));

            // 1. Clean sweeping aurora-ice shimmer gradient text (no background box)
            if (textShader != null) {
                float span = Math.max(measuredTextW * 1.15f, 140f * density);
                shimmerMatrix.setTranslate(progress * span * 2f, 0f);
                textShader.setLocalMatrix(shimmerMatrix);
                textPaint.setShader(textShader);
            }
            textPaint.setAlpha((int) (228 + 27 * breath));
            canvas.drawText(text, cx, baseline, textPaint);

            // 2. Smoothly tapered hairline + soft-fading gliding glint beneath text
            float lineY = baseline + fm.descent + 12f * density;
            float lineHalf = Math.min(measuredTextW * 0.62f + 24f * density, w * 0.46f);
            canvas.drawLine(cx - lineHalf, lineY, cx + lineHalf, lineY, lineBasePaint);

            if (lineGlintShader != null) {
                // Smoothly fade in from left and fade out before reaching right edge
                float edgeFade = (float) Math.sin(progress * Math.PI);
                edgeFade = edgeFade * edgeFade;
                if (edgeFade > 0.01f) {
                    float travelHalf = lineHalf * 0.68f;
                    float glintX = (cx - travelHalf) + progress * (travelHalf * 2f);
                    float glintHalf = Math.max(lineHalf * 0.34f, 26f * density);
                    lineMatrix.setTranslate(glintX, 0f);
                    lineGlintShader.setLocalMatrix(lineMatrix);
                    lineGlintPaint.setShader(lineGlintShader);
                    lineGlintPaint.setAlpha((int) (245 * edgeFade));
                    canvas.drawLine(glintX - glintHalf, lineY, glintX + glintHalf, lineY, lineGlintPaint);
                }
            }
        }
    }
}
