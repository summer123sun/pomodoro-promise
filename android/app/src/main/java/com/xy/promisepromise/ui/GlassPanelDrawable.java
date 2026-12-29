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
 * 材质统一为暖白玻璃（本轮 §A 卡片去灰）：填充基色取 glass_warm（接近纯白、略偏暖），
 * 冷调只保留在亮边内侧一道极窄折射（glass_refract），落影走暖调基色（glass_shadow_warm），
 * 亮边分四层（外侧极细暗边 → 亮边 → 内侧极窄冷色折射 → 底边极淡暗边），玻璃内另有一道斜向镜面反射带。
 *
 * 层次（由后到前）：
 *  落影（3 层柔影，暖调基色）→ 厚底 lip（下移 lipDp，较深色 + 底部暗线）→ 半透明暖白玻璃填充（上亮下深渐变）→
 *  裁剪在圆角内的流动焦散（GlassCausticDrawable.drawAt 共享自身 ticker）→ 顶部弧面高光 + 斜向镜面反射带 +
 *  左上镜面椭圆高光 → 底部内阴影 + 底部内反射 → 按压 hotspot 内发光 → 轮廓四层 → 周期斜向扫光。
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
    /** 落影 3 层 α（相对暖调落影基色 glass_shadow_warm）：多层低 α 叠加，避免灰蒙发闷。
     *  单层 α 均 ≤ 24（视觉还原 §1.5：轻柔、不得出现厚重灰色塑料感）。 */
    private static final float[] SHADOW_ALPHA = { 16f, 11f, 7f };
    private static final int[] STATE_PRESSED = { android.R.attr.state_pressed };
    private static final int[] STATE_EMPTY = new int[0];

    private final Context appContext;
    private final float density;
    private final int colorInk;
    private final int colorOnPrimary;
    private final int colorGlassHi;
    private final int colorIndigo;
    /** 暖白玻璃基色（glass_warm）：卡片填充不再整块掺冷调。 */
    private final int colorGlassWarm;
    /** 暖调落影基色（glass_shadow_warm）：替代中性灰落影，避免灰脏。 */
    private final int colorShadowWarm;
    /** 亮边内侧一道极窄冷色折射（glass_refract）。 */
    private final int colorRefract;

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
    /** 外侧极细暗边（暖调轮廓线） */
    private final Paint outerEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 亮边内侧极窄冷色折射 */
    private final Paint refractPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 底边一道极淡暗边（玻璃厚度感） */
    private final Paint bottomEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 斜向镜面反射带（左上 → 右下） */
    private final Paint mirrorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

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
    private LinearGradient mirrorShader;
    private LinearGradient bottomEdgeShader;

    // 参数
    private float cornerRadiusPx;
    private int fillColor;
    private int fillAlpha = 208;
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
    /** 底部内阴影是否绘制：视觉还原 §1.6 要求删除过重的 inset 内阴影与统一灰底渐变。 */
    private boolean innerShadowEnabled = true;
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
        colorInk = ContextCompat.getColor(context, R.color.ink);
        colorOnPrimary = ContextCompat.getColor(context, R.color.on_primary);
        colorGlassHi = ContextCompat.getColor(context, R.color.glass_hi);
        colorIndigo = ContextCompat.getColor(context, R.color.indigo);
        colorGlassWarm = ContextCompat.getColor(context, R.color.glass_warm);
        colorShadowWarm = ContextCompat.getColor(context, R.color.glass_shadow_warm);
        colorRefract = ContextCompat.getColor(context, R.color.glass_refract);
        fillColor = colorGlassWarm;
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
        outerEdgePaint.setStyle(Paint.Style.STROKE);
        refractPaint.setStyle(Paint.Style.STROKE);
        refractPaint.setStrokeJoin(Paint.Join.ROUND);
        bottomEdgePaint.setStyle(Paint.Style.FILL);
        mirrorPaint.setStyle(Paint.Style.FILL);
        sheenUnitShader = new LinearGradient(0f, 0f, 1f, 0f,
                new int[]{ Color.TRANSPARENT, colorGlassHi, Color.TRANSPARENT },
                new float[]{ 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
        specShader = new RadialGradient(0f, 0f, 1f,
                new int[]{ withAlpha(colorOnPrimary, 232), withAlpha(colorOnPrimary, 96), withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.55f, 1f }, Shader.TileMode.CLAMP);
    }

    /**
     * 暖白玻璃统一材质预设：回顾页 / 清单页 / 设置页 / 账号页 / 引导页的卡片共用这一套材质，
     * 避免各页各色。
     *
     * 视觉还原 §1 之后：填充为半透明白（glass_warm α132，落在 45%~60% 区间），背景透得出来；
     * 落影单层 α ≤ 24 且多层叠加；删除底部过重的内阴影与统一灰底渐变；
     * 顶部高光与亮边保留，形成玻璃厚度感。清单页的卡片另由 ui/GlassCardView 叠加真实背板模糊。
     */
    public static GlassPanelDrawable warmWhite(Context context) {
        return new GlassPanelDrawable(context)
                .setFillColor(ContextCompat.getColor(context, R.color.glass_warm), 120)
                .setShadowStrength(0.82f)
                .setCausticEnabled(false)
                .setLipDp(0f)
                .setLipEnabled(false)
                .setInnerShadowEnabled(false);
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
    /** 底部内阴影开关（视觉还原 §1.6：删除过重的 inset 内阴影）。 */
    public GlassPanelDrawable setInnerShadowEnabled(boolean enabled) {
        if (innerShadowEnabled != enabled) {
            innerShadowEnabled = enabled;
            invalidateSelf();
        }
        return this;
    }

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
            // 唇边走暖调压深，不再用强调色（强调色可能是冷调）压暗，避免边缘发灰
            lipColor = dark ? blend(fillColor, colorInk, 0.55f) : blend(fillColor, colorInk, 0.24f);
        }
        if (!rimColorSet) {
            rimColor = colorOnPrimary;
        }
        // 暖白玻璃填充：上端更接近纯白，中段保持暖白本色，下端只按暖调（ink）微微压深；
        // 冷调强调色不再参与填充，避免整块掺蓝灰导致发闷
        int fillTop = blend(fillColor, colorOnPrimary, dark ? 0.16f : 0.34f);
        int fillBottom = dark ? blend(fillColor, colorInk, 0.28f) : blend(fillColor, colorInk, 0.07f);
        fillShader = new LinearGradient(frontRect.left, frontRect.top, frontRect.left, frontRect.bottom,
                new int[]{ withAlpha(fillTop, clampAlpha(fillAlpha)),
                        withAlpha(fillColor, clampAlpha(Math.round(fillAlpha * 0.98f))),
                        withAlpha(fillBottom, clampAlpha(Math.round(fillAlpha * 0.94f))) },
                new float[]{ 0f, 0.45f, 1f }, Shader.TileMode.CLAMP);
        glossShader = new LinearGradient(frontRect.left, frontRect.top, frontRect.left,
                frontRect.top + frontRect.height() * 0.58f,
                new int[]{ withAlpha(colorOnPrimary, dark ? 84 : 108),
                        withAlpha(colorOnPrimary, dark ? 32 : 44), withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.42f, 1f }, Shader.TileMode.CLAMP);
        float innerBand = frontRect.height() * 0.26f;
        innerShadowShader = new LinearGradient(0f, frontRect.bottom - innerBand, 0f, frontRect.bottom,
                new int[]{ withAlpha(colorInk, 0), withAlpha(colorInk, dark ? 74 : 34) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        // 亮边：顶边最亮 → 侧边次之 → 底边渐弱（底边的厚度感由 bottomEdgeShader 单独承担）
        rimShader = new LinearGradient(frontRect.left, frontRect.top, frontRect.left, frontRect.bottom,
                new int[]{ withAlpha(rimColor, 248), withAlpha(rimColor, 176), withAlpha(rimColor, 120) },
                new float[]{ 0f, 0.42f, 1f }, Shader.TileMode.CLAMP);
        // 斜向镜面反射带：左上 → 右下的对角高光，极淡，只提亮不染色
        mirrorShader = new LinearGradient(frontRect.left, frontRect.top, frontRect.right, frontRect.bottom,
                new int[]{ withAlpha(colorOnPrimary, 46), withAlpha(colorOnPrimary, 26),
                        withAlpha(colorOnPrimary, 8), withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.30f, 0.66f, 1f }, Shader.TileMode.CLAMP);
        // 底边极淡暗边：贴近底缘一道暖调暗带，形成玻璃厚度
        bottomEdgeShader = new LinearGradient(0f, frontRect.bottom - dp(3.6f), 0f, frontRect.bottom,
                new int[]{ withAlpha(colorShadowWarm, 0), withAlpha(colorShadowWarm, dark ? 92 : 58) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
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
        float dyBase = (dp(1.9f) + liftDp * dp(0.35f)) * (1f - 0.45f * pClamp);
        float expandFactor = 1f - 0.25f * pClamp;
        for (int i = 0; i < 3; i++) {
            float ex = (0.9f + i * 2.6f) * density * expandFactor;
            float sdy = dyBase * (0.65f + i * 0.55f);
            tempRect.set(contentRect.left - ex * 0.5f, contentRect.top - ex * 0.15f + sdy,
                    contentRect.right + ex * 0.5f, contentRect.bottom + ex * 0.55f + sdy);
            // 落影走暖调基色，多层低 α 叠加：柔和且不发灰
            shadowPaint.setColor(withAlpha(colorShadowWarm, clampAlpha(Math.round(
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

        // 斜向镜面反射带（左上 → 右下）：极淡高光罩层，随按压位移一起平移
        unitMatrix.reset();
        unitMatrix.setTranslate(0f, faceDy);
        mirrorShader.setLocalMatrix(unitMatrix);
        mirrorPaint.setShader(mirrorShader);
        mirrorPaint.setAlpha(alpha);
        canvas.drawRect(faceRect.left, faceRect.top, faceRect.right, faceRect.bottom, mirrorPaint);
        mirrorPaint.setShader(null);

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
        specPaint.setAlpha(clampAlpha(Math.round((dark ? 92f : 124f) * (1f - 0.25f * pClamp) * aScale)));
        canvas.drawCircle(0f, 0f, 1f, specPaint);
        canvas.restore();

        if (innerShadowEnabled) {
            innerPaint.setShader(innerShadowShader);
            innerPaint.setAlpha(alpha);
            canvas.drawRect(faceRect.left, faceRect.top + faceH * 0.74f, faceRect.right, faceRect.bottom, innerPaint);
            innerPaint.setShader(null);
            innerPaint.setColor(withAlpha(colorOnPrimary, clampAlpha(Math.round((dark ? 58f : 102f) * aScale))));
            tempRect.set(faceRect.left + radiusPx * 0.55f, faceRect.bottom - dp(2.4f),
                    faceRect.right - radiusPx * 0.55f, faceRect.bottom - dp(0.9f));
            canvas.drawRoundRect(tempRect, dp(0.75f), dp(0.75f), innerPaint);
        }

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

        // 4) 轮廓四层：外侧极细暗边 → 亮边 → 亮边内侧极窄冷色折射 → 底边极淡暗边
        // 4a) 外侧极细暗边（暖调）：落在圆角轮廓外侧 0.3~1.3dp，与亮边之间留一道极窄阴影缝
        float edgeOut = dp(0.8f);
        outerEdgePaint.setColor(withAlpha(colorShadowWarm,
                clampAlpha(Math.round((dark ? 42f : 30f) * aScale))));
        outerEdgePaint.setStrokeWidth(dp(1f));
        tempRect.set(faceRect.left - edgeOut, faceRect.top - edgeOut,
                faceRect.right + edgeOut, faceRect.bottom + edgeOut);
        canvas.drawRoundRect(tempRect, radiusPx + edgeOut, radiusPx + edgeOut, outerEdgePaint);

        // 4b) 亮边：顶边最亮、侧边次之、底边渐弱
        rimPaint.setShader(rimShader);
        rimPaint.setStrokeWidth(rimWidthDp > 0f ? dp(rimWidthDp) : dp(dark ? 1.7f : 1.6f));
        rimPaint.setAlpha(clampAlpha(Math.round(255f * rimStrength * aScale)));
        canvas.drawPath(facePath, rimPaint);
        rimPaint.setShader(null);

        // 4c) 亮边内侧一道极窄冷色折射；4d) 底边一道极淡暗边（形成厚度感）
        canvas.save();
        canvas.clipPath(facePath);
        refractPaint.setColor(withAlpha(colorRefract,
                clampAlpha(Math.round((dark ? 18f : 30f) * aScale))));
        refractPaint.setStrokeWidth(dp(2.2f));
        canvas.drawPath(facePath, refractPaint);
        bottomEdgePaint.setShader(bottomEdgeShader);
        bottomEdgePaint.setAlpha(alpha);
        canvas.drawRect(faceRect.left, faceRect.bottom - dp(3.6f), faceRect.right, faceRect.bottom,
                bottomEdgePaint);
        bottomEdgePaint.setShader(null);
        canvas.restore();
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
        outerEdgePaint.setColorFilter(colorFilter);
        refractPaint.setColorFilter(colorFilter);
        bottomEdgePaint.setColorFilter(colorFilter);
        mirrorPaint.setColorFilter(colorFilter);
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
