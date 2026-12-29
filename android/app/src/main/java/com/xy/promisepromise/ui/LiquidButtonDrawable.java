package com.xy.promisepromise.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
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
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 计时页主按钮的珊瑚渐变玻璃胶囊（设计稿 §2.4「珊瑚渐变玻璃胶囊，柔和外发光」自绘可动画 Drawable）。
 *
 * 与上一版「液态玻璃按钮 2.0」的差别（设计稿要求「柔和光泽、去掉厚重感」）：
 *  - 去掉厚底侧壁（lip）与厚重镜面高光，正面改为一块通透的珊瑚渐变玻璃；
 *  - 渐变沿对角线由浅珊瑚过渡到珊瑚深色，不再是上亮下暗的塑料球面；
 *  - 顶部只留一道柔和的内侧高光（不再是强镜面椭圆），外缘一圈 1dp 半透明白亮边；
 *  - 外发光改为三层柔和圆角光晕（不再多层叠加高对比描边）；
 *  - 内部液带 / 气泡 / 果肉涌动整体移除，只保留一条极淡的周期扫光与按压指尖内发光。
 *
 * 绘制顺序：外发光 → 正面渐变 → 顶部柔光 → 亮边 → 周期扫光 → 按压指尖光。
 *
 * 动效控制：实现 {@link Animatable} + {@link #setVisible} 控制单一 ticker（仅 invalidateSelf，时间相位用机时计算）；
 * 尊重 {@link Motion#animationsEnabled(Context)}，关闭时不启动 ticker 并绘制静态终态；
 * {@link #stop()} / {@link #setVisible(boolean, boolean)} 停 ticker；setFlowBoost(1.3) 运行中略快。
 *
 * 颜色全部来自 R.color.* 既有 token + alpha 派生（无硬编码色值、无新增 color token）；
 * Paint / Shader / Path / RectF / Matrix 全部字段复用，onDraw 不分配对象。
 */
public class LiquidButtonDrawable extends Drawable implements Animatable {

    /** 番茄玻璃（空闲 / 暂停中 / 无当前任务）：tomato → tomato_dark，白字 */
    public static final int STYLE_TOMATO = 0;
    /** 深蓝玻璃（运行中「暂停任务」）：deep → deep_2，白字，与番茄环形成对比 */
    public static final int STYLE_DEEP = 1;
    /** 中性玻璃（备用）：glass_fill → card，ink 字 */
    public static final int STYLE_NEUTRAL = 2;

    /** 视图内留白：顶部 3dp / 左右 5dp / 底部 7dp（正面胶囊高约 64dp、圆角 ≈ 32dp） */
    private static final float INSET_X_DP = 5f;
    private static final float INSET_TOP_DP = 3f;
    private static final float INSET_BOTTOM_DP = 7f;
    private static final float RADIUS_DP = 32f;

    private static final long TICKER_FRAME_MS = 8000L;
    private static final long PRESS_IN_MS = 130L;
    private static final long PRESS_OUT_MS = 380L;
    private static final long HOTSPOT_FADE_MS = 260L;
    private static final float HOTSPOT_RADIUS_FACTOR = 1.4f;
    private static final int HOTSPOT_ALPHA = 80;

    /** 外发光：三层柔和圆角光晕（由大到小，α 递增形成柔边；运行中 2.8s 呼吸） */
    private static final int GLOW_STEPS = 3;
    private static final float[] GLOW_EXPAND_DP = { 5f, 3f, 1.5f };
    private static final int[] GLOW_ALPHA = { 16, 26, 38 };
    private static final float GLOW_BREATH_PERIOD_S = 2.8f;
    private static final float GLOW_BREATH_AMP = 0.18f;

    /** 顶部柔光带厚度（按胶囊高的比例）与峰值 α */
    private static final float SHEEN_FRAC = 0.46f;
    private static final int SHEEN_ALPHA = 104;
    /** 亮边 α */
    private static final int RIM_ALPHA = 150;
    /** 周期斜向扫光 */
    private static final float SWEEP_PERIOD_S = 6.8f;
    private static final float SWEEP_DURATION_S = 0.6f;
    private static final float SWEEP_DELAY_S = 2.4f;
    private static final float SWEEP_BAND_FRAC = 0.34f;
    private static final int SWEEP_ALPHA = 46;
    /** 紧急态（运行且剩 ≤10s）外发光快脉冲周期（秒） */
    private static final float URGENT_PERIOD_S = 0.8f;

    private final Context appContext;
    private final float density;

    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sweepPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hotspotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path sweepPath = new Path();
    private final RectF capRect = new RectF();
    private final RectF glowRect = new RectF();
    private final RectF tmpRect = new RectF();
    private final Matrix sweepMatrix = new Matrix();

    private LinearGradient baseShader;
    private LinearGradient sheenShader;
    private LinearGradient rimShader;

    private float capRadius;
    private boolean geometryReady;

    private int style = STYLE_TOMATO;
    private int colorStart;
    private int colorEnd;
    private int colorGlow;
    private int colorRim;
    private int colorMilk;
    private int colorShadow;
    private int colorText;

    private int alpha = 255;
    private float flowBoost = 1f;
    private boolean urgent;

    private boolean visible;
    private boolean animationsOn = true;
    private long startMs;
    private ValueAnimator ticker;

    /** 按压（ticker 驱动）：pressed 目标 1 / 0，按下 Decelerate、松开弹性回位 */
    private boolean pressed;
    private float pressFrom;
    private float pressTarget;
    private long pressStartMs;
    private long pressDurationMs = PRESS_IN_MS;
    private boolean pressSpring;
    /** 指尖内发光：按下升到 1，松开 260ms 淡出到 0 */
    private float glowFrom;
    private float glowTarget;
    private long glowStartMs;
    private long glowDurationMs = HOTSPOT_FADE_MS;
    private float hotspotX;
    private float hotspotY;
    private boolean hotspotValid;

    public LiquidButtonDrawable(Context context) {
        appContext = context.getApplicationContext();
        density = context.getResources().getDisplayMetrics().density;
        glowPaint.setStyle(Paint.Style.FILL);
        basePaint.setStyle(Paint.Style.FILL);
        sheenPaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(dp(1f));
        sweepPaint.setStyle(Paint.Style.FILL);
        hotspotPaint.setStyle(Paint.Style.FILL);
        pressPaint.setStyle(Paint.Style.FILL);
        loadPalette();
    }

    private void loadPalette() {
        Context ctx = appContext;
        int coralSoft = ContextCompat.getColor(ctx, R.color.coral_soft);
        int coralPeach = ContextCompat.getColor(ctx, R.color.coral_peach);
        int deep = ContextCompat.getColor(ctx, R.color.deep);
        int deep2 = ContextCompat.getColor(ctx, R.color.deep_2);
        int glassFill = ContextCompat.getColor(ctx, R.color.glass_fill);
        int card = ContextCompat.getColor(ctx, R.color.card);
        int onPrimary = ContextCompat.getColor(ctx, R.color.on_primary);
        int ink = ContextCompat.getColor(ctx, R.color.ink);
        int milk = ContextCompat.getColor(ctx, R.color.glass_hi);
        int shadow = ContextCompat.getColor(ctx, R.color.glass_shadow_warm);
        colorMilk = milk;
        colorShadow = shadow;
        switch (style) {
            case STYLE_DEEP:
                colorStart = deep;
                colorEnd = deep2;
                colorGlow = deep;
                colorRim = milk;
                colorText = onPrimary;
                break;
            case STYLE_NEUTRAL:
                colorStart = glassFill;
                colorEnd = card;
                colorGlow = shadow;
                colorRim = milk;
                colorText = ink;
                break;
            default:
                // 柔和珊瑚 → 浅桃：主按钮不再是饱和红，整体更接近参考图的浅色玻璃胶囊
                colorStart = coralSoft;
                colorEnd = coralPeach;
                colorGlow = coralSoft;
                colorRim = milk;
                colorText = onPrimary;
                break;
        }
    }

    /** 切换玻璃风格；返回 true 表示风格发生变化。 */
    public boolean setStyle(int style) {
        if (style == this.style) return false;
        this.style = style;
        loadPalette();
        buildShaders();
        invalidateSelf();
        return true;
    }

    public int getStyle() {
        return style;
    }

    /** 与该风格配套的文字色（白字或墨字）。 */
    public int getTextColor() {
        return colorText;
    }

    /** 运行中让内部流动略快（当前实现保留接缝，内部流动已移除，仅影响扫光节奏）。 */
    public void setFlowBoost(float boost) {
        flowBoost = boost;
    }

    /** 紧急态：外发光快脉冲。 */
    public void setUrgent(boolean urgent) {
        if (this.urgent == urgent) return;
        this.urgent = urgent;
        invalidateSelf();
    }

    /** 轻脉冲（状态切换时的柔和呼吸）。 */
    public void pulse() {
        // 轻脉冲已合并进外发光的呼吸节奏，此处保留接缝不再单独起动画器。
    }

    /** 状态切换时的涌动（当前实现保留接缝）。 */
    public void burst() {
        // 涌动动效已随厚底与液带一起移除，此处保留接缝。
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        int w = bounds.width();
        int h = bounds.height();
        if (w <= 0 || h <= 0) {
            geometryReady = false;
            return;
        }
        capRect.set(bounds.left + dp(INSET_X_DP), bounds.top + dp(INSET_TOP_DP),
                bounds.right - dp(INSET_X_DP), bounds.bottom - dp(INSET_BOTTOM_DP));
        capRadius = Math.min(dp(RADIUS_DP), capRect.height() / 2f);
        geometryReady = true;
        buildShaders();
    }

    private void buildShaders() {
        if (!geometryReady) return;
        // 正面渐变：左上柔和珊瑚 → 右下浅桃（对角线）。末端只到两色之间的中间色，
        // 避免整颗按钮下沿压出一条深色厚边（设计稿 §2.4「柔和光泽、去掉厚重感」）。
        baseShader = new LinearGradient(capRect.left, capRect.top,
                capRect.right, capRect.top + capRect.height() * 0.6f,
                new int[]{ withAlpha(colorStart, 240), colorStart, mixColor(colorStart, colorEnd, 0.28f) },
                new float[]{ 0f, 0.40f, 1f }, Shader.TileMode.CLAMP);
        // 顶部柔光：自上而下快速淡出。渐变用单位坐标（0→1）定义，
        // 实际高度由绘制时的局部矩阵拉伸，避免渐变被二次放大成一条硬边。
        sheenShader = new LinearGradient(0f, 0f, 0f, 1f,
                new int[]{ withAlpha(colorMilk, SHEEN_ALPHA), withAlpha(colorMilk, 26),
                        withAlpha(colorMilk, 0) },
                new float[]{ 0f, 0.45f, 1f }, Shader.TileMode.CLAMP);
        // 亮边：上沿更亮、下沿略收
        rimShader = new LinearGradient(0f, capRect.top, 0f, capRect.bottom,
                new int[]{ withAlpha(colorRim, RIM_ALPHA), withAlpha(colorRim, RIM_ALPHA * 55 / 100) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (!geometryReady) return;
        final float seconds = (ticker != null) ? (SystemClock.uptimeMillis() - startMs) / 1000f : 0f;
        final float alphaScale = alpha / 255f;
        final float press = pressed ? pressProgress(seconds) : 0f;

        // 1) 外发光：三层柔和圆角光晕
        float breathe = 0.5f + 0.5f * (float) Math.sin(2.0 * Math.PI * (seconds / GLOW_BREATH_PERIOD_S));
        float glowAmp = 1f + GLOW_BREATH_AMP * breathe;
        if (urgent) {
            glowAmp = 1f + 0.5f * (0.5f + 0.5f * (float) Math.sin(2.0 * Math.PI * (seconds / URGENT_PERIOD_S)));
        }
        for (int i = GLOW_STEPS - 1; i >= 0; i--) {
            float ex = dp(GLOW_EXPAND_DP[i]) * glowAmp;
            glowRect.set(capRect.left - ex, capRect.top - ex, capRect.right + ex, capRect.bottom + ex);
            glowPaint.setColor(withAlpha(colorGlow,
                    Math.round(GLOW_ALPHA[i] * alphaScale * (1f - press * 0.4f))));
            canvas.drawRoundRect(glowRect, capRadius + ex, capRadius + ex, glowPaint);
        }

        // 2) 正面：珊瑚渐变玻璃
        basePaint.setShader(baseShader);
        basePaint.setAlpha(Math.round(255f * alphaScale * (1f - press * 0.10f)));
        canvas.drawRoundRect(capRect, capRadius, capRadius, basePaint);
        basePaint.setShader(null);

        // 3) 顶部柔光：裁剪在胶囊轮廓内再画。
        // 直接用胶囊半径走 drawRoundRect 会被系统把半径夹到高光带高度的一半，
        // 在胶囊圆角之外露出一条矩形白带。
        float sheenH = Math.max(1f, capRect.height() * SHEEN_FRAC);
        sweepMatrix.reset();
        sweepMatrix.setScale(1f, sheenH);
        sweepMatrix.postTranslate(capRect.left, capRect.top);
        sheenShader.setLocalMatrix(sweepMatrix);
        sheenPaint.setShader(sheenShader);
        sheenPaint.setAlpha(Math.round(255f * alphaScale));
        canvas.save();
        canvas.clipPath(capPath());
        tmpRect.set(capRect.left, capRect.top, capRect.right, capRect.top + sheenH);
        canvas.drawRect(tmpRect, sheenPaint);
        canvas.restore();
        sheenPaint.setShader(null);

        // 4) 亮边：1dp 半透明白
        rimPaint.setShader(rimShader);
        rimPaint.setAlpha(Math.round(255f * alphaScale));
        tmpRect.set(capRect.left + dp(0.5f), capRect.top + dp(0.5f),
                capRect.right - dp(0.5f), capRect.bottom - dp(0.5f));
        canvas.drawRoundRect(tmpRect, capRadius - dp(0.5f), capRadius - dp(0.5f), rimPaint);
        rimPaint.setShader(null);

        // 5) 周期斜向扫光：一条极淡的斜带缓慢扫过
        float sweepPhase = ((seconds - SWEEP_DELAY_S) / SWEEP_PERIOD_S) % 1f;
        if (sweepPhase >= 0f && sweepPhase < SWEEP_DURATION_S / SWEEP_PERIOD_S) {
            float p = sweepPhase / (SWEEP_DURATION_S / SWEEP_PERIOD_S);
            float bandW = capRect.width() * SWEEP_BAND_FRAC;
            float travel = capRect.width() + bandW * 2f;
            float x = capRect.left - bandW + travel * p;
            sweepPath.reset();
            sweepPath.moveTo(x, capRect.bottom);
            sweepPath.lineTo(x + bandW, capRect.bottom);
            sweepPath.lineTo(x + bandW + capRect.height() * 0.9f, capRect.top);
            sweepPath.lineTo(x + capRect.height() * 0.9f, capRect.top);
            sweepPath.close();
            sweepPaint.setColor(withAlpha(colorMilk, Math.round(SWEEP_ALPHA * alphaScale)));
            canvas.save();
            canvas.clipPath(capPath());
            canvas.drawPath(sweepPath, sweepPaint);
            canvas.restore();
        }

        // 6) 按压指尖内发光
        float hot = hotspotProgress(seconds);
        if (hot > 0.01f && hotspotValid) {
            canvas.save();
            canvas.translate(hotspotX, hotspotY);
            hotspotPaint.setColor(withAlpha(colorMilk, Math.round(HOTSPOT_ALPHA * hot * alphaScale)));
            canvas.drawCircle(0f, 0f, capRect.height() * HOTSPOT_RADIUS_FACTOR, hotspotPaint);
            canvas.restore();
        }
    }

    /** 胶囊路径（裁扫光用）：每帧重建 Path 代价可接受，但为遵守「onDraw 不分配对象」这里复用字段。 */
    private Path capPath() {
        capPathObj.reset();
        capPathObj.addRoundRect(capRect, capRadius, capRadius, Path.Direction.CW);
        return capPathObj;
    }

    private final Path capPathObj = new Path();

    /** 按压进度（0~1）。 */
    private float pressProgress(float seconds) {
        if (pressTarget <= 0f) return 0f;
        long elapsed = SystemClock.uptimeMillis() - pressStartMs;
        if (elapsed >= pressDurationMs) return pressTarget;
        float t = elapsed / (float) pressDurationMs;
        if (pressSpring) {
            float v = pressFrom + (pressTarget - pressFrom) * (1f - (float) Math.pow(1f - t, 3f));
            return v;
        }
        return pressFrom + (pressTarget - pressFrom) * (1f - (float) Math.pow(1f - t, 2f));
    }

    /** 指尖光进度（0~1）。 */
    private float hotspotProgress(float seconds) {
        if (glowTarget <= 0f) return 0f;
        long elapsed = SystemClock.uptimeMillis() - glowStartMs;
        if (elapsed >= glowDurationMs) return glowTarget;
        float t = elapsed / (float) glowDurationMs;
        return glowFrom + (glowTarget - glowFrom) * t;
    }

    @Override
    public boolean onStateChange(int[] state) {
        boolean nowPressed = false;
        for (int s : state) {
            if (s == android.R.attr.state_pressed) {
                nowPressed = true;
                break;
            }
        }
        if (nowPressed == pressed) return false;
        pressed = nowPressed;
        pressFrom = nowPressed ? 0f : 1f;
        pressTarget = nowPressed ? 1f : 0f;
        pressDurationMs = nowPressed ? PRESS_IN_MS : PRESS_OUT_MS;
        pressSpring = !nowPressed;
        pressStartMs = SystemClock.uptimeMillis();
        glowFrom = nowPressed ? 0f : 1f;
        glowTarget = nowPressed ? 1f : 0f;
        glowDurationMs = HOTSPOT_FADE_MS;
        glowStartMs = SystemClock.uptimeMillis();
        invalidateSelf();
        return true;
    }

    @Override
    public void setHotspot(float x, float y) {
        hotspotX = x;
        hotspotY = y;
        hotspotValid = true;
    }

    // ---------------- 动画控制 ----------------

    @Override
    public void start() {
        if (!animationsOn) return;
        if (ticker == null) {
            startMs = SystemClock.uptimeMillis();
            ticker = new ValueAnimator();
            ticker.setFloatValues(0f, 1f);
            ticker.setDuration(TICKER_FRAME_MS);
            ticker.setRepeatCount(ValueAnimator.INFINITE);
            ticker.setRepeatMode(ValueAnimator.RESTART);
            ticker.setInterpolator(new LinearInterpolator());
            ticker.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    invalidateSelf();
                }
            });
            ticker.start();
        }
    }

    @Override
    public void stop() {
        if (ticker != null) {
            ticker.cancel();
            ticker = null;
        }
    }

    @Override
    public boolean isRunning() {
        return ticker != null && ticker.isRunning();
    }

    @Override
    public boolean setVisible(boolean visible, boolean restart) {
        boolean changed = super.setVisible(visible, restart);
        animationsOn = Motion.animationsEnabled(appContext);
        if (visible && animationsOn) {
            start();
        } else {
            stop();
        }
        if (changed) invalidateSelf();
        return changed;
    }

    @Override
    public void setAlpha(int alpha) {
        this.alpha = alpha;
        invalidateSelf();
    }

    @Override
    public int getAlpha() {
        return alpha;
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        // 本 Drawable 不支持色彩滤镜，忽略。
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    private float dp(float value) {
        return value * density;
    }

    private static int withAlpha(int color, int alpha) {
        int a = alpha < 0 ? 0 : (alpha > 255 ? 255 : alpha);
        return (color & 0x00FFFFFF) | (a << 24);
    }

    /** 两色线性插值（不透明色之间）：f = 0 取 from，f = 1 取 to。 */
    private static int mixColor(int from, int to, float f) {
        float t = f < 0f ? 0f : (f > 1f ? 1f : f);
        int r = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * t);
        int g = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * t);
        int b = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t);
        return Color.rgb(r, g, b);
    }
}
