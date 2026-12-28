package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

/**
 * 计时页分层动态氛围背景（PLAN-17 §1 K1，自绘 View，两种模式同文件复用）。
 *
 * MODE_BACK（ambient_back，绘制在 today_scroll 之下，按绘制顺序）：
 *  1) 景深背光：以焦点 (fx,fy)、半径 R×1.65 的径向柔光（card α150 → α56(0.55) → 0），让圆环从纸面浮起；
 *  2) 极光旋转光环：SweepGradient 圆环（半径 R×1.18，带宽约 22dp，3 层同心描边柔边；tomato / indigo / amber 低 α 透明间隔；
 *     42s 转一圈，整体 6s 轻呼吸；旋转用 Matrix 改 shader local matrix，不重建 shader）；
 *  3) 同心涟漪：3 圈自 R×1.02 扩散到 R×1.02 + 76dp 的细环（错相 1/3，α 34 衰减到 0，线宽 1.4→2.6dp，
 *     tomato / teal / amber 轮换；周期 空闲 7.2s / 运行 5.6s / 最后 10s 2.2s；暂停静止低 α）；
 *  4) 底部草坡：后坡 ok α14 / 前坡 teal α23 两层丘坡（正弦起伏 + 极慢横向漂移）+ 前坡 6 根二次贝塞尔弯曲草叶（高 7~12dp、基部 1.2~1.6dp、α 34~38，±6°、3~4s 错相，ok_text）；
 *  5) 流云：3 朵自绘柔云（3 圆 + 椭圆），indigo / teal 极低 α，30~44s 缓慢横移 + 上下轻浮；
 *  6) 上浮光尘：12 枚柔光点自底部上浮（9~22dp/s，横向 sin 摇摆 8~26dp，尺寸 1.5~3.6dp，颜色 amber / tomato / teal / indigo 轮换，
 *     α 峰值 ≤46（按 §0 峰值上限收敛）闪烁循环；运行更亮，空闲 / 暂停稍暗）；
 *  7) 星芒：6 枚四角星分布上半与两侧，3.2~5.0s 错相闪烁（scale 0.35→1.0、α ≤70），amber / teal，极慢漂移 ±4dp。
 *
 * MODE_FRONT（ambient_front，绘制在 today_scroll 之上，整体极低 α）：
 *  - 5 枚大尺寸虚化光斑（半径 14~34dp，α 峰值 12~22，amber / tomato / teal / indigo / card，分布在四周与下半屏避开环内数字与按钮文字，
 *    21~34s 缓慢漂移 14~26dp）+ 2 枚前景小星芒闪烁（α ≤34）。
 *
 * 接口：
 *  - setFocus(cxPx, cyPx, outerRadiusPx)：ring 中心与环外半径（坐标相对 today_root），焦点未就绪时画静态终态；
 *  - setTimerState(state, urgent)：0 空闲 / 1 运行 / 2 暂停，urgent = 运行且剩 ≤10s（驱动强度与涟漪快慢）；
 *  - setScrollOffset(dy)：滚动视差（云 / 光尘 / 星芒 / 草坡按不同系数反向缓移）。
 *  - setMode(mode)：MODE_BACK / MODE_FRONT（默认 MODE_BACK，前景实例由 TodayFragment 设为 MODE_FRONT）。
 *
 * 动效与生命周期：单一 ValueAnimator ticker（仅 invalidate，相位由 SystemClock 机时计算）；
 * onAttachedToWindow / onVisibilityChanged / onWindowVisibilityChanged / onDetachedFromWindow 启停；
 * 尊重 Motion.animationsEnabled()（关闭或焦点未就绪时画静态终态 t=0，不启动 ticker）；
 * 纯装饰层：不可点击 / 不可聚焦 / importantForAccessibility=no，onTouchEvent 恒返回 false，触摸穿透到下层。
 *
 * 缓存：Paint / Path / Matrix / Shader 全部字段复用，onDraw 不分配对象；
 * 所有径向渐变均为单位半径 RadialGradient + Matrix 缩放平移；颜色全部取自 R.color.* 既有 token + alpha 派生，无硬编码色值。
 */
public class TimerAmbientView extends View {

    /** 背景层：绘制在 today_scroll 之下（圆环 / 按钮之上不覆盖）。 */
    public static final int MODE_BACK = 0;
    /** 前景层：绘制在 today_scroll 之上，极低 α 虚化光斑 + 小星芒。 */
    public static final int MODE_FRONT = 1;

    private static final int STATE_IDLE = 0;
    private static final int STATE_RUNNING = 1;
    private static final int STATE_PAUSED = 2;

    private static final float UNIT_R = 1f;
    private static final float TWO_PI = (float) (Math.PI * 2.0);
    private static final float FOCUS_FALLBACK_R_FRAC = 0.36f;
    private static final float FOCUS_FALLBACK_Y_FRAC = 0.42f;

    // ---- MODE_BACK 常量 ----
    private static final float BACKLIGHT_R_FACTOR = 1.65f;
    private static final float BACKLIGHT_HI_ALPHA = 150f;
    private static final float BACKLIGHT_MID_ALPHA = 56f;
    private static final float BACKLIGHT_MID_STOP = 0.55f;

    private static final float AURORA_PERIOD_S = 42f;
    private static final float AURORA_BREATH_S = 6f;
    private static final float AURORA_R_FACTOR = 1.18f;
    private static final float[] AURORA_LAYER_OFF_DP = { 0f, -7f, 7f };
    private static final float[] AURORA_LAYER_W_DP = { 9f, 4.5f, 4f };
    private static final float[] AURORA_LAYER_FACTOR = { 1f, 0.42f, 0.46f };

    private static final float RIPPLE_R_FACTOR = 1.02f;
    private static final float RIPPLE_SPREAD_DP = 76f;
    private static final float RIPPLE_ALPHA = 36f;
    private static final float RIPPLE_PERIOD_IDLE_S = 7.2f;
    private static final float RIPPLE_PERIOD_RUN_S = 5.6f;
    private static final float RIPPLE_PERIOD_URGENT_S = 2.2f;
    private static final int RIPPLE_COUNT = 3;

