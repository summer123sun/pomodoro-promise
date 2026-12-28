package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.animation.Interpolator;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 底栏选中指示器「玻璃圆珠」（PLAN-19 §4.4）。
 *
 * 上一版是超宽圆角矩形滑块（宽度 = item 宽 - 12dp），在通栏底栏里读起来是一个"方框"，
 * 与用户「不要方框，单独一个导航栏就够了」的要求冲突。本版改为**正圆**玻璃珠：
 * 直径 52dp，由 MainActivity 定位到选中项图标中心，随选中项滑动。
 *
 * 层次（由后到前）：呼吸柔光外晕（tomato 极低 α）→ 2 层落影 → 圆形玻璃珠本体
 * （半透明乳白玻璃 + 顶部高光 + 底部内阴影 / 内反射 + 左上镜面高光）→ 亮边（on_primary）
 * → burst 液滴涟漪（两圈扩散环 + 前缘径向光晕）。
 *
 * burst(direction)：切换 Tab 时由 MainActivity 调用——圆珠内部按 scaleY 0.94→1 弹簧回弹做
 * 方向性轻挤压，同时放出约 420ms 的涟漪与光晕；静息时呼吸柔光。
 * setVisible / stop 清理 ticker；Motion.animationsEnabled() 关闭时静态终态。
 * onDraw 不分配对象；颜色全部取 R.color.* 既有 token + alpha 派生，无硬编码色值。
 */
public class NavIndicatorDrawable extends Drawable {

    private static final float BURST_TOTAL_MS = 420f;
    private static final float BREATH_PERIOD_S = 2.8f;

    private final Context appContext;
    private final float density;
    private final int colorCard;
    private final int colorOnPrimary;
    private final int colorInk;
    private final int colorTomato;

    private final Interpolator springInterp;

    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ripplePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint burstPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path facePath = new Path();
    private final RectF boundsRect = new RectF();
    private final RectF contentRect = new RectF();
    private final Matrix unitMatrix = new Matrix();

    private final RadialGradient specShader;
    private final RadialGradient burstGlowShader;
    private LinearGradient fillShader;
    private LinearGradient glossShader;
    private LinearGradient innerShadowShader;
    private LinearGradient rimShader;

    private float radiusPx;
    private boolean dirty = true;
    private boolean shadersReady;
    private int alpha = 255;

    private boolean animationsOn;
    private boolean visible;
    private ValueAnimator ticker;
    private long tickBaseMs;
    private float seconds;
    private float secBase;

    private boolean burstActive;
    private long burstStartMs;
    private int burstDir = 1;

    public NavIndicatorDrawable(Context context) {
        appContext = context.getApplicationContext();
        density = context.getResources().getDisplayMetrics().density;
        animationsOn = Motion.animationsEnabled(appContext);
        colorCard = ContextCompat.getColor(context, R.color.card);
        colorOnPrimary = ContextCompat.getColor(context, R.color.on_primary);
        colorInk = ContextCompat.getColor(context, R.color.ink);
        colorTomato = ContextCompat.getColor(context, R.color.tomato);
        springInterp = Motion.springInterpolator();
        shadowPaint.setStyle(Paint.Style.FILL);
        fillPaint.setStyle(Paint.Style.FILL);
        glossPaint.setStyle(Paint.Style.FILL);
        specPaint.setStyle(Paint.Style.FILL);
        innerPaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeJoin(Paint.Join.ROUND);
        rimPaint.setStrokeCap(Paint.Cap.ROUND);
        haloPaint.setStyle(Paint.Style.STROKE);
        ripplePaint.setStyle(Paint.Style.STROKE);
        ripplePaint.setStrokeCap(Paint.Cap.ROUND);
        burstPaint.setStyle(Paint.Style.FILL);
        specShader = new RadialGradient(0f, 0f, 1f,
                new int[]{ withAlpha(colorOnPrimary, 240), withAlpha(colorOnPrimary, 100), withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.55f, 1f }, Shader.TileMode.CLAMP);
        burstGlowShader = new RadialGradient(0f, 0f, 1f,
                new int[]{ withAlpha(colorTomato, 150), withAlpha(colorTomato, 40), withAlpha(colorTomato, 0) },
                new float[]{ 0f, 0.45f, 1f }, Shader.TileMode.CLAMP);
    }

    /** 切换 Tab 时触发：direction > 0 向右 / < 0 向左（液滴涟漪 + 方向性轻挤压，约 420ms）。 */
    public void burst(int direction) {
        burstDir = direction >= 0 ? 1 : -1;
        animationsOn = Motion.animationsEnabled(appContext);
        if (!visible || !animationsOn) {
            burstActive = false;
            invalidateSelf();
            return;
        }
        burstActive = true;
        burstStartMs = SystemClock.uptimeMillis();
        startTicker();
        invalidateSelf();
    }

