package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.app.DatePickerDialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatButton;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.local.DailyNoteStore;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.CommittedEntry;
import com.xy.promisepromise.model.DailyReview;
import com.xy.promisepromise.model.DrumBufferRope;
import com.xy.promisepromise.model.RecordRow;
import com.xy.promisepromise.model.Stats;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 回顾视图（PLAN-9 §4.3 / 步骤 C；PLAN-18 §2 L1「水光月镜」升级）：
 *  - 暖奶油渐变背景（ReviewBackdropDrawable：暖奶油多段渐变 + 暖色柔光团 + 缓慢横扫高光 + 番茄园叶影 + 星芒，滚动视差）；
 *  - 日历卡（GlassCalendarView #431 自绘透明板体：只剩极淡墨线 + 1px 亮边，有记录的日期格为淡蓝渐变并带缓慢扫光，
 *    轻浮 + 轻 3D 倾斜）；
 *  - 选中日摘要 3D 立体玻璃票根（切日 3D 翻牌淡入 + 数字滚动）；
 *  - 三项统计悬浮玻璃小块（错峰轻浮 + 按压回弹）；节奏与余量深色玻璃板（底色偏淡蓝紫渐变 + 印章入场增强）；
 *  - 每日记录玻璃条（立体 + 按压回弹 + 入场错峰）；今日回顾四步 3D 果冻按键 + 液态玻璃滑块；
 *  - 保留全部既有 id 与业务请求链路（sendStage / render / AppController.Listener）。
 */
public class ReviewFragment extends Fragment implements AppController.Listener, AiReviewCard.Host {

    private static final String[] STAGES = { "tracked", "recorded", "processed", "visualized" };
    private static final int[] STAGE_LABEL_RES = {
            R.string.review_stage_tracked, R.string.review_stage_recorded,
            R.string.review_stage_processed, R.string.review_stage_visualized
    };
    private static final int[] STAGE_BUTTON_IDS = {
            R.id.btn_tracked, R.id.btn_recorded, R.id.btn_processed, R.id.btn_visualized
    };
    private static final float[] CHIP_FLOAT_PERIOD_S = { 5.2f, 6.0f, 5.6f };
    private static final float[] CHIP_FLOAT_PHASE = { 0f, 2.1f, 4.2f };
    private static final float CHIP_FLOAT_DP = 1.35f;
    /** 近 N 天日均番茄数的取样天数（评估口径）。 */
    private static final int RECENT_DAYS = 7;
    /** 进度矩阵里单个活动最多画多少个圈 / 星（超出折叠成 +N）。 */
    private static final int MATRIX_MARK_MAX = 6;
    private static final float CARD_FLOAT_DP = 2.5f;
    private static final float CARD_FLOAT_PERIOD_S = 6f;
    private static final float MAX_TILT_DEG = 4f;

    private AppController controller;
    private LinearLayout recordContainer;
    private OdometerTextView statAvgDaily;
    private OdometerTextView statAvgPerActivity;
    private OdometerTextView statAvgLead;
    private TextView statAvgDailyLabel;
    private TextView statAvgPerActivityLabel;
    private TextView statAvgLeadLabel;
    private TextView rope;
    private TextView reviewStatus;
    private AppCompatButton[] stageButtons;
    private JellyButtonDrawable[] stageDrawables;
    private TabsIndicatorView stageIndicator;
    private LinearLayout stageTabs;

    private View reviewScroll;
    private View cardCalendar;
    private View statsRow;
    private View ropeCard;
    private View cardRecords;
    private View stagesCard;
    private View cardAi;
    /** 今日回顾扩展卡：跟踪 / 处理 / 可视化（进度矩阵）+ 戴明循环的评估与应用。 */
    private View cardDailyReview;
    /** 手动选日期入口（年 / 月 / 日直接挑）。 */
    private View btnPickDate;
    private TextView dailyStatPomodoros;
    private TextView dailyStatInterrupt;
    private TextView dailyStatAvg;
    private LinearLayout dailyMatrixContainer;
    private TextView tvDailyMatrixEmpty;
    private TextView tvDailyCheck;
    private EditText etDailyGain;
    private EditText etDailyImprove;
    private View btnDailyNoteSave;
    private GlassPanelDrawable dailyPanel;
    /** 清单页点某一天传过来的待显示日期（回顾页 Fragment 每次切页都重建，用它接力）。 */
    private LocalDate pendingDate;
    /** 笔记输入框当前对应的日期（换日期才重新载入，避免覆盖正在输入的内容）。 */
    private String lastNoteDate;
    /** AI 复盘卡（统计摘要 → 模型四段复盘） */
    private AiReviewCard aiCard;
    private GlassCalendarView calendar;
    /** 本轮改造 §B5：滚动停止后恢复日历花园动画（滚动期间暂停，降低滚动时的重绘压力）。 */
    private final Runnable resumeCalendar = new Runnable() {
        @Override
        public void run() {
            if (calendar != null) calendar.setAnimationsPaused(false);
            for (int i = 0; i < cardDecors.size(); i++) {
                GardenDecorView decor = cardDecors.get(i);
                if (decor != null) decor.setAnimationsPaused(false);
            }
        }
    };
    /** 本轮 §A：回顾页卡片上的微动装饰层（滚动期间与日历一起暂停）。 */
    private final List<GardenDecorView> cardDecors = new ArrayList<>();
    private TextView daySummary;
    private View daySummaryTicket;
    private OdometerTextView summaryDay;
    private TextView summaryWeekday;
    /** 上一次渲染摘要的日期（变化时播淡入 + 4dp 上移；首次不播） */
    private String lastSummaryIso;
    private boolean entered;

    /** 页面氛围背景：与清单页 / 计时页同一套暖奶油背景语言（设计稿 §3「清爽日历、玻璃化统计卡片」）。 */
    private ReviewBackdropDrawable backdrop;
    private GlassPanelDrawable calendarPanel;
    private GlassPanelDrawable ticketPanel;
    private GlassPanelDrawable ropePanel;
    private GlassPanelDrawable recordsPanel;
    private GlassPanelDrawable stagesPanel;
    private GlassPanelDrawable aiPanel;
    private GlassPanelDrawable tabsTrayPanel;
    private View[] statChips;
    private PressTarget[] fixedPressTargets;
    private final List<PressTarget> rowPressTargets = new ArrayList<PressTarget>();

    private ValueAnimator ambientAnim;
    private long ambientBaseMs;
    private float ambientSecBase;
    private float ambientSeconds;
    private PressTarget activePress;
    private float pressDownRawX;
    private float pressDownRawY;
    private final int[] locScratch = new int[2];

    /** 已经播过进场动画的记录日期（避免刷新时反复重播，SPEC §15.5） */
    private final Set<String> animatedDates = new LinkedHashSet<String>();

