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
 * 设置页背景（桃粉 → 奶油暖渐变 + 顶部植物插画）。
 *
 * 自上而下：上桃粉 → 下奶油的暖渐变（hero_rose → hero_cream → paper）→
 * 顶部植物插画（一株大幼苗 + 一枚飘叶，压在桃粉环境光上，页面右上角）→
 * 3 枚极淡暖色光斑（hero_rose / ambient_sage / hero_cream，低 α 慢漂移呼吸）→
 * 极细纸纹颗粒（128px tile，ink / line_strong 约 4~6% α）→
 * 2 片极淡植物剪影（叶片缓慢漂移 + 轻摆，α 约 6%）→
 * 3 枚缓慢游动的微光点。
 *
 * 与旧版「暖纸渐变」的差别：顶部由纸色改为桃粉环境光，并补上参考图里的植物插画，
 * 页面不再是一整片偏灰白的底色。
 *
 * 接口：setScrollOffset(dy) 由 settings_scroll 传入作视差（色斑 0.12 / 纸纹 0.16 / 剪影 0.20 / 光点 0.10）；
 * 单一 ValueAnimator ticker（仅 invalidateSelf，相位由 SystemClock 计算），setVisible 启停；
 * 尊重 Motion.animationsEnabled()（关闭时静态终态 t=0 且不启动 ticker）；
 * onDraw 不分配对象（Paint / Matrix / Path / RectF / Shader / Bitmap 全部缓存）；
 * 颜色全部取 R.color.* 既有 token + alpha 派生，无硬编码 hex。
 */
public class SettingsBackdropDrawable extends Drawable {

    private static final int GRAIN_TILE = 128;
    private static final int BLOB_COUNT = 3;
    private static final int MOTE_COUNT = 3;
    private static final int LEAF_COUNT = 2;

    private static final float BLOB_PARALLAX = 0.12f;
    private static final float GRAIN_PARALLAX = 0.16f;
    private static final float LEAF_PARALLAX = 0.20f;
    private static final float MOTE_PARALLAX = 0.10f;

    private static final int[] BLOB_COLOR_RES = { R.color.hero_rose, R.color.ambient_sage, R.color.hero_cream };
    private static final int[] BLOB_ALPHA = { 120, 50, 96 };
    private static final float[] BLOB_CX_FRAC = { 0.14f, 0.92f, 0.58f };
    private static final float[] BLOB_CY_FRAC = { 0.06f, 0.26f, 0.74f };
    private static final float[] BLOB_RADIUS_FRAC = { 0.58f, 0.50f, 0.62f };
    private static final float[] BLOB_DRIFT_X_DP = { 20f, 16f, 18f };
    private static final float[] BLOB_DRIFT_Y_DP = { 14f, 12f, 16f };
    private static final float[] BLOB_PERIOD_S = { 15f, 18f, 13f };
    private static final float[] BLOB_PHASE = { 0.2f, 2.1f, 4.3f };

    private static final int[] MOTE_COLOR_RES = { R.color.amber, R.color.teal, R.color.amber };
    private static final int[] MOTE_ALPHA = { 30, 40, 26 };
    private static final float[] MOTE_CX_FRAC = { 0.86f, 0.10f, 0.66f };
    private static final float[] MOTE_CY_FRAC = { 0.18f, 0.42f, 0.88f };
    private static final float[] MOTE_RADIUS_DP = { 15f, 12f, 10f };
    private static final float[] MOTE_PERIOD_S = { 9.5f, 11.5f, 8.5f };
    private static final float[] MOTE_PHASE = { 0.4f, 2.8f, 5.2f };

    /** 植物剪影：叶片（filled leaf） */
    private static final float[] LEAF_CX_FRAC = { 0.20f, 0.86f };
    private static final float[] LEAF_CY_FRAC = { 0.62f, 0.34f };
    private static final float[] LEAF_SIZE_DP = { 78f, 62f };
    private static final float[] LEAF_ROT_DEG = { -14f, 18f };
    private static final float[] LEAF_PERIOD_S = { 17f, 21f };
    private static final float[] LEAF_PHASE = { 0.7f, 3.4f };
    private static final int LEAF_ALPHA = 15;

