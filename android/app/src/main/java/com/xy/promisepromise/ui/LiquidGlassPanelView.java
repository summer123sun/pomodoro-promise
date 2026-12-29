package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 浅色磨砂液态玻璃面板（PLAN-13 G2；本轮 §A 统一到暖白玻璃材质）。
 *
 * FrameLayout 容器：onDraw 在子 View 之下绘制玻璃底层（半透明乳白渐变 + 6 枚大尺寸柔光彩色光斑 +
 * 白色半透明磨砂蒙层 + 顶部边缘高光 + 低透明度斜向扫光），再用 1dp 玻璃描边收边。
 * 光斑按各自周期（9~14s）缓慢漂移并呼吸透明度；扫光约 7.2s 扫过一次。
 * 尊重 Motion.animationsEnabled()：关闭动画时只画静态帧；detach / 不可见时停止动画；
 * 渐变 Shader 与 Paint 在 onSizeChanged 中缓存，onDraw 不分配对象。
 * PLAN-14 §1.3：通过 32dp 圆角 outline + elevation（暖灰 line_strong 投影，见 fragment_list.xml）
 * 给玻璃大卡外部再加一层柔和落影，让整张面板悬浮于页面背景之上。
 */
public class LiquidGlassPanelView extends FrameLayout {

    private static final float CORNER_RADIUS_DP = 32f;
    private static final int BLOB_COUNT = 8;
    private static final int[] BLOB_COLOR_RES = {
            R.color.tomato, R.color.indigo, R.color.teal, R.color.amber,
            R.color.tile_tomato, R.color.tile_indigo, R.color.tile_teal, R.color.tile_amber
    };
    private static final int[] BLOB_ALPHA = { 84, 78, 70, 80, 146, 134, 110, 122 };
    private static final float[] BLOB_CX = { 0.10f, 0.90f, 0.54f, 0.06f, 0.32f, 0.74f, 0.94f, 0.56f };
    private static final float[] BLOB_CY = { 0.08f, 0.16f, 0.96f, 0.84f, 0.50f, 0.60f, 0.44f, 0.04f };
    private static final float[] BLOB_RADIUS_FRAC = { 0.76f, 0.70f, 0.68f, 0.62f, 0.74f, 0.68f, 0.56f, 0.52f };
    private static final float[] BLOB_DRIFT_X_DP = { 16f, 14f, 12f, 14f, 12f, 10f, 8f, 9f };
    private static final float[] BLOB_DRIFT_Y_DP = { 12f, 14f, 10f, 12f, 10f, 9f, 8f, 8f };
    private static final float[] BLOB_PERIOD_S = { 11f, 13f, 9f, 14f, 8.5f, 12f, 10f, 9.5f };
    private static final float[] BLOB_PHASE = { 0f, 1.7f, 3.1f, 4.4f, 2.3f, 5.2f, 0.9f, 3.8f };
    private static final float SWEEP_PERIOD_S = 7.2f;
    private static final float SWEEP_VISIBLE_FRACTION = 0.42f;

    private final float density;
    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint veilPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint topHiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sweepPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bottomShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clipPath = new Path();
    private final RadialGradient[] blobShaders = new RadialGradient[BLOB_COUNT];
    private final float[] blobRadii = new float[BLOB_COUNT];

    private LinearGradient baseShader;
    private LinearGradient topShader;
    private LinearGradient sweepShader;
    private LinearGradient bottomShadowShader;
    private int cardColor;
    private int shadowColor;
    private int headerStartColor;
    private int highlightColor;
    private float widthPx;
    private float heightPx;
    private float radiusPx;
    private float bandWidthPx;
    private boolean shadersReady;
    private ValueAnimator ticker;
    private long startMs;

    public LiquidGlassPanelView(Context context) {
        this(context, null);
    }

