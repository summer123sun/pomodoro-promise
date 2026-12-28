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
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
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
 *  - 板体：浅色透明玻璃（半透明白玻璃 + 清澈冷调流动水纹 + 柔落影 + 亮边 + 镜面高光 + 厚底）；
 *  - 单月日历：月标题（yyyy 年 M 月）+ 上/下月 3D 玻璃圆钮 + 星期行 日一二三四五六 + 6×7 日期格；
 *  - 日期格：白色磨砂小方块（圆角 12dp，半透明白 + 顶部高光 + 底部内阴影 + 细亮边 + 柔短影）；
 *    有记录加 indigo 柔光 + indigo_soft 浅染，今天加 tomato 呼吸柔光 + 红色下划线；每格按压 scale 0.92 弹簧回弹 + 小水波光圈；
 *  - 选中日：高亮玻璃块（tomato 染 + tomato 描边 + 微抬升）以 500ms cubic-bezier(.3,1.45,.5,1) 弹簧滑到位，
 *    scale 1.06→1 + 扩散脉冲光圈 + 两圈水波涟漪 + 下方 tomato 短横滑动指示 + 一次小水花光点（3 枚）；
 *  - 切月：网格（#431 .u431-g）从 ±44dp 处 420ms 滑入淡入 + rotationY 约 8°→0 透视 + 日期格按行错峰淡入；
 *    月标题换月轻滚淡入；上/下月圆钮按压回弹 + 图标轻位移 + 扩散光圈；
 *  - 面板内清澈流动水纹（CausticNetDrawable 冷调细纹，峰值 α 约 62，位于日期文字之下，不影响数字可读性）；
 *  - 装饰：网格底绘两团柔和玻璃光斑（glass_glow_warm / glass_glow_cool token，裁剪在圆角面板内、位于内容下层不抢文字）；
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
    private static final float CELL_BLOCK_RADIUS_DP = 12f;
    /** 浅色透明玻璃板（板体圆角 / 内边距 / 清澈水纹强度与平铺 / 落影留白） */
    private static final float PLATE_RADIUS_DP = 26f;
    private static final float PLATE_PAD_H_DP = 14f;
    private static final float PLATE_PAD_V_DP = 12f;
    private static final float PLATE_CAUSTIC_ALPHA = 44f;
    private static final float PLATE_TILE_DP = 132f;
    /** 板体四周留白：给柔落影留出展开空间，避免被父容器裁出硬边 */
    private static final float PLATE_INSET_X_DP = 6f;
    private static final float PLATE_INSET_TOP_DP = 6f;
    private static final float PLATE_INSET_BOTTOM_DP = 10f;
    /** 选中日玻璃块抬升高度（dp） */
    private static final float SELECT_LIFT_DP = 2.6f;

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
    private final int colorIndigoSoft;
    private final int colorMutedInk;
    private final int colorStatText;
    private final int colorGlowWarm;
    private final int colorGlowCool;
    private final int colorCard;
    private final int colorPaper;
    private final int colorOnPrimary;
    private final int colorGlassFill;
    private final int colorDeep;
    private final int colorDeep2;
    private final int colorOnDeepMuted;
    private final Paint decorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF causticRect = new RectF();
    private final Path causticClip = new Path();
    /** 玻璃板绘制（落影 / 厚底 / 板体渐变 / 内阴影 / 亮边 / 镜面高光） */
    private final Paint platePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plateShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plateRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plateSpecPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF plateRect = new RectF();
    private final RectF plateTemp = new RectF();
    private final Path platePath = new Path();
    private LinearGradient plateShader;
    private LinearGradient plateGlossShader;
    private LinearGradient plateInnerShader;
    private LinearGradient plateRimShader;
    private RadialGradient plateSpecShader;
    private float plateRadiusPx;
    /** 清澈流动水纹（独立引擎，3 层错速流动，冷调低对比） */
    private final CausticNetDrawable netCaustic;
    /** PLAN-11 E2：各日期当日番茄数（yyyy-MM-dd -> n），由 ReviewFragment 传入展示 */
    private final Map<String, Integer> dayCounts = new HashMap<String, Integer>();
    private final Typeface nunitoBold;
    private final Typeface nunitoExtra;
    private final Typeface misansSemi;
    private View rippleRingA;
    private View rippleRingB;
    private RadialGradient warmGlowShader;
    private RadialGradient coolGlowShader;
    private OnTiltListener tiltListener;
    private float touchDownX;
    private float touchDownY;
    private boolean touchDragging;

    private final Runnable tiltRelease = new Runnable() {
        @Override
        public void run() {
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
        // PLAN-19 §4：板体自绘深色玻璃，内容留白
        setPadding(dpi(PLATE_PAD_H_DP), dpi(PLATE_PAD_V_DP), dpi(PLATE_PAD_H_DP), dpi(PLATE_PAD_V_DP));
        colorInk = ContextCompat.getColor(context, R.color.ink);
        colorTomatoText = ContextCompat.getColor(context, R.color.tomato_text);
        colorTomato = ContextCompat.getColor(context, R.color.tomato);
        colorTomatoSoft = ContextCompat.getColor(context, R.color.tomato_soft);
        colorIndigo = ContextCompat.getColor(context, R.color.indigo);
        colorIndigoSoft = ContextCompat.getColor(context, R.color.indigo_soft);
        colorMutedInk = ContextCompat.getColor(context, R.color.muted_ink);
        colorStatText = ContextCompat.getColor(context, R.color.stat_text);
        colorGlowWarm = ContextCompat.getColor(context, R.color.glass_glow_warm);
        colorGlowCool = ContextCompat.getColor(context, R.color.glass_glow_cool);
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
        netCaustic = new CausticNetDrawable(context);
        netCaustic.setIntensity(Math.round(PLATE_CAUSTIC_ALPHA));
        netCaustic.setTileDp(PLATE_TILE_DP);
        netCaustic.setSpeed(1f);
        // 浅色板上的水纹：淡冷蓝（indigo 掺白）细纹，低对比「清澈折射」而非白色碎冰
        netCaustic.setTint(blend(colorIndigo, colorOnPrimary, 0.42f));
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
        // 浅色玻璃板上的墨色粗体月份标题
        monthTitle.setTextColor(colorInk);
        monthTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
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

        // ---- 星期行（#431 .u431-wk） ----
        LinearLayout weekdayRow = new LinearLayout(context);
        weekdayRow.setOrientation(HORIZONTAL);
        weekdayRow.setLayoutParams(new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpi(WEEKDAY_HEIGHT_DP)));
        weekdayRow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        for (int i = 0; i < COLS; i++) {
            TextView tv = new TextView(context);
            tv.setText(i < weekdays.length ? weekdays[i].trim() : "");
            tv.setTextColor(colorMutedInk);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setGravity(Gravity.CENTER);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            weekdayRow.addView(tv);
        }
        addView(weekdayRow);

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

    // ---------------- 绘制：焦散 + 玻璃光斑（位于子视图下层） ----------------

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        // PLAN-18 L3 小修：装饰光斑中心内收、半径缩小并在中段淡出，配合圆角裁剪自然衰减到透明
        float cx1 = w * 0.82f;
        float cy1 = h * 0.12f;
        float r1 = Math.max(1f, w * 0.44f);
        warmGlowShader = new RadialGradient(cx1, cy1, r1,
                new int[]{ colorGlowWarm, withAlpha(colorGlowWarm, 24), Color.TRANSPARENT },
                new float[]{ 0f, 0.52f, 1f }, Shader.TileMode.CLAMP);
        float cx2 = w * 0.14f;
        float cy2 = h * 0.86f;
        float r2 = Math.max(1f, w * 0.40f);
        coolGlowShader = new RadialGradient(cx2, cy2, r2,
                new int[]{ colorGlowCool, withAlpha(colorGlowCool, 18), Color.TRANSPARENT },
                new float[]{ 0f, 0.52f, 1f }, Shader.TileMode.CLAMP);
        netCaustic.setBounds(0, 0, w, h);
        buildPlateShaders(w, h);
    }

    /** 网格底绘：流动水光焦散 + 柔和玻璃光斑（均在子视图下层：不遮挡文字，走 token） */
    @Override
    protected void dispatchDraw(Canvas canvas) {
        drawPlate(canvas);
        drawCaustic(canvas);
        drawDecorGlow(canvas);
        super.dispatchDraw(canvas);
    }

    /** 清澈流动水纹（CausticNetDrawable 3 层流动，冷调低对比），裁切到玻璃板圆角内。 */
    private void drawCaustic(Canvas canvas) {
        if (plateRect.isEmpty()) return;
        causticRect.set(plateRect);
        causticClip.reset();
        causticClip.addRoundRect(causticRect, plateRadiusPx, plateRadiusPx, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(causticClip);
        netCaustic.drawAt(canvas, netCaustic.getTimeSec());
        canvas.restore();
    }

    /**
     * 浅色透明玻璃板（落影 → 厚底 → 板体渐变 → 顶部高光 / 底部内阴影 / 内反射 →
     * 左上镜面高光 → 亮边）。板体是回顾页的视觉主体，清澈水纹叠加其上。
     */
    private void drawPlate(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0 || plateShader == null) return;
        final float density = getResources().getDisplayMetrics().density;
        // 1) 外落影（5 层柔影：范围更大、alpha 更低，浅色物体要靠柔影才有悬浮感）
        for (int i = 0; i < 5; i++) {
            float ex = (0.6f + i * 1.0f) * density;
            float dy = (1.6f + i * 1.9f) * density;
            plateShadowPaint.setColor(withAlpha(colorInk, 30 - i * 5));
            plateTemp.set(plateRect.left - ex, plateRect.top + dy * 0.45f,
                    plateRect.right + ex, plateRect.bottom + dy);
            canvas.drawRoundRect(plateTemp, plateRadiusPx + ex, plateRadiusPx + ex, plateShadowPaint);
        }
        // 2) 厚底（浅一档的暖白，做出板体厚度）
        platePaint.setShader(null);
        platePaint.setColor(withAlpha(blend(colorPaper, colorInk, 0.10f), 236));
        plateTemp.set(plateRect.left, plateRect.top + dp(2.6f), plateRect.right, plateRect.bottom + dp(2.6f));
        canvas.drawRoundRect(plateTemp, plateRadiusPx, plateRadiusPx, platePaint);
        // 3) 板体渐变
        platePaint.setShader(plateShader);
        platePaint.setAlpha(255);
        canvas.drawPath(platePath, platePaint);
        platePaint.setShader(null);
        // 4) 顶部高光 + 底部内阴影 + 内反射 + 镜面高光（裁剪在板内）
        int save = canvas.save();
        canvas.clipPath(platePath);
        platePaint.setShader(plateGlossShader);
        platePaint.setAlpha(255);
        canvas.drawRect(plateRect.left, plateRect.top, plateRect.right,
                plateRect.top + plateRect.height() * 0.44f, platePaint);
        platePaint.setShader(plateInnerShader);
        platePaint.setAlpha(255);
        canvas.drawRect(plateRect.left, plateRect.bottom - plateRect.height() * 0.30f,
                plateRect.right, plateRect.bottom, platePaint);
        platePaint.setShader(null);
        // 内反射：底部内阴影之上的一道亮线（浅色玻璃的边光）
        platePaint.setColor(withAlpha(colorOnPrimary, 128));
        plateTemp.set(plateRect.left + plateRadiusPx * 0.5f, plateRect.bottom - dp(3.0f),
                plateRect.right - plateRadiusPx * 0.5f, plateRect.bottom - dp(1.4f));
        canvas.drawRoundRect(plateTemp, dp(0.8f), dp(0.8f), platePaint);
        if (plateSpecShader != null) {
            canvas.save();
            canvas.translate(plateRect.left + plateRect.width() * 0.28f,
                    plateRect.top + plateRect.height() * 0.14f);
            canvas.scale(plateRect.width() * 0.30f, plateRect.height() * 0.13f);
            plateSpecPaint.setShader(plateSpecShader);
            plateSpecPaint.setAlpha(132);
            canvas.drawCircle(0f, 0f, 1f, plateSpecPaint);
            canvas.restore();
        }
        canvas.restoreToCount(save);
        // 5) 亮边：先一道极淡的墨线在浅背景上定边界，再叠白色亮边（左上最亮 → 右下柔）
        plateRimPaint.setShader(null);
        plateRimPaint.setColor(withAlpha(colorInk, 30));
        plateRimPaint.setStrokeWidth(dp(2.8f));
        canvas.drawPath(platePath, plateRimPaint);
        plateRimPaint.setShader(plateRimShader);
        plateRimPaint.setStrokeWidth(dp(1.4f));
        plateRimPaint.setAlpha(255);
        canvas.drawPath(platePath, plateRimPaint);
        plateRimPaint.setShader(null);
    }

    /** 板体渐变 / 高光 / 内阴影 / 亮边 / 镜面高光的 shader 重建（仅尺寸变化时）。 */
    private void buildPlateShaders(int w, int h) {
        plateRadiusPx = dp(PLATE_RADIUS_DP);
        // 板体四周留出落影空间（视图内自洽，不被父容器裁切）
        float insetX = dp(PLATE_INSET_X_DP);
        float insetTop = dp(PLATE_INSET_TOP_DP);
        float insetBottom = dp(PLATE_INSET_BOTTOM_DP);
        plateRect.set(insetX, insetTop, w - insetX, h - insetBottom);
        platePath.reset();
        platePath.addRoundRect(plateRect, plateRadiusPx, plateRadiusPx, Path.Direction.CW);
        // 半透明白玻璃：顶部近白偏亮、中段微冷、底部沉一档，页面背景可微微透出
        int top = blend(colorPaper, colorOnPrimary, 0.34f);
        int mid = blend(colorPaper, colorIndigo, 0.075f);
        int bottom = blend(colorPaper, colorMutedInk, 0.15f);
        plateShader = new LinearGradient(0f, plateRect.top, 0f, plateRect.bottom,
                new int[]{ withAlpha(top, 236), withAlpha(mid, 222), withAlpha(bottom, 210) },
                new float[]{ 0f, 0.46f, 1f }, Shader.TileMode.CLAMP);
        plateGlossShader = new LinearGradient(0f, plateRect.top, 0f, plateRect.top + plateRect.height() * 0.46f,
                new int[]{ withAlpha(colorOnPrimary, 152), withAlpha(colorOnPrimary, 52), withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.42f, 1f }, Shader.TileMode.CLAMP);
        plateInnerShader = new LinearGradient(0f, plateRect.bottom - plateRect.height() * 0.32f, 0f, plateRect.bottom,
                new int[]{ withAlpha(colorInk, 0), withAlpha(colorInk, 38) },
                new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        plateRimShader = new LinearGradient(plateRect.left, plateRect.top, plateRect.right, plateRect.bottom,
                new int[]{ withAlpha(colorOnPrimary, 255), withAlpha(colorOnPrimary, 148), withAlpha(colorOnPrimary, 214) },
                new float[]{ 0f, 0.5f, 1f }, Shader.TileMode.CLAMP);
        plateSpecShader = new RadialGradient(0f, 0f, 1f,
                new int[]{ withAlpha(colorOnPrimary, 236), withAlpha(colorOnPrimary, 78), withAlpha(colorOnPrimary, 0) },
                new float[]{ 0f, 0.55f, 1f }, Shader.TileMode.CLAMP);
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

    private void drawDecorGlow(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        // 与焦散同一圆角裁剪路径：光斑只作圆角面板内柔和光晕，不再溢出成矩形硬边色块
        causticRect.set(plateRect);
        causticClip.reset();
        causticClip.addRoundRect(causticRect, plateRadiusPx, plateRadiusPx, Path.Direction.CW);
        int save = canvas.save();
        canvas.clipPath(causticClip);
        if (warmGlowShader != null) {
            decorPaint.setShader(warmGlowShader);
            decorPaint.setAlpha(42);
            canvas.drawCircle(plateRect.left + plateRect.width() * 0.82f,
                    plateRect.top + plateRect.height() * 0.12f,
                    Math.max(1f, plateRect.width() * 0.44f), decorPaint);
        }
        if (coolGlowShader != null) {
            decorPaint.setShader(coolGlowShader);
            decorPaint.setAlpha(78);
            canvas.drawCircle(plateRect.left + plateRect.width() * 0.14f,
                    plateRect.top + plateRect.height() * 0.86f,
                    Math.max(1f, plateRect.width() * 0.40f), decorPaint);
        }
        decorPaint.setAlpha(255);
        decorPaint.setShader(null);
        canvas.restoreToCount(save);
    }

    // ---------------- 生命周期 / 可见性 / ticker ----------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startTodayPulse();
        updateCausticVisibility();
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelTodayPulse();
        removeCallbacks(tiltRelease);
        if (netCaustic != null) netCaustic.setVisible(false, false);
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
        updateCausticVisibility();
        if (visibility == VISIBLE) {
            if (isAttachedToWindow()) startTodayPulse();
        } else {
            cancelTodayPulse();
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updateCausticVisibility();
        if (visibility == VISIBLE) {
            if (isAttachedToWindow()) startTodayPulse();
        } else {
            cancelTodayPulse();
        }
    }

    private void updateCausticVisibility() {
        boolean visible = isAttachedToWindow() && getWindowVisibility() == VISIBLE
                && getVisibility() == VISIBLE && isShown();
        if (netCaustic != null) netCaustic.setVisible(visible, false);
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
                    tiltListener.onTilt(clamp((x - halfW) / halfW, -1f, 1f),
                            clamp((y - halfH) / halfH, -1f, 1f), true);
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (touchDragging) {
                    touchDragging = false;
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
            tiltListener.onTilt(delta > 0 ? 0.55f : -0.55f, 0f, true);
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
            radiusPx = dp(CELL_BLOCK_RADIUS_DP);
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
            // 抬升影：选中块浮起，投影更实更深
            shapePaint.setShader(null);
            shapePaint.setColor(withAlpha(colorInk, 112));
            canvas.drawRoundRect(blockRect.left - dp(0.9f), blockRect.top + dp(3.0f),
                    blockRect.right + dp(0.9f), blockRect.bottom + dp(3.2f),
                    radiusPx + dp(1.2f), radiusPx + dp(1.2f), shapePaint);
            shapePaint.setColor(withAlpha(colorInk, 56));
            canvas.drawRoundRect(blockRect.left - dp(0.4f), blockRect.top + dp(1.6f),
                    blockRect.right + dp(0.4f), blockRect.bottom + dp(1.8f), radiusPx, radiusPx, shapePaint);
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

        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint countPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shapePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF blockRect = new RectF();
        private final Path blockPath = new Path();
        private LinearGradient fillShader;
        private LinearGradient glossShader;
        private LinearGradient shadeShader;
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
            float bw = Math.max(1f, w - dp(7f));
            float bh = Math.min(h - dp(4f), dp(35f));
            float left = (w - bw) / 2f;
            float top = (h - bh) / 2f;
            blockRect.set(left, top, left + bw, top + bh);
            blockRadius = dp(CELL_BLOCK_RADIUS_DP);
            blockPath.reset();
            blockPath.addRoundRect(blockRect, blockRadius, blockRadius, Path.Direction.CW);
            // 浅色板上的日期格：白色磨砂小方块（半透明白，底下水纹微微透出）
            int fillTop = blend(colorCard, colorOnPrimary, 1f);
            int fillBottom = blend(colorCard, colorPaper, 0.26f);
            fillShader = new LinearGradient(0f, blockRect.top, 0f, blockRect.bottom,
                    new int[]{ withAlpha(fillTop, 228), withAlpha(colorCard, 210), withAlpha(fillBottom, 200) },
                    new float[]{ 0f, 0.48f, 1f }, Shader.TileMode.CLAMP);
            glossShader = new LinearGradient(0f, blockRect.top, 0f,
                    blockRect.top + bh * 0.52f,
                    new int[]{ withAlpha(colorOnPrimary, 152), withAlpha(colorOnPrimary, 46), withAlpha(colorOnPrimary, 0) },
                    new float[]{ 0f, 0.45f, 1f }, Shader.TileMode.CLAMP);
            shadeShader = new LinearGradient(0f, blockRect.bottom - bh * 0.26f, 0f, blockRect.bottom,
                    new int[]{ withAlpha(colorInk, 0), withAlpha(colorInk, 30) },
                    new float[]{ 0f, 1f }, Shader.TileMode.CLAMP);
        }

        void bindEmpty() {
            date = null;
            todayFlag = false;
            recordFlag = false;
            selectedFlag = false;
            dayCount = 0;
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
            float numCy = cy - dp(3f);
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
                    shapePaint.setColor(withAlpha(colorIndigo, 30));
                    float grow = dp(1.0f);
                    canvas.drawRoundRect(blockRect.left - grow, blockRect.top - grow,
                            blockRect.right + grow, blockRect.bottom + grow,
                            blockRadius + grow, blockRadius + grow, shapePaint);
                }
                if (!selectedFlag) {
                    // 柔影：外圈环境影 + 内圈短影（浅色板上靠阴影分层，不靠描边）
                    shapePaint.setShader(null);
                    shapePaint.setColor(withAlpha(colorInk, 22));
                    canvas.drawRoundRect(blockRect.left - dp(0.6f), blockRect.top + dp(2.0f),
                            blockRect.right + dp(0.6f), blockRect.bottom + dp(2.2f),
                            blockRadius + dp(0.8f), blockRadius + dp(0.8f), shapePaint);
                    shapePaint.setColor(withAlpha(colorInk, 58));
                    canvas.drawRoundRect(blockRect.left, blockRect.top + dp(1.2f),
                            blockRect.right, blockRect.bottom + dp(1.4f),
                            blockRadius, blockRadius, shapePaint);
                    // 半透明玻璃填充
                    shapePaint.setShader(fillShader);
                    shapePaint.setAlpha(255);
                    canvas.drawRoundRect(blockRect, blockRadius, blockRadius, shapePaint);
                    shapePaint.setShader(null);
                    if (recordFlag) {
                        shapePaint.setColor(withAlpha(colorIndigoSoft, 140));
                        canvas.drawRoundRect(blockRect, blockRadius, blockRadius, shapePaint);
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
                        strokePaint.setColor(withAlpha(colorIndigo, 52));
                        strokePaint.setStrokeWidth(dp(1f));
                        canvas.drawRoundRect(blockRect, blockRadius, blockRadius, strokePaint);
                    }
                }
            }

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
                canvas.drawText(String.valueOf(dayCount), cx, cy + dp(13f), countPaint);
            }
        }
    }
}
