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
import android.os.SystemClock;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 可复用「液态水光玻璃面板」Drawable（PLAN-18 §1；L1~L4 共用）。
 *
 * 层次（由后到前）：
 *  落影（3 层柔影）→ 厚底 lip（下移 lipDp，较深色 + 底部暗线）→ 半透明玻璃填充（上亮下深渐变 + 强调色浅染）→
 *  裁剪在圆角内的流动焦散（GlassCausticDrawable.drawAt 共享自身 ticker）→ 顶部弧面高光 + 左上镜面椭圆高光 →
 *  底部内阴影 + 底部内反射 → 按压 hotspot 内发光 → 亮边 rim（左上最亮 → 右下柔）→ 周期斜向扫光 → 外发光。
 *
 * 按压：setPressed（状态 state_pressed）正面下压（lip 收窄）、落影收紧变淡、从 setHotspot 位置起内发光，
 * 松开弹性回位（spring 过冲）；setVisible / stop 清理 ticker 与瞬态动画器；Motion.animationsEnabled() 关闭时
 * 静态终态（无扫光、按压直接落位）；onDraw 不分配对象（Paint / Path / Matrix / Shader / RectF 字段缓存）；
 * 颜色全部取 R.color.* 既有 token + alpha 派生 / token 混色，无硬编码色值。
 */
public class GlassPanelDrawable extends Drawable {

    private static final long PRESS_DOWN_MS = 130L;
    private static final long PRESS_UP_MS = 380L;
    private static final float SHEEN_DURATION_MS = 700f;
    private static final float[] SHADOW_ALPHA = { 34f, 20f, 11f };
    private static final int[] STATE_PRESSED = { android.R.attr.state_pressed };
    private static final int[] STATE_EMPTY = new int[0];

    private final Context appContext;
    private final float density;
    private final int colorCard;
    private final int colorInk;
    private final int colorOnPrimary;
    private final int colorGlassHi;
    private final int colorIndigo;

    private final GlassCausticDrawable caustic;

    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint innerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pressGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path facePath = new Path();
    private final RectF boundsRect = new RectF();
    private final RectF contentRect = new RectF();
    private final RectF frontRect = new RectF();
    private final RectF faceRect = new RectF();
    private final RectF lipRect = new RectF();
    private final RectF tempRect = new RectF();
    private final Matrix unitMatrix = new Matrix();

    private final LinearGradient sheenUnitShader;
    private final RadialGradient specShader;
    private RadialGradient pressGlowShader;
    private LinearGradient fillShader;
    private LinearGradient glossShader;
    private LinearGradient innerShadowShader;
    private LinearGradient rimShader;

    // 参数
    private float cornerRadiusPx;
    private int fillColor;
    private int fillAlpha = 196;
    private int accentColor;
    private int causticTintColor;
    private boolean causticEnabled;
    private int causticIntensity;
    private float lipDp;
    private float shadowStrength = 0.9f;
    private float rimStrength = 0.85f;
    /** 亮边描边宽度（dp）：0 = 沿用既有默认（浅色 1.6dp / 深色 1.7dp）。 */
    private float rimWidthDp;
    /** 厚底 lip 是否绘制：关闭后只留半透明填充 + 顶部高光 + 底部内阴影（苹果风浅色玻璃）。 */
    private boolean lipEnabled = true;
    private boolean sheenEnabled;
    private long sheenPeriodMs = 6400L;
    private boolean pressable = true;
    private boolean dark;
    private float liftDp;

    private int lipColor;
    private int rimColor;
    private boolean lipColorSet;
    private boolean rimColorSet;

    private float radiusPx;
    private float lipPx;
    private boolean dirty = true;
    private boolean shadersReady;
    private int alpha = 255;

    // 动画 / 状态
    private boolean animationsOn;
    private boolean visible;
    private boolean pressed;
    private float pressValue;
    private float hotspotX = -1f;
    private float hotspotY = -1f;
    private ValueAnimator ticker;
    private long tickBaseMs;
    private float seconds;
    private float secBase;
    private ValueAnimator pressAnim;

