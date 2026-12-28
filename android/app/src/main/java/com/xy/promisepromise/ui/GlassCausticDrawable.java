package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 共享「水光焦散」引擎（PLAN-18 §1）。
 *
 * 程序生成一张 512×512 可平铺的水光焦散网纹 Bitmap（静态缓存，只生成一次；白色 RGB + alpha 脊线）：
 * 多频正弦域扭曲求和后取零交叉亮线（不规则网格）+ 柔化背光，像泳池水底光网。
 * 绘制时用两层 BitmapShader（不同缩放 / 旋转角 / 漂移速度与方向 + 慢呼吸）叠加：
 * draw() 只做 2 次 drawRect（调用方负责 save / clip），颜色 = 白色纹理 + tint 替换色相保留 alpha。
 *
 * 契约：
 *  - setTint(color) / setIntensity(alpha 0~255) / setSpeed(倍率) / setTileDp(tile 尺寸) / setAlpha；
 *  - Animatable + setVisible 控制单 ticker（ValueAnimator 1s INFINITE Linear + SystemClock 相位，仅 invalidateSelf）；
 *  - 尊重 Motion.animationsEnabled()：关闭时不启动 ticker，画静态帧（t=0）；
 *  - onDraw 不分配对象（Matrix / Paint / Shader 字段复用）；颜色仅既有 R.color.* token + alpha 派生；
 *  - drawAt(canvas, timeSec) 供父级 Drawable 共享自身 ticker 时复用（不再启动内部 ticker）。
 */
public class GlassCausticDrawable extends Drawable implements Animatable {

    private static final int TEX_SIZE = 512;
    private static final int DEFAULT_INTENSITY = 80;
    private static final float DEFAULT_TILE_DP = 240f;
    private static final float TWO_PI = (float) (Math.PI * 2.0);

    // 两层错速 / 错向 / 错角 / 错缩放 + 慢呼吸
    private static final float[] BASE_ANGLE_DEG = { 0f, 47f };
    private static final float[] ROT_SPEED_DEG = { 0.9f, -1.5f };
    private static final float[] TILE_SCALE = { 1f, 1.42f };
    private static final float[] DRIFT_X_DP = { 4.6f, -6.4f };
    private static final float[] DRIFT_Y_DP = { 2.1f, 3.8f };
    private static final float[] BREATH_PERIOD_S = { 7.4f, 9.3f };
    private static final float[] BREATH_PHASE = { 0f, 2.3f };
    private static final float[] BREATH_DEPTH = { 0.20f, 0.16f };
    private static final float[] LAYER_ALPHA = { 1f, 0.82f };

    /** 512 白色水光网纹（静态缓存，所有实例共享；只生成一次） */
    private static Bitmap sharedTexture;

    private final Context appContext;
    private final float density;
    private final Paint paintA = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint paintB = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final BitmapShader shaderA;
    private final BitmapShader shaderB;
    private final Matrix matrixA = new Matrix();
    private final Matrix matrixB = new Matrix();

    private int tintColor;
    private PorterDuffColorFilter tintFilter;
    private int intensity = DEFAULT_INTENSITY;
    private float speed = 1f;
    private float tileDp = DEFAULT_TILE_DP;
    private int alpha = 255;

    private boolean animationsOn;
    private boolean visible;
    private ValueAnimator ticker;
    private long tickBaseMs;
    private float seconds;
    private float secBase;