    public LiquidGlassPanelView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public LiquidGlassPanelView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        density = context.getResources().getDisplayMetrics().density;
        radiusPx = CORNER_RADIUS_DP * density;
        bandWidthPx = 120f * density;
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                int w = view.getWidth();
                int h = view.getHeight();
                if (w <= 0 || h <= 0) return;
                float r = Math.min(CORNER_RADIUS_DP * density, Math.min(w, h) * 0.5f);
                outline.setRoundRect(0, 0, w, h, r);
            }
        });
        initPaints(context);
    }

    private void initPaints(Context context) {
        // 本轮 §A：与回顾页 / 设置页统一到同一套暖白玻璃材质（底色不再用冷调纯白）
        cardColor = ContextCompat.getColor(context, R.color.glass_warm);
        headerStartColor = ContextCompat.getColor(context, R.color.header_start);
        highlightColor = ContextCompat.getColor(context, R.color.glass_highlight);
        int glassRim = ContextCompat.getColor(context, R.color.glass_rim);
        int line = ContextCompat.getColor(context, R.color.line);
        shadowColor = ContextCompat.getColor(context, R.color.glass_shadow);

        basePaint.setStyle(Paint.Style.FILL);
        blobPaint.setStyle(Paint.Style.FILL);
        veilPaint.setColor(withAlpha(cardColor, 34));
        topHiPaint.setColor(withAlpha(highlightColor, 0));
        sweepPaint.setStyle(Paint.Style.FILL);
        sweepPaint.setColor(withAlpha(highlightColor, 255));
        bottomShadowPaint.setStyle(Paint.Style.FILL);
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeWidth(Math.max(1f, density));
        edgePaint.setColor(withAlpha(line, 160));
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(1.2f * density);
        rimPaint.setColor(glassRim);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) {
            shadersReady = false;
            return;
        }
        widthPx = w;
        heightPx = h;
        radiusPx = CORNER_RADIUS_DP * density;
        baseShader = new LinearGradient(0f, 0f, 0f, h,
                withAlpha(cardColor, 186), withAlpha(headerStartColor, 162), Shader.TileMode.CLAMP);
        topShader = new LinearGradient(0f, 0f, 0f, 64f * density,
                withAlpha(highlightColor, 236), withAlpha(highlightColor, 0), Shader.TileMode.CLAMP);
        sweepShader = new LinearGradient(0f, 0f, bandWidthPx, 0f,
                new int[]{ withAlpha(highlightColor, 0), withAlpha(highlightColor, 184), withAlpha(highlightColor, 0) },
                new float[]{ 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
        bottomShadowShader = new LinearGradient(0f, h - 30f * density, 0f, h,
                withAlpha(shadowColor, 0), withAlpha(shadowColor, 96), Shader.TileMode.CLAMP);
        float minDim = Math.min(w, h);
        for (int i = 0; i < BLOB_COUNT; i++) {
            int color = ContextCompat.getColor(getContext(), BLOB_COLOR_RES[i]);
            float r = minDim * BLOB_RADIUS_FRAC[i];
            blobRadii[i] = r;
            blobShaders[i] = new RadialGradient(0f, 0f, r,
                    color, withAlpha(color, 0), Shader.TileMode.CLAMP);
        }
        shadersReady = true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!shadersReady) return;
        float seconds = (ticker != null) ? (SystemClock.uptimeMillis() - startMs) / 1000f : 0f;
        basePaint.setShader(baseShader);
        canvas.drawRoundRect(0f, 0f, widthPx, heightPx, radiusPx, radiusPx, basePaint);

        clipPath.reset();
        clipPath.addRoundRect(0f, 0f, widthPx, heightPx, radiusPx, radiusPx, Path.Direction.CW);
        int save = canvas.save();
        canvas.clipPath(clipPath);

        for (int i = 0; i < BLOB_COUNT; i++) {
            float phase = seconds * (float) (2.0 * Math.PI) / BLOB_PERIOD_S[i] + BLOB_PHASE[i];
            float cx = BLOB_CX[i] * widthPx
                    + (float) Math.sin(phase) * BLOB_DRIFT_X_DP[i] * density;
            float cy = BLOB_CY[i] * heightPx
                    + (float) Math.cos(phase * 0.82f + 1.3f) * BLOB_DRIFT_Y_DP[i] * density;
            float breathe = 0.80f + 0.20f * (float) Math.sin(phase * 0.7f + 0.6f);
            blobPaint.setShader(blobShaders[i]);
            blobPaint.setAlpha(Math.max(0, Math.min(255, Math.round(BLOB_ALPHA[i] * breathe))));
            canvas.drawCircle(cx, cy, blobRadii[i], blobPaint);
        }
        blobPaint.setShader(null);

        // 白色半透明磨砂蒙层（降低不透明度，让彩色光斑透出）
        canvas.drawRect(0f, 0f, widthPx, heightPx, veilPaint);

        // 底部内侧阴影（玻璃厚度感）
        bottomShadowPaint.setShader(bottomShadowShader);
        canvas.drawRect(0f, heightPx - 30f * density, widthPx, heightPx, bottomShadowPaint);
        bottomShadowPaint.setShader(null);

        // 顶部边缘高光（加强）
        topHiPaint.setShader(topShader);
        canvas.drawRect(0f, 0f, widthPx, 64f * density, topHiPaint);
        topHiPaint.setShader(null);

        // 低透明度斜向高光扫过（约每 7.2s 一次）
        if (ticker != null) {
            float sweepPhase = (seconds % SWEEP_PERIOD_S) / SWEEP_PERIOD_S;
            if (sweepPhase < SWEEP_VISIBLE_FRACTION) {
                float p = sweepPhase / SWEEP_VISIBLE_FRACTION;
                float x = -bandWidthPx * 1.6f + p * (widthPx + bandWidthPx * 3.2f);
                int sweepSave = canvas.save();
                canvas.rotate(-16f, widthPx / 2f, heightPx / 2f);
                canvas.translate(x, 0f);
                sweepPaint.setShader(sweepShader);
                sweepPaint.setAlpha(150);
                canvas.drawRect(0f, -heightPx, bandWidthPx, heightPx * 2f, sweepPaint);
                sweepPaint.setShader(null);
                canvas.restoreToCount(sweepSave);
            }
        }
        canvas.restoreToCount(save);

        // 1dp 玻璃描边（外圈浅线 + 玻璃白边）
        float inset = 0.5f * density;
        canvas.drawRoundRect(inset, inset, widthPx - inset, heightPx - inset,
                radiusPx - inset, radiusPx - inset, edgePaint);
        canvas.drawRoundRect(inset, inset, widthPx - inset, heightPx - inset,
                radiusPx - inset, radiusPx - inset, rimPaint);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (Motion.animationsEnabled(getContext())) startTicker();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopTicker();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == View.VISIBLE && isAttachedToWindow()) {
            if (Motion.animationsEnabled(getContext())) startTicker();
        } else {
            stopTicker();
        }
        invalidate();
    }

    private void startTicker() {
        if (ticker != null) return;
        if (!Motion.animationsEnabled(getContext())) return;
        startMs = SystemClock.uptimeMillis();
        ticker = ValueAnimator.ofFloat(0f, 1f);
        ticker.setDuration(14000L);
        ticker.setRepeatCount(ValueAnimator.INFINITE);
        ticker.setRepeatMode(ValueAnimator.RESTART);
        ticker.setInterpolator(new LinearInterpolator());
        ticker.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                invalidate();
            }
        });
        ticker.start();
    }

    private void stopTicker() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }
}