    // ---------------- 几何 / Shader 重建（仅 bounds 变化时） ----------------

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        dirty = true;
    }

    private void rebuild() {
        dirty = false;
        Rect b = getBounds();
        if (b == null || b.isEmpty()) {
            shadersReady = false;
            return;
        }
        boundsRect.set(b);
        float w = boundsRect.width();
        float h = boundsRect.height();
        // 正圆：半径取短边一半，留极小边距给外晕 / 落影
        float inset = Math.min(dp(1.2f), Math.min(w, h) * 0.06f);
        float r = Math.max(1f, Math.min(w, h) / 2f - inset);
        float cx = boundsRect.centerX();
        float cy = boundsRect.centerY();
        contentRect.set(cx - r, cy - r, cx + r, cy + r);
        radiusPx = r;
        int fillTop = blend(colorCard, colorOnPrimary, 0.55f);
        int fillMid = colorCard;
        int fillBottom = blend(colorCard, colorTomato, 0.10f);
        fillShader = new LinearGradient(contentRect.left, contentRect.top,
                contentRect.left, contentRect.bottom,
                new int[]{ withAlpha(fillTop, 246), withAlpha(fillMid, 234), withAlpha(fillBottom, 218) },
                new float[]{ 0f, 0.46f, 1f }, Shader.TileMode.CLAMP);
        glossShader = new LinearGradient(contentRect.left, contentRect.top,
                contentRect.left, contentRect.top + contentRect.height() * 0.55f,
                new int[]{ withAlpha(colorOnPrimary, 150), withAlpha(colorOnPrimary, 48), withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.44f, 1f }, Shader.TileMode.CLAMP);
        float innerBand = contentRect.height() * 0.26f;
        innerShadowShader = new LinearGradient(0f, contentRect.bottom - innerBand, 0f, contentRect.bottom,
                new int[]{ withAlpha(colorInk, 0), withAlpha(colorInk, 30) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        rimShader = new LinearGradient(contentRect.left, contentRect.top, contentRect.right, contentRect.bottom,
                new int[]{ withAlpha(colorOnPrimary, 255), withAlpha(colorOnPrimary, 150), withAlpha(colorOnPrimary, 216) },
                new float[]{ 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
        shadersReady = true;
    }

    // ---------------- 绘制 ----------------

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (dirty) rebuild();
        if (!shadersReady || alpha <= 0) return;
        final float aScale = alpha / 255f;
        final float cx = contentRect.centerX();
        final float cy = contentRect.centerY();
        final float r = radiusPx;
        final float t = timeNow();
        final float breath = 0.5f + 0.5f * (float) Math.sin((float) (2.0 * Math.PI) * t / BREATH_PERIOD_S);

        float burstP = 0f;
        if (burstActive) {
            if (!animationsOn) {
                burstActive = false;
            } else {
                long elapsed = SystemClock.uptimeMillis() - burstStartMs;
                if (elapsed >= BURST_TOTAL_MS) {
                    burstActive = false;
                } else {
                    burstP = elapsed / BURST_TOTAL_MS;
                }
            }
        }
        final float burstFade = burstActive ? (1f - burstP) : 0f;
        float squeeze = 1f;
        if (burstActive) {
            float sp = springInterp.getInterpolation(burstP);
            squeeze = 0.94f + 0.06f * sp;
            if (squeeze < 0.93f) squeeze = 0.93f;
            if (squeeze > 1.02f) squeeze = 1.02f;
        }

        // 1) 呼吸柔光外晕（静息轻微呼吸；burst 时增强）
        float haloAlpha = (12f + 13f * breath + 70f * burstFade * burstFade) * aScale;
        haloPaint.setColor(withAlpha(colorTomato, clampAlpha(Math.round(haloAlpha))));
        haloPaint.setStrokeWidth(dp(1.6f + 1.3f * burstFade));
        canvas.drawCircle(cx, cy, r + dp(0.9f), haloPaint);

        // 2) 落影（2 层柔影，向下偏移）
        for (int i = 0; i < 2; i++) {
            float rr = r + dp(0.6f + i * 0.9f);
            shadowPaint.setColor(withAlpha(colorInk, clampAlpha(Math.round((24f - i * 10f) * aScale))));
            canvas.drawCircle(cx, cy + dp(1.4f + i * 1.2f), rr, shadowPaint);
        }

        // 3) 圆珠本体（burst 时按内部 squeeze 纵向挤压回弹）
        canvas.save();
        if (burstActive) {
            canvas.scale(1f, squeeze, cx, cy);
        }
        facePath.reset();
        facePath.addCircle(cx, cy, r, Path.Direction.CW);
        fillPaint.setShader(fillShader);
        fillPaint.setAlpha(alpha);
        canvas.drawPath(facePath, fillPaint);
        fillPaint.setShader(null);

        canvas.save();
        canvas.clipPath(facePath);

        // burst 前缘径向液滴光晕（裁在圆珠内）
        if (burstActive && burstFade > 0f) {
            float gr = r * 1.6f;
            float gx = cx + burstDir * r * 0.20f;
            unitMatrix.reset();
            unitMatrix.setScale(gr, gr);
            unitMatrix.postTranslate(gx, cy);
            burstGlowShader.setLocalMatrix(unitMatrix);
            burstPaint.setShader(burstGlowShader);
            burstPaint.setAlpha(clampAlpha(Math.round(120f * burstFade * burstFade * aScale)));
            canvas.drawCircle(gx, cy, gr, burstPaint);
            burstPaint.setShader(null);
        }

        glossPaint.setShader(glossShader);
        glossPaint.setAlpha(alpha);
        canvas.drawRect(contentRect.left, contentRect.top, contentRect.right,
                contentRect.top + contentRect.height() * 0.55f, glossPaint);

        canvas.save();
        canvas.translate(contentRect.left + r * 0.32f, contentRect.top + r * 0.26f);
        canvas.scale(r * 0.34f, r * 0.17f);
        specPaint.setShader(specShader);
        specPaint.setAlpha(clampAlpha(Math.round(170f * aScale)));
        canvas.drawCircle(0f, 0f, 1f, specPaint);
        canvas.restore();

        innerPaint.setShader(innerShadowShader);
        innerPaint.setAlpha(alpha);
        canvas.drawRect(contentRect.left, contentRect.top + contentRect.height() * 0.74f,
                contentRect.right, contentRect.bottom, innerPaint);
        innerPaint.setShader(null);
        innerPaint.setColor(withAlpha(colorOnPrimary, clampAlpha(Math.round(110f * aScale))));
        contentRect.inset(r * 0.34f, r * 0.34f);
        canvas.drawRoundRect(contentRect, r * 0.2f, r * 0.2f, innerPaint);
        contentRect.inset(-r * 0.34f, -r * 0.34f);

        canvas.restore();

        // 亮边（左上最亮 → 右下柔）
        rimPaint.setShader(rimShader);
        rimPaint.setStrokeWidth(dp(1.4f));
        rimPaint.setAlpha(alpha);
        canvas.drawCircle(cx, cy, r - dp(0.7f), rimPaint);
        rimPaint.setShader(null);

        canvas.restore();

        // 4) burst 液滴涟漪（两圈错峰扩散环，带方向性轻微前移）
        if (burstActive) {
            for (int i = 0; i < 2; i++) {
                float delay = i * 0.10f;
                float rp = (burstP - delay) / (1f - delay);
                if (rp <= 0f || rp >= 1f) continue;
                float s = 0.82f + 0.22f * rp;
                float rcx = cx + burstDir * r * 0.06f * (1f - rp);
                float rr = r * s;
                int ringColor = i == 0 ? colorTomato : colorOnPrimary;
                float ringAlpha = (i == 0 ? 150f : 190f) * (1f - rp) * (1f - rp) * aScale;
                ripplePaint.setColor(withAlpha(ringColor, clampAlpha(Math.round(ringAlpha))));
                ripplePaint.setStrokeWidth(dp(1.5f));
                canvas.drawCircle(rcx, cy, rr, ripplePaint);
            }
        }
    }

    private float timeNow() {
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

    public void start() {
        animationsOn = Motion.animationsEnabled(appContext);
        if (visible && animationsOn) startTicker();
        invalidateSelf();
    }

    public void stop() {
        stopTicker();
        invalidateSelf();
    }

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
    public void getOutline(@NonNull Outline outline) {
        if (shadersReady && radiusPx > 0f) {
            outline.setOval((int) (contentRect.centerX() - radiusPx),
                    (int) (contentRect.centerY() - radiusPx),
                    (int) (contentRect.centerX() + radiusPx),
                    (int) (contentRect.centerY() + radiusPx));
            return;
        }
        Rect b = getBounds();
        if (b != null && !b.isEmpty()) {
            float r = Math.min(b.width(), b.height()) / 2f;
            outline.setOval((int) (b.centerX() - r), (int) (b.centerY() - r),
                    (int) (b.centerX() + r), (int) (b.centerY() + r));
        }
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
        shadowPaint.setColorFilter(colorFilter);
        fillPaint.setColorFilter(colorFilter);
        glossPaint.setColorFilter(colorFilter);
        specPaint.setColorFilter(colorFilter);
        innerPaint.setColorFilter(colorFilter);
        rimPaint.setColorFilter(colorFilter);
        haloPaint.setColorFilter(colorFilter);
        ripplePaint.setColorFilter(colorFilter);
        burstPaint.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    private float dp(float value) {
        return value * density;
    }

    private static int withAlpha(int color, int alpha) {
        return Color.argb(clampAlpha(alpha), Color.red(color), Color.green(color), Color.blue(color));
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