    private static final float HILL_BACK_H_DP = 98f;
    private static final float HILL_FRONT_H_DP = 53f;
    private static final float HILL_BACK_AMP1_DP = 13f;
    private static final float HILL_BACK_AMP2_DP = 5f;
    private static final float HILL_FRONT_AMP1_DP = 8f;
    private static final float HILL_FRONT_AMP2_DP = 3f;
    private static final float HILL_BACK_K1 = 0.85f;
    private static final float HILL_BACK_K2 = 1.7f;
    private static final float HILL_FRONT_K1 = 1.1f;
    private static final float HILL_FRONT_K2 = 2.1f;
    private static final float HILL_BACK_PERIOD_S = 40f;
    private static final float HILL_FRONT_PERIOD_S = 27f;
    private static final float HILL_BACK_PARALLAX = 0.035f;
    private static final float HILL_FRONT_PARALLAX = 0.06f;
    private static final int HILL_STEPS = 28;
    private static final float GRASS_SWING_DEG = 6f;
    private static final float[] GRASS_X_FRAC = { 0.10f, 0.24f, 0.40f, 0.57f, 0.72f, 0.88f };
    private static final float[] GRASS_H_DP = { 8f, 11f, 7f, 12f, 9.5f, 10.5f };
    private static final float[] GRASS_W_DP = { 1.2f, 1.5f, 1.3f, 1.6f, 1.4f, 1.2f };
    private static final float[] GRASS_ALPHA = { 36f, 38f, 34f, 37f, 35f, 36f };
    private static final float[] GRASS_BEND = { 1f, -1f, 1f, -1f, 1f, -1f };
    private static final float[] GRASS_PERIOD_S = { 3.2f, 3.8f, 3.4f, 3.6f, 4.0f, 3.1f };
    private static final float[] GRASS_PHASE = { 0.2f, 1.1f, 2.0f, 2.9f, 3.8f, 4.6f };

    private static final int CLOUD_COUNT = 3;
    private static final int[] CLOUD_COLOR_RES = { R.color.indigo, R.color.indigo, R.color.teal };
    private static final float[] CLOUD_ALPHA = { 26f, 22f, 20f };
    private static final float[] CLOUD_X_FRAC = { 0.16f, 0.82f, 0.88f };
    private static final float[] CLOUD_Y_FRAC = { 0.15f, 0.10f, 0.42f };
    private static final float[] CLOUD_DRIFT_X_DP = { 40f, 34f, 26f };
    private static final float[] CLOUD_DRIFT_Y_DP = { 10f, 9f, 8f };
    private static final float[] CLOUD_PERIOD_S = { 40f, 34f, 44f };
    private static final float[] CLOUD_PHASE = { 0.6f, 2.4f, 4.2f };
    private static final float[] CLOUD_SCALE = { 1.15f, 1.0f, 0.85f };
    private static final float CLOUD_PARALLAX = 0.12f;

    private static final int DUST_COUNT = 12;
    private static final int[] DUST_PALETTE_RES = { R.color.amber, R.color.tomato, R.color.teal, R.color.indigo };
    private static final int[] DUST_PAL = { 0, 1, 2, 3, 0, 2, 3, 1, 0, 2, 1, 3 };
    private static final float[] DUST_SIZE_DP = { 1.8f, 2.6f, 1.5f, 3.0f, 2.2f, 3.6f, 1.7f, 2.4f, 2.9f, 1.6f, 3.2f, 2.0f };
    private static final float[] DUST_SPEED_DP = { 9.5f, 13f, 16.5f, 20f, 11f, 15f, 22f, 12.5f, 18f, 10.5f, 14.5f, 19f };
    private static final float[] DUST_SWAY_DP = { 10f, 18f, 26f, 8f, 22f, 14f, 12f, 24f, 16f, 20f, 9f, 26f };
    private static final float[] DUST_X_FRAC = { 0.08f, 0.16f, 0.27f, 0.36f, 0.46f, 0.55f, 0.64f, 0.73f, 0.82f, 0.90f, 0.21f, 0.69f };
    private static final float[] DUST_PHASE = { 0.0f, 0.37f, 0.11f, 0.53f, 0.78f, 0.29f, 0.91f, 0.62f, 0.05f, 0.44f, 0.83f, 0.19f };
    private static final float[] DUST_PEAK = { 40f, 46f, 34f, 42f, 38f, 46f, 36f, 44f, 40f, 34f, 46f, 38f };
    private static final float DUST_MAX_ALPHA = 46f;
    private static final float DUST_PARALLAX = 0.06f;
    private static final float DUST_TRAVEL_EXTRA_DP = 36f;
    private static final float DUST_BOTTOM_EXTRA_DP = 18f;

    private static final int STAR_COUNT = 6;
    private static final int[] STAR_COLOR_RES = { R.color.amber, R.color.teal, R.color.amber, R.color.teal, R.color.amber, R.color.teal };
    private static final float[] STAR_X_FRAC = { 0.10f, 0.88f, 0.06f, 0.94f, 0.26f, 0.72f };
    private static final float[] STAR_Y_FRAC = { 0.12f, 0.10f, 0.36f, 0.34f, 0.055f, 0.17f };
    private static final float[] STAR_R_DP = { 7.2f, 5.6f, 8.4f, 6.2f, 4.8f, 7.0f };
    private static final float[] STAR_PERIOD_S = { 3.2f, 3.8f, 4.4f, 5.0f, 3.5f, 4.7f };
    private static final float[] STAR_PHASE = { 0.3f, 1.4f, 2.5f, 3.3f, 4.1f, 5.2f };
    private static final float STAR_MAX_ALPHA = 70f;
    private static final float STAR_DRIFT_DP = 4f;
    private static final float STAR_PARALLAX = 0.04f;

    // ---- MODE_FRONT 常量 ----
    private static final int BOKEH_COUNT = 5;
    private static final int[] BOKEH_COLOR_RES = { R.color.amber, R.color.tomato, R.color.teal, R.color.indigo, R.color.card };
    private static final float[] BOKEH_R_DP = { 30f, 26f, 34f, 22f, 14f };
    private static final float[] BOKEH_PEAK = { 25f, 21f, 23f, 18f, 15f };
    private static final float[] BOKEH_X_FRAC = { 0.13f, 0.88f, 0.20f, 0.82f, 0.50f };
    private static final float[] BOKEH_Y_FRAC = { 0.74f, 0.66f, 0.90f, 0.91f, 0.97f };
    private static final float[] BOKEH_PERIOD_S = { 24f, 28f, 31f, 21f, 34f };
    private static final float[] BOKEH_PHASE = { 0.4f, 2.2f, 4.0f, 1.3f, 3.0f };
    private static final float[] BOKEH_DRIFT_DP = { 22f, 18f, 26f, 14f, 16f };
    private static final float BOKEH_PARALLAX = 0.14f;

