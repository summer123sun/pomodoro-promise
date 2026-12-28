// Lucian UX/UI Prompt #466 Focus mode · MIT License · https://lucianlabs.dev/uxui-prompt/#466
package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;

import com.xy.promisepromise.R;

/**
 * 大圆环计时器（PLAN-16 J1，自绘 View）：玻璃仪表盘 + 超大倒计时 + 叙事动效 + 纯视觉交互。
 *
 * 视觉层次（由外到内）：
 *  - PLAN-17 K2：纸面落影（宽柔环境影 + 贴地接触影，固定纸面并随浮高微调）→ 轻浮（除落影外整体随 t 上下浮动）→
 *    玻璃盘内凹（顶部内阴影 / 底部内高光 / 盘底托盘侧壁）→ 厚度侧壁（向下 5.5dp，tomato / ok 纵向渐变）→
 *    倒角高光（轨道外缘 1.6dp SweepGradient 左上最亮）→ 倒计时柔和投影；拖动超过 touchSlop 后视图 3D 倾斜（±8°），
 *    松手 / 取消 380ms 弹簧回正；
 *  - 环外柔光光晕（RadialGradient，随状态色 tomato / teal 与 2.8s 呼吸因子缓慢明暗）；
 *  - 环外极低 α 漂浮小叶子 / 小云（左右下角，缓慢漂浮摇摆）；
 *  - 环外环绕小蝴蝶（沿环外缘 18s 慢绕，运行时扇翅 + 尾随光点；暂停 / 空闲停在环侧轻摆淡出；绘制在环下方不遮挡不拦截触摸）；
 *  - 60 格外圈刻度（12 格主刻度略长，进度末端附近刻度渐亮）；
 *  - 13dp 玻璃轨道（indigo_soft 底 + 纵向高光 / 内阴影叠层）+ 已流逝段极细「已走过」轨迹（低 α line_strong）；
 *  - 双色渐变进度弧（SweepGradient）+ 弧面高光 + 旋转微光 + 末端发光球（最后 60s 更亮，最后 10s 呼吸加快）；
 *  - 环内玻璃盘（card 高 α 底 + 径向高光 + 底部内阴影 + 细描边）+ 最后 10s 盘边缘泛红呼吸；
 *  - 环内信息（自绘，不再绘制任务名）：类型小字 → 超大倒计时（Nunito ExtraBold 78sp，tnum）
 *    → 状态小字 → 底部番茄苗成长插画（按已用时间比例分 4 阶段）。
 *
 * 状态动效（全部尊重 Motion.animationsEnabled()，关闭时静态终态；detach / 不可见停动画器并取消）：
 *  - 每秒剩余变化：倒计时轻脉冲（约 140ms，scale 1.0→1.018→1.0 + alpha 轻降）；
 *  - 最后 60s：数字转 tomato_text / tomato_dark，末端光晕略强；
 *  - 最后 10s：数字每 1s 心跳 1.0→1.06→1.0 + 末端 / 盘边缘泛红呼吸加快（0.8s）；
 *  - 番茄苗成长：elapsed = 1 - remaining/total（空闲 0）：0~25% 嫩芽 → 25~50% 小苗 → 50~75% 开花青果
 *    → 75~100% 成熟红番茄 + 星光；阶段切换 300ms 弹性生长；>90% 轻摇摆 + 星光闪烁；暂停 / 关闭动画静止；
 *  - 运行中：2.8s 外光晕呼吸 + 7s 旋转微光弧 + 3 颗错相绕行微光粒子 + 蝴蝶绕行；
 *  - 开始瞬间：环形冲击波扩散淡出（500ms）+ 进度弧弹性脉动（520ms）；继续 / 暂停平滑过渡。
 *
 * 交互（纯视觉，不改计时 / 不发请求）：
 *  - 点击圆环本体 → performClick → OnRingClickListener（TodayFragment 绑定为 onPrimaryClick）；
 *  - 按下缩放回弹（0.97 → 1 spring）；按住 / 拖动环面在触点角度点亮高亮光弧拖尾，松手 400ms 淡出；
 *  - 区分 tap 与 drag（超过 touchSlop 视为拖动）。
 *
 * 契约：类名 / 构造 / setProgress 三个重载 / 无障碍朗读（类型 + 状态 + 剩余时间，不含任务名）/ ValueAnimator 连续插值（Motion.RING）保持不变。
 * 缓存：Paint / Shader / Matrix / Path / RectF 均在字段复用，onDraw 不分配对象；颜色全部取自 R.color.* 既有 token + alpha 派生。
 */
public class TimerRingView extends View {

    /** 空闲（未运行 / 未暂停） */
    public static final int STATE_IDLE = 0;
    /** 运行中 */
    public static final int STATE_RUNNING = 1;
    /** 暂停中 */
    public static final int STATE_PAUSED = 2;

    /** 圆环点击回调（与主按钮同逻辑） */
    public interface OnRingClickListener {
        void onRingClick();
    }

    private static final float STROKE_DP = 13f;
    /** 环外光晕 / 蝴蝶 / 叶云预留边距（dp）：光晕从环外缘向外扩散到视图边界 */
    private static final float HALO_PAD_DP = 14f;
    /** 呼吸周期（秒） */
    private static final float BREATHE_S = 2.8f;
    /** 旋转微光一圈时长（秒） */
    private static final float SHIMMER_S = 7.0f;
    private static final float SHIMMER_SWEEP_DEG = 26f;
    private static final long SHOCK_MS = 500L;
    private static final long PULSE_MS = 520L;
    private static final long TRAIL_FADE_MS = 400L;
    private static final long ENERGY_MS = 420L;
    private static final long CLOCK_PULSE_MS = 140L;
    private static final long CLOCK_HEART_MS = 220L;
    private static final long SPROUT_STAGE_MS = 300L;
    private static final float PRESS_SCALE = 0.97f;
    private static final float TRAIL_HALF_DEG = 24f;
    /** 单位径向渐变半径（配合 Matrix 缩放平移，避免 onDraw 新建 Shader） */
    private static final float UNIT_R = 100f;

    // ---- PLAN-17 K2：纸面落影 / 厚度 / 倒角 / 轻浮 / 3D 倾斜 ----
    private static final float SHADOW_WIDE_OFFSET_DP = 12f;
    private static final float SHADOW_CONTACT_OFFSET_DP = 7f;
    private static final float SHADOW_WIDE_R_SCALE = 1.06f;
    private static final float SHADOW_CONTACT_R_SCALE = 0.99f;
    /** 落影烘焙峰值 α（静止时 Paint alpha 0.85 调制为 34 / 22）；随浮高 0.55~1.0 调制 */
    private static final int SHADOW_WIDE_BAKE_ALPHA = 40;
    private static final int SHADOW_CONTACT_BAKE_ALPHA = 26;
    private static final float WALL_OFFSET_DP = 5.5f;
    private static final float WALL_STROKE_EXTRA_DP = 1f;
    private static final float DISC_WALL_OFFSET_DP = 3.5f;
    private static final float RIM_STROKE_DP = 1.6f;
    private static final float CLOCK_SHADOW_RADIUS_DP = 2.0f;
    private static final float CLOCK_SHADOW_DY_DP = 2f;
    private static final int CLOCK_SHADOW_ALPHA = 34;
    /** 轻浮：空闲 ±3.2dp / 5.6s，运行 ±2.4dp / 4.6s，暂停 ±1.2dp / 6.4s */
    private static final float FLOAT_IDLE_AMP_DP = 3.2f;
    private static final float FLOAT_IDLE_PERIOD_S = 5.6f;
    private static final float FLOAT_RUN_AMP_DP = 2.4f;
    private static final float FLOAT_RUN_PERIOD_S = 4.6f;
    private static final float FLOAT_PAUSE_AMP_DP = 1.2f;
    private static final float FLOAT_PAUSE_PERIOD_S = 6.4f;
    private static final long FLOAT_DAMP_MS = 260L;
    /** 拖动 3D 倾斜：最大 ±8°，松手 380ms 弹簧回正 */
    private static final float TILT_MAX_DEG = 8f;
    private static final long TILT_RETURN_MS = 380L;

    /** 环内排版（dp，相对圆心）：类型 → 倒计时 → 状态 → 番茄苗 */
    private static final float KIND_CENTER_Y_DP = -86f;
    private static final float CLOCK_CENTER_Y_DP = -22f;
    private static final float STATUS_CENTER_Y_DP = 36f;
    private static final float SPROUT_CENTER_Y_DP = 88f;
    /** 番茄苗地面基线相对圆心 y（dp） */
    private static final float SPROUT_GROUND_OFFSET_DP = 28f;

    /** 倒计时字号（sp） */
    private static final float CLOCK_TEXT_SP = 78f;
    /** 每秒轻脉冲：scale 1.0→1.018→1.0、alpha 轻降 */
    private static final float PULSE_SCALE = 0.018f;
    private static final float PULSE_ALPHA_DROP = 0.10f;
    /** 最后 10s 心跳缩放幅度 */
    private static final float HEART_SCALE = 0.06f;
    private static final int WARN_SECONDS = 60;
    private static final int URGENT_SECONDS = 10;
    /** 最后 10s 泛红呼吸周期（秒，加快） */
    private static final float URGENT_BREATHE_S = 0.8f;

    /** 蝴蝶绕环周期（秒）与尺寸（dp） */
    private static final float BUTTERFLY_PERIOD_S = 18f;
    private static final float BUTTERFLY_SIZE_DP = 19f;
    private static final float BUTTERFLY_ORBIT_GAP_DP = 3f;
    private static final float BUTTERFLY_PARK_DEG = -18f;
    private static final int BUTTERFLY_TRAIL = 3;
    private static final float BUTTERFLY_TRAIL_STEP_DEG = 3.4f;

    /** 成熟番茄摇摆 */
    private static final float SPROUT_SWAY_DEG = 3.6f;
    private static final float SPROUT_SWAY_S = 2.6f;

    private static final int MOTE_COUNT = 3;
    private static final float[] MOTE_PERIOD_S = { 9.0f, 11.5f, 13.0f };
    private static final float[] MOTE_PHASE = { 0f, 0.37f, 0.71f };
    private static final float[] MOTE_SIZE_DP = { 2.6f, 2.2f, 2.0f };
    private static final int[] MOTE_ALPHA = { 128, 104, 96 };
    private static final int[] MOTE_COLOR_RES = { R.color.tomato, R.color.amber, R.color.teal };

    // ---- L5：番茄果肉温润光（替代盘内水光焦散）----
    private static final int DISC_PULP_ALPHA = 46;
    private static final int DISC_PULP_WARM_ALPHA = 40;
    private static final float DISC_PULP_ORBIT_S = 14.0f;
    private static final float DISC_PULP_ORBIT_R_FRAC = 0.44f;
    private static final float DISC_PULP_R_FRAC = 0.92f;
    private static final float DISC_SPEC_BREATHE_S = 4.6f;
    private static final int DISC_BUBBLE_COUNT = 4;
    private static final float[] DISC_BUBBLE_R_DP = { 2.9f, 2.0f, 2.5f, 1.6f };
    private static final float[] DISC_BUBBLE_PERIOD_S = { 6.4f, 4.8f, 5.8f, 4.2f };
    private static final float[] DISC_BUBBLE_PHASE = { 0.05f, 0.42f, 0.70f, 0.24f };
    private static final float[] DISC_BUBBLE_ANGLE_DEG = { -146f, -34f, 148f, 32f };
    private static final float[] DISC_BUBBLE_R_FRAC = { 0.80f, 0.83f, 0.79f, 0.84f };
    private static final float[] DISC_BUBBLE_RISE_DP = { 5.0f, 4.2f, 5.6f, 3.6f };

    // ---- Paint（全部复用） ----
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackShadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint restHaloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barGlossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discBasePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discHiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discBottomPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discInnerLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discBubbleFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discBubbleRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discBubbleDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discPulpPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path discPath = new Path();
    private final Paint discUrgentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint urgentRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint elapsedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tipGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tipCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tipDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shimmerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint moteGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint moteCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trailGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trailHiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint clockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint kindPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint statusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    // 番茄苗成长插画
    private final Paint soilPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stemPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spLeafPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spFruitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spFruitShadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spFruitHiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spPetalPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spPetalCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sparklePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    // 环外蝴蝶 / 叶云
    private final Paint wingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wingAccentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wingBodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trailDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint decoLeafPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint decoLeafVeinPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint decoCloudPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    // PLAN-17 K2：纸面落影 / 圆环侧壁 / 底缘暗线 / 倒角高光 / 盘底侧壁 / 盘内凹面高光
    private final Paint castShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringWallPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wallEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimSweepPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discWallPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discTopShadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discBottomHiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF arc = new RectF();
    private final RectF auxArc = new RectF();
    private final Matrix unitMatrix = new Matrix();
    private final Path sparklePath = new Path();
    private final float density;
    private final int touchSlop;