    /**
     * 本轮 §A：给回顾页卡片挂微动装饰层（植物 / 动物 / 光点）。
     * 装饰层以 index 0 加在卡片容器内，绘制层级落在卡片内容之下，因此压不住卡片里的文字与数字；
     * 落位用固定种子，同一张卡片每次进入的装饰位置一致。
     */
    private void applyCardDecor(View root) {
        addCardDecor(root.findViewById(R.id.day_summary_ticket),
                GardenDecorView.mask(GardenDecorView.KIND_SPARKLE),
                GardenDecorView.ANCHOR_BOTTOM_RIGHT, 21, 1, 0.65f);
        // 记录表卡是整版数据表（四列 + 多行票根），四角都被内容占满，因此不在该卡挂装饰
        addCardDecor(root.findViewById(R.id.review_stages),
                GardenDecorView.mask(GardenDecorView.KIND_SPARKLE, GardenDecorView.KIND_LEAF),
                GardenDecorView.ANCHOR_TOP_RIGHT, 31, 1, 0.75f);
        addCardDecor(root.findViewById(R.id.card_ai),
                GardenDecorView.mask(GardenDecorView.KIND_BUBBLE, GardenDecorView.KIND_LEAF),
                GardenDecorView.ANCHOR_TOP_RIGHT, 41, 1, 0.75f);
    }