    public GlassCausticDrawable(Context context) {
        appContext = context.getApplicationContext();
        density = context.getResources().getDisplayMetrics().density;
        animationsOn = Motion.animationsEnabled(appContext);
        Bitmap texture = ensureTexture();
        shaderA = new BitmapShader(texture, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        shaderB = new BitmapShader(texture, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        paintA.setShader(shaderA);
        paintB.setShader(shaderB);
        setTint(ContextCompat.getColor(context, R.color.on_primary));
    }

    /** 生成（或取缓存）512×512 可平铺水光焦散网纹：零交叉亮线 + 柔化背光，白色 + alpha。 */
    private static synchronized Bitmap ensureTexture() {
        if (sharedTexture != null) return sharedTexture;
        final int size = TEX_SIZE;
        final int[] pixels = new int[size * size];
        final double twoPi = Math.PI * 2.0;
        for (int y = 0; y < size; y++) {
            final double v = twoPi * y / size;
            final double warpVBase = 0.7 * Math.sin(3.0 * v + 0.7) + 0.45 * Math.cos(5.0 * v - 1.2);
            for (int x = 0; x < size; x++) {
                final double u = twoPi * x / size;
                final double warpU = 1.15 * warpVBase + 0.85 * Math.sin(4.0 * u + 1.9) + 0.6 * Math.cos(2.0 * u + 0.4);
                final double warpVV = 1.05 * Math.sin(3.0 * v + 0.8 * Math.sin(3.0 * u - 2.0 * v + 0.6));
                final double f1 = Math.sin(3.0 * u + warpU);
                final double f2 = Math.sin(4.0 * v + 1.0 * Math.sin(3.0 * u + 1.1));
                final double f3 = Math.sin(2.0 * (u + v) + 0.8 * Math.sin(3.0 * u - 2.0 * v + 0.6));
                final double f4 = 0.62 * Math.sin(5.0 * u - 3.0 * v + 1.0 + 0.5 * warpU + warpVV);
                final double f = f1 + f2 * 0.9 + f3 * 0.55 + f4;
                final double ridge = Math.abs(f) / 3.1;
                final double line = Math.max(0.0, 1.0 - ridge * 2.4);
                final double core = line * line * line;
                final double halo = line * line * 0.42;
                final double mask = 0.62 + 0.38 * (0.5 + 0.5 * Math.sin(2.0 * u + 3.0 * v + 0.9));
                final double value = (core * 0.86 + halo) * mask;
                final int a = (int) Math.round(Math.max(0.0, Math.min(1.0, value)) * 235.0);
                pixels[y * size + x] = Color.argb(a, 255, 255, 255);
            }
        }
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size);
        sharedTexture = bitmap;
        return sharedTexture;
    }

    // ---------------- 参数 ----------------

    /** 替换色相（保留纹理 alpha）：取既有 R.color.* token 色。 */
    public void setTint(int color) {
        int opaque = color | 0xFF000000;
        if (tintFilter != null && tintColor == opaque) return;
        tintColor = opaque;
        tintFilter = new PorterDuffColorFilter(tintColor, PorterDuff.Mode.SRC_IN);
        paintA.setColorFilter(tintFilter);
        paintB.setColorFilter(tintFilter);
        invalidateSelf();
    }

    public int getTint() {
        return tintColor;
    }

    /** 峰值 alpha（0~255）；0 时完全不画。 */
    public void setIntensity(int alpha) {
        int next = clampAlpha(alpha);
        if (intensity == next) return;
        intensity = next;
        invalidateSelf();
    }

    public int getIntensity() {
        return intensity;
    }

    /** 漂移倍率（0~4，默认 1）。 */
    public void setSpeed(float speed) {
        float next = Math.max(0f, Math.min(4f, speed));
        if (speed == next && this.speed == next) return;
        this.speed = next;
        invalidateSelf();
    }

    /** 平铺尺寸（dp，40~640，默认 240）；越大水光网纹越疏。 */
    public void setTileDp(float dp) {
        float next = Math.max(40f, Math.min(640f, dp));
        if (tileDp == next) return;
        tileDp = next;
        invalidateSelf();
    }

    // ---------------- 绘制 ----------------

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.isEmpty() || intensity <= 0 || alpha <= 0) return;
        float t = currentSeconds();
        drawLayer(canvas, bounds, 0, paintA, shaderA, matrixA, t, 1f);
        drawLayer(canvas, bounds, 1, paintB, shaderB, matrixB, t, 1f);
    }

    /**
     * 使用外部时间轴绘制（供 GlassPanelDrawable / ReviewBackdropDrawable 共享自身 ticker，不启动内部 ticker）。
     * 调用方负责 save / clip 与 setBounds。
     */
    void drawAt(Canvas canvas, float timeSec) {
        drawAt(canvas, timeSec, 1f);
    }

    /**
     * 使用外部时间轴 + 外部强度倍率绘制（0~1，供父级 View 按状态调节焦散强弱；不改变自身 intensity / alpha 字段）。
     * 调用方负责 save / clip 与 setBounds；仍复用同一张 512 共享纹理与字段矩阵，不分配对象。
     */
    void drawAt(Canvas canvas, float timeSec, float intensityScale) {
        Rect bounds = getBounds();
        if (bounds.isEmpty() || intensity <= 0 || alpha <= 0 || intensityScale <= 0f) return;
        drawLayer(canvas, bounds, 0, paintA, shaderA, matrixA, timeSec, intensityScale);
        drawLayer(canvas, bounds, 1, paintB, shaderB, matrixB, timeSec, intensityScale);
    }

    private void drawLayer(Canvas canvas, Rect bounds, int index, Paint paint,
                           BitmapShader shader, Matrix matrix, float t, float intensityScale) {
        final float tilePx = tileDp * density * TILE_SCALE[index];
        final float baseScale = tilePx / TEX_SIZE;
        final float phase = (float) (2.0 * Math.PI) * t / BREATH_PERIOD_S[index] + BREATH_PHASE[index];
        final float wave = (float) Math.sin(phase);
        final float breath = 1f - BREATH_DEPTH[index] * 0.5f + BREATH_DEPTH[index] * 0.5f * wave;
        final float scale = baseScale * (1f + 0.02f * wave);
        final float rot = BASE_ANGLE_DEG[index] + ROT_SPEED_DEG[index] * t;
        final float dx = bounds.left + DRIFT_X_DP[index] * density * t * speed;
        final float dy = bounds.top + DRIFT_Y_DP[index] * density * t * speed;
        matrix.reset();
        matrix.postScale(scale, scale);
        matrix.postRotate(rot);
        matrix.postTranslate(dx, dy);
        shader.setLocalMatrix(matrix);
        final int a = clampAlpha(Math.round(intensity * LAYER_ALPHA[index] * breath * (alpha / 255f) * intensityScale));
        if (a <= 0) return;
        paint.setAlpha(a);
        canvas.drawRect(bounds, paint);
    }

    private float currentSeconds() {
        if (!animationsOn) return 0f;
        return ticker != null ? seconds : secBase;
    }

    // ---------------- ticker / 生命周期 ----------------

    @Override
    public boolean setVisible(boolean visible, boolean restart) {
        boolean changed = super.setVisible(visible, restart);
        this.visible = visible;
        animationsOn = Motion.animationsEnabled(appContext);
        if (visible && animationsOn) {
            startTicker();
        } else {
            stopTicker();
        }
        if (changed) invalidateSelf();
        return changed;
    }

    @Override
    public void start() {
        animationsOn = Motion.animationsEnabled(appContext);
        if (visible && animationsOn) startTicker();
        invalidateSelf();
    }

    @Override
    public void stop() {
        stopTicker();
        invalidateSelf();
    }

    @Override
    public boolean isRunning() {
        return ticker != null;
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
                seconds = secBase + (SystemClock.uptimeMillis() - tickBaseMs) / 1000f;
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

    // ---------------- Drawable 基础 ----------------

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
        paintA.setColorFilter(colorFilter);
        paintB.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    private static int clampAlpha(int value) {
        return Math.max(0, Math.min(255, value));
    }
}