    // ---- token 色（applyThemeColors 解析，无硬编码 hex） ----
    private int colorInk;
    private int colorMutedInk;
    private int colorTomato;
    private int colorTomatoDark;
    private int colorTomatoText;
    private int colorTeal;
    private int colorOk;
    private int colorOkText;
    private int colorAmber;
    private int colorIndigo;
    private int colorIndigoSoft;
    private int colorCard;
    private int colorGlassHi;
    private int colorLineStrong;
    private int colorOnPrimary;
    private final int[] moteColors = new int[MOTE_COUNT];

    // ---- 缓存的 Shader ----
    private RadialGradient haloFocus;
    private RadialGradient haloRest;
    private SweepGradient sweepFocus;
    private SweepGradient sweepRest;
    private LinearGradient trackShade;
    private LinearGradient discGlassShader;
    private RadialGradient discCoolGlow;
    private RadialGradient discSpecUnit;
    private RadialGradient discPulpUnit;
    private RadialGradient discPulpWarmUnit;
    private RadialGradient discBottom;
    private SweepGradient discEdgeSweep;
    private SweepGradient discInnerLineSweep;
    private RadialGradient discUrgent;
    private RadialGradient tipGlowFocus;
    private RadialGradient tipGlowRest;
    private final RadialGradient[] moteShaders = new RadialGradient[MOTE_COUNT];
    // PLAN-17 K2：纸面落影（单位径向）、厚度侧壁（纵向）、倒角高光（扫掠）、盘内凹面（横向）
    private RadialGradient shadowWideUnit;
    private RadialGradient shadowContactUnit;
    private LinearGradient wallFocus;
    private LinearGradient wallRest;
    private SweepGradient rimSweep;
    private LinearGradient discTopShade;
    private LinearGradient discBottomHi;

    // ---- 几何 ----
    private float cx;
    private float cy;
    private float arcR;
    private float ringOuterR;
    private float ringInnerR;
    private float discR;
    private float outerR;
    private float tickInnerR;
    private boolean geometryReady;

    // ---- 业务显示状态 ----
    private int totalSeconds = 25 * 60;
    private int remainingSeconds = 0;
    private String kindLabel = "";
    private String statusLabel = "";
    /** 休息（短休息 / 长休息）用休息色 teal→ok_text；专注 / 事务钟用 tomato→tomato_dark。 */
    private boolean restKind = false;

    /** 当前显示（插值后）的剩余比例 0~1 */
    private float shownRatio = 0f;
    private ValueAnimator ratioAnimator;
    /** 空闲 → 运行 首次进度插值使用弹性插值（弹性起转） */
    private boolean springNextRatio = false;

    // ---- 动效状态 ----
    private int timerState = STATE_IDLE;
    private boolean animationsOn = true;
    /** 环境动效强度 0~1（运行 1；暂停 / 空闲 0，平滑过渡） */
    private float energy = 0f;
    private ValueAnimator energyAnimator;

    /** 单一环境 ticker：仅 invalidate，时间相位用机时计算（呼吸 / 微光 / 粒子 / 蝴蝶 / 叶云） */
    private ValueAnimator ambientTicker;
    private long ambientTickBaseMs;
    private float ambientSecBase = 0f;
    private float ambientSec = 0f;
    /** 开始冲击波 0..1；-1 表示未激活 */
    private float shock = -1f;
    private ValueAnimator shockAnimator;
    /** 进度弧弹性脉动 1→0 */
    private float arcPulse = 0f;
    private ValueAnimator pulseAnimator;

    /** 每秒倒计时脉冲进度 0..1（sin 包络） */
    private float clockPulse = 0f;
    private boolean clockPulseHeart = false;
    private ValueAnimator clockPulseAnimator;

    /** 番茄苗阶段 0..3 与阶段切换弹跳进度（spring 可过冲） */
    private int sproutStage = 0;
    private float sproutStageAnim = 1f;
    private ValueAnimator sproutAnimator;

    // ---- 触摸 / 拖尾 ----
    private float trailAlpha = 0f;
    private float trailAngle = -90f;
    private ValueAnimator trailFadeAnimator;
    private boolean touchActive = false;
    private boolean touchDragging = false;
    private float touchDownX = 0f;
    private float touchDownY = 0f;
    private long touchDownMs = 0L;

    // ---- PLAN-17 K2：轻浮淡出 / 拖动 3D 倾斜 ----
    /** 轻浮权重 0~1（拖动时淡出为 0，松手恢复为 1） */
    private float floatDamp = 1f;
    private ValueAnimator floatDampAnimator;
    private ValueAnimator tiltAnimator;
    private float tiltStartX = 0f;
    private float tiltStartY = 0f;

    private OnRingClickListener ringClickListener;

    public TimerRingView(Context context) {
        this(context, null);
    }

    public TimerRingView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClickable(true);
        setFocusable(true);

