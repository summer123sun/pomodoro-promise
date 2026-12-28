// Lucian UX/UI Prompt #431 Date picker · MIT License · https://lucianlabs.dev/uxui-prompt/#431
package com.xy.promisepromise.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;

import com.xy.promisepromise.R;
import com.xy.promisepromise.model.RecordRow;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 回顾页日历组件：移植 lucian #431 Date picker（SPEC §20.4 / §20.8 / §20.9；PLAN-18 §2 L1 升级为「水光月镜」玻璃日历）。
 *
 * 结构与动效数值沿用原文并叠加水光玻璃语言：
 *  - 板体：有机感玻璃月历板（半透明白玻璃 + 清澈冷调流动水纹 + 柔落影 + 亮边 + 镜面高光 + 厚底；
 *    四角半径不等、四边中段轻微外鼓，避免死板的机械圆角矩形）；
 *  - 单月日历：月标题（yyyy 年 M 月）+ 上/下月 3D 玻璃圆钮 + 星期行 日一二三四五六 + 6×7 日期格；
 *  - 日期格：轻量玻璃胶囊（不再实心白方块）：半透明浅玻璃 + 顶部高光 + 底部内阴影 + 细亮边 + 柔短影；
 *    数字仍用 ink，落在近白玻璃上对比度 ≥ 4.5；
 *  - 植物成长（有番茄记录的日期）：复用 deco_sprout / deco_tomato_garden，生长进度随番茄数 0→1，
 *    叶片 / 茎轻摆（±5° / 3.2s），植株画在日期格左下角且位于数字层之下，不遮挡日期数字；
 *  - 小动物：纸兔沿板体底部「花园带」缓慢走过、蝴蝶沿弧线飞舞（轻微上下浮动 + 朝向翻转），到边折返换位；
 *  - 漂浮装饰：叶片 / 气泡 / 星屑缓慢上浮并淡出，带轻微视差；
 *    有记录加 indigo 柔光 + indigo_soft 浅染，今天加 tomato 呼吸柔光 + 红色下划线；每格按压 scale 0.92 弹簧回弹 + 小水波光圈；
 *  - 选中日：高亮玻璃块（tomato 染 + tomato 描边 + 微抬升）以 500ms cubic-bezier(.3,1.45,.5,1) 弹簧滑到位，
 *    scale 1.06→1 + 扩散脉冲光圈 + 两圈水波涟漪 + 下方 tomato 短横滑动指示 + 一次小水花光点（3 枚）；
 *  - 切月：网格（#431 .u431-g）从 ±44dp 处 420ms 滑入淡入 + rotationY 约 8°→0 透视 + 日期格按行错峰淡入；
 *    月标题换月轻滚淡入；上/下月圆钮按压回弹 + 图标轻位移 + 扩散光圈；
 *  - 板体透明（本轮复审）：不再有磨砂填充 / 厚底 / 落影 / 冷调焦散水纹与内部玻璃光斑，
 *    板体只保留一道极淡墨线（定边界）与 1px 亮边，回顾页的淡蓝渐变背景从日历区域直接透出；
 *  - 有记录的日期格：淡蓝渐变填充（blue_soft → blue_tint，浅蓝到更浅蓝），叠一道缓慢横扫的高光；
 *  - 边框与文字全部取 @color token（选中块 tomato 描边 + ink 字，保证 4.5:1）；颜色无硬编码色值；
 *  - 手势左右轻扫（fling）与上/下月按钮均可切换月份；跨年由 java.time 计算；
 *  - 所有动画尊重 Motion.animationsEnabled（系统关闭动画时直接落位，静态显示）。
 */
public class GlassCalendarView extends LinearLayout {

    /** 选中日期回调 */
    public interface OnDaySelectedListener {
        void onDaySelected(LocalDate date);
    }

    /** 轻 3D 倾斜回调（拖动 / 切月时的纯视觉反馈）：xNorm / yNorm ∈ [-1,1]，dragging=false 表示松手回弹。 */
    public interface OnTiltListener {
        void onTilt(float xNorm, float yNorm, boolean dragging);
    }

    private static final int ROWS = 6;
    private static final int COLS = 7;
    /** #431 .u431-g 切换月滑入位移（px → dp） */
    private static final float SLIDE_DP = 44f;
    /** #431 .u431-g 切换月滑入时长 */
    private static final long SLIDE_MS = 420L;
    /** 切月透视 rotationY 初始角度（度） */
    private static final float SLIDE_TILT_DEG = 8f;
    /** #431 .u431-sel 弹簧移动时长 */
    private static final long SELECT_MS = 500L;
    private static final long PULSE_MS = 400L;
    /** 选中缩放 / 脉冲光圈 / 日期格入场 / 今天呼吸 */
    private static final long CELL_ENTER_MS = 320L;
    private static final long CELL_ROW_STAGGER_MS = 45L;
    private static final float CELL_ENTER_SCALE = 0.86f;
    private static final long TODAY_PULSE_MS = 2200L;
    private static final float CELL_HEIGHT_DP = 42f;
    private static final float CIRCLE_DP = 36f;
    private static final float WEEKDAY_HEIGHT_DP = 24f;
    private static final float HEADER_HEIGHT_DP = 44f;
    private static final float SELECT_BAR_OFFSET_DP = 17.4f;
    private static final float SELECT_BAR_WIDTH_DP = 14f;
    private static final float SELECT_BAR_HEIGHT_DP = 2.5f;
    private static final float CAUSTIC_ALPHA = 72f;
    private static final float CELL_CAUSTIC_RADIUS_DP = 18f;
    /** 选中日玻璃块圆角（dp）：与日期格的胶囊圆角分开定义 */
    private static final float SELECT_BLOCK_RADIUS_DP = 12f;
    /** 花园带高度（dp）：板体底部留给小动物行走与漂浮装饰的空间 */
    private static final float GARDEN_BAND_DP = 26f;
    /** 植物生长时长（ms）与摆动幅度（度）/ 周期（秒） */
    private static final long PLANT_GROW_MS = 900L;
    private static final float PLANT_SWAY_DEG = 5f;
    private static final float PLANT_SWAY_PERIOD_S = 3.2f;
    /** 植物最大高度（dp）：小苗 / 番茄园两种形态 */
    private static final float PLANT_SPROUT_H_DP = 10f;
    private static final float PLANT_GARDEN_H_DP = 8.5f;
    /** 漂浮装饰 / 行走小动物 / 飞舞小动物的数量 */
    private static final int FLOATERS = 5;
    private static final int WALKERS = 1;
    private static final int FLYERS = 1;
    /** 花园动画 ticker 周期（ms） */
    private static final long GARDEN_TICK_MS = 1000L;
    /** 浅色透明玻璃板（板体圆角 / 内边距 / 清澈水纹强度与平铺 / 落影留白） */
    private static final float PLATE_RADIUS_DP = 32f;
    private static final float PLATE_PAD_H_DP = 14f;
    private static final float PLATE_PAD_V_DP = 12f;
    /** 有记录日期格的淡蓝渐变扫光周期（ms，往返一次） */
    private static final long RECORD_SHEEN_MS = 9000L;
    /** 板体四周留白：给柔落影留出展开空间，避免被父容器裁出硬边 */
    private static final float PLATE_INSET_X_DP = 6f;
    private static final float PLATE_INSET_TOP_DP = 6f;
    private static final float PLATE_INSET_BOTTOM_DP = 10f;
    /** 选中日玻璃块抬升高度（dp） */
    private static final float SELECT_LIFT_DP = 4.2f;
    /** 板体厚度（dp）：玻璃板下缘露出的侧壁高度 */
    private static final float PLATE_THICKNESS_DP = 5.5f;
    /** 板体柔落影：叠层数量与单层基础透明度（多层偏移路径近似柔影，不用软件阴影层） */
    private static final int PLATE_SHADOW_LAYERS = 6;
    private static final float PLATE_SHADOW_ALPHA = 11f;
    /** 日期格厚度（dp）：格子下缘露出的侧壁高度 */
    private static final float CELL_THICKNESS_DP = 1.6f;
    /** 层间视差幅度（dp）：板体后退，标题 / 星期行 / 日期格依次前移 */
    private static final float PARALLAX_BOARD_DP = 5.2f;
    private static final float PARALLAX_HEADER_DP = 1.8f;
    private static final float PARALLAX_WEEKDAY_DP = 3.0f;
    private static final float PARALLAX_GRID_DP = 4.4f;

    /** 选中块位置模式：直接落位 / 弹簧滑动 + 反馈 / 直接落位 + 反馈（首次出现在当前月） */
    private static final int MODE_DIRECT = 0;
    private static final int MODE_SLIDE = 1;
    private static final int MODE_FEEDBACK = 2;

    private static final float[] SPLASH_DIR_X = { -1.0f, 0.15f, 1.0f };
    private static final float[] SPLASH_DIR_Y = { -0.55f, -1.0f, -0.25f };
    private static final float[] SPLASH_DIST_DP = { 11f, 13f, 10f };

    private final TextView monthTitle;
    private final NavGlassButton prevButton;
    private final NavGlassButton nextButton;
    private final SelectionBlockView selectionCircle;
    private final View pulseRing;
    private final View selectionBar;
    private final View pressRing;
    private final View[] splashDots = new View[3];
    private final LinearLayout grid;
    /** PLAN-19 §4：网格容器（按当月实际行数收高） */
    private final FrameLayout gridWrapper;
    private final DayCellView[][] cells = new DayCellView[ROWS][COLS];
    private final Set<String> recordDates = new HashSet<String>();
    private final String[] weekdays;
    private final GestureDetector gestureDetector;

    private final int colorInk;
    private final int colorTomatoText;
    private final int colorTomato;
    private final int colorTomatoSoft;
    private final int colorIndigo;
    /** 淡蓝渐变 token（本轮复审 §B2）：浅蓝 / 更浅蓝 */
    private final int colorBlueSoft;
    private final int colorBlueTint;
    /** 有记录日期格的边缘色：淡蓝掺一点 indigo，保持边界可辨又不回到冷紫 */
    private final int colorRecordEdge;
    private final int colorMutedInk;
    private final int colorStatText;
    private final int colorCard;
    private final int colorPaper;
    private final int colorOnPrimary;
    private final int colorGlassFill;
    private final int colorDeep;
    private final int colorDeep2;
    private final int colorOnDeepMuted;
    /** 玻璃板绘制（板体透明，只剩极淡墨线 + 1px 亮边） */
    private final Paint plateRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 板体落影与侧壁（填充样式） */
    private final Paint plateShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plateSidePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF plateRect = new RectF();
    private final Path platePath = new Path();
    /** 标题行 / 星期行（层间视差要用） */
    private View headerView;
    private View weekdayRowView;
    /** 倾角（归一化 -1~1）：驱动层间视差与阴影方向偏移 */
    private float tiltX;
    private float tiltY;
    /** 倾角归零动画 */
    private ValueAnimator tiltAnimator;

