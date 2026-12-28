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
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 3D 果冻按键 Drawable（PLAN-18 §2 L1：回顾四步按钮；供其他页面按键复用）。
 *
 * 层次：落影 → 厚底 lip → 玻璃面渐变 → 顶部弧面高光 → 底部内阴影 + 内反射 → 按压 hotspot 内发光 →
 * 水波涟漪（按下触发一圈）→ 选中态 tomato 高亮叠加 → 亮边 rim（常态 on_primary / 选中 tomato）→ 选中外发光。
 * 按压（state_pressed）：正面下压、lip 收窄、落影收紧、按下起点涟漪 + 内发光，松开弹簧回位；
 * 选中（state_selected）：240ms 过渡高亮；尊重 Motion.animationsEnabled()（关闭时静态终态、无动画器）；
 * setVisible(false) / stop() 清理瞬态动画器；onDraw 不分配对象；颜色仅既有 token + alpha / 混色派生。
 */
public class JellyButtonDrawable extends Drawable {

    private static final long PRESS_DOWN_MS = 110L;
    private static final long PRESS_UP_MS = 380L;
    private static final long RIPPLE_MS = 460L;
    private static final long SELECT_MS = 240L;
    private static final int[] STATE_PRESSED = { android.R.attr.state_pressed };
    private static final int[] STATE_SELECTED = { android.R.attr.state_selected };
    private static final int[] STATE_EMPTY = new int[0];

    private final Context appContext;
    private final float density;
    private final int colorCard;
    private final int colorInk;
    private final int colorOnPrimary;
    private final int colorTomato;
    private final int colorTomatoDark;
    private final int colorIndigo;
    private final int colorTomatoSoft;

    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ripplePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pressGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path facePath = new Path();
    private final RectF boundsRect = new RectF();
    private final RectF contentRect = new RectF();
    private final RectF frontRect = new RectF();
    private final RectF faceRect = new RectF();
    private final RectF lipRect = new RectF();
    private final RectF tempRect = new RectF();
    private final Matrix unitMatrix = new Matrix();

    private final RadialGradient pressGlowShader;
    private LinearGradient fillShader;
    private LinearGradient glossShader;
    private LinearGradient innerShader;

    private float cornerRadiusPx;
    private float lipDp = 2.6f;
    private float lipPx;
    private float radiusPx;
    private int lipColor;
    private boolean dirty = true;
    private boolean shadersReady;
    private int alpha = 255;

    private boolean animationsOn;
    private boolean pressed;
    private boolean selected;
    private float pressValue;
    private float selectedAnim;
    private float rippleProgress;
    private boolean rippleActive;
    private float hotspotX = -1f;
    private float hotspotY = -1f;
    private ValueAnimator pressAnim;
    private ValueAnimator rippleAnim;
    private ValueAnimator selectAnim;

    public JellyButtonDrawable(Context context) {
        appContext = context.getApplicationContext();
        density = context.getResources().getDisplayMetrics().density;
        animationsOn = Motion.animationsEnabled(appContext);
        colorCard = ContextCompat.getColor(context, R.color.card);
        colorInk = ContextCompat.getColor(context, R.color.ink);
        colorOnPrimary = ContextCompat.getColor(context, R.color.on_primary);
        colorTomato = ContextCompat.getColor(context, R.color.tomato);
        colorTomatoDark = ContextCompat.getColor(context, R.color.tomato_dark);
        colorIndigo = ContextCompat.getColor(context, R.color.indigo);
        colorTomatoSoft = ContextCompat.getColor(context, R.color.tomato_soft);
        cornerRadiusPx = dp(16f);
        lipColor = blend(colorIndigo, colorInk, 0.30f);
        shadowPaint.setStyle(Paint.Style.FILL);
        lipPaint.setStyle(Paint.Style.FILL);
        fillPaint.setStyle(Paint.Style.FILL);
        glossPaint.setStyle(Paint.Style.FILL);
        innerPaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeJoin(Paint.Join.ROUND);
        glowPaint.setStyle(Paint.Style.STROKE);
        ripplePaint.setStyle(Paint.Style.STROKE);
        ripplePaint.setStrokeCap(Paint.Cap.ROUND);
        pressGlowPaint.setStyle(Paint.Style.FILL);
        int glowHi = blend(colorTomato, colorOnPrimary, 0.55f);
        pressGlowShader = new RadialGradient(0f, 0f, 1f,
                new int[]{ withAlpha(glowHi, 255), withAlpha(colorTomato, 112), withAlpha(colorTomato, 0) },
                new float[]{ 0f, 0.42f, 1f }, Shader.TileMode.CLAMP);
    }

