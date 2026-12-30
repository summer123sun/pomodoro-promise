package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 回顾页暖调背景（与清单页同族的暖奶油体系）。
 *
 * 由后到前：暖奶油多段渐变底（上部淡珊瑚粉环境光 → 暖奶油 → 下部极淡鼠尾草绿光影，低对比）→
 * 4 枚暖色柔光团（hero_rose / hero_cream / ambient_sage 极低 α，缓慢漂移呼吸）→
 * 一道缓慢横扫的高光（周期 8s，只提亮不压暗，不影响文字可读性）→
 * 番茄园叶影 + 番茄果暖光（PLAN-19 §4.5）→ 4 枚四角星芒闪烁。
 * 冷调铺陈（淡天蓝 / 靛青 / 蓝紫柔光团）已整体移除，回顾页与清单页、设置页同属暖奶油一族。
 *
 * 接口：setScrollOffset(dy) 由 review_scroll 传入作视差（水团 0.12 / 焦散 0.10 / 气泡 0.18 / 星芒 0.05）；
 * 单一 ValueAnimator ticker（仅 invalidateSelf，相位由 SystemClock 计算），setVisible 启停；
 * 尊重 Motion.animationsEnabled()（关闭时静态终态 t=0 且不启动 ticker）；
 * onDraw 不分配对象（Paint / Matrix / Path / RectF / Shader 字段复用）；颜色全部取 R.color.* 既有 token + alpha 派生。
 */
public class ReviewBackdropDrawable extends Drawable {

    private static final float TWO_PI = (float) (Math.PI * 2.0);
    private static final float BLOB_PARALLAX = 0.12f;
    private static final float LEAF_PARALLAX = 0.10f;
    private static final float SPARKLE_PARALLAX = 0.05f;

    private static final int BLOB_COUNT = 4;
    private static final int[] BLOB_COLOR_RES = { R.color.hero_rose, R.color.hero_cream, R.color.ambient_sage, R.color.hero_sun };
    private static final float[] BLOB_ALPHA = { 70f, 60f, 50f, 38f };
    private static final float[] BLOB_CX_FRAC = { 0.12f, 0.92f, 0.16f, 0.86f };
    private static final float[] BLOB_CY_FRAC = { 0.10f, 0.22f, 0.60f, 0.82f };
    private static final float[] BLOB_RADIUS_FRAC = { 0.58f, 0.50f, 0.55f, 0.48f };
    private static final float[] BLOB_DRIFT_DP = { 26f, 20f, 22f, 16f };
    private static final float[] BLOB_PERIOD_S = { 15f, 18f, 13f, 19f };
    private static final float[] BLOB_PHASE = { 0f, 2.1f, 4.3f, 1.2f };

    /** PLAN-19 §4.5：番茄园叶影（替代原焦散带）——4 片大叶柔影 + 3 枚番茄果暖光 */
    private static final int LEAF_COUNT = 4;
    private static final float[] LEAF_X_FRAC = { 0.14f, 0.86f, 0.30f, 0.70f };
    private static final float[] LEAF_Y_FRAC = { 0.16f, 0.30f, 0.74f, 0.90f };
    private static final float[] LEAF_R_DP = { 74f, 58f, 92f, 66f };
    private static final float[] LEAF_ROT_DEG = { -18f, 26f, 8f, -32f };
    private static final float[] LEAF_PERIOD_S = { 19f, 23f, 17f, 21f };
    private static final float[] LEAF_PHASE = { 0.3f, 2.1f, 3.7f, 5.2f };
    private static final float[] LEAF_SWING_DEG = { 3.2f, 2.6f, 3.8f, 2.9f };
    private static final int LEAF_ALPHA = 26;
    private static final int[] LEAF_COLOR_RES = { R.color.teal, R.color.ok, R.color.teal, R.color.ok };

