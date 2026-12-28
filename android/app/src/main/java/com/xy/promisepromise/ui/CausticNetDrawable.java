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
 * 「水光网纹」引擎（PLAN-19 §4 / §5）：回顾页日历玻璃板内的流动水纹。
 * 纹理为连续柔和的水面波场（无碎冰裂纹）；调用 setTint(token 色) 后可转为冷调低对比「清澈水面折射」。
 *
 * 纹理生成：程序化可平铺的**多方向正弦波干涉场**——5 组整数方向的正弦波叠加成连续波场 v，
 * 再取波场等值线化为细亮水丝（pow(s,6)）叠一层大面积柔光（pow(s,2)），得到清澈流动的水面折射；
 * 低频亮度调制同样使用整数频率，保证 256×256 无缝平铺。白色 RGB + alpha，静态缓存全局只生成一次。
 *
 * 绘制：三层 BitmapShader 错速 / 错向 / 错缩放 / 慢呼吸叠加（白色两层 + 冷色一层），形成持续流动的碎冰光网。
 * draw() 只做 3 次 drawRect（调用方负责 save / clip），颜色取既有 R.color.* token（on_primary 白 + indigo 冷调混合）。
 *
 * 契约：
 *  - setIntensity(alpha 0~255) / setSpeed(倍率) / setTileDp(平铺尺寸 dp) / setAlpha / setTint(token 色)；
 *  - Animatable + setVisible 控制单 ticker（ValueAnimator 1s INFINITE Linear，仅 invalidateSelf）；
 *  - 尊重 Motion.animationsEnabled()：关闭时不启动 ticker，画静态帧（t = 0）；
 *  - drawAt(canvas, timeSec) 供父级共享外部时间轴；onDraw 路径不分配对象。
 */
public class CausticNetDrawable extends Drawable implements Animatable {

    private static final int TEX_SIZE = 256;
    /** 水纹波场：整数方向向量 + 振幅 + 相位（256 周期，可无缝平铺） */
    private static final int WAVE_COUNT = 5;
    private static final int[] WAVE_NX = { 3, 1, 5, 2, 7 };
    private static final int[] WAVE_NY = { 1, 4, -2, 7, 3 };
    private static final float[] WAVE_AMP = { 1f, 0.74f, 0.56f, 0.40f, 0.28f };
    private static final float[] WAVE_PHASE = { 0f, 1.73f, 3.11f, 0.62f, 2.34f };
    private static final int DEFAULT_INTENSITY = 160;
    private static final float DEFAULT_TILE_DP = 150f;

    // 三层错速 / 错向 / 错角 / 错缩放 + 慢呼吸
    private static final float[] BASE_ANGLE_DEG = { 0f, 41f, 83f };
    private static final float[] ROT_SPEED_DEG = { 0.55f, -0.85f, 0.32f };
    private static final float[] TILE_SCALE = { 1f, 1.46f, 2.12f };
    private static final float[] DRIFT_X_DP = { 3.2f, -4.4f, 1.7f };
    private static final float[] DRIFT_Y_DP = { 1.3f, 2.7f, -3.2f };
    private static final float[] BREATH_PERIOD_S = { 6.4f, 8.2f, 10.6f };
    private static final float[] BREATH_DEPTH = { 0.12f, 0.10f, 0.08f };
    private static final float[] LAYER_ALPHA = { 1f, 0.70f, 0.46f };

    /** 256 白色碎冰网纹（静态缓存，所有实例共享；只生成一次） */
    private static Bitmap sharedTexture;

    private final Context appContext;
    private final float density;
    private final Paint paintA = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint paintB = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint paintC = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final BitmapShader shaderA;
    private final BitmapShader shaderB;
    private final BitmapShader shaderC;
    private final Matrix matrixA = new Matrix();
    private final Matrix matrixB = new Matrix();
    private final Matrix matrixC = new Matrix();
    private final int[] layerColor = new int[3];

    /** 线条基色（setTint 可换；未设置时为默认白色系） */
    private int baseTint;
    /** 是否已由外部指定染色 */
    private boolean tintCustom;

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