    /** 本轮改造 §B：花园层素材与状态（植物 / 小动物 / 漂浮装饰） */
    private final Drawable sproutDrawable;
    private final Drawable gardenDrawable;
    private final Drawable[] floaterDrawables = new Drawable[FLOATERS];
    private final Drawable[] walkerDrawables = new Drawable[WALKERS];
    private final Drawable[] flyerDrawables = new Drawable[FLYERS];
    private final float[] floaterX = new float[FLOATERS];
    private final float[] floaterSpeed = new float[FLOATERS];
    private final float[] floaterPhase = new float[FLOATERS];
    private final float[] floaterSize = new float[FLOATERS];
    private final float[] walkerPhase = new float[WALKERS];
    private final float[] walkerSpeed = new float[WALKERS];
    private final float[] flyerPhase = new float[FLYERS];
    private final float[] flyerSpeed = new float[FLYERS];
    private ValueAnimator gardenAnimator;
    private long gardenStartMs;
    private float gardenTimeSec;
    private boolean gardenPaused;
    private LinearGradient plateRimShader;
    private float plateRadiusPx;
    /** 有记录日期格的淡蓝扫光：当前相位与驱动它的 ticker */
    private float recordSheenPhase;
    private ValueAnimator sheenAnimator;
    /** PLAN-11 E2：各日期当日番茄数（yyyy-MM-dd -> n），由 ReviewFragment 传入展示 */
    private final Map<String, Integer> dayCounts = new HashMap<String, Integer>();
    private final Typeface nunitoBold;
    private final Typeface nunitoExtra;
    private final Typeface misansSemi;
    private View rippleRingA;
    private View rippleRingB;
    private OnTiltListener tiltListener;
    private float touchDownX;
    private float touchDownY;
    private boolean touchDragging;

    private final Runnable tiltRelease = new Runnable() {
        @Override
        public void run() {
            releaseTilt();
            if (tiltListener != null) tiltListener.onTilt(0f, 0f, false);
        }
    };

    private LocalDate today;
    private LocalDate selected;
    /** 当前显示月份的第一天（yyyy-MM-01） */
    private LocalDate viewMonth;
    private boolean initialized;
    private boolean swallowClick;
    private OnDaySelectedListener listener;

    /** 日期格入场只播一次 */
    private boolean entrancePlayed;
    /** 今天日期格（呼吸光环只重绘该格） */
    private DayCellView todayCell;
    private float todayBreathe = 0.5f;
    private ValueAnimator todayAnimator;

    public GlassCalendarView(Context context) {
        this(context, null);
    }

    public GlassCalendarView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        // PLAN-19 §4：板体自绘深色玻璃，内容留白；底部额外留出「花园带」供小动物行走与装饰
        setPadding(dpi(PLATE_PAD_H_DP), dpi(PLATE_PAD_V_DP), dpi(PLATE_PAD_H_DP),
                dpi(PLATE_PAD_V_DP + GARDEN_BAND_DP));
        colorInk = ContextCompat.getColor(context, R.color.ink);
        colorTomatoText = ContextCompat.getColor(context, R.color.tomato_text);
        colorTomato = ContextCompat.getColor(context, R.color.tomato);
        colorTomatoSoft = ContextCompat.getColor(context, R.color.tomato_soft);
        colorIndigo = ContextCompat.getColor(context, R.color.indigo);
        colorBlueSoft = ContextCompat.getColor(context, R.color.blue_soft);
        colorBlueTint = ContextCompat.getColor(context, R.color.blue_tint);
        colorRecordEdge = blend(colorBlueSoft, colorIndigo, 0.28f);
        colorMutedInk = ContextCompat.getColor(context, R.color.muted_ink);
        colorStatText = ContextCompat.getColor(context, R.color.stat_text);
        colorCard = ContextCompat.getColor(context, R.color.card);
        colorPaper = ContextCompat.getColor(context, R.color.paper);
        colorOnPrimary = ContextCompat.getColor(context, R.color.on_primary);
        colorGlassFill = ContextCompat.getColor(context, R.color.glass_fill);
        colorDeep = ContextCompat.getColor(context, R.color.deep);
        colorDeep2 = ContextCompat.getColor(context, R.color.deep_2);
        colorOnDeepMuted = ContextCompat.getColor(context, R.color.on_deep_muted);
        // PLAN-19 §4：亮边必须用描边样式（否则会以填充方式盖住整块板面）
        plateRimPaint.setStyle(Paint.Style.STROKE);
        plateRimPaint.setStrokeJoin(Paint.Join.ROUND);
        plateRimPaint.setStrokeCap(Paint.Cap.ROUND);
        // 本轮改造 §B：植物 / 小动物 / 漂浮装饰的矢量素材一次性装载并固定 bounds，
        // 运行期只做画布变换与透明度调整（不重建矢量路径，onDraw 不分配对象）
        sproutDrawable = loadVector(R.drawable.deco_sprout, PLANT_SPROUT_H_DP, 46f);
        gardenDrawable = loadVector(R.drawable.deco_tomato_garden, PLANT_GARDEN_H_DP, 47f);
        walkerDrawables[0] = loadVector(R.drawable.deco_paper_rabbit, 16f, 56f);
        flyerDrawables[0] = loadVectorSmall(R.drawable.deco_float_butterfly, 15f);
        floaterDrawables[0] = loadVectorSmall(R.drawable.deco_float_leaf, 11f);
        floaterDrawables[1] = loadVectorSmall(R.drawable.deco_float_bubble, 10f);
        floaterDrawables[2] = loadVectorSmall(R.drawable.deco_float_sparkle, 9f);
        floaterDrawables[3] = loadVectorSmall(R.drawable.deco_float_cloud, 13f);
        floaterDrawables[4] = loadVectorSmall(R.drawable.deco_float_paw, 9f);
        float[] floaterXs = { 0.16f, 0.38f, 0.60f, 0.78f, 0.90f };
        float[] floaterSpeeds = { 0.035f, 0.028f, 0.045f, 0.032f, 0.026f };
        float[] floaterPhases = { 0.05f, 0.42f, 0.68f, 0.24f, 0.86f };
        float[] floaterSizes = { 11f, 10f, 9f, 13f, 9f };
        for (int i = 0; i < FLOATERS; i++) {
            floaterX[i] = floaterXs[i];
            floaterSpeed[i] = floaterSpeeds[i];
            floaterPhase[i] = floaterPhases[i];
            floaterSize[i] = floaterSizes[i];
        }
        walkerPhase[0] = 0.18f;
        walkerSpeed[0] = 0.045f;
        flyerPhase[0] = 0.32f;
        flyerSpeed[0] = 0.062f;
        Typeface nb = ResourcesCompat.getFont(context, R.font.nunito_bold);
        Typeface ne = ResourcesCompat.getFont(context, R.font.nunito_extrabold);
        Typeface ms = ResourcesCompat.getFont(context, R.font.misans_semibold);
        nunitoBold = nb != null ? nb : Typeface.DEFAULT_BOLD;
        nunitoExtra = ne != null ? ne : Typeface.DEFAULT_BOLD;
        misansSemi = ms != null ? ms : Typeface.DEFAULT_BOLD;
        weekdays = context.getString(R.string.calendar_weekdays).split(",");
        today = LocalDate.now();
        selected = today;
        viewMonth = today.withDayOfMonth(1);

