package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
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
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 清单页自绘氛围背景（PLAN-14 §1.1）。
 *
 * 自上而下：暖纸渐变（header_start → header_end → paper，同 bg_page_gradient）→
 * 3 枚大尺寸柔光色斑（tile_tomato / indigo / teal + RadialGradient 柔边，12.5~17s 漂移呼吸）→
 * 极细纸纹颗粒（预生成 128px tile Bitmap + BitmapShader 平铺，ink / line_strong 约 4~6% α）→
 * 底部轻微暗角（line_strong 低 α）→ 2 枚极低存在感小光点（舞台右上 / 刻度尺左侧，缓慢游动）。
 * 色彩全部来自 R.color.* token，透明度由 Paint.setAlpha / Color.argb 计算，无硬编码 hex。
 *
 * 视差：setScrollOffset(scrollY) 把滚动量传入，色斑按 0.15、纸纹 0.18、光点 0.10 系数反向缓移。
 * 动画：单个 ValueAnimator ticker 仅负责 invalidateSelf；通过 setVisible 启停（View 背景
 * attach / detach / 可见性变化都会调用）；Motion.animationsEnabled() 关闭时不启动 ticker，
 * 仍绘制静态色斑 / 纸纹 / 暗角 / 光点。Shader / Paint / Bitmap 全部缓存，onDraw 只做少量绘制。
 */
public class PageBackdropDrawable extends Drawable {

    private static final int GRAIN_TILE = 128;
    private static final int BLOB_COUNT = 3;
    private static final int MOTE_COUNT = 2;
    /** 背景层植物装饰数量（5 枚叶片 + 1 株幼苗）：分布在上半与下半，补足参考图的装饰密度。 */
    private static final int DECOR_COUNT = 6;
    /** 装饰在页面上的相对位置（x 比例、y 比例）。 */
    private static final float[] DECOR_CX = { 0.09f, 0.93f, 0.05f, 0.90f, 0.17f, 0.72f };
    private static final float[] DECOR_CY = { 0.185f, 0.30f, 0.50f, 0.66f, 0.90f, 0.93f };
    /** 装饰尺寸（dp）：叶片 11~15dp，幼苗 62dp。 */
    private static final float[] DECOR_SIZE_DP = { 15f, 12f, 11f, 14f, 12f, 62f };
    /** 装饰的宽高比。 */
    private static final float[] DECOR_ASPECT = { 1f, 1f, 1f, 1f, 1f, 0.667f };
    /** 叶片着色（幼苗保留矢量自身配色）。 */
    private static final int[] DECOR_TINT_RES = {
            R.color.ok_text, R.color.warn_text, R.color.ok, R.color.tomato_text, R.color.ok_text, 0 };
    // 色斑不再随滚动视差偏移：卡片背板模糊采样的是页面固定坐标下的背景层，
    // 色斑若随滚动漂移，卡片内的磨砂底图会与卡片外的背景对不上。
    private static final float BLOB_PARALLAX = 0f;
    private static final float GRAIN_PARALLAX = 0.18f;
    private static final float MOTE_PARALLAX = 0.10f;
    private static final long TICKER_FRAME_MS = 16000L;
    /** 整屏背景动画的刷新步长（ms）：色斑漂移极慢，30fps 足够；
     *  按屏幕刷新率逐帧重绘整页渐变是真机掉帧的主要来源之一。 */
    private static final long TICK_STEP_MS = 33L;