    private static final int FRONT_STAR_COUNT = 2;
    private static final int[] FRONT_STAR_COLOR_RES = { R.color.amber, R.color.teal };
    private static final float[] FRONT_STAR_X_FRAC = { 0.16f, 0.86f };
    private static final float[] FRONT_STAR_Y_FRAC = { 0.30f, 0.52f };
    private static final float[] FRONT_STAR_R_DP = { 5.0f, 4.2f };
    private static final float[] FRONT_STAR_PERIOD_S = { 3.6f, 4.6f };
    private static final float[] FRONT_STAR_PHASE = { 0.8f, 2.4f };
    private static final float FRONT_STAR_MAX_ALPHA = 34f;
    private static final float FRONT_STAR_DRIFT_DP = 2f;
    private static final float FRONT_STAR_PARALLAX = 0.16f;

    // ---- L4：玻璃水泡 5~6 枚 + 水光焦散光带（PLAN-18 §5）----
    private static final int BUBBLE_COUNT = 6;
    private static final float[] BUBBLE_R_DP = { 10f, 17f, 6.5f, 13f, 8.5f, 15f };
    private static final float[] BUBBLE_X_FRAC = { 0.12f, 0.87f, 0.07f, 0.91f, 0.31f, 0.72f };
    private static final float[] BUBBLE_Y_FRAC = { 0.16f, 0.25f, 0.58f, 0.67f, 0.83f, 0.90f };
    private static final float[] BUBBLE_PERIOD_S = { 16f, 22f, 14f, 19f, 15f, 20f };
    private static final float[] BUBBLE_PHASE = { 0.0f, 1.7f, 3.1f, 4.4f, 5.2f, 0.9f };
    private static final float[] BUBBLE_DRIFT_X_DP = { 16f, 20f, 12f, 18f, 14f, 22f };
    private static final float[] BUBBLE_DRIFT_Y_DP = { 22f, 28f, 16f, 24f, 20f, 26f };
    private static final float BUBBLE_PARALLAX = 0.10f;
    private static final int BUBBLE_FILL_ALPHA = 16;
    private static final int BUBBLE_RIM_ALPHA = 120;
    private static final int BUBBLE_RIM_SOFT_ALPHA = 38;
    private static final float BUBBLE_RIM_WIDTH_DP = 1.1f;
    private static final int BUBBLE_SHADOW_ALPHA = 20;
    private static final int BUBBLE_DOT_ALPHA = 110;
    /** L5：番茄园日光（暖色漫射光晕，替代原水光焦散带）。 */
    private static final int SUN_GLOW_ALPHA = 30;
    private static final int SUN_GLOW_ALPHA_2 = 16;
    private static final float SUN_GLOW_R_FACTOR = 0.92f;
    private static final float SUN_GLOW_DRIFT_S = 17.0f;
    private static final float SUN_GLOW_DRIFT_DP = 10f;
    private static final float SUN_GLOW_RISE_DP = 7f;
    private static final float SUN_GLOW_BREATH_S = 9.0f;

    private final float density;

    // ---- Paint / Path / Matrix（字段复用，onDraw 不分配） ----
    private final Paint backlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint auroraPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ripplePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grassPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cloudPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dustGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dustCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint starPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bokehPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bubbleRect = new RectF();
    private final Paint sunGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix backlightMatrix = new Matrix();
    private final Matrix auroraMatrix = new Matrix();
    private final Matrix unitMatrix = new Matrix();
    private final Path hillBackPath = new Path();
    private final Path hillFrontPath = new Path();
    private final Path sparklePath = new Path();
    private final Path grassPath = new Path();

    // ---- Shader（单位半径径向 / 扫掠；local matrix 每次绘制前更新） ----
    private RadialGradient backlightShader;
    private RadialGradient sunGlowShader;
    private RadialGradient bubbleShadowShader;
    private SweepGradient auroraShader;
    private final RadialGradient[] dustShaders = new RadialGradient[4];
    private final RadialGradient[] bokehShaders = new RadialGradient[BOKEH_COUNT];
    private boolean shadersReady;

    // ---- token 色 ----
    private int colorCard;
    private int colorTomato;
    private int colorIndigo;
    private int colorAmber;
    private int colorOk;
    private int colorTeal;
    private int colorOkText;
    private int colorOnPrimary;
    private int colorLineStrong;
    private final int[] dustPalette = new int[4];
    private final int[] bokehPalette = new int[BOKEH_COUNT];
    private final int[] starColors = new int[STAR_COUNT];
    private final int[] frontStarColors = new int[FRONT_STAR_COUNT];
    private final int[] cloudColors = new int[CLOUD_COUNT];
    private final int[] rippleColors = new int[RIPPLE_COUNT];

    // ---- 状态 ----
    private int mode = MODE_BACK;
    private float focusX;
    private float focusY;
    private float focusR;
    private boolean focusReady;
    private int timerState = STATE_IDLE;
    private boolean urgent;
    private int scrollOffset;

    // ---- ticker ----
    private boolean animationsOn = true;
    private boolean windowVisible = true;
    private ValueAnimator ticker;
    private long tickBaseMs;
    private float secBase;
    private float seconds;

    public TimerAmbientView(Context context) {
        this(context, null);
    }