    /** 番茄果暖光（番茄红柔光斑 + 顶部高光点） */
    private static final int FRUIT_COUNT = 3;
    private static final float[] FRUIT_X_FRAC = { 0.24f, 0.78f, 0.52f };
    private static final float[] FRUIT_Y_FRAC = { 0.42f, 0.68f, 0.08f };
    private static final float[] FRUIT_R_DP = { 14f, 11f, 9f };
    private static final float[] FRUIT_PERIOD_S = { 15f, 18f, 13f };
    private static final float[] FRUIT_PHASE = { 0.6f, 2.8f, 4.4f };
    private static final float[] FRUIT_DRIFT_DP = { 16f, 13f, 18f };
    private static final int FRUIT_ALPHA = 26;

    /** 缓慢横扫的高光：周期（s）与光带宽度占页宽的比例 */
    private static final float SHEEN_PERIOD_S = 8f;
    private static final float SHEEN_BAND_FRAC = 0.55f;

    private static final int SPARKLE_COUNT = 4;
    private static final int[] SPARKLE_COLOR_RES = { R.color.teal, R.color.hero_rose, R.color.teal, R.color.amber };
    private static final float[] SPARKLE_X_FRAC = { 0.16f, 0.82f, 0.09f, 0.90f };
    private static final float[] SPARKLE_Y_FRAC = { 0.08f, 0.14f, 0.44f, 0.68f };
    private static final float[] SPARKLE_R_DP = { 3.2f, 2.6f, 3.8f, 3.0f };
    private static final float[] SPARKLE_PERIOD_S = { 3.6f, 4.4f, 3.9f, 5.0f };
    private static final float[] SPARKLE_PHASE = { 0.4f, 1.6f, 2.7f, 3.9f };
    private static final float SPARKLE_MAX_ALPHA = 44f;

    private final Context appContext;
    private final float density;
    private final int headerEndColor;
    private final int heroRoseColor;
    private final int heroCreamColor;
    private final int ambientCreamColor;
    private final int ambientSageColor;
    private final int paperColor;
    private final int colorOnPrimary;
    private final int colorDeep;
    private final int colorTomato;
    private final int colorTeal;

    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sparklePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 横扫高光的绘制画笔（shader + local matrix 复用，onDraw 不分配） */
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix sheenMatrix = new Matrix();

    private final RadialGradient[] blobShaders = new RadialGradient[BLOB_COUNT];
    private final int[] blobColors = new int[BLOB_COUNT];
    private final int[] sparkleColors = new int[SPARKLE_COUNT];
    private final Matrix unitMatrix = new Matrix();
    private final Path sparklePath = new Path();
    private final Paint leafPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint leafVeinPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fruitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path leafPath = new Path();
    private final Path leafVeinPath = new Path();
    private final int[] leafColors = new int[LEAF_COUNT];
    private final RadialGradient[] leafShaders = new RadialGradient[LEAF_COUNT];
    private final RadialGradient[] fruitShaders = new RadialGradient[FRUIT_COUNT];
    private final RectF fruitRect = new RectF();

    private LinearGradient baseShader;
    private LinearGradient sheenShader;
    private float widthPx;
    private float heightPx;
    private boolean shadersReady;
    private int scrollOffset;
    private int alpha = 255;

    private boolean animationsOn;
    private ValueAnimator ticker;
    /** 整屏背景动画的刷新步长（ms）：色斑漂移极慢，30fps 足够；
     *  按屏幕刷新率逐帧重绘整页渐变是真机掉帧的主要来源之一。 */
    private static final long TICK_STEP_MS = 33L;
    private long tickBaseMs;
    /** 上次整屏重绘的时刻（ms），用于把背景动画限到约 30fps。 */
    private long lastTickMs;
    private float seconds;
    private float secBase;