        haloPaint.setStyle(Paint.Style.FILL);
        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeWidth(STROKE_DP * density);
        trackPaint.setStrokeCap(Paint.Cap.ROUND);
        trackShadePaint.setStyle(Paint.Style.STROKE);
        trackShadePaint.setStrokeWidth(STROKE_DP * density);
        trackShadePaint.setStrokeCap(Paint.Cap.ROUND);
        restHaloPaint.setStyle(Paint.Style.STROKE);
        restHaloPaint.setStrokeWidth((STROKE_DP + 4f) * density);
        restHaloPaint.setStrokeCap(Paint.Cap.ROUND);
        restHaloPaint.setAlpha(90);
        barPaint.setStyle(Paint.Style.STROKE);
        barPaint.setStrokeWidth(STROKE_DP * density);
        barPaint.setStrokeCap(Paint.Cap.ROUND);
        barGlossPaint.setStyle(Paint.Style.STROKE);
        barGlossPaint.setStrokeWidth(STROKE_DP * 0.36f * density);
        barGlossPaint.setStrokeCap(Paint.Cap.ROUND);
        discBasePaint.setStyle(Paint.Style.FILL);
        discHiPaint.setStyle(Paint.Style.FILL);
        discBottomPaint.setStyle(Paint.Style.FILL);
        discEdgePaint.setStyle(Paint.Style.STROKE);
        discEdgePaint.setStrokeWidth(2.2f * density);
        discEdgePaint.setStrokeCap(Paint.Cap.ROUND);
        discInnerLinePaint.setStyle(Paint.Style.STROKE);
        discInnerLinePaint.setStrokeWidth(1.2f * density);
        discInnerLinePaint.setStrokeCap(Paint.Cap.ROUND);
        discBubbleFillPaint.setStyle(Paint.Style.FILL);
        discBubbleRingPaint.setStyle(Paint.Style.STROKE);
        discBubbleRingPaint.setStrokeCap(Paint.Cap.ROUND);
        discBubbleDotPaint.setStyle(Paint.Style.FILL);
        discUrgentPaint.setStyle(Paint.Style.FILL);
        urgentRimPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);
        elapsedPaint.setStyle(Paint.Style.STROKE);
        elapsedPaint.setStrokeCap(Paint.Cap.ROUND);
        tipGlowPaint.setStyle(Paint.Style.FILL);
        tipCorePaint.setStyle(Paint.Style.FILL);
        tipDotPaint.setStyle(Paint.Style.FILL);
        shimmerPaint.setStyle(Paint.Style.STROKE);
        shimmerPaint.setStrokeWidth(2.6f * density);
        shimmerPaint.setStrokeCap(Paint.Cap.ROUND);
        moteGlowPaint.setStyle(Paint.Style.FILL);
        moteCorePaint.setStyle(Paint.Style.FILL);
        shockPaint.setStyle(Paint.Style.STROKE);
        shockPaint.setStrokeCap(Paint.Cap.ROUND);
        trailGlowPaint.setStyle(Paint.Style.STROKE);
        trailGlowPaint.setStrokeCap(Paint.Cap.ROUND);
        trailHiPaint.setStyle(Paint.Style.STROKE);
        trailHiPaint.setStrokeCap(Paint.Cap.ROUND);

        soilPaint.setStyle(Paint.Style.FILL);
        stemPaint.setStyle(Paint.Style.STROKE);
        stemPaint.setStrokeCap(Paint.Cap.ROUND);
        spLeafPaint.setStyle(Paint.Style.FILL);
        spFruitPaint.setStyle(Paint.Style.FILL);
        spFruitShadePaint.setStyle(Paint.Style.FILL);
        spFruitHiPaint.setStyle(Paint.Style.FILL);
        spPetalPaint.setStyle(Paint.Style.FILL);
        spPetalCorePaint.setStyle(Paint.Style.FILL);
        sparklePaint.setStyle(Paint.Style.FILL);
        wingPaint.setStyle(Paint.Style.FILL);
        wingAccentPaint.setStyle(Paint.Style.FILL);
        wingBodyPaint.setStyle(Paint.Style.FILL);
        trailDotPaint.setStyle(Paint.Style.FILL);
        decoLeafPaint.setStyle(Paint.Style.FILL);
        decoLeafVeinPaint.setStyle(Paint.Style.STROKE);
        decoLeafVeinPaint.setStrokeCap(Paint.Cap.ROUND);
        decoLeafVeinPaint.setStrokeWidth(0.8f * density);
        decoCloudPaint.setStyle(Paint.Style.FILL);
        castShadowPaint.setStyle(Paint.Style.FILL);
        ringWallPaint.setStyle(Paint.Style.STROKE);
        ringWallPaint.setStrokeWidth((STROKE_DP + WALL_STROKE_EXTRA_DP) * density);
        ringWallPaint.setStrokeCap(Paint.Cap.BUTT);
        wallEdgePaint.setStyle(Paint.Style.STROKE);
        wallEdgePaint.setStrokeWidth(1f * density);
        wallEdgePaint.setStrokeCap(Paint.Cap.ROUND);
        rimSweepPaint.setStyle(Paint.Style.STROKE);
        rimSweepPaint.setStrokeWidth(RIM_STROKE_DP * density);
        rimSweepPaint.setStrokeCap(Paint.Cap.ROUND);
        discWallPaint.setStyle(Paint.Style.FILL);
        discTopShadePaint.setStyle(Paint.Style.STROKE);
        discTopShadePaint.setStrokeWidth(3.2f * density);
        discTopShadePaint.setStrokeCap(Paint.Cap.ROUND);
        discBottomHiPaint.setStyle(Paint.Style.STROKE);
        discBottomHiPaint.setStrokeCap(Paint.Cap.ROUND);

        // 4 角星光路径（单位半径，绘制时缩放）：不分配对象
        sparklePath.moveTo(0f, -1f);
        sparklePath.lineTo(0.24f, -0.24f);
        sparklePath.lineTo(1f, 0f);
        sparklePath.lineTo(0.24f, 0.24f);
        sparklePath.lineTo(0f, 1f);
        sparklePath.lineTo(-0.24f, 0.24f);
        sparklePath.lineTo(-1f, 0f);
        sparklePath.lineTo(-0.24f, -0.24f);
        sparklePath.close();

        Typeface numberFace = ResourcesCompat.getFont(context, R.font.nunito_extrabold);
        Typeface textFace = ResourcesCompat.getFont(context, R.font.misans_medium);
        if (numberFace == null) numberFace = Typeface.DEFAULT_BOLD;
        if (textFace == null) textFace = Typeface.DEFAULT;

        clockPaint.setTextAlign(Paint.Align.CENTER);
        clockPaint.setTextSize(CLOCK_TEXT_SP * density);
        clockPaint.setTypeface(numberFace);
        clockPaint.setFontFeatureSettings("tnum");
        kindPaint.setTextAlign(Paint.Align.CENTER);
        kindPaint.setTypeface(textFace);
        kindPaint.setTextSize(12f * density);
        kindPaint.setLetterSpacing(0.08f);
        statusPaint.setTextAlign(Paint.Align.CENTER);
        statusPaint.setTypeface(textFace);
        statusPaint.setTextSize(13f * density);

        animationsOn = Motion.animationsEnabled(context);
        applyThemeColors();
    }

    /** 颜色随主题取（深色模式下资源自动切换；含透明度派生，不引入十六进制色值） */
    private void applyThemeColors() {
        Context c = getContext();
        if (c == null) return;
        colorInk = ContextCompat.getColor(c, R.color.ink);
        colorMutedInk = ContextCompat.getColor(c, R.color.muted_ink);
        colorTomato = ContextCompat.getColor(c, R.color.tomato);
        colorTomatoDark = ContextCompat.getColor(c, R.color.tomato_dark);
        colorTomatoText = ContextCompat.getColor(c, R.color.tomato_text);
        colorTeal = ContextCompat.getColor(c, R.color.teal);
        colorOk = ContextCompat.getColor(c, R.color.ok);
        colorOkText = ContextCompat.getColor(c, R.color.ok_text);
        colorAmber = ContextCompat.getColor(c, R.color.amber);
        colorIndigo = ContextCompat.getColor(c, R.color.indigo);
        colorIndigoSoft = ContextCompat.getColor(c, R.color.indigo_soft);
        colorCard = ContextCompat.getColor(c, R.color.card);
        colorGlassHi = ContextCompat.getColor(c, R.color.glass_hi);
        colorLineStrong = ContextCompat.getColor(c, R.color.line_strong);
        colorOnPrimary = ContextCompat.getColor(c, R.color.on_primary);
        for (int i = 0; i < MOTE_COUNT; i++) {
            moteColors[i] = ContextCompat.getColor(c, MOTE_COLOR_RES[i]);
        }
        trackPaint.setColor(colorIndigoSoft);
        restHaloPaint.setColor(colorOkText);
        barGlossPaint.setColor(colorOnPrimary);
        tipCorePaint.setColor(colorOnPrimary);
        moteCorePaint.setColor(colorGlassHi);
        shimmerPaint.setColor(colorGlassHi);
        clockPaint.setColor(colorInk);
        kindPaint.setColor(colorMutedInk);
        statusPaint.setColor(colorMutedInk);
        if (geometryReady) {
            ensureShaders();
        }
    }

    /** 取 token 色并替换 alpha（不引入新的十六进制色值） */
    private static int withAlpha(int color, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    /** 两色按比例线性混合（含 alpha），用于最后 10s 倒计时数字色呼吸（不引入新色值） */
    private static int mixColor(int from, int to, float f) {
        float t = clamp(f, 0f, 1f);
        float inv = 1f - t;
        int a = Math.round(((from >>> 24) & 0xFF) * inv + ((to >>> 24) & 0xFF) * t);
        int r = Math.round(((from >> 16) & 0xFF) * inv + ((to >> 16) & 0xFF) * t);
        int g = Math.round(((from >> 8) & 0xFF) * inv + ((to >> 8) & 0xFF) * t);
        int b = Math.round((from & 0xFF) * inv + (to & 0xFF) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private static void cancelAnimator(ValueAnimator animator) {
        if (animator != null) animator.cancel();
    }

    // ---------------- 几何与 Shader 缓存 ----------------

    private void ensureShaders() {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            geometryReady = false;
            return;
        }
        float size = Math.min(w, h);
        float stroke = STROKE_DP * density;
        float haloPad = HALO_PAD_DP * density;
        float pad = stroke / 2f + haloPad;
        float left = (w - size) / 2f + pad;
        float top = (h - size) / 2f + pad;
        arc.set(left, top, left + size - pad * 2f, top + size - pad * 2f);
        cx = w / 2f;
        cy = h / 2f;
        arcR = arc.width() / 2f;
        ringOuterR = arcR + stroke / 2f;
        ringInnerR = arcR - stroke / 2f;
        discR = Math.max(1f, ringInnerR - 10f * density);
        outerR = size / 2f;
        tickInnerR = ringOuterR + 4f * density;
        geometryReady = true;

        // L4：盘内焦散裁剪路径与共享纹理 bounds（圆盘外接正方形）
        discPath.reset();
        discPath.addCircle(cx, cy, discR, Path.Direction.CW);
        int discL = Math.round(cx - discR);
        int discT = Math.round(cy - discR);
        int discRight = Math.round(cx + discR);
        int discBottomPx = Math.round(cy + discR);

        // 环外柔光光晕（径向渐变，颜色烘焙 alpha，绘制时用 Paint alpha 调制明暗）
        float ringFrac = clamp(ringOuterR / outerR, 0.45f, 0.94f);
        float[] haloStops = { Math.max(0f, ringFrac - 0.10f), ringFrac, 1f };
        haloFocus = new RadialGradient(cx, cy, outerR,
                new int[] { withAlpha(colorTomato, 36), withAlpha(colorTomato, 112), withAlpha(colorTomato, 0) },
                haloStops, Shader.TileMode.CLAMP);
        haloRest = new RadialGradient(cx, cy, outerR,
                new int[] { withAlpha(colorTeal, 40), withAlpha(colorTeal, 130), withAlpha(colorTeal, 0) },
                haloStops, Shader.TileMode.CLAMP);

        // 进度弧双色渐变（SweepGradient 旋转 -90° 从顶部顺时针：起点色 → 中间深/末端色 → 起点色，满环无缝）
        Matrix rot = new Matrix();
        rot.setRotate(-90f, cx, cy);
        sweepFocus = new SweepGradient(cx, cy,
                new int[] { colorTomato, colorTomatoDark, colorTomato },
                new float[] { 0f, 0.5f, 1f });
        sweepFocus.setLocalMatrix(rot);
        sweepRest = new SweepGradient(cx, cy,
                new int[] { colorTeal, colorOkText, colorTeal },
                new float[] { 0f, 0.5f, 1f });
        sweepRest.setLocalMatrix(rot);

        // 玻璃轨道高光 / 内阴影叠层（纵向线性渐变）
        trackShade = new LinearGradient(cx, cy - ringOuterR, cx, cy + ringOuterR,
                new int[] { withAlpha(colorCard, 215), withAlpha(colorCard, 0), withAlpha(colorLineStrong, 34) },
                new float[] { 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);

        // L4：水光玻璃透镜盘底（纵向渐变 card α165 上 → 150 中 → 135 下）+ 冷调底光（indigo / teal 低 α）
        discGlassShader = new LinearGradient(cx, cy - discR, cx, cy + discR,
                new int[] { withAlpha(colorCard, 165), withAlpha(colorCard, 150), withAlpha(colorCard, 135) },
                new float[] { 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
        discCoolGlow = new RadialGradient(cx, cy + discR * 0.56f, discR * 1.04f,
                new int[] { withAlpha(colorIndigo, 30), withAlpha(colorTeal, 26), withAlpha(colorTeal, 0) },
                new float[] { 0f, 0.52f, 1f }, Shader.TileMode.CLAMP);
        discSpecUnit = new RadialGradient(0f, 0f, UNIT_R,
                new int[] { withAlpha(colorOnPrimary, 255), withAlpha(colorOnPrimary, 130), withAlpha(colorOnPrimary, 0) },
                new float[] { 0f, 0.48f, 1f }, Shader.TileMode.CLAMP);

        // L5：番茄果肉温润光（单位径向；绘制时 Matrix 缩放平移到盘内环绕位置）
        discPulpUnit = new RadialGradient(0f, 0f, UNIT_R,
                new int[] { withAlpha(colorOnPrimary, DISC_PULP_ALPHA), withAlpha(colorOnPrimary, 0) },
                new float[] { 0f, 1f }, Shader.TileMode.CLAMP);
        discPulpWarmUnit = new RadialGradient(0f, 0f, UNIT_R,
                new int[] { withAlpha(colorTomato, DISC_PULP_WARM_ALPHA), withAlpha(colorTomato, 0) },
                new float[] { 0f, 1f }, Shader.TileMode.CLAMP);
        discBottom = new RadialGradient(cx, cy + discR * 0.72f, discR * 0.95f,
                new int[] { withAlpha(colorLineStrong, 28), withAlpha(colorLineStrong, 0) },
                new float[] { 0f, 1f }, Shader.TileMode.CLAMP);
        // 外缘 2.2dp 折射亮弧（左上 on_primary α230 → 右下 0）；内圈 1.2dp 细亮线（底部偏亮 α120）
        discEdgeSweep = new SweepGradient(cx, cy,
                new int[] {
                        withAlpha(colorOnPrimary, 92), withAlpha(colorOnPrimary, 0),
                        withAlpha(colorOnPrimary, 44), withAlpha(colorOnPrimary, 122),
                        withAlpha(colorOnPrimary, 172), withAlpha(colorOnPrimary, 230),
                        withAlpha(colorOnPrimary, 198), withAlpha(colorOnPrimary, 140),
                        withAlpha(colorOnPrimary, 92)
                },
                new float[] { 0f, 0.125f, 0.25f, 0.375f, 0.5f, 0.625f, 0.75f, 0.875f, 1f });
        discInnerLineSweep = new SweepGradient(cx, cy,
                new int[] {
                        withAlpha(colorOnPrimary, 60), withAlpha(colorOnPrimary, 100),
                        withAlpha(colorOnPrimary, 120), withAlpha(colorOnPrimary, 100),
                        withAlpha(colorOnPrimary, 56), withAlpha(colorOnPrimary, 40),
                        withAlpha(colorOnPrimary, 34), withAlpha(colorOnPrimary, 44),
                        withAlpha(colorOnPrimary, 60)
                },
                new float[] { 0f, 0.125f, 0.25f, 0.375f, 0.5f, 0.625f, 0.75f, 0.875f, 1f });
        discUrgent = new RadialGradient(cx, cy, discR,
                new int[] { withAlpha(colorTomato, 0), withAlpha(colorTomato, 0), withAlpha(colorTomato, 122) },
                new float[] { 0f, 0.72f, 1f }, Shader.TileMode.CLAMP);

        // 末端发光球（单位径向右渐变，绘制时 Matrix 缩放平移）
        tipGlowFocus = new RadialGradient(0f, 0f, UNIT_R,
                new int[] { withAlpha(colorTomatoDark, 215), withAlpha(colorTomato, 92), withAlpha(colorTomato, 0) },
                new float[] { 0f, 0.42f, 1f }, Shader.TileMode.CLAMP);
        tipGlowRest = new RadialGradient(0f, 0f, UNIT_R,
                new int[] { withAlpha(colorOkText, 215), withAlpha(colorOkText, 92), withAlpha(colorOkText, 0) },
                new float[] { 0f, 0.42f, 1f }, Shader.TileMode.CLAMP);

        // 绕行微光粒子（每颗一个单位径向渐变）
        for (int i = 0; i < MOTE_COUNT; i++) {
            moteShaders[i] = new RadialGradient(0f, 0f, UNIT_R,
                    new int[] { withAlpha(moteColors[i], 255), withAlpha(moteColors[i], 0) },
                    new float[] { 0f, 1f }, Shader.TileMode.CLAMP);
        }

        // PLAN-17 K2：纸面落影（单位径向渐变，绘制时 Matrix 缩放平移 + Paint alpha 随浮高调制）
        shadowWideUnit = new RadialGradient(0f, 0f, UNIT_R,
                new int[] { withAlpha(colorLineStrong, SHADOW_WIDE_BAKE_ALPHA), withAlpha(colorLineStrong, 0) },
                new float[] { 0f, 1f }, Shader.TileMode.CLAMP);
        shadowContactUnit = new RadialGradient(0f, 0f, UNIT_R,
                new int[] { withAlpha(colorInk, SHADOW_CONTACT_BAKE_ALPHA), withAlpha(colorInk, 0) },
                new float[] { 0f, 1f }, Shader.TileMode.CLAMP);

        // 厚度侧壁纵向渐变（专注 tomato_dark → tomato_text；休息 ok_text → ok，α≈235）
        wallFocus = new LinearGradient(cx, cy - ringOuterR, cx, cy + ringOuterR,
                new int[] { withAlpha(colorTomatoDark, 235), withAlpha(colorTomatoText, 235) },
                new float[] { 0f, 1f }, Shader.TileMode.CLAMP);
        wallRest = new LinearGradient(cx, cy - ringOuterR, cx, cy + ringOuterR,
                new int[] { withAlpha(colorOkText, 235), withAlpha(colorOk, 235) },
                new float[] { 0f, 1f }, Shader.TileMode.CLAMP);

        // 倒角高光 SweepGradient（0°=右，顺时针；225° 左上最亮 α170 → 45° 右下淡出为 0）
        rimSweep = new SweepGradient(cx, cy,
                new int[] {
                        withAlpha(colorOnPrimary, 44), withAlpha(colorOnPrimary, 0),
                        withAlpha(colorOnPrimary, 30), withAlpha(colorOnPrimary, 88),
                        withAlpha(colorOnPrimary, 136), withAlpha(colorOnPrimary, 170),
                        withAlpha(colorOnPrimary, 150), withAlpha(colorOnPrimary, 108),
                        withAlpha(colorOnPrimary, 44)
                },
                new float[] { 0f, 0.125f, 0.25f, 0.375f, 0.5f, 0.625f, 0.75f, 0.875f, 1f });

        // 玻璃盘内凹：顶部内阴影（横向两端淡出）+ 底部内高光（横向两端淡出）
        discTopShade = new LinearGradient(cx - discR, cy, cx + discR, cy,
                new int[] { withAlpha(colorLineStrong, 0), withAlpha(colorLineStrong, 46), withAlpha(colorLineStrong, 0) },
                new float[] { 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
        discBottomHi = new LinearGradient(cx - discR, cy, cx + discR, cy,
                new int[] { withAlpha(colorOnPrimary, 0), withAlpha(colorOnPrimary, 80), withAlpha(colorOnPrimary, 0) },
                new float[] { 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
    }

    // ---------------- 生命周期 / 可见性 ----------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        animationsOn = Motion.animationsEnabled(getContext());
        applyThemeColors();
        ensureShaders();
        updateAmbientTicker();
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAllAnimators();
        animate().cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility != VISIBLE) {
            cancelTransientAnimators();
        } else if (isAttachedToWindow()) {
            animationsOn = Motion.animationsEnabled(getContext());
            updateAmbientTicker();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != VISIBLE) {
            stopAmbientTicker();
        } else if (isAttachedToWindow()) {
            updateAmbientTicker();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        geometryReady = false;
        ensureShaders();
        // PLAN-17 K2：3D 倾斜透视（约 8× 视图高度 px，避免透视畸变）
        if (h > 0) setCameraDistance(8f * h);
    }

    private void cancelAllAnimators() {
        cancelAnimator(ratioAnimator);
        ratioAnimator = null;
        stopAmbientTicker();
        cancelAnimator(energyAnimator);
        energyAnimator = null;
        cancelTransientAnimators();
    }

    private void cancelTransientAnimators() {
        stopAmbientTicker();
        cancelAnimator(energyAnimator);
        energyAnimator = null;
        cancelAnimator(shockAnimator);
        shockAnimator = null;
        shock = -1f;
        cancelAnimator(pulseAnimator);
        pulseAnimator = null;
        arcPulse = 0f;
        cancelAnimator(clockPulseAnimator);
        clockPulseAnimator = null;
        clockPulse = 0f;
        cancelAnimator(sproutAnimator);
        sproutAnimator = null;
        sproutStageAnim = 1f;
        cancelAnimator(trailFadeAnimator);
        trailFadeAnimator = null;
        trailAlpha = 0f;
        touchActive = false;
        touchDragging = false;
        cancelAnimator(tiltAnimator);
        tiltAnimator = null;
        setRotationX(0f);
        setRotationY(0f);
        cancelAnimator(floatDampAnimator);
        floatDampAnimator = null;
        floatDamp = 1f;
    }

    // ---------------- 环境动效驱动 ----------------

    /** 页面可见且允许动画时维持单一 ticker（运行 / 暂停 / 空闲的蝴蝶轻摆与叶云漂浮都需要，强度由 energy 区分）。 */
    private void updateAmbientTicker() {
        boolean shouldRun = animationsOn && isAttachedToWindow() && isShown();
        if (shouldRun) {
            startAmbientTicker();
        } else {
            stopAmbientTicker();
        }
    }

    private void startAmbientTicker() {
        if (ambientTicker != null) return;
        ambientTickBaseMs = SystemClock.uptimeMillis();
        ambientSec = ambientSecBase;
        ambientTicker = ValueAnimator.ofFloat(0f, 1f);
        ambientTicker.setDuration(1000L);
        ambientTicker.setRepeatCount(ValueAnimator.INFINITE);
        ambientTicker.setInterpolator(new LinearInterpolator());
        ambientTicker.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                ambientSec = ambientSecBase + (SystemClock.uptimeMillis() - ambientTickBaseMs) / 1000f;
                invalidate();
            }
        });
        ambientTicker.start();
    }

    private void stopAmbientTicker() {
        if (ambientTicker == null) return;
        ambientSec = ambientSecBase + (SystemClock.uptimeMillis() - ambientTickBaseMs) / 1000f;
        ambientSecBase = ambientSec;
        cancelAnimator(ambientTicker);
        ambientTicker = null;
    }

    private void animateEnergy(float target) {
        cancelAnimator(energyAnimator);
        energyAnimator = null;
        if (!animationsOn || !isAttachedToWindow()) {
            energy = target;
            return;
        }
        energyAnimator = ValueAnimator.ofFloat(energy, target);
        energyAnimator.setDuration(ENERGY_MS);
        energyAnimator.setInterpolator(new DecelerateInterpolator());
        energyAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                energy = clamp((Float) animation.getAnimatedValue(), 0f, 1f);
                invalidate();
            }
        });
        energyAnimator.start();
    }

    private void startShockwave() {
        cancelAnimator(shockAnimator);
        shock = 0f;
        shockAnimator = ValueAnimator.ofFloat(0f, 1f);
        shockAnimator.setDuration(SHOCK_MS);
        shockAnimator.setInterpolator(new DecelerateInterpolator(1.6f));
        shockAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                shock = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        shockAnimator.start();
    }

    private void startArcPulse() {
        cancelAnimator(pulseAnimator);
        arcPulse = 1f;
        pulseAnimator = ValueAnimator.ofFloat(1f, 0f);
        pulseAnimator.setDuration(PULSE_MS);
        pulseAnimator.setInterpolator(new DecelerateInterpolator(1.4f));
        pulseAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                arcPulse = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        pulseAnimator.start();
    }

    /** 每秒剩余变化时触发倒计时脉冲（普通 140ms 轻脉冲；最后 10s 220ms 心跳 1.0→1.06→1.0）。 */
    private void startClockPulse(boolean heart) {
        cancelAnimator(clockPulseAnimator);
        clockPulseHeart = heart;
        clockPulse = 0f;
        clockPulseAnimator = ValueAnimator.ofFloat(0f, 1f);
        clockPulseAnimator.setDuration(heart ? CLOCK_HEART_MS : CLOCK_PULSE_MS);
        clockPulseAnimator.setInterpolator(new DecelerateInterpolator());
        clockPulseAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                clockPulse = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        clockPulseAnimator.start();
    }

    // ---------------- 对外 API ----------------

    /** 环外缘半径（px，相对视图中心，含玻璃轨道外缘）；供计时页环境层（PLAN-17 K1）读取，不改变绘制。 */
    public float getOuterRadiusPx() {
        if (geometryReady) return ringOuterR;
        int size = Math.min(getWidth(), getHeight());
        return size > 0 ? size / 2f - HALO_PAD_DP * density : 0f;
    }

    /** 绑定圆环点击回调（与主按钮同逻辑）。 */
    public void setOnRingClickListener(OnRingClickListener listener) {
        ringClickListener = listener;
    }

    /** 计时状态（STATE_IDLE / STATE_RUNNING / STATE_PAUSED）：驱动状态动效与过渡（开始冲击波 / 暂停屏息）。 */
    public void setTimerState(int state) {
        if (state == timerState) return;
        int old = timerState;
        timerState = state;
        animationsOn = Motion.animationsEnabled(getContext());
        if (state == STATE_RUNNING) {
            springNextRatio = (old == STATE_IDLE);
            if (animationsOn && isAttachedToWindow()) {
                if (old == STATE_IDLE) startShockwave();
                startArcPulse();
            }
            animateEnergy(1f);
        } else {
            cancelAnimator(clockPulseAnimator);
            clockPulseAnimator = null;
            clockPulse = 0f;
            animateEnergy(0f);
        }
        // 阶段动画仅在运行中播放；暂停 / 空闲时直接落到静态终态
        if (state != STATE_RUNNING) {
            cancelAnimator(sproutAnimator);
            sproutAnimator = null;
            sproutStageAnim = 1f;
        }
        updateAmbientTicker();
        invalidate();
    }

    /** 设置总长（秒）、剩余（秒）与计时类型标签（兼容旧调用）。 */
    public void setProgress(int totalSeconds, int remainingSeconds, String kindLabel) {
        setProgress(totalSeconds, remainingSeconds, kindLabel, null);
    }

    /** 设置总长（秒）、剩余（秒）、计时类型标签与状态小字（待开始 / 专注中 / 已暂停）。 */
    public void setProgress(int totalSeconds, int remainingSeconds, String kindLabel, String statusLabel) {
        setProgress(totalSeconds, remainingSeconds, kindLabel, statusLabel, false);
    }

    /**
     * 设置总长（秒）、剩余（秒）、计时类型标签、状态小字，并指定进度是否使用休息色（teal→ok_text）。
     * 休息时进度条外侧叠加 ok_text 淡色托底（teal 与 indigo_soft 轨道对比不足时保证图形可见）。
     * 每秒剩余的整数变化驱动倒计时脉冲 / 番茄苗阶段成长（均由 view 内部比较触发，不改业务）。
     */
    public void setProgress(int totalSeconds, int remainingSeconds, String kindLabel, String statusLabel,
                            boolean rest) {
        restKind = rest;
        int prevRemaining = this.remainingSeconds;
        this.totalSeconds = Math.max(1, totalSeconds);
        this.remainingSeconds = Math.max(0, remainingSeconds);
        this.kindLabel = (kindLabel == null) ? "" : kindLabel;
        this.statusLabel = (statusLabel == null) ? "" : statusLabel;
        rebuildDescription();

        boolean changed = this.remainingSeconds != prevRemaining;
        updateSproutStage();
        if (changed && animationsOn && isAttachedToWindow() && timerState == STATE_RUNNING) {
            startClockPulse(this.remainingSeconds <= URGENT_SECONDS);
        }
        animateTo(targetRatio());
        updateAmbientTicker();
        invalidate();
    }

    /** 无障碍：类型 + 状态 + 剩余时间（SPEC §15.6；不含任务名） */
    private void rebuildDescription() {
        StringBuilder sb = new StringBuilder();
        if (!kindLabel.isEmpty()) sb.append(kindLabel).append(" · ");
        if (!statusLabel.isEmpty()) sb.append(statusLabel).append(" · ");
        sb.append("剩余 ").append(describeRemaining(remainingSeconds));
        setContentDescription(sb.toString());
    }

    private float targetRatio() {
        float ratio = (totalSeconds > 0) ? ((float) remainingSeconds / totalSeconds) : 0f;
        return clamp(ratio, 0f, 1f);
    }

    /** 已用时间比例：elapsed = 1 - remaining/total，空闲按 0（驱动番茄苗成长阶段）。 */
    private float elapsedFraction() {
        if (timerState == STATE_IDLE) return 0f;
        return clamp(1f - targetRatio(), 0f, 1f);
    }

    private static int stageFor(float elapsed) {
        if (elapsed < 0.25f) return 0;
        if (elapsed < 0.5f) return 1;
        if (elapsed < 0.75f) return 2;
        return 3;
    }

    /** 番茄苗阶段切换：运行中播放 300ms 弹性生长弹跳；暂停 / 空闲 / 关闭动画直接静态终态。 */
    private void updateSproutStage() {
        int next = stageFor(elapsedFraction());
        if (next == sproutStage) return;
        sproutStage = next;
        if (animationsOn && isAttachedToWindow() && isShown() && timerState == STATE_RUNNING) {
            cancelAnimator(sproutAnimator);
            sproutStageAnim = 0f;
            sproutAnimator = ValueAnimator.ofFloat(0f, 1f);
            sproutAnimator.setDuration(SPROUT_STAGE_MS);
            sproutAnimator.setInterpolator(Motion.springInterpolator());
            sproutAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    sproutStageAnim = (Float) animation.getAnimatedValue();
                    invalidate();
                }
            });
            sproutAnimator.start();
        } else {
            cancelAnimator(sproutAnimator);
            sproutAnimator = null;
            sproutStageAnim = 1f;
        }
    }

    /** 剩余比例平滑插值（SPEC §15.5；连续插值契约 Motion.RING） */
    private void animateTo(float target) {
        cancelAnimator(ratioAnimator);
        ratioAnimator = null;
        if (!Motion.animationsEnabled(getContext())) {
            shownRatio = target;
            springNextRatio = false;
            invalidate();
            return;
        }
        ratioAnimator = ValueAnimator.ofFloat(shownRatio, target);
        ratioAnimator.setDuration(Motion.RING);
        boolean spring = springNextRatio;
        springNextRatio = false;
        if (spring) {
            ratioAnimator.setInterpolator(Motion.springInterpolator());
        }
        ratioAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                shownRatio = clamp((Float) animation.getAnimatedValue(), 0f, 1f);
                invalidate();
            }
        });
        ratioAnimator.start();
    }

    /** MM:SS */
    public static String format(int totalSeconds) {
        int s = Math.max(0, totalSeconds);
        int m = s / 60;
        int sec = s % 60;
        if (m > 99) m = 99;
        return (m < 10 ? "0" : "") + m + ":" + (sec < 10 ? "0" : "") + sec;
    }

    /** 「12 分 30 秒」——无障碍朗读用 */
    public static String describeRemaining(int seconds) {
        int s = Math.max(0, seconds);
        return (s / 60) + " 分 " + (s % 60) + " 秒";
    }

    // ---------------- 触摸交互（纯视觉） ----------------

    private boolean withinRing(float x, float y) {
        if (!geometryReady) ensureShaders();
        if (!geometryReady) return false;
        float dx = x - cx;
        float dy = y - cy;
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        return d <= ringOuterR + 16f * density;
    }

    private float touchAngle(float x, float y) {
        return (float) Math.toDegrees(Math.atan2(y - cy, x - cx));
    }

    private void pressDown() {
        if (!animationsOn) return;
        animate().scaleX(PRESS_SCALE).scaleY(PRESS_SCALE)
                .setDuration(120L)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    private void pressUp() {
        if (!animationsOn) {
            setScaleX(1f);
            setScaleY(1f);
            return;
        }
        animate().scaleX(1f).scaleY(1f)
                .setDuration(340L)
                .setInterpolator(Motion.springInterpolator())
                .start();
    }

    private void startTrailFade() {
        cancelAnimator(trailFadeAnimator);
        trailFadeAnimator = null;
        if (!animationsOn) {
            trailAlpha = 0f;
            invalidate();
            return;
        }
        trailFadeAnimator = ValueAnimator.ofFloat(trailAlpha, 0f);
        trailFadeAnimator.setDuration(TRAIL_FADE_MS);
        trailFadeAnimator.setInterpolator(new DecelerateInterpolator());
        trailFadeAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                trailAlpha = clamp((Float) animation.getAnimatedValue(), 0f, 1f);
                invalidate();
            }
        });
        trailFadeAnimator.start();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return false;
        float x = event.getX();
        float y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (!withinRing(x, y)) return false;
                touchActive = true;
                touchDragging = false;
                touchDownX = x;
                touchDownY = y;
                touchDownMs = SystemClock.uptimeMillis();
                cancelAnimator(trailFadeAnimator);
                trailFadeAnimator = null;
                trailAngle = touchAngle(x, y);
                trailAlpha = 1f;
                pressDown();
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!touchActive) break;
                float dx = x - touchDownX;
                float dy = y - touchDownY;
                if (!touchDragging && dx * dx + dy * dy > touchSlop * touchSlop) {
                    touchDragging = true;
                    setFloatTarget(0f);
                }
                if (touchDragging) applyDragTilt(x, y);
                cancelAnimator(trailFadeAnimator);
                trailFadeAnimator = null;
                trailAngle = touchAngle(x, y);
                trailAlpha = 1f;
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                if (!touchActive) break;
                touchActive = false;
                pressUp();
                startTrailFade();
                releaseDragTilt();
                boolean tap = !touchDragging
                        && (SystemClock.uptimeMillis() - touchDownMs) < 600L
                        && withinRing(x, y);
                if (tap) performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (!touchActive) break;
                touchActive = false;
                pressUp();
                startTrailFade();
                releaseDragTilt();
                return true;
            default:
                break;
        }
        return super.onTouchEvent(event);
    }

    /** PLAN-17 K2：拖动中按触点相对环心位置施加 3D 倾斜（rotationY / rotationX 最大 ±8°）。 */
    private void applyDragTilt(float x, float y) {
        if (!animationsOn) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        cancelAnimator(tiltAnimator);
        tiltAnimator = null;
        float nx = clamp((x - cx) / (w * 0.5f), -1f, 1f);
        float ny = clamp(-(y - cy) / (h * 0.5f), -1f, 1f);
        setRotationY(nx * TILT_MAX_DEG);
        setRotationX(ny * TILT_MAX_DEG);
        invalidate();
    }

    /** PLAN-17 K2：松手 / 取消后 380ms 弹簧回正 + 恢复轻浮；关闭动画时直接归零。 */
    private void releaseDragTilt() {
        setFloatTarget(1f);
        cancelAnimator(tiltAnimator);
        tiltAnimator = null;
        float startX = getRotationX();
        float startY = getRotationY();
        if (!animationsOn || (Math.abs(startX) < 0.01f && Math.abs(startY) < 0.01f)) {
            setRotationX(0f);
            setRotationY(0f);
            invalidate();
            return;
        }
        tiltStartX = startX;
        tiltStartY = startY;
        tiltAnimator = ValueAnimator.ofFloat(1f, 0f);
        tiltAnimator.setDuration(TILT_RETURN_MS);
        tiltAnimator.setInterpolator(Motion.springInterpolator());
        tiltAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float f = clamp((Float) animation.getAnimatedValue(), 0f, 1f);
                setRotationX(tiltStartX * f);
                setRotationY(tiltStartY * f);
                invalidate();
            }
        });
        tiltAnimator.start();
    }

    /** PLAN-17 K2：轻浮权重目标（拖动时淡出为 0，松手恢复为 1）；关闭动画时直接落终态。 */
    private void setFloatTarget(float target) {
        cancelAnimator(floatDampAnimator);
        floatDampAnimator = null;
        if (floatDamp == target) return;
        if (!animationsOn || !isAttachedToWindow()) {
            floatDamp = target;
            invalidate();
            return;
        }
        floatDampAnimator = ValueAnimator.ofFloat(floatDamp, target);
        floatDampAnimator.setDuration(FLOAT_DAMP_MS);
        floatDampAnimator.setInterpolator(new DecelerateInterpolator());
        floatDampAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                floatDamp = clamp((Float) animation.getAnimatedValue(), 0f, 1f);
                invalidate();
            }
        });
        floatDampAnimator.start();
    }

    @Override
    public boolean performClick() {
        super.performClick();
        if (ringClickListener != null) {
            ringClickListener.onRingClick();
        }
        return true;
    }

    // ---------------- 绘制 ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        if (!geometryReady) ensureShaders();
        if (!geometryReady) return;

        final float stroke = STROKE_DP * density;
        final boolean running = timerState == STATE_RUNNING;
        final boolean paused = timerState == STATE_PAUSED;
        final float t = animationsOn ? ambientSec : 0f;
        final boolean urgent = running && animationsOn && remainingSeconds <= URGENT_SECONDS;
        final float urgentBeat = urgent
                ? 0.5f + 0.5f * (float) Math.sin(2.0 * Math.PI * (t / URGENT_BREATHE_S))
                : 0f;
        final float breathe = (running && animationsOn)
                ? (0.5f - 0.5f * (float) Math.cos(2.0 * Math.PI * (t / BREATHE_S)))
                : 0.5f;
        final float energy = clamp(this.energy, 0f, 1f);
        final float ratio = clamp(shownRatio, 0f, 1f);
        final float sweep = 360f * ratio;
        final float elapsed = elapsedFraction();

        // PLAN-17 K2：轻浮（除纸面落影外整体随 t 上下浮动；拖动时 floatDamp→0 淡出；关闭动画时静态终态）
        final float floatAmpDp;
        final float floatPeriodS;
        if (running) {
            floatAmpDp = FLOAT_RUN_AMP_DP;
            floatPeriodS = FLOAT_RUN_PERIOD_S;
        } else if (paused) {
            floatAmpDp = FLOAT_PAUSE_AMP_DP;
            floatPeriodS = FLOAT_PAUSE_PERIOD_S;
        } else {
            floatAmpDp = FLOAT_IDLE_AMP_DP;
            floatPeriodS = FLOAT_IDLE_PERIOD_S;
        }
        final float floatNorm = (animationsOn && floatDamp > 0.001f)
                ? (float) Math.sin(2.0 * Math.PI * (t / floatPeriodS)) * clamp(floatDamp, 0f, 1f)
                : 0f;
        final float floatY = floatNorm * floatAmpDp * density;

        // -1) 纸面落影（最底层，固定于纸面不随漂浮移动；随浮高微调）
        drawCastShadows(canvas, floatNorm);

        // 以下全部随轻浮上下平移（shader 坐标随 canvas 矩阵同步平移）
        canvas.save();
        if (floatY != 0f) canvas.translate(0f, floatY);

        // 0) 环外柔光光晕（运行 2.8s 呼吸；暂停减弱静止；空闲静态柔光）
        float haloAmp;
        if (running) {
            haloAmp = 0.46f + 0.54f * breathe;
        } else if (paused) {
            haloAmp = 0.26f;
        } else {
            haloAmp = 0.42f;
        }
        haloPaint.setShader(restKind ? haloRest : haloFocus);
        haloPaint.setAlpha(Math.round(255f * haloAmp));
        canvas.drawCircle(cx, cy, outerR, haloPaint);
        haloPaint.setShader(null);

        // 0.5) 环外极低 α 漂浮小叶子 / 小云
        drawBackdropDeco(canvas, t);

        // 0.6) 环外环绕小蝴蝶（绘制在环与轨道下方：不遮挡环面内容、不拦截触摸）
        drawButterfly(canvas, t, energy, running, paused);

        // 0.8) PLAN-17 K2：圆环厚度侧壁（向下偏移 5.5dp）+ 底部外缘暗线，在 track 之前
        drawRingWall(canvas);

        // 1) 60 格外圈刻度：进度末端附近渐亮
        drawTicks(canvas, ratio);

        // 2) 玻璃轨道（indigo_soft 底 + 高光 / 内阴影叠层）
        canvas.drawArc(arc, 0f, 360f, false, trackPaint);
        trackShadePaint.setShader(trackShade);
        canvas.drawArc(arc, 0f, 360f, false, trackShadePaint);
        trackShadePaint.setShader(null);

        // 2.5) 已流逝段极细「已走过」轨迹（低 α line_strong）
        float elapsedSweep = 360f - sweep;
        if (elapsedSweep > 0.8f && ratio < 0.9995f) {
            elapsedPaint.setColor(withAlpha(colorLineStrong, paused ? 46 : 80));
            elapsedPaint.setStrokeWidth(1.5f * density);
            canvas.drawArc(arc, -90f + sweep, elapsedSweep, false, elapsedPaint);
        }

        // 3) 环内玻璃盘（L4：水光玻璃透镜）
        drawGlassDisc(canvas, t, energy, urgent, urgentBeat);

        // 3.5) 最后 10s：盘边缘泛红呼吸加快
        if (urgent) {
            drawUrgentDisc(canvas, urgentBeat);
        }

        // 4) 进度弧 + 高光 + 旋转微光 + 末端发光球
        if (ratio > 0f) {
            drawProgress(canvas, ratio, sweep, running, paused, breathe, energy, stroke, t, urgentBeat);
        }

        // 4.5) PLAN-17 K2：轨道外缘倒角高光（1.6dp 细弧，左上最亮 → 右下淡出）
        drawRimChamfer(canvas);

        // 5) 绕行微光粒子（运行中；暂停 / 空闲淡出）
        if (energy > 0.02f) {
            drawMotes(canvas, t, energy, stroke);
        }

        // 6) 开始瞬间环形冲击波
        if (shock >= 0f && shock <= 1f) {
            float p = shock;
            float sr = ringOuterR + 2f * density + p * 26f * density;
            shockPaint.setColor(restKind ? colorOkText : colorTomato);
            shockPaint.setStrokeWidth((5f * (1f - 0.7f * p) + 1f) * density);
            shockPaint.setAlpha(Math.round(150f * (1f - p) * (1f - p)));
            canvas.drawCircle(cx, cy, sr, shockPaint);
        }

        // 7) 触点高亮光弧拖尾（跟随手指，松手淡出）
        if (trailAlpha > 0.01f) {
            int glowAlpha = Math.round(170f * trailAlpha * 0.48f);
            trailGlowPaint.setColor(withAlpha(restKind ? colorOkText : colorTomato, glowAlpha));
            trailGlowPaint.setStrokeWidth(stroke + 5f * density);
            canvas.drawArc(arc, trailAngle - TRAIL_HALF_DEG, TRAIL_HALF_DEG * 2f, false, trailGlowPaint);
            trailHiPaint.setColor(withAlpha(colorCard, Math.round(215f * trailAlpha)));
            trailHiPaint.setStrokeWidth(stroke * 0.36f);
            canvas.drawArc(arc, trailAngle - TRAIL_HALF_DEG * 0.8f, TRAIL_HALF_DEG * 1.6f, false, trailHiPaint);
        }

        // 8) 环内文字与番茄苗：类型 / 超大倒计时 / 状态 / 番茄苗成长
        drawCenterText(canvas, t, running, elapsed, urgentBeat);

        canvas.restore();
    }

    /** PLAN-17 K2：纸面落影（最底层，固定纸面不随漂浮移动；随浮高微调：上浮略淡略收，下沉略深略展）。 */
    private void drawCastShadows(Canvas canvas, float floatNorm) {
        float d = density;
        // 静止（floatNorm=0）时 Paint alpha 0.85 × 烘焙 α40/26 = α34/22
        float alphaMul = clamp(0.85f + 0.15f * floatNorm, 0.5f, 1f);
        float radMul = clamp(1f + 0.035f * floatNorm, 0.85f, 1.15f);
        int paintAlpha = Math.min(255, Math.round(255f * alphaMul));

        float wideR = ringOuterR * SHADOW_WIDE_R_SCALE * radMul;
        float wideCy = cy + SHADOW_WIDE_OFFSET_DP * d;
        unitMatrix.reset();
        unitMatrix.setScale(wideR / UNIT_R, wideR / UNIT_R);
        unitMatrix.postTranslate(cx, wideCy);
        shadowWideUnit.setLocalMatrix(unitMatrix);
        castShadowPaint.setShader(shadowWideUnit);
        castShadowPaint.setAlpha(paintAlpha);
        canvas.drawCircle(cx, wideCy, wideR, castShadowPaint);

        float contactR = ringOuterR * SHADOW_CONTACT_R_SCALE * radMul;
        float contactCy = cy + SHADOW_CONTACT_OFFSET_DP * d;
        unitMatrix.reset();
        unitMatrix.setScale(contactR / UNIT_R, contactR / UNIT_R);
        unitMatrix.postTranslate(cx, contactCy);
        shadowContactUnit.setLocalMatrix(unitMatrix);
        castShadowPaint.setShader(shadowContactUnit);
        castShadowPaint.setAlpha(paintAlpha);
        canvas.drawCircle(cx, contactCy, contactR, castShadowPaint);

        castShadowPaint.setShader(null);
        castShadowPaint.setAlpha(255);
    }

    /** PLAN-17 K2：圆环厚度侧壁（同半径、向下 5.5dp、笔宽 stroke+1dp、纵向渐变 α≈235）+ 底部外缘 1dp 暗线。 */
    private void drawRingWall(Canvas canvas) {
        float d = density;
        ringWallPaint.setShader(restKind ? wallRest : wallFocus);
        canvas.save();
        canvas.translate(0f, WALL_OFFSET_DP * d);
        canvas.drawCircle(cx, cy, arcR, ringWallPaint);
        ringWallPaint.setShader(null);
        float edgeR = ringOuterR + 0.5f * d;
        auxArc.set(cx - edgeR, cy - edgeR, cx + edgeR, cy + edgeR);
        wallEdgePaint.setColor(withAlpha(colorLineStrong, 64));
        canvas.drawArc(auxArc, 22f, 136f, false, wallEdgePaint);
        canvas.restore();
    }

    /** PLAN-17 K2：轨道外缘倒角高光（1.6dp 细弧，SweepGradient 左上最亮 α≈170 → 右下淡出）。 */
    private void drawRimChamfer(Canvas canvas) {
        rimSweepPaint.setShader(rimSweep);
        canvas.drawCircle(cx, cy, ringOuterR - 0.8f * density, rimSweepPaint);
        rimSweepPaint.setShader(null);
    }

    private void drawTicks(Canvas canvas, float ratio) {
        int tickBase = restKind ? colorOkText : colorTomato;
        float tipAngle = -90f + 360f * ratio;
        boolean hasTip = ratio < 0.995f;
        for (int i = 0; i < 60; i++) {
            boolean major = (i % 5) == 0;
            float ang = -90f + i * 6f;
            double theta = Math.toRadians(ang);
            float outer = tickInnerR + (major ? 6f : 3f) * density;
            float near = 0f;
            if (hasTip) {
                float delta = Math.abs(normalizeDelta(ang - tipAngle));
                near = Math.max(0f, 1f - delta / 28f);
            }
            int base = major ? 96 : 56;
            int boost = Math.round((major ? 130 : 120) * near * near);
            int alpha = Math.min(255, base + boost);
            tickPaint.setColor(tickBase);
            tickPaint.setAlpha(alpha);
            tickPaint.setStrokeWidth((major ? 1.9f : 1.2f) * density);
            float cos = (float) Math.cos(theta);
            float sin = (float) Math.sin(theta);
            canvas.drawLine(cx + tickInnerR * cos, cy + tickInnerR * sin,
                    cx + outer * cos, cy + outer * sin, tickPaint);
        }
    }

    private static float normalizeDelta(float delta) {
        float d = delta % 360f;
        if (d > 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    private void drawGlassDisc(Canvas canvas, float t, float energy, boolean urgent, float urgentBeat) {
        // PLAN-17 K2：盘底托盘厚度（向下 3.5dp 侧壁，line_strong 低 α）
        canvas.save();
        canvas.translate(0f, DISC_WALL_OFFSET_DP * density);
        discWallPaint.setColor(withAlpha(colorLineStrong, 46));
        canvas.drawCircle(cx, cy, discR, discWallPaint);
        canvas.restore();

        // L4：磨砂玻璃盘底（纵向渐变 card α165 → 150 → 135）+ 冷调底光（indigo / teal 低 α）+ 底部内阴影
        discBasePaint.setShader(discGlassShader);
        canvas.drawCircle(cx, cy, discR, discBasePaint);
        discBasePaint.setShader(null);
        discHiPaint.setShader(discCoolGlow);
        canvas.drawCircle(cx, cy, discR, discHiPaint);
        discHiPaint.setShader(null);
        discBottomPaint.setShader(discBottom);
        canvas.drawCircle(cx, cy, discR, discBottomPaint);
        discBottomPaint.setShader(null);

        // L5：番茄果肉温润光（盘内暖白柔光缓慢环绕游走；末段叠加番茄暖光）+ 大镜面高光片 + 小气泡
        canvas.save();
        canvas.clipPath(discPath);
        drawDiscPulp(canvas, t, energy, urgent, urgentBeat);
        drawDiscBubbles(canvas, t, energy);

        // 大镜面高光片：盘内左上椭圆柔光（on_primary α60→0）缓慢呼吸 + 小高光点
        final float specBreath = animationsOn
                ? 0.70f + 0.30f * (0.5f + 0.5f * (float) Math.sin(2.0 * Math.PI * t / DISC_SPEC_BREATHE_S))
                : 0.86f;
        final float specRx = discR * 0.46f;
        final float specRy = discR * 0.24f;
        final float specCx = cx - discR * 0.30f;
        final float specCy = cy - discR * 0.42f;
        unitMatrix.reset();
        unitMatrix.setScale(specRx / UNIT_R, specRy / UNIT_R);
        unitMatrix.postTranslate(specCx, specCy);
        discSpecUnit.setLocalMatrix(unitMatrix);
        auxArc.set(specCx - specRx, specCy - specRy, specCx + specRx, specCy + specRy);
        discHiPaint.setShader(discSpecUnit);
        discHiPaint.setAlpha(Math.round(60f * specBreath));
        canvas.drawOval(auxArc, discHiPaint);
        discHiPaint.setShader(null);
        discHiPaint.setColor(withAlpha(colorOnPrimary, Math.round(155f * specBreath)));
        canvas.drawCircle(cx - discR * 0.46f, cy - discR * 0.50f, 2.4f * density, discHiPaint);
        canvas.restore();

        // 盘内顶部内阴影带（line_strong α≈46 渐变弧，左右淡出）
        float topR = discR - 2.0f * density;
        auxArc.set(cx - topR, cy - topR, cx + topR, cy + topR);
        discTopShadePaint.setShader(discTopShade);
        canvas.drawArc(auxArc, -155f, 130f, false, discTopShadePaint);
        discTopShadePaint.setShader(null);

        // 底部内反射（on_primary α≈80，2dp + 1.2dp 双层，左右淡出）
        float hiR = discR - 1.9f * density;
        auxArc.set(cx - hiR, cy - hiR, cx + hiR, cy + hiR);
        discBottomHiPaint.setShader(discBottomHi);
        discBottomHiPaint.setStrokeWidth(2f * density);
        discBottomHiPaint.setAlpha(255);
        canvas.drawArc(auxArc, 22f, 136f, false, discBottomHiPaint);
        float hiR2 = discR - 4.4f * density;
        auxArc.set(cx - hiR2, cy - hiR2, cx + hiR2, cy + hiR2);
        discBottomHiPaint.setStrokeWidth(1.2f * density);
        discBottomHiPaint.setAlpha(140);
        canvas.drawArc(auxArc, 30f, 120f, false, discBottomHiPaint);
        discBottomHiPaint.setShader(null);
        discBottomHiPaint.setAlpha(255);

        // L4：内圈 1.2dp 细亮线（on_primary α≈120，底部偏亮）
        discInnerLinePaint.setShader(discInnerLineSweep);
        discInnerLinePaint.setAlpha(255);
        canvas.drawCircle(cx, cy, discR - 4.0f * density, discInnerLinePaint);
        discInnerLinePaint.setShader(null);

        // L4：外缘 2.2dp 折射亮弧（左上 on_primary α≈230 → 右下 0）
        discEdgePaint.setShader(discEdgeSweep);
        discEdgePaint.setAlpha(255);
        canvas.drawCircle(cx, cy, discR - 1.1f * density, discEdgePaint);
        discEdgePaint.setShader(null);
    }

    /** L5：盘内番茄果肉温润光（白色柔光沿盘内缓慢环绕游走，末段叠加番茄暖光；调用方已裁剪在圆盘内，不分配对象）。 */
    private void drawDiscPulp(Canvas canvas, float t, float energy, boolean urgent, float urgentBeat) {
        if (discPulpUnit == null) return;
        final float base = 0.38f + 0.62f * clamp(energy, 0f, 1f);
        final float ang = (float) (2.0 * Math.PI * t / DISC_PULP_ORBIT_S - 1.2);
        final float orbitR = discR * DISC_PULP_ORBIT_R_FRAC;
        final float px = cx + (float) Math.cos(ang) * orbitR;
        final float py = cy + (float) Math.sin(ang) * orbitR * 0.86f;
        final float rad = discR * DISC_PULP_R_FRAC;
        unitMatrix.reset();
        unitMatrix.setScale(rad / UNIT_R, rad / UNIT_R);
        unitMatrix.postTranslate(px, py);
        discPulpUnit.setLocalMatrix(unitMatrix);
        discPulpPaint.setShader(discPulpUnit);
        discPulpPaint.setAlpha(Math.max(0, Math.min(255, Math.round(255f * base))));
        canvas.drawCircle(px, py, rad, discPulpPaint);
        discPulpPaint.setShader(null);
        if (urgent && discPulpWarmUnit != null) {
            final float warmK = 0.35f + 0.65f * clamp(urgentBeat, 0f, 1f);
            unitMatrix.reset();
            unitMatrix.setScale(rad / UNIT_R, rad / UNIT_R);
            unitMatrix.postTranslate(px, py);
            discPulpWarmUnit.setLocalMatrix(unitMatrix);
            discPulpPaint.setShader(discPulpWarmUnit);
            discPulpPaint.setAlpha(Math.max(0, Math.min(255, Math.round(255f * base * warmK))));
            canvas.drawCircle(px, py, rad, discPulpPaint);
            discPulpPaint.setShader(null);
        }
    }

    /** L4：盘内 4 枚上浮小气泡（r 1.5~3dp，亮环 + 高光点，4~7s 错相，α ≤ 70，贴近盘缘不压数字；调用方已裁剪在圆盘内）。 */
    private void drawDiscBubbles(Canvas canvas, float t, float energy) {
        final float d = density;
        final float bubbleK = 0.66f + 0.34f * clamp(energy, 0f, 1f);
        for (int i = 0; i < DISC_BUBBLE_COUNT; i++) {
            final float p;
            if (animationsOn) {
                float raw = t / DISC_BUBBLE_PERIOD_S[i] + DISC_BUBBLE_PHASE[i];
                p = raw - (float) Math.floor(raw);
            } else {
                p = 0.5f;
            }
            final float fade = (float) Math.sin(Math.PI * p);
            if (fade <= 0.02f) continue;
            final double ang = Math.toRadians(DISC_BUBBLE_ANGLE_DEG[i]);
            final float bx = cx + (float) Math.cos(ang) * discR * DISC_BUBBLE_R_FRAC[i]
                    + (animationsOn ? (float) Math.sin(2.0 * Math.PI * p + i * 1.7f) * 1.6f * d : 0f);
            final float by = cy + (float) Math.sin(ang) * discR * DISC_BUBBLE_R_FRAC[i]
                    - (p - 0.5f) * DISC_BUBBLE_RISE_DP[i] * d;
            final float r = DISC_BUBBLE_R_DP[i] * d * (0.86f + 0.14f * fade);
            discBubbleFillPaint.setColor(withAlpha(colorOnPrimary, Math.round(18f * fade * bubbleK)));
            canvas.drawCircle(bx, by, r, discBubbleFillPaint);
            discBubbleRingPaint.setColor(withAlpha(colorOnPrimary, Math.round(66f * fade * bubbleK)));
            discBubbleRingPaint.setStrokeWidth(Math.max(0.75f * d, r * 0.26f));
            canvas.drawCircle(bx, by, r, discBubbleRingPaint);
            discBubbleDotPaint.setColor(withAlpha(colorOnPrimary, Math.round(68f * fade * bubbleK)));
            canvas.drawCircle(bx - r * 0.32f, by - r * 0.32f, Math.max(0.6f * d, r * 0.24f), discBubbleDotPaint);
        }
    }

    /** 最后 10s：盘边缘泛红呼吸（由 urgentBeat 驱动，暂停 / 恢复后自动复原） */
    private void drawUrgentDisc(Canvas canvas, float beat) {
        discUrgentPaint.setShader(discUrgent);
        discUrgentPaint.setAlpha(Math.round(90f + 150f * beat));
        canvas.drawCircle(cx, cy, discR, discUrgentPaint);
        discUrgentPaint.setShader(null);
        urgentRimPaint.setColor(withAlpha(colorTomato, Math.round(60f + 140f * beat)));
        urgentRimPaint.setStrokeWidth(2.6f * density);
        canvas.drawCircle(cx, cy, discR - 1.3f * density, urgentRimPaint);
    }

    private void drawProgress(Canvas canvas, float ratio, float sweep, boolean running, boolean paused,
                              float breathe, float energy, float stroke, float t, float urgentBeat) {
        // 休息色托底淡轨道：ok_text 外圈托底，保证 teal 进度可见
        if (restKind) {
            canvas.drawArc(arc, -90f, sweep, false, restHaloPaint);
        }
        int arcAlpha = running ? 255 : (paused ? 156 : 248);
        barPaint.setShader(restKind ? sweepRest : sweepFocus);
        barPaint.setAlpha(arcAlpha);
        barPaint.setStrokeWidth(stroke + 3f * density * arcPulse);
        canvas.drawArc(arc, -90f, sweep, false, barPaint);
        barPaint.setStrokeWidth(stroke);
        barPaint.setShader(null);
        barPaint.setAlpha(255);

        // 弧面高光（中央细亮线，管状玻璃感）
        barGlossPaint.setAlpha(running ? 84 : (paused ? 40 : 78));
        canvas.drawArc(arc, -90f, sweep, false, barGlossPaint);

        // 旋转微光弧（7s 一圈，沿进度弧移动；仅运行中）
        if (energy > 0.02f && sweep > 2f) {
            float start = ((t / SHIMMER_S) % 1f) * sweep;
            float len = Math.min(SHIMMER_SWEEP_DEG, sweep - start);
            if (len > 0.5f) {
                shimmerPaint.setAlpha(Math.round((70f + 70f * breathe) * energy));
                canvas.drawArc(arc, -90f + start, len, false, shimmerPaint);
            }
        }

        // 进度末端发光球（接近满环不画，避免盖住起点；空闲满环为静态）
        if (ratio > 0.004f && ratio < 0.995f) {
            double theta = Math.toRadians(-90f + sweep);
            float hx = cx + (float) (arcR * Math.cos(theta));
            float hy = cy + (float) (arcR * Math.sin(theta));
            int barColor = restKind ? colorOkText : colorTomatoDark;
            float b = running ? breathe : 0.45f;
            float boost = 1f;
            if (timerState != STATE_IDLE) {
                if (remainingSeconds <= URGENT_SECONDS) {
                    boost = running ? (1.45f + 0.35f * urgentBeat) : 1.35f;
                } else if (remainingSeconds <= WARN_SECONDS) {
                    boost = 1.28f;
                }
            }
            float glowR = stroke * (2.5f + 0.9f * b) * boost * (1f + 0.35f * arcPulse);
            float glowAlpha = (running ? (0.66f + 0.34f * breathe) : 0.56f) * boost;
            RadialGradient tipShader = restKind ? tipGlowRest : tipGlowFocus;
            unitMatrix.reset();
            unitMatrix.setScale(glowR / UNIT_R, glowR / UNIT_R);
            unitMatrix.postTranslate(hx, hy);
            tipShader.setLocalMatrix(unitMatrix);
            tipGlowPaint.setShader(tipShader);
            tipGlowPaint.setAlpha(Math.round(255f * Math.min(1f, glowAlpha)));
            canvas.drawCircle(hx, hy, glowR, tipGlowPaint);
            tipGlowPaint.setShader(null);
            tipCorePaint.setAlpha(running ? 245 : 210);
            canvas.drawCircle(hx, hy, stroke * 0.30f, tipCorePaint);
            tipDotPaint.setColor(withAlpha(barColor, running ? 230 : 190));
            canvas.drawCircle(hx, hy, stroke * 0.16f, tipDotPaint);
        }
    }

    private void drawMotes(Canvas canvas, float t, float energy, float stroke) {
        for (int i = 0; i < MOTE_COUNT; i++) {
            float per = MOTE_PERIOD_S[i];
            float ang = -90f + 360f * (((t / per) + MOTE_PHASE[i]) % 1f);
            double rad = Math.toRadians(ang);
            float orbit = arcR + (float) Math.sin(t * 0.85f + i * 2.1f) * 3f * density;
            float mx = cx + (float) (orbit * Math.cos(rad));
            float my = cy + (float) (orbit * Math.sin(rad));
            float pulse = 0.55f + 0.45f * (float) Math.sin(t * (1.05f + i * 0.17f) + i * 1.9f);
            int a = Math.round(MOTE_ALPHA[i] * pulse * energy);
            if (a <= 2) continue;
            float mr = MOTE_SIZE_DP[i] * density;
            float haloR = mr * 3.2f;
            RadialGradient shader = moteShaders[i];
            unitMatrix.reset();
            unitMatrix.setScale(haloR / UNIT_R, haloR / UNIT_R);
            unitMatrix.postTranslate(mx, my);
            shader.setLocalMatrix(unitMatrix);
            moteGlowPaint.setShader(shader);
            moteGlowPaint.setAlpha(Math.min(255, Math.round(a * 0.6f)));
            canvas.drawCircle(mx, my, haloR, moteGlowPaint);
            moteGlowPaint.setShader(null);
            moteCorePaint.setAlpha(a);
            canvas.drawCircle(mx, my, mr, moteCorePaint);
        }
    }

    /** 环外 1 片极低 α 小叶子（左上）+ 1 朵小云（右下）：缓慢漂浮摇摆；关闭动画时静态。 */
    private void drawBackdropDeco(Canvas canvas, float t) {
        final float d = density;
        final float o = outerR;
        final boolean anim = animationsOn;

        // 左上小叶子
        float lx = cx - 0.73f * o + (anim ? 3f * d * (float) Math.sin(t * 0.33f) : 0f);
        float ly = cy - 0.72f * o + (anim ? 2.4f * d * (float) Math.cos(t * 0.27f) : 0f);
        float leafRot = -32f + (anim ? 14f * (float) Math.sin(t * 0.45f + 0.6f) : 0f);
        decoLeafPaint.setColor(withAlpha(colorOk, 60));
        canvas.save();
        canvas.translate(lx, ly);
        canvas.rotate(leafRot);
        canvas.drawOval(-6.4f * d, -3.2f * d, 6.4f * d, 3.2f * d, decoLeafPaint);
        decoLeafVeinPaint.setColor(withAlpha(colorOkText, 42));
        canvas.drawLine(-4.2f * d, 0f, 4.2f * d, 0f, decoLeafVeinPaint);
        canvas.restore();

        // 右下小云
        float cxx = cx + 0.72f * o + (anim ? 3.6f * d * (float) Math.sin(t * 0.21f + 1.7f) : 0f);
        float cyy = cy + 0.70f * o + (anim ? 2.2f * d * (float) Math.cos(t * 0.18f + 0.4f) : 0f);
        decoCloudPaint.setColor(withAlpha(colorIndigo, 34));
        canvas.save();
        canvas.translate(cxx, cyy);
        canvas.drawCircle(-5.2f * d, 1.2f * d, 4.2f * d, decoCloudPaint);
        canvas.drawCircle(0f, -0.8f * d, 5.6f * d, decoCloudPaint);
        canvas.drawCircle(5.4f * d, 1.4f * d, 3.8f * d, decoCloudPaint);
        canvas.drawOval(-8f * d, 1f * d, 8f * d, 5.2f * d, decoCloudPaint);
        canvas.restore();
    }

    /**
     * 环外环绕小蝴蝶：运行时沿环外缘 18s 一圈 + 扇翅 + 3 个淡色尾随光点；
     * 暂停 / 空闲停在环侧（-18°）轻摆并降低不透明度；关闭动画时静态。纯绘制不拦截触摸。
     */
    private void drawButterfly(Canvas canvas, float t, float energy, boolean running, boolean paused) {
        final float d = density;
        float orbitR = ringOuterR + BUTTERFLY_ORBIT_GAP_DP * d;
        float angleDeg;
        if (running) {
            float p = (t / BUTTERFLY_PERIOD_S) % 1f;
            if (p < 0f) p += 1f;
            angleDeg = -90f + 360f * p;
        } else {
            angleDeg = BUTTERFLY_PARK_DEG + (animationsOn ? 5f * (float) Math.sin(t * 1.25f) : 0f);
        }
        double rad = Math.toRadians(angleDeg);
        float bx = cx + (float) (orbitR * Math.cos(rad));
        float by = cy + (float) (orbitR * Math.sin(rad));

        final int baseAlpha = running ? 238 : (paused ? 120 : 168);

        // 尾随光点（仅运行中，随 energy 淡入淡出）
        if (running && energy > 0.02f) {
            for (int i = 1; i <= BUTTERFLY_TRAIL; i++) {
                double tr = Math.toRadians(angleDeg - BUTTERFLY_TRAIL_STEP_DEG * i);
                float tx = cx + (float) (orbitR * Math.cos(tr));
                float ty = cy + (float) (orbitR * Math.sin(tr));
                int ta = Math.round((104 - 22 * i) * energy);
                if (ta <= 2) continue;
                trailDotPaint.setColor(withAlpha(colorAmber, ta));
                canvas.drawCircle(tx, ty, (2.9f - 0.55f * i) * d, trailDotPaint);
            }
        }

        // 扇翅：运行中明显轻快，停驻轻微
        float flap;
        if (animationsOn) {
            flap = running
                    ? 0.42f + 0.58f * Math.abs((float) Math.sin(t * 7.4f))
                    : 0.62f + 0.38f * (0.5f + 0.5f * (float) Math.sin(t * 0.9f));
        } else {
            flap = 0.86f;
        }
        float half = BUTTERFLY_SIZE_DP * d * 0.5f;
        float tilt = animationsOn
                ? (running ? 11f * (float) Math.sin(t * 1.8f) : 6f * (float) Math.sin(t * 1.1f))
                : 0f;

        canvas.save();
        canvas.translate(bx, by);
        canvas.rotate(tilt);

        // 上翅（amber）
        wingPaint.setColor(withAlpha(colorAmber, baseAlpha));
        float uw = half * (0.16f + 0.84f * flap);
        canvas.drawOval(0.06f * half, -0.92f * half, 0.06f * half + uw, -0.04f * half, wingPaint);
        canvas.drawOval(-0.06f * half - uw, -0.92f * half, -0.06f * half, -0.04f * half, wingPaint);
        // 下翅（tomato 点缀）
        wingAccentPaint.setColor(withAlpha(colorTomato, Math.round(baseAlpha * 0.72f)));
        float lw = half * (0.12f + 0.62f * flap);
        canvas.drawOval(0.04f * half, 0.02f * half, 0.04f * half + lw, 0.62f * half, wingAccentPaint);
        canvas.drawOval(-0.04f * half - lw, 0.02f * half, -0.04f * half, 0.62f * half, wingAccentPaint);
        // 身体 + 头
        wingBodyPaint.setColor(withAlpha(colorMutedInk, Math.round(baseAlpha * 0.9f)));
        canvas.drawOval(-0.11f * half, -0.30f * half, 0.11f * half, 0.42f * half, wingBodyPaint);
        canvas.drawCircle(0f, -0.38f * half, 0.17f * half, wingBodyPaint);
        canvas.restore();
    }

    private void drawCenterText(Canvas canvas, float t, boolean running, float elapsed, float urgentBeat) {
        // 类型小字（专注 / 短休息 / 长休息 / 事务番茄钟）
        if (!kindLabel.isEmpty()) {
            kindPaint.setColor(restKind ? colorOkText : colorMutedInk);
            drawCentered(canvas, kindLabel, cx, cy + KIND_CENTER_Y_DP * density, kindPaint);
        }

        // 超大倒计时（Nunito ExtraBold 78sp，tnum；休息 ok_text；最后 60s 转 tomato_text / tomato_dark）
        boolean warnPhase = timerState != STATE_IDLE && remainingSeconds <= WARN_SECONDS;
        boolean urgentPhase = timerState != STATE_IDLE && remainingSeconds <= URGENT_SECONDS;
        int clockColor = restKind ? colorOkText : colorInk;
        if (warnPhase) {
            clockColor = colorTomatoText;
            if (urgentPhase && running && animationsOn) {
                clockColor = mixColor(colorTomatoText, colorTomatoDark, 0.25f + 0.75f * urgentBeat);
            }
        }
        float pulseEnv = 0f;
        if (animationsOn && clockPulse > 0f && clockPulse < 1f) {
            pulseEnv = (float) Math.sin(Math.PI * clockPulse);
        }
        float clockScale = 1f + pulseEnv * (clockPulseHeart ? HEART_SCALE : PULSE_SCALE);
        float clockAlpha = 1f - pulseEnv * (clockPulseHeart ? 0f : PULSE_ALPHA_DROP);

        String clock = format(remainingSeconds);
        Paint.FontMetrics fm = clockPaint.getFontMetrics();
        float clockCenterY = cy + CLOCK_CENTER_Y_DP * density;
        float clockBaseline = clockCenterY - (fm.ascent + fm.descent) / 2f;
        clockPaint.setColor(clockColor);
        clockPaint.setAlpha(Math.round(255f * clamp(clockAlpha, 0f, 1f)));
        // PLAN-17 K2/K4：超大数字柔和投影（专注 ink / 休息 ok_text，α34，y 偏移 2dp，radius 2.0dp）
        clockPaint.setShadowLayer(CLOCK_SHADOW_RADIUS_DP * density, 0f, CLOCK_SHADOW_DY_DP * density,
                withAlpha(restKind ? colorOkText : colorInk, CLOCK_SHADOW_ALPHA));
        if (clockScale != 1f) {
            canvas.save();
            canvas.scale(clockScale, clockScale, cx, clockCenterY);
            canvas.drawText(clock, cx, clockBaseline, clockPaint);
            canvas.restore();
        } else {
            canvas.drawText(clock, cx, clockBaseline, clockPaint);
        }
        clockPaint.setAlpha(255);

        // 状态小字（待开始 / 专注中 / 已暂停 / 休息中）
        if (!statusLabel.isEmpty()) {
            statusPaint.setColor(colorMutedInk);
            drawCentered(canvas, statusLabel, cx, cy + STATUS_CENTER_Y_DP * density, statusPaint);
        }

        // 底部番茄苗成长插画
        drawSprout(canvas, t, running, elapsed);
    }

    /**
     * 番茄苗成长插画（约 60dp 宽，自绘并缓存 Paint/Path，onDraw 不分配对象）：
     *  阶段 0（0~25%）嫩芽两片小叶 → 1（25~50%）小苗 → 2（50~75%）开花 + 青果 → 3（75~100%）成熟红番茄 + 星光。
     * 阶段切换 300ms 弹性生长弹跳；>90% 且运行中轻摇摆 + 星光闪烁；暂停 / 空闲 / 关闭动画静态终态。
     */
    private void drawSprout(Canvas canvas, float t, boolean running, float elapsed) {
        final float d = density;
        final float stageV = clamp(sproutStageAnim, 0f, 1.15f);
        final float scale = 0.74f + 0.26f * stageV;
        final float alphaF = clamp(stageV, 0f, 1f);
        if (alphaF <= 0.01f) return;
        final float baseY = cy + (SPROUT_CENTER_Y_DP + SPROUT_GROUND_OFFSET_DP) * d;
        final boolean swayOn = animationsOn && running && sproutStage == 3 && elapsed > 0.9f;
        final float sway = swayOn ? SPROUT_SWAY_DEG * (float) Math.sin(t * SPROUT_SWAY_S) : 0f;

        canvas.save();
        canvas.translate(cx, baseY);
        if (scale != 1f) canvas.scale(scale, scale);
        if (sway != 0f) canvas.rotate(sway);

        // 土堆
        soilPaint.setColor(withAlpha(colorLineStrong, Math.round(76f * alphaF)));
        canvas.drawOval(-25f * d, -2.6f * d, 25f * d, 5.2f * d, soilPaint);
        soilPaint.setColor(withAlpha(colorLineStrong, Math.round(46f * alphaF)));
        canvas.drawOval(-15f * d, -4.6f * d, 15f * d, 2.4f * d, soilPaint);

        if (sproutStage == 0) {
            // 嫩芽：短茎 + 两片小叶 + 顶芽
            drawSproutStem(canvas, 0f, -2.5f * d, 0f, -13f * d, 2.3f * d, alphaF);
            drawSproutLeaf(canvas, -7.4f * d, -14.6f * d, 7.6f * d, 4.1f * d, -30f, colorOk, 232, alphaF);
            drawSproutLeaf(canvas, 7.4f * d, -15.6f * d, 7.8f * d, 4.2f * d, 28f, colorOk, 232, alphaF);
            drawSproutLeaf(canvas, 7.6f * d, -15.9f * d, 4.6f * d, 1.9f * d, 28f, colorTeal, 170, alphaF);
            spLeafPaint.setColor(withAlpha(colorOkText, Math.round(215f * alphaF)));
            canvas.drawCircle(0f, -17.6f * d, 2.2f * d, spLeafPaint);
        } else if (sproutStage == 1) {
            // 小苗：长高茎 + 三片叶
            drawSproutStem(canvas, 0f, -2.5f * d, 0f, -28f * d, 2.6f * d, alphaF);
            drawSproutLeaf(canvas, -10.2f * d, -23f * d, 10f * d, 5f * d, -32f, colorOk, 236, alphaF);
            drawSproutLeaf(canvas, 10.2f * d, -25.6f * d, 10.4f * d, 5.1f * d, 29f, colorOk, 236, alphaF);
            drawSproutLeaf(canvas, 0f, -33.4f * d, 5.6f * d, 3.6f * d, 0f, colorOkText, 220, alphaF);
            drawSproutLeaf(canvas, -10.4f * d, -23.4f * d, 6.4f * d, 2.2f * d, -32f, colorTeal, 160, alphaF);
            drawSproutLeaf(canvas, 10.4f * d, -26f * d, 6.6f * d, 2.2f * d, 29f, colorTeal, 160, alphaF);
        } else if (sproutStage == 2) {
            // 开花 + 青果（teal / ok）
            drawSproutStem(canvas, 0f, -2.5f * d, 0f, -31f * d, 2.7f * d, alphaF);
            drawSproutLeaf(canvas, -11.2f * d, -20.6f * d, 10.4f * d, 5.1f * d, -30f, colorOk, 232, alphaF);
            drawSproutLeaf(canvas, 11.2f * d, -22.4f * d, 10.6f * d, 5.2f * d, 28f, colorOk, 232, alphaF);
            drawSproutLeaf(canvas, -11.4f * d, -21f * d, 6.4f * d, 2.1f * d, -30f, colorTeal, 158, alphaF);
            drawSproutLeaf(canvas, 11.4f * d, -22.8f * d, 6.6f * d, 2.1f * d, 28f, colorTeal, 158, alphaF);
            spFruitPaint.setColor(withAlpha(colorTeal, Math.round(244f * alphaF)));
            canvas.drawCircle(0f, -37.8f * d, 8.6f * d, spFruitPaint);
            spFruitShadePaint.setColor(withAlpha(colorOk, Math.round(158f * alphaF)));
            canvas.drawCircle(1.5f * d, -36f * d, 6.6f * d, spFruitShadePaint);
            spFruitHiPaint.setColor(withAlpha(colorGlassHi, Math.round(190f * alphaF)));
            canvas.save();
            canvas.rotate(-28f, -3.2f * d, -41.4f * d);
            canvas.drawOval(-5.4f * d, -2.2f * d, -1.2f * d, -0.4f * d, spFruitHiPaint);
            canvas.restore();
            drawSproutLeaf(canvas, -5f * d, -46f * d, 4.4f * d, 2.1f * d, -32f, colorOkText, 232, alphaF);
            drawSproutLeaf(canvas, 5f * d, -46f * d, 4.4f * d, 2.1f * d, 32f, colorOkText, 232, alphaF);
            // 小侧枝 + 五瓣小花
            stemPaint.setColor(withAlpha(colorOkText, Math.round(200f * alphaF)));
            stemPaint.setStrokeWidth(1.8f * d);
            canvas.drawLine(0f, -25f * d, 13f * d, -32f * d, stemPaint);
            float fx = 14.6f * d;
            float fy = -34f * d;
            spPetalPaint.setColor(withAlpha(colorAmber, Math.round(210f * alphaF)));
            for (int i = 0; i < 5; i++) {
                double a = Math.toRadians(-90 + i * 72);
                canvas.drawCircle(fx + (float) Math.cos(a) * 3.1f * d,
                        fy + (float) Math.sin(a) * 3.1f * d, 2.5f * d, spPetalPaint);
            }
            spPetalCorePaint.setColor(withAlpha(colorTomato, Math.round(235f * alphaF)));
            canvas.drawCircle(fx, fy, 2f * d, spPetalCorePaint);
        } else {
            // 成熟红番茄：深底 + 偏移亮面 + 高光 + 萼片 + 星光
            drawSproutStem(canvas, 0f, -2.5f * d, 0f, -33f * d, 2.8f * d, alphaF);
            drawSproutLeaf(canvas, -12.4f * d, -19.6f * d, 11.2f * d, 5.3f * d, -30f, colorOk, 236, alphaF);
            drawSproutLeaf(canvas, 12.4f * d, -21.4f * d, 11.4f * d, 5.4f * d, 27f, colorOk, 236, alphaF);
            spFruitShadePaint.setColor(withAlpha(colorTomatoDark, Math.round(242f * alphaF)));
            canvas.drawCircle(0f, -37.6f * d, 11.8f * d, spFruitShadePaint);
            spFruitPaint.setColor(withAlpha(colorTomato, Math.round(248f * alphaF)));
            canvas.drawCircle(-1.8f * d, -39.4f * d, 9.9f * d, spFruitPaint);
            spFruitHiPaint.setColor(withAlpha(colorGlassHi, Math.round(205f * alphaF)));
            canvas.save();
            canvas.rotate(-28f, -4.4f * d, -43.2f * d);
            canvas.drawOval(-4.6f * d, -2.3f * d, 0.4f * d, -0.1f * d, spFruitHiPaint);
            canvas.restore();
            drawSproutLeaf(canvas, -6.3f * d, -49.2f * d, 5.4f * d, 2.6f * d, -30f, colorOk, 240, alphaF);
            drawSproutLeaf(canvas, 6.3f * d, -49.2f * d, 5.4f * d, 2.6f * d, 30f, colorOk, 240, alphaF);
            drawSproutLeaf(canvas, 0f, -50.6f * d, 4.2f * d, 2.5f * d, 0f, colorOkText, 240, alphaF);
            drawSproutStem(canvas, 0f, -48.4f * d, 0f, -53f * d, 2f * d, alphaF);
            boolean sparkleOn = elapsed > 0.9f && (!animationsOn || running);
            if (sparkleOn) {
                drawSparkle(canvas, -18.5f * d, -50f * d, 3.6f * d, t, 0f, alphaF);
                drawSparkle(canvas, 16f * d, -45.6f * d, 3f * d, t, 1.9f, alphaF);
                drawSparkle(canvas, 13.4f * d, -25.6f * d, 2.4f * d, t, 3.4f, alphaF);
            }
        }

        canvas.restore();
    }

    private void drawSproutStem(Canvas canvas, float x1, float y1, float x2, float y2, float width, float alphaF) {
        stemPaint.setColor(withAlpha(colorOkText, Math.round(225f * alphaF)));
        stemPaint.setStrokeWidth(width);
        canvas.drawLine(x1, y1, x2, y2, stemPaint);
    }

    private void drawSproutLeaf(Canvas canvas, float x, float y, float rx, float ry, float rotDeg,
                                int color, int alpha, float alphaF) {
        int a = Math.round(alpha * clamp(alphaF, 0f, 1f));
        if (a <= 2) return;
        spLeafPaint.setColor(withAlpha(color, a));
        canvas.save();
        canvas.translate(x, y);
        if (rotDeg != 0f) canvas.rotate(rotDeg);
        canvas.drawOval(-rx, -ry, rx, ry, spLeafPaint);
        canvas.restore();
    }

    /** 4 角星光（复用 sparklePath，缩放/旋转绘制，不分配对象） */
    private void drawSparkle(Canvas canvas, float x, float y, float r, float t, float phase, float alphaF) {
        float flicker = animationsOn ? (0.55f + 0.45f * (float) Math.sin(t * 3.1f + phase)) : 1f;
        float s = r * (0.85f + 0.15f * flicker);
        int a = Math.round(215f * clamp(alphaF, 0f, 1f) * flicker);
        if (a <= 2) return;
        sparklePaint.setColor(withAlpha(colorAmber, a));
        canvas.save();
        canvas.translate(x, y);
        if (animationsOn) canvas.rotate(18f * (float) Math.sin(t * 1.7f + phase));
        canvas.scale(s, s);
        canvas.drawPath(sparklePath, sparklePaint);
        canvas.restore();
    }

    private static void drawCentered(Canvas canvas, String text, float centerX, float centerY, Paint paint) {
        Paint.FontMetrics fm = paint.getFontMetrics();
        canvas.drawText(text, centerX, centerY - (fm.ascent + fm.descent) / 2f, paint);
    }

    /** 无障碍：朗读「专注 · 专注中 · 剩余 12 分 30 秒」（SPEC §15.6；不含任务名） */
    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(TimerRingView.class.getName());
        info.setContentDescription(getContentDescription());
        info.setText(format(remainingSeconds));
    }
}