    public CausticNetDrawable(Context context) {
        appContext = context.getApplicationContext();
        density = context.getResources().getDisplayMetrics().density;
        animationsOn = Motion.animationsEnabled(appContext);
        Bitmap texture = ensureTexture();
        shaderA = new BitmapShader(texture, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        shaderB = new BitmapShader(texture, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        shaderC = new BitmapShader(texture, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        paintA.setShader(shaderA);
        paintB.setShader(shaderB);
        paintC.setShader(shaderC);
        int white = ContextCompat.getColor(context, R.color.on_primary);
        int indigo = ContextCompat.getColor(context, R.color.indigo);
        baseTint = white;
        layerColor[0] = white;
        layerColor[1] = white;
        layerColor[2] = blend(white, indigo, 0.45f);
        applyLayerColor(0);
        applyLayerColor(1);
        applyLayerColor(2);
    }

    /**
     * 替换线条色相（保留纹理 alpha）：取既有 R.color.* token 色，不引入硬编码色值。
     * 三层依次为：基色 / 基色提亮（近白碎光）/ 基色偏冷（深一档水纹）。
     */
    public void setTint(int color) {
        int opaque = color | 0xFF000000;
        if (tintCustom && baseTint == opaque) return;
        tintCustom = true;
        baseTint = opaque;
        int white = ContextCompat.getColor(appContext, R.color.on_primary);
        int indigo = ContextCompat.getColor(appContext, R.color.indigo);
        layerColor[0] = opaque;
        layerColor[1] = blend(opaque, white, 0.62f);
        layerColor[2] = blend(opaque, indigo, 0.42f);
        applyLayerColor(0);
        applyLayerColor(1);
        applyLayerColor(2);
        invalidateSelf();
    }

    public int getTint() {
        return baseTint;
    }

    /** 生成（或取缓存）256×256 可平铺碎冰网纹：周期 Voronoi 胞界亮丝（白色 + alpha）。 */
    private static synchronized Bitmap ensureTexture() {
        if (sharedTexture != null) return sharedTexture;
        final int size = TEX_SIZE;
        final double k = 2.0 * Math.PI / size;
        final int[] pixels = new int[size * size];
        for (int y = 0; y < size; y++) {
            final double py = y + 0.5;
            for (int x = 0; x < size; x++) {
                final double px = x + 0.5;
                // 多方向正弦波干涉：连续柔和的水面波场（无硬边裂纹）
                double v = 0.0;
                for (int i = 0; i < WAVE_COUNT; i++) {
                    v += WAVE_AMP[i] * Math.sin(k * (WAVE_NX[i] * px + WAVE_NY[i] * py) + WAVE_PHASE[i]);
                }
                // 波场等值线化为细亮水丝 + 大面积柔光（清澈水面的折射感）
                final double s = 0.5 + 0.5 * Math.sin(2.0 * Math.PI * v * 0.62);
                final double filament = Math.pow(s, 6.0);
                final double soft = Math.pow(s, 2.0);
                double value = filament * 0.78 + soft * 0.22;
                // 低频亮度调制（整数频率，保证平铺无缝）
                final double mod = 0.78 + 0.22 * Math.sin(k * (2.0 * px - 3.0 * py) + 1.25);
                value *= mod;
                int a = (int) Math.round(Math.max(0.0, Math.min(1.0, value)) * 255.0);
                pixels[y * size + x] = Color.argb(a, 255, 255, 255);
            }
        }
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size);
        sharedTexture = bitmap;
        return bitmap;
    }

    private void applyLayerColor(int index) {
        PorterDuffColorFilter filter = new PorterDuffColorFilter(layerColor[index], PorterDuff.Mode.SRC_IN);
        switch (index) {
            case 0:
                paintA.setColorFilter(filter);
                break;
            case 1:
                paintB.setColorFilter(filter);
                break;
            default:
                paintC.setColorFilter(filter);
                break;
        }
    }

    // ---------------- 参数 ----------------

    /** 峰值 alpha（0~255）；0 时完全不画。 */
    public void setIntensity(int value) {
        int next = clampAlpha(value);
        if (intensity == next) return;
        intensity = next;
        invalidateSelf();
    }

    public int getIntensity() {
        return intensity;
    }

    /** 漂移倍率（0~4，默认 1）。 */
    public void setSpeed(float value) {
        float next = Math.max(0f, Math.min(4f, value));
        if (speed == next) return;
        speed = next;
        invalidateSelf();
    }

    /** 平铺尺寸（dp，40~640，默认 150）；越大网纹越疏。 */
    public void setTileDp(float dp) {
        float next = Math.max(40f, Math.min(640f, dp));
        if (tileDp == next) return;
        tileDp = next;
        invalidateSelf();
    }

    /** 当前时间轴（秒）；父级可读取用于共享动效。 */
    public float getTimeSec() {
        if (!animationsOn) return 0f;
        return ticker != null ? seconds : secBase;
    }

    // ---------------- 绘制 ----------------

    @Override
    public void draw(@NonNull Canvas canvas) {
        drawAt(canvas, getTimeSec());
    }

    /** 使用外部时间轴绘制（调用方负责 save / clip 与 setBounds）。 */
    public void drawAt(Canvas canvas, float timeSec) {
        Rect bounds = getBounds();
        if (bounds.isEmpty() || intensity <= 0 || alpha <= 0) return;
        drawLayer(canvas, bounds, 0, paintA, shaderA, matrixA, timeSec);
        drawLayer(canvas, bounds, 1, paintB, shaderB, matrixB, timeSec);
        drawLayer(canvas, bounds, 2, paintC, shaderC, matrixC, timeSec);
    }

    private void drawLayer(Canvas canvas, Rect bounds, int index, Paint paint,
                           BitmapShader shader, Matrix matrix, float t) {
        final float tilePx = tileDp * density * TILE_SCALE[index];
        final float baseScale = tilePx / TEX_SIZE;
        final float phase = (float) (2.0 * Math.PI) * t / BREATH_PERIOD_S[index] + index * 1.7f;
        final float wave = (float) Math.sin(phase);
        final float breath = 1f - BREATH_DEPTH[index] * 0.5f + BREATH_DEPTH[index] * 0.5f * wave;
        final float scale = baseScale * (1f + 0.025f * wave);
        final float rot = BASE_ANGLE_DEG[index] + ROT_SPEED_DEG[index] * t * speed;
        final float dx = bounds.left + DRIFT_X_DP[index] * density * t * speed;
        final float dy = bounds.top + DRIFT_Y_DP[index] * density * t * speed;
        matrix.reset();
        matrix.postScale(scale, scale);
        matrix.postRotate(rot);
        matrix.postTranslate(dx, dy);
        shader.setLocalMatrix(matrix);
        final int a = clampAlpha(Math.round(intensity * LAYER_ALPHA[index] * breath * (alpha / 255f)));
        if (a <= 0) return;
        paint.setAlpha(a);
        canvas.drawRect(bounds, paint);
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
        paintC.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    private static int clampAlpha(int value) {
        return Math.max(0, Math.min(255, value));
    }

    /** 两个 token 色通道线性混合（ratio 0 = a，1 = b），均带不透明 alpha。 */
    private static int blend(int a, int b, float ratio) {
        float t = Math.max(0f, Math.min(1f, ratio));
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = Math.round(Color.blue(b) - (Color.blue(b) - Color.blue(a)) * t);
        return Color.argb(255, r, g, bl);
    }
}