    private final Context appContext;
    private final float density;
    private final int headerStartColor;
    private final int headerEndColor;
    private final int heroRoseColor;
    private final int heroCreamColor;
    private final int paperColor;
    private final int inkColor;
    private final int lineStrongColor;
    private final int leafColor;

    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grainPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint leafPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint motePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 顶部植物插画：参考图右上角的大幼苗与飘叶（复用既有 deco_* 矢量）。 */
    private Drawable heroSprout;
    private Drawable heroLeaf;

    private final RadialGradient[] blobShaders = new RadialGradient[BLOB_COUNT];
    private final float[] blobRadiiPx = new float[BLOB_COUNT];
    private final RadialGradient[] moteShaders = new RadialGradient[MOTE_COUNT];
    private final float[] moteRadiiPx = new float[MOTE_COUNT];
    private final BitmapShader grainShader;
    private final Matrix grainMatrix = new Matrix();
    private final Matrix unitMatrix = new Matrix();
    private final Path leafPath = new Path();

    private LinearGradient baseShader;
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

    public SettingsBackdropDrawable(Context context) {
        appContext = context.getApplicationContext();
        density = context.getResources().getDisplayMetrics().density;
        animationsOn = Motion.animationsEnabled(appContext);
        headerStartColor = ContextCompat.getColor(context, R.color.header_start);
        headerEndColor = ContextCompat.getColor(context, R.color.header_end);
        heroRoseColor = ContextCompat.getColor(context, R.color.hero_rose);
        heroCreamColor = ContextCompat.getColor(context, R.color.hero_cream);
        paperColor = ContextCompat.getColor(context, R.color.paper);
        heroSprout = ContextCompat.getDrawable(context, R.drawable.deco_sprout);
        heroLeaf = ContextCompat.getDrawable(context, R.drawable.deco_settings_leaf);
        inkColor = ContextCompat.getColor(context, R.color.ink);
        lineStrongColor = ContextCompat.getColor(context, R.color.line_strong);
        leafColor = ContextCompat.getColor(context, R.color.ok_text);
        for (int i = 0; i < BLOB_COUNT; i++) {
            int col = ContextCompat.getColor(context, BLOB_COLOR_RES[i]);
            blobShaders[i] = new RadialGradient(0f, 0f, 1f,
                    new int[]{ withAlpha(col, 255), withAlpha(col, 110), withAlpha(col, 0) },
                    new float[]{ 0f, 0.48f, 1f }, Shader.TileMode.CLAMP);
        }
        for (int i = 0; i < MOTE_COUNT; i++) {
            int col = ContextCompat.getColor(context, MOTE_COLOR_RES[i]);
            moteShaders[i] = new RadialGradient(0f, 0f, 1f,
                    new int[]{ withAlpha(col, 255), withAlpha(col, 0) },
                    new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        }
        basePaint.setStyle(Paint.Style.FILL);
        blobPaint.setStyle(Paint.Style.FILL);
        grainPaint.setStyle(Paint.Style.FILL);
        leafPaint.setStyle(Paint.Style.FILL);
        motePaint.setStyle(Paint.Style.FILL);
        grainShader = new BitmapShader(buildGrain(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        grainPaint.setShader(grainShader);
        buildLeafPath(leafPath);
    }

    /** 极细纸纹 tile：ink / line_strong 随机颗粒（确定性 LCG，无闪烁），α 约 4~6.7%。 */
    private Bitmap buildGrain() {
        int size = GRAIN_TILE;
        int[] pixels = new int[size * size];
        int inkR = Color.red(inkColor);
        int inkG = Color.green(inkColor);
        int inkB = Color.blue(inkColor);
        int lineR = Color.red(lineStrongColor);
        int lineG = Color.green(lineStrongColor);
        int lineB = Color.blue(lineStrongColor);
        long state = 0x9E3779B97F4A7C15L;
        for (int i = 0; i < pixels.length; i++) {
            state = state * 6364136223846793005L + 1442695040888963407L;
            int bits = (int) (state >>> 33);
            int a = 0;
            if ((bits & 0x0F) < 4) {
                a = 6 + ((bits >>> 4) & 0x05);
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

    /**
     * 顶部植物插画（参考图右上角）：一株大幼苗 + 一枚飘叶。
     * 幼苗按页宽取尺寸，叶片落在状态栏下方的桃粉带上，茎与根部被账号卡压住。
     */
    private void drawHeroPlant(Canvas canvas, float w, float h, float aScale) {
        if (heroSprout == null) return;
        float size = w * 0.26f;
        float x = w - size * 1.22f;
        float y = -size * 0.06f;
        heroSprout.setBounds(Math.round(x), Math.round(y),
                Math.round(x + size), Math.round(y + size));
        heroSprout.setAlpha(clampAlpha(Math.round(214f * aScale)));
        heroSprout.draw(canvas);
        if (heroLeaf != null) {
            float ls = size * 0.40f;
            float lx = w - size * 2.28f;
            float ly = size * 0.52f;
            heroLeaf.setBounds(Math.round(lx), Math.round(ly),
                    Math.round(lx + ls), Math.round(ly + ls));
            heroLeaf.setAlpha(clampAlpha(Math.round(176f * aScale)));
            heroLeaf.draw(canvas);
        }
    }

    /** 叶片剪影路径（单位坐标：以 (0,0) 为柄端，向上生长）。 */
    private static void buildLeafPath(Path path) {
        path.reset();
        path.moveTo(0f, 0f);
        path.cubicTo(-0.42f, -0.16f, -0.50f, -0.62f, -0.18f, -1.0f);
        path.cubicTo(0.16f, -0.72f, 0.30f, -0.30f, 0f, 0f);
        path.close();
    }

    /** 滚动视差：settings_scroll 的 scrollY（色斑 / 纸纹 / 剪影 / 光点按不同系数反向缓移）。 */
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
        // 上桃粉 → 下奶油的暖渐变（顶部环境光带覆盖账号卡一带）
        baseShader = new LinearGradient(0f, 0f, 0f, h,
                new int[]{ blend(headerStartColor, heroRoseColor, 0.78f),
                        blend(heroRoseColor, heroCreamColor, 0.62f),
                        heroCreamColor, paperColor },
                new float[]{ 0f, 0.14f, 0.42f, 1f }, Shader.TileMode.CLAMP);
        for (int i = 0; i < BLOB_COUNT; i++) {
            float radius = Math.max(1f, w * BLOB_RADIUS_FRAC[i]);
            blobRadiiPx[i] = radius;
            blobShaders[i].setLocalMatrix(null);
        }
        for (int i = 0; i < MOTE_COUNT; i++) {
            moteRadiiPx[i] = MOTE_RADIUS_DP[i] * density;
        }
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

    /** 停止 ticker（页面停止 / detach 时调用）。 */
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

        // 1) 暖纸渐变底（回到项目纸色体系）
        basePaint.setShader(baseShader);
        basePaint.setAlpha(alpha);
        canvas.drawRect(0f, 0f, w, h, basePaint);
        basePaint.setShader(null);

        // 2) 顶部植物插画：一株大幼苗压在桃粉环境光上
        drawHeroPlant(canvas, w, h, aScale);

        // 3) 3 枚极淡暖色光斑（慢漂移 + 呼吸）
        final float blobShift = scrollOffset * BLOB_PARALLAX;
        for (int i = 0; i < BLOB_COUNT; i++) {
            float phase = (float) (Math.PI * 2.0) * t / BLOB_PERIOD_S[i] + BLOB_PHASE[i];
            float cx = BLOB_CX_FRAC[i] * w
                    + (float) Math.sin(phase) * BLOB_DRIFT_X_DP[i] * density;
            float cy = BLOB_CY_FRAC[i] * h
                    + (float) Math.cos(phase * 0.82f + 1.3f) * BLOB_DRIFT_Y_DP[i] * density
                    + blobShift;
            float breathe = 0.74f + 0.26f * (0.5f + 0.5f * (float) Math.sin(phase * 0.7f + 0.6f));
            float radius = blobRadiiPx[i];
            unitMatrix.reset();
            unitMatrix.setScale(radius, radius);
            unitMatrix.postTranslate(cx, cy);
            blobShaders[i].setLocalMatrix(unitMatrix);
            blobPaint.setShader(blobShaders[i]);
            blobPaint.setAlpha(clampAlpha(Math.round(BLOB_ALPHA[i] * breathe * aScale)));
            canvas.drawCircle(cx, cy, radius, blobPaint);
        }
        blobPaint.setShader(null);

        // 4) 极细纸纹颗粒
        float grainDy = (scrollOffset * GRAIN_PARALLAX) % GRAIN_TILE;
        if (grainDy < 0f) grainDy += GRAIN_TILE;
        grainMatrix.setTranslate(0f, grainDy);
        grainShader.setLocalMatrix(grainMatrix);
        grainPaint.setAlpha(alpha);
        canvas.drawRect(0f, 0f, w, h, grainPaint);

        // 5) 2 片极淡植物剪影（叶片缓慢漂移 + 轻摆）
        final float leafShift = scrollOffset * LEAF_PARALLAX;
        leafPaint.setColor(withAlpha(leafColor, clampAlpha(Math.round(LEAF_ALPHA * aScale))));
        for (int i = 0; i < LEAF_COUNT; i++) {
            float phase = (float) (Math.PI * 2.0) * t / LEAF_PERIOD_S[i] + LEAF_PHASE[i];
            float cx = LEAF_CX_FRAC[i] * w
                    + (float) Math.sin(phase) * 12f * density;
            float cy = LEAF_CY_FRAC[i] * h
                    + (float) Math.cos(phase * 0.9f + 0.7f) * 9f * density
                    + leafShift;
            float size = LEAF_SIZE_DP[i] * density;
            float rot = LEAF_ROT_DEG[i] + (float) Math.sin(phase * 0.75f) * 5f;
            int save = canvas.save();
            canvas.translate(cx, cy);
            canvas.rotate(rot);
            canvas.scale(size, size);
            canvas.translate(0f, 1f);
            canvas.drawPath(leafPath, leafPaint);
            canvas.restoreToCount(save);
        }

        // 6) 3 枚缓慢游动的微光点
        final float moteShift = scrollOffset * MOTE_PARALLAX;
        for (int i = 0; i < MOTE_COUNT; i++) {
            float phase = (float) (Math.PI * 2.0) * t / MOTE_PERIOD_S[i] + MOTE_PHASE[i];
            float cx = MOTE_CX_FRAC[i] * w
                    + (float) Math.sin(phase) * 9f * density;
            float cy = MOTE_CY_FRAC[i] * h
                    + (float) Math.cos(phase * 0.9f + 1.1f) * 7f * density
                    + moteShift;
            float breathe = 0.58f + 0.42f * (0.5f + 0.5f * (float) Math.sin(phase * 0.8f + 0.3f));
            float radius = moteRadiiPx[i];
            unitMatrix.reset();
            unitMatrix.setScale(radius, radius);
            unitMatrix.postTranslate(cx, cy);
            moteShaders[i].setLocalMatrix(unitMatrix);
            motePaint.setShader(moteShaders[i]);
            motePaint.setAlpha(clampAlpha(Math.round(MOTE_ALPHA[i] * breathe * aScale)));
            canvas.drawCircle(cx, cy, radius, motePaint);
        }
        motePaint.setShader(null);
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
        // 仅使用自身 token 着色，不接受外部滤镜
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    /** 两色线性混色：ratio 为 b 的占比（0~1）。 */
    private static int blend(int a, int b, float ratio) {
        float t = Math.max(0f, Math.min(1f, ratio));
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        int al = Math.round(Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t);
        return Color.argb(al, r, g, bl);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (clampAlpha(alpha) << 24);
    }

    private static int clampAlpha(int value) {
        return Math.max(0, Math.min(255, value));
    }
}