    public TimerAmbientView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        setWillNotDraw(false);
        auroraPaint.setStyle(Paint.Style.STROKE);
        auroraPaint.setStrokeCap(Paint.Cap.BUTT);
        ripplePaint.setStyle(Paint.Style.STROKE);
        grassPaint.setStyle(Paint.Style.STROKE);
        grassPaint.setStrokeCap(Paint.Cap.ROUND);
        bubbleRimPaint.setStyle(Paint.Style.STROKE);
        bubbleRimPaint.setStrokeCap(Paint.Cap.ROUND);
        buildSparklePath(sparklePath);
        animationsOn = Motion.animationsEnabled(context);
        applyThemeColors();
        ensureShaders();
    }

    // ---------------- 对外接口 ----------------

    /** 模式：MODE_BACK（默认）/ MODE_FRONT。 */
    public void setMode(int mode) {
        int m = mode == MODE_FRONT ? MODE_FRONT : MODE_BACK;
        if (this.mode == m) return;
        this.mode = m;
        invalidate();
    }

    /** 圆环中心（相对 today_root 的 px）与环外半径（px）；焦点未就绪 / 非法值忽略。 */
    public void setFocus(float cxPx, float cyPx, float outerRadiusPx) {
        if (Float.isNaN(cxPx) || Float.isNaN(cyPx) || Float.isNaN(outerRadiusPx)) return;
        if (Float.isInfinite(cxPx) || Float.isInfinite(cyPx) || Float.isInfinite(outerRadiusPx)) return;
        if (outerRadiusPx <= 0f) return;
        boolean wasReady = focusReady;
        boolean changed = !wasReady
                || Math.abs(focusX - cxPx) > 0.5f
                || Math.abs(focusY - cyPx) > 0.5f
                || Math.abs(focusR - outerRadiusPx) > 0.5f;
        focusX = cxPx;
        focusY = cyPx;
        focusR = outerRadiusPx;
        focusReady = true;
        if (!wasReady) updateTicker();
        if (changed) invalidate();
    }

    /** 计时状态（0 空闲 / 1 运行 / 2 暂停）与末段紧迫感（运行且剩 ≤10s）。 */
    public void setTimerState(int state, boolean urgent) {
        int s = state == STATE_RUNNING ? STATE_RUNNING : (state == STATE_PAUSED ? STATE_PAUSED : STATE_IDLE);
        if (timerState == s && this.urgent == urgent) return;
        timerState = s;
        this.urgent = urgent;
        invalidate();
    }

    /** today_scroll 的 scrollY：背景层按各自系数反向缓移（视差）。 */
    public void setScrollOffset(int dy) {
        if (scrollOffset == dy) return;
        scrollOffset = dy;
        invalidate();
    }

    // ---------------- 触摸 / 无障碍：纯装饰，永不拦截 ----------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        // 前景层必须让触摸穿透到下层：不消费任何触摸事件（ring / btn_primary 点击与 today_scroll 滑动不受影响）
        return false;
    }

    // ---------------- 生命周期 / 可见性 / ticker ----------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        animationsOn = Motion.animationsEnabled(getContext());
        windowVisible = getWindowVisibility() == VISIBLE;
        applyThemeColors();
        ensureShaders();
        updateTicker();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopTicker();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            if (isAttachedToWindow()) {
                animationsOn = Motion.animationsEnabled(getContext());
                updateTicker();
            }
        } else {
            stopTicker();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        windowVisible = visibility == VISIBLE;
        if (windowVisible) {
            if (isAttachedToWindow()) {
                animationsOn = Motion.animationsEnabled(getContext());
                updateTicker();
            }
        } else {
            stopTicker();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) {
            ensureShaders();
        }
    }

    private void updateTicker() {
        boolean shouldRun = animationsOn && focusReady && isAttachedToWindow() && windowVisible && isShown();
        if (shouldRun) {
            startTicker();
        } else {
            stopTicker();
        }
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
                invalidate();
            }
        });
        ticker.start();
    }

    private void stopTicker() {
        if (ticker == null) return;
        seconds = secBase + (SystemClock.uptimeMillis() - tickBaseMs) / 1000f;
        secBase = seconds;
        ticker.cancel();
        ticker = null;
    }

    // ---------------- 颜色 / Shader ----------------

    private void applyThemeColors() {
        Context c = getContext();
        if (c == null) return;
        colorCard = ContextCompat.getColor(c, R.color.card);
        colorTomato = ContextCompat.getColor(c, R.color.tomato);
        colorIndigo = ContextCompat.getColor(c, R.color.indigo);
        colorAmber = ContextCompat.getColor(c, R.color.amber);
        colorOk = ContextCompat.getColor(c, R.color.ok);
        colorTeal = ContextCompat.getColor(c, R.color.teal);
        colorOkText = ContextCompat.getColor(c, R.color.ok_text);
        colorOnPrimary = ContextCompat.getColor(c, R.color.on_primary);
        colorLineStrong = ContextCompat.getColor(c, R.color.line_strong);
        bubbleShadowShader = new RadialGradient(0f, 0f, UNIT_R,
                new int[] { withAlpha(colorLineStrong, 255), withAlpha(colorLineStrong, 0) },
                new float[] { 0f, 1f }, Shader.TileMode.CLAMP);
        for (int i = 0; i < DUST_PALETTE_RES.length; i++) {
            dustPalette[i] = ContextCompat.getColor(c, DUST_PALETTE_RES[i]);
        }
        for (int i = 0; i < BOKEH_COLOR_RES.length; i++) {
            bokehPalette[i] = ContextCompat.getColor(c, BOKEH_COLOR_RES[i]);
        }
        for (int i = 0; i < STAR_COUNT; i++) {
            starColors[i] = ContextCompat.getColor(c, STAR_COLOR_RES[i]);
        }
        for (int i = 0; i < FRONT_STAR_COUNT; i++) {
            frontStarColors[i] = ContextCompat.getColor(c, FRONT_STAR_COLOR_RES[i]);
        }
        for (int i = 0; i < CLOUD_COUNT; i++) {
            cloudColors[i] = ContextCompat.getColor(c, CLOUD_COLOR_RES[i]);
        }
        rippleColors[0] = colorTomato;
        rippleColors[1] = colorTeal;
        rippleColors[2] = colorAmber;
    }

    private void ensureShaders() {
        // 景深背光：单位半径径向渐变，颜色内烘焙 alpha（card 150 → 56(0.55) → 0），绘制时 Matrix 缩放到 R×1.65
        backlightShader = new RadialGradient(0f, 0f, UNIT_R,
                new int[] { withAlpha(colorCard, Math.round(BACKLIGHT_HI_ALPHA)),
                        withAlpha(colorCard, Math.round(BACKLIGHT_MID_ALPHA)),
                        withAlpha(colorCard, 0) },
                new float[] { 0f, BACKLIGHT_MID_STOP, 1f }, Shader.TileMode.CLAMP);

        // L5：番茄园日光（暖色漫射光晕；单位径向，绘制时 Matrix 缩放平移到圆环左上）
        sunGlowShader = new RadialGradient(0f, 0f, UNIT_R,
                new int[] { withAlpha(colorTomato, SUN_GLOW_ALPHA),
                        withAlpha(colorAmber, SUN_GLOW_ALPHA_2), withAlpha(colorAmber, 0) },
                new float[] { 0f, 0.46f, 1f }, Shader.TileMode.CLAMP);

        // 极光旋转光环：SweepGradient 以 (0,0) 为中心，绘制时 Matrix 旋转 + 平移到焦点；首尾同色保证无缝
        auroraShader = new SweepGradient(0f, 0f,
                new int[] { withAlpha(colorTomato, 50), Color.TRANSPARENT, Color.TRANSPARENT,
                        withAlpha(colorIndigo, 46), Color.TRANSPARENT, Color.TRANSPARENT,
                        withAlpha(colorAmber, 44), Color.TRANSPARENT, withAlpha(colorTomato, 50) },
                new float[] { 0f, 0.12f, 0.22f, 0.36f, 0.48f, 0.58f, 0.72f, 0.86f, 1f });

        // 上浮光尘柔光（amber / tomato / teal / indigo 单位径向）
        for (int i = 0; i < dustShaders.length; i++) {
            int col = dustPalette[i];
            dustShaders[i] = new RadialGradient(0f, 0f, UNIT_R,
                    new int[] { withAlpha(col, 255), withAlpha(col, 110), withAlpha(col, 0) },
                    new float[] { 0f, 0.45f, 1f }, Shader.TileMode.CLAMP);
        }

        // 前景虚化光斑（amber / tomato / teal / indigo / card 单位径向）
        for (int i = 0; i < BOKEH_COUNT; i++) {
            int col = bokehPalette[i];
            bokehShaders[i] = new RadialGradient(0f, 0f, UNIT_R,
                    new int[] { withAlpha(col, 255), withAlpha(col, 150), withAlpha(col, 0) },
                    new float[] { 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
        }
        shadersReady = true;
    }

    // ---------------- 绘制 ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        final int w = getWidth();
        final int h = getHeight();
        if (w <= 0 || h <= 0 || !shadersReady) return;
        // 动画关闭或焦点未就绪（ticker 未启动）时画静态终态 t=0
        final float t = (animationsOn && focusReady && ticker != null) ? seconds : 0f;
        if (mode == MODE_FRONT) {
            drawFront(canvas, w, h, t);
        } else {
            drawBack(canvas, w, h, t);
        }
    }

    private void drawBack(Canvas canvas, int w, int h, float t) {
        final float dp = density;
        final float wf = w;
        final float hf = h;
        final float stateDim = timerState == STATE_RUNNING ? 1f
                : (timerState == STATE_PAUSED ? 0.62f : 0.82f);
        final float urgentBoost = urgent ? 1.15f : 1f;
        final float fx = focusReady ? focusX : wf * 0.5f;
        final float fy = focusReady ? focusY : hf * FOCUS_FALLBACK_Y_FRAC;
        float r = focusReady ? focusR : Math.min(wf, hf) * FOCUS_FALLBACK_R_FRAC;
        if (r < dp * 40f) r = dp * 40f;

        // 1) 景深背光：以焦点为心、半径 R×1.65 的 card 径向柔光，让圆环从纸面浮起
        final float br = r * BACKLIGHT_R_FACTOR;
        backlightMatrix.reset();
        backlightMatrix.setScale(br / UNIT_R, br / UNIT_R);
        backlightMatrix.postTranslate(fx, fy);
        backlightShader.setLocalMatrix(backlightMatrix);
        backlightPaint.setShader(backlightShader);
        backlightPaint.setAlpha(255);
        canvas.drawCircle(fx, fy, br, backlightPaint);
        backlightPaint.setShader(null);

        // 2) 极光旋转光环：SweepGradient 圆环（3 层同心描边柔边），42s 一圈 + 6s 轻呼吸
        final float rotDeg = ((t / AURORA_PERIOD_S) % 1f) * 360f;
        auroraMatrix.reset();
        auroraMatrix.setRotate(rotDeg);
        auroraMatrix.postTranslate(fx, fy);
        auroraShader.setLocalMatrix(auroraMatrix);
        auroraPaint.setShader(auroraShader);
        final float breath = 0.80f + 0.20f * (float) Math.sin(TWO_PI * t / AURORA_BREATH_S);
        final float auroraBaseR = r * AURORA_R_FACTOR;
        final float auroraFactor = breath * stateDim * urgentBoost;
        for (int i = 0; i < AURORA_LAYER_OFF_DP.length; i++) {
            auroraPaint.setStrokeWidth(AURORA_LAYER_W_DP[i] * dp);
            auroraPaint.setAlpha(clampAlpha(Math.round(255f * auroraFactor * AURORA_LAYER_FACTOR[i])));
            canvas.drawCircle(fx, fy, auroraBaseR + AURORA_LAYER_OFF_DP[i] * dp, auroraPaint);
        }
        auroraPaint.setShader(null);

        // 3) 同心涟漪：3 圈错相 1/3，自 R×1.02 扩散到 +76dp，α 衰减到 0
        final float ripplePeriod = urgent ? RIPPLE_PERIOD_URGENT_S
                : (timerState == STATE_RUNNING ? RIPPLE_PERIOD_RUN_S : RIPPLE_PERIOD_IDLE_S);
        final float rippleR0 = r * RIPPLE_R_FACTOR;
        final float rippleSpread = RIPPLE_SPREAD_DP * dp;
        final float rippleStateA = timerState == STATE_PAUSED ? 0.42f : stateDim * urgentBoost;
        for (int i = 0; i < RIPPLE_COUNT; i++) {
            final float p;
            if (timerState == STATE_PAUSED) {
                p = i / 3f;
            } else {
                float raw = t / ripplePeriod + i / 3f;
                p = raw - (float) Math.floor(raw);
            }
            final float fade = 1f - p;
            final float decay = fade * (float) Math.sqrt(fade);
            final int alpha = clampAlpha(Math.round(RIPPLE_ALPHA * decay * rippleStateA));
            if (alpha <= 1) continue;
            ripplePaint.setColor(withAlpha(rippleColors[i], alpha));
            ripplePaint.setStrokeWidth((1.4f + 1.2f * p) * dp);
            canvas.drawCircle(fx, fy, rippleR0 + p * rippleSpread, ripplePaint);
        }

        // 3.5) L5：番茄园日光（暖色漫射光晕自圆环左上透出，缓慢漂移呼吸，替代原水光焦散带）
        drawSunGlow(canvas, wf, hf, fx, fy, r, t, stateDim);

        // 4) 底部草坡：后坡 ok α14 / 前坡 teal α23 + 前坡 6 根二次贝塞尔弯曲草叶（ok_text α34~38，±6°）
        final float backDy = scrollOffset * HILL_BACK_PARALLAX;
        final float frontDy = scrollOffset * HILL_FRONT_PARALLAX;
        final float backPhase = t * TWO_PI / HILL_BACK_PERIOD_S;
        final float frontPhase = -t * TWO_PI / HILL_FRONT_PERIOD_S;
        buildHill(hillBackPath, wf, hf, backDy, HILL_BACK_H_DP * dp, HILL_BACK_AMP1_DP * dp, HILL_BACK_AMP2_DP * dp,
                HILL_BACK_K1, HILL_BACK_K2, backPhase);
        hillPaint.setColor(withAlpha(colorOk, 14));
        canvas.drawPath(hillBackPath, hillPaint);
        buildHill(hillFrontPath, wf, hf, frontDy, HILL_FRONT_H_DP * dp, HILL_FRONT_AMP1_DP * dp, HILL_FRONT_AMP2_DP * dp,
                HILL_FRONT_K1, HILL_FRONT_K2, frontPhase);
        hillPaint.setColor(withAlpha(colorTeal, 23));
        canvas.drawPath(hillFrontPath, hillPaint);

        for (int i = 0; i < GRASS_X_FRAC.length; i++) {
            final float gx = GRASS_X_FRAC[i] * wf;
            final float gy = hillTop(gx, wf, hf, frontDy, HILL_FRONT_H_DP * dp, HILL_FRONT_AMP1_DP * dp,
                    HILL_FRONT_AMP2_DP * dp, HILL_FRONT_K1, HILL_FRONT_K2, frontPhase) + 1.5f * dp;
            final float swing = (float) Math.sin(TWO_PI * t / GRASS_PERIOD_S[i] + GRASS_PHASE[i]) * GRASS_SWING_DEG;
            final double rad = Math.toRadians(swing);
            final float len = GRASS_H_DP[i] * dp;
            final float axisX = (float) Math.sin(rad);
            final float axisY = (float) Math.cos(rad);
            final float bend = GRASS_BEND[i] * len;
            // 二次贝塞尔柔和弯曲：叶片沿摇摆方向生长，叶尖向一侧略弯（复用 grassPath，不分配）
            final float tipX = gx + axisX * len + axisY * bend * 0.34f;
            final float tipY = gy - axisY * len + axisX * bend * 0.34f;
            final float ctrlX = gx + axisX * len * 0.52f + axisY * bend * 0.12f;
            final float ctrlY = gy - axisY * len * 0.52f + axisX * bend * 0.12f;
            grassPath.reset();
            grassPath.moveTo(gx, gy);
            grassPath.quadTo(ctrlX, ctrlY, tipX, tipY);
            grassPaint.setColor(withAlpha(colorOkText, Math.round(GRASS_ALPHA[i])));
            grassPaint.setStrokeWidth(GRASS_W_DP[i] * dp);
            canvas.drawPath(grassPath, grassPaint);
        }

        // 5) 流云：3 朵自绘柔云（3 圆 + 椭圆），indigo / teal 极低 α，缓慢横移 + 上下轻浮
        final float cloudScroll = scrollOffset * CLOUD_PARALLAX;
        for (int i = 0; i < CLOUD_COUNT; i++) {
            final float phase = TWO_PI * t / CLOUD_PERIOD_S[i] + CLOUD_PHASE[i];
            final float cx = CLOUD_X_FRAC[i] * wf + (float) Math.sin(phase) * CLOUD_DRIFT_X_DP[i] * dp;
            final float cy = CLOUD_Y_FRAC[i] * hf
                    + (float) Math.cos(phase * 0.8f + 1.1f) * CLOUD_DRIFT_Y_DP[i] * dp + cloudScroll;
            final int alpha = clampAlpha(Math.round(CLOUD_ALPHA[i] * (0.70f + 0.30f * stateDim)));
            if (alpha <= 1) continue;
            cloudPaint.setColor(withAlpha(cloudColors[i], alpha));
            canvas.save();
            canvas.translate(cx, cy);
            canvas.scale(CLOUD_SCALE[i] * dp, CLOUD_SCALE[i] * dp);
            canvas.drawCircle(-5.2f, 1.2f, 4.2f, cloudPaint);
            canvas.drawCircle(0f, -0.8f, 5.6f, cloudPaint);
            canvas.drawCircle(5.4f, 1.4f, 3.8f, cloudPaint);
            canvas.drawOval(-8f, 1f, 8f, 5.2f, cloudPaint);
            canvas.restore();
        }

        // 5.5) L4：玻璃水泡 6 枚（半透明圆 + 左上亮弧 + 高光点 + 下方柔影，缓慢上浮 / 横漂 + 轻摆）
        drawGlassBubbles(canvas, wf, hf, t, stateDim);

        // 6) 上浮光尘（花粉）：12 枚自底部缓慢上浮，横向 sin 摇摆，α ≤46 闪烁
        final float dustTravel = hf + DUST_TRAVEL_EXTRA_DP * dp;
        final float dustScroll = scrollOffset * DUST_PARALLAX;
        final float dustDim = stateDim * urgentBoost;
        for (int i = 0; i < DUST_COUNT; i++) {
            final float speed = DUST_SPEED_DP[i] * dp;
            float pos = (t * speed / dustTravel + DUST_PHASE[i]) % 1f;
            if (pos < 0f) pos += 1f;
            final float x = DUST_X_FRAC[i] * wf
                    + (float) Math.sin(t * (0.55f + i * 0.06f) + DUST_PHASE[i] * TWO_PI) * DUST_SWAY_DP[i] * dp;
            final float y = hf + DUST_BOTTOM_EXTRA_DP * dp - pos * dustTravel + dustScroll;
            final float fade = (float) Math.sin(Math.PI * pos);
            final float flick = 0.55f + 0.45f * (0.5f + 0.5f * (float) Math.sin(t * (0.9f + i * 0.11f) + i * 1.7f));
            final int alpha = clampAlpha(Math.min(Math.round(DUST_MAX_ALPHA),
                    Math.round(DUST_PEAK[i] * fade * flick * dustDim)));
            if (alpha <= 2) continue;
            final float size = DUST_SIZE_DP[i] * dp;
            final float haloR = size * 3.2f;
            final RadialGradient shader = dustShaders[DUST_PAL[i]];
            unitMatrix.reset();
            unitMatrix.setScale(haloR / UNIT_R, haloR / UNIT_R);
            unitMatrix.postTranslate(x, y);
            shader.setLocalMatrix(unitMatrix);
            dustGlowPaint.setShader(shader);
            dustGlowPaint.setAlpha(Math.round(alpha * 0.6f));
            canvas.drawCircle(x, y, haloR, dustGlowPaint);
            dustGlowPaint.setShader(null);
            dustCorePaint.setColor(withAlpha(dustPalette[DUST_PAL[i]], alpha));
            canvas.drawCircle(x, y, size, dustCorePaint);
        }

        // 7) 星芒：6 枚四角星（上半与两侧），3.2~5.0s 错相闪烁，scale 0.35→1.0，α ≤70
        final float starScroll = scrollOffset * STAR_PARALLAX;
        for (int i = 0; i < STAR_COUNT; i++) {
            final float phase = TWO_PI * t / STAR_PERIOD_S[i] + STAR_PHASE[i];
            final float k = 0.5f + 0.5f * (float) Math.sin(phase);
            final float x = STAR_X_FRAC[i] * wf + (float) Math.sin(t * 0.31f + STAR_PHASE[i]) * STAR_DRIFT_DP * dp;
            final float y = STAR_Y_FRAC[i] * hf
                    + (float) Math.cos(t * 0.27f + STAR_PHASE[i]) * STAR_DRIFT_DP * dp + starScroll;
            final float s = STAR_R_DP[i] * dp * (0.35f + 0.65f * k);
            final int alpha = clampAlpha(Math.round(STAR_MAX_ALPHA * (0.22f + 0.78f * k) * (0.72f + 0.28f * stateDim)));
            if (alpha <= 2) continue;
            starPaint.setColor(withAlpha(starColors[i], alpha));
            canvas.save();
            canvas.translate(x, y);
            canvas.scale(s, s);
            canvas.drawPath(sparklePath, starPaint);
            canvas.restore();
        }
    }

    private void drawFront(Canvas canvas, int w, int h, float t) {
        final float dp = density;
        final float wf = w;
        final float hf = h;

        // 5 枚大尺寸虚化光斑：四周与下半屏，α 峰值 12~22，20~34s 缓慢漂移
        final float bokehScroll = scrollOffset * BOKEH_PARALLAX;
        for (int i = 0; i < BOKEH_COUNT; i++) {
            final float phase = TWO_PI * t / BOKEH_PERIOD_S[i] + BOKEH_PHASE[i];
            final float x = BOKEH_X_FRAC[i] * wf + (float) Math.sin(phase) * BOKEH_DRIFT_DP[i] * dp;
            final float y = BOKEH_Y_FRAC[i] * hf
                    + (float) Math.cos(phase * 0.83f + 1.1f) * BOKEH_DRIFT_DP[i] * 0.55f * dp + bokehScroll;
            final float r = BOKEH_R_DP[i] * dp * (0.90f + 0.10f * (float) Math.sin(phase * 0.7f + 0.5f));
            final float breath = 0.68f + 0.32f * (0.5f + 0.5f * (float) Math.sin(phase * 0.9f + 0.4f));
            final int alpha = clampAlpha(Math.round(BOKEH_PEAK[i] * breath));
            if (alpha <= 1) continue;
            unitMatrix.reset();
            unitMatrix.setScale(r / UNIT_R, r / UNIT_R);
            unitMatrix.postTranslate(x, y);
            bokehShaders[i].setLocalMatrix(unitMatrix);
            bokehPaint.setShader(bokehShaders[i]);
            bokehPaint.setAlpha(alpha);
            canvas.drawCircle(x, y, r, bokehPaint);
            bokehPaint.setShader(null);
        }

        // 2 枚前景小星芒闪烁（极低 α）
        final float starScroll = scrollOffset * FRONT_STAR_PARALLAX;
        for (int i = 0; i < FRONT_STAR_COUNT; i++) {
            final float phase = TWO_PI * t / FRONT_STAR_PERIOD_S[i] + FRONT_STAR_PHASE[i];
            final float k = 0.5f + 0.5f * (float) Math.sin(phase);
            final float x = FRONT_STAR_X_FRAC[i] * wf + (float) Math.sin(t * 0.29f + FRONT_STAR_PHASE[i]) * FRONT_STAR_DRIFT_DP * dp;
            final float y = FRONT_STAR_Y_FRAC[i] * hf
                    + (float) Math.cos(t * 0.23f + FRONT_STAR_PHASE[i]) * FRONT_STAR_DRIFT_DP * dp + starScroll;
            final float s = FRONT_STAR_R_DP[i] * dp * (0.40f + 0.60f * k);
            final int alpha = clampAlpha(Math.round(FRONT_STAR_MAX_ALPHA * (0.25f + 0.75f * k)));
            if (alpha <= 2) continue;
            starPaint.setColor(withAlpha(frontStarColors[i], alpha));
            canvas.save();
            canvas.translate(x, y);
            canvas.scale(s, s);
            canvas.drawPath(sparklePath, starPaint);
            canvas.restore();
        }
    }

    /** L5：番茄园日光（暖色漫射光晕自圆环左上透出，随时间缓慢漂移与呼吸，不分配对象）。 */
    private void drawSunGlow(Canvas canvas, float w, float h, float fx, float fy, float r, float t, float stateDim) {
        if (sunGlowShader == null) return;
        final float drift = (float) Math.sin(TWO_PI * t / SUN_GLOW_DRIFT_S) * SUN_GLOW_DRIFT_DP * density;
        final float rise = (float) Math.cos(TWO_PI * t / (SUN_GLOW_DRIFT_S * 1.7f)) * SUN_GLOW_RISE_DP * density;
        final float gx = fx - r * 0.46f + drift;
        final float gy = fy - r * 0.78f + rise;
        final float rad = r * SUN_GLOW_R_FACTOR;
        unitMatrix.reset();
        unitMatrix.setScale(rad / UNIT_R, rad / UNIT_R);
        unitMatrix.postTranslate(gx, gy);
        sunGlowShader.setLocalMatrix(unitMatrix);
        final float breath = 0.76f + 0.24f * (float) Math.sin(TWO_PI * t / SUN_GLOW_BREATH_S);
        sunGlowPaint.setShader(sunGlowShader);
        sunGlowPaint.setAlpha(clampAlpha(Math.round(255f * breath * (0.60f + 0.40f * stateDim))));
        canvas.drawCircle(gx, gy, rad, sunGlowPaint);
        sunGlowPaint.setShader(null);
    }

    /** L4：6 枚有体积的玻璃水泡（半透明球体填充 on_primary α16 + 左上亮弧 α≤120 + 高光点 + 下方柔影）。 */
    private void drawGlassBubbles(Canvas canvas, float w, float h, float t, float stateDim) {
        final float dp = density;
        final float scroll = scrollOffset * BUBBLE_PARALLAX;
        final float dim = 0.70f + 0.30f * stateDim;
        for (int i = 0; i < BUBBLE_COUNT; i++) {
            final float phase = TWO_PI * t / BUBBLE_PERIOD_S[i] + BUBBLE_PHASE[i];
            final float x = BUBBLE_X_FRAC[i] * w + (float) Math.sin(phase) * BUBBLE_DRIFT_X_DP[i] * dp;
            final float y = BUBBLE_Y_FRAC[i] * h
                    + (float) Math.cos(phase * 0.87f + 0.5f) * BUBBLE_DRIFT_Y_DP[i] * dp + scroll;
            final float r = BUBBLE_R_DP[i] * dp * (0.96f + 0.04f * (float) Math.sin(phase * 1.3f));
            if (y + r < 0f || y - r > h) continue;

            // 下方柔影（扁椭圆径向渐变，line_strong 低 α）
            final float shRx = r * 1.12f;
            final float shRy = r * 0.42f;
            final float shCy = y + r * 0.94f;
            unitMatrix.reset();
            unitMatrix.setScale(shRx / UNIT_R, shRy / UNIT_R);
            unitMatrix.postTranslate(x, shCy);
            bubbleShadowShader.setLocalMatrix(unitMatrix);
            bubbleShadowPaint.setShader(bubbleShadowShader);
            bubbleShadowPaint.setAlpha(clampAlpha(Math.round(BUBBLE_SHADOW_ALPHA * dim)));
            bubbleRect.set(x - shRx, shCy - shRy, x + shRx, shCy + shRy);
            canvas.drawOval(bubbleRect, bubbleShadowPaint);
            bubbleShadowPaint.setShader(null);

            // 半透明球体填充（on_primary α16）
            bubbleFillPaint.setColor(withAlpha(colorOnPrimary, clampAlpha(Math.round(BUBBLE_FILL_ALPHA * dim))));
            canvas.drawCircle(x, y, r, bubbleFillPaint);

            // 极淡整圈轮廓 + 左上亮弧（on_primary α≤120）
            bubbleRimPaint.setStrokeWidth(BUBBLE_RIM_WIDTH_DP * dp);
            bubbleRimPaint.setColor(withAlpha(colorOnPrimary, clampAlpha(Math.round(BUBBLE_RIM_SOFT_ALPHA * dim))));
            canvas.drawCircle(x, y, r, bubbleRimPaint);
            bubbleRect.set(x - r, y - r, x + r, y + r);
            bubbleRimPaint.setStrokeWidth((BUBBLE_RIM_WIDTH_DP + 0.5f) * dp);
            bubbleRimPaint.setColor(withAlpha(colorOnPrimary, clampAlpha(Math.round(BUBBLE_RIM_ALPHA * dim))));
            canvas.drawArc(bubbleRect, 196f, 108f, false, bubbleRimPaint);

            // 小高光点
            bubbleDotPaint.setColor(withAlpha(colorOnPrimary, clampAlpha(Math.round(BUBBLE_DOT_ALPHA * dim))));
            canvas.drawCircle(x - r * 0.38f, y - r * 0.42f, Math.max(0.9f * dp, r * 0.16f), bubbleDotPaint);
        }
    }

    /** 丘坡路径：底边贴 h + dy，顶部按两个正弦叠加起伏（字段 Path 复用，不分配）。 */
    private void buildHill(Path path, float w, float h, float dy, float baseH, float amp1, float amp2,
                           float k1, float k2, float phase) {
        path.reset();
        path.moveTo(0f, h + dy + 2f);
        for (int i = 0; i <= HILL_STEPS; i++) {
            final float x = w * i / (float) HILL_STEPS;
            path.lineTo(x, hillTop(x, w, h, dy, baseH, amp1, amp2, k1, k2, phase));
        }
        path.lineTo(w, h + dy + 2f);
        path.close();
    }

    private float hillTop(float x, float w, float h, float dy, float baseH, float amp1, float amp2,
                          float k1, float k2, float phase) {
        final float u = x / w;
        return h - baseH + dy
                + (float) Math.sin(TWO_PI * u * k1 + phase) * amp1
                + (float) Math.sin(TWO_PI * u * k2 + phase * 1.3f) * amp2;
    }

    /** 四角星芒单位路径（外径 1，中心收缩 0.12），绘制时 canvas.scale(半径) 复用。 */
    private static void buildSparklePath(Path path) {
        path.reset();
        final float inner = 0.12f;
        path.moveTo(0f, -1f);
        path.quadTo(inner, -inner, 1f, 0f);
        path.quadTo(inner, inner, 0f, 1f);
        path.quadTo(-inner, inner, -1f, 0f);
        path.quadTo(-inner, -inner, 0f, -1f);
        path.close();
    }

    private static int clampAlpha(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private static int withAlpha(int color, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (color & 0x00FFFFFF) | (a << 24);
    }
}