    public GlassPanelDrawable(Context context) {
        appContext = context.getApplicationContext();
        density = context.getResources().getDisplayMetrics().density;
        animationsOn = Motion.animationsEnabled(appContext);
        colorCard = ContextCompat.getColor(context, R.color.card);
        colorInk = ContextCompat.getColor(context, R.color.ink);
        colorOnPrimary = ContextCompat.getColor(context, R.color.on_primary);
        colorGlassHi = ContextCompat.getColor(context, R.color.glass_hi);
        colorIndigo = ContextCompat.getColor(context, R.color.indigo);
        fillColor = colorCard;
        accentColor = colorIndigo;
        causticTintColor = colorOnPrimary;
        cornerRadiusPx = dp(24f);
        caustic = new GlassCausticDrawable(context);
        caustic.setTint(causticTintColor);
        caustic.setIntensity(0);
        shadowPaint.setStyle(Paint.Style.FILL);
        lipPaint.setStyle(Paint.Style.FILL);
        fillPaint.setStyle(Paint.Style.FILL);
        glossPaint.setStyle(Paint.Style.FILL);
        specPaint.setStyle(Paint.Style.FILL);
        innerPaint.setStyle(Paint.Style.FILL);
        pressGlowPaint.setStyle(Paint.Style.FILL);
        sheenPaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeJoin(Paint.Join.ROUND);
        rimPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStyle(Paint.Style.STROKE);
        sheenUnitShader = new LinearGradient(0f, 0f, 1f, 0f,
                new int[]{ Color.TRANSPARENT, colorGlassHi, Color.TRANSPARENT },
                new float[]{ 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
        specShader = new RadialGradient(0f, 0f, 1f,
                new int[]{ withAlpha(colorOnPrimary, 232), withAlpha(colorOnPrimary, 96), withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.55f, 1f }, Shader.TileMode.CLAMP);
    }

    // ---------------- 参数设置（链式） ----------------

    public GlassPanelDrawable setCornerRadiusDp(float dp) {
        float px = Math.max(0f, dp) * density;
        if (cornerRadiusPx != px) {
            cornerRadiusPx = px;
            dirty = true;
            invalidateSelf();
        }
        return this;
    }

    public GlassPanelDrawable setFillColor(int color, int alpha) {
        int nextAlpha = clampAlpha(alpha);
        if (fillColor != color || fillAlpha != nextAlpha) {
            fillColor = color;
            fillAlpha = nextAlpha;
            dirty = true;
            invalidateSelf();
        }
        return this;
    }

    public GlassPanelDrawable setFillAlpha(int alpha) {
        int next = clampAlpha(alpha);
        if (fillAlpha != next) {
            fillAlpha = next;
            dirty = true;
            invalidateSelf();
        }
        return this;
    }

    public GlassPanelDrawable setAccentColor(int color) {
        if (accentColor == color) return this;
        accentColor = color;
        dirty = true;
        invalidateSelf();
        return this;
    }

    public GlassPanelDrawable setCausticEnabled(boolean enabled) {
        if (causticEnabled == enabled) return this;
        causticEnabled = enabled;
        refreshTicker();
        invalidateSelf();
        return this;
    }

    public GlassPanelDrawable setCausticIntensity(int alpha) {
        int next = clampAlpha(alpha);
        if (causticIntensity == next) return this;
        causticIntensity = next;
        caustic.setIntensity(next);
        refreshTicker();
        invalidateSelf();
        return this;
    }

    public GlassPanelDrawable setCausticTint(int color) {
        int opaque = color | 0xFF000000;
        if (causticTintColor == opaque) return this;
        causticTintColor = opaque;
        caustic.setTint(opaque);
        invalidateSelf();
        return this;
    }

    public GlassPanelDrawable setLipDp(float dp) {
        float next = Math.max(0f, dp);
        if (lipDp != next) {
            lipDp = next;
            dirty = true;
            invalidateSelf();
        }
        return this;
    }

    public GlassPanelDrawable setShadowStrength(float strength) {
        float next = Math.max(0f, Math.min(2f, strength));
        if (shadowStrength != next) {
            shadowStrength = next;
            invalidateSelf();
        }
        return this;
    }

    /** 亮边描边宽度（dp）：0 = 沿用既有默认（浅色 1.6dp / 深色 1.7dp）。 */
    public GlassPanelDrawable setRimWidthDp(float dp) {
        float next = Math.max(0f, dp);
        if (rimWidthDp != next) {
            rimWidthDp = next;
            invalidateSelf();
        }
        return this;
    }

    /** 厚底 lip 开关：关闭后卡片只保留半透明玻璃填充与高光 / 内阴影，底边不再压深色带。 */
    public GlassPanelDrawable setLipEnabled(boolean enabled) {
        if (lipEnabled != enabled) {
            lipEnabled = enabled;
            invalidateSelf();
        }
        return this;
    }

    public GlassPanelDrawable setRimStrength(float strength) {
        float next = Math.max(0f, Math.min(2f, strength));
        if (rimStrength != next) {
            rimStrength = next;
            invalidateSelf();
        }
        return this;
    }

    public GlassPanelDrawable setRimColor(int color) {
        rimColor = color;
        rimColorSet = true;
        dirty = true;
        invalidateSelf();
        return this;
    }

    public GlassPanelDrawable setLipColor(int color) {
        lipColor = color;
        lipColorSet = true;
        dirty = true;
        invalidateSelf();
        return this;
    }

    public GlassPanelDrawable setSheenEnabled(boolean enabled) {
        if (sheenEnabled == enabled) return this;
        sheenEnabled = enabled;
        refreshTicker();
        invalidateSelf();
        return this;
    }

    public GlassPanelDrawable setSheenPeriodMs(long ms) {
        sheenPeriodMs = Math.max(1400L, ms);
        return this;
    }

    public GlassPanelDrawable setPressable(boolean pressable) {
        this.pressable = pressable;
        return this;
    }

    public GlassPanelDrawable setLift(float dp) {
        float next = Math.max(0f, dp);
        if (liftDp != next) {
            liftDp = next;
            invalidateSelf();
        }
        return this;
    }

    public GlassPanelDrawable setDark(boolean dark) {
        if (this.dark != dark) {
            this.dark = dark;
            dirty = true;
            invalidateSelf();
        }
        return this;
    }

    /** 直接以代码驱动按压态（非可点击 View 的触摸回弹用）。 */
    public void setPressedState(boolean value) {
        setState(value && pressable ? STATE_PRESSED : STATE_EMPTY);
    }

    // ---------------- 几何 / Shader 重建（仅 bounds 或参数变化时） ----------------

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
        float padSide = Math.min(dp(1.2f), w * 0.02f);
        float padTop = Math.min(dp(0.8f), h * 0.02f);
        float padBottom = Math.min(dp(4.2f), h * 0.10f);
        contentRect.set(boundsRect.left + padSide, boundsRect.top + padTop,
                boundsRect.right - padSide, boundsRect.bottom - padBottom);
        lipPx = Math.min(Math.max(0f, lipDp) * density, contentRect.height() * 0.16f);
        frontRect.set(contentRect.left, contentRect.top, contentRect.right, contentRect.bottom - lipPx);
        if (frontRect.width() <= 0f || frontRect.height() <= 0f) {
            shadersReady = false;
            return;
        }
        radiusPx = Math.min(Math.max(0f, cornerRadiusPx),
                Math.min(frontRect.width(), frontRect.height()) / 2f);
        lipRect.set(contentRect.left, frontRect.top + lipPx, contentRect.right, contentRect.bottom);
        if (!lipColorSet) {
            lipColor = dark ? blend(fillColor, colorInk, 0.55f) : blend(accentColor, colorInk, 0.28f);
        }
        if (!rimColorSet) {
            rimColor = colorOnPrimary;
        }
        int fillTop = blend(fillColor, colorOnPrimary, dark ? 0.16f : 0.20f);
        int fillBottom = dark ? blend(fillColor, colorInk, 0.28f) : blend(fillColor, accentColor, 0.22f);
        fillShader = new LinearGradient(frontRect.left, frontRect.top, frontRect.left, frontRect.bottom,
                new int[]{ withAlpha(fillTop, clampAlpha(fillAlpha)),
                        withAlpha(fillColor, clampAlpha(Math.round(fillAlpha * 0.94f))),
                        withAlpha(fillBottom, clampAlpha(Math.round(fillAlpha * 0.84f))) },
                new float[]{ 0f, 0.45f, 1f }, Shader.TileMode.CLAMP);
        glossShader = new LinearGradient(frontRect.left, frontRect.top, frontRect.left,
                frontRect.top + frontRect.height() * 0.58f,
                new int[]{ withAlpha(colorOnPrimary, dark ? 84 : 124),
                        withAlpha(colorOnPrimary, dark ? 32 : 48), withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.42f, 1f }, Shader.TileMode.CLAMP);
        float innerBand = frontRect.height() * 0.26f;
        innerShadowShader = new LinearGradient(0f, frontRect.bottom - innerBand, 0f, frontRect.bottom,
                new int[]{ withAlpha(colorInk, 0), withAlpha(colorInk, dark ? 74 : 34) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        rimShader = new LinearGradient(frontRect.left, frontRect.top, frontRect.right, frontRect.bottom,
                new int[]{ withAlpha(rimColor, 242), withAlpha(rimColor, 104), withAlpha(rimColor, 164) },
                new float[]{ 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
        int glowHi = blend(accentColor, colorOnPrimary, 0.55f);
        pressGlowShader = new RadialGradient(0f, 0f, 1f,
                new int[]{ withAlpha(glowHi, 255), withAlpha(accentColor, 120), withAlpha(accentColor, 0) },
                new float[]{ 0f, 0.42f, 1f }, Shader.TileMode.CLAMP);
        caustic.setTint(causticTintColor);
        caustic.setIntensity(causticIntensity);
        caustic.setBounds(Math.round(contentRect.left), Math.round(contentRect.top),
                Math.round(contentRect.right), Math.round(contentRect.bottom));
        shadersReady = true;
    }

    // ---------------- 绘制 ----------------

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (dirty) rebuild();
        if (!shadersReady || alpha <= 0) return;
        final float aScale = alpha / 255f;
        float press = pressValue;
        if (press < -0.2f) press = -0.2f;
        if (press > 1.05f) press = 1.05f;
        final float pClamp = Math.max(0f, Math.min(1f, press));
        final float maxDepth = Math.min(lipPx * 0.62f, dp(3.2f));
        final float faceDy = maxDepth * press;
        faceRect.set(frontRect.left, frontRect.top + faceDy, frontRect.right, frontRect.bottom + faceDy);
        facePath.reset();
        facePath.addRoundRect(faceRect, radiusPx, radiusPx, Path.Direction.CW);
        final float faceW = faceRect.width();
        final float faceH = faceRect.height();
        final float cx = faceRect.centerX();
        final float cy = faceRect.centerY();

        // 1) 落影（多层柔影；按压收紧变淡）
        float dyBase = (dp(2.4f) + liftDp * dp(0.35f)) * (1f - 0.45f * pClamp);
        float expandFactor = 1f - 0.25f * pClamp;
        for (int i = 0; i < 3; i++) {
            float ex = (0.4f + i * 1.9f) * density * expandFactor;
            float sdy = dyBase * (0.65f + i * 0.55f);
            tempRect.set(contentRect.left - ex * 0.5f, contentRect.top - ex * 0.15f + sdy,
                    contentRect.right + ex * 0.5f, contentRect.bottom + ex * 0.55f + sdy);
            shadowPaint.setColor(withAlpha(colorInk, clampAlpha(Math.round(
                    SHADOW_ALPHA[i] * shadowStrength * (1f - 0.35f * pClamp) * aScale))));
            canvas.drawRoundRect(tempRect, radiusPx + ex, radiusPx + ex, shadowPaint);
        }

        // 2) 厚底 lip（苹果风浅色玻璃可整体关闭，只留半透明填充）
        if (lipEnabled) {
            lipPaint.setColor(withAlpha(lipColor, clampAlpha(Math.round(
                    (dark ? 238f : 188f) * (1f - 0.12f * pClamp) * aScale))));
            canvas.drawRoundRect(lipRect, radiusPx, radiusPx, lipPaint);
            lipPaint.setColor(withAlpha(colorInk, clampAlpha(Math.round((dark ? 46f : 30f) * aScale))));
            tempRect.set(lipRect.left + radiusPx * 0.4f, lipRect.bottom - dp(1.6f),
                    lipRect.right - radiusPx * 0.4f, lipRect.bottom - dp(0.8f));
            canvas.drawRoundRect(tempRect, dp(0.5f), dp(0.5f), lipPaint);
        }

        // 3) 半透明玻璃填充
        fillPaint.setShader(fillShader);
        fillPaint.setAlpha(alpha);
        canvas.drawPath(facePath, fillPaint);
        fillPaint.setShader(null);

        // 裁剪在圆角内：焦散 → 高光 → 内阴影 → 按压内发光 → 扫光
        canvas.save();
        canvas.clipPath(facePath);

        if (causticEnabled && causticIntensity > 0) {
            caustic.drawAt(canvas, timeNow());
        }

        glossPaint.setShader(glossShader);
        glossPaint.setAlpha(alpha);
        canvas.drawRect(faceRect.left, faceRect.top, faceRect.right, faceRect.top + faceH * 0.58f, glossPaint);

        if (dark) {
            float glowRadius = Math.max(faceW, faceH) * 1.05f;
            float glowCx = faceRect.left + faceW * 0.24f;
            float glowCy = faceRect.top + faceH * 0.18f;
            unitMatrix.reset();
            unitMatrix.setScale(glowRadius, glowRadius);
            unitMatrix.postTranslate(glowCx, glowCy);
            pressGlowShader.setLocalMatrix(unitMatrix);
            pressGlowPaint.setShader(pressGlowShader);
            pressGlowPaint.setAlpha(clampAlpha(Math.round(58f * aScale)));
            canvas.drawCircle(glowCx, glowCy, glowRadius, pressGlowPaint);
            pressGlowPaint.setShader(null);
        }

        canvas.save();
        canvas.translate(faceRect.left + faceW * 0.30f, faceRect.top + faceH * 0.21f);
        canvas.scale(faceW * 0.34f, faceH * 0.17f);
        specPaint.setShader(specShader);
        specPaint.setAlpha(clampAlpha(Math.round((dark ? 92f : 152f) * (1f - 0.25f * pClamp) * aScale)));
        canvas.drawCircle(0f, 0f, 1f, specPaint);
        canvas.restore();

        innerPaint.setShader(innerShadowShader);
        innerPaint.setAlpha(alpha);
        canvas.drawRect(faceRect.left, faceRect.top + faceH * 0.74f, faceRect.right, faceRect.bottom, innerPaint);
        innerPaint.setShader(null);
        innerPaint.setColor(withAlpha(colorOnPrimary, clampAlpha(Math.round((dark ? 58f : 102f) * aScale))));
        tempRect.set(faceRect.left + radiusPx * 0.55f, faceRect.bottom - dp(2.4f),
                faceRect.right - radiusPx * 0.55f, faceRect.bottom - dp(0.9f));
        canvas.drawRoundRect(tempRect, dp(0.75f), dp(0.75f), innerPaint);

        if (pClamp > 0.02f) {
            float radius = Math.max(faceW, faceH) * 0.9f;
            float hx = hotspotX >= 0f ? hotspotX : cx;
            float hy = hotspotY >= 0f ? hotspotY : cy;
            unitMatrix.reset();
            unitMatrix.setScale(radius, radius);
            unitMatrix.postTranslate(hx, hy);
            pressGlowShader.setLocalMatrix(unitMatrix);
            pressGlowPaint.setShader(pressGlowShader);
            pressGlowPaint.setAlpha(clampAlpha(Math.round(150f * pClamp * aScale)));
            canvas.drawCircle(hx, hy, radius, pressGlowPaint);
            pressGlowPaint.setShader(null);
        }

        // 周期斜向扫光（仅动画开启时；关闭动画静态终态无扫光）
        if (sheenEnabled && animationsOn) {
            long period = Math.max(1400L, sheenPeriodMs);
            float localMs = (timeNow() * 1000f) % period;
            if (localMs < SHEEN_DURATION_MS) {
                float p = localMs / SHEEN_DURATION_MS;
                float bandW = faceW * 0.34f;
                float travel = faceW + bandW * 2f;
                float left = faceRect.left - bandW + travel * p;
                canvas.save();
                canvas.rotate(-18f, cx, cy);
                unitMatrix.reset();
                unitMatrix.setScale(bandW, 1f);
                unitMatrix.postTranslate(left, 0f);
                sheenUnitShader.setLocalMatrix(unitMatrix);
                sheenPaint.setShader(sheenUnitShader);
                float fade = (float) Math.sin(Math.PI * p);
                sheenPaint.setAlpha(clampAlpha(Math.round((dark ? 64f : 90f) * fade * aScale)));
                canvas.drawRect(left, faceRect.top - faceH, left + bandW, faceRect.bottom + faceH, sheenPaint);
                canvas.restore();
            }
        }
        canvas.restore();

        // 4) 亮边 rim（左上最亮 → 右下柔）
        rimPaint.setShader(rimShader);
        rimPaint.setStrokeWidth(rimWidthDp > 0f ? dp(rimWidthDp) : dp(dark ? 1.7f : 1.6f));
        rimPaint.setAlpha(clampAlpha(Math.round(255f * rimStrength * aScale)));
        canvas.drawPath(facePath, rimPaint);
        rimPaint.setShader(null);

        // 5) 外发光
        glowPaint.setColor(withAlpha(accentColor, clampAlpha(Math.round((dark ? 48f : 28f) * aScale))));
        glowPaint.setStrokeWidth(dp(1.6f));
        tempRect.set(contentRect.left - dp(0.6f), contentRect.top - dp(0.6f),
                contentRect.right + dp(0.6f), contentRect.bottom + dp(0.6f));
        canvas.drawRoundRect(tempRect, radiusPx + dp(0.6f), radiusPx + dp(0.6f), glowPaint);
    }

    private float timeNow() {
        if (!animationsOn) return 0f;
        return ticker != null ? seconds : secBase;
    }

    // ---------------- 按压 / 状态 ----------------

    @Override
    protected boolean onStateChange(int[] stateSet) {
        boolean nowPressed = false;
        if (pressable && stateSet != null) {
            for (int i = 0; i < stateSet.length; i++) {
                if (stateSet[i] == android.R.attr.state_pressed) {
                    nowPressed = true;
                    break;
                }
            }
        }
        if (nowPressed != pressed) {
            pressed = nowPressed;
            animatePress(pressed ? 1f : 0f);
        }
        return true;
    }

    @Override
    public void setHotspot(float x, float y) {
        if (hotspotX == x && hotspotY == y) return;
        hotspotX = x;
        hotspotY = y;
        invalidateSelf();
    }

    @Override
    public void setHotspotBounds(int left, int top, int right, int bottom) {
        // 仅记录热点坐标，忽略边界矩形
    }

    private void animatePress(float target) {
        if (pressAnim != null) {
            pressAnim.cancel();
            pressAnim = null;
        }
        if (!animationsOn) {
            pressValue = target;
            invalidateSelf();
            return;
        }
        float from = pressValue;
        pressAnim = ValueAnimator.ofFloat(from, target);
        pressAnim.setDuration(target > 0.5f ? PRESS_DOWN_MS : PRESS_UP_MS);
        pressAnim.setInterpolator(target > 0.5f ? new DecelerateInterpolator() : Motion.springInterpolator());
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

    // ---------------- 生命周期 / ticker ----------------

    @Override
    public boolean setVisible(boolean visible, boolean restart) {
        boolean changed = super.setVisible(visible, restart);
        this.visible = visible;
        animationsOn = Motion.animationsEnabled(appContext);
        if (visible && needsTicker() && animationsOn) {
            startTicker();
        } else {
            stopTicker();
        }
        if (!visible) resetTransient();
        if (changed) invalidateSelf();
        return changed;
    }

    /** 清理 ticker 与瞬态动画器（不可见 / detach / 页面停止）。 */
    public void stop() {
        stopTicker();
        resetTransient();
    }

    private boolean needsTicker() {
        return (causticEnabled && causticIntensity > 0) || sheenEnabled;
    }

    private void refreshTicker() {
        if (visible && animationsOn && needsTicker()) {
            startTicker();
        } else {
            stopTicker();
        }
    }

    private void resetTransient() {
        if (pressAnim != null) {
            pressAnim.cancel();
            pressAnim = null;
        }
        pressValue = 0f;
        pressed = false;
        invalidateSelf();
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
        specPaint.setColorFilter(colorFilter);
        innerPaint.setColorFilter(colorFilter);
        pressGlowPaint.setColorFilter(colorFilter);
        sheenPaint.setColorFilter(colorFilter);
        rimPaint.setColorFilter(colorFilter);
        glowPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    // ---------------- 工具 ----------------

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
        int bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.argb(255, r, g, bl);
    }
}
