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

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;

import com.xy.promisepromise.R;

/**
 * 计时页轻量圆形进度环（设计稿 §2.2 / §2.3 自绘 View）。
 *
 * 环的材质（参考图「环在宽一点」）：
 *  - 进度弧带加宽到环外径的 6%（356dp 环约 20~21dp），圆头不变；
 *  - 弧带下方叠 5 层更宽、α 更低的描边做柔和外发光，边缘由外向内逐层收窄，不糊成一片；
 *  - 弧带外侧保留一圈 2.4dp 细白轨道，弧带加宽也不压没白环；
 *  - 末端为一枚玻璃球（直径 ≈ 带宽 × 1.4）：半透明珊瑚主体 + 白色镜面高光 + 柔光晕 + 底部微暗边；
 *  - 环内磨砂玻璃圆盘随弧带内缘微缩，倒计时 / 状态字 / 波浪线 / 苗的排版半径保持不变；
 *  - 去掉厚底侧壁、60 格刻度、水光焦散与果肉涌动；环外只保留一枚柔和外光晕，
 *    植物装饰由页面背景层承担。
 *
 * 环内排版（相对圆心，按环半径的比例，随视图尺寸自适应）：
 *  顶部一枚小苗插画 → 超大倒计时（78sp 细字重，ink）→ 状态小字 → 一道细手绘波浪分隔线 → 波浪下方一枚较大幼苗插画。
 *
 * 状态动效（尊重 Motion.animationsEnabled()，关闭时静态终态；不可见 / 脱离窗口停 ticker）：
 *  - 每秒剩余变化：倒计时轻脉冲（scale 1.0→1.018→1.0）；最后 10s 心跳 1.0→1.06→1.0；
 *  - 番茄苗成长：按已用时间比例分 4 阶段（嫩芽 → 小苗 → 开花青果 → 成熟红番茄 + 星光）；
 *  - 运行中：外光晕 2.8s 呼吸 + 进度弧 7s 旋转微光；开始瞬间环形冲击波。
 *
 * 交互（纯视觉，不改计时 / 不发请求）：点击圆环 → performClick → OnRingClickListener；
 * 按下缩放回弹（0.97 → 1 spring）；按住 / 拖动环面点亮高亮光弧拖尾，松手淡出。
 *
 * 契约：类名 / 构造 / setProgress 三个重载 / setTimerState / getOuterRadiusPx /
 * 无障碍朗读（类型 + 状态 + 剩余时间，不含任务名）/ 连续插值契约 Motion.RING 保持不变。
 * 缓存：Paint / Shader / Matrix / Path / RectF 均在字段复用，onDraw 不分配对象；
 * 颜色全部取自 R.color.* token + alpha 派生。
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

    /** 进度弧带宽占环外径的比例：参考图的珊瑚进度带约为环外径的 6%。 */
    private static final float BAND_FRAC = 0.060f;
    /** 弧带宽的下限 / 上限（dp）：窄屏与大屏都收在可读区间内。 */
    private static final float BAND_MIN_DP = 13f;
    private static final float BAND_MAX_DP = 26f;
    /** 外圈细白轨道：线宽（dp）与相对视图边缘的内缩（dp）。 */
    private static final float TRACK_STROKE_DP = 2.4f;
    private static final float TRACK_INSET_DP = 4f;
    /** 端点玻璃球外缘与白色轨道内缘之间保留的净空（dp）。 */
    private static final float BEAD_CLEAR_DP = 1f;
    /** 弧带辉光：由外到内的附加半宽（dp）与对应 α（逐层收窄、逐层提亮）。 */
    private static final float[] GLOW_EXTRA_DP = { 13f, 9.5f, 6.5f, 4f, 2f };
    private static final int[] GLOW_ALPHA = { 8, 11, 15, 20, 26 };
    /** 端点玻璃球：直径 = 带宽 × 该系数；球外光晕半径 = 球半径 × 该系数。 */
    private static final float BEAD_DIAM_FACTOR = 1.4f;
    private static final float BEAD_GLOW_FACTOR = 1.78f;
    /** 视图边缘为外光晕预留的边距（dp）：环内排版半径基准，不随带宽变化。 */
    private static final float HALO_PAD_DP = 12f;
    /** 环内玻璃盘与弧带内缘之间留的细缝（dp）。 */
    private static final float DISC_GAP_DP = 5f;

    /** 呼吸周期（秒）与旋转微光一圈时长（秒）。 */
    private static final float BREATHE_S = 2.8f;
    private static final float SHIMMER_S = 7.0f;
    private static final long SHOCK_MS = 500L;
    private static final long CLOCK_PULSE_MS = 140L;
    private static final long CLOCK_HEART_MS = 220L;
    private static final long SPROUT_STAGE_MS = 300L;
    private static final long TRAIL_FADE_MS = 400L;
    private static final long RATIO_MS = 400L;
    /** 番茄苗摇曳一个来回的时长（ms）。 */
    private static final long SWAY_MS = 3600L;

    /** 每秒轻脉冲幅度与最后 10s 心跳幅度。 */
    private static final float PULSE_SCALE = 0.018f;
    private static final float PULSE_ALPHA_DROP = 0.10f;
    private static final float HEART_SCALE = 0.06f;
    private static final int WARN_SECONDS = 60;
    private static final int URGENT_SECONDS = 10;

    /** 按压缩放与拖尾半角。 */
    private static final float PRESS_SCALE = 0.97f;
    private static final float TRAIL_HALF_DEG = 24f;

    /** 倒计时字号（sp）：设计稿 §2.3「超大倒计时数字（约 78sp）」。 */
    private static final float CLOCK_TEXT_SP = 78f;
    /** 状态小字字号（sp）。 */
    private static final float STATUS_TEXT_SP = 13f;

    /** 环内排版相对圆心的位置（按环半径的比例）。 */
    private static final float SPROUT_Y_FRAC = -0.46f;
    private static final float CLOCK_Y_FRAC = -0.10f;
    private static final float STATUS_Y_FRAC = 0.28f;
    private static final float WAVE_Y_FRAC = 0.44f;
    /** 波浪分隔线宽度（按环半径比例）与振幅（dp）。 */
    private static final float WAVE_WIDTH_FRAC = 0.40f;
    private static final float WAVE_AMP_DP = 2.4f;
    /** 环内底部大苗相对圆心的位置（按环半径比例）与宽度（按环半径比例）。 */
    private static final float BIG_SPROUT_Y_FRAC = 0.78f;
    private static final float BIG_SPROUT_W_FRAC = 0.44f;

    /** 番茄苗摇摆幅度与周期。 */
    private static final float SPROUT_SWAY_DEG = 3.6f;
    private static final float SPROUT_SWAY_S = 2.6f;
    /** 小苗插画整体缩放（相对自绘原始尺寸）。 */
    private static final float SPROUT_SCALE = 1.45f;

    // ---- 颜色 ----
    private int colorTomato;
    private int colorTomatoDark;
    private int colorTomatoText;
    private int colorOk;
    private int colorOkText;
    private int colorTeal;
    private int colorAmber;
    private int colorInk;
    private int colorMutedInk;
    private int colorLineStrong;
    private int colorGlassHi;
    private int colorDiscWarm;
    private int colorGlow;
    private int colorCoralSoft;
    private int colorCoralPeach;
    private int colorHillPeach;

    // ---- 几何 ----
    private final float density;
    private float cx;
    private float cy;
    private float arcR;
    private float bandR;
    private float bandW;
    private float trackR;
    private float discR;
    private float ringOuterR;
    private boolean geometryReady;
    private final RectF arcRect = new RectF();
    private final RectF auxRect = new RectF();
    private final Matrix unitMatrix = new Matrix();
    /** 进度弧渐变对齐用的局部矩阵（沿弦长方向）。 */
    private final Matrix arcMatrix = new Matrix();

    // ---- Paint（全部复用，onDraw 不分配） ----
    private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcGlossPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 弧带辉光层：比实色弧更宽、α 更低，叠在实色弧下方做柔边。 */
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 外圈细白轨道：极细线宽、低 α，只提一圈白环，不压过弧带。 */
    private final Paint outerTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ballPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 端点玻璃球：镜面高光（实心）与底部微暗边（描边）。 */
    private final Paint ballSpecPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ballShadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ballGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint clockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint statusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint soilPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stemPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spLeafPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spFruitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spFruitShadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spFruitHiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spPetalPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spPetalCorePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sparklePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 环内磨砂玻璃圆盘：填充 / 接触阴影 / 柔内阴影 / 亮边 / 水润高光。 */
    private final Paint discPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint discSpecPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path wavePath = new Path();

    private RadialGradient haloShader;
    private RadialGradient ballGlowShader;
    /** 端点玻璃球主体：半透明珊瑚 + 左上白色镜面高光的径向渐变。 */
    private RadialGradient ballBodyShader;
    /** 端点玻璃球底缘暗侧：渐变中心上移，只压暗下半球。 */
    private RadialGradient ballShadeShader;
    /** 端点玻璃球镜面高光：左上一枚柔光小斑。 */
    private RadialGradient ballSpecShader;
    /** 玻璃盘填充（竖向渐变）、盘外接触阴影、盘缘柔内阴影、左上水润高光。 */
    private LinearGradient discShader;
    private RadialGradient discShadowShader;
    private RadialGradient discInnerShader;
    private RadialGradient discSpecShader;
    /** 进度弧渐变：沿弧长由浅珊瑚过渡到珊瑚深色（单位渐变，靠局部矩阵对齐弦长）。 */
    private LinearGradient arcShader;
    private SweepGradient arcGlossShader;

    // ---- 状态 ----
    private int timerState = STATE_IDLE;
    private int totalSeconds = 25 * 60;
    private int remainingSeconds = 25 * 60;
    private String kindLabel = "";
    private String statusLabel = "";
    private boolean restKind;
    private float shownRatio = 1f;
    private float energy;
    private float trailAlpha;
    private float trailAngle;
    private float shock = -1f;
    private float clockPulse;
    private boolean clockPulseHeart;
    private int sproutStage;
    private float sproutStageAnim = 1f;
    private boolean animationsOn = true;
    private boolean attached;

    private OnRingClickListener ringClickListener;
    private int touchSlop;
    private float downX;
    private float downY;
    private boolean dragging;
    private boolean pressed;

    private ValueAnimator ratioAnimator;
    private ValueAnimator clockPulseAnimator;
    private ValueAnimator sproutAnimator;
    /** 番茄苗摇曳动画（运行中一直轻摇，随剩余时间长大）。 */
    private ValueAnimator swayAnimator;
    /** 摇曳相位（0~1，来回摆动）。 */
    private float swayPhase;
    private ValueAnimator energyAnimator;
    private ValueAnimator shockAnimator;
    private ValueAnimator trailAnimator;

    public TimerRingView(Context context) {
        this(context, null);
    }

    public TimerRingView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClickable(true);
        setFocusable(true);
        applyThemeColors();
        setupPaints();
    }

    private void applyThemeColors() {
        Context ctx = getContext();
        colorTomato = ContextCompat.getColor(ctx, R.color.tomato);
        colorTomatoDark = ContextCompat.getColor(ctx, R.color.tomato_dark);
        colorTomatoText = ContextCompat.getColor(ctx, R.color.tomato_text);
        colorOk = ContextCompat.getColor(ctx, R.color.ok);
        colorOkText = ContextCompat.getColor(ctx, R.color.ok_text);
        colorTeal = ContextCompat.getColor(ctx, R.color.teal);
        colorAmber = ContextCompat.getColor(ctx, R.color.amber);
        colorInk = ContextCompat.getColor(ctx, R.color.ink);
        colorMutedInk = ContextCompat.getColor(ctx, R.color.muted_ink);
        colorLineStrong = ContextCompat.getColor(ctx, R.color.line_strong);
        colorGlassHi = ContextCompat.getColor(ctx, R.color.glass_hi);
        colorDiscWarm = ContextCompat.getColor(ctx, R.color.ambient_cream);
        colorGlow = ContextCompat.getColor(ctx, R.color.ring_glow);
        colorCoralSoft = ContextCompat.getColor(ctx, R.color.coral_soft);
        colorCoralPeach = ContextCompat.getColor(ctx, R.color.coral_peach);
        colorHillPeach = ContextCompat.getColor(ctx, R.color.hill_peach);
    }

    private void setupPaints() {
        haloPaint.setStyle(Paint.Style.FILL);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        arcGlossPaint.setStyle(Paint.Style.STROKE);
        arcGlossPaint.setStrokeCap(Paint.Cap.ROUND);
        glowPaint.setStyle(Paint.Style.STROKE);
        glowPaint.setStrokeCap(Paint.Cap.ROUND);
        outerTrackPaint.setStyle(Paint.Style.STROKE);
        outerTrackPaint.setStrokeCap(Paint.Cap.ROUND);
        ballPaint.setStyle(Paint.Style.FILL);
        ballSpecPaint.setStyle(Paint.Style.FILL);
        ballShadePaint.setStyle(Paint.Style.FILL);
        ballGlowPaint.setStyle(Paint.Style.FILL);
        wavePaint.setStyle(Paint.Style.STROKE);
        wavePaint.setStrokeCap(Paint.Cap.ROUND);
        shockPaint.setStyle(Paint.Style.STROKE);
        shockPaint.setStrokeCap(Paint.Cap.ROUND);
        trailPaint.setStyle(Paint.Style.STROKE);
        trailPaint.setStrokeCap(Paint.Cap.ROUND);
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
        discPaint.setStyle(Paint.Style.FILL);
        discEdgePaint.setStyle(Paint.Style.FILL);
        discRimPaint.setStyle(Paint.Style.STROKE);
        discRimPaint.setStrokeWidth(density);
        discSpecPaint.setStyle(Paint.Style.FILL);

        // 倒计时：系统细字重（设计稿 §2.3「超大倒计时数字（细字重、ink、78sp 左右）」）。
        // 项目自带的 Nunito 只有 700/800/900、MiSans 最细是 400，两者笔画都偏重，
        // 因此倒计时改用系统 sans-serif-light 细字重，不引入新字体文件。
        clockPaint.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        clockPaint.setTextAlign(Paint.Align.CENTER);
        clockPaint.setTextSize(CLOCK_TEXT_SP * getResources().getDisplayMetrics().scaledDensity);
        clockPaint.setFakeBoldText(false);

        Typeface medium = ResourcesCompat.getFont(getContext(), R.font.misans_medium);
        statusPaint.setTypeface(medium);
        statusPaint.setTextAlign(Paint.Align.CENTER);
        statusPaint.setTextSize(STATUS_TEXT_SP * getResources().getDisplayMetrics().scaledDensity);
        statusPaint.setLetterSpacing(0.04f);
    }

    // ---------------- 几何 ----------------

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        ensureShaders();
    }

    private void ensureShaders() {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        float size = Math.min(w, h);
        cx = w / 2f;
        cy = h / 2f;
        // 环内排版半径（倒计时 / 状态字 / 波浪线 / 苗的位置基准）：不随带宽变化
        arcR = size / 2f - HALO_PAD_DP * density;
        // 外圈细白轨道：中心线略内缩，环外径取轨道外缘的两倍
        float trackW = TRACK_STROKE_DP * density;
        trackR = size / 2f - TRACK_INSET_DP * density;
        float outerD = (trackR + trackW / 2f) * 2f;
        // 弧带宽 = 环外径的 6%（收在 13~26dp 之间）
        bandW = clamp(outerD * BAND_FRAC, BAND_MIN_DP * density, BAND_MAX_DP * density);
        // 端点玻璃球比弧带宽，外缘不得越出白色轨道内缘
        float beadR = bandW * BEAD_DIAM_FACTOR * 0.5f;
        float beadOverhang = beadR - bandW / 2f;
        // 弧带外缘紧贴白色轨道内缘
        float bandOuter = trackR - trackW / 2f - BEAD_CLEAR_DP * density - beadOverhang;
        bandR = bandOuter - bandW / 2f;
        ringOuterR = trackR + trackW / 2f;
        arcRect.set(cx - bandR, cy - bandR, cx + bandR, cy + bandR);
        // 环内磨砂玻璃圆盘：贴住弧带内缘，留一道细缝
        discR = Math.max(1f, bandR - bandW / 2f - DISC_GAP_DP * density);

        // 外光晕：半径覆盖到视图边缘的柔和径向渐变
        float haloR = size * 0.52f;
        haloShader = new RadialGradient(cx, cy, haloR,
                withAlpha(colorTomato, 44), withAlpha(colorTomato, 0), Shader.TileMode.CLAMP);
        haloPaint.setShader(haloShader);

        // 玻璃盘填充：暖象牙色的半透明磨砂盘（参考图里环内是一块暖奶油盘，不是冷白盘）
        discShader = new LinearGradient(0f, cy - discR, 0f, cy + discR,
                new int[]{ withAlpha(colorDiscWarm, 152), withAlpha(colorDiscWarm, 118) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        // 盘外接触阴影：盘缘外一圈极淡暖晕，靠径向渐变自然消隐（不用中性灰，避免读成灰圈）
        discShadowShader = new RadialGradient(cx, cy, discR * 1.16f,
                new int[]{ withAlpha(colorHillPeach, 0), withAlpha(colorHillPeach, 0),
                        withAlpha(colorHillPeach, 92), withAlpha(colorHillPeach, 0) },
                new float[]{ 0f, 0.84f, 0.92f, 1f }, Shader.TileMode.CLAMP);
        // 盘缘柔内阴影：玻璃厚度感来自这一圈极淡暗边
        discInnerShader = new RadialGradient(cx, cy, discR,
                new int[]{ withAlpha(colorInk, 0), withAlpha(colorInk, 0), withAlpha(colorInk, 10) },
                new float[]{ 0f, 0.86f, 1f }, Shader.TileMode.CLAMP);
        // 左上一枚水润高光
        discSpecShader = new RadialGradient(cx - discR * 0.32f, cy - discR * 0.42f, discR * 0.54f,
                new int[]{ withAlpha(colorGlassHi, 52), withAlpha(colorGlassHi, 0) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);

        // 进度弧渐变：沿弧长由柔和珊瑚（起点）过渡到珊瑚（末端）
        arcShader = new LinearGradient(0f, 0f, 1f, 0f,
                new int[]{ withAlpha(colorCoralSoft, 200), colorCoralSoft, colorTomato },
                new float[]{ 0f, 0.55f, 1f }, Shader.TileMode.CLAMP);
        arcPaint.setShader(arcShader);
        arcPaint.setStrokeWidth(bandW);

        // 弧面高光：沿弧长的一道更亮的窄弧，制造玻璃感
        arcGlossShader = new SweepGradient(cx, cy,
                new int[]{ withAlpha(colorGlassHi, 0), withAlpha(colorGlassHi, 150),
                        withAlpha(colorGlassHi, 0) },
                new float[]{ 0f, 0.5f, 1f });
        applySweepStart(arcGlossShader, -90f);
        arcGlossPaint.setShader(arcGlossShader);
        arcGlossPaint.setStrokeWidth(bandW * 0.30f);

        // 外圈细白轨道：整圈细白环，画在弧带外侧
        outerTrackPaint.setStrokeWidth(trackW);
        outerTrackPaint.setColor(withAlpha(colorGlassHi, 178));

        // 端点玻璃球：直径约为带宽的 1.4 倍（beadR 已在几何段算出）
        // 球体主体：偏心的渐变（左上白高光 → 半透明珊瑚 → 柔边）
        ballBodyShader = new RadialGradient(-beadR * 0.26f, -beadR * 0.30f, beadR * 1.50f,
                new int[]{ withAlpha(colorGlassHi, 238), withAlpha(colorCoralPeach, 226),
                        withAlpha(colorCoralSoft, 206), withAlpha(colorCoralSoft, 150) },
                new float[]{ 0f, 0.30f, 0.70f, 1f }, Shader.TileMode.CLAMP);
        ballPaint.setShader(ballBodyShader);
        // 球体底缘暗侧：渐变中心上移，只压暗下半球，做出球体厚度
        ballShadeShader = new RadialGradient(0f, -beadR * 0.92f, beadR * 2.15f,
                new int[]{ withAlpha(colorTomatoDark, 0), withAlpha(colorTomatoDark, 0),
                        withAlpha(colorTomatoDark, 44) },
                new float[]{ 0f, 0.52f, 1f }, Shader.TileMode.CLAMP);
        ballShadePaint.setShader(ballShadeShader);
        // 镜面高光：左上一枚柔光小斑
        ballSpecShader = new RadialGradient(-beadR * 0.28f, -beadR * 0.32f, beadR * 0.40f,
                new int[]{ withAlpha(colorGlassHi, 226), withAlpha(colorGlassHi, 0) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        ballSpecPaint.setShader(ballSpecShader);
        // 球外柔光晕：中心透明 → 球体外缘最亮 → 外缘消隐
        float glowR = beadR * BEAD_GLOW_FACTOR;
        ballGlowShader = new RadialGradient(0f, 0f, glowR,
                new int[]{ withAlpha(colorGlow, 0), withAlpha(colorGlow, 46),
                        withAlpha(colorGlow, 0) },
                new float[]{ 0f, 0.58f, 1f }, Shader.TileMode.CLAMP);
        ballGlowPaint.setShader(ballGlowShader);

        geometryReady = true;
    }

    /**
     * 把单位渐变对齐到弧的弦长方向：起点在弧首（正上方），终点在弧末端。
     * 弧首与弧末端重合（0% 或 100%）时改用弧中点作终点，保证渐变不塌缩。
     * 只改矩阵，不新建对象。
     */
    private void alignArcShader(float sweep) {
        float ax = cx;
        float ay = cy - bandR;
        double tipRad = Math.toRadians(-90f + sweep);
        float bx = cx + bandR * (float) Math.cos(tipRad);
        float by = cy + bandR * (float) Math.sin(tipRad);
        float dx = bx - ax;
        float dy = by - ay;
        if (dx * dx + dy * dy < 4f * density * density) {
            double midRad = Math.toRadians(-90f + sweep * 0.5f);
            bx = cx + arcR * (float) Math.cos(midRad);
            by = cy + arcR * (float) Math.sin(midRad);
            dx = bx - ax;
            dy = by - ay;
        }
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 0.001f) len = 0.001f;
        float deg = (float) Math.toDegrees(Math.atan2(dy, dx));
        arcMatrix.reset();
        arcMatrix.setScale(len, len);
        arcMatrix.postRotate(deg);
        arcMatrix.postTranslate(ax, ay);
        arcShader.setLocalMatrix(arcMatrix);
    }

    /** 把扫描渐变的起点转到 -90°（正上方）：复用同一个矩阵实例，不逐帧新建。 */
    private void applySweepStart(SweepGradient shader, float startDeg) {
        unitMatrix.reset();
        unitMatrix.setRotate(startDeg, cx, cy);
        shader.setLocalMatrix(unitMatrix);
    }

    // ---------------- 生命周期 ----------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        animationsOn = Motion.animationsEnabled(getContext());
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        cancelAllAnimators();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility != VISIBLE) {
            cancelTransientAnimators();
        } else {
            resumeSway();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != VISIBLE) {
            cancelTransientAnimators();
        } else {
            resumeSway();
        }
    }

    /** 摇曳只在「运行中 + 动画开启 + 视图已挂载」时启动。 */
    private void resumeSway() {
        if (timerState != STATE_RUNNING || !animationsOn || !attached) return;
        startSway();
    }

    /** 番茄苗摇曳：运行中一个来回轻摇 3.2°，让环里的苗一直有呼吸感。 */
    private void startSway() {
        cancelAnimator(swayAnimator);
        swayAnimator = ValueAnimator.ofFloat(0f, 1f);
        swayAnimator.setDuration(SWAY_MS);
        swayAnimator.setRepeatCount(ValueAnimator.INFINITE);
        swayAnimator.setRepeatMode(ValueAnimator.REVERSE);
        swayAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                swayPhase = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        swayAnimator.start();
    }

    private void cancelAllAnimators() {
        cancelAnimator(ratioAnimator);
        ratioAnimator = null;
        cancelTransientAnimators();
        cancelAnimator(energyAnimator);
        energyAnimator = null;
    }

    private void cancelTransientAnimators() {
        cancelAnimator(swayAnimator);
        swayAnimator = null;
        cancelAnimator(clockPulseAnimator);
        clockPulseAnimator = null;
        cancelAnimator(sproutAnimator);
        sproutAnimator = null;
        // 番茄苗成长被打断时落到静态终态（完全长成），
        // 否则苗会停在生长动画的中间帧上，看起来像环内空着
        sproutStageAnim = 1f;
        cancelAnimator(shockAnimator);
        shockAnimator = null;
        cancelAnimator(trailAnimator);
        trailAnimator = null;
        clockPulse = 0f;
        shock = -1f;
        trailAlpha = 0f;
    }

    private static void cancelAnimator(ValueAnimator animator) {
        if (animator != null) animator.cancel();
    }

    // ---------------- 对外接口 ----------------

    /** 环外光晕半径（px）：供页面氛围层对齐焦点。 */
    public float getOuterRadiusPx() {
        if (geometryReady) return ringOuterR;
        int size = Math.min(getWidth(), getHeight());
        return size > 0 ? size / 2f - HALO_PAD_DP * density : 0f;
    }

    /** 绑定圆环点击回调（与主按钮同逻辑）。 */
    public void setOnRingClickListener(OnRingClickListener listener) {
        ringClickListener = listener;
    }

    /** 计时状态（STATE_IDLE / STATE_RUNNING / STATE_PAUSED）：驱动状态动效与过渡。 */
    public void setTimerState(int state) {
        if (state == timerState) return;
        int old = timerState;
        timerState = state;
        animationsOn = Motion.animationsEnabled(getContext());
        if (state == STATE_RUNNING) {
            if (animationsOn && attached) startShockwave();
            animateEnergy(1f);
            resumeSway();
        } else {
            cancelAnimator(swayAnimator);
            swayAnimator = null;
            cancelAnimator(clockPulseAnimator);
            clockPulseAnimator = null;
            clockPulse = 0f;
            animateEnergy(0f);
        }
        if (state != STATE_RUNNING) {
            cancelAnimator(sproutAnimator);
            sproutAnimator = null;
            sproutStageAnim = 1f;
        }
        invalidate();
    }

    /** 设置总长（秒）、剩余（秒）与计时类型标签（兼容旧调用）。 */
    public void setProgress(int totalSeconds, int remainingSeconds, String kindLabel) {
        setProgress(totalSeconds, remainingSeconds, kindLabel, null);
    }

    /** 设置总长（秒）、剩余（秒）、计时类型标签与状态小字。 */
    public void setProgress(int totalSeconds, int remainingSeconds, String kindLabel, String statusLabel) {
        setProgress(totalSeconds, remainingSeconds, kindLabel, statusLabel, false);
    }

    /**
     * 设置总长（秒）、剩余（秒）、计时类型标签、状态小字，并指定进度是否使用休息色（teal→ok_text）。
     * 每秒剩余的整数变化驱动倒计时脉冲与番茄苗阶段成长（均由 view 内部比较触发，不改业务）。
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
        if (changed && animationsOn && attached && timerState == STATE_RUNNING) {
            startClockPulse(this.remainingSeconds <= URGENT_SECONDS);
        }
        animateTo(targetRatio());
        invalidate();
    }

    /** 无障碍：类型 + 状态 + 剩余时间（SPEC §15.6；不含任务名）。 */
    private void rebuildDescription() {
        StringBuilder sb = new StringBuilder();
        if (!kindLabel.isEmpty()) sb.append(kindLabel).append(" · ");
        if (!statusLabel.isEmpty()) sb.append(statusLabel).append(" · ");
        sb.append("剩余 ").append(describeRemaining(remainingSeconds));
        setContentDescription(sb.toString());
    }

    /**
     * 已用时间比例：elapsed = 1 - remaining/total，空闲按 0。
     * 设计稿 §2.2「已走部分珊瑚渐变」：进度弧画的是已走过的部分，随专注推进顺时针生长。
     */
    private float targetRatio() {
        if (timerState == STATE_IDLE) return 0f;
        float ratio = (totalSeconds > 0) ? (1f - (float) remainingSeconds / totalSeconds) : 0f;
        return clamp(ratio, 0f, 1f);
    }

    /** 已用时间比例（驱动进度弧与番茄苗成长阶段）。 */
    private float elapsedFraction() {
        return targetRatio();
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
        if (animationsOn && attached && isShown() && timerState == STATE_RUNNING) {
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

    /** 剩余比例平滑插值（连续插值契约 Motion.RING）。 */
    private void animateTo(float target) {
        cancelAnimator(ratioAnimator);
        ratioAnimator = ValueAnimator.ofFloat(shownRatio, target);
        ratioAnimator.setDuration(RATIO_MS);
        ratioAnimator.setInterpolator(new DecelerateInterpolator());
        ratioAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                shownRatio = (Float) animation.getAnimatedValue();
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

    // ---------------- 动效 ----------------

    private void animateEnergy(float target) {
        cancelAnimator(energyAnimator);
        energyAnimator = ValueAnimator.ofFloat(energy, target);
        energyAnimator.setDuration(420L);
        energyAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                energy = (Float) animation.getAnimatedValue();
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
        shockAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                shock = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        shockAnimator.start();
    }

    private void startClockPulse(boolean heart) {
        cancelAnimator(clockPulseAnimator);
        clockPulseHeart = heart;
        clockPulse = 0f;
        clockPulseAnimator = ValueAnimator.ofFloat(0f, 1f);
        clockPulseAnimator.setDuration(heart ? CLOCK_HEART_MS : CLOCK_PULSE_MS);
        clockPulseAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                clockPulse = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        clockPulseAnimator.start();
    }

    private void startTrailFade() {
        cancelAnimator(trailAnimator);
        trailAnimator = ValueAnimator.ofFloat(trailAlpha, 0f);
        trailAnimator.setDuration(TRAIL_FADE_MS);
        trailAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                trailAlpha = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        trailAnimator.start();
    }

    // ---------------- 触摸交互（纯视觉） ----------------

    private boolean withinRing(float x, float y) {
        if (!geometryReady) ensureShaders();
        float dx = x - cx;
        float dy = y - cy;
        float dist = (float) Math.sqrt(dx * dx + dy * dy);
        float inner = bandR - bandW / 2f - 4f * density;
        float outer = ringOuterR + 2f * density;
        return dist >= inner && dist <= outer;
    }

    private float touchAngle(float x, float y) {
        return (float) Math.toDegrees(Math.atan2(y - cy, x - cx));
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!geometryReady) ensureShaders();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                dragging = false;
                pressed = true;
                if (animationsOn) {
                    animate().cancel();
                    animate().scaleX(PRESS_SCALE).scaleY(PRESS_SCALE)
                            .setDuration(110L).start();
                }
                if (withinRing(event.getX(), event.getY())) {
                    trailAngle = touchAngle(event.getX(), event.getY());
                    trailAlpha = 1f;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = event.getX() - downX;
                float dy = event.getY() - downY;
                if (!dragging && (dx * dx + dy * dy) > touchSlop * touchSlop) {
                    dragging = true;
                }
                if (dragging && withinRing(event.getX(), event.getY())) {
                    trailAngle = touchAngle(event.getX(), event.getY());
                    trailAlpha = 1f;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                releasePress();
                if (!dragging) {
                    performClick();
                } else {
                    startTrailFade();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                releasePress();
                startTrailFade();
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    private void releasePress() {
        pressed = false;
        if (animationsOn) {
            animate().cancel();
            animate().scaleX(1f).scaleY(1f)
                    .setDuration(400L)
                    .setInterpolator(Motion.springInterpolator()).start();
        } else {
            setScaleX(1f);
            setScaleY(1f);
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        if (ringClickListener != null) ringClickListener.onRingClick();
        return true;
    }

    // ---------------- 绘制 ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        if (!geometryReady) ensureShaders();
        if (!geometryReady) return;

        final boolean running = timerState == STATE_RUNNING;
        final float t = animationsOn ? ambientSec() : 0f;
        final float ratio = clamp(shownRatio, 0f, 1f);
        final float sweep = 360f * ratio;
        final float elapsed = elapsedFraction();

        // 1) 环外柔光：只留极淡的一层贴着轨道外缘（设计稿 §2.2「去掉厚重感」，
        // 不在环内铺光晕盘，环内保持干净的奶油底）
        float haloAmp;
        if (running) {
            haloAmp = 0.22f + 0.16f * (0.5f - 0.5f * (float) Math.cos(2.0 * Math.PI * (t / BREATHE_S)));
        } else if (timerState == STATE_PAUSED) {
            haloAmp = 0.14f;
        } else {
            haloAmp = 0.16f;
        }
        haloPaint.setAlpha(Math.round(255f * haloAmp));
        canvas.drawCircle(cx, cy, ringOuterR + 4f * density, haloPaint);

        // 2) 环内磨砂玻璃圆盘（设计稿 §2.2）：半透明白玻璃盘 + 细亮边 + 柔内阴影 + 轻微水润感
        drawGlassDisc(canvas);

        // 3) 外圈细白轨道：整圈细白环，画在弧带外侧，弧带加宽也不压没
        canvas.drawCircle(cx, cy, trackR, outerTrackPaint);

        // 4) 已走部分：珊瑚渐变进度弧（沿弧长由浅到深）
        float tipAngle = -90f + sweep;
        if (ratio > 0.001f) {
            // 4a) 辉光：实色弧下方叠几层更宽、α 更低的描边，边缘由外向内逐层收窄
            int glowColor = restKind ? colorOk : colorTomato;
            for (int i = 0; i < GLOW_EXTRA_DP.length; i++) {
                glowPaint.setColor(withAlpha(glowColor, GLOW_ALPHA[i]));
                glowPaint.setStrokeWidth(bandW + GLOW_EXTRA_DP[i] * 2f * density);
                canvas.drawArc(arcRect, -90f, sweep, false, glowPaint);
            }

            // 4b) 实色弧：珊瑚渐变（沿弧长由浅到深）
            alignArcShader(sweep);
            arcPaint.setShader(arcShader);
            canvas.drawArc(arcRect, -90f, sweep, false, arcPaint);
            arcPaint.setShader(null);

            // 4c) 弧面高光：7s 绕行一圈的窄亮弧
            float shimmerAngle = -90f + (t % SHIMMER_S) / SHIMMER_S * 360f;
            auxRect.set(cx - bandR, cy - bandR, cx + bandR, cy + bandR);
            arcGlossPaint.setShader(arcGlossShader);
            canvas.drawArc(auxRect, shimmerAngle - 26f, 52f, false, arcGlossPaint);
            arcGlossPaint.setShader(null);
        }

        // 5) 末端玻璃球：始终标出弧的末端；未开始时停在正上方作为起点标记
        double rad = Math.toRadians(tipAngle);
        float beadR = bandW * BEAD_DIAM_FACTOR * 0.5f;
        float bx = cx + bandR * (float) Math.cos(rad);
        float by = cy + bandR * (float) Math.sin(rad);
        canvas.save();
        canvas.translate(bx, by);
        // 5a) 球外柔光晕
        ballGlowPaint.setAlpha(255);
        canvas.drawCircle(0f, 0f, beadR * BEAD_GLOW_FACTOR, ballGlowPaint);
        // 5b) 半透明珊瑚球体：主体渐变（左上白高光 → 珊瑚 → 柔边）
        ballPaint.setShader(ballBodyShader);
        canvas.drawCircle(0f, 0f, beadR, ballPaint);
        // 5c) 底缘暗侧：只压暗下半球
        ballShadePaint.setShader(ballShadeShader);
        canvas.drawCircle(0f, 0f, beadR, ballShadePaint);
        // 5d) 镜面高光：左上一枚柔光小斑
        ballSpecPaint.setShader(ballSpecShader);
        canvas.drawCircle(0f, 0f, beadR, ballSpecPaint);
        canvas.restore();

        // 6) 开始瞬间环形冲击波
        if (shock >= 0f && shock <= 1f) {
            float p = shock;
            float sr = bandR + 2f * density + p * 26f * density;
            shockPaint.setColor(restKind ? colorOkText : colorTomato);
            shockPaint.setStrokeWidth((4f * (1f - 0.7f * p) + 1f) * density);
            shockPaint.setAlpha(Math.round(120f * (1f - p) * (1f - p)));
            canvas.drawCircle(cx, cy, sr, shockPaint);
        }

        // 7) 触点高亮光弧拖尾
        if (trailAlpha > 0.01f) {
            trailPaint.setColor(withAlpha(restKind ? colorOkText : colorTomato,
                    Math.round(150f * trailAlpha * 0.5f)));
            trailPaint.setStrokeWidth(bandW + 3f * density);
            canvas.drawArc(arcRect, trailAngle - TRAIL_HALF_DEG, TRAIL_HALF_DEG * 2f, false, trailPaint);
        }

        // 8) 环内：小苗 → 倒计时 → 状态小字 → 波浪分隔线 → 底部大苗
        drawInterior(canvas, t, running, elapsed);
    }

    /** 环内排版：顶部小苗插画 → 超大倒计时 → 状态小字 → 细手绘波浪分隔线。 */
    private void drawInterior(Canvas canvas, float t, boolean running, float elapsed) {
        // 顶部小苗插画
        drawSprout(canvas, t, running, elapsed);

        // 超大倒计时（细字重，ink；最后 60s 转珊瑚深色，最后 10s 随心跳加深）
        boolean warnPhase = timerState != STATE_IDLE && remainingSeconds <= WARN_SECONDS;
        boolean urgentPhase = timerState != STATE_IDLE && remainingSeconds <= URGENT_SECONDS;
        int clockColor = restKind ? colorOkText : colorInk;
        if (warnPhase) {
            clockColor = colorTomatoText;
        }
        float pulseEnv = 0f;
        if (animationsOn && clockPulse > 0f && clockPulse < 1f) {
            pulseEnv = (float) Math.sin(Math.PI * clockPulse);
        }
        float clockScale = 1f + pulseEnv * (clockPulseHeart ? HEART_SCALE : PULSE_SCALE);
        float clockAlpha = 1f - pulseEnv * (clockPulseHeart ? 0f : PULSE_ALPHA_DROP);

        String clock = format(remainingSeconds);
        Paint.FontMetrics fm = clockPaint.getFontMetrics();
        float clockCenterY = cy + CLOCK_Y_FRAC * arcR;
        float clockBaseline = clockCenterY - (fm.ascent + fm.descent) / 2f;
        clockPaint.setColor(clockColor);
        clockPaint.setAlpha(Math.round(255f * clamp(clockAlpha, 0f, 1f)));
        if (clockScale != 1f) {
            canvas.save();
            canvas.scale(clockScale, clockScale, cx, clockCenterY);
            canvas.drawText(clock, cx, clockBaseline, clockPaint);
            canvas.restore();
        } else {
            canvas.drawText(clock, cx, clockBaseline, clockPaint);
        }
        clockPaint.setAlpha(255);

        // 状态小字
        if (!statusLabel.isEmpty()) {
            statusPaint.setColor(colorMutedInk);
            float statusY = cy + STATUS_Y_FRAC * arcR;
            Paint.FontMetrics sfm = statusPaint.getFontMetrics();
            canvas.drawText(statusLabel, cx, statusY - (sfm.ascent + sfm.descent) / 2f, statusPaint);
        }

        // 细手绘波浪分隔线
        drawWave(canvas, cy + WAVE_Y_FRAC * arcR);

        // 波浪分隔线下方的较大幼苗插画（设计稿 §2.3）
        drawBottomPlant(canvas, t, running, elapsed);
    }

    /**
     * 细手绘波浪分隔线（设计稿 §2.3）：一条正弦细线，线宽 1.1dp，
     * 颜色取 line_strong 低 α；振幅 2.4dp，宽度按环半径的 46%。
     */
    private void drawWave(Canvas canvas, float centerY) {
        float halfW = arcR * WAVE_WIDTH_FRAC * 0.5f;
        float amp = WAVE_AMP_DP * density;
        wavePath.reset();
        int segments = 24;
        for (int i = 0; i <= segments; i++) {
            float f = i / (float) segments;
            float x = cx - halfW + 2f * halfW * f;
            float y = centerY + (float) Math.sin(f * Math.PI * 2.2f) * amp;
            if (i == 0) {
                wavePath.moveTo(x, y);
            } else {
                wavePath.lineTo(x, y);
            }
        }
        wavePaint.setColor(withAlpha(colorLineStrong, 132));
        wavePaint.setStrokeWidth(1.1f * density);
        canvas.drawPath(wavePath, wavePaint);
    }

    /**
     * 环内磨砂玻璃圆盘（设计稿 §2.2）：一块半透明白色磨砂盘，
     * 由「盘外接触阴影 → 半透明填充 → 盘缘柔内阴影 → 细亮边 → 左上水润高光」五层叠成，
     * 与清单页的玻璃卡共用同一套玻璃语言（暖白填充 / 细亮边 / 柔阴影）。
     */
    private void drawGlassDisc(Canvas canvas) {
        // 盘外接触阴影
        discEdgePaint.setShader(discShadowShader);
        canvas.drawCircle(cx, cy, discR * 1.16f, discEdgePaint);
        discEdgePaint.setShader(null);

        // 半透明玻璃填充
        discPaint.setShader(discShader);
        canvas.drawCircle(cx, cy, discR, discPaint);
        discPaint.setShader(null);

        // 盘缘柔内阴影
        discEdgePaint.setShader(discInnerShader);
        canvas.drawCircle(cx, cy, discR, discEdgePaint);
        discEdgePaint.setShader(null);

        // 细亮边：参考图的盘缘只有一道极淡的高光，不是一圈硬白圈
        discRimPaint.setColor(withAlpha(colorGlassHi, 120));
        canvas.drawCircle(cx, cy, discR - 0.5f * density, discRimPaint);

        // 左上一枚水润高光
        discSpecPaint.setShader(discSpecShader);
        canvas.drawCircle(cx - discR * 0.32f, cy - discR * 0.42f, discR * 0.54f, discSpecPaint);
        discSpecPaint.setShader(null);
    }

    /**
     * 环内底部主苗（设计稿 §2.3）：波浪分隔线下方、土丘上的一株番茄苗，
     * 形态随番茄进度在四个阶段之间变化：
     *   阶段 0（0~25%）刚破土的嫩芽 → 1（25~50%）长叶小苗 → 2（50~75%）开花 + 青果 → 3（75~100%）成熟红番茄 + 星光。
     * 阶段切换播放 300ms 弹性生长弹跳；运行中整株轻摇；暂停 / 空闲 / 关闭动画时为静态终态。
     */
    private void drawBottomPlant(Canvas canvas, float t, boolean running, float elapsed) {
        final float alphaF = clamp(sproutStageAnim, 0f, 1f);
        if (alphaF <= 0.01f) return;
        final float width = BIG_SPROUT_W_FRAC * arcR;
        final float height = 0.56f * width;
        final float baseY = cy + BIG_SPROUT_Y_FRAC * arcR;
        // 柔和的桃色土丘
        soilPaint.setColor(withAlpha(colorHillPeach, 210));
        auxRect.set(cx - width * 0.34f, baseY - width * 0.09f,
                cx + width * 0.34f, baseY + width * 0.15f);
        canvas.drawOval(auxRect, soilPaint);

        // 运行中轻摇：绕土面摆动 3.2°
        float swayDeg = 0f;
        if (animationsOn && running) {
            swayDeg = (float) Math.sin(swayPhase * Math.PI * 2f) * 3.2f;
        }
        // 换阶段的弹性缩放 + 随进度连续长大
        float grow = (0.90f + 0.10f * alphaF) * (0.88f + 0.12f * clamp(elapsedFraction(), 0f, 1f));

        canvas.save();
        canvas.translate(cx, baseY);
        canvas.rotate(swayDeg, 0f, 0f);
        canvas.scale(grow, grow);

        if (sproutStage == 0) {
            // 刚破土：短茎 + 两片小叶 + 顶芽
            float h = height * 0.34f;
            drawSproutStem(canvas, 0f, 0f, 0f, -h, width * 0.030f, alphaF);
            drawSproutLeaf(canvas, -width * 0.11f, -h * 0.86f, width * 0.115f, width * 0.040f,
                    -30f, colorOk, 232, alphaF);
            drawSproutLeaf(canvas, width * 0.11f, -h * 0.90f, width * 0.120f, width * 0.042f,
                    28f, colorOk, 232, alphaF);
            drawSproutLeaf(canvas, width * 0.12f, -h * 0.92f, width * 0.070f, width * 0.020f,
                    28f, colorTeal, 170, alphaF);
            spLeafPaint.setColor(withAlpha(colorOkText, Math.round(215f * alphaF)));
            canvas.drawCircle(0f, -h * 1.06f, width * 0.028f, spLeafPaint);
        } else if (sproutStage == 1) {
            // 长叶小苗：长茎 + 两片大叶 + 顶叶
            float h = height * 0.62f;
            drawSproutStem(canvas, 0f, 0f, 0f, -h, width * 0.032f, alphaF);
            drawSproutLeaf(canvas, -width * 0.19f, -h * 0.70f, width * 0.200f, width * 0.072f,
                    -30f, colorOk, 236, alphaF);
            drawSproutLeaf(canvas, width * 0.19f, -h * 0.80f, width * 0.210f, width * 0.075f,
                    29f, colorOk, 236, alphaF);
            drawSproutLeaf(canvas, -width * 0.19f, -h * 0.72f, width * 0.120f, width * 0.040f,
                    -30f, colorTeal, 160, alphaF);
            drawSproutLeaf(canvas, width * 0.19f, -h * 0.82f, width * 0.125f, width * 0.042f,
                    29f, colorTeal, 160, alphaF);
            drawSproutLeaf(canvas, 0f, -h * 1.02f, width * 0.095f, width * 0.055f,
                    0f, colorOkText, 220, alphaF);
        } else if (sproutStage == 2) {
            // 开花 + 青果
            float h = height * 0.70f;
            drawSproutStem(canvas, 0f, 0f, 0f, -h, width * 0.034f, alphaF);
            drawSproutLeaf(canvas, -width * 0.20f, -h * 0.66f, width * 0.205f, width * 0.074f,
                    -30f, colorOk, 232, alphaF);
            drawSproutLeaf(canvas, width * 0.20f, -h * 0.76f, width * 0.215f, width * 0.077f,
                    28f, colorOk, 232, alphaF);
            drawSproutLeaf(canvas, -width * 0.20f, -h * 0.68f, width * 0.122f, width * 0.041f,
                    -30f, colorTeal, 158, alphaF);
            drawSproutLeaf(canvas, width * 0.20f, -h * 0.78f, width * 0.127f, width * 0.043f,
                    28f, colorTeal, 158, alphaF);
            spFruitPaint.setColor(withAlpha(colorTeal, Math.round(244f * alphaF)));
            canvas.drawCircle(0f, -h * 0.80f, width * 0.135f, spFruitPaint);
            spFruitShadePaint.setColor(withAlpha(colorOk, Math.round(158f * alphaF)));
            canvas.drawCircle(width * 0.028f, -h * 0.76f, width * 0.100f, spFruitShadePaint);
            spFruitHiPaint.setColor(withAlpha(colorGlassHi, Math.round(190f * alphaF)));
            canvas.save();
            canvas.rotate(-28f, -width * 0.055f, -h * 0.86f);
            canvas.drawOval(-width * 0.075f, -width * 0.028f, -width * 0.015f, -width * 0.006f,
                    spFruitHiPaint);
            canvas.restore();
            drawSproutLeaf(canvas, -width * 0.075f, -h * 0.98f, width * 0.060f, width * 0.028f,
                    -30f, colorOkText, 232, alphaF);
            drawSproutLeaf(canvas, width * 0.075f, -h * 0.98f, width * 0.060f, width * 0.028f,
                    30f, colorOkText, 232, alphaF);
            // 一朵小花
            float fx = width * 0.24f;
            float fy = -h * 0.52f;
            spPetalPaint.setColor(withAlpha(colorAmber, Math.round(210f * alphaF)));
            for (int i = 0; i < 5; i++) {
                double a = Math.toRadians(-90 + i * 72);
                canvas.drawCircle(fx + (float) Math.cos(a) * width * 0.048f,
                        fy + (float) Math.sin(a) * width * 0.048f, width * 0.038f, spPetalPaint);
            }
            spPetalCorePaint.setColor(withAlpha(colorTomato, Math.round(235f * alphaF)));
            canvas.drawCircle(fx, fy, width * 0.030f, spPetalCorePaint);
        } else {
            // 成熟红番茄：深底 + 偏移亮面 + 高光 + 萼片 + 星光
            float h = height * 0.76f;
            drawSproutStem(canvas, 0f, 0f, 0f, -h, width * 0.036f, alphaF);
            drawSproutLeaf(canvas, -width * 0.21f, -h * 0.62f, width * 0.215f, width * 0.077f,
                    -30f, colorOk, 236, alphaF);
            drawSproutLeaf(canvas, width * 0.21f, -h * 0.72f, width * 0.225f, width * 0.080f,
                    27f, colorOk, 236, alphaF);
            drawSproutLeaf(canvas, -width * 0.21f, -h * 0.64f, width * 0.128f, width * 0.043f,
                    -30f, colorTeal, 160, alphaF);
            drawSproutLeaf(canvas, width * 0.21f, -h * 0.74f, width * 0.133f, width * 0.045f,
                    27f, colorTeal, 160, alphaF);
            spFruitShadePaint.setColor(withAlpha(colorTomatoDark, Math.round(242f * alphaF)));
            canvas.drawCircle(0f, -h * 0.82f, width * 0.165f, spFruitShadePaint);
            spFruitPaint.setColor(withAlpha(colorTomato, Math.round(248f * alphaF)));
            canvas.drawCircle(-width * 0.028f, -h * 0.85f, width * 0.140f, spFruitPaint);
            spFruitHiPaint.setColor(withAlpha(colorGlassHi, Math.round(205f * alphaF)));
            canvas.save();
            canvas.rotate(-28f, -width * 0.060f, -h * 0.90f);
            canvas.drawOval(-width * 0.065f, -width * 0.032f, width * 0.006f, -width * 0.007f,
                    spFruitHiPaint);
            canvas.restore();
            // 萼片
            drawSproutLeaf(canvas, -width * 0.072f, -h * 1.00f, width * 0.062f, width * 0.030f,
                    -30f, colorOk, 240, alphaF);
            drawSproutLeaf(canvas, width * 0.072f, -h * 1.00f, width * 0.062f, width * 0.030f,
                    30f, colorOk, 240, alphaF);
            drawSproutLeaf(canvas, 0f, -h * 1.02f, width * 0.050f, width * 0.028f,
                    0f, colorOkText, 240, alphaF);
            boolean sparkleOn = elapsed > 0.9f && (!animationsOn || running);
            if (sparkleOn) {
                drawSparkle(canvas, -width * 0.28f, -h * 0.98f, width * 0.048f, t, 0f, alphaF);
                drawSparkle(canvas, width * 0.24f, -h * 0.90f, width * 0.040f, t, 1.9f, alphaF);
            }
        }

        canvas.restore();
    }

    /**
     * 顶部小芽插画（自绘并缓存 Paint/Path，onDraw 不分配对象）：
     * 固定形态的嫩芽（短茎 + 两片小叶 + 顶芽），只作环内装饰；
     * 随番茄进度换形态生长的主苗在环内底部（见 drawBottomPlant）。
     * 运行中轻摇；暂停 / 空闲 / 关闭动画时静止。
     */
    private void drawSprout(Canvas canvas, float t, boolean running, float elapsed) {
        final float d = density;
        final float scale = SPROUT_SCALE * (0.90f + 0.10f * clamp(elapsedFraction(), 0f, 1f));
        final float alphaF = 1f;
        final float baseY = cy + SPROUT_Y_FRAC * arcR + 9f * d;
        final boolean swayOn = animationsOn && running;
        final float sway = swayOn ? SPROUT_SWAY_DEG * (float) Math.sin(t * SPROUT_SWAY_S) : 0f;

        canvas.save();
        canvas.translate(cx, baseY);
        if (scale != 1f) canvas.scale(scale, scale);
        if (sway != 0f) canvas.rotate(sway);
        drawSproutStem(canvas, 0f, 0f, 0f, -13f * d, 2.3f * d, alphaF);
        drawSproutLeaf(canvas, -7.4f * d, -14.6f * d, 7.6f * d, 4.1f * d, -30f, colorOk, 232, alphaF);
        drawSproutLeaf(canvas, 7.4f * d, -15.6f * d, 7.8f * d, 4.2f * d, 28f, colorOk, 232, alphaF);
        drawSproutLeaf(canvas, 7.6f * d, -15.9f * d, 4.6f * d, 1.9f * d, 28f, colorTeal, 170, alphaF);
        spLeafPaint.setColor(withAlpha(colorOkText, Math.round(215f * alphaF)));
        canvas.drawCircle(0f, -17.6f * d, 2.2f * d, spLeafPaint);
        canvas.restore();
    }

    /** 小苗叶片：以 (cx, cy) 为叶心按角度旋转的椭圆。 */
    private void drawSproutLeaf(Canvas canvas, float cxLeaf, float cyLeaf, float halfW, float halfH,
                                float angleDeg, int color, int alpha, float alphaF) {
        spLeafPaint.setColor(withAlpha(color, Math.round(alpha * alphaF)));
        canvas.save();
        canvas.rotate(angleDeg, cxLeaf, cyLeaf);
        canvas.drawOval(cxLeaf - halfW, cyLeaf - halfH, cxLeaf + halfW, cyLeaf + halfH, spLeafPaint);
        canvas.restore();
    }

    private void drawSproutStem(Canvas canvas, float x1, float y1, float x2, float y2, float width,
                                float alphaF) {
        stemPaint.setColor(withAlpha(colorOkText, Math.round(225f * alphaF)));
        stemPaint.setStrokeWidth(width);
        canvas.drawLine(x1, y1, x2, y2, stemPaint);
    }

    private void drawSparkle(Canvas canvas, float x, float y, float r, float t, float phase,
                              float alphaF) {
        float twinkle = 0.55f + 0.45f * (float) Math.sin(t * 2.4f + phase);
        sparklePaint.setColor(withAlpha(colorGlassHi, Math.round(220f * twinkle * alphaF)));
        canvas.drawCircle(x, y, r * 0.42f, sparklePaint);
        canvas.drawRect(x - r, y - r * 0.13f, x + r, y + r * 0.13f, sparklePaint);
        canvas.drawRect(x - r * 0.13f, y - r, x + r * 0.13f, y + r, sparklePaint);
    }

    /** 环境动效时钟（秒）：只读机时，不分配对象。 */
    private float ambientSec() {
        return (SystemClock.uptimeMillis() % 3600000L) / 1000f;
    }

    private static int withAlpha(int color, int alpha) {
        int a = alpha < 0 ? 0 : (alpha > 255 ? 255 : alpha);
        return (color & 0x00FFFFFF) | (a << 24);
    }

    private static float clamp(float v, float lo, float hi) {
        if (v < lo) return lo;
        if (v > hi) return hi;
        return v;
    }

    /** 无障碍：朗读「专注 · 专注中 · 剩余 12 分 30 秒」（SPEC §15.6；不含任务名）。 */
    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(TimerRingView.class.getName());
        info.setContentDescription(getContentDescription());
        info.setText(format(remainingSeconds));
    }
}