    /** 手动同步选中态（View.setSelected 也会经 Drawable 状态驱动）。 */
    public void setSelectedState(boolean value) {
        setState(value ? STATE_SELECTED : STATE_EMPTY);
    }

    public void setPressedState(boolean value) {
        setState(value ? STATE_PRESSED : STATE_EMPTY);
    }

    /** 清理瞬态动画器（不可见 / detach / 页面停止）。 */
    public void stop() {
        cancelTransient();
        invalidateSelf();
    }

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
        float padSide = Math.min(dp(1f), w * 0.02f);
        float padBottom = Math.min(dp(3.8f), h * 0.12f);
        contentRect.set(boundsRect.left + padSide, boundsRect.top + dp(0.5f),
                boundsRect.right - padSide, boundsRect.bottom - padBottom);
        lipPx = Math.min(Math.max(0f, lipDp) * density, contentRect.height() * 0.16f);
        frontRect.set(contentRect.left, contentRect.top, contentRect.right, contentRect.bottom - lipPx);
        if (frontRect.width() <= 0f || frontRect.height() <= 0f) {
            shadersReady = false;
            return;
        }
        radiusPx = Math.min(cornerRadiusPx, Math.min(frontRect.width(), frontRect.height()) / 2f);
        lipRect.set(contentRect.left, frontRect.top + lipPx, contentRect.right, contentRect.bottom);
        int fillTop = blend(colorCard, colorOnPrimary, 0.20f);
        int fillBottom = blend(colorCard, colorIndigo, 0.16f);
        fillShader = new LinearGradient(frontRect.left, frontRect.top, frontRect.left, frontRect.bottom,
                new int[]{ withAlpha(fillTop, 222), withAlpha(colorCard, 196), withAlpha(fillBottom, 174) },
                new float[]{ 0f, 0.46f, 1f }, Shader.TileMode.CLAMP);
        glossShader = new LinearGradient(frontRect.left, frontRect.top, frontRect.left,
                frontRect.top + frontRect.height() * 0.54f,
                new int[]{ withAlpha(colorOnPrimary, 136), withAlpha(colorOnPrimary, 52), withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.42f, 1f }, Shader.TileMode.CLAMP);
        float band = frontRect.height() * 0.26f;
        innerShader = new LinearGradient(0f, frontRect.bottom - band, 0f, frontRect.bottom,
                new int[]{ withAlpha(colorInk, 0), withAlpha(colorInk, 34) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        shadersReady = true;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (dirty) rebuild();
        if (!shadersReady || alpha <= 0) return;
        final float aScale = alpha / 255f;
        float press = pressValue;
        if (press < -0.2f) press = -0.2f;
        if (press > 1.05f) press = 1.05f;
        final float pClamp = Math.max(0f, Math.min(1f, press));
        final float maxDepth = Math.min(lipPx * 0.62f, dp(2.4f));
        final float faceDy = maxDepth * press;
        faceRect.set(frontRect.left, frontRect.top + faceDy, frontRect.right, frontRect.bottom + faceDy);
        facePath.reset();
        facePath.addRoundRect(faceRect, radiusPx, radiusPx, Path.Direction.CW);
        final float faceW = faceRect.width();
        final float faceH = faceRect.height();
        final float hx = hotspotX >= 0f ? hotspotX : faceRect.centerX();
        final float hy = hotspotY >= 0f ? hotspotY : faceRect.centerY();

        // 落影
        for (int i = 0; i < 2; i++) {
            float ex = (0.5f + i * 1.8f) * density * (1f - 0.25f * pClamp);
            float sdy = (dp(1.8f) * (0.7f + i * 0.55f)) * (1f - 0.4f * pClamp);
            tempRect.set(contentRect.left - ex * 0.5f, contentRect.top - ex * 0.1f + sdy,
                    contentRect.right + ex * 0.5f, contentRect.bottom + ex * 0.5f + sdy);
            shadowPaint.setColor(withAlpha(colorInk, clampAlpha(Math.round(
                    (i == 0 ? 32f : 16f) * (1f - 0.35f * pClamp) * aScale))));
            canvas.drawRoundRect(tempRect, radiusPx + ex, radiusPx + ex, shadowPaint);
        }

        // 厚底
        lipPaint.setColor(withAlpha(lipColor, clampAlpha(Math.round(190f * (1f - 0.12f * pClamp) * aScale))));
        canvas.drawRoundRect(lipRect, radiusPx, radiusPx, lipPaint);

        // 玻璃面
        fillPaint.setShader(fillShader);
        fillPaint.setAlpha(alpha);
        canvas.drawPath(facePath, fillPaint);
        fillPaint.setShader(null);

        canvas.save();
        canvas.clipPath(facePath);
        glossPaint.setShader(glossShader);
        glossPaint.setAlpha(alpha);
        canvas.drawRect(faceRect.left, faceRect.top, faceRect.right, faceRect.top + faceH * 0.54f, glossPaint);

        innerPaint.setShader(innerShader);
        innerPaint.setAlpha(alpha);
        canvas.drawRect(faceRect.left, faceRect.top + faceH * 0.74f, faceRect.right, faceRect.bottom, innerPaint);
        innerPaint.setShader(null);
        innerPaint.setColor(withAlpha(colorOnPrimary, clampAlpha(Math.round(96f * aScale))));
        tempRect.set(faceRect.left + radiusPx * 0.55f, faceRect.bottom - dp(1.9f),
                faceRect.right - radiusPx * 0.55f, faceRect.bottom - dp(0.8f));
        canvas.drawRoundRect(tempRect, dp(0.55f), dp(0.55f), innerPaint);

        if (selectedAnim > 0.01f) {
            innerPaint.setColor(withAlpha(colorTomato, clampAlpha(Math.round(
                    (48f + 26f) * selectedAnim * aScale))));
            canvas.drawRoundRect(faceRect, radiusPx, radiusPx, innerPaint);
            innerPaint.setColor(withAlpha(colorTomatoSoft, clampAlpha(Math.round(255f * selectedAnim * aScale))));
            canvas.drawRoundRect(faceRect, radiusPx, radiusPx, innerPaint);
        }

        if (pClamp > 0.02f) {
            float radius = Math.max(faceW, faceH) * 0.95f;
            unitMatrix.reset();
            unitMatrix.setScale(radius, radius);
            unitMatrix.postTranslate(hx, hy);
            pressGlowShader.setLocalMatrix(unitMatrix);
            pressGlowPaint.setShader(pressGlowShader);
            pressGlowPaint.setAlpha(clampAlpha(Math.round(128f * pClamp * aScale)));
            canvas.drawCircle(hx, hy, radius, pressGlowPaint);
            pressGlowPaint.setShader(null);
        }

        if (rippleActive) {
            float maxR = Math.max(faceW, faceH) * 0.92f;
            float radius = maxR * (0.08f + 0.92f * rippleProgress);
            float fade = Math.max(0f, 1f - rippleProgress);
            ripplePaint.setStrokeWidth(dp(1.6f));
            ripplePaint.setColor(withAlpha(colorTomato, clampAlpha(Math.round(74f * fade * aScale))));
            canvas.drawCircle(hx, hy, radius, ripplePaint);
            ripplePaint.setColor(withAlpha(colorOnPrimary, clampAlpha(Math.round(110f * fade * aScale))));
            canvas.drawCircle(hx, hy, radius * 0.72f, ripplePaint);
        }
        canvas.restore();

        // 亮边 rim：常态 on_primary → 选中 tomato
        rimPaint.setStrokeWidth(dp(1.3f));
        rimPaint.setColor(withAlpha(colorOnPrimary, clampAlpha(Math.round(200f * (1f - selectedAnim) * aScale))));
        canvas.drawPath(facePath, rimPaint);
        if (selectedAnim > 0.01f) {
            rimPaint.setStrokeWidth(dp(1.6f));
            rimPaint.setColor(withAlpha(colorTomato, clampAlpha(Math.round(225f * selectedAnim * aScale))));
            canvas.drawPath(facePath, rimPaint);
            glowPaint.setStrokeWidth(dp(1.8f));
            glowPaint.setColor(withAlpha(colorTomato, clampAlpha(Math.round(38f * selectedAnim * aScale))));
            tempRect.set(contentRect.left - dp(0.5f), contentRect.top - dp(0.5f),
                    contentRect.right + dp(0.5f), contentRect.bottom + dp(0.5f));
            canvas.drawRoundRect(tempRect, radiusPx + dp(0.5f), radiusPx + dp(0.5f), glowPaint);
        }
    }

    // ---------------- 状态 / 动画 ----------------

    @Override
    protected boolean onStateChange(int[] stateSet) {
        boolean nowPressed = contains(stateSet, android.R.attr.state_pressed);
        boolean nowSelected = contains(stateSet, android.R.attr.state_selected);
        if (nowPressed != pressed) {
            pressed = nowPressed;
            animatePress(pressed);
            if (pressed) startRipple();
        }
        if (nowSelected != selected) {
            selected = nowSelected;
            animateSelected(selected);
        }
        return true;
    }

    private static boolean contains(int[] stateSet, int state) {
        if (stateSet == null) return false;
        for (int i = 0; i < stateSet.length; i++) {
            if (stateSet[i] == state) return true;
        }
        return false;
    }

    @Override
    public void setHotspot(float x, float y) {
        if (hotspotX == x && hotspotY == y) return;
        hotspotX = x;
        hotspotY = y;
        invalidateSelf();
    }

    private void animatePress(final boolean down) {
        if (pressAnim != null) {
            pressAnim.cancel();
            pressAnim = null;
        }
        if (!Motion.animationsEnabled(appContext)) {
            pressValue = down ? 1f : 0f;
            invalidateSelf();
            return;
        }
        pressAnim = ValueAnimator.ofFloat(pressValue, down ? 1f : 0f);
        pressAnim.setDuration(down ? PRESS_DOWN_MS : PRESS_UP_MS);
        pressAnim.setInterpolator(down ? new DecelerateInterpolator() : Motion.springInterpolator());
        pressAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                pressValue = (Float) animation.getAnimatedValue();
                invalidateSelf();
            }
        });
        pressAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                pressAnim = null;
                invalidateSelf();
            }
        });
        pressAnim.start();
    }

    private void startRipple() {
        if (rippleAnim != null) {
            rippleAnim.cancel();
            rippleAnim = null;
        }
        if (!Motion.animationsEnabled(appContext)) {
            rippleActive = false;
            invalidateSelf();
            return;
        }
        rippleProgress = 0f;
        rippleActive = true;
        rippleAnim = ValueAnimator.ofFloat(0f, 1f);
        rippleAnim.setDuration(RIPPLE_MS);
        rippleAnim.setInterpolator(new DecelerateInterpolator(1.4f));
        rippleAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                rippleProgress = (Float) animation.getAnimatedValue();
                invalidateSelf();
            }
        });
        rippleAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                rippleAnim = null;
                rippleActive = false;
                invalidateSelf();
            }
        });
        rippleAnim.start();
        invalidateSelf();
    }

    private void animateSelected(final boolean value) {
        if (selectAnim != null) {
            selectAnim.cancel();
            selectAnim = null;
        }
        if (!Motion.animationsEnabled(appContext)) {
            selectedAnim = value ? 1f : 0f;
            invalidateSelf();
            return;
        }
        selectAnim = ValueAnimator.ofFloat(selectedAnim, value ? 1f : 0f);
        selectAnim.setDuration(SELECT_MS);
        selectAnim.setInterpolator(new DecelerateInterpolator());
        selectAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                selectedAnim = (Float) animation.getAnimatedValue();
                invalidateSelf();
            }
        });
        selectAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                selectAnim = null;
                selectedAnim = value ? 1f : 0f;
                invalidateSelf();
            }
        });
        selectAnim.start();
        invalidateSelf();
    }

    @Override
    public boolean setVisible(boolean visible, boolean restart) {
        boolean changed = super.setVisible(visible, restart);
        animationsOn = Motion.animationsEnabled(appContext);
        if (!visible) cancelTransient();
        if (changed) invalidateSelf();
        return changed;
    }

    private void cancelTransient() {
        if (pressAnim != null) {
            pressAnim.cancel();
            pressAnim = null;
        }
        if (rippleAnim != null) {
            rippleAnim.cancel();
            rippleAnim = null;
        }
        if (selectAnim != null) {
            selectAnim.cancel();
            selectAnim = null;
        }
        pressed = false;
        pressValue = 0f;
        rippleActive = false;
        rippleProgress = 0f;
        selectedAnim = selected ? 1f : 0f;
    }

    // ---------------- Drawable 基础 ----------------

    @Override
    public void getOutline(@NonNull Outline outline) {
        if (shadersReady && !frontRect.isEmpty()) {
            outline.setRoundRect(Math.round(frontRect.left), Math.round(frontRect.top),
                    Math.round(frontRect.right), Math.round(frontRect.bottom), radiusPx);
            return;
        }
        Rect b = getBounds();
        if (b != null && !b.isEmpty()) {
            outline.setRoundRect(b.left, b.top, b.right, b.bottom, cornerRadiusPx);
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
        lipPaint.setColorFilter(colorFilter);
        fillPaint.setColorFilter(colorFilter);
        glossPaint.setColorFilter(colorFilter);
        innerPaint.setColorFilter(colorFilter);
        rimPaint.setColorFilter(colorFilter);
        glowPaint.setColorFilter(colorFilter);
        ripplePaint.setColorFilter(colorFilter);
        pressGlowPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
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

    private static int blend(int a, int b, float ratio) {
        float t = Math.max(0f, Math.min(1f, ratio));
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.argb(255, r, g, bl);
    }
}