    // 环境光色斑（本轮视觉还原 §4）：上半淡珊瑚粉、下半柔和鼠尾草绿；去掉原先的冷调靛蓝色斑，
    // 那是「像白色塑料而不是玻璃、背景太灰太平」的主要来源。
    private static final int[] BLOB_COLOR_RES = {
            R.color.hero_rose, R.color.tile_tomato, R.color.hero_sun,
            R.color.ambient_sage, R.color.hero_rose };
    private static final int[] BLOB_ALPHA = { 198, 142, 74, 158, 196 };
    private static final float[] BLOB_CX_FRAC = { 0.18f, 0.84f, 0.50f, 1.00f, 0.02f };
    private static final float[] BLOB_CY_FRAC = { 0.21f, 0.31f, 0.98f, 1.16f, 0.83f };
    private static final float[] BLOB_RADIUS_FRAC = { 0.70f, 0.58f, 0.50f, 0.60f, 0.58f };
    private static final float[] BLOB_DRIFT_X_DP = { 24f, 18f, 20f, 16f, 14f };
    private static final float[] BLOB_DRIFT_Y_DP = { 18f, 16f, 14f, 12f, 12f };
    private static final float[] BLOB_PERIOD_S = { 15f, 17f, 12.5f, 19f, 21f };
    private static final float[] BLOB_PHASE = { 0f, 2.1f, 4.3f, 1.2f, 3.4f };

    private static final int[] MOTE_COLOR_RES = { R.color.amber, R.color.teal };
    private static final int[] MOTE_ALPHA = { 44, 50 };
    private static final float[] MOTE_CX_FRAC = { 0.86f, 0.10f };
    private static final float[] MOTE_CY_FRAC = { 0.14f, 0.46f };
    private static final float[] MOTE_RADIUS_DP = { 16f, 13f };
    private static final float[] MOTE_DRIFT_X_DP = { 10f, 8f };
    private static final float[] MOTE_DRIFT_Y_DP = { 8f, 7f };
    private static final float[] MOTE_PERIOD_S = { 9.5f, 11.5f };
    private static final float[] MOTE_PHASE = { 0.4f, 2.8f };

    private final Context appContext;
    private final float density;
    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grainPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint vignettePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint motePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final BitmapShader grainShader;
    private final Matrix grainMatrix = new Matrix();
    private final RadialGradient[] blobShaders = new RadialGradient[BLOB_COUNT];
    private final float[] blobRadiiPx = new float[BLOB_COUNT];
    private final RadialGradient[] moteShaders = new RadialGradient[MOTE_COUNT];
    private final float[] moteRadiiPx = new float[MOTE_COUNT];

    /** 背景层植物装饰（叶片 / 幼苗）：只作背景层，铺在卡片之下，不遮挡内容与文字。 */
    private final Drawable[] decorDrawable = new Drawable[DECOR_COUNT];
    private final float[] decorCx = new float[DECOR_COUNT];
    private final float[] decorCy = new float[DECOR_COUNT];
    private final float[] decorW = new float[DECOR_COUNT];
    private final float[] decorH = new float[DECOR_COUNT];

    private final int headerStartColor;
    private final int headerEndColor;
    private final int paperColor;
    private final int lineStrongColor;
    /** 奶油白基底（本轮 §4.1：暖色基底，不做灰白）。 */
    private final int ambientCreamColor;
    /** 计时页顶部天空的淡桃色（层次坡地模式专用）。 */
    private final int skyRoseColor;
    /** 下半柔和鼠尾草绿光影的基底色。 */
    private final int ambientSageColor;

    private LinearGradient baseShader;
    private LinearGradient vignetteShader;
    private float widthPx;
    private float heightPx;
    private boolean shadersReady;
    private int scrollOffset;
    private int alpha = 255;
    private ValueAnimator ticker;
    private long startMs;
    /** 上次整屏重绘的时刻（ms），用于把背景动画限到约 30fps。 */
    private long lastTickMs;

    /** 层次坡地（设计稿 §2.1）：上层奶油坡地 + 下层鼠尾草绿坡地，只作背景层。 */
    private boolean hillsEnabled;
    /** 色斑强度系数：开启坡地时整体压淡（1.0 = 原样），让背景更接近设计稿的奶油淡彩。 */
    private float blobAlphaScale = 1f;
    private final Paint hillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path hillCreamPath = new Path();
    private final Path hillSagePath = new Path();
    private final Path hillSageDeepPath = new Path();
    private int colorHillCream;
    private int colorHillSage;
    private int colorHillSageDeep;
    /** 计时页柔光太阳（仅层次坡地开启时绘制）。 */
    private RadialGradient sunShader;
    private float sunCx;
    private float sunCy;
    private float sunR;