        // ---- 月标题 + 上/下月 3D 玻璃圆钮（#431 .u431-hd） ----
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setLayoutParams(new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(HEADER_HEIGHT_DP)));

        monthTitle = new TextView(context);
        // 本轮 §B：标题相对日期数字后退——字号收小一档并改用次级墨色（对比度仍 >= 4.5）
        monthTitle.setTextColor(colorMutedInk);
        monthTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        monthTitle.setTypeface(nunitoExtra);
        monthTitle.setFontFeatureSettings("tnum");
        monthTitle.setLetterSpacing(-0.02f);
        monthTitle.setPadding(dpi(8f), 0, 0, 0);
        monthTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(monthTitle);

        prevButton = makeNavButton(context, R.string.calendar_prev_month, 180f);
        header.addView(prevButton);
        nextButton = makeNavButton(context, R.string.calendar_next_month, 0f);
        header.addView(nextButton);
        addView(header);
        headerView = header;

        // ---- 星期行（#431 .u431-wk） ----
        LinearLayout weekdayRow = new LinearLayout(context);
        weekdayRow.setOrientation(HORIZONTAL);
        weekdayRow.setLayoutParams(new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(WEEKDAY_HEIGHT_DP)));
        weekdayRow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        for (int i = 0; i < COLS; i++) {
            TextView tv = new TextView(context);
            tv.setText(i < weekdays.length ? weekdays[i].trim() : "");
            tv.setTextColor(colorMutedInk);
            // 本轮 §B：星期行同样后退——字号收小一档，色相不变（对比度保持 >= 4.5）
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setGravity(Gravity.CENTER);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            weekdayRow.addView(tv);
        }
        addView(weekdayRow);
        weekdayRowView = weekdayRow;

        // ---- 网格容器（#431 .u431-gw：overflow hidden） ----
        gridWrapper = new FrameLayout(context);
        gridWrapper.setClipChildren(true);
        gridWrapper.setLayoutParams(new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(CELL_HEIGHT_DP * ROWS)));

        // 选中玻璃块（#431 .u431-sel）：位于日期格下层，由 translation 弹簧滑动
        selectionCircle = new SelectionBlockView(context);
        selectionCircle.setLayoutParams(new FrameLayout.LayoutParams(dpi(CIRCLE_DP), dpi(CIRCLE_DP)));
        selectionCircle.setScaleX(0f);
        selectionCircle.setScaleY(0f);
        selectionCircle.setAlpha(0f);
        gridWrapper.addView(selectionCircle);

        // 选中脉冲光圈：扩散放大 + 淡出一次，位于日期格下层
        pulseRing = new View(context);
        GradientDrawable pulseBg = new GradientDrawable();
        pulseBg.setShape(GradientDrawable.OVAL);
        pulseBg.setColor(Color.TRANSPARENT);
        pulseBg.setStroke(Math.max(1, dpi(1.5f)), colorTomato);
        pulseRing.setBackground(pulseBg);
        pulseRing.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        pulseRing.setLayoutParams(new FrameLayout.LayoutParams(dpi(CIRCLE_DP), dpi(CIRCLE_DP)));
        pulseRing.setAlpha(0f);
        pulseRing.setScaleX(0.86f);
        pulseRing.setScaleY(0.86f);
        gridWrapper.addView(pulseRing);

        // 点选日期的两圈扩散水波涟漪（位于日期格下层，尊重动画开关）
        rippleRingA = makeRippleRing(context);
        rippleRingB = makeRippleRing(context);
        gridWrapper.addView(rippleRingA);
        gridWrapper.addView(rippleRingB);

        grid = new LinearLayout(context);
        grid.setOrientation(VERTICAL);
        grid.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        grid.setCameraDistance(8000f * getResources().getDisplayMetrics().density);
        for (int r = 0; r < ROWS; r++) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(HORIZONTAL);
            row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    dpi(CELL_HEIGHT_DP)));
            for (int c = 0; c < COLS; c++) {
                final DayCellView cell = new DayCellView(context);
                // 淡蓝扫光按列错开相位，让高光在「有记录」的一行里连成一道横波
                cell.sheenPhaseOffset = c * 0.09f;
                cell.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
                cell.setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (swallowClick || cell.date == null) return;
                        if (!cell.date.equals(selected)) pick(cell.date);
                    }
                });
                cells[r][c] = cell;
                row.addView(cell);
            }
            grid.addView(row);
        }
        gridWrapper.addView(grid);

        // 选中日下方 tomato 短横滑动指示（位于日期格之上，不拦截触摸）
        selectionBar = new View(context);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setShape(GradientDrawable.RECTANGLE);
        barBg.setCornerRadius(dp(SELECT_BAR_HEIGHT_DP) / 2f);
        barBg.setColor(colorTomato);
        selectionBar.setBackground(barBg);
        selectionBar.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        selectionBar.setLayoutParams(new FrameLayout.LayoutParams(
                dpi(SELECT_BAR_WIDTH_DP), Math.max(1, dpi(SELECT_BAR_HEIGHT_DP))));
        selectionBar.setAlpha(0f);
        gridWrapper.addView(selectionBar);

        // 日期格按压缩放的小水波光圈（位于日期格之上，不拦截触摸）
        pressRing = new View(context);
        GradientDrawable pressBg = new GradientDrawable();
        pressBg.setShape(GradientDrawable.OVAL);
        pressBg.setColor(Color.TRANSPARENT);
        pressBg.setStroke(Math.max(1, dpi(1.4f)), withAlpha(colorInk, 176));
        pressRing.setBackground(pressBg);
        pressRing.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        pressRing.setLayoutParams(new FrameLayout.LayoutParams(dpi(40f), dpi(40f)));
        pressRing.setAlpha(0f);
        pressRing.setScaleX(0.42f);
        pressRing.setScaleY(0.42f);
        gridWrapper.addView(pressRing);

        // 选中日小水花光点（3 枚，一次扩散淡出）
        for (int i = 0; i < splashDots.length; i++) {
            View dot = new View(context);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(colorTomato);
            dot.setBackground(dotBg);
            dot.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            dot.setLayoutParams(new FrameLayout.LayoutParams(dpi(6f), dpi(6f)));
            dot.setAlpha(0f);
            splashDots[i] = dot;
            gridWrapper.addView(dot);
        }
        addView(gridWrapper);

        prevButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                shiftMonth(-1);
            }
        });
        nextButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                shiftMonth(1);
            }
        });

        // 手势切换月份：水平轻扫（fling）
        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (e1 == null || e2 == null) return false;
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(velocityX) > Math.abs(velocityY)
                        && Math.abs(velocityX) > dp(320f)
                        && Math.abs(dx) > Math.abs(dy)) {
                    swallowClick = true;
                    shiftMonth(velocityX < 0 ? 1 : -1);
                    return true;
                }
                return false;
            }
        });
    }

    private NavGlassButton makeNavButton(Context context, int descRes, float rotationDeg) {
        return new NavGlassButton(context, descRes, rotationDeg);
    }

    // ---------------- 绘制：透明板体亮边（位于子视图下层） ----------------

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        buildPlateShaders(w, h);
    }

    /** 网格底绘：透明板体亮边（板体不再铺底，回顾页背景直接透出） */
    @Override
    protected void dispatchDraw(Canvas canvas) {
        // 本轮 §B：板体层相对内容层后退（倾角拖动时形成层间视差）
        int save = canvas.save();
        canvas.translate(-dp(PARALLAX_BOARD_DP) * tiltX, -dp(PARALLAX_BOARD_DP * 0.55f) * tiltY);
        drawPlate(canvas);
        // 本轮改造 §B：花园层（植物由日期格自己绘制；这里画小动物与漂浮装饰）
        drawGarden(canvas);
        canvas.restoreToCount(save);
        super.dispatchDraw(canvas);
    }

    /**
     * 本轮 §B：层间视差。板体在 dispatchDraw 里向后退，标题 / 星期行 / 日期格按系数依次前移，
     * 倾角拖动时各层之间出现可见错位（板与内容分层，而不是整块一起转）。
     */
    private void applyParallax() {
        float gridX = dp(PARALLAX_GRID_DP) * tiltX;
        float gridY = dp(PARALLAX_GRID_DP * 0.55f) * tiltY;
        if (gridWrapper != null) {
            gridWrapper.setTranslationX(gridX);
            gridWrapper.setTranslationY(gridY);
        }
        if (weekdayRowView != null) {
            weekdayRowView.setTranslationX(gridX * PARALLAX_WEEKDAY_DP / PARALLAX_GRID_DP);
            weekdayRowView.setTranslationY(gridY * PARALLAX_WEEKDAY_DP / PARALLAX_GRID_DP);
        }
        if (headerView != null) {
            headerView.setTranslationX(gridX * PARALLAX_HEADER_DP / PARALLAX_GRID_DP);
            headerView.setTranslationY(gridY * PARALLAX_HEADER_DP / PARALLAX_GRID_DP);
        }
    }

    /** 记录倾角：驱动层间视差与阴影方向偏移。 */
    private void setTilt(float x, float y) {
        float nx = clamp(x, -1f, 1f);
        float ny = clamp(y, -1f, 1f);
        if (Math.abs(nx - tiltX) < 0.002f && Math.abs(ny - tiltY) < 0.002f) return;
        tiltX = nx;
        tiltY = ny;
        applyParallax();
        invalidate();
    }

    /** 松手 / 切月结束后把倾角平滑归零（层间视差随之复位）。 */
    private void releaseTilt() {
        if (tiltAnimator != null) {
            tiltAnimator.removeAllUpdateListeners();
            tiltAnimator.cancel();
            tiltAnimator = null;
        }
        if (tiltX == 0f && tiltY == 0f) return;
        final float fromX = tiltX;
        final float fromY = tiltY;
        tiltAnimator = ValueAnimator.ofFloat(0f, 1f);
        tiltAnimator.setDuration(220L);
        tiltAnimator.setInterpolator(new DecelerateInterpolator());
        tiltAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float k = 1f - (Float) animation.getAnimatedValue();
                tiltX = fromX * k;
                tiltY = fromY * k;
                applyParallax();
                invalidate();
            }
        });
        tiltAnimator.start();
    }

    /**
     * 有机玻璃板路径：四角半径不等 + 四边中段轻微外鼓，避免死板的机械圆角矩形。
     * 外鼓量控制在板体留白内（PLATE_INSET_*），不会被父容器裁出硬边。
     */
    private void buildOrganicPlatePath() {
        float l = plateRect.left;
        float t = plateRect.top;
        float r = plateRect.right;
        float b = plateRect.bottom;
        float r1 = plateRadiusPx;
        float r2 = plateRadiusPx * 0.82f;
        float r3 = plateRadiusPx * 1.04f;
        float r4 = plateRadiusPx * 0.90f;
        float bulge = dp(3.2f);
        platePath.reset();
        platePath.moveTo(l + r1, t);
        platePath.quadTo((l + r) / 2f, t - bulge, r - r2, t);
        platePath.quadTo(r, t, r, t + r2);
        platePath.quadTo(r + bulge, (t + b) / 2f, r, b - r3);
        platePath.quadTo(r, b, r - r3, b);
        platePath.quadTo((l + r) / 2f, b + bulge, l + r4, b);
        platePath.quadTo(l, b, l, b - r4);
        platePath.quadTo(l - bulge, (t + b) / 2f, l, t + r1);
        platePath.quadTo(l, t, l + r1, t);
        platePath.close();
    }

    /**
     * 玻璃板：本轮 §B 补回立体感——板体仍是透明底（回顾页的淡蓝渐变背景从日历区域直接透出），
     * 但补上三样东西：
     *   ① 柔落影：多层偏移路径叠出渐变边缘，板体像悬浮在页面背景之上（光源固定在左上，倾角变化时影子方向跟着偏）；
     *   ② 厚度侧壁：板体下缘露出的一条半透明墨色带，读出玻璃板的厚度；
     *   ③ 顶面边界：极淡墨线（定边界）+ 1px 亮边。
     * 落影与侧壁都裁剪在板体轮廓之外，板体内部不压暗日期数字。
     */
    private void drawPlate(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0 || plateRimShader == null) return;
        float thickness = dp(PLATE_THICKNESS_DP);
        // 光源固定在左上：倾角越大，板体偏离光源越多，影子偏移与变长
        float shadowDx = dp(1.2f) + tiltX * dp(3.4f);
        float shadowDy = dp(2.8f) + tiltY * dp(2.2f);

        int save = canvas.save();
        // 只保留板体轮廓之外的区域：落影与侧壁都画在板体外沿，不压到内容
        canvas.clipOutPath(platePath);
        // 柔落影：多层偏移叠加，越靠近板体越实
        plateShadowPaint.setStyle(Paint.Style.FILL);
        for (int i = PLATE_SHADOW_LAYERS - 1; i >= 0; i--) {
            float k = (i + 1f) / PLATE_SHADOW_LAYERS;
            plateShadowPaint.setColor(withAlpha(colorInk, (int) (PLATE_SHADOW_ALPHA * (1.2f - k * 0.8f))));
            canvas.save();
            canvas.translate(shadowDx * k, shadowDy * k);
            canvas.drawPath(platePath, plateShadowPaint);
            canvas.restore();
        }
        // 厚度侧壁：板体下缘露出的一条厚度带
        plateSidePaint.setStyle(Paint.Style.FILL);
        plateSidePaint.setColor(withAlpha(colorInk, 30));
        canvas.save();
        canvas.translate(0f, thickness);
        canvas.drawPath(platePath, plateSidePaint);
        canvas.restore();
        canvas.restoreToCount(save);

        // 顶面：极淡墨线（定边界）+ 1px 亮边
        plateRimPaint.setShader(null);
        plateRimPaint.setColor(withAlpha(colorInk, 26));
        plateRimPaint.setStrokeWidth(dp(1.8f));
        canvas.drawPath(platePath, plateRimPaint);
        plateRimPaint.setShader(plateRimShader);
        plateRimPaint.setStrokeWidth(dp(1f));
        plateRimPaint.setAlpha(255);
        canvas.drawPath(platePath, plateRimPaint);
        plateRimPaint.setShader(null);
    }

    /** 板体亮边 shader 重建（仅尺寸变化时）。 */
    private void buildPlateShaders(int w, int h) {
        plateRadiusPx = dp(PLATE_RADIUS_DP);
        float insetX = dp(PLATE_INSET_X_DP);
        float insetTop = dp(PLATE_INSET_TOP_DP);
        float insetBottom = dp(PLATE_INSET_BOTTOM_DP);
        plateRect.set(insetX, insetTop, w - insetX, h - insetBottom);
        buildOrganicPlatePath();
        // 亮边：左上最亮 → 右下柔
        plateRimShader = new LinearGradient(plateRect.left, plateRect.top, plateRect.right, plateRect.bottom,
                new int[]{ withAlpha(colorOnPrimary, 255), withAlpha(colorOnPrimary, 148), withAlpha(colorOnPrimary, 214) },
                new float[]{ 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
    }

    private View makeRippleRing(Context context) {
        View ring = new View(context);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.TRANSPARENT);
        bg.setStroke(Math.max(1, dpi(1.4f)), withAlpha(colorInk, 150));
        ring.setBackground(bg);
        ring.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        ring.setLayoutParams(new FrameLayout.LayoutParams(dpi(44f), dpi(44f)));
        ring.setAlpha(0f);
        ring.setScaleX(0.55f);
        ring.setScaleY(0.55f);
        return ring;
    }

    // ---------------- 本轮改造 §B：花园层（植物 / 小动物 / 漂浮装饰） ----------------

    /**
     * 装载 108×72 视口的插画：按内容高度换算等比 bounds。
     * contentUnits 是内容在视口内的实际高度（用于把 bounds 尺寸与内容尺寸对应起来）。
     */
    private Drawable loadVector(int resId, float contentHeightDp, float contentUnits) {
        Drawable d = ContextCompat.getDrawable(getContext(), resId);
        if (d == null) return null;
        float unit = contentHeightDp / Math.max(1f, contentUnits);
        d.setBounds(0, 0, dpi(108f * unit), dpi(72f * unit));
        return d;
    }

    /** 装载 24×24 视口的小装饰：bounds 直接取目标边长（内容基本铺满视口）。 */
    private Drawable loadVectorSmall(int resId, float sizeDp) {
        Drawable d = ContextCompat.getDrawable(getContext(), resId);
        if (d == null) return null;
        int px = dpi(sizeDp);
        d.setBounds(0, 0, px, px);
        return d;
    }

    /** 往返三角波（0→1→0）：小动物折返轨迹，与帧率无关。 */
    private static float triangle(float t) {
        float m = t % 2f;
        if (m < 0f) m += 2f;
        return m <= 1f ? m : 2f - m;
    }

    /**
     * 花园层绘制：小动物行走 / 弧线飞舞 + 缓慢上浮的叶片 / 气泡 / 星屑。
     * 全部裁剪在有机板路径内，并位于日期格之下（不遮挡日期数字与记录数字）。
     */
    private void drawGarden(Canvas canvas) {
        if (platePath.isEmpty()) return;
        int save = canvas.save();
        canvas.clipPath(platePath);
        drawFloaters(canvas);
        drawWalkers(canvas);
        drawFlyers(canvas);
        canvas.restoreToCount(save);
    }

    /** 漂浮装饰：叶片 / 气泡 / 星屑缓慢上浮并淡出，带轻微横向视差。 */
    private void drawFloaters(Canvas canvas) {
        float top = plateRect.top + plateRect.height() * 0.16f;
        float bottom = plateRect.bottom - dp(4f);
        float span = Math.max(1f, bottom - top);
        for (int i = 0; i < FLOATERS; i++) {
            Drawable d = floaterDrawables[i];
            if (d == null) continue;
            float t = (gardenTimeSec * floaterSpeed[i] + floaterPhase[i]) % 1f;
            if (t < 0f) t += 1f;
            float y = bottom - t * span;
            float x = plateRect.left + floaterX[i] * plateRect.width()
                    + (float) Math.sin(gardenTimeSec * 0.45f + floaterPhase[i] * 6.28f) * dp(2.4f);
            // 两端隐去、中段最清晰
            float fade = (float) Math.sin(Math.PI * t);
            d.setAlpha(Math.max(0, Math.min(255, Math.round(62f + 96f * fade))));
            float half = floaterSize[i] * getResources().getDisplayMetrics().density / 2f;
            canvas.save();
            canvas.translate(x - half, y - half);
            canvas.rotate((float) Math.sin(gardenTimeSec * 0.6f + floaterPhase[i] * 5f) * 12f);
            d.draw(canvas);
            canvas.restore();
        }
    }

    /** 小动物行走：纸兔沿板体底部的花园带缓慢走过，到边后折返（每隔一段时间换位）。 */
    private void drawWalkers(Canvas canvas) {
        for (int i = 0; i < WALKERS; i++) {
            Drawable d = walkerDrawables[i];
            if (d == null) continue;
            float t = gardenTimeSec * walkerSpeed[i] + walkerPhase[i];
            float x = plateRect.left + triangle(t) * plateRect.width();
            float dir = (t % 2f) <= 1f ? 1f : -1f;
            float bob = (float) Math.sin(gardenTimeSec * 2.4f + i * 1.3f) * dp(0.9f);
            float unit = d.getBounds().width() / 108f;
            canvas.save();
            canvas.translate(x, plateRect.bottom - dp(2.5f) + bob);
            if (dir < 0f) canvas.scale(-1f, 1f);
            canvas.translate(-36f * unit, -66f * unit);
            d.draw(canvas);
            canvas.restore();
        }
    }

    /** 小动物飞舞：蝴蝶沿弧线缓慢飞行并轻微上下浮动，到边后折返（朝向随之翻转）。 */
    private void drawFlyers(Canvas canvas) {
        for (int i = 0; i < FLYERS; i++) {
            Drawable d = flyerDrawables[i];
            if (d == null) continue;
            float t = gardenTimeSec * flyerSpeed[i] + flyerPhase[i];
            float xNorm = triangle(t);
            float dir = (t % 2f) <= 1f ? 1f : -1f;
            float x = plateRect.left + xNorm * plateRect.width();
            float baseY = plateRect.bottom - plateRect.height() * 0.20f;
            float arc = (float) Math.sin(Math.PI * xNorm);
            float y = baseY - arc * plateRect.height() * 0.15f
                    + (float) Math.sin(gardenTimeSec * 2.6f + i * 1.7f) * dp(2.2f);
            float size = d.getBounds().width();
            canvas.save();
            canvas.translate(x - size / 2f, y - size / 2f);
            canvas.scale(dir, 1f, size / 2f, size / 2f);
            d.draw(canvas);
            canvas.restore();
        }
    }

    /**
     * 花园动画 ticker：统一驱动植物生长 / 摆动、小动物移动与漂浮装饰上浮。
     * 系统关闭动画时（Motion.animationsEnabled）不启动 ticker，全部静态落位。
     */
    private void startGarden() {
        if (gardenAnimator != null) return;
        if (!Motion.animationsEnabled(getContext())) return;
        if (gardenStartMs == 0L) gardenStartMs = SystemClock.uptimeMillis();
        gardenAnimator = ValueAnimator.ofFloat(0f, 1f);
        gardenAnimator.setDuration(GARDEN_TICK_MS);
        gardenAnimator.setRepeatCount(ValueAnimator.INFINITE);
        gardenAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                gardenTimeSec = (SystemClock.uptimeMillis() - gardenStartMs) / 1000f;
                tickGarden();
            }
        });
        gardenAnimator.start();
    }

    private void stopGarden() {
        if (gardenAnimator == null) return;
        gardenAnimator.cancel();
        gardenAnimator = null;
    }

    /** 每帧推进：植物生长 / 摆动（动物与漂浮装饰的位置直接由时间推导）。 */
    private void tickGarden() {
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                DayCellView cell = cells[r][c];
                if (cell != null) cell.tickPlant(gardenTimeSec, true);
            }
        }
        invalidate();
    }

    /** 页面滚动时暂停 / 恢复花园动画（降频），可见性变化同样走这里。 */
    public void setAnimationsPaused(boolean paused) {
        if (gardenPaused == paused) return;
        gardenPaused = paused;
        updateGardenVisibility();
    }

    /** 只有「已挂载 + 可见 + 未暂停 + 系统允许动画」时才跑花园 ticker。 */
    private void updateGardenVisibility() {
        boolean visible = isAttachedToWindow() && getWindowVisibility() == VISIBLE
                && getVisibility() == VISIBLE && isShown() && !gardenPaused;
        if (visible) {
            startGarden();
            startSheen();
        } else {
            stopGarden();
            stopSheen();
        }
    }

    /**
     * 有记录日期格的淡蓝扫光 ticker（9s 往返一次）：只推进相位并刷新「有记录」的日期格，
     * 不整页重绘；系统关闭动画时不启动，格子停在相位 0 的静态渐变上。
     */
    private void startSheen() {
        if (sheenAnimator != null) return;
        if (!Motion.animationsEnabled(getContext())) return;
        sheenAnimator = ValueAnimator.ofFloat(0f, 1f);
        sheenAnimator.setDuration(RECORD_SHEEN_MS);
        sheenAnimator.setRepeatMode(ValueAnimator.REVERSE);
        sheenAnimator.setRepeatCount(ValueAnimator.INFINITE);
        sheenAnimator.setInterpolator(new LinearInterpolator());
        sheenAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                recordSheenPhase = (Float) animation.getAnimatedValue();
                invalidateRecordCells();
            }
        });
        sheenAnimator.start();
    }

    private void stopSheen() {
        if (sheenAnimator == null) return;
        sheenAnimator.cancel();
        sheenAnimator = null;
    }

    /** 只刷新「有记录」的日期格（扫光只出现在这些格子里）。 */
    private void invalidateRecordCells() {
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                DayCellView cell = cells[r][c];
                if (cell != null && cell.recordFlag) cell.invalidate();
            }
        }
    }

    /** 相位归一到 [0, 1)：各列按列号错开，扫光在有记录的一行里连成一道横波。 */
    private static float wrap01(float value) {
        float m = value % 1f;
        return m < 0f ? m + 1f : m;
    }

    // ---------------- 生命周期 / 可见性 / ticker ----------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startTodayPulse();
        updateGardenVisibility();
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelTodayPulse();
        removeCallbacks(tiltRelease);
        stopGarden();
        stopSheen();
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                cells[r][c].animate().cancel();
            }
        }
        prevButton.cancelAnimators();
        nextButton.cancelAnimators();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateGardenVisibility();
        if (visibility == VISIBLE) {
            if (isAttachedToWindow()) startTodayPulse();
        } else {
            cancelTodayPulse();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updateGardenVisibility();
        if (visibility == VISIBLE) {
            if (isAttachedToWindow()) startTodayPulse();
        } else {
            cancelTodayPulse();
        }
    }

    /** 今天圆点呼吸光环（2.2s 往返）；系统关闭动画时固定在中点静止显示 */
    private void startTodayPulse() {
        cancelTodayPulse();
        if (!Motion.animationsEnabled(getContext())) {
            todayBreathe = 0.5f;
            if (todayCell != null) todayCell.invalidate();
            return;
        }
        todayAnimator = ValueAnimator.ofFloat(0f, 1f);
        todayAnimator.setDuration(TODAY_PULSE_MS);
        todayAnimator.setRepeatMode(ValueAnimator.REVERSE);
        todayAnimator.setRepeatCount(ValueAnimator.INFINITE);
        todayAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        todayAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                todayBreathe = (Float) animation.getAnimatedValue();
                if (todayCell != null) todayCell.invalidate();
            }
        });
        todayAnimator.start();
    }

    private void cancelTodayPulse() {
        if (todayAnimator != null) {
            todayAnimator.cancel();
            todayAnimator = null;
        }
    }

    // ---------------- 公开 API ----------------

    /** 设置选中日期回调 */
    public void setOnDaySelectedListener(OnDaySelectedListener listener) {
        this.listener = listener;
    }

    /** 轻 3D 倾斜监听（拖动 / 切月时由页面给外部面板做纯视觉倾斜）。 */
    public void setOnTiltListener(OnTiltListener listener) {
        this.tiltListener = listener;
    }

    /** 当前选中日期 */
    public LocalDate getSelectedDate() {
        return selected;
    }

    /**
     * 刷新数据：有记录的日期集合 + 今天（yyyy-MM-dd，缺失或非法时兜底系统当天）。
     * 首次调用默认选中今天并显示今天所在月份；后续刷新保留用户当前选中与浏览月份。
     */
    public void setRecords(List<RecordRow> rows, String todayIso) {
        LocalDate parsedToday = parseDate(todayIso);
        if (parsedToday != null) {
            today = parsedToday;
        }
        recordDates.clear();
        if (rows != null) {
            for (RecordRow row : rows) {
                if (row != null && row.date != null && !row.date.isEmpty()) {
                    recordDates.add(row.date);
                }
            }
        }
        if (!initialized) {
            initialized = true;
            selected = today;
            viewMonth = today.withDayOfMonth(1);
        } else if (selected == null) {
            selected = today;
        }
        render(0);
    }

    /** PLAN-11 E2：传入各日期当日番茄数（yyyy-MM-dd -> n）用于日期格小号数字展示；不改任何统计计算。 */
    public void setDayCounts(Map<String, Integer> counts) {
        dayCounts.clear();
        if (counts != null) {
            for (Map.Entry<String, Integer> e : counts.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && e.getValue() > 0) {
                    dayCounts.put(e.getKey(), e.getValue());
                }
            }
        }
        if (initialized) {
            render(0);
        }
    }

    private static LocalDate parseDate(String iso) {
        if (iso == null || iso.trim().isEmpty()) return null;
        try {
            return LocalDate.parse(iso.trim());
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------- 触摸 / 布局 ----------------

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            swallowClick = false;
            touchDownX = ev.getX();
            touchDownY = ev.getY();
            touchDragging = false;
        }
        gestureDetector.onTouchEvent(ev);
        if (tiltListener != null && Motion.animationsEnabled(getContext())) {
            if (action == MotionEvent.ACTION_MOVE) {
                float x = ev.getX();
                float y = ev.getY();
                float halfW = Math.max(1f, getWidth() / 2f);
                float halfH = Math.max(1f, getHeight() / 2f);
                boolean moved = Math.abs(x - touchDownX) > dp(4f) || Math.abs(y - touchDownY) > dp(4f);
                if (moved && x >= 0f && x <= getWidth() && y >= 0f && y <= getHeight()) {
                    touchDragging = true;
                    float nx = clamp((x - halfW) / halfW, -1f, 1f);
                    float ny = clamp((y - halfH) / halfH, -1f, 1f);
                    // 本轮 §B：倾角同时驱动日历自身的层间视差与阴影方向
                    setTilt(nx, ny);
                    tiltListener.onTilt(nx, ny, true);
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (touchDragging) {
                    touchDragging = false;
                    releaseTilt();
                    tiltListener.onTilt(0f, 0f, false);
                }
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (initialized && grid.getWidth() > 0) {
            positionSelection(MODE_DIRECT);
        }
    }

    /** 重绘当前月份网格；direction > 0 下月滑入（从右），< 0 上月滑入（从左），0 不动画 */
    private void render(int direction) {
        if (viewMonth == null) viewMonth = today.withDayOfMonth(1);
        int year = viewMonth.getYear();
        int month = viewMonth.getMonthValue();
        int offset = viewMonth.getDayOfWeek().getValue() % 7; // 周日 = 0
        int length = viewMonth.lengthOfMonth();
        todayCell = null;
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                int day = r * COLS + c - offset + 1;
                DayCellView cell = cells[r][c];
                if (day < 1 || day > length) {
                    cell.bindEmpty();
                    continue;
                }
                LocalDate date = LocalDate.of(year, month, day);
                boolean isToday = date.equals(today);
                String iso = date.toString();
                Integer countObj = dayCounts.get(iso);
                int dayCount = countObj == null ? 0 : countObj.intValue();
                cell.bind(date, isToday, recordDates.contains(iso), date.equals(selected), dayCount);
                if (isToday) todayCell = cell;
            }
        }
        // PLAN-19 §4：只显示当月实际占用的行（末行留白会显得板面空洞）
        int rowsUsed = Math.min(ROWS, (offset + length + COLS - 1) / COLS);
        for (int r = 0; r < ROWS; r++) {
            View row = grid.getChildAt(r);
            if (row == null) continue;
            boolean visible = r < rowsUsed;
            if (row.getVisibility() != (visible ? View.VISIBLE : View.GONE)) {
                row.setVisibility(visible ? View.VISIBLE : View.GONE);
            }
        }
        ViewGroup.LayoutParams wrapperParams = gridWrapper.getLayoutParams();
        int wantedHeight = dpi(CELL_HEIGHT_DP * rowsUsed);
        if (wrapperParams != null && wrapperParams.height != wantedHeight) {
            wrapperParams.height = wantedHeight;
            gridWrapper.setLayoutParams(wrapperParams);
        }
        setMonthTitle(year, month, direction);
        updateNavState();
        if (!entrancePlayed) {
            entrancePlayed = true;
            if (Motion.animationsEnabled(getContext())) {
                playCellsEntrance();
            } else {
                resetCellsTransform();
            }
        }
        playGridSlide(direction);
        if (direction != 0) {
            playMonthCellsStagger();
        }
        positionSelection(MODE_DIRECT);
        if (todayCell != null) todayCell.invalidate();
    }

    /** 月标题换月轻滚淡入（direction != 0 且文本变化时）。 */
    private void setMonthTitle(int year, int month, int direction) {
        String next = getContext().getString(R.string.calendar_month_fmt, year, month);
        String prev = monthTitle.getText() == null ? "" : monthTitle.getText().toString();
        monthTitle.setText(next);
        monthTitle.animate().cancel();
        if (direction != 0 && !next.equals(prev) && Motion.animationsEnabled(getContext())) {
            monthTitle.setAlpha(0f);
            monthTitle.setTranslationY(dp(5f));
            monthTitle.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(260L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        } else {
            monthTitle.setAlpha(1f);
            monthTitle.setTranslationY(0f);
        }
    }

    /** 日期格入场：按行错峰（每行 +45ms）0.86→1 缩放 + 淡入（仅一次） */
    private void playCellsEntrance() {
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                DayCellView cell = cells[r][c];
                cell.animate().cancel();
                cell.setAlpha(0f);
                cell.setScaleX(CELL_ENTER_SCALE);
                cell.setScaleY(CELL_ENTER_SCALE);
                cell.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(CELL_ENTER_MS)
                        .setStartDelay(r * CELL_ROW_STAGGER_MS)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            }
        }
    }

    /** 切月日期格错峰淡入（按行 +14ms，轻上浮 3dp）。 */
    private void playMonthCellsStagger() {
        if (!Motion.animationsEnabled(getContext())) {
            resetCellsTransform();
            return;
        }
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                DayCellView cell = cells[r][c];
                cell.animate().cancel();
                cell.setAlpha(0f);
                cell.setTranslationY(dp(3f));
                cell.setScaleX(1f);
                cell.setScaleY(1f);
                cell.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(240L)
                        .setStartDelay(r * 14L)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            }
        }
    }

    private void resetCellsTransform() {
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                DayCellView cell = cells[r][c];
                cell.animate().cancel();
                cell.setAlpha(1f);
                cell.setTranslationY(0f);
                cell.setScaleX(1f);
                cell.setScaleY(1f);
            }
        }
    }

    private void updateNavState() {
        boolean canNext = YearMonth.from(viewMonth).isBefore(YearMonth.from(today));
        nextButton.setEnabled(canNext);
        nextButton.setAlpha(canNext ? 1f : 0.25f);
        prevButton.setEnabled(true);
        prevButton.setAlpha(1f);
    }

    /** #431 .u431-g.is-l / .is-r：translateX(±44dp) + opacity 0 → 0 / 1，420ms cubic-bezier(.25,1,.4,1)；
     *  附带 rotationY 约 8°→0 的轻微 3D 透视。 */
    private void playGridSlide(int direction) {
        grid.animate().cancel();
        if (direction != 0 && Motion.animationsEnabled(getContext())) {
            grid.setCameraDistance(8000f * getResources().getDisplayMetrics().density);
            grid.setTranslationX(dp(SLIDE_DP) * direction);
            grid.setRotationY(direction > 0 ? -SLIDE_TILT_DEG : SLIDE_TILT_DEG);
            grid.setAlpha(0f);
            grid.animate()
                    .translationX(0f)
                    .rotationY(0f)
                    .alpha(1f)
                    .setDuration(SLIDE_MS)
                    .setInterpolator(new PathInterpolator(0.25f, 1f, 0.4f, 1f))
                    .start();
        } else {
            grid.setTranslationX(0f);
            grid.setRotationY(0f);
            grid.setAlpha(1f);
        }
    }

    /**
     * 把选中玻璃块 / 短横移到到位：
     *  - MODE_DIRECT：直接落位（布局 / 刷新时，不播动效）；
     *  - MODE_SLIDE：500ms cubic-bezier(.3,1.45,.5,1) 弹簧滑动 + scale 1.06→1 + 脉冲光圈 + 涟漪 + 小水花；
     *  - MODE_FEEDBACK：直接落位后 scale 1.06→1 + 脉冲光圈 + 涟漪 + 小水花（选中日期首次出现在当前月）。
     */
    private void positionSelection(int mode) {
        if (!initialized || selected == null || viewMonth == null) return;
        if (selected.getYear() != viewMonth.getYear() || selected.getMonthValue() != viewMonth.getMonthValue()) {
            hideSelection();
            return;
        }
        int gridWidth = grid.getWidth();
        if (gridWidth <= 0) return;
        int offset = viewMonth.getDayOfWeek().getValue() % 7;
        int index = offset + selected.getDayOfMonth() - 1;
        int row = index / COLS;
        int col = index % COLS;
        float cellWidth = gridWidth / (float) COLS;
        float cellHeight = dp(CELL_HEIGHT_DP);
        float cx = col * cellWidth + cellWidth / 2f;
        float cy = row * cellHeight + cellHeight / 2f;
        float half = dp(CIRCLE_DP) / 2f;
        float tx = cx - half;
        // PLAN-19 §4：选中块抬升，制造浮起立体感
        float ty = cy - half - dp(SELECT_LIFT_DP);
        float barHalf = dp(SELECT_BAR_WIDTH_DP) / 2f;
        float txBar = cx - barHalf;
        float tyBar = cy + dp(SELECT_BAR_OFFSET_DP);
        selectionCircle.animate().cancel();
        selectionBar.animate().cancel();
        pulseRing.animate().cancel();
        boolean anim = mode != MODE_DIRECT && Motion.animationsEnabled(getContext());
        if (!anim) {
            selectionCircle.setTranslationX(tx);
            selectionCircle.setTranslationY(ty);
            selectionCircle.setScaleX(1f);
            selectionCircle.setScaleY(1f);
            selectionCircle.setAlpha(1f);
            selectionBar.setTranslationX(txBar);
            selectionBar.setTranslationY(tyBar);
            selectionBar.setAlpha(1f);
            hidePulse();
            hideRipples();
            hideSplash();
            return;
        }
        PathInterpolator spring = new PathInterpolator(0.3f, 1.45f, 0.5f, 1f);
        if (mode == MODE_SLIDE) {
            selectionCircle.setAlpha(0.72f);
            selectionCircle.setScaleX(1.06f);
            selectionCircle.setScaleY(1.06f);
            selectionCircle.animate()
                    .translationX(tx)
                    .translationY(ty)
                    .scaleX(1f)
                    .scaleY(1f)
                    .alpha(1f)
                    .setDuration(SELECT_MS)
                    .setInterpolator(spring)
                    .start();
            selectionBar.setAlpha(0.72f);
            selectionBar.animate()
                    .translationX(txBar)
                    .translationY(tyBar)
                    .alpha(1f)
                    .setDuration(SELECT_MS)
                    .setInterpolator(spring)
                    .start();
        } else {
            selectionCircle.setTranslationX(tx);
            selectionCircle.setTranslationY(ty);
            selectionCircle.setAlpha(1f);
            selectionCircle.setScaleX(1.06f);
            selectionCircle.setScaleY(1.06f);
            selectionCircle.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(PULSE_MS)
                    .setInterpolator(spring)
                    .start();
            selectionBar.setTranslationX(txBar);
            selectionBar.setTranslationY(tyBar);
            selectionBar.setAlpha(1f);
        }
        playPulse(tx, ty);
        playRipples(cx, cy);
        playSplash(cx, cy);
    }

    /** 选中日小水花：3 枚光点向不同方向扩散淡出（一次，尊重动画开关） */
    private void playSplash(float cx, float cy) {
        hideSplash();
        if (!Motion.animationsEnabled(getContext())) return;
        float half = dp(3f);
        for (int i = 0; i < splashDots.length; i++) {
            View dot = splashDots[i];
            float ox = SPLASH_DIR_X[i] * dp(SPLASH_DIST_DP[i]);
            float oy = SPLASH_DIR_Y[i] * dp(SPLASH_DIST_DP[i]);
            float startX = cx - half + ox * 0.22f;
            float startY = cy - half + oy * 0.22f;
            dot.animate().cancel();
            dot.setTranslationX(startX);
            dot.setTranslationY(startY);
            dot.setScaleX(0.82f);
            dot.setScaleY(0.82f);
            dot.setAlpha(0.85f);
            dot.animate()
                    .translationX(cx - half + ox)
                    .translationY(cy - half + oy)
                    .scaleX(0.24f)
                    .scaleY(0.24f)
                    .alpha(0f)
                    .setStartDelay(i * 28L)
                    .setDuration(420L)
                    .setInterpolator(new DecelerateInterpolator(1.4f))
                    .start();
        }
    }

    private void hideSplash() {
        for (int i = 0; i < splashDots.length; i++) {
            View dot = splashDots[i];
            if (dot == null) continue;
            dot.animate().cancel();
            dot.setAlpha(0f);
            dot.setScaleX(0.82f);
            dot.setScaleY(0.82f);
        }
    }

    /** 点选日期时 1~2 圈水波扩散涟漪（约 500ms，尊重动画开关） */
    private void playRipples(float centerX, float centerY) {
        View[] rings = new View[]{ rippleRingA, rippleRingB };
        for (int i = 0; i < rings.length; i++) {
            if (rings[i] != null) {
                rings[i].animate().cancel();
                rings[i].setAlpha(0f);
            }
        }
        if (!Motion.animationsEnabled(getContext())) return;
        float half = dp(22f);
        for (int i = 0; i < rings.length; i++) {
            View ring = rings[i];
            if (ring == null) continue;
            ring.setTranslationX(centerX - half);
            ring.setTranslationY(centerY - half);
            ring.setScaleX(0.55f);
            ring.setScaleY(0.55f);
            ring.setAlpha(0.5f);
            ring.animate()
                    .scaleX(1.7f)
                    .scaleY(1.7f)
                    .alpha(0f)
                    .setStartDelay(i * 120L)
                    .setDuration(500L)
                    .setInterpolator(new DecelerateInterpolator(1.4f))
                    .start();
        }
    }

    private void hideRipples() {
        View[] rings = new View[]{ rippleRingA, rippleRingB };
        for (int i = 0; i < rings.length; i++) {
            if (rings[i] != null) {
                rings[i].animate().cancel();
                rings[i].setAlpha(0f);
                rings[i].setScaleX(0.55f);
                rings[i].setScaleY(0.55f);
            }
        }
    }

    /** 选中脉冲光圈：从选中玻璃块位置扩散放大并淡出（一次） */
    private void playPulse(float tx, float ty) {
        if (!Motion.animationsEnabled(getContext())) {
            hidePulse();
            return;
        }
        pulseRing.animate().cancel();
        pulseRing.setTranslationX(tx);
        pulseRing.setTranslationY(ty);
        pulseRing.setScaleX(0.86f);
        pulseRing.setScaleY(0.86f);
        pulseRing.setAlpha(0.55f);
        pulseRing.animate()
                .scaleX(1.6f)
                .scaleY(1.6f)
                .alpha(0f)
                .setDuration(PULSE_MS + 60L)
                .setInterpolator(new DecelerateInterpolator(1.6f))
                .start();
    }

    private void hidePulse() {
        pulseRing.animate().cancel();
        pulseRing.setAlpha(0f);
        pulseRing.setScaleX(0.86f);
        pulseRing.setScaleY(0.86f);
    }

    private void hideSelection() {
        selectionCircle.animate().cancel();
        selectionCircle.setScaleX(0f);
        selectionCircle.setScaleY(0f);
        selectionCircle.setAlpha(0f);
        selectionBar.animate().cancel();
        selectionBar.setAlpha(0f);
        hidePulse();
        hideRipples();
        hideSplash();
    }

    /** 日期格按下时的小水波光圈（在 gridWrapper 坐标系里从该格中心扩散一次）。 */
    private void onCellPressed(DayCellView cell) {
        if (pressRing == null || cell == null || cell.getParent() == null) return;
        View parent = (View) cell.getParent();
        float cx = parent.getLeft() + cell.getLeft() + cell.getWidth() / 2f;
        float cy = parent.getTop() + cell.getTop() + cell.getHeight() / 2f;
        pressRing.animate().cancel();
        float half = dp(20f);
        pressRing.setTranslationX(cx - half);
        pressRing.setTranslationY(cy - half);
        if (!Motion.animationsEnabled(getContext())) {
            pressRing.setAlpha(0f);
            return;
        }
        pressRing.setScaleX(0.42f);
        pressRing.setScaleY(0.42f);
        pressRing.setAlpha(0.55f);
        pressRing.animate()
                .scaleX(1.22f)
                .scaleY(1.22f)
                .alpha(0f)
                .setDuration(420L)
                .setInterpolator(new DecelerateInterpolator(1.4f))
                .start();
    }

    /** 点选某天：选中玻璃块弹簧移动（跨月切换时为直接落位 + 反馈），并通知外部刷新当日摘要。 */
    private void pick(LocalDate date) {
        LocalDate prev = selected;
        selected = date;
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                cells[r][c].refreshSelected(date);
            }
        }
        boolean prevInView = prev != null
                && prev.getYear() == viewMonth.getYear()
                && prev.getMonthValue() == viewMonth.getMonthValue();
        positionSelection(prevInView ? MODE_SLIDE : MODE_FEEDBACK);
        if (listener != null) listener.onDaySelected(date);
    }

    private void shiftMonth(int delta) {
        LocalDate target = viewMonth.plusMonths(delta);
        if (delta > 0 && YearMonth.from(target).isAfter(YearMonth.from(today))) return;
        viewMonth = target;
        render(delta);
        if (tiltListener != null && Motion.animationsEnabled(getContext())) {
            removeCallbacks(tiltRelease);
            float tilt = delta > 0 ? 0.55f : -0.55f;
            // 本轮 §B：切月时的侧倾同样驱动层间视差
            setTilt(tilt, 0f);
            tiltListener.onTilt(tilt, 0f, true);
            postDelayed(tiltRelease, 150L);
        }
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    private int dpi(float value) {
        return Math.round(dp(value));
    }

    private float sp(float value) {
        return value * getResources().getDisplayMetrics().scaledDensity;
    }

    /** 取 token 色并替换 alpha（不引入新的十六进制色值） */
    private static int withAlpha(int color, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (color & 0x00FFFFFF) | (a << 24);
    }

    private static int blend(int a, int b, float ratio) {
        float t = Math.max(0f, Math.min(1f, ratio));
        int r = Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * t);
        int g = Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * t);
        int bl = Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t);
        return Color.argb(255, r, g, bl);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    // ============================================================
    // 内部视图：选中玻璃块 / 3D 圆钮 / 日期格
    // ============================================================

    /** 选中日高亮玻璃块（tomato 染 + tomato 描边 + 顶部高光 + 软影），由 translation 弹簧滑动。 */
    private final class SelectionBlockView extends View {
        private final Paint shapePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF blockRect = new RectF();
        private final Path blockPath = new Path();
        private LinearGradient fillShader;
        private LinearGradient glossShader;
        private float radiusPx;

        SelectionBlockView(Context context) {
            super(context);
            shapePaint.setStyle(Paint.Style.FILL);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;
            float inset = dp(1f);
            blockRect.set(inset, inset, w - inset, h - inset);
            radiusPx = dp(SELECT_BLOCK_RADIUS_DP);
            blockPath.reset();
            blockPath.addRoundRect(blockRect, radiusPx, radiusPx, Path.Direction.CW);
            // 浅色板上的选中日：更亮更实的白色磨砂玻璃块
            int top = blend(colorCard, colorOnPrimary, 1f);
            int bottom = blend(colorCard, colorPaper, 0.12f);
            fillShader = new LinearGradient(0f, blockRect.top, 0f, blockRect.bottom,
                    new int[]{ withAlpha(top, 255), withAlpha(colorCard, 250), withAlpha(bottom, 244) },
                    new float[]{ 0f, 0.45f, 1f }, Shader.TileMode.CLAMP);
            glossShader = new LinearGradient(0f, blockRect.top, 0f,
                    blockRect.top + blockRect.height() * 0.55f,
                    new int[]{ withAlpha(colorOnPrimary, 172), withAlpha(colorOnPrimary, 56), withAlpha(colorOnPrimary, 0) },
                    new float[]{ 0f, 0.45f, 1f }, Shader.TileMode.CLAMP);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (blockRect.isEmpty() || fillShader == null) return;
            // 本轮 §B：选中块浮起更高——环境影 + 厚度侧壁 + 接触影（阴影方向随倾角偏移）
            float shX = dp(1.0f) + tiltX * dp(2.6f);
            float shY = dp(2.6f) + tiltY * dp(1.8f);
            shapePaint.setShader(null);
            // 环境影：块体外圈的一圈柔影
            shapePaint.setColor(withAlpha(colorInk, 30));
            canvas.drawRoundRect(blockRect.left - dp(1.8f), blockRect.top + shY - dp(1.4f),
                    blockRect.right + dp(1.8f), blockRect.bottom + shY + dp(1.6f),
                    radiusPx + dp(1.8f), radiusPx + dp(1.8f), shapePaint);
            // 厚度侧壁：块体下缘的厚度带
            shapePaint.setColor(withAlpha(colorInk, 46));
            canvas.drawRoundRect(blockRect.left + dp(0.8f), blockRect.bottom - dp(2.4f),
                    blockRect.right - dp(0.8f), blockRect.bottom + shY * 0.5f + dp(0.6f),
                    radiusPx * 0.85f, radiusPx * 0.85f, shapePaint);
            // 接触影：贴地的一段
            shapePaint.setColor(withAlpha(colorInk, 92));
            canvas.drawRoundRect(blockRect.left + dp(2.4f), blockRect.bottom + shY * 0.5f,
                    blockRect.right - dp(2.4f), blockRect.bottom + shY * 0.5f + dp(1.5f),
                    dp(1.2f), dp(1.2f), shapePaint);
            // 玻璃块填充
            shapePaint.setShader(fillShader);
            shapePaint.setAlpha(255);
            canvas.drawRoundRect(blockRect, radiusPx, radiusPx, shapePaint);
            shapePaint.setShader(null);
            // 高光 + tomato 浅染 + 底部内阴影
            int save = canvas.save();
            canvas.clipPath(blockPath);
            shapePaint.setShader(glossShader);
            shapePaint.setAlpha(255);
            canvas.drawRect(blockRect.left, blockRect.top, blockRect.right,
                    blockRect.top + blockRect.height() * 0.56f, shapePaint);
            shapePaint.setShader(null);
            shapePaint.setColor(withAlpha(colorTomato, 24));
            canvas.drawRoundRect(blockRect, radiusPx, radiusPx, shapePaint);
            shapePaint.setColor(withAlpha(colorInk, 26));
            canvas.drawRect(blockRect.left, blockRect.bottom - blockRect.height() * 0.22f,
                    blockRect.right, blockRect.bottom, shapePaint);
            canvas.restoreToCount(save);
            // 亮边 + tomato 描边
            strokePaint.setColor(withAlpha(colorOnPrimary, 252));
            strokePaint.setStrokeWidth(dp(1.2f));
            canvas.drawRoundRect(blockRect, radiusPx, radiusPx, strokePaint);
            strokePaint.setColor(colorTomato);
            strokePaint.setStrokeWidth(dp(1.6f));
            canvas.drawRoundRect(blockRect, radiusPx, radiusPx, strokePaint);
            // 左上小镜面高光
            shapePaint.setColor(withAlpha(colorOnPrimary, 118));
            canvas.drawOval(blockRect.left + blockRect.width() * 0.18f,
                    blockRect.top + blockRect.height() * 0.13f,
                    blockRect.left + blockRect.width() * 0.62f,
                    blockRect.top + blockRect.height() * 0.40f, shapePaint);
        }
    }

    /** 上/下月 3D 玻璃圆钮：按压回弹 + 图标轻位移 + 扩散光圈（保留 contentDescription 与禁用态）。 */
    private final class NavGlassButton extends View {
        private final float chevronRotation;
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint lipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint facePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint specPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ripplePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path chevron = new Path();
        private final Path facePath = new Path();
        private final RectF arcRect = new RectF();
        private final RadialGradient specShader;
        private final int colorLip;
        private LinearGradient faceShader;
        private float faceRadius;
        private float pressValue;
        private float rippleProgress;
        private boolean rippleActive;
        private ValueAnimator pressAnim;
        private ValueAnimator rippleAnim;

        NavGlassButton(Context context, int descRes, float rotationDeg) {
            super(context);
            chevronRotation = rotationDeg;
            setContentDescription(context.getString(descRes));
            setClickable(true);
            setFocusable(true);
            setLayoutParams(new LinearLayout.LayoutParams(dpi(44f), dpi(44f)));
            shadowPaint.setStyle(Paint.Style.FILL);
            lipPaint.setStyle(Paint.Style.FILL);
            facePaint.setStyle(Paint.Style.FILL);
            specPaint.setStyle(Paint.Style.FILL);
            rimPaint.setStyle(Paint.Style.STROKE);
            iconPaint.setStyle(Paint.Style.STROKE);
            iconPaint.setStrokeWidth(dp(2.2f));
            iconPaint.setStrokeCap(Paint.Cap.ROUND);
            iconPaint.setStrokeJoin(Paint.Join.ROUND);
            iconPaint.setColor(colorInk);
            ripplePaint.setStyle(Paint.Style.STROKE);
            ripplePaint.setStrokeWidth(dp(1.4f));
            ripplePaint.setStrokeCap(Paint.Cap.ROUND);
            colorLip = blend(colorPaper, colorInk, 0.16f);
            specShader = new RadialGradient(0f, 0f, 1f,
                    new int[]{ withAlpha(colorOnPrimary, 226), withAlpha(colorOnPrimary, 92), withAlpha(colorOnPrimary, 0) },
                    new float[]{ 0f, 0.55f, 1f }, Shader.TileMode.CLAMP);
            float halfH = dp(4.7f);
            chevron.moveTo(-dp(2.1f), -halfH);
            chevron.lineTo(dp(2.5f), 0f);
            chevron.lineTo(-dp(2.1f), halfH);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;
            float cx = w / 2f;
            float cy = h / 2f - dp(1.6f);
            faceRadius = Math.min(w, h) * 0.38f;
            facePath.reset();
            facePath.addCircle(cx, cy, faceRadius, Path.Direction.CW);
            // 浅色板上的半透明玻璃圆钮：白底低 alpha，底部沉一档
            int top = blend(colorCard, colorOnPrimary, 1f);
            int bottom = blend(colorPaper, colorMutedInk, 0.12f);
            faceShader = new LinearGradient(0f, cy - faceRadius, 0f, cy + faceRadius,
                    new int[]{ withAlpha(top, 156), withAlpha(colorCard, 112), withAlpha(bottom, 86) },
                    new float[]{ 0f, 0.46f, 1f }, Shader.TileMode.CLAMP);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (isEnabled() && Motion.animationsEnabled(getContext())) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    animatePress(1f);
                    startRipple();
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    animatePress(0f);
                }
            }
            return super.onTouchEvent(event);
        }

        private void animatePress(float target) {
            if (pressAnim != null) {
                pressAnim.cancel();
                pressAnim = null;
            }
            if (!Motion.animationsEnabled(getContext())) {
                pressValue = target;
                invalidate();
                return;
            }
            pressAnim = ValueAnimator.ofFloat(pressValue, target);
            pressAnim.setDuration(target > 0.5f ? 100L : 340L);
            pressAnim.setInterpolator(target > 0.5f
                    ? new DecelerateInterpolator() : Motion.springInterpolator());
            pressAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    pressValue = (Float) animation.getAnimatedValue();
                    invalidate();
                }
            });
            pressAnim.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    pressAnim = null;
                }
            });
            pressAnim.start();
        }

        private void startRipple() {
            if (rippleAnim != null) {
                rippleAnim.cancel();
                rippleAnim = null;
            }
            if (!Motion.animationsEnabled(getContext())) {
                rippleActive = false;
                invalidate();
                return;
            }
            rippleProgress = 0f;
            rippleActive = true;
            rippleAnim = ValueAnimator.ofFloat(0f, 1f);
            rippleAnim.setDuration(420L);
            rippleAnim.setInterpolator(new DecelerateInterpolator(1.4f));
            rippleAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    rippleProgress = (Float) animation.getAnimatedValue();
                    invalidate();
                }
            });
            rippleAnim.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    rippleAnim = null;
                    rippleActive = false;
                    invalidate();
                }
            });
            rippleAnim.start();
        }

        void cancelAnimators() {
            if (pressAnim != null) {
                pressAnim.cancel();
                pressAnim = null;
            }
            if (rippleAnim != null) {
                rippleAnim.cancel();
                rippleAnim = null;
            }
            rippleActive = false;
            pressValue = 0f;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0 || faceRadius <= 0f || faceShader == null) return;
            final float cx = w / 2f;
            final float baseCy = h / 2f - dp(1.6f);
            final float lipOffset = dp(2.4f);
            float press = pressValue;
            if (press < -0.2f) press = -0.2f;
            if (press > 1.05f) press = 1.05f;
            final float pClamp = Math.max(0f, Math.min(1f, press));
            final float depth = Math.min(dp(1.9f), faceRadius * 0.14f) * press;

            // 落影（浅色板上的圆钮需要墨色柔影才立得住）
            shadowPaint.setColor(withAlpha(colorInk, Math.round(46f * (1f - 0.35f * pClamp))));
            canvas.drawCircle(cx, baseCy + lipOffset + dp(1.6f),
                    faceRadius * (1.02f - 0.06f * pClamp), shadowPaint);
            // 厚底
            lipPaint.setColor(withAlpha(colorLip, Math.round(150f * (1f - 0.12f * pClamp))));
            canvas.drawCircle(cx, baseCy + lipOffset, faceRadius, lipPaint);

            // 正面（随按压下移）
            canvas.save();
            canvas.translate(0f, depth);
            facePaint.setShader(faceShader);
            facePaint.setAlpha(255);
            canvas.drawPath(facePath, facePaint);
            facePaint.setShader(null);
            canvas.save();
            canvas.translate(cx - faceRadius * 0.28f, baseCy - faceRadius * 0.45f);
            canvas.scale(faceRadius * 0.62f, faceRadius * 0.36f);
            specPaint.setShader(specShader);
            specPaint.setAlpha(165);
            canvas.drawCircle(0f, 0f, 1f, specPaint);
            canvas.restore();
            rimPaint.setStrokeWidth(dp(1.3f));
            rimPaint.setColor(withAlpha(colorInk, 52));
            canvas.drawPath(facePath, rimPaint);
            rimPaint.setStrokeWidth(dp(1.2f));
            rimPaint.setColor(withAlpha(colorOnPrimary, 240));
            arcRect.set(cx - faceRadius + dp(1.6f), baseCy - faceRadius + dp(1.6f),
                    cx + faceRadius - dp(1.6f), baseCy + faceRadius - dp(1.6f));
            canvas.drawArc(arcRect, 198f, 104f, false, rimPaint);
            // 图标（按压轻位移 + 旋转角）
            canvas.save();
            canvas.translate(cx, baseCy + depth * 0.7f);
            canvas.rotate(chevronRotation);
            canvas.drawPath(chevron, iconPaint);
            canvas.restore();
            canvas.restore();

            // 扩散光圈
            if (rippleActive) {
                float maxR = faceRadius * 1.30f;
                float rr = faceRadius * (0.74f + 0.56f * rippleProgress);
                if (rr > maxR) rr = maxR;
                ripplePaint.setColor(withAlpha(colorIndigo, Math.round(120f * (1f - rippleProgress))));
                canvas.drawCircle(cx, baseCy, rr, ripplePaint);
            }
        }
    }

    /** 单个日期格：液态玻璃小块 / 有记录与今天柔光 / 按压 scale 弹回 + 小水波 / 选中数字强化，并带 contentDescription。 */
    private final class DayCellView extends View {
        LocalDate date;
        private boolean todayFlag;
        private boolean recordFlag;
        private boolean selectedFlag;
        private int dayCount;

        /** 本轮改造 §B2：植株形态（0 无 / 1 小苗 / 2 番茄园）、生长进度、摆动角度与相位 */
        private int plantType;
        private float plantGrow;
        private float plantSway;
        private float plantPhase;
        private float plantStartSec;

        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint countPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shapePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF blockRect = new RectF();
        private final Path blockPath = new Path();
        private LinearGradient fillShader;
        private LinearGradient glossShader;
        private LinearGradient shadeShader;
        /** 有记录日期格：淡蓝渐变填充 + 一道缓慢横扫的高光（本轮复审 §B2） */
        private LinearGradient recordShader;
        private LinearGradient sheenShader;
        private final Matrix sheenMatrix = new Matrix();
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float sheenBandPx;
        /** 扫光相位错开量（按列） */
        private float sheenPhaseOffset;
        private final Paint.FontMetrics fontMetrics = new Paint.FontMetrics();
        private float blockRadius;

        DayCellView(Context context) {
            super(context);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTextSize(sp(13.5f));
            textPaint.setTypeface(nunitoBold);
            countPaint.setTextAlign(Paint.Align.CENTER);
            countPaint.setTextSize(sp(8.5f));
            countPaint.setTypeface(nunitoBold);
            shapePaint.setStyle(Paint.Style.FILL);
            strokePaint.setStyle(Paint.Style.STROKE);
            setClickable(true);
            setFocusable(true);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;
            float bw = Math.max(1f, w - dp(9f));
            float bh = Math.min(h - dp(6f), dp(33f));
            float left = (w - bw) / 2f;
            float top = (h - bh) / 2f;
            blockRect.set(left, top, left + bw, top + bh);
            // 轻量玻璃胶囊：圆角取高度一半（不再是实心白方块）
            blockRadius = blockRect.height() / 2f;
            blockPath.reset();
            blockPath.addRoundRect(blockRect, blockRadius, blockRadius, Path.Direction.CW);
            // 轻量玻璃胶囊：半透明浅玻璃（板面水纹微微透出；数字仍是 ink，对比度 >= 4.5）
            int fillTop = blend(colorCard, colorOnPrimary, 1f);
            int fillBottom = blend(colorCard, colorPaper, 0.30f);
            fillShader = new LinearGradient(0f, blockRect.top, 0f, blockRect.bottom,
                    new int[]{ withAlpha(fillTop, 162), withAlpha(colorCard, 126), withAlpha(fillBottom, 110) },
                    new float[]{ 0f, 0.48f, 1f }, Shader.TileMode.CLAMP);
            glossShader = new LinearGradient(0f, blockRect.top, 0f,
                    blockRect.top + bh * 0.52f,
                    new int[]{ withAlpha(colorOnPrimary, 118), withAlpha(colorOnPrimary, 32), withAlpha(colorOnPrimary, 0) },
                    new float[]{ 0f, 0.45f, 1f }, Shader.TileMode.CLAMP);
            shadeShader = new LinearGradient(0f, blockRect.bottom - bh * 0.26f, 0f, blockRect.bottom,
                    new int[]{ withAlpha(colorInk, 0), withAlpha(colorInk, 22) },
                    new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
            // 有记录日期格的淡蓝渐变（浅蓝 → 更浅蓝，对角铺开）
            recordShader = new LinearGradient(blockRect.left, blockRect.top,
                    blockRect.right, blockRect.bottom,
                    new int[]{ colorBlueSoft, colorBlueTint },
                    new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
            // 横扫高光：一道柔白光带，靠 matrix 平移做缓慢扫过（不重建 shader）
            sheenBandPx = bw * 0.9f;
            sheenShader = new LinearGradient(0f, 0f, sheenBandPx, 0f,
                    new int[]{ withAlpha(colorOnPrimary, 0), withAlpha(colorOnPrimary, 124), withAlpha(colorOnPrimary, 0) },
                    new float[]{ 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
        }

        void bindEmpty() {
            date = null;
            todayFlag = false;
            recordFlag = false;
            selectedFlag = false;
            dayCount = 0;
            plantType = 0;
            plantGrow = 0f;
            plantSway = 0f;
            setClickable(false);
            setFocusable(false);
            setSelected(false);
            setContentDescription(null);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            invalidate();
        }

        void bind(LocalDate d, boolean isToday, boolean isRecord, boolean isSelected, int count) {
            date = d;
            todayFlag = isToday;
            recordFlag = isRecord;
            selectedFlag = isSelected;
            dayCount = Math.max(0, count);
            // 本轮改造 §B2：有番茄记录的日期长出小苗 / 植株
            bindPlant(dayCount);
            setClickable(true);
            setFocusable(true);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setSelected(isSelected);
            setContentDescription(buildDescription(d, isToday, isRecord));
            invalidate();
        }

        void refreshSelected(LocalDate latest) {
            if (date == null) return;
            selectedFlag = date.equals(latest);
            setSelected(selectedFlag);
            invalidate();
        }

        /**
         * 按当日番茄数绑定植株：1~2 颗为小苗，≥3 颗为番茄园；生长进度从 0 起
         * （系统关闭动画时直接落位为满株）。
         */
        void bindPlant(int count) {
            if (count <= 0) {
                plantType = 0;
                plantGrow = 0f;
                plantSway = 0f;
                return;
            }
            plantType = count >= 3 ? 2 : 1;
            plantPhase = (date == null ? 0 : date.getDayOfMonth()) * 0.41f;
            plantStartSec = gardenTimeSec;
            plantGrow = Motion.animationsEnabled(getContext()) ? 0f : 1f;
            plantSway = 0f;
        }

        /** 父级花园 ticker 驱动：更新植株生长进度与摆动角度（不分配对象）。 */
        void tickPlant(float timeSec, boolean animationsOn) {
            if (plantType == 0) return;
            if (!animationsOn) {
                if (plantGrow != 1f) {
                    plantGrow = 1f;
                    invalidate();
                }
                return;
            }
            float t = (timeSec - plantStartSec) / (PLANT_GROW_MS / 1000f);
            if (t < 0f) t = 0f;
            if (t > 1f) t = 1f;
            float grow = 1f - (1f - t) * (1f - t) * (1f - t);   // 缓出：像真的在长
            float sway = (float) Math.sin(2.0 * Math.PI * (timeSec / PLANT_SWAY_PERIOD_S + plantPhase))
                    * PLANT_SWAY_DEG;
            if (grow != plantGrow || sway != plantSway) {
                plantGrow = grow;
                plantSway = sway;
                invalidate();
            }
        }

        /**
         * 植株绘制：贴着日期格左下角向上生长（数字在文字层、最后绘制，始终清晰可读）。
         * 复用 deco_sprout / deco_tomato_garden 矢量，只做画布变换，不重建路径。
         */
        private void drawPlant(Canvas canvas) {
            if (plantType == 0 || plantGrow <= 0.02f) return;
            Drawable d = plantType == 1 ? sproutDrawable : gardenDrawable;
            if (d == null) return;
            float contentLeft = plantType == 1 ? 28f : 14f;
            float contentBottom = plantType == 1 ? 66f : 68f;
            float unit = d.getBounds().width() / 108f;
            float baseX = blockRect.left + dp(2.5f);
            float baseY = blockRect.bottom - dp(1.5f);
            canvas.save();
            canvas.translate(baseX, baseY);
            canvas.rotate(plantSway);
            canvas.scale(plantGrow, plantGrow);
            canvas.translate(-contentLeft * unit, -contentBottom * unit);
            d.draw(canvas);
            canvas.restore();
        }

        private String buildDescription(LocalDate d, boolean isToday, boolean isRecord) {
            int wd = d.getDayOfWeek().getValue() % 7;
            String wdName = wd < weekdays.length ? weekdays[wd].trim() : "";
            String desc = getContext().getString(R.string.calendar_day_desc,
                    d.getYear(), d.getMonthValue(), d.getDayOfMonth(), wdName);
            if (isToday) desc = desc + "，" + getContext().getString(R.string.calendar_today);
            if (isRecord) desc = desc + "，" + getContext().getString(R.string.calendar_has_record);
            return desc;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (date != null) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    animatePressScale(true);
                    onCellPressed(this);
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    animatePressScale(false);
                }
            }
            return super.onTouchEvent(event);
        }

        private void animatePressScale(boolean down) {
            if (!Motion.animationsEnabled(getContext())) return;
            animate().cancel();
            if (down) {
                animate().scaleX(0.92f).scaleY(0.92f)
                        .setDuration(90L)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            } else {
                animate().scaleX(1f).scaleY(1f)
                        .setDuration(360L)
                        .setInterpolator(Motion.springInterpolator())
                        .start();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (date == null) return;
            float w = getWidth();
            float h = getHeight();
            float cx = w / 2f;
            float cy = h / 2f;
            // 本轮 §B：选中格的日号跟随浮起的玻璃块（块面抬升 SELECT_LIFT_DP，数字同步上移）
            float lift = selectedFlag ? dp(SELECT_LIFT_DP - 3f) : 0f;
            float numCy = cy - dp(3f) - lift;
            boolean pressedNow = isPressed();
            boolean hasBlock = fillShader != null && !blockRect.isEmpty();

            if (hasBlock) {
                // 今天 / 有记录：柔光晕
                if (todayFlag) {
                    shapePaint.setShader(null);
                    shapePaint.setColor(withAlpha(colorTomato, (int) (16f + 40f * todayBreathe)));
                    float grow = dp(1.2f);
                    canvas.drawRoundRect(blockRect.left - grow, blockRect.top - grow,
                            blockRect.right + grow, blockRect.bottom + grow,
                            blockRadius + grow, blockRadius + grow, shapePaint);
                }
                if (recordFlag && !selectedFlag) {
                    shapePaint.setShader(null);
                    shapePaint.setColor(withAlpha(colorBlueSoft, 150));
                    float grow = dp(1.0f);
                    canvas.drawRoundRect(blockRect.left - grow, blockRect.top - grow,
                            blockRect.right + grow, blockRect.bottom + grow,
                            blockRadius + grow, blockRadius + grow, shapePaint);
                }
                if (!selectedFlag) {
                    // 本轮 §B：立体感——环境影 + 厚度侧壁 + 接触影（阴影方向随倾角偏移）
                    float shX = dp(0.8f) + tiltX * dp(2.2f);
                    float shY = dp(1.9f) + tiltY * dp(1.6f);
                    shapePaint.setShader(null);
                    // 环境影：格子四周的一圈柔影
                    shapePaint.setColor(withAlpha(colorInk, 11));
                    canvas.drawRoundRect(blockRect.left - dp(1.1f), blockRect.top + shY - dp(0.8f),
                            blockRect.right + dp(1.1f), blockRect.bottom + shY + dp(0.9f),
                            blockRadius + dp(1.1f), blockRadius + dp(1.1f), shapePaint);
                    // 厚度侧壁：格子下缘露出的一条厚度带
                    shapePaint.setColor(withAlpha(colorInk, 18));
                    canvas.drawRoundRect(blockRect.left + dp(0.4f), blockRect.bottom - dp(CELL_THICKNESS_DP),
                            blockRect.right - dp(0.4f), blockRect.bottom + shY * 0.55f,
                            blockRadius * 0.9f, blockRadius * 0.9f, shapePaint);
                    // 接触影：贴地的一小段
                    shapePaint.setColor(withAlpha(colorInk, 26));
                    canvas.drawRoundRect(blockRect.left + dp(2.0f), blockRect.bottom + shY * 0.55f - dp(0.1f),
                            blockRect.right - dp(2.0f), blockRect.bottom + shY * 0.55f + dp(0.7f),
                            dp(1f), dp(1f), shapePaint);
                    // 半透明玻璃填充
                    shapePaint.setShader(fillShader);
                    shapePaint.setAlpha(255);
                    canvas.drawRoundRect(blockRect, blockRadius, blockRadius, shapePaint);
                    shapePaint.setShader(null);
                    if (recordFlag) {
                        // 淡蓝渐变填充（浅蓝 → 更浅蓝），替代原来的 indigo_soft 冷调染色
                        shapePaint.setShader(recordShader);
                        shapePaint.setAlpha(205);
                        canvas.drawRoundRect(blockRect, blockRadius, blockRadius, shapePaint);
                        shapePaint.setShader(null);
                        shapePaint.setAlpha(255);
                        // 缓慢横扫的高光（9s 往返），只落在格内底色上，数字画在其后仍清晰
                        if (sheenShader != null) {
                            float phase = wrap01(recordSheenPhase + sheenPhaseOffset);
                            float offset = -sheenBandPx + phase * (blockRect.width() + sheenBandPx);
                            sheenMatrix.setTranslate(offset, 0f);
                            sheenShader.setLocalMatrix(sheenMatrix);
                            sheenPaint.setShader(sheenShader);
                            sheenPaint.setAlpha(255);
                            canvas.drawRoundRect(blockRect, blockRadius, blockRadius, sheenPaint);
                            sheenPaint.setShader(null);
                        }
                    }
                    if (todayFlag) {
                        shapePaint.setColor(withAlpha(colorTomato, 18));
                        canvas.drawRoundRect(blockRect, blockRadius, blockRadius, shapePaint);
                    }
                    if (pressedNow) {
                        shapePaint.setColor(withAlpha(colorInk, 22));
                        canvas.drawRoundRect(blockRect, blockRadius, blockRadius, shapePaint);
                    }
                    // 裁剪内：顶部高光 + 底部内阴影
                    int save = canvas.save();
                    canvas.clipPath(blockPath);
                    shapePaint.setShader(glossShader);
                    shapePaint.setAlpha(255);
                    canvas.drawRect(blockRect.left, blockRect.top, blockRect.right,
                            blockRect.top + blockRect.height() * 0.54f, shapePaint);
                    shapePaint.setShader(shadeShader);
                    shapePaint.setAlpha(255);
                    canvas.drawRect(blockRect.left, blockRect.bottom - blockRect.height() * 0.28f,
                            blockRect.right, blockRect.bottom, shapePaint);
                    shapePaint.setShader(null);
                    canvas.restoreToCount(save);
                    // 细亮边
                    strokePaint.setColor(withAlpha(colorOnPrimary, 240));
                    strokePaint.setStrokeWidth(dp(1f));
                    canvas.drawRoundRect(blockRect, blockRadius, blockRadius, strokePaint);
                    if (recordFlag) {
                        strokePaint.setColor(withAlpha(colorRecordEdge, 190));
                        strokePaint.setStrokeWidth(dp(1f));
                        canvas.drawRoundRect(blockRect, blockRadius, blockRadius, strokePaint);
                    }
                }
            }

            // 本轮改造 §B2：植株画在数字之下（数字后画，始终清晰）
            drawPlant(canvas);

            textPaint.setTypeface((selectedFlag || todayFlag) ? nunitoExtra : nunitoBold);
            textPaint.setColor(selectedFlag ? colorInk : (todayFlag ? colorTomatoText : colorInk));
            textPaint.getFontMetrics(fontMetrics);
            float baseline = numCy - (fontMetrics.ascent + fontMetrics.descent) / 2f;
            canvas.drawText(String.valueOf(date.getDayOfMonth()), cx, baseline, textPaint);
            if (todayFlag) {
                // 今天：日号底部红色下划线
                shapePaint.setShader(null);
                shapePaint.setColor(colorTomato);
                float halfW = dp(6f);
                float top = baseline + dp(2.5f);
                canvas.drawRoundRect(cx - halfW, top, cx + halfW, top + dp(2f),
                        dp(1f), dp(1f), shapePaint);
            }
            if (dayCount > 0) {
                // 有记录：日号下方小号当日番茄数（Nunito 700）
                countPaint.setColor(selectedFlag ? colorInk : (todayFlag ? colorTomatoText : colorStatText));
                canvas.drawText(String.valueOf(dayCount), cx, cy + dp(13f) - lift, countPaint);
            }
        }
    }
}
