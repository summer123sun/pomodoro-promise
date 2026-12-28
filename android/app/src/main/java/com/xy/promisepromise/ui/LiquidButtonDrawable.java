// Lucian UX/UI Prompt #001 Liquid glass button (self-drawn, adapted) · MIT License · https://lucianlabs.dev/uxui-prompt/#001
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
import android.graphics.SweepGradient;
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
 * 计时页主按钮的液态玻璃胶囊背景（PLAN-16 J2 自绘可动画 Drawable；PLAN-17 K3 液态玻璃按钮 2.0）。
 *
 * 绘制层次（由后到前）：
 *  1) 地面落影：3 层胶囊形柔影（向下 3~8dp，ink / line_strong 低 α 6~16，按压收紧变淡）；
 *  2) 厚底侧壁（lip）：整体下移 5.5dp 的胶囊，纵向渐变（番茄 tomato_dark→tomato_text；
 *     深蓝 deep→deep 叠 ink α90 压暗；中性 glass_fill→line_strong），下方再压 1dp 更暗边；
 *  3) 正面：主渐变（番茄 tomato→tomato_dark；深蓝 deep→deep_2；中性 glass_fill→card）
 *     + 顶部弧面高光（on_primary α120→32→0）+ 左上小椭圆镜面高光（on_primary α150）
 *     + 底部内阴影（glass_shadow α64）+ 底部内反射细弧（on_primary α40）；
 *  4) 内部流动（裁剪在正面胶囊内）：3 层正弦液带（第 1 层带 1.2dp on_primary α70 液面亮边）
 *     + 2 枚柔光斑 + 气泡 6 枚（半径 1.2~2.8dp，自下而上 3.2~5.6s 错相，描边 + 高光点）+ 按压指尖内发光；
 *  5) 周期斜向扫光（每 6.8s 一次，0.56s，α86）；
 *  6) 边缘流光：沿胶囊描边 1.6dp 的 SweepGradient 亮段（on_primary α 峰值 200）5.2s 绕行一圈；
 *  7) 1.25dp 内描边（rim 上亮下柔）+ 外发光 4 层（番茄 tomato / 深蓝 indigo；运行中 2.8s 呼吸；
 *     裁掉胶囊与厚底区域只保留外圈光晕）。
 *
 * 按压：onStateChange 读取 state_pressed → 正面下压 3.5dp（厚底 lip 收窄）、落影收紧变淡；
 * setHotspot(x, y) 记录按压点，在按压点画 on_primary 指尖径向柔光（半径 1.4×胶囊高，α 峰值 110），
 * 松开后 260ms 淡出；松开 380ms 弹性回位（按压动画由 ticker 驱动，无额外长驻动画器）。
 * setUrgent(boolean)：运行且剩 ≤10s 时外发光与边缘流光 0.8s 快脉冲并改 tomato 色，取消后复原。
 *
 * 动效控制：实现 {@link Animatable} + {@link #setVisible} 控制单一 ticker（仅 invalidateSelf，时间相位用机时计算）；
 * 尊重 {@link Motion#animationsEnabled(Context)}，关闭时不启动 ticker 并绘制静态终态；
 * {@link #stop()} / {@link #setVisible(boolean, boolean)} 停 ticker 并取消脉冲；setFlowBoost(1.3) 运行中略快。
 *
 * 颜色全部来自 R.color.* 既有 token + alpha 派生（无硬编码色值、无新增 color token）；
 * Paint / Shader / Path / RectF / Matrix 全部字段复用，onDraw 不分配对象。
 */
public class LiquidButtonDrawable extends Drawable implements Animatable {

    /** 番茄液态玻璃（空闲 / 暂停中 / 无当前任务）：tomato → tomato_dark，白字 */
    public static final int STYLE_TOMATO = 0;
    /** 深蓝液态玻璃（运行中「暂停任务」）：deep → deep_2，白字，与番茄环形成对比 */
    public static final int STYLE_DEEP = 1;
    /** 中性液态玻璃（备用）：glass_fill → card，ink 字 */
    public static final int STYLE_NEUTRAL = 2;

    /** 视图内留白：顶部 3dp / 左右 5dp / 底部 10dp（胶囊正面高约 61dp、圆角 ≈ 30.5dp） */
    private static final float INSET_X_DP = 5f;
    private static final float INSET_TOP_DP = 3f;
    private static final float INSET_BOTTOM_DP = 10f;
    private static final float RADIUS_DP = 30.5f;
    /** 厚底侧壁（lip）下移量 / 底部更暗边 / 按压正面下压量 */
    private static final float LIP_OFFSET_DP = 5.5f;
    private static final float LIP_EDGE_DP = 1f;
    private static final float PRESS_DOWN_DP = 3.5f;
    private static final float RIM_WIDTH_DP = 1.25f;
    private static final float RIM_INSET_DP = 0.75f;

    private static final long TICKER_FRAME_MS = 8000L;
    private static final long PULSE_MS = 450L;
    /** 按压：按下 130ms Decelerate 下压，松开 380ms 弹性回位；指尖内发光松开后 260ms 淡出 */
    private static final long PRESS_IN_MS = 130L;
    private static final long PRESS_OUT_MS = 380L;
    private static final long HOTSPOT_FADE_MS = 260L;
    private static final float HOTSPOT_RADIUS_FACTOR = 1.4f;
    private static final int HOTSPOT_ALPHA = 110;

    /** 地面落影：3 层胶囊形柔影（向下 3~8dp，ink / line_strong 低 α 6~16） */
    private static final int SHADOW_LAYERS = 3;
    private static final float[] SHADOW_EXPAND_DP = { 3.0f, 1.6f, 0.6f };
    private static final float[] SHADOW_DY_DP = { 8.0f, 5.5f, 3.5f };
    private static final int[] SHADOW_ALPHA = { 6, 10, 16 };
    private static final float PRESS_SHADOW_FACTOR = 0.35f;

    /** 内部流动：3 层正弦液带（第 3 层与第 2 层反向；基准线比例 / 振幅 dp / 波长 = 宽 × 比例 / 周期 s / 相位 / 方向 / α 系数） */
    private static final int WAVE_COUNT = 3;
    private static final float[] WAVE_BASE_FRAC = { 0.68f, 0.50f, 0.34f };
    private static final float[] WAVE_AMP_DP = { 3.2f, 2.2f, 1.8f };
    private static final float[] WAVE_LEN_FRAC = { 0.62f, 0.46f, 0.54f };
    private static final float[] WAVE_PERIOD_S = { 4.8f, 5.8f, 6.6f };
    private static final float[] WAVE_PHASE = { 0.3f, 2.4f, 4.1f };
    private static final float[] WAVE_DIR = { 1f, -1f, 1f };
    private static final float[] WAVE_ALPHA = { 1f, 0.78f, 0.62f };
    /** 第一层波峰液面亮边：1.2dp on_primary α70 */
    private static final float WAVE_CREST_DP = 1.2f;
    private static final int WAVE_CREST_ALPHA = 70;

    /** 柔光斑：2 枚径向渐变缓慢游移（半径 = 胶囊高 × 比例 / 周期 s / 相位 / 峰值 α） */
    private static final int BLOB_COUNT = 2;
    private static final float[] BLOB_RADIUS_FRAC = { 1.05f, 0.78f };
    private static final float[] BLOB_PERIOD_S = { 8.6f, 9.6f };
    private static final float[] BLOB_PHASE = { 0.4f, 2.9f };
    private static final int[] BLOB_ALPHA = { 62, 44 };

    /** 气泡：6 枚（半径 1.2~2.8dp，自下而上 3.2~5.6s 错相，两端淡入淡出，描边 on_primary α80 + 高光点） */
    private static final int BUBBLE_COUNT = 6;
    private static final float[] BUBBLE_RADIUS_DP = { 2.8f, 1.8f, 2.4f, 1.2f, 2.0f, 1.5f };
    private static final float[] BUBBLE_PERIOD_S = { 5.6f, 4.4f, 5.0f, 3.2f, 4.8f, 3.8f };
    private static final float[] BUBBLE_PHASE = { 0.00f, 0.36f, 0.63f, 0.15f, 0.82f, 0.50f };
    private static final float[] BUBBLE_X_FRAC = { 0.16f, 0.32f, 0.47f, 0.61f, 0.74f, 0.86f };
    private static final float BUBBLE_SWAY_DP = 2.4f;
    private static final float BUBBLE_FADE_EDGE = 0.16f;
    private static final int BUBBLE_RING_ALPHA = 80;
    private static final int BUBBLE_DOT_ALPHA = 170;

    /** 周期斜向扫光：每 6.8s 一次，每次 0.56s，低 α；首轮延迟 2.4s（避开入场 240ms 的一次高光） */
    private static final float SWEEP_PERIOD_S = 6.8f;
    private static final float SWEEP_DURATION_S = 0.56f;
    private static final float SWEEP_DELAY_S = 2.4f;
    private static final float SWEEP_BAND_FRAC = 0.36f;
    private static final int SWEEP_ALPHA = 86;

    /** 边缘流光：沿胶囊描边 1.6dp 的 SweepGradient 亮段，on_primary α 峰值 200，5.2s 绕行一圈 */
    private static final float EDGE_FLOW_WIDTH_DP = 1.6f;
    private static final float EDGE_FLOW_PERIOD_S = 5.2f;
    private static final int EDGE_FLOW_ALPHA = 200;
    /** 紧急（运行且剩 ≤10s）：外发光与边缘流光 0.8s 快脉冲 + tomato 色 */
    private static final float URGENT_PERIOD_S = 0.8f;

    /** 外发光：4 层向外扩散的低 α 圆角（由大到小，α 递增形成柔边；运行中 2.8s 呼吸） */
    private static final int GLOW_STEPS = 4;
    private static final float[] GLOW_EXPAND_DP = { 4f, 3f, 2f, 1f };
    private static final int[] GLOW_ALPHA = { 14, 20, 28, 40 };
    private static final float GLOW_BREATH_PERIOD_S = 2.8f;
    private static final float GLOW_BREATH_AMP = 0.16f;

    // ---- L5：番茄果肉高光 + 顶部玻璃亮边 + 慢移透镜高光 ----
    private static final int PULP_ALPHA = 42;
    private static final float PULP_DRIFT_S = 11.0f;
    private static final float PULP_R_FACTOR = 0.86f;
    private static final float TOP_EDGE_WIDTH_DP = 1.2f;
    private static final float LENS_PERIOD_S = 9.0f;
    private static final float LENS_W_FRAC = 0.26f;
    private static final float LENS_H_DP = 4.6f;
    private static final int LENS_ALPHA_MIN = 50;
    private static final int LENS_ALPHA_MAX = 70;
    private static final int RIGHT_BOTTOM_REFL_ALPHA = 72;

    private final Context appContext;
    private final float density;

    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgeDarkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint lipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specularPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint crestPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubblePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hotspotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sweepPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ripplePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgeFlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint topEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pulpPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path capsulePath = new Path();
    private final Path lipPath = new Path();
    private final Path wavePath = new Path();
    private final Path crestPath = new Path();
    private final RectF capRect = new RectF();
    private final RectF rimRect = new RectF();
    private final RectF glowRect = new RectF();
    private final RectF rippleRect = new RectF();
    private final RectF shadowRect = new RectF();
    private final RectF arcRect = new RectF();
    private final RectF specRect = new RectF();
    private final Matrix tmpMatrix = new Matrix();

    private final float[] waveLength = new float[WAVE_COUNT];
    private final float[] waveAmp = new float[WAVE_COUNT];
    private final RadialGradient[] blobShaders = new RadialGradient[BLOB_COUNT];
    private final float[] blobRadii = new float[BLOB_COUNT];

    private LinearGradient baseShader;
    private LinearGradient glossShader;
    private LinearGradient shadeShader;
    private LinearGradient lipShader;
    private LinearGradient waveShader;
    private LinearGradient rimShader;
    private LinearGradient topEdgeShader;
    private LinearGradient sweepShader;
    private SweepGradient edgeFlowShader;
    private SweepGradient edgeFlowUrgentShader;
    private RadialGradient hotspotShader;
    private RadialGradient specularShader;
    private RadialGradient pulpShader;
    private float sweepBandW;
    private float capRadius;
    private float rimRadius;
    private boolean geometryReady;

    private int style = STYLE_TOMATO;
    private int colorStart;
    private int colorEnd;
    private int colorGlow;
    private int colorRim;
    private int colorMilk;
    private int colorSweep;
    private int colorShadow;
    private int colorText;
    private int colorLipStart;
    private int colorLipEnd;
    private int colorInk;
    private int colorLineStrong;
    private int colorTomato;

    private int alpha = 255;
    private float flowBoost = 1f;
    private boolean urgent;

    private boolean visible;
    private boolean animRequested = true;
    private boolean animationsOn = true;
    private long startMs;
    private ValueAnimator ticker;

    private float pulseP;
    private float pulseStrength = 1f;
    private ValueAnimator pulseAnim;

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
    /** 最近一次触摸热点（View 自动回传的 setHotspot 坐标） */
    private float hotspotX;
    private float hotspotY;
    private boolean hotspotValid;

    public LiquidButtonDrawable(Context context) {
        appContext = context.getApplicationContext();
        density = context.getResources().getDisplayMetrics().density;
        shadowPaint.setStyle(Paint.Style.FILL);
        edgeDarkPaint.setStyle(Paint.Style.FILL);
        lipPaint.setStyle(Paint.Style.FILL);
        basePaint.setStyle(Paint.Style.FILL);
        glossPaint.setStyle(Paint.Style.FILL);
        shadePaint.setStyle(Paint.Style.FILL);
        specularPaint.setStyle(Paint.Style.FILL);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeWidth(1.2f * density);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        wavePaint.setStyle(Paint.Style.FILL);
        crestPaint.setStyle(Paint.Style.STROKE);
        crestPaint.setStrokeWidth(WAVE_CREST_DP * density);
        crestPaint.setStrokeCap(Paint.Cap.ROUND);
        crestPaint.setStrokeJoin(Paint.Join.ROUND);
        blobPaint.setStyle(Paint.Style.FILL);
        bubblePaint.setStyle(Paint.Style.STROKE);
        bubblePaint.setStrokeWidth(1.0f * density);
        bubbleDotPaint.setStyle(Paint.Style.FILL);
        hotspotPaint.setStyle(Paint.Style.FILL);
        sweepPaint.setStyle(Paint.Style.FILL);
        ripplePaint.setStyle(Paint.Style.STROKE);
        ripplePaint.setStrokeWidth(1.4f * density);
        edgeFlowPaint.setStyle(Paint.Style.STROKE);
        edgeFlowPaint.setStrokeWidth(EDGE_FLOW_WIDTH_DP * density);
        edgeFlowPaint.setStrokeCap(Paint.Cap.ROUND);
        edgeFlowPaint.setStrokeJoin(Paint.Join.ROUND);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(RIM_WIDTH_DP * density);
        topEdgePaint.setStyle(Paint.Style.STROKE);
        topEdgePaint.setStrokeWidth(TOP_EDGE_WIDTH_DP * density);
        topEdgePaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStyle(Paint.Style.FILL);
        loadPalette();
    }

    /** 切换玻璃配色（番茄 / 深蓝 / 中性）；返回是否发生变化。 */
    public boolean setStyle(int style) {
        int next = (style == STYLE_DEEP || style == STYLE_NEUTRAL) ? style : STYLE_TOMATO;
        if (next == this.style) return false;
        this.style = next;
        loadPalette();
        rebuildShaders();
        invalidateSelf();
        return true;
    }

    public int getStyle() {
        return style;
    }

    /** 按当前底色调返回可读文字 / 图标颜色（番茄 / 深蓝 = on_primary，中性 = ink）。 */
    public int getTextColor() {
        return colorText;
    }

    /** 运行中流速略快（1.3）；其余状态 1.0。 */
    public void setFlowBoost(float boost) {
        float clamped = Math.max(0.25f, Math.min(3f, boost));
        if (clamped == flowBoost) return;
        flowBoost = clamped;
        if (ticker == null) invalidateSelf();
    }

    /** 运行且剩余 ≤10s：外发光与边缘流光 0.8s 快脉冲并改 tomato 色；取消后复原。 */
    public void setUrgent(boolean urgent) {
        if (this.urgent == urgent) return;
        this.urgent = urgent;
        invalidateSelf();
    }

    /** 状态切换（开始 / 暂停 / 继续）：触发一次 450ms 液面涌动 + 波纹脉冲。 */
    public void pulse() {
        triggerPulse(0.72f);
    }

    /** 开始 / 继续：更强的液面涌动脉冲。 */
    public void burst() {
        triggerPulse(1f);
    }

    private void triggerPulse(float strength) {
        if (!Motion.animationsEnabled(appContext)) {
            cancelPulse();
            invalidateSelf();
            return;
        }
        cancelPulse();
        pulseStrength = strength;
        pulseP = 0.0001f;
        pulseAnim = ValueAnimator.ofFloat(0f, 1f);
        pulseAnim.setDuration(PULSE_MS);
        pulseAnim.setInterpolator(new DecelerateInterpolator());
        pulseAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                pulseP = (Float) animation.getAnimatedValue();
                invalidateSelf();
            }
        });
        pulseAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (pulseAnim == animation) {
                    pulseAnim = null;
                    pulseP = 0f;
                    invalidateSelf();
                }
            }
        });
        pulseAnim.start();
        invalidateSelf();
    }

    private void cancelPulse() {
        ValueAnimator anim = pulseAnim;
        pulseAnim = null;
        if (anim != null) anim.cancel();
        pulseP = 0f;
    }

    // ---------------- 按压 / 指尖内发光状态 ----------------

    @Override
    protected boolean onStateChange(int[] state) {
        boolean pressedNow = false;
        if (state != null) {
            for (int i = 0; i < state.length; i++) {
                if (state[i] == android.R.attr.state_pressed) {
                    pressedNow = true;
                    break;
                }
            }
        }
        boolean changed = super.onStateChange(state);
        if (pressedNow != pressed) {
            long now = SystemClock.uptimeMillis();
            pressFrom = pressAnimValue(now);
            pressStartMs = now;
            pressTarget = pressedNow ? 1f : 0f;
            pressDurationMs = pressedNow ? PRESS_IN_MS : PRESS_OUT_MS;
            pressSpring = !pressedNow;
            glowFrom = glowAnimValue(now);
            glowStartMs = now;
            glowTarget = pressedNow ? 1f : 0f;
            glowDurationMs = pressedNow ? PRESS_IN_MS : HOTSPOT_FADE_MS;
            pressed = pressedNow;
            changed = true;
            invalidateSelf();
        }
        return changed;
    }

    @Override
    public void setHotspot(float x, float y) {
        super.setHotspot(x, y);
        hotspotX = x;
        hotspotY = y;
        hotspotValid = true;
        if (pressed) invalidateSelf();
    }

    private float pressAnimValue(long now) {
        if (!animationsOn || pressDurationMs <= 0L) return pressTarget;
        long dt = now - pressStartMs;
        if (dt <= 0L) return pressFrom;
        if (dt >= pressDurationMs) return pressTarget;
        float x = (float) dt / (float) pressDurationMs;
        final float eased;
        if (pressSpring) {
            // 松开弹性回位：与 lucian #007 相同的过冲曲线（轻微上弹后归位）
            float u = x - 1f;
            eased = 1f + 2.2f * u * u * u + 1.2f * u * u;
        } else {
            // 按下 Decelerate
            float inv = 1f - x;
            eased = 1f - inv * inv;
        }
        return pressFrom + (pressTarget - pressFrom) * eased;
    }

    private float glowAnimValue(long now) {
        if (!animationsOn || glowDurationMs <= 0L) return glowTarget;
        long dt = now - glowStartMs;
        if (dt <= 0L) return glowFrom;
        if (dt >= glowDurationMs) return glowTarget;
        float x = (float) dt / (float) glowDurationMs;
        float inv = 1f - x;
        float eased = 1f - inv * inv;
        return glowFrom + (glowTarget - glowFrom) * eased;
    }

    // ---------------- Animatable + 可见性控制 ----------------

    @Override
    public void start() {
        if (!animRequested) {
            animRequested = true;
            updateTicker();
        }
    }

    @Override
    public void stop() {
        if (animRequested) {
            animRequested = false;
            cancelPulse();
            updateTicker();
        }
    }

    @Override
    public boolean isRunning() {
        return ticker != null;
    }

    @Override
    public boolean setVisible(boolean visible, boolean restart) {
        boolean changed = super.setVisible(visible, restart);
        this.visible = visible;
        if (!visible) cancelPulse();
        updateTicker();
        if (changed) invalidateSelf();
        return changed;
    }

    private void updateTicker() {
        animationsOn = Motion.animationsEnabled(appContext);
        if (visible && animRequested && animationsOn) {
            startTicker();
        } else {
            stopTicker();
        }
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

    // ---------------- 几何 / 调色 / Shader ----------------

    private void loadPalette() {
        final int startRes;
        final int endRes;
        final int glowRes;
        final int rimRes;
        final int sweepRes;
        final int textRes;
        final int lipStartRes;
        final int lipEndRes;
        if (style == STYLE_DEEP) {
            startRes = R.color.deep;
            endRes = R.color.deep_2;
            glowRes = R.color.indigo;
            rimRes = R.color.on_primary;
            sweepRes = R.color.glass_hi;
            textRes = R.color.on_primary;
            lipStartRes = R.color.deep;
            lipEndRes = R.color.deep; // 之后叠 ink α90 压暗
        } else if (style == STYLE_NEUTRAL) {
            startRes = R.color.glass_fill;
            endRes = R.color.card;
            glowRes = R.color.indigo;
            rimRes = R.color.line_strong;
            sweepRes = R.color.glass_hi;
            textRes = R.color.ink;
            lipStartRes = R.color.glass_fill;
            lipEndRes = R.color.line_strong;
        } else {
            startRes = R.color.tomato;
            endRes = R.color.tomato_dark;
            glowRes = R.color.tomato;
            rimRes = R.color.on_primary;
            sweepRes = R.color.glass_hi;
            textRes = R.color.on_primary;
            lipStartRes = R.color.tomato_dark;
            lipEndRes = R.color.tomato_text;
        }
        colorStart = ContextCompat.getColor(appContext, startRes);
        colorEnd = ContextCompat.getColor(appContext, endRes);
        colorGlow = ContextCompat.getColor(appContext, glowRes);
        colorRim = ContextCompat.getColor(appContext, rimRes);
        colorMilk = ContextCompat.getColor(appContext, R.color.on_primary);
        colorSweep = ContextCompat.getColor(appContext, sweepRes);
        colorShadow = ContextCompat.getColor(appContext, R.color.glass_shadow);
        colorText = ContextCompat.getColor(appContext, textRes);
        colorInk = ContextCompat.getColor(appContext, R.color.ink);
        colorLineStrong = ContextCompat.getColor(appContext, R.color.line_strong);
        colorTomato = ContextCompat.getColor(appContext, R.color.tomato);
        colorLipStart = ContextCompat.getColor(appContext, lipStartRes);
        colorLipEnd = ContextCompat.getColor(appContext, lipEndRes);
        if (style == STYLE_DEEP) {
            colorLipEnd = blendColor(colorInk, 90, colorLipEnd);
        }
        crestPaint.setColor(colorMilk);
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        geometryReady = bounds.width() > 0 && bounds.height() > 0;
        if (!geometryReady) return;
        float insetX = INSET_X_DP * density;
        float insetTop = INSET_TOP_DP * density;
        float insetBottom = INSET_BOTTOM_DP * density;
        capRect.set(bounds.left + insetX, bounds.top + insetTop,
                bounds.right - insetX, bounds.bottom - insetBottom);
        if (capRect.width() <= 0f || capRect.height() <= 0f) {
            geometryReady = false;
            return;
        }
        capRadius = Math.min(RADIUS_DP * density,
                Math.min(capRect.width(), capRect.height()) * 0.5f);
        capsulePath.reset();
        capsulePath.addRoundRect(capRect, capRadius, capRadius, Path.Direction.CW);
        lipPath.reset();
        lipPath.addRoundRect(capRect.left, capRect.top + LIP_OFFSET_DP * density,
                capRect.right, capRect.bottom + LIP_OFFSET_DP * density,
                capRadius, capRadius, Path.Direction.CW);
        float rimInset = RIM_INSET_DP * density;
        rimRect.set(capRect.left + rimInset, capRect.top + rimInset,
                capRect.right - rimInset, capRect.bottom - rimInset);
        rimRadius = Math.max(0f, capRadius - rimInset);
        rebuildShaders();
    }

    private void rebuildShaders() {
        if (!geometryReady) return;
        final float l = capRect.left;
        final float t = capRect.top;
        final float r = capRect.right;
        final float b = capRect.bottom;
        final float w = capRect.width();
        final float h = capRect.height();
        final float cx = capRect.centerX();
        final float cy = capRect.centerY();
        baseShader = new LinearGradient(l, t, l + w * 0.35f, b,
                new int[]{ colorStart, colorEnd },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        glossShader = new LinearGradient(l, t, l, t + h * 0.56f,
                new int[]{ withAlpha(colorMilk, 120), withAlpha(colorMilk, 32), withAlpha(colorMilk, 0) },
                new float[]{ 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
        shadeShader = new LinearGradient(l, t + h * 0.52f, l, b,
                new int[]{ withAlpha(colorShadow, 0), withAlpha(colorShadow, 64) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        lipShader = new LinearGradient(l, t, l, b,
                new int[]{ colorLipStart, colorLipEnd },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        waveShader = new LinearGradient(l, t, l, b,
                new int[]{ withAlpha(colorMilk, 0), withAlpha(colorMilk, 22), withAlpha(colorMilk, 46),
                        withAlpha(colorMilk, 38), withAlpha(colorMilk, 16) },
                new float[]{ 0f, 0.30f, 0.62f, 0.85f, 1f }, Shader.TileMode.CLAMP);
        rimShader = new LinearGradient(l, t, l, b,
                new int[]{ withAlpha(colorRim, 168), withAlpha(colorRim, 54),
                        withAlpha(colorRim, 34), withAlpha(colorRim, 92) },
                new float[]{ 0f, 0.45f, 0.78f, 1f }, Shader.TileMode.CLAMP);
        topEdgeShader = new LinearGradient(l, t, r, t,
                new int[]{ withAlpha(colorMilk, 0), withAlpha(colorMilk, 120), withAlpha(colorMilk, 200),
                        withAlpha(colorMilk, 160), withAlpha(colorMilk, 0) },
                new float[]{ 0f, 0.16f, 0.42f, 0.78f, 1f }, Shader.TileMode.CLAMP);
        pulpShader = new RadialGradient(0f, 0f, 1f,
                new int[] { withAlpha(colorMilk, PULP_ALPHA), withAlpha(colorMilk, 0) },
                new float[] { 0f, 1f }, Shader.TileMode.CLAMP);
        sweepBandW = w * SWEEP_BAND_FRAC;
        sweepShader = new LinearGradient(-sweepBandW * 0.5f, 0f, sweepBandW * 0.5f, 0f,
                new int[]{ withAlpha(colorSweep, 0), withAlpha(colorSweep, 255), withAlpha(colorSweep, 0) },
                new float[]{ 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
        float[] flowPos = { 0f, 0.07f, 0.15f, 0.25f, 1f };
        edgeFlowShader = new SweepGradient(cx, cy,
                new int[]{ withAlpha(colorMilk, 0), withAlpha(colorMilk, 150), withAlpha(colorMilk, 255),
                        withAlpha(colorMilk, 0), withAlpha(colorMilk, 0) },
                flowPos);
        edgeFlowUrgentShader = new SweepGradient(cx, cy,
                new int[]{ withAlpha(colorTomato, 0), withAlpha(colorTomato, 150), withAlpha(colorTomato, 255),
                        withAlpha(colorTomato, 0), withAlpha(colorTomato, 0) },
                flowPos);
        hotspotShader = new RadialGradient(0f, 0f, 1f,
                new int[]{ withAlpha(colorMilk, 255), withAlpha(colorMilk, 120), withAlpha(colorMilk, 0) },
                new float[]{ 0f, 0.55f, 1f }, Shader.TileMode.CLAMP);
        specularShader = new RadialGradient(0f, 0f, 1f,
                new int[]{ withAlpha(colorMilk, 255), withAlpha(colorMilk, 0) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        for (int i = 0; i < WAVE_COUNT; i++) {
            waveLength[i] = Math.max(1f, w * WAVE_LEN_FRAC[i]);
            waveAmp[i] = WAVE_AMP_DP[i] * density;
        }
        for (int i = 0; i < BLOB_COUNT; i++) {
            blobRadii[i] = Math.max(1f, h * BLOB_RADIUS_FRAC[i]);
            blobShaders[i] = new RadialGradient(0f, 0f, blobRadii[i],
                    new int[]{ withAlpha(colorMilk, 255), withAlpha(colorMilk, 0) },
                    new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        }
    }

    // ---------------- 绘制（onDraw 不分配对象） ----------------

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect bounds = getBounds();
        if (!geometryReady || bounds.isEmpty()) return;
        final long now = SystemClock.uptimeMillis();
        final boolean animating = animationsOn && ticker != null;
        final float t = animating ? (now - startMs) / 1000f : 0f;
        final float flowT = animating ? t * flowBoost : 0f;
        final float alphaScale = alpha / 255f;
        final float w = capRect.width();
        final float h = capRect.height();
        final float cx = capRect.centerX();
        final float cy = capRect.centerY();
        final float surge = (pulseP > 0f && pulseP < 1f)
                ? (float) Math.sin(Math.PI * pulseP) * pulseStrength : 0f;

        // 按压 / 指尖发光进度（ticker 驱动；动画关闭或停 ticker 时直接落终态）
        final float pressRaw = animating ? clampPress(pressAnimValue(now)) : pressTarget;
        final float press01 = Math.max(0f, Math.min(1f, pressRaw));
        final float pressT = pressRaw * PRESS_DOWN_DP * density;
        final float lipOffset = (LIP_OFFSET_DP - PRESS_DOWN_DP * pressRaw) * density;
        final float glowLevel = animating
                ? Math.max(0f, Math.min(1f, glowAnimValue(now))) : glowTarget;

        // 紧急 0.8s 快脉冲 / 运行中 2.8s 外发光呼吸
        final float urgentPulse;
        if (urgent) {
            urgentPulse = animating
                    ? 0.55f + 0.45f * (0.5f + 0.5f * (float) Math.sin(
                            2.0 * Math.PI * t / URGENT_PERIOD_S))
                    : 1f;
        } else {
            urgentPulse = 1f;
        }
        final boolean running = flowBoost > 1.05f;
        final float glowBreath = (animating && running && !urgent)
                ? 1f + GLOW_BREATH_AMP * (float) Math.sin(2.0 * Math.PI * t / GLOW_BREATH_PERIOD_S)
                : 1f;

        // ① 地面落影：3 层胶囊形柔影（按压收紧变淡）
        final float shadowScale = 1f - PRESS_SHADOW_FACTOR * press01;
        for (int i = 0; i < SHADOW_LAYERS; i++) {
            float expand = SHADOW_EXPAND_DP[i] * density;
            float dy = SHADOW_DY_DP[i] * density * shadowScale;
            shadowRect.set(capRect.left - expand, capRect.top - expand * 0.4f + dy,
                    capRect.right + expand, capRect.bottom + expand * 0.5f + dy);
            shadowPaint.setColor(i == SHADOW_LAYERS - 1 ? colorLineStrong : colorInk);
            shadowPaint.setAlpha(clampAlpha(Math.round(SHADOW_ALPHA[i] * alphaScale * shadowScale)));
            canvas.drawRoundRect(shadowRect, capRadius + expand, capRadius + expand, shadowPaint);
        }

        // ② 厚底侧壁（lip）：下方 1dp 更暗边 + 下移 lipOffset 的胶囊侧壁
        canvas.save();
        canvas.translate(0f, lipOffset + LIP_EDGE_DP * density);
        edgeDarkPaint.setColor(colorInk);
        edgeDarkPaint.setAlpha(clampAlpha(Math.round(72 * alphaScale)));
        canvas.drawRoundRect(capRect, capRadius, capRadius, edgeDarkPaint);
        canvas.restore();

        canvas.save();
        canvas.translate(0f, lipOffset);
        lipPaint.setShader(lipShader);
        lipPaint.setAlpha(alpha);
        canvas.drawRoundRect(capRect, capRadius, capRadius, lipPaint);
        lipPaint.setShader(null);
        canvas.restore();

        // ③ 正面 + ④ 内部流动 + ⑤ 扫光 + 脉冲波纹（裁剪在正面胶囊内）
        int faceSave = canvas.save();
        canvas.translate(0f, pressT);

        basePaint.setShader(baseShader);
        basePaint.setAlpha(alpha);
        canvas.drawRoundRect(capRect, capRadius, capRadius, basePaint);
        basePaint.setShader(null);

        int clipSave = canvas.save();
        canvas.clipPath(capsulePath);

        // 顶部弧面高光
        glossPaint.setShader(glossShader);
        glossPaint.setAlpha(alpha);
        canvas.drawRoundRect(capRect, capRadius, capRadius, glossPaint);
        glossPaint.setShader(null);

        // 底部内阴影（glass_shadow α64）
        shadePaint.setShader(shadeShader);
        shadePaint.setAlpha(alpha);
        canvas.drawRoundRect(capRect, capRadius, capRadius, shadePaint);
        shadePaint.setShader(null);

        // L5：番茄果肉高光（白色柔光在按钮内缓慢漂移；flowBoost 同步，不分配）
        if (pulpShader != null) {
            final float pulpScale = alphaScale * (1f + 0.4f * surge);
            final float px = capRect.left + capRect.width() * (0.32f
                    + 0.14f * (float) Math.sin(2.0 * Math.PI * flowT / PULP_DRIFT_S));
            final float py = capRect.top + capRect.height() * (0.44f
                    + 0.10f * (float) Math.cos(2.0 * Math.PI * flowT / (PULP_DRIFT_S * 1.3f)));
            final float pr = Math.max(capRect.height() * 1.25f, capRect.width() * PULP_R_FACTOR);
            tmpMatrix.reset();
            tmpMatrix.setScale(pr, pr);
            tmpMatrix.postTranslate(px, py);
            pulpShader.setLocalMatrix(tmpMatrix);
            pulpPaint.setShader(pulpShader);
            pulpPaint.setAlpha(clampAlpha(Math.round(255f * pulpScale)));
            canvas.drawCircle(px, py, pr, pulpPaint);
            pulpPaint.setShader(null);
        }

        // 左上小椭圆镜面高光（on_primary α150）
        final float specW = Math.max(24f * density, w * 0.32f);
        final float specH = Math.max(4f * density, h * 0.17f);
        final float specCx = capRect.left + 14f * density + specW * 0.5f;
        final float specCy = capRect.top + 5f * density + specH * 0.5f;
        tmpMatrix.reset();
        tmpMatrix.postScale(specW * 0.5f, specH * 0.5f);
        tmpMatrix.postTranslate(specCx, specCy);
        specularShader.setLocalMatrix(tmpMatrix);
        specRect.set(specCx - specW * 0.5f, specCy - specH * 0.5f,
                specCx + specW * 0.5f, specCy + specH * 0.5f);
        specularPaint.setShader(specularShader);
        specularPaint.setAlpha(clampAlpha(Math.round(150 * alphaScale)));
        canvas.drawOval(specRect, specularPaint);
        specularPaint.setShader(null);

        // 底部内反射细弧（on_primary α40）
        final float arcInset = 2.4f * density;
        arcRect.set(capRect.left + arcInset, capRect.top + arcInset,
                capRect.right - arcInset, capRect.bottom - arcInset);
        arcPaint.setColor(colorMilk);
        arcPaint.setAlpha(clampAlpha(Math.round(40 * alphaScale)));
        canvas.drawArc(arcRect, 25f, 130f, false, arcPaint);

        // L4：强化顶部玻璃亮边（1.2dp on_primary α≈200 上缘细线）
        final float edgeY = capRect.top + 0.9f * density;
        topEdgePaint.setShader(topEdgeShader);
        topEdgePaint.setAlpha(alpha);
        canvas.drawLine(capRect.left + capRadius * 0.42f, edgeY,
                capRect.right - capRadius * 0.42f, edgeY, topEdgePaint);
        topEdgePaint.setShader(null);

        // L4：右下内圈反光（on_primary α≈72）
        final float rbInset = 1.8f * density;
        arcRect.set(capRect.left + rbInset, capRect.top + rbInset,
                capRect.right - rbInset, capRect.bottom - rbInset);
        arcPaint.setColor(colorMilk);
        arcPaint.setAlpha(clampAlpha(Math.round(RIGHT_BOTTOM_REFL_ALPHA * alphaScale)));
        canvas.drawArc(arcRect, 14f, 78f, false, arcPaint);

        // L4：慢移透镜高光椭圆（沿上缘慢移，on_primary α 50~70，增强通透感）
        final float lensPhase = (float) (2.0 * Math.PI) * t / LENS_PERIOD_S;
        final float lensCx = capRect.left + w * (0.5f + 0.27f * (float) Math.sin(lensPhase));
        final float lensCy = capRect.top + h * 0.20f;
        final float lensW = w * LENS_W_FRAC;
        final float lensH = LENS_H_DP * density;
        final float lensK = 0.5f + 0.5f * (float) Math.sin(lensPhase + 1.2f);
        tmpMatrix.reset();
        tmpMatrix.postScale(lensW * 0.5f, lensH * 0.5f);
        tmpMatrix.postTranslate(lensCx, lensCy);
        specularShader.setLocalMatrix(tmpMatrix);
        specRect.set(lensCx - lensW * 0.5f, lensCy - lensH * 0.5f,
                lensCx + lensW * 0.5f, lensCy + lensH * 0.5f);
        specularPaint.setShader(specularShader);
        specularPaint.setAlpha(clampAlpha(Math.round(
                (LENS_ALPHA_MIN + (LENS_ALPHA_MAX - LENS_ALPHA_MIN) * lensK) * alphaScale)));
        canvas.drawOval(specRect, specularPaint);
        specularPaint.setShader(null);

        // 内部流动：3 层正弦液带（第 1 层带液面亮边）
        wavePaint.setShader(waveShader);
        for (int i = 0; i < WAVE_COUNT; i++) {
            float phase = WAVE_PHASE[i]
                    + WAVE_DIR[i] * (float) (2.0 * Math.PI) * flowT / WAVE_PERIOD_S[i]
                    + WAVE_DIR[i] * surge * 1.5f;
            float baseY = capRect.top + h * WAVE_BASE_FRAC[i] - surge * 1.6f * density;
            float amp = waveAmp[i] * (1f + 1.7f * surge);
            buildWavePath(wavePath, i == 0 ? crestPath : null, baseY, amp, waveLength[i], phase);
            wavePaint.setAlpha(clampAlpha(Math.round(255f * WAVE_ALPHA[i] * alphaScale)));
            canvas.drawPath(wavePath, wavePaint);
            if (i == 0) {
                crestPaint.setAlpha(clampAlpha(Math.round(WAVE_CREST_ALPHA * alphaScale)));
                canvas.drawPath(crestPath, crestPaint);
            }
        }
        wavePaint.setShader(null);

        // 2 枚柔光斑
        for (int i = 0; i < BLOB_COUNT; i++) {
            float phase = (float) (2.0 * Math.PI) * flowT / BLOB_PERIOD_S[i] + BLOB_PHASE[i];
            float bx = capRect.left + w * (0.5f + 0.34f * (float) Math.sin(phase));
            float by = capRect.top + h * (0.46f + 0.20f * (float) Math.sin(phase * 0.78f + 1.1f));
            float breathe = 0.72f + 0.28f * (0.5f + 0.5f * (float) Math.sin(phase * 0.62f));
            blobPaint.setShader(blobShaders[i]);
            blobPaint.setAlpha(clampAlpha(Math.round(BLOB_ALPHA[i] * breathe * alphaScale
                    * (1f + 0.5f * surge))));
            int bs = canvas.save();
            canvas.translate(bx, by);
            canvas.drawCircle(0f, 0f, blobRadii[i], blobPaint);
            canvas.restoreToCount(bs);
        }
        blobPaint.setShader(null);

        // 气泡 6 枚：自下而上，两端淡入淡出，flowBoost 加快
        for (int i = 0; i < BUBBLE_COUNT; i++) {
            float p = flowT / BUBBLE_PERIOD_S[i] + BUBBLE_PHASE[i];
            p = p - (float) Math.floor(p);
            float fade = fadeEnds(p, BUBBLE_FADE_EDGE);
            if (fade <= 0.01f) continue;
            float r = BUBBLE_RADIUS_DP[i] * density;
            float bx = capRect.left + w * BUBBLE_X_FRAC[i]
                    + BUBBLE_SWAY_DP * density * (float) Math.sin(
                            2.0 * Math.PI * (p * 1.2f + BUBBLE_PHASE[i] * 2f));
            float by = capRect.bottom + r - p * (h + 2f * r);
            bubblePaint.setColor(colorMilk);
            bubblePaint.setAlpha(clampAlpha(Math.round(BUBBLE_RING_ALPHA * fade * alphaScale)));
            canvas.drawCircle(bx, by, r, bubblePaint);
            bubbleDotPaint.setColor(colorMilk);
            bubbleDotPaint.setAlpha(clampAlpha(Math.round(BUBBLE_DOT_ALPHA * fade * alphaScale)));
            canvas.drawCircle(bx - r * 0.32f, by - r * 0.32f,
                    Math.max(0.6f * density, r * 0.28f), bubbleDotPaint);
        }

        // 按压指尖内发光（on_primary 径向柔光，半径 1.4×胶囊高，α 峰值 110）
        if (glowLevel > 0.01f) {
            float hx = hotspotValid ? hotspotX : cx;
            float hy = (hotspotValid ? hotspotY : cy) - pressT;
            hx = Math.max(capRect.left, Math.min(capRect.right, hx));
            hy = Math.max(capRect.top, Math.min(capRect.bottom, hy));
            final float hr = HOTSPOT_RADIUS_FACTOR * h;
            tmpMatrix.reset();
            tmpMatrix.postScale(hr, hr);
            tmpMatrix.postTranslate(hx, hy);
            hotspotShader.setLocalMatrix(tmpMatrix);
            hotspotPaint.setShader(hotspotShader);
            hotspotPaint.setAlpha(clampAlpha(Math.round(HOTSPOT_ALPHA * glowLevel * alphaScale)));
            canvas.drawCircle(hx, hy, hr, hotspotPaint);
            hotspotPaint.setShader(null);
        }

        // ⑤ 周期斜向扫光
        if (animating) {
            float local = (t - SWEEP_DELAY_S) % SWEEP_PERIOD_S;
            if (local < 0f) local += SWEEP_PERIOD_S;
            if (local < SWEEP_DURATION_S) {
                float p = local / SWEEP_DURATION_S;
                float eased = 1f - (1f - p) * (1f - p);
                float travel = w + sweepBandW * 2f;
                float sx = capRect.left - sweepBandW + travel * eased;
                sweepPaint.setShader(sweepShader);
                sweepPaint.setAlpha(clampAlpha(Math.round(SWEEP_ALPHA * alphaScale)));
                int ss = canvas.save();
                canvas.rotate(-18f, cx, cy);
                canvas.translate(sx - cx, 0f);
                canvas.drawRect(cx - sweepBandW * 0.5f, capRect.top - w,
                        cx + sweepBandW * 0.5f, capRect.bottom + w, sweepPaint);
                canvas.restoreToCount(ss);
                sweepPaint.setShader(null);
            }
        }

        // 脉冲波纹（pulse / burst）
        if (pulseP > 0f && pulseP < 1f) {
            float p = pulseP;
            float insetX = (1f - p) * w * 0.46f;
            float insetY = (1f - p) * h * 0.46f;
            float left = capRect.left + insetX;
            float top = capRect.top + insetY;
            float right = capRect.right - insetX;
            float bottom = capRect.bottom - insetY;
            if (right > left + 1f && bottom > top + 1f) {
                float rr = Math.max(0f, capRadius - Math.min(insetX, insetY));
                ripplePaint.setColor(colorMilk);
                ripplePaint.setAlpha(clampAlpha(Math.round((1f - p) * 120f * pulseStrength * alphaScale)));
                rippleRect.set(left, top, right, bottom);
                canvas.drawRoundRect(rippleRect, rr, rr, ripplePaint);
            }
        }
        canvas.restoreToCount(clipSave);

        // ⑥ 边缘流光：沿胶囊描边 1.6dp SweepGradient 亮段，5.2s 绕行一圈（紧急 tomato + 0.8s 快脉冲）
        final float edgeAngle = animating ? 360f * (t / EDGE_FLOW_PERIOD_S) : 0f;
        final SweepGradient flowShader = urgent ? edgeFlowUrgentShader : edgeFlowShader;
        tmpMatrix.reset();
        tmpMatrix.postRotate(edgeAngle, cx, cy);
        flowShader.setLocalMatrix(tmpMatrix);
        edgeFlowPaint.setShader(flowShader);
        edgeFlowPaint.setAlpha(clampAlpha(Math.round(EDGE_FLOW_ALPHA * alphaScale * urgentPulse)));
        canvas.drawRoundRect(capRect, capRadius, capRadius, edgeFlowPaint);
        edgeFlowPaint.setShader(null);

        // ⑦ 1.25dp 内描边（rim 上亮下柔）
        rimPaint.setShader(rimShader);
        rimPaint.setAlpha(alpha);
        canvas.drawRoundRect(rimRect, rimRadius, rimRadius, rimPaint);
        rimPaint.setShader(null);

        canvas.restoreToCount(faceSave);

        // ⑦ 外发光 4 层（裁掉正面胶囊与厚底，只保留外圈光晕；紧急 tomato 快脉冲；运行中 2.8s 呼吸）
        int glowSave = canvas.save();
        canvas.translate(0f, pressT);
        canvas.clipOutPath(capsulePath);
        canvas.clipOutPath(lipPath);
        glowPaint.setColor(urgent ? colorTomato : colorGlow);
        for (int i = 0; i < GLOW_STEPS; i++) {
            float expand = GLOW_EXPAND_DP[i] * density;
            glowRect.set(capRect.left - expand, capRect.top - expand * 0.5f,
                    capRect.right + expand, capRect.bottom + expand);
            int ga = Math.round(GLOW_ALPHA[i] * alphaScale
                    * (1f + 0.35f * surge) * glowBreath * urgentPulse);
            glowPaint.setAlpha(clampAlpha(ga));
            canvas.drawRoundRect(glowRect, capRadius + expand, capRadius + expand, glowPaint);
        }
        canvas.restoreToCount(glowSave);
    }

    private void buildWavePath(Path fill, Path crest, float baseY, float amp, float wavelength, float phase) {
        final float left = capRect.left - 2f;
        final float right = capRect.right + 2f;
        final float bottom = capRect.bottom + 2f;
        final float k = (float) (2.0 * Math.PI) / Math.max(1f, wavelength);
        final float step = Math.max(4f * density, wavelength / 14f);
        fill.reset();
        if (crest != null) crest.reset();
        float x = left;
        float y = baseY + amp * (float) Math.sin(k * x + phase);
        fill.moveTo(x, y);
        if (crest != null) crest.moveTo(x, y);
        while (x < right) {
            x += step;
            y = baseY + amp * (float) Math.sin(k * x + phase);
            fill.lineTo(x, y);
            if (crest != null) crest.lineTo(x, y);
        }
        fill.lineTo(right, bottom);
        fill.lineTo(left, bottom);
        fill.close();
    }

    private static float fadeEnds(float p, float edge) {
        float a = Math.min(1f, p / edge);
        float b = Math.min(1f, (1f - p) / edge);
        return Math.max(0f, Math.min(a, b));
    }

    private static float clampPress(float value) {
        return Math.max(-0.15f, Math.min(1.08f, value));
    }

    private static int clampAlpha(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private static int withAlpha(int color, int a) {
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color));
    }

    /** 用 foreground（不透明度 alphaFg）叠在 background 上混出派生色（颜色仍来自既有 token）。 */
    private static int blendColor(int foreground, int alphaFg, int background) {
        float a = Math.max(0, Math.min(255, alphaFg)) / 255f;
        int r = Math.round(Color.red(foreground) * a + Color.red(background) * (1f - a));
        int g = Math.round(Color.green(foreground) * a + Color.green(background) * (1f - a));
        int b = Math.round(Color.blue(foreground) * a + Color.blue(background) * (1f - a));
        return Color.rgb(r, g, b);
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
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        shadowPaint.setColorFilter(colorFilter);
        edgeDarkPaint.setColorFilter(colorFilter);
        lipPaint.setColorFilter(colorFilter);
        basePaint.setColorFilter(colorFilter);
        glossPaint.setColorFilter(colorFilter);
        shadePaint.setColorFilter(colorFilter);
        specularPaint.setColorFilter(colorFilter);
        arcPaint.setColorFilter(colorFilter);
        wavePaint.setColorFilter(colorFilter);
        crestPaint.setColorFilter(colorFilter);
        blobPaint.setColorFilter(colorFilter);
        bubblePaint.setColorFilter(colorFilter);
        bubbleDotPaint.setColorFilter(colorFilter);
        hotspotPaint.setColorFilter(colorFilter);
        sweepPaint.setColorFilter(colorFilter);
        ripplePaint.setColorFilter(colorFilter);
        edgeFlowPaint.setColorFilter(colorFilter);
        rimPaint.setColorFilter(colorFilter);
        glowPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