    public PageBackdropDrawable(Context context) {
        appContext = context.getApplicationContext();
        density = context.getResources().getDisplayMetrics().density;
        headerStartColor = ContextCompat.getColor(context, R.color.header_start);
        headerEndColor = ContextCompat.getColor(context, R.color.header_end);
        paperColor = ContextCompat.getColor(context, R.color.paper);
        lineStrongColor = ContextCompat.getColor(context, R.color.line_strong);
        ambientCreamColor = ContextCompat.getColor(context, R.color.ambient_cream);
        ambientSageColor = ContextCompat.getColor(context, R.color.ambient_sage);
        skyRoseColor = ContextCompat.getColor(context, R.color.hero_rose);
        colorHillCream = ContextCompat.getColor(context, R.color.hill_cream);
        colorHillSage = ContextCompat.getColor(context, R.color.hill_sage);
        colorHillSageDeep = ContextCompat.getColor(context, R.color.hill_sage_deep);
        int inkColor = ContextCompat.getColor(context, R.color.ink);
        basePaint.setStyle(Paint.Style.FILL);
        blobPaint.setStyle(Paint.Style.FILL);
        grainPaint.setStyle(Paint.Style.FILL);
        vignettePaint.setStyle(Paint.Style.FILL);
        motePaint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < DECOR_COUNT; i++) {
            decorDrawable[i] = ContextCompat.getDrawable(context,
                    i == DECOR_COUNT - 1 ? R.drawable.deco_sprout : R.drawable.deco_float_leaf);
        }
        Bitmap grain = buildGrain(inkColor, lineStrongColor);
        grainShader = new BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        grainPaint.setShader(grainShader);
    }

    /** 预生成极细纸纹 tile：ink / line_strong 随机颗粒，α 约 3.1%~5.9%（确定性 LCG，无闪烁）。 */
    private static Bitmap buildGrain(int inkColor, int lineColor) {
        return buildGrain(inkColor, lineColor, 5, 4);
    }

    /**
     * 预生成颗粒 tile（包内共用）：ink / line_strong 随机颗粒，α = baseAlpha + 低位抖动（确定性 LCG，无闪烁）。
     * 清单页纸纹用 (10, 7)（约 4~6.7%）；底栏磨砂层用 (8, 7)（约 3~6%），同一份实现避免两套颗粒材质。
     */
    static Bitmap buildGrain(int inkColor, int lineColor, int baseAlpha, int alphaSpan) {
        int size = GRAIN_TILE;
        int[] pixels = new int[size * size];
        int inkR = Color.red(inkColor);
        int inkG = Color.green(inkColor);
        int inkB = Color.blue(inkColor);
        int lineR = Color.red(lineColor);
        int lineG = Color.green(lineColor);
        int lineB = Color.blue(lineColor);
        long state = 0x9E3779B97F4A7C15L;
        for (int i = 0; i < pixels.length; i++) {
            state = state * 6364136223846793005L + 1442695040888963407L;
            int bits = (int) (state >>> 33);
            int a = 0;
            if ((bits & 0x0F) < 6) {
                a = baseAlpha + ((bits >>> 4) & alphaSpan);
            }
            if (((bits >>> 8) & 1) == 0) {
                pixels[i] = Color.argb(a, inkR, inkG, inkB);
            } else {
                pixels[i] = Color.argb(a, lineR, lineG, lineB);
            }
        }
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size);
        return bitmap;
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
        // 基底：奶油白 → 纸色 → 下半鼠尾草绿光影（本轮 §4.1）。
        // 开启层次坡地时（计时页）：基底保持奶油到底，绿色交给坡地层，避免底色与坡地叠成一片。
        if (hillsEnabled) {
            // 计时页：顶部一层淡桃色天空铺到圆环一带（参考图的圆环是压在桃色天空上的），
            // 再向下渐隐到奶油基底，最后由坡地层接手下半屏
            baseShader = new LinearGradient(0f, 0f, 0f, h,
                    new int[]{ skyRoseColor, skyRoseColor, ambientCreamColor, ambientCreamColor,
                            paperColor },
                    new float[]{ 0f, 0.24f, 0.48f, 0.66f, 1f }, Shader.TileMode.CLAMP);
        } else {
            baseShader = new LinearGradient(0f, 0f, 0f, h,
                    new int[]{ ambientCreamColor, paperColor, paperColor, ambientSageColor },
                    new float[]{ 0f, 0.46f, 0.86f, 1f }, Shader.TileMode.CLAMP);
        }
        // 暗角收敛：只留极淡的一层，避免页面下半发灰发闷
        vignetteShader = new LinearGradient(0f, h * 0.90f, 0f, h,
                withAlpha(lineStrongColor, 0), withAlpha(lineStrongColor, 12), Shader.TileMode.CLAMP);
        for (int i = 0; i < BLOB_COUNT; i++) {
            int color = ContextCompat.getColor(appContext, BLOB_COLOR_RES[i]);
            float radius = Math.max(1f, w * BLOB_RADIUS_FRAC[i]);
            blobRadiiPx[i] = radius;
            blobShaders[i] = new RadialGradient(0f, 0f, radius,
                    withAlpha(color, 255), withAlpha(color, 0), Shader.TileMode.CLAMP);
        }
        for (int i = 0; i < MOTE_COUNT; i++) {
            int color = ContextCompat.getColor(appContext, MOTE_COLOR_RES[i]);
            float radius = Math.max(1f, MOTE_RADIUS_DP[i] * density);
            moteRadiiPx[i] = radius;
            moteShaders[i] = new RadialGradient(0f, 0f, radius,
                    withAlpha(color, 255), withAlpha(color, 0), Shader.TileMode.CLAMP);
        }
        // 层次坡地落位：上层奶油坡地（起伏一次）+ 中层鼠尾草绿坡地 + 下层更深的绿坡地，
        // 三层都从页面左右边缘切出，形成「层次坡地」的观感。
        hillCreamPath.reset();
        hillCreamPath.moveTo(0f, h);
        hillCreamPath.lineTo(0f, h * 0.60f);
        hillCreamPath.cubicTo(w * 0.24f, h * 0.51f, w * 0.68f, h * 0.68f, w, h * 0.58f);
        hillCreamPath.lineTo(w, h);
        hillCreamPath.close();

        hillSagePath.reset();
        hillSagePath.moveTo(0f, h);
        hillSagePath.lineTo(0f, h * 0.79f);
        hillSagePath.cubicTo(w * 0.28f, h * 0.70f, w * 0.70f, h * 0.88f, w, h * 0.77f);
        hillSagePath.lineTo(w, h);
        hillSagePath.close();

        hillSageDeepPath.reset();
        hillSageDeepPath.moveTo(0f, h);
        hillSageDeepPath.lineTo(0f, h * 0.93f);
        hillSageDeepPath.cubicTo(w * 0.32f, h * 0.86f, w * 0.66f, h * 0.99f, w, h * 0.91f);
        hillSageDeepPath.lineTo(w, h);
        hillSageDeepPath.close();

        // 计时页柔光太阳：顶部偏右一枚柔黄圆日（层次坡地模式专用）
        sunCx = w * 0.63f;
        sunCy = h * 0.135f;
        sunR = Math.max(1f, w * 0.072f);
        int sunColor = ContextCompat.getColor(appContext, R.color.hero_sun);
        sunShader = new RadialGradient(sunCx, sunCy, sunR,
                new int[]{ withAlpha(sunColor, 236), withAlpha(sunColor, 150),
                        withAlpha(sunColor, 0) },
                new float[]{ 0f, 0.58f, 1f }, Shader.TileMode.CLAMP);

        // 植物装饰落位（尺寸用 dp，其余按页面比例）
        for (int i = 0; i < DECOR_COUNT; i++) {
            decorCx[i] = DECOR_CX[i] * w;
            decorCy[i] = DECOR_CY[i] * h;
            decorW[i] = DECOR_SIZE_DP[i] * density;
            decorH[i] = decorW[i] * DECOR_ASPECT[i];
        }
        shadersReady = true;
    }

    /**
     * 层次坡地开关（设计稿 §2.1「层次坡地（奶油层 + 鼠尾草绿层）」）。
     * 默认关闭：清单页 / 任务详情页沿用纯渐变背景；计时页打开后，
     * 背景层在奶油基底之上叠两层缓坡——上层奶油坡地 hill_peach、下层鼠尾草绿坡地 hill_sage。
     * 坡地只作背景层，铺在卡片与内容之下，不遮挡任何文字与控件。
     */
    public void setHillsEnabled(boolean enabled) {
        if (hillsEnabled == enabled) return;
        hillsEnabled = enabled;
        blobAlphaScale = enabled ? 0.42f : 1f;
        invalidateSelf();
    }

    /** 滚动视差：把 ScrollView 的 scrollY 传入，色斑 / 纸纹 / 光点按低系数反向缓移。 */
    public void setScrollOffset(int dy) {
        if (scrollOffset == dy) return;
        scrollOffset = dy;
        invalidateSelf();
    }

    @Override
    public boolean setVisible(boolean visible, boolean restart) {
        boolean changed = super.setVisible(visible, restart);
        if (visible && Motion.animationsEnabled(appContext)) {
            startTicker();
        } else {
            stopTicker();
        }
        if (changed) invalidateSelf();
        return changed;
    }

    private void startTicker() {
        if (ticker != null) return;
        startMs = SystemClock.uptimeMillis();
        ticker = ValueAnimator.ofFloat(0f, 1f);
        ticker.setDuration(TICKER_FRAME_MS);
        ticker.setRepeatCount(ValueAnimator.INFINITE);
        ticker.setRepeatMode(ValueAnimator.RESTART);
        ticker.setInterpolator(new LinearInterpolator());
        ticker.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                long now = SystemClock.uptimeMillis();
                if (now - lastTickMs < TICK_STEP_MS) return;
                lastTickMs = now;
                invalidateSelf();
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

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty() || !shadersReady) return;
        final float w = widthPx;
        final float h = heightPx;
        final float alphaScale = alpha / 255f;
        final float seconds = (ticker != null) ? (SystemClock.uptimeMillis() - startMs) / 1000f : 0f;

        basePaint.setShader(baseShader);
        basePaint.setAlpha(alpha);
        canvas.drawRect(0f, 0f, w, h, basePaint);
        basePaint.setShader(null);

        // 计时页柔光太阳（层次坡地模式专用）：落在天空层，不遮挡任何内容
        if (hillsEnabled && sunShader != null) {
            blobPaint.setShader(sunShader);
            blobPaint.setAlpha(alpha);
            canvas.drawCircle(sunCx, sunCy, sunR, blobPaint);
            blobPaint.setShader(null);
        }

        final float blobShift = scrollOffset * BLOB_PARALLAX;
        for (int i = 0; i < BLOB_COUNT; i++) {
            float phase = seconds * (float) (2.0 * Math.PI) / BLOB_PERIOD_S[i] + BLOB_PHASE[i];
            float cx = BLOB_CX_FRAC[i] * w
                    + (float) Math.sin(phase) * BLOB_DRIFT_X_DP[i] * density;
            float cy = BLOB_CY_FRAC[i] * h
                    + (float) Math.cos(phase * 0.82f + 1.3f) * BLOB_DRIFT_Y_DP[i] * density
                    + blobShift;
            float breathe = 0.72f + 0.28f * (0.5f + 0.5f * (float) Math.sin(phase * 0.7f + 0.6f));
            blobPaint.setShader(blobShaders[i]);
            blobPaint.setAlpha(clampAlpha(Math.round(BLOB_ALPHA[i] * breathe * alphaScale * blobAlphaScale)));
            int save = canvas.save();
            canvas.translate(cx, cy);
            canvas.drawCircle(0f, 0f, blobRadiiPx[i], blobPaint);
            canvas.restoreToCount(save);
        }
        blobPaint.setShader(null);

        // 层次坡地（仅计时页开启）：奶油坡地在上、两层鼠尾草绿坡地在下，只作背景层。
        // 画在色斑之后，坡地才不会被大面积柔光色斑染成一整块桃色。
        if (hillsEnabled) {
            hillPaint.setColor(colorHillCream);
            hillPaint.setAlpha(alpha);
            canvas.drawPath(hillCreamPath, hillPaint);
            hillPaint.setColor(colorHillSage);
            hillPaint.setAlpha(alpha);
            canvas.drawPath(hillSagePath, hillPaint);
            hillPaint.setColor(colorHillSageDeep);
            hillPaint.setAlpha(alpha);
            canvas.drawPath(hillSageDeepPath, hillPaint);
        }

        // 植物装饰：叶片与幼苗，只作背景层
        for (int i = 0; i < DECOR_COUNT; i++) {
            Drawable d = decorDrawable[i];
            if (d == null) continue;
            float left = decorCx[i] - decorW[i] / 2f;
            float top = decorCy[i] - decorH[i] / 2f;
            d.setBounds(Math.round(left), Math.round(top),
                    Math.round(left + decorW[i]), Math.round(top + decorH[i]));
            int tintRes = DECOR_TINT_RES[i];
            if (tintRes != 0) d.setTint(ContextCompat.getColor(appContext, tintRes));
            d.setAlpha(212);
            d.draw(canvas);
        }

        float grainDy = (scrollOffset * GRAIN_PARALLAX) % GRAIN_TILE;
        if (grainDy < 0f) grainDy += GRAIN_TILE;
        grainMatrix.setTranslate(0f, grainDy);
        grainShader.setLocalMatrix(grainMatrix);
        grainPaint.setAlpha(alpha);
        canvas.drawRect(0f, 0f, w, h, grainPaint);

        vignettePaint.setShader(vignetteShader);
        vignettePaint.setAlpha(alpha);
        canvas.drawRect(0f, h * 0.86f, w, h, vignettePaint);
        vignettePaint.setShader(null);

        final float moteShift = scrollOffset * MOTE_PARALLAX;
        for (int i = 0; i < MOTE_COUNT; i++) {
            float phase = seconds * (float) (2.0 * Math.PI) / MOTE_PERIOD_S[i] + MOTE_PHASE[i];
            float cx = MOTE_CX_FRAC[i] * w
                    + (float) Math.sin(phase) * MOTE_DRIFT_X_DP[i] * density;
            float cy = MOTE_CY_FRAC[i] * h
                    + (float) Math.cos(phase * 0.9f + 1.1f) * MOTE_DRIFT_Y_DP[i] * density
                    + moteShift;
            float breathe = 0.55f + 0.40f * (0.5f + 0.5f * (float) Math.sin(phase * 0.8f + 0.3f));
            motePaint.setShader(moteShaders[i]);
            motePaint.setAlpha(clampAlpha(Math.round(MOTE_ALPHA[i] * breathe * alphaScale)));
            int save = canvas.save();
            canvas.translate(cx, cy);
            canvas.drawCircle(0f, 0f, moteRadiiPx[i], motePaint);
            canvas.restoreToCount(save);
        }
        motePaint.setShader(null);
    }

    private static int clampAlpha(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private static int withAlpha(int color, int a) {
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color));
    }

    @Override
    public void setAlpha(int alpha) {
        this.alpha = clampAlpha(alpha);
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
        grainPaint.setColorFilter(colorFilter);
        vignettePaint.setColorFilter(colorFilter);
        motePaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