    /** 挂一层卡片微动装饰；容器不是叠放容器时跳过（装饰层需要铺满卡片且不占布局流）。 */
    private void addCardDecor(View host, int kinds, int anchor, int seed, int count, float intensity) {
        GardenDecorView decor = GardenDecorView.attach(host, kinds, anchor, seed, count, intensity);
        if (decor != null) cardDecors.add(decor);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_review, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        recordContainer = v.findViewById(R.id.record_container);
        statAvgDaily = v.findViewById(R.id.stat_avg_daily);
        statAvgPerActivity = v.findViewById(R.id.stat_avg_per_activity);
        statAvgLead = v.findViewById(R.id.stat_avg_lead);
        statAvgDailyLabel = v.findViewById(R.id.stat_avg_daily_label);
        statAvgPerActivityLabel = v.findViewById(R.id.stat_avg_per_activity_label);
        statAvgLeadLabel = v.findViewById(R.id.stat_avg_lead_label);
        rope = v.findViewById(R.id.rope);
        reviewStatus = v.findViewById(R.id.review_status);
        stageIndicator = v.findViewById(R.id.stage_indicator);
        stageTabs = v.findViewById(R.id.stage_tabs);
        reviewScroll = v.findViewById(R.id.review_scroll);
        cardCalendar = v.findViewById(R.id.card_calendar);
        statsRow = v.findViewById(R.id.review_stats);
        ropeCard = v.findViewById(R.id.rope_card);
        cardRecords = v.findViewById(R.id.card_records);
        stagesCard = v.findViewById(R.id.review_stages);
        cardAi = v.findViewById(R.id.card_ai);
        calendar = v.findViewById(R.id.glass_calendar);
        daySummary = v.findViewById(R.id.tv_day_summary);
        daySummaryTicket = v.findViewById(R.id.day_summary_ticket);
        summaryDay = v.findViewById(R.id.tv_summary_day);
        summaryWeekday = v.findViewById(R.id.tv_summary_weekday);
        cardDailyReview = v.findViewById(R.id.card_daily_review);
        btnPickDate = v.findViewById(R.id.btn_pick_date);
        dailyStatPomodoros = v.findViewById(R.id.daily_stat_pomodoros);
        dailyStatInterrupt = v.findViewById(R.id.daily_stat_interrupt);
        dailyStatAvg = v.findViewById(R.id.daily_stat_avg);
        dailyMatrixContainer = v.findViewById(R.id.daily_matrix_container);
        tvDailyMatrixEmpty = v.findViewById(R.id.tv_daily_matrix_empty);
        tvDailyCheck = v.findViewById(R.id.tv_daily_check);
        etDailyGain = v.findViewById(R.id.et_daily_gain);
        etDailyImprove = v.findViewById(R.id.et_daily_improve);
        btnDailyNoteSave = v.findViewById(R.id.btn_daily_note_save);

        // 页面水光冷调背景 + 滚动视差 / 按压反馈监听
        backdrop = new ReviewBackdropDrawable(requireContext());
        v.setBackground(backdrop);
        if (reviewScroll != null) {
            reviewScroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
                @Override
                public void onScrollChange(View view, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
                    if (backdrop != null) backdrop.setScrollOffset(scrollY);
                    // 本轮改造 §B5：滚动期间暂停日历花园动画，滚动停止 160ms 后恢复
                    if (calendar != null) {
                        calendar.setAnimationsPaused(true);
                        view.removeCallbacks(resumeCalendar);
                        view.postDelayed(resumeCalendar, 160L);
                    }
                    // 本轮 §A：滚动期间同样暂停卡片微动装饰，滚动停止后随日历一起恢复
                    for (int i = 0; i < cardDecors.size(); i++) {
                        GardenDecorView decor = cardDecors.get(i);
                        if (decor != null) decor.setAnimationsPaused(true);
                    }
                }
            });
            reviewScroll.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View view, MotionEvent event) {
                    return handleScrollPressTouch(event);
                }
            });
        }

        if (statsRow instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) statsRow;
            int count = group.getChildCount();
            statChips = new View[count];
            for (int i = 0; i < count; i++) {
                statChips[i] = group.getChildAt(i);
            }
        }
        applyCardDecor(v);
        applyTicketBackgrounds();
        stageButtons = new AppCompatButton[STAGES.length];
        stageDrawables = new JellyButtonDrawable[STAGES.length];

        for (int i = 0; i < STAGES.length; i++) {
            final String stage = STAGES[i];
            AppCompatButton button = v.findViewById(STAGE_BUTTON_IDS[i]);
            stageButtons[i] = button;
            JellyButtonDrawable jelly = new JellyButtonDrawable(requireContext());
            stageDrawables[i] = jelly;
            button.setBackgroundTintList(null);
            button.setBackground(jelly);
            button.setElevation(0f);
            button.setStateListAnimator(null);
            button.setGravity(Gravity.CENTER);
            attachScaleBounce(button, 0.94f);
            button.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    sendStage(stage);
                }
            });
        }
        stageIndicator.bind(stageTabs, stageButtons);

        // AI 复盘卡：控制器负责渲染结果与调用模型，页面只提供「打开设置」入口
        aiCard = new AiReviewCard(cardAi, this);

        if (calendar != null) {
            calendar.setOnDaySelectedListener(new GlassCalendarView.OnDaySelectedListener() {
                @Override
                public void onDaySelected(LocalDate date) {
                    renderDaySummary(date);
                    renderDailyReview();
                }
            });
            calendar.setOnTiltListener(new GlassCalendarView.OnTiltListener() {
                @Override
                public void onTilt(float xNorm, float yNorm, boolean dragging) {
                    applyCardTilt(xNorm, yNorm, dragging);
                }
            });
        }

        // 手动选日期：年 / 月 / 日直接挑，不再只能一月一月翻
        if (btnPickDate != null) {
            btnPickDate.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    showDatePicker();
                }
            });
        }
        // 今日收获 / 明日改进：写进本机扩展元数据（按档案分区、按日期分键）
        if (btnDailyNoteSave != null) {
            btnDailyNoteSave.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    saveDailyNote(reviewDate().toString());
                }
            });
        }

        // 清单页点某一天 → 回顾页选中该日（Fragment 每次切页都重建，靠 MainActivity 的持有者接力）
        if (getActivity() instanceof MainActivity) {
            pendingDate = ((MainActivity) getActivity()).consumePendingReviewDate();
        }

        // 「查看历史」入口（设计稿 §3.4）：滚动到本卡的每日记录数据表，不引入新页面
        View viewHistory = v.findViewById(R.id.btn_view_history);
        if (viewHistory != null) {
            viewHistory.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    scrollToRecords();
                }
            });
        }

        v.post(new Runnable() {
            @Override
            public void run() {
                if (getView() == null || !isAdded()) return;
                playEntrance();
            }
        });
    }

    /** PLAN-18 §2 L1：回顾页各卡片改液态水光玻璃面板 / 深色水光玻璃 / 立体票根（全部保留既有 id 与 padding）。 */
    private void applyTicketBackgrounds() {
        if (getContext() == null) return;
        final android.content.Context ctx = requireContext();
        int blueSoft = ContextCompat.getColor(ctx, R.color.blue_soft);
        int statText = ContextCompat.getColor(ctx, R.color.stat_text);

        if (cardCalendar != null) {
            // 浅色透明玻璃板：日历由 GlassCalendarView 自绘（外层卡片不再叠面板）
            calendarPanel = null;
            cardCalendar.setBackground(null);
            cardCalendar.setElevation(0f);
            cardCalendar.setCameraDistance(8000f * getResources().getDisplayMetrics().density);
        }
        if (daySummaryTicket != null) {
            // 选中日摘要票根：改浅色毛玻璃（原先暖桃实底 + 番茄描边）
            ticketPanel = GlassPanelDrawable.warmWhite(ctx)
                    .setCornerRadiusDp(26f)
                    .setAccentColor(blueSoft)
                    .setRimWidthDp(1f)
                    .setShadowStrength(0.85f)
                    .setRimStrength(0.9f)
                    .setSheenEnabled(false)
                    .setPressable(true);
            daySummaryTicket.setBackground(ticketPanel);
            daySummaryTicket.setElevation(0f);
            daySummaryTicket.setCameraDistance(8000f * getResources().getDisplayMetrics().density);
        }
        GlassPanelDrawable[] chipPanels = null;
        if (statChips != null) {
            chipPanels = new GlassPanelDrawable[statChips.length];
            for (int i = 0; i < statChips.length; i++) {
                View chip = statChips[i];
                if (chip == null) continue;
                GlassPanelDrawable chipPanel = GlassPanelDrawable.warmWhite(ctx)
                        .setCornerRadiusDp(18f)
                        .setAccentColor(i == 1 ? statText : blueSoft)
                        .setRimWidthDp(1f)
                        .setShadowStrength(0.55f)
                        .setRimStrength(0.85f)
                        .setSheenEnabled(false)
                        .setPressable(true);
                chipPanels[i] = chipPanel;
                chip.setBackground(chipPanel);
                chip.setElevation(0f);
            }
        }
        if (ropeCard != null) {
            // 节奏与余量：改浅色毛玻璃（原先深蓝紫实底 + 白字）
            ropePanel = GlassPanelDrawable.warmWhite(ctx)
                    .setCornerRadiusDp(26f)
                    .setAccentColor(blueSoft)
                    .setRimWidthDp(1f)
                    .setShadowStrength(0.9f)
                    .setRimStrength(0.9f)
                    .setSheenEnabled(true)
                    .setSheenPeriodMs(7600L)
                    .setPressable(false);
            ropeCard.setBackground(ropePanel);
            ropeCard.setElevation(0f);
        }
        if (cardRecords != null) {
            recordsPanel = GlassPanelDrawable.warmWhite(ctx)
                    .setCornerRadiusDp(26f)
                    .setAccentColor(blueSoft)
                    .setRimWidthDp(1f)
                    .setShadowStrength(0.8f)
                    .setRimStrength(0.88f)
                    .setSheenEnabled(false)
                    .setPressable(false);
            cardRecords.setBackground(recordsPanel);
            cardRecords.setElevation(0f);
        }
        if (stagesCard != null) {
            stagesPanel = GlassPanelDrawable.warmWhite(ctx)
                    .setCornerRadiusDp(26f)
                    .setAccentColor(blueSoft)
                    .setRimWidthDp(1f)
                    .setShadowStrength(0.8f)
                    .setRimStrength(0.88f)
                    .setSheenEnabled(false)
                    .setPressable(false);
            stagesCard.setBackground(stagesPanel);
            stagesCard.setElevation(0f);
        }
        if (cardDailyReview != null) {
            // 今日回顾扩展卡：与其它回顾卡同一套浅色毛玻璃语言
            dailyPanel = GlassPanelDrawable.warmWhite(ctx)
                    .setCornerRadiusDp(26f)
                    .setAccentColor(blueSoft)
                    .setRimWidthDp(1f)
                    .setShadowStrength(0.8f)
                    .setRimStrength(0.88f)
                    .setSheenEnabled(false)
                    .setPressable(false);
            cardDailyReview.setBackground(dailyPanel);
            cardDailyReview.setElevation(0f);
        }
        if (cardAi != null) {
            // AI 复盘卡沿用回顾页玻璃面板语言：accent 用淡蓝（与其它回顾卡一致，星芒图标用 stat_text 区分）
            aiPanel = GlassPanelDrawable.warmWhite(ctx)
                    .setCornerRadiusDp(26f)
                    .setAccentColor(blueSoft)
                    .setRimWidthDp(1f)
                    .setShadowStrength(0.8f)
                    .setRimStrength(0.88f)
                    .setSheenEnabled(false)
                    .setPressable(false);
            cardAi.setBackground(aiPanel);
            cardAi.setElevation(0f);
        }
        if (stageTabs != null) {
            tabsTrayPanel = GlassPanelDrawable.warmWhite(ctx)
                    .setCornerRadiusDp(18f)
                    .setFillAlpha(196)
                    .setAccentColor(blueSoft)
                    .setRimWidthDp(1f)
                    .setShadowStrength(0.45f)
                    .setRimStrength(0.8f)
                    .setSheenEnabled(false)
                    .setPressable(false);
            stageTabs.setBackground(tabsTrayPanel);
            stageTabs.setElevation(0f);
        }

        // 非可点击卡片的按压反馈目标（由 review_scroll 统一命中判定）
        int fixedCount = (daySummaryTicket != null ? 1 : 0) + (statChips != null ? statChips.length : 0);
        if (fixedCount > 0) {
            fixedPressTargets = new PressTarget[fixedCount];
            int idx = 0;
            if (daySummaryTicket != null) {
                fixedPressTargets[idx++] = new PressTarget(daySummaryTicket, ticketPanel, 0.975f);
            }
            if (statChips != null) {
                for (int i = 0; i < statChips.length; i++) {
                    if (statChips[i] != null && chipPanels != null) {
                        fixedPressTargets[idx++] = new PressTarget(statChips[i], chipPanels[i], 0.95f);
                    }
                }
            }
        }
    }

    /** 页面进入：页头 / 日历板 / 摘要 / 统计 / 票根 / 记录 / 四步错峰 3D 上浮淡入，玻璃面板高光扫过一次（尊重系统动画开关）。 */
    private void playEntrance() {
        if (entered || getView() == null) return;
        entered = true;
        Motion.enterUp3D(cardCalendar, 40L, 18f, 0.96f, 8f, 460L);
        Motion.enterUp3D(daySummaryTicket, 140L, 12f, 0.95f, 7f, 420L);
        if (statChips != null) {
            for (int i = 0; i < statChips.length; i++) {
                if (statChips[i] == null) continue;
                Motion.enterUp3D(statChips[i], 190L + i * 48L, 14f, 0.94f, 7f, 420L);
            }
        }
        Motion.enterUp3D(ropeCard, 330L);
        Motion.enterUp3D(cardRecords, 380L);
        Motion.enterUp3D(stagesCard, 430L);
        if (stageButtons != null) {
            for (int i = 0; i < stageButtons.length; i++) {
                Motion.enterUp3D(stageButtons[i], 480L + i * 44L, 10f, 0.92f, 6f, 380L);
            }
        }
        if (cardCalendar != null) {
            cardCalendar.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (getView() == null) return;
                    Motion.sheen(cardCalendar, 28f);
                    if (ropeCard != null) {
                        Motion.sheen(ropeCard, 26f);
                    }
                }
            }, 120L);
        }
        if (getView() != null) {
            getView().postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (getView() == null) return;
                    startAmbient();
                }
            }, 820L);
        }
    }

    // ---------------- 轻浮 / 倾斜 / 按压反馈 ----------------

    private void startAmbient() {
        if (getView() == null || getContext() == null || !Motion.animationsEnabled(requireContext())) {
            resetAmbientTranslation();
            return;
        }
        if (ambientAnim != null) return;
        ambientBaseMs = SystemClock.uptimeMillis();
        ambientSeconds = ambientSecBase;
        ambientAnim = ValueAnimator.ofFloat(0f, 1f);
        ambientAnim.setDuration(1000L);
        ambientAnim.setRepeatCount(ValueAnimator.INFINITE);
        ambientAnim.setInterpolator(new LinearInterpolator());
        ambientAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                ambientSeconds = ambientSecBase + (SystemClock.uptimeMillis() - ambientBaseMs) / 1000f;
                applyAmbient(ambientSeconds);
            }
        });
        ambientAnim.start();
    }

    private void applyAmbient(float t) {
        final float density = getResources().getDisplayMetrics().density;
        if (cardCalendar != null) {
            cardCalendar.setTranslationY((float) Math.sin(2.0 * Math.PI * t / CARD_FLOAT_PERIOD_S)
                    * CARD_FLOAT_DP * density);
        }
        if (statChips != null) {
            for (int i = 0; i < statChips.length && i < CHIP_FLOAT_PERIOD_S.length; i++) {
                View chip = statChips[i];
                if (chip == null) continue;
                chip.setTranslationY((float) Math.sin(2.0 * Math.PI * t / CHIP_FLOAT_PERIOD_S[i]
                        + CHIP_FLOAT_PHASE[i]) * CHIP_FLOAT_DP * density);
            }
        }
    }

    private void stopAmbient() {
        if (ambientAnim != null) {
            ambientSecBase = ambientSeconds;
            ambientAnim.cancel();
            ambientAnim = null;
        }
        resetAmbientTranslation();
    }

    private void resetAmbientTranslation() {
        if (cardCalendar != null) cardCalendar.setTranslationY(0f);
        if (statChips != null) {
            for (int i = 0; i < statChips.length; i++) {
                if (statChips[i] != null) statChips[i].setTranslationY(0f);
            }
        }
    }

    /** 拖动 / 切月时日历玻璃板轻 3D 倾斜（rotationX/Y ≤ 4°，松手弹簧回弹；纯视觉）。 */
    private void applyCardTilt(float xNorm, float yNorm, boolean dragging) {
        if (cardCalendar == null || getContext() == null) return;
        if (!Motion.animationsEnabled(requireContext())) return;
        final float density = getResources().getDisplayMetrics().density;
        cardCalendar.setCameraDistance(8000f * density);
        cardCalendar.animate().cancel();
        if (dragging) {
            cardCalendar.setRotationY(clampNorm(xNorm) * MAX_TILT_DEG);
            cardCalendar.setRotationX(clampNorm(-yNorm) * MAX_TILT_DEG);
        } else {
            cardCalendar.animate()
                    .rotationX(0f)
                    .rotationY(0f)
                    .setDuration(380L)
                    .setInterpolator(Motion.springInterpolator())
                    .start();
        }
    }

    private static float clampNorm(float value) {
        return Math.max(-1f, Math.min(1f, value));
    }

    /** 非可点击卡片的按压反弹：由 review_scroll 的触摸流做命中判定（不影响滚动与可点击子控件）。 */
    private boolean handleScrollPressTouch(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            pressDownRawX = event.getRawX();
            pressDownRawY = event.getRawY();
            releaseActivePress();
            PressTarget target = findPressTarget(pressDownRawX, pressDownRawY);
            if (target != null) {
                activePress = target;
                applyPressVisual(target, true);
            }
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (activePress != null) {
                float dx = event.getRawX() - pressDownRawX;
                float dy = event.getRawY() - pressDownRawY;
                float slop = 14f * getResources().getDisplayMetrics().density;
                if (dx * dx + dy * dy > slop * slop) releaseActivePress();
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
                || action == MotionEvent.ACTION_POINTER_UP) {
            releaseActivePress();
        }
        return false;
    }

    private PressTarget findPressTarget(float rawX, float rawY) {
        for (int i = rowPressTargets.size() - 1; i >= 0; i--) {
            PressTarget target = rowPressTargets.get(i);
            if (target != null && containsPoint(target.view, rawX, rawY)) return target;
        }
        if (fixedPressTargets != null) {
            for (int i = fixedPressTargets.length - 1; i >= 0; i--) {
                PressTarget target = fixedPressTargets[i];
                if (target != null && containsPoint(target.view, rawX, rawY)) return target;
            }
        }
        return null;
    }

    private boolean containsPoint(View view, float rawX, float rawY) {
        if (view == null || view.getVisibility() != View.VISIBLE || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return false;
        }
        view.getLocationOnScreen(locScratch);
        return rawX >= locScratch[0] && rawX <= locScratch[0] + view.getWidth()
                && rawY >= locScratch[1] && rawY <= locScratch[1] + view.getHeight();
    }

    private void applyPressVisual(PressTarget target, boolean down) {
        View view = target.view;
        if (view == null) return;
        boolean anim = getContext() != null && Motion.animationsEnabled(requireContext());
        if (down) {
            if (anim) {
                view.animate().cancel();
                view.animate()
                        .scaleX(target.scale)
                        .scaleY(target.scale)
                        .setDuration(110L)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            }
            if (target.panel != null) target.panel.setPressedState(true);
        } else {
            if (anim) {
                view.animate().cancel();
                view.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(380L)
                        .setInterpolator(Motion.springInterpolator())
                        .start();
            } else {
                view.setScaleX(1f);
                view.setScaleY(1f);
            }
            if (target.panel != null) target.panel.setPressedState(false);
        }
    }

    private void releaseActivePress() {
        if (activePress != null) {
            applyPressVisual(activePress, false);
            activePress = null;
        }
    }

    /** 可点击按键的按压缩放回弹（不拦截点击；尊重动画开关）。 */
    private void attachScaleBounce(final View view, final float pressedScale) {
        if (view == null) return;
        view.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                if (!v.isEnabled()) return false;
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    if (Motion.animationsEnabled(v.getContext())) {
                        v.animate().cancel();
                        v.animate().scaleX(pressedScale).scaleY(pressedScale)
                                .setDuration(100L)
                                .setInterpolator(new DecelerateInterpolator())
                                .start();
                    }
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    if (Motion.animationsEnabled(v.getContext())) {
                        v.animate().cancel();
                        v.animate().scaleX(1f).scaleY(1f)
                                .setDuration(400L)
                                .setInterpolator(Motion.springInterpolator())
                                .start();
                    } else {
                        v.setScaleX(1f);
                        v.setScaleY(1f);
                    }
                }
                return false;
            }
        });
    }

    @Override
    public void onStart() {
        super.onStart();
        if (backdrop != null) backdrop.setVisible(true, false);
        if (calendarPanel != null) calendarPanel.setVisible(true, false);
        if (ropePanel != null) ropePanel.setVisible(true, false);
        controller = ((MainActivity) requireActivity()).controller();
        controller.addListener(this);
        if (aiCard != null) aiCard.attach(controller);
        controller.refreshReview();
        render();
        if (entered) startAmbient();
    }

    @Override
    public void onStop() {
        super.onStop();
        stopAmbient();
        if (backdrop != null) backdrop.setVisible(false, false);
        if (calendarPanel != null) calendarPanel.stop();
        if (ropePanel != null) ropePanel.stop();
        if (stageDrawables != null) {
            for (int i = 0; i < stageDrawables.length; i++) {
                if (stageDrawables[i] != null) stageDrawables[i].stop();
            }
        }
        if (controller != null) {
            controller.removeListener(this);
        }
    }

    @Override
    public void onDestroyView() {
        stopAmbient();
        releaseActivePress();
        if (backdrop != null) {
            backdrop.setVisible(false, false);
        }
        if (reviewScroll != null) {
            reviewScroll.setOnScrollChangeListener(null);
            reviewScroll.setOnTouchListener(null);
            reviewScroll.removeCallbacks(resumeCalendar);
        }
        if (stageDrawables != null) {
            for (int i = 0; i < stageDrawables.length; i++) {
                if (stageDrawables[i] != null) stageDrawables[i].stop();
            }
        }
        rowPressTargets.clear();
        fixedPressTargets = null;
        cardDecors.clear();
        if (aiCard != null) {
            aiCard.release();
            aiCard = null;
        }
        cardAi = null;
        statChips = null;
        stageDrawables = null;
        stageButtons = null;
        backdrop = null;
        calendarPanel = null;
        ticketPanel = null;
        ropePanel = null;
        recordsPanel = null;
        stagesPanel = null;
        aiPanel = null;
        tabsTrayPanel = null;
        entered = false;
        lastSummaryIso = null;
        animatedDates.clear();
        super.onDestroyView();
    }

    @Override
    public void onChanged() {
        render();
    }

    @Override
    public void onError(String message) {
        Ui.show(getView(), message);
    }

    @Override
    public void onNotice(String message) {
        Ui.show(getView(), message);
    }

    private void render() {
        List<RecordRow> rows = controller.records();
        renderRecords(rows);
        renderStats();
        renderStages();
        renderCalendar(rows);
        // 清单页点某一天传过来的日期：日历就位后选中该日
        if (pendingDate != null && calendar != null) {
            LocalDate target = pendingDate;
            pendingDate = null;
            calendar.selectDate(target);
        }
        renderDailyReview();
        // AI 复盘结果按档案存放：切换档案后这里读到的是本档案自己的分析
        if (aiCard != null) aiCard.refresh();
    }

    private void renderRecords(List<RecordRow> rows) {
        recordContainer.removeAllViews();
        rowPressTargets.clear();
        releaseActivePress();
        if (rows == null || rows.isEmpty()) {
            EmptyStateView empty = new EmptyStateView(requireContext());
            empty.bind(R.drawable.empty_review,
                    getString(R.string.review_empty),
                    getString(R.string.review_empty_action),
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            scrollToStages();
                        }
                    });
            recordContainer.addView(empty);
            return;
        }
        final android.content.Context ctx = requireContext();
        int blueSoftColor = ContextCompat.getColor(ctx, R.color.blue_soft);
        int newIndex = Integer.MAX_VALUE;
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (RecordRow row : rows) {
            View item = inflater.inflate(R.layout.item_record, recordContainer, false);
            ((TextView) item.findViewById(R.id.col_date)).setText(row.date);
            ((TextView) item.findViewById(R.id.col_pomodoros)).setText(String.valueOf(row.pomodoros));
            ((TextView) item.findViewById(R.id.col_error)).setText(String.valueOf(row.estimateError));
            ((TextView) item.findViewById(R.id.col_reestimates)).setText(String.valueOf(row.reestimates));
            GlassPanelDrawable rowPanel = GlassPanelDrawable.warmWhite(ctx)
                    .setCornerRadiusDp(14f)
                    .setFillAlpha(202)
                    .setAccentColor(blueSoftColor)
                    .setRimWidthDp(1f)
                    .setShadowStrength(0.45f)
                    .setRimStrength(0.8f)
                    .setSheenEnabled(false)
                    .setPressable(true);
            item.setBackground(rowPanel);
            item.setElevation(0f);
            rowPressTargets.add(new PressTarget(item, rowPanel, 0.975f));
            recordContainer.addView(item);
            if (!animatedDates.contains(row.date)) {
                animatedDates.add(row.date);
                newIndex = Math.min(newIndex, recordContainer.getChildCount() - 1);
            }
        }
        if (newIndex < recordContainer.getChildCount()) {
            int count = recordContainer.getChildCount();
            for (int i = newIndex; i < count; i++) {
                View child = recordContainer.getChildAt(i);
                Motion.enterUp3D(child, (i - newIndex) * 55L, 14f, 0.94f, 7f, 420L);
            }
        }
    }

    /** 「查看历史」入口：把「每日记录」数据表滚到视口上部（不引入新页面，不新增业务功能）。 */
    private void scrollToRecords() {
        if (reviewScroll == null || cardRecords == null) return;
        if (!(reviewScroll instanceof ViewGroup)) return;
        View content = ((ViewGroup) reviewScroll).getChildAt(0);
        if (content == null) return;
        int target = cardRecords.getTop();
        int max = Math.max(0, content.getHeight() - reviewScroll.getHeight());
        target = Math.max(0, Math.min(target, max));
        reviewScroll.scrollTo(0, target);
    }

    /** 滚动到「今日回顾」四阶段分区（空状态的主行动按钮） */
    private void scrollToStages() {
        View scroll = requireView().findViewById(R.id.review_scroll);
        View stages = requireView().findViewById(R.id.review_stages);
        if (scroll == null || stages == null) return;
        scroll.scrollTo(0, stages.getTop());
    }

    private void renderStats() {
        Stats s = controller.stats();
        if (s == null) {
            applyStat(statAvgDaily, statAvgDailyLabel, getString(R.string.review_stat_pending));
            applyStat(statAvgPerActivity, statAvgPerActivityLabel,
                    getString(R.string.review_stat_per_activity_pending));
            applyStat(statAvgLead, statAvgLeadLabel, getString(R.string.review_stat_lead_pending));
            rope.setText(R.string.review_rope_pending);
            return;
        }
        applyStat(statAvgDaily, statAvgDailyLabel,
                getString(R.string.review_stat_daily, trim(s.avgDailyPomodoros)));
        applyStat(statAvgPerActivity, statAvgPerActivityLabel,
                getString(R.string.review_stat_per_activity, trim(s.avgPomodorosPerActivity)));
        applyStat(statAvgLead, statAvgLeadLabel,
                getString(R.string.review_stat_lead, trim(s.avgLeadTimeDays)));

        DrumBufferRope r = s.drumBufferRope;
        rope.setText(buildRopeText(r));
    }

    /**
     * 状态词 UI 本地化（PLAN-9 §4.3 / SPEC §20.7）：只改显示文案，不改 DrumBufferRope 的 status key 与 statusLabel 语义。
     */
    private String ropeStatus(String status) {
        if (DrumBufferRope.SURPLUS.equals(status)) return getString(R.string.review_status_surplus);
        if (DrumBufferRope.SCARCE.equals(status)) return getString(R.string.review_status_scarce);
        return getString(R.string.review_status_balanced);
    }

    /**
     * 「节奏与余量」正文着色：关键数字用 stat_text 强调，状态词用 ink，其余沿用 muted_ink。
     * 按模板占位符序号（%1$s…%6$d）定位字段，避免按字面回搜数字造成误命中。
     * 依据：需求 3.2「关键数字用 tomato_text 或 stat_text 小面积强调」。
     */
    private CharSequence buildRopeText(DrumBufferRope r) {
        String template = getString(R.string.review_rope_fmt);
        Object[] args = new Object[] {
                trim(r.drum), Integer.valueOf(r.buffer), Integer.valueOf((int) Math.round(r.target)),
                Integer.valueOf(r.bufferDays), ropeStatus(r.status), Integer.valueOf(r.todayPomodoros)
        };
        StringBuilder text = new StringBuilder();
        List<int[]> accentRanges = new ArrayList<int[]>();
        List<int[]> inkRanges = new ArrayList<int[]>();
        int i = 0;
        int len = template.length();
        while (i < len) {
            char c = template.charAt(i);
            if (c == '%' && i + 1 < len && Character.isDigit(template.charAt(i + 1))) {
                int j = i + 1;
                int index = 0;
                while (j < len && Character.isDigit(template.charAt(j))) {
                    index = index * 10 + (template.charAt(j) - '0');
                    j++;
                }
                // 模板形如 %1$s / %2$d：序号与类型符之间可能有 '$' 分隔符
                if (j < len && template.charAt(j) == '$') j++;
                if (j < len && (template.charAt(j) == 's' || template.charAt(j) == 'd')) {
                    char type = template.charAt(j);
                    Object value = (index >= 1 && index <= args.length) ? args[index - 1] : "";
                    String piece = (type == 'd')
                            ? String.valueOf(((Number) value).intValue())
                            : String.valueOf(value);
                    int start = text.length();
                    text.append(piece);
                    if (index == 1 || index == 2 || index == 3 || index == 6) {
                        accentRanges.add(new int[] { start, text.length() });
                    } else if (index == 5) {
                        inkRanges.add(new int[] { start, text.length() });
                    }
                    i = j + 1;
                    continue;
                }
            }
            text.append(c);
            i++;
        }
        SpannableString out = new SpannableString(text.toString());
        int accent = ContextCompat.getColor(requireContext(), R.color.stat_text);
        int ink = ContextCompat.getColor(requireContext(), R.color.ink);
        for (int[] range : accentRanges) {
            out.setSpan(new ForegroundColorSpan(accent), range[0], range[1],
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        for (int[] range : inkRanges) {
            out.setSpan(new ForegroundColorSpan(ink), range[0], range[1],
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return out;
    }

    /** 刷新日历数据（有记录日期标记 + 今天）并同步当日摘要 */
    private void renderCalendar(List<RecordRow> rows) {
        if (calendar == null) return;
        AppState state = controller.state();
        String todayIso = (state != null && state.today != null && !state.today.date.isEmpty())
                ? state.today.date : null;
        Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        if (rows != null) {
            for (RecordRow row : rows) {
                if (row != null && row.date != null && !row.date.isEmpty()) {
                    counts.put(row.date, row.pomodoros);
                }
            }
        }
        calendar.setDayCounts(counts);
        calendar.setRecords(rows, todayIso);
        renderDaySummary(calendar.getSelectedDate());
    }

    /** 当日摘要：番茄数 / 预估偏差 / 追加预估次数 / 回顾四步完成情况；无记录显示空态文案。 */
    private void renderDaySummary(LocalDate date) {
        if (daySummary == null || date == null || controller == null) return;
        String iso = date.toString();
        RecordRow found = null;
        List<RecordRow> rows = controller.records();
        if (rows != null) {
            for (RecordRow row : rows) {
                if (row != null && iso.equals(row.date)) {
                    found = row;
                    break;
                }
            }
        }
        boolean first = lastSummaryIso == null;
        boolean changed = !first && !lastSummaryIso.equals(iso);
        lastSummaryIso = iso;
        boolean anim = changed && getContext() != null && Motion.animationsEnabled(requireContext());
        if (summaryDay != null) {
            summaryDay.setNumber(String.valueOf(date.getDayOfMonth()), anim);
        }
        if (summaryWeekday != null) summaryWeekday.setText(weekdayLabel(date));
        String text;
        if (found == null) {
            text = getString(R.string.review_ticket_empty);
            daySummary.setContentDescription(getString(R.string.review_day_empty_fmt, iso));
        } else {
            int done = stagesDone(found);
            text = getString(R.string.review_ticket_pomodoros_fmt, found.pomodoros, done);
            daySummary.setContentDescription(getString(R.string.review_day_summary_fmt, iso, found.pomodoros,
                    found.estimateError, found.reestimates, done));
        }
        daySummary.setText(text);
        // 选中日期切换：摘要文字淡入 + 4dp 上移 + 票根 3D 翻牌淡入（一次；尊重系统动画开关）
        if (anim) {
            float offset = 4f * getResources().getDisplayMetrics().density;
            daySummary.animate().cancel();
            daySummary.setAlpha(0f);
            daySummary.setTranslationY(offset);
            daySummary.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(260L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        } else if (first) {
            daySummary.setAlpha(1f);
            daySummary.setTranslationY(0f);
        }
        if (daySummaryTicket != null) {
            if (changed) {
                daySummaryTicket.animate().cancel();
                if (anim) {
                    float density = getResources().getDisplayMetrics().density;
                    daySummaryTicket.setCameraDistance(8000f * density);
                    daySummaryTicket.setRotationY(24f);
                    daySummaryTicket.setAlpha(0.35f);
                    daySummaryTicket.animate()
                            .rotationY(0f)
                            .alpha(1f)
                            .setDuration(340L)
                            .setInterpolator(Motion.springInterpolator())
                            .start();
                } else {
                    daySummaryTicket.setRotationY(0f);
                    daySummaryTicket.setAlpha(1f);
                }
            } else if (first) {
                daySummaryTicket.setRotationY(0f);
                daySummaryTicket.setAlpha(1f);
            }
        }
    }

    /** 回顾页当前选中的日期（没有则今天）。 */
    private LocalDate reviewDate() {
        if (calendar != null) {
            LocalDate date = calendar.getSelectedDate();
            if (date != null) return date;
        }
        return LocalDate.now();
    }

    /** 手动选日期：年 / 月 / 日直接挑，不再只能一月一月翻。 */
    private void showDatePicker() {
        if (getContext() == null || calendar == null) return;
        final LocalDate base = reviewDate();
        new DatePickerDialog(requireContext(), new DatePickerDialog.OnDateSetListener() {
            @Override
            public void onDateSet(DatePicker view, int year, int month, int dayOfMonth) {
                if (calendar == null) return;
                calendar.selectDate(LocalDate.of(year, month + 1, dayOfMonth));
            }
        }, base.getYear(), base.getMonthValue() - 1, base.getDayOfMonth()).show();
    }

    /**
     * 今日回顾扩展（口径来自《番茄工作法图解》）：
     *  跟踪 = 完成番茄数与中断次数；处理 = 每番茄平均中断次数；
     *  可视化 = 承诺 × 活动 进度矩阵（早晨画圈＝承诺，晚上画星＝完成，空圈偏多＝预估过高）；
     *  戴明循环的评估 = 承诺完成率与高估活动数；应用 = 今日收获与明日改进。
     */
    private void renderDailyReview() {
        if (cardDailyReview == null || controller == null) return;
        AppState state = controller.state();
        if (state == null) return;
        LocalDate date = reviewDate();
        boolean isToday = date.equals(LocalDate.now());
        String dateIso = date.toString();

        List<CommittedEntry> committed = (state.today == null) ? null : state.today.committed;
        RecordRow row = findRecord(dateIso);
        int pomodoros = isToday
                ? (state.today == null ? 0 : state.today.pomodorosCompleted)
                : (row == null ? 0 : row.pomodoros);
        int interrupts = 0;
        if (isToday) {
            if (committed != null) {
                for (CommittedEntry e : committed) {
                    if (e == null) continue;
                    interrupts += e.internalMarks.size() + e.externalMarks.size();
                }
            }
            if (state.timer != null) interrupts += state.timer.voidedCount;
        }
        if (dailyStatPomodoros != null) dailyStatPomodoros.setText(String.valueOf(pomodoros));
        if (dailyStatInterrupt != null) {
            dailyStatInterrupt.setText(isToday ? String.valueOf(interrupts) : "—");
        }
        if (dailyStatAvg != null) {
            dailyStatAvg.setText(isToday && pomodoros > 0
                    ? String.format(java.util.Locale.US, "%.1f", (double) interrupts / pomodoros)
                    : "—");
        }

        renderDailyMatrix(committed, isToday);

        if (tvDailyCheck != null) {
            if (isToday) {
                List<DailyReview.Row> rows = DailyReview.rows(committed);
                tvDailyCheck.setText(getString(R.string.review_daily_check_fmt,
                        DailyReview.completionRatePercent(committed),
                        DailyReview.overestimatedCount(rows),
                        RECENT_DAYS, trim(recentDailyAverage())));
            } else if (row != null) {
                tvDailyCheck.setText(getString(R.string.review_daily_check_other,
                        row.pomodoros, row.estimateError, row.reestimates));
            } else {
                tvDailyCheck.setText(R.string.review_daily_check_empty);
            }
        }
        loadNoteFields(dateIso);
    }

    /** 进度矩阵：每条承诺一行（★ 已完成的番茄 / ○ 还没消耗的预估格；空圈偏多标「高估」）。 */
    private void renderDailyMatrix(List<CommittedEntry> committed, boolean isToday) {
        if (dailyMatrixContainer == null) return;
        dailyMatrixContainer.removeAllViews();
        if (tvDailyMatrixEmpty != null) tvDailyMatrixEmpty.setVisibility(View.GONE);
        if (!isToday) {
            if (tvDailyMatrixEmpty != null) {
                tvDailyMatrixEmpty.setVisibility(View.VISIBLE);
                tvDailyMatrixEmpty.setText(R.string.review_daily_not_today);
            }
            return;
        }
        List<DailyReview.Row> rows = DailyReview.rows(committed);
        if (rows.isEmpty()) {
            if (tvDailyMatrixEmpty != null) {
                tvDailyMatrixEmpty.setVisibility(View.VISIBLE);
                tvDailyMatrixEmpty.setText(R.string.review_daily_matrix_empty);
            }
            return;
        }
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (DailyReview.Row row : rows) {
            View item = inflater.inflate(R.layout.item_review_matrix, dailyMatrixContainer, false);
            TextView title = (TextView) item.findViewById(R.id.matrix_title);
            TextView marks = (TextView) item.findViewById(R.id.matrix_marks);
            TextView flag = (TextView) item.findViewById(R.id.matrix_flag);
            if (title != null) title.setText(row.title);
            if (marks != null) marks.setText(marksOf(row));
            if (flag != null) flag.setVisibility(row.overestimated() ? View.VISIBLE : View.GONE);
            dailyMatrixContainer.addView(item);
        }
    }

    /** 矩阵标记：★ 已完成的番茄 + ○ 还没消耗的预估格（超过上限折叠成 +N）。 */
    private String marksOf(DailyReview.Row row) {
        StringBuilder sb = new StringBuilder();
        int stars = Math.min(row.stars, MATRIX_MARK_MAX);
        for (int i = 0; i < stars; i++) sb.append(getString(R.string.review_daily_star));
        if (row.stars > MATRIX_MARK_MAX) sb.append('+').append(row.stars - MATRIX_MARK_MAX);
        int circles = Math.min(row.circles, MATRIX_MARK_MAX);
        for (int i = 0; i < circles; i++) sb.append(getString(R.string.review_daily_circle));
        if (row.circles > MATRIX_MARK_MAX) sb.append('+').append(row.circles - MATRIX_MARK_MAX);
        return sb.toString();
    }

    /** 某一天的记录行。 */
    private RecordRow findRecord(String iso) {
        List<RecordRow> rows = controller.records();
        if (rows == null) return null;
        for (RecordRow row : rows) {
            if (row != null && iso.equals(row.date)) return row;
        }
        return null;
    }

    /** 近 N 天日均番茄数（含今天）。 */
    private double recentDailyAverage() {
        List<RecordRow> rows = controller.records();
        if (rows == null || rows.isEmpty()) return 0d;
        int sum = 0;
        int count = 0;
        for (int i = 0; i < rows.size() && count < RECENT_DAYS; i++) {
            RecordRow row = rows.get(i);
            if (row == null) continue;
            sum += row.pomodoros;
            count++;
        }
        if (count == 0) return 0d;
        return (double) sum / count;
    }

    /** 载入某一天的「今日收获 / 明日改进」（换日期才重载，不覆盖正在输入的内容）。 */
    private void loadNoteFields(String dateIso) {
        if (etDailyGain == null || etDailyImprove == null || controller == null) return;
        if (dateIso.equals(lastNoteDate)) return;
        lastNoteDate = dateIso;
        Map<String, Object> note = noteStore().load(dateIso);
        etDailyGain.setText(String.valueOf(note.get("gain")));
        etDailyImprove.setText(String.valueOf(note.get("improve")));
    }

    /** 保存「今日收获 / 明日改进」。 */
    private void saveDailyNote(String dateIso) {
        if (controller == null) return;
        String gain = etDailyGain == null ? "" : etDailyGain.getText().toString().trim();
        String improve = etDailyImprove == null ? "" : etDailyImprove.getText().toString().trim();
        noteStore().save(dateIso, gain, improve);
        feedback(getString(R.string.review_daily_saved));
    }

    private DailyNoteStore noteStore() {
        return new DailyNoteStore(controller.localStore());
    }

    /** 选中日摘要左侧的星期标签（沿用 calendar_weekdays 顺序，周日=0）。 */
    private String weekdayLabel(LocalDate date) {
        String[] weekdays = getResources().getString(R.string.calendar_weekdays).split(",");
        int wd = date.getDayOfWeek().getValue() % 7;
        String wdName = (wd >= 0 && wd < weekdays.length) ? weekdays[wd].trim() : "";
        return getString(R.string.review_ticket_weekday_fmt, wdName);
    }

    private int stagesDone(RecordRow row) {
        int done = 0;
        for (String stage : STAGES) {
            if (row.stageDone(stage)) done++;
        }
        return done;
    }

    /** lucian #426 三格统计：把「标签：数值」拆成小标注 + 大号无衬线滚动数字。 */
    private void applyStat(OdometerTextView valueView, TextView labelView, String full) {
        String label = "";
        String value = full == null ? "" : full;
        int split = value.indexOf('：');
        if (split < 0) split = value.indexOf(':');
        if (split >= 0) {
            label = value.substring(0, split);
            value = value.substring(split + 1).trim();
        }
        labelView.setText(label);
        valueView.setContentDescription(full);
        valueView.setNumber(value, true);
    }

    private void renderStages() {
        RecordRow today = controller.todayRecord();
        int done = 0;
        int activeIndex = -1;
        for (int i = 0; i < STAGES.length; i++) {
            boolean finished = today != null && today.stageDone(STAGES[i]);
            if (finished) {
                done++;
                activeIndex = i;
            }
            AppCompatButton button = stageButtons[i];
            String label = getString(STAGE_LABEL_RES[i]);
            int num = i + 1;
            button.setText(finished
                    ? getString(R.string.review_stage_numbered_done, num, label)
                    : getString(R.string.review_stage_numbered, num, label));
            button.setSelected(finished);
            styleStageButton(button, finished);
        }
        // lucian #416：下划线滑块移到最后完成的步骤（尚未完成则隐藏）
        if (stageIndicator != null) {
            stageIndicator.setActive(activeIndex, true);
        }
        if (done == STAGES.length) {
            reviewStatus.setText(R.string.review_status_done);
        } else if (done > 0) {
            reviewStatus.setText(getString(R.string.review_status_progress, done));
        } else {
            reviewStatus.setText(R.string.review_status_idle);
        }
    }

    /** 编辑风步骤：完成 = 墨色加粗（并同步果冻按键选中态），未完成 = 次要文字 */
    private void styleStageButton(AppCompatButton button, boolean finished) {
        if (finished) {
            button.setTextColor(ContextCompat.getColor(requireContext(), R.color.ink));
            button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        } else {
            button.setTextColor(ContextCompat.getColor(requireContext(), R.color.muted_ink));
            button.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
        }
    }

    private void sendStage(String stage) {
        AppState state = controller.state();
        String date = (state != null && state.today != null && !state.today.date.isEmpty())
                ? state.today.date : null;
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        if (date != null) {
            body.put("date", date);
        }
        body.put("stage", stage);
        controller.write("POST", "/api/review", body);
        feedback(getString(R.string.review_stage_sent, stageLabel(stage)));
    }

    private String stageLabel(String stage) {
        for (int i = 0; i < STAGES.length; i++) {
            if (STAGES[i].equals(stage)) return getString(STAGE_LABEL_RES[i]);
        }
        return stage;
    }

    private static String trim(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.0001) {
            return String.valueOf((long) Math.rint(v));
        }
        return String.format(java.util.Locale.US, "%.2f", v);
    }

    private void feedback(String message) {
        if (message == null || message.isEmpty()) return;
        Ui.show(getView(), message);
    }

    /** AI 复盘卡：打开「AI 分析设置」子页（填模型接口地址、模型名与 API Key）。 */
    @Override
    public void openAiSettings() {
        if (!isAdded()) return;
        MainActivity activity = (MainActivity) requireActivity();
        activity.showAiSettings();
    }

    /** 可按压目标（非可点击卡片）：view + 面板 Drawable + 按压缩放。 */
    private static final class PressTarget {
        final View view;
        final GlassPanelDrawable panel;
        final float scale;

        PressTarget(View view, GlassPanelDrawable panel, float scale) {
            this.view = view;
            this.panel = panel;
            this.scale = scale;
        }
    }
}
