package com.local.tvboot;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.util.List;

/**
 * Shared factory that builds the 60fps Canvas transition stage and shimmering status label
 * for both DirectBootStageActivity (opaque cold-boot / preview stage) and
 * BootAccessibilityService (phase-locked TYPE_ACCESSIBILITY_OVERLAY seamless handoff).
 */
final class TransitionStageFactory {

    static volatile long sharedAnimStartMs = 0L;

    private TransitionStageFactory() {
    }

    static FrameLayout buildTransitionStage(
            Context ctx,
            List<Animator> outAnimators,
            boolean withEntrance,
            long startClockMs) {
        FrameLayout root = new FrameLayout(ctx);
        root.setBackgroundColor(Color.BLACK);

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
        } else if (TransitionConfig.STYLE_SYSTEM_BOOT_FRAME.equals(style)) {
            attachSystemBootFrameStyle(ctx, root);
        } else {
            attachOrbitalGlowStyle(ctx, root, outAnimators, withEntrance, startClockMs);
        }
        return root;
    }

    static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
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
        LinearLayout centerGroup = createCenteredGroup(ctx, withEntrance);
        final DualOrbitView orbitView = new DualOrbitView(ctx);
        addStageAndLabel(ctx, root, centerGroup, orbitView, dp(ctx, 196), dp(ctx, 196), dp(ctx, 10),
                2400, outAnimators, withEntrance, startClockMs,
                new ProgressConsumer() {
                    @Override
                    public void onProgress(float p) {
                        orbitView.setProgress(p);
                    }
                });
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
        final LightMatrixView matrixView = new LightMatrixView(ctx);
        addStageAndLabel(ctx, root, centerGroup, matrixView, dp(ctx, 160), dp(ctx, 160), dp(ctx, 14),
                2000, outAnimators, withEntrance, startClockMs,
                new ProgressConsumer() {
                    @Override
                    public void onProgress(float p) {
                        matrixView.setProgress(p);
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

    private static void attachSystemBootFrameStyle(Context ctx, FrameLayout root) {
        Bitmap bitmap = SystemBootFrameLoader.loadLastFrameBitmap(ctx);
        if (bitmap == null) {
            return;
        }
        ImageView imageView = new ImageView(ctx);
        imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        imageView.setImageBitmap(bitmap);
        root.addView(imageView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER));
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
     * Preset 2: Dual counter-rotating precision gyroscope orbital rings with starlight core.
     */
    private static final class DualOrbitView extends BaseStageView {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint outerArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint innerArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint coreHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint corePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF outerRect = new RectF();
        private final RectF innerRect = new RectF();
        private final Matrix outerMatrix = new Matrix();
        private final Matrix innerMatrix = new Matrix();
        private SweepGradient outerShader;
        private SweepGradient innerShader;
        private float progress = 0f;

        DualOrbitView(Context context) {
            super(context);
            trackPaint.setStyle(Paint.Style.STROKE);
            trackPaint.setStrokeWidth(dpF(1.6f));
            trackPaint.setColor(Color.parseColor("#1B263B"));

            outerArcPaint.setStyle(Paint.Style.STROKE);
            outerArcPaint.setStrokeWidth(dpF(3.2f));
            outerArcPaint.setStrokeCap(Paint.Cap.ROUND);

            innerArcPaint.setStyle(Paint.Style.STROKE);
            innerArcPaint.setStrokeWidth(dpF(2.6f));
            innerArcPaint.setStrokeCap(Paint.Cap.ROUND);

            coreHaloPaint.setStyle(Paint.Style.FILL);
            corePaint.setStyle(Paint.Style.FILL);
            corePaint.setColor(Color.parseColor("#E0F2FE"));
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
            float outerR = Math.min(w, h) * 0.34f;
            float innerRx = outerR * 0.86f;
            float innerRy = outerR * 0.42f;
            outerRect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR);
            innerRect.set(cx - innerRx, cy - innerRy, cx + innerRx, cy + innerRy);

            outerShader = new SweepGradient(cx, cy,
                    new int[]{0x0038BDF8, 0xCC38BDF8, 0xFFBAE6FD, 0xFFFFFFFF, 0x0038BDF8},
                    new float[]{0.0f, 0.35f, 0.62f, 0.72f, 0.78f});
            outerArcPaint.setShader(outerShader);

            innerShader = new SweepGradient(cx, cy,
                    new int[]{0x00818CF8, 0xCC818CF8, 0xFF38BDF8, 0xFFE0F2FE, 0x00818CF8},
                    new float[]{0.0f, 0.30f, 0.58f, 0.70f, 0.76f});
            innerArcPaint.setShader(innerShader);

            coreHaloPaint.setShader(new RadialGradient(
                    cx, cy, dpF(26f),
                    new int[]{0x5538BDF8, 0x1E818CF8, 0x00000000},
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float breath = (float) (0.5 + 0.5 * Math.sin(progress * Math.PI * 2.0));

            coreHaloPaint.setAlpha((int) (130 + 115 * breath));
            canvas.drawCircle(cx, cy, dpF(24f), coreHaloPaint);
            canvas.drawCircle(cx, cy, dpF(4.2f) + dpF(1.4f) * breath, corePaint);

            canvas.drawOval(outerRect, trackPaint);
            if (outerShader != null) {
                float outerAngle = progress * 360f;
                outerMatrix.setRotate(outerAngle, cx, cy);
                outerShader.setLocalMatrix(outerMatrix);
                outerArcPaint.setShader(outerShader);
                canvas.drawArc(outerRect, outerAngle + 90f, 185f, false, outerArcPaint);
            }

            canvas.save();
            float tilt = -28f + (float) Math.sin(progress * Math.PI * 2.0) * 10f;
            canvas.rotate(tilt, cx, cy);
            canvas.drawOval(innerRect, trackPaint);
            if (innerShader != null) {
                float innerAngle = -progress * 360f;
                innerMatrix.setRotate(innerAngle, cx, cy);
                innerShader.setLocalMatrix(innerMatrix);
                innerArcPaint.setShader(innerShader);
                canvas.drawArc(innerRect, innerAngle + 70f, 175f, false, innerArcPaint);
            }
            canvas.restore();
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
     * Preset 5: Architectural 3x3 luminous light-dot matrix with sweeping diagonal light wave.
     */
    private static final class LightMatrixView extends BaseStageView {
        private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float progress = 0f;

        LightMatrixView(Context context) {
            super(context);
            haloPaint.setStyle(Paint.Style.FILL);
            dotPaint.setStyle(Paint.Style.FILL);
        }

        void setProgress(float progress) {
            this.progress = progress;
            invalidate();
        }

        private static int lerpColor(int c0, int c1, float t) {
            int r = (int) (((c0 >> 16) & 0xFF) + (((c1 >> 16) & 0xFF) - ((c0 >> 16) & 0xFF)) * t);
            int g = (int) (((c0 >> 8) & 0xFF) + (((c1 >> 8) & 0xFF) - ((c0 >> 8) & 0xFF)) * t);
            int b = (int) ((c0 & 0xFF) + ((c1 & 0xFF) - (c0 & 0xFF)) * t);
            return Color.rgb(r, g, b);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float spacing = dpF(32f);
            float baseR = dpF(4.2f);
            float maxR = dpF(8.8f);

            int dimColor = 0xFF1E293B;
            int midColor = 0xFF38BDF8;
            int hiColor = 0xFF818CF8;
            int peakColor = 0xFFE0F2FE;

            double basePhase = progress * Math.PI * 2.0;
            for (int row = 0; row < 3; row++) {
                for (int col = 0; col < 3; col++) {
                    float dx = cx + (col - 1) * spacing;
                    float dy = cy + (row - 1) * spacing;
                    double wave = 0.5 + 0.5 * Math.sin(basePhase - (row + col) * 0.85);
                    float w = (float) (wave * wave);

                    float r = baseR + (maxR - baseR) * w;
                    int color;
                    if (w < 0.45f) {
                        color = lerpColor(dimColor, midColor, w / 0.45f);
                    } else if (w < 0.8f) {
                        color = lerpColor(midColor, hiColor, (w - 0.45f) / 0.35f);
                    } else {
                        color = lerpColor(hiColor, peakColor, (w - 0.8f) / 0.2f);
                    }

                    if (w > 0.25f) {
                        haloPaint.setColor(w > 0.65f ? 0xFF38BDF8 : 0xFF818CF8);
                        haloPaint.setAlpha((int) (55 * w));
                        canvas.drawCircle(dx, dy, r * 2.15f, haloPaint);
                    }

                    dotPaint.setColor(color);
                    dotPaint.setAlpha((int) (135 + 120 * w));
                    canvas.drawCircle(dx, dy, r, dotPaint);
                }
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

    /**
     * Cinema-grade boot status label: sweeping cyan-white-indigo shimmer gradient text
     * paired with a cleanly tapered luminous hairline beneath it.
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
        private final float measuredTextW;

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

            if (textShader != null) {
                float span = Math.max(measuredTextW * 1.15f, 140f * density);
                shimmerMatrix.setTranslate(progress * span * 2f, 0f);
                textShader.setLocalMatrix(shimmerMatrix);
                textPaint.setShader(textShader);
            }
            textPaint.setAlpha((int) (228 + 27 * breath));
            canvas.drawText(text, cx, baseline, textPaint);

            float lineY = baseline + fm.descent + 12f * density;
            float lineHalf = Math.min(measuredTextW * 0.62f + 24f * density, w * 0.46f);
            canvas.drawLine(cx - lineHalf, lineY, cx + lineHalf, lineY, lineBasePaint);

            if (lineGlintShader != null) {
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