    public ReviewBackdropDrawable(Context context) {
        appContext = context.getApplicationContext();
        density = context.getResources().getDisplayMetrics().density;
        animationsOn = Motion.animationsEnabled(appContext);
        headerEndColor = ContextCompat.getColor(context, R.color.header_end);
        heroRoseColor = ContextCompat.getColor(context, R.color.hero_rose);
        heroCreamColor = ContextCompat.getColor(context, R.color.hero_cream);
        ambientCreamColor = ContextCompat.getColor(context, R.color.ambient_cream);
        ambientSageColor = ContextCompat.getColor(context, R.color.ambient_sage);
        paperColor = ContextCompat.getColor(context, R.color.paper);
        colorOnPrimary = ContextCompat.getColor(context, R.color.on_primary);
        colorDeep = ContextCompat.getColor(context, R.color.deep);
        colorTomato = ContextCompat.getColor(context, R.color.tomato);
        colorTeal = ContextCompat.getColor(context, R.color.teal);
        for (int i = 0; i < BLOB_COUNT; i++) {
            int col = ContextCompat.getColor(context, BLOB_COLOR_RES[i]);
            blobColors[i] = col;
            blobShaders[i] = new RadialGradient(0f, 0f, 1f,
                    new int[]{ withAlpha(col, 255), withAlpha(col, 110), withAlpha(col, 0) },
                    new float[]{ 0f, 0.48f, 1f }, Shader.TileMode.CLAMP);
        }
        for (int i = 0; i < SPARKLE_COUNT; i++) {
            sparkleColors[i] = ContextCompat.getColor(context, SPARKLE_COLOR_RES[i]);
        }
        basePaint.setStyle(Paint.Style.FILL);
        blobPaint.setStyle(Paint.Style.FILL);
        sparklePaint.setStyle(Paint.Style.FILL);
        sheenPaint.setStyle(Paint.Style.FILL);
        buildSparklePath(sparklePath);
        leafPaint.setStyle(Paint.Style.FILL);
        leafVeinPaint.setStyle(Paint.Style.STROKE);
        leafVeinPaint.setStrokeCap(Paint.Cap.ROUND);
        fruitPaint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < LEAF_COUNT; i++) {
            int col = ContextCompat.getColor(context, LEAF_COLOR_RES[i]);
            leafColors[i] = col;
            leafShaders[i] = new RadialGradient(0f, 0f, 1f,
                    new int[]{ withAlpha(col, 255), withAlpha(col, 96), withAlpha(col, 0) },
                    new float[]{ 0f, 0.46f, 1f }, Shader.TileMode.CLAMP);
        }
        for (int i = 0; i < FRUIT_COUNT; i++) {
            fruitShaders[i] = new RadialGradient(0f, 0f, 1f,
                    new int[]{ withAlpha(colorTomato, 255), withAlpha(colorTomato, 84), withAlpha(colorTomato, 0) },
                    new float[]{ 0f, 0.44f, 1f }, Shader.TileMode.CLAMP);
        }
    }

    /** 滚动视差：review_scroll 的 scrollY（水团 / 焦散 / 气泡 / 星芒按不同系数反向缓移）。 */
    public void setScrollOffset(int dy) {
        if (scrollOffset == dy) return;
        scrollOffset = dy;
        invalidateSelf();
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        int w = bounds.width();
        int h = bounds.height();
        if (w <= 0 || h <= 0) {
            shadersReady = false;
            return;
        }
        widthPx = w;
        heightPx = h;
        // 暖奶油多段渐变底：上部淡珊瑚粉环境光 → 暖奶油 → 下部极淡鼠尾草绿光影
        baseShader = new LinearGradient(0f, 0f, 0f, h,
                new int[]{ blend(headerEndColor, heroRoseColor, 0.58f), heroCreamColor,
                        ambientCreamColor, blend(ambientCreamColor, ambientSageColor, 0.46f) },
                new float[]{ 0f, 0.26f, 0.58f, 1f }, Shader.TileMode.CLAMP);
        // 横扫高光：一道柔光带，周期 8s 自左向右缓慢掠过
        sheenShader = new LinearGradient(0f, 0f, w * SHEEN_BAND_FRAC, 0f,
                new int[]{ Color.TRANSPARENT, withAlpha(colorOnPrimary, 88), Color.TRANSPARENT },
                new float[]{ 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
        shadersReady = true;
    }

    @Override
    public boolean setVisible(boolean visible, boolean restart) {
        boolean changed = super.setVisible(visible, restart);
        animationsOn = Motion.animationsEnabled(appContext);
        if (visible && animationsOn) {
            startTicker();
        } else {
            stopTicker();
        }
        if (changed) invalidateSelf();
        return changed;
    }

    /** 停止 ticker（页面停止时调用）。 */
    public void stop() {
        stopTicker();
    }

    private void startTicker() {
        if (ticker != null) return;
        tickBaseMs = SystemClock.uptimeMillis();
        seconds = secBase;
        ticker = ValueAnimator.ofFloat(0f, 1f);
        ticker.setDuration(1000L);
        ticker.setRepeatCount(ValueAnimator.INFINITE);
        ticker.setInterpolator(new LinearInterpolator());
        ticker.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                long now = SystemClock.uptimeMillis();
                if (now - lastTickMs < TICK_STEP_MS) return;
                lastTickMs = now;
                seconds = secBase + (now - tickBaseMs) / 1000f;
                invalidateSelf();
            }
        });
        ticker.start();
    }

    private void stopTicker() {
        if (ticker == null) return;
        secBase = secBase + (SystemClock.uptimeMillis() - tickBaseMs) / 1000f;
        seconds = secBase;
        ticker.cancel();
        ticker = null;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty() || !shadersReady || alpha <= 0) return;
        final float w = widthPx;
        final float h = heightPx;
        final float aScale = alpha / 255f;
        final float t = (animationsOn && ticker != null) ? seconds : 0f;

        // 1) 暖奶油渐变底
        basePaint.setShader(baseShader);
        basePaint.setAlpha(alpha);
        canvas.drawRect(0f, 0f, w, h, basePaint);
        basePaint.setShader(null);

        // 2) 暖色柔光团（慢漂移 + 呼吸）
        final float blobShift = scrollOffset * BLOB_PARALLAX;
        for (int i = 0; i < BLOB_COUNT; i++) {
            float phase = TWO_PI * t / BLOB_PERIOD_S[i] + BLOB_PHASE[i];
            float cx = BLOB_CX_FRAC[i] * w + (float) Math.sin(phase) * BLOB_DRIFT_DP[i] * density;
            float cy = BLOB_CY_FRAC[i] * h
                    + (float) Math.cos(phase * 0.82f + 1.3f) * BLOB_DRIFT_DP[i] * 0.7f * density
                    + blobShift;
            float breathe = 0.72f + 0.28f * (0.5f + 0.5f * (float) Math.sin(phase * 0.7f + 0.6f));
            float radius = Math.max(1f, w * BLOB_RADIUS_FRAC[i]);
            unitMatrix.reset();
            unitMatrix.setScale(radius, radius);
            unitMatrix.postTranslate(cx, cy);
            blobShaders[i].setLocalMatrix(unitMatrix);
            blobPaint.setShader(blobShaders[i]);
            blobPaint.setAlpha(clampAlpha(Math.round(BLOB_ALPHA[i] * breathe * aScale)));
            canvas.drawCircle(cx, cy, radius, blobPaint);
        }
        blobPaint.setShader(null);

        // 3) 缓慢横扫的高光（周期 8s）：一道柔光带自左向右掠过整页，只提亮不压暗
        if (sheenShader != null) {
            final float band = w * SHEEN_BAND_FRAC;
            final float phase = (t / SHEEN_PERIOD_S) % 1f;
            final float offset = -band + phase * (w + band);
            sheenMatrix.setTranslate(offset, 0f);
            sheenShader.setLocalMatrix(sheenMatrix);
            sheenPaint.setShader(sheenShader);
            sheenPaint.setAlpha(clampAlpha(Math.round(255f * aScale)));
            canvas.drawRect(0f, 0f, w, h, sheenPaint);
            sheenPaint.setShader(null);
        }

        // 4) 番茄园叶影 + 番茄果暖光（PLAN-19 §4.5）
        drawGardenLeaves(canvas, w, h, t, aScale);
        drawGardenFruits(canvas, w, h, t, aScale);

        // 5) 少量星芒（四角星错相闪烁）
        final float sparkleShift = scrollOffset * SPARKLE_PARALLAX;
        for (int i = 0; i < SPARKLE_COUNT; i++) {
            float phase = TWO_PI * t / SPARKLE_PERIOD_S[i] + SPARKLE_PHASE[i];
            float k = 0.5f + 0.5f * (float) Math.sin(phase);
            float x = SPARKLE_X_FRAC[i] * w + (float) Math.sin(t * 0.31f + SPARKLE_PHASE[i]) * dp(3f);
            float y = SPARKLE_Y_FRAC[i] * h
                    + (float) Math.cos(t * 0.27f + SPARKLE_PHASE[i]) * dp(3f) + sparkleShift;
            float size = SPARKLE_R_DP[i] * density * (0.4f + 0.6f * k);
            int sa = clampAlpha(Math.round(SPARKLE_MAX_ALPHA * (0.2f + 0.8f * k) * aScale));
            if (sa <= 2) continue;
            sparklePaint.setColor(withAlpha(sparkleColors[i], sa));
            canvas.save();
            canvas.translate(x, y);
            canvas.scale(size, size);
            canvas.drawPath(sparklePath, sparklePaint);
            canvas.restore();
        }
    }

    /** PLAN-19 §4.5：番茄园叶影——4 片柔边大叶（径向渐变 + 叶脉线），缓慢漂移并轻摆。 */
    private void drawGardenLeaves(Canvas canvas, float w, float h, float t, float aScale) {
        final float shift = scrollOffset * LEAF_PARALLAX;
        for (int i = 0; i < LEAF_COUNT; i++) {
            final float phase = TWO_PI * t / LEAF_PERIOD_S[i] + LEAF_PHASE[i];
            final float k = 0.5f + 0.5f * (float) Math.sin(phase);
            final float x = LEAF_X_FRAC[i] * w
                    + (float) Math.sin(t * 0.21f + LEAF_PHASE[i]) * dp(14f);
            final float y = LEAF_Y_FRAC[i] * h + shift
                    + (float) Math.cos(t * 0.17f + LEAF_PHASE[i]) * dp(10f);
            final float r = LEAF_R_DP[i] * density * (0.92f + 0.08f * k);
            if (y + r < -dp(40f) || y - r > h + dp(40f)) continue;
            final float rot = LEAF_ROT_DEG[i]
                    + (float) Math.sin(phase) * LEAF_SWING_DEG[i];
            final int alpha = clampAlpha(Math.round(LEAF_ALPHA * (0.55f + 0.45f * k) * aScale));
            if (alpha <= 2) continue;
            canvas.save();
            canvas.translate(x, y);
            canvas.rotate(rot);
            unitMatrix.reset();
            unitMatrix.setScale(r, r * 0.58f);
            leafShaders[i].setLocalMatrix(unitMatrix);
            leafPaint.setShader(leafShaders[i]);
            leafPaint.setAlpha(alpha);
            buildLeafPath(leafPath);
            canvas.drawPath(leafPath, leafPaint);
            leafPaint.setShader(null);
            // 叶脉：一条主脉 + 两条侧脉（比叶身更淡）
            leafVeinPaint.setColor(withAlpha(leafColors[i], clampAlpha(Math.round(alpha * 1.35f))));
            leafVeinPaint.setStrokeWidth(dp(1.1f));
            buildLeafVeinPath(leafVeinPath);
            canvas.drawPath(leafVeinPath, leafVeinPaint);
            canvas.restore();
        }
    }

    /** PLAN-19 §4.5：番茄果——柔光红晕 + 实心小圆 + 左上高光点 + 顶部小叶。 */
    private void drawGardenFruits(Canvas canvas, float w, float h, float t, float aScale) {
        final float shift = scrollOffset * LEAF_PARALLAX * 1.4f;
        for (int i = 0; i < FRUIT_COUNT; i++) {
            final float phase = TWO_PI * t / FRUIT_PERIOD_S[i] + FRUIT_PHASE[i];
            final float k = 0.5f + 0.5f * (float) Math.sin(phase);
            final float x = FRUIT_X_FRAC[i] * w
                    + (float) Math.sin(t * 0.27f + FRUIT_PHASE[i]) * FRUIT_DRIFT_DP[i] * density;
            final float y = FRUIT_Y_FRAC[i] * h + shift
                    + (float) Math.cos(t * 0.23f + FRUIT_PHASE[i]) * FRUIT_DRIFT_DP[i] * 0.7f * density;
            final float r = FRUIT_R_DP[i] * density * (0.94f + 0.06f * k);
            if (y + r * 3f < -dp(30f) || y - r * 3f > h + dp(30f)) continue;
            final int glowAlpha = clampAlpha(Math.round(FRUIT_ALPHA * (0.45f + 0.55f * k) * aScale));
            if (glowAlpha <= 2) continue;
            // 外柔光晕
            unitMatrix.reset();
            unitMatrix.setScale(r * 3.2f, r * 3.2f);
            unitMatrix.postTranslate(x, y);
            fruitShaders[i].setLocalMatrix(unitMatrix);
            fruitPaint.setShader(fruitShaders[i]);
            fruitPaint.setAlpha(glowAlpha);
            canvas.drawCircle(x, y, r * 3.2f, fruitPaint);
            fruitPaint.setShader(null);
            // 果实本体
            fruitPaint.setColor(withAlpha(colorTomato, clampAlpha(Math.round(58f * (0.5f + 0.5f * k) * aScale))));
            canvas.drawCircle(x, y, r, fruitPaint);
            // 左上高光
            fruitPaint.setColor(withAlpha(colorOnPrimary, clampAlpha(Math.round(104f * (0.4f + 0.6f * k) * aScale))));
            canvas.drawCircle(x - r * 0.34f, y - r * 0.36f, r * 0.26f, fruitPaint);
            // 顶部小叶（两片）
            leafPaint.setColor(withAlpha(colorTeal, clampAlpha(Math.round(76f * (0.5f + 0.5f * k) * aScale))));
            canvas.save();
            canvas.translate(x, y - r * 0.92f);
            canvas.rotate(-24f);
            fruitRect.set(-r * 0.75f, -r * 0.30f, r * 0.25f, r * 0.22f);
            canvas.drawOval(fruitRect, leafPaint);
            canvas.rotate(48f);
            fruitRect.set(-r * 0.75f, -r * 0.30f, r * 0.25f, r * 0.22f);
            canvas.drawOval(fruitRect, leafPaint);
            canvas.restore();
        }
    }

    /** 叶形路径（单位半径，尖端朝上）：两段二次贝塞尔构成的柳叶轮廓。 */
    private static void buildLeafPath(Path path) {
        path.reset();
        path.moveTo(0f, -1f);
        path.quadTo(0.62f, -0.34f, 0f, 1f);
        path.quadTo(-0.62f, -0.34f, 0f, -1f);
        path.close();
    }

    /** 叶脉：主脉一条 + 两侧侧脉。 */
    private static void buildLeafVeinPath(Path path) {
        path.reset();
        path.moveTo(0f, -0.86f);
        path.lineTo(0f, 0.88f);
        path.moveTo(0f, -0.24f);
        path.lineTo(0.34f, -0.52f);
        path.moveTo(0f, 0.18f);
        path.lineTo(-0.32f, -0.10f);
    }

    /** 四角星芒单位路径（外径 1，中心收缩 0.12），绘制时 canvas.scale(半径) 复用。 */
    private static void buildSparklePath(Path path) {
        path.reset();
        final float inner = 0.12f;
        path.moveTo(0f, -1f);
        path.quadTo(inner, -inner, 1f, 0f);
        path.quadTo(inner, inner, 0f, 1f);
        path.quadTo(-inner, inner, -1f, 0f);
        path.quadTo(-inner, -inner, 0f, -1f);
        path.close();
    }

    private float dp(float value) {
        return value * density;
    }

    private static int clampAlpha(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private static int withAlpha(int color, int alpha) {
        int a = clampAlpha(alpha);
        return (color & 0x00FFFFFF) | (a << 24);
    }

    /** 两个 token 色通道线性混合（ratio 0 = a，1 = b），均带不透明 alpha。 */
    private static int blend(int a, int b, float ratio) {
        float t = Math.max(0f, Math.min(1f, ratio));
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = Math.round(Color.blue(b) - (Color.blue(b) - Color.blue(a)) * t);
        return Color.argb(255, r, g, bl);
    }

    @Override
    public void setAlpha(int alpha) {
        int next = clampAlpha(alpha);
        if (this.alpha == next) return;
        this.alpha = next;
        invalidateSelf();
    }

    @Override
    public int getAlpha() {
        return alpha;
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        basePaint.setColorFilter(colorFilter);
        blobPaint.setColorFilter(colorFilter);
        sheenPaint.setColorFilter(colorFilter);
        sparklePaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}