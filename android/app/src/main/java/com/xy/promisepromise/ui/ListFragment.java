package com.xy.promisepromise.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.style.TypefaceSpan;
import android.os.Bundle;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.model.ActivityItem;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.CommittedEntry;
import com.xy.promisepromise.model.RecordRow;
import com.xy.promisepromise.model.TimerState;
import com.xy.promisepromise.model.UnplannedItem;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 清单页（清单页重排 · 本轮 §C）：按参考图版式重排为「顶部插画带 → 今日任务进度卡 → 进行中的任务（标题行 + 任务卡列表）
 * → 紧凑入口行 → ＋新建任务描边按钮 → 底部汇总胶囊」。
 *
 * 结构：
 *   1) 顶部插画带 list_hero（ListHeroView 自绘：暖粉奶油渐变 + 柔光太阳 + 幼苗 + 飘叶，向页面底端淡出）；
 *   2) 今日任务进度卡 today_panel（暖白玻璃 GlassPanelDrawable.warmWhite）：
 *      左「N / M 已完成」（N = 今日承诺任务数，M = 已完成数）+ 右 TodayProgressView 番茄色圆角进度条 +
 *      鼓励语（有进度 / 全部完成 / 尚无承诺 三态）+ 右上动态日期与日历图标；
 *   3) 一周刻度尺 view_week_ruler（紧凑一行，保留在今日任务卡下方，纯装饰）；
 *   4) 「进行中的任务」分组标题行 section_header（番茄色圆点 + 粗体标题 + 右侧「查看全部 ›」→ 全部任务弹层）；
 *   5) 任务卡列表 task_list_container（每条一张暖白玻璃卡：圆形勾选 / 任务名 / 分类 chip / 计划时间 / 番茄胶囊）：
 *      点卡片进任务详情，长按卡片设为当前活动（POST /api/today/pick，计时中锁定提示），点圆圈完成 / 撤销完成；
 *   6) 紧凑入口行 entry_pills_row：未来任务 / 全部任务 / 紧急事项三个入口（参考图没有，但必须保持可达）；
 *   7) 「＋ 新建任务」描边按钮 btn_add_task（进入今日任务清单页并展开新建表单，复用既有新建入口）；
 *   8) 底部汇总胶囊 summary_capsule：今日专注番茄数 + 连续专注分钟数 + 柱状图图标。
 *
 * 任务新建 / 编辑 / 删除仍在今日任务清单页（TaskDetailActivity，PLAN-13 G1）；原 showActivityDialog 保留供内部兼容。
 */
public class ListFragment extends Fragment implements AppController.Listener {

    private static final String[] WEEKDAYS = { "周一", "周二", "周三", "周四", "周五", "周六", "周日" };
    /** 日期条长度（天）：10 周，可左右滑动浏览。 */
    private static final int WEEK_STRIP_DAYS = 70;
    /** 日期条起点比今天早多少天（今天后面留更多，方便翻到将来）。 */
    private static final int WEEK_STRIP_LEAD_DAYS = 21;
    /** 今日承诺卡最多列出几条待承诺任务。 */
    private static final int COMMIT_PANEL_MAX = 6;
    /** 悬浮底栏的下外边距（dp），与 MainActivity.NAV_BOTTOM_MARGIN_DP 一致。 */
    private static final int NAV_BOTTOM_MARGIN_DP = 14;
    /** 底部预留的额外余量（dp）：内容滚到底后与底栏之间留一点呼吸。 */
    private static final int BOTTOM_RESERVE_EXTRA_DP = 20;

    private AppController controller;

    // ---- 滚动容器 ----
    private ScrollView listScroll;
    /** 内容容器：底部预留（导航条高度 + 底栏外边距 + 系统底部 inset + 余量）写在它的 paddingBottom 上。 */
    private View listContent;
    private PageBackdropDrawable backdrop;
    /** 真实背板模糊：整页唯一一份磨砂背板，卡片各自采样自己位置的那一块。 */
    private GlassBackdropProvider backdropProvider;
    private int lastBackdropW;
    private int lastBackdropH;
    /** 三张入口浮卡错峰周期微光扫过任务（重建 / onDestroyView 时取消） */
    private final LinkedHashMap<View, Runnable> entrySheenLoops = new LinkedHashMap<View, Runnable>();
    private final android.view.ViewTreeObserver.OnScrollChangedListener scrollListener =
            new android.view.ViewTreeObserver.OnScrollChangedListener() {
                @Override
                public void onScrollChanged() {
                    if (backdrop != null && listScroll != null) {
                        backdrop.setScrollOffset(listScroll.getScrollY());
                    }
                    // 插画带飘叶在页面滚动后暂停（滚出视野后不再逐帧重绘）
                    if (listHero != null) {
                        listHero.setAnimationsPaused(listScroll != null && listScroll.getScrollY() > 0);
                    }
                    // 背景层内容滚动后，磨砂背板按 ≥90ms 节流刷新（与底栏模糊同一套节奏）
                    if (backdropProvider != null) {
                        backdropProvider.requestRefresh();
                    }
                }
            };

    /** 全局布局回调：页面尺寸变化（首帧布局 / 旋转）后重抓一次磨砂背板。 */
    private final android.view.ViewTreeObserver.OnGlobalLayoutListener backdropLayoutListener =
            new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                @Override
                public void onGlobalLayout() {
                    if (backdropProvider == null || getView() == null) return;
                    int w = getView().getWidth();
                    int h = getView().getHeight();
                    if (w == lastBackdropW && h == lastBackdropH) return;
                    lastBackdropW = w;
                    lastBackdropH = h;
                    backdropProvider.requestRefresh();
                }
            };

    // ---- 顶部插画带 / 今日任务进度卡 ----
    private ListHeroView listHero;
    private View todayPanel;
    private TextView tvActivityDate;
    private TextView tvTodayRatio;
    private TextView tvTodayEncourage;
    private TodayProgressView todayProgress;

    // ---- 任务卡列表 ----
    private LinearLayout taskListContainer;
    private View weekRuler;
    private String selectedActivityId;
    private String lastStateCurrentId;
    private String lastCardsSignature;

    // ---- 紧凑入口 / 新建任务 / 底部汇总 ----
    private View cardFuture;
    private TextView tvFutureSummary;
    private View cardActivities;
    private TextView tvActivityCount;
    private View cardUrgent;
    private TextView tvUrgentSummary;
    /** 选任务引导条：没有当前活动时指明下一步该做什么。 */
    private TextView tvPickGuide;
    /** 今日承诺卡：提交入口上移到主界面（勾选待承诺任务 → 直接提交）。 */
    private View commitPanel;
    private LinearLayout commitPendingContainer;
    private TextView tvCommitHint;
    private TextView tvCommitMore;
    private MaterialButton btnCommitMain;
    private View btnAddTask;
    private View btnViewAll;
    private View summaryCapsule;
    private TextView tvSummary;

    // ---- BottomSheet ----
    private BottomSheetDialog activitiesSheet;
    private BottomSheetDialog futureSheet;
    private BottomSheetDialog urgentSheet;

    // sheet_activities（全部任务：搜索 / 筛选 / 勾选 / 提交）
    private EditText etSearch;
    private MaterialButton filterAll;
    private MaterialButton filterOpen;
    private MaterialButton filterDone;
    private MaterialButton filterUnplanned;
    private LinearLayout filterTabs;
    private TabsIndicatorView filterIndicator;
    private MaterialButton[] filterButtons;
    private LinearLayout activityContainer;
    private TextView tvSheetActivityCount;
    private MaterialButton btnCommit;

    // sheet_future（未来任务）
    private LinearLayout futureContainer;
    private MaterialButton btnFutureCommit;

    // sheet_urgent（计划外紧急）
    private LinearLayout urgentContainer;

    private ListFilter.Mode mode = ListFilter.Mode.ALL;
    private String query = "";

    /** 已勾选待提交的活动 id（跨重绘 / 全部任务与未来任务弹层共享） */
    private final Set<String> selected = new LinkedHashSet<String>();

    /** 已经播过进场动画的条目 id（避免刷新时反复重播） */
    private final Set<String> animatedActivityIds = new LinkedHashSet<String>();
    private final Set<String> animatedFutureIds = new LinkedHashSet<String>();
    private final Set<String> animatedUrgentIds = new LinkedHashSet<String>();

    /** 页面入场动画只播一次 */
    private boolean entered;

    private int color(int res) {
        return ContextCompat.getColor(requireContext(), res);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_list, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        listScroll = v.findViewById(R.id.list_scroll);
        backdrop = new PageBackdropDrawable(requireContext());
        v.setBackground(backdrop);
        if (listScroll != null) {
            listScroll.getViewTreeObserver().addOnScrollChangedListener(scrollListener);
            backdrop.setScrollOffset(listScroll.getScrollY());
        }
        listContent = v.findViewById(R.id.list_content);
        listHero = v.findViewById(R.id.list_hero);
        // 真实背板模糊：把氛围背景层与顶部插画带渲染成整页唯一一份磨砂背板，卡片各自采样。
        // 模糊源含顶部插画带的植物与太阳，因此「今日任务」卡下方能透出被虚化的植物。
        backdropProvider = new GlassBackdropProvider();
        backdropProvider.setSource(v, listHero);
        v.getViewTreeObserver().addOnGlobalLayoutListener(backdropLayoutListener);
        // 底部预留：导航条高度 + 底栏外边距 + 系统底部安全区 inset + 余量
        ViewCompat.setOnApplyWindowInsetsListener(v, new androidx.core.view.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsetsCompat onApplyWindowInsets(View view, WindowInsetsCompat insets) {
                applyBottomReserve(insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom);
                return insets;
            }
        });
        applyBottomReserve(0);
        todayPanel = v.findViewById(R.id.today_panel);
        tvActivityDate = v.findViewById(R.id.tv_activity_date);
        tvTodayRatio = v.findViewById(R.id.tv_today_ratio);
        tvTodayEncourage = v.findViewById(R.id.tv_today_encourage);
        todayProgress = v.findViewById(R.id.today_progress);
        taskListContainer = v.findViewById(R.id.task_list_container);
        btnAddTask = v.findViewById(R.id.btn_add_task);
        btnViewAll = v.findViewById(R.id.btn_view_all);
        summaryCapsule = v.findViewById(R.id.summary_capsule);
        tvSummary = v.findViewById(R.id.tv_summary);

        // 玻璃卡片材质：今日任务卡 / 底部汇总胶囊 / 任务卡统一走 GlassCardView
        // （半透明填充 + 真实背板模糊 + 顶部白色高光 + 细亮边 + 轻柔阴影，见 ui/GlassCardView）
        if (todayPanel instanceof GlassCardView) {
            GlassCardView card = (GlassCardView) todayPanel;
            card.setCornerRadiusDp(24f);
            card.setBackdropProvider(backdropProvider);
        }
        if (summaryCapsule instanceof GlassCardView) {
            GlassCardView card = (GlassCardView) summaryCapsule;
            card.setCornerRadiusDp(22f);
            card.setBackdropProvider(backdropProvider);
        }

        setupWeekRuler(v);

        cardFuture = v.findViewById(R.id.card_future);
        tvFutureSummary = v.findViewById(R.id.tv_future_summary);
        cardActivities = v.findViewById(R.id.card_activities);
        tvActivityCount = v.findViewById(R.id.tv_activity_count);
        cardUrgent = v.findViewById(R.id.card_urgent);
        tvUrgentSummary = v.findViewById(R.id.tv_urgent_summary);
        tvPickGuide = v.findViewById(R.id.tv_pick_guide);
        commitPanel = v.findViewById(R.id.commit_panel);
        commitPendingContainer = v.findViewById(R.id.commit_pending_container);
        tvCommitHint = v.findViewById(R.id.tv_commit_hint);
        tvCommitMore = v.findViewById(R.id.tv_commit_more);
        btnCommitMain = v.findViewById(R.id.btn_commit_main);
        if (commitPanel instanceof GlassCardView) {
            GlassCardView card = (GlassCardView) commitPanel;
            card.setCornerRadiusDp(24f);
            card.setBackdropProvider(backdropProvider);
        }
        if (btnCommitMain != null) {
            btnCommitMain.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    commitSelection();
                }
            });
            Motion.pressSquash(btnCommitMain);
        }

        cardFuture.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showFutureSheet();
            }
        });
        cardActivities.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showActivitiesSheet();
            }
        });
        cardUrgent.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showUrgentSheet();
            }
        });
        // 「＋ 新建任务」：进入今日任务清单页并自动展开新建任务表单（复用既有新建入口）
        if (btnAddTask != null) {
            btnAddTask.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    openTaskDetail(null);
                }
            });
        }
        // 「查看全部 ›」：打开全部任务弹层
        if (btnViewAll != null) {
            btnViewAll.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    showActivitiesSheet();
                }
            });
        }

        // 按压回弹 / 玻璃高光（PLAN-9 §3）
        Motion.pressSquash(cardFuture);
        Motion.pressSquash(cardActivities);
        Motion.pressSquash(cardUrgent);
        Motion.pressSquash(btnAddTask);
        Motion.pressSquash(btnViewAll);

        v.post(new Runnable() {
            @Override
            public void run() {
                if (getView() == null || !isAdded()) return;
                if (entered) {
                    startEntrySheenLoops();
                } else {
                    playEntrance();
                }
                // 首帧布局完成后补抓一次磨砂背板
                if (backdropProvider != null) backdropProvider.requestRefresh();
            }
        });
    }

    /**
     * 底部预留：导航条高度 + 底栏外边距 + 系统底部安全区 inset + 余量。
     * 写在内容容器的 paddingBottom 上（ScrollView 的 clipToPadding=false），
     * 保证滚到底时汇总胶囊与新建任务按钮完整可见，不被悬浮底栏遮挡。
     */
    private void applyBottomReserve(int insetBottom) {
        if (listContent == null) return;
        int navHeight = getResources().getDimensionPixelSize(R.dimen.nav_height);
        int reserve = navHeight + dp(NAV_BOTTOM_MARGIN_DP) + insetBottom + dp(BOTTOM_RESERVE_EXTRA_DP);
        if (listContent.getPaddingBottom() != reserve) {
            listContent.setPadding(listContent.getPaddingLeft(), listContent.getPaddingTop(),
                    listContent.getPaddingRight(), reserve);
        }
    }

    /**
     * 日期条：可左右滑动浏览的一串日期（10 周 = 70 天，首屏把今天滚到中间）。
     * 每列 = 周几 + 日号 + 圆点；今天上方番茄红细针 + tomato_text 加粗；
     * 点某一天跳到回顾页并选中该日（不再只能一周一周翻）。
     */
    private void setupWeekRuler(View root) {
        weekRuler = root.findViewById(R.id.week_ruler);
        final HorizontalScrollView rulerScroll = root.findViewById(R.id.week_ruler_scroll);
        if (!(weekRuler instanceof LinearLayout)) return;
        LinearLayout ruler = (LinearLayout) weekRuler;
        ruler.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        LocalDate today = LocalDate.now();
        LocalDate start = today.minusDays(WEEK_STRIP_LEAD_DAYS);
        Typeface todayFont = ResourcesCompat.getFont(requireContext(), R.font.nunito_black);
        for (int i = 0; i < WEEK_STRIP_DAYS; i++) {
            final LocalDate day = start.plusDays(i);
            View column = inflater.inflate(R.layout.item_week_ruler_day, ruler, false);
            View pin = column.findViewById(R.id.week_pin);
            TextView weekday = column.findViewById(R.id.week_weekday);
            TextView dayNumber = column.findViewById(R.id.week_day);
            View dot = column.findViewById(R.id.week_dot);
            boolean isToday = day.equals(today);
            String weekdayName = WEEKDAYS[day.getDayOfWeek().getValue() - 1];
            weekday.setText(weekdayName);
            dayNumber.setText(String.valueOf(day.getDayOfMonth()));
            column.setContentDescription(getString(R.string.list_week_ruler_day_desc,
                    weekdayName, day.getDayOfMonth()));
            if (isToday) {
                pin.setVisibility(View.VISIBLE);
                weekday.setTextColor(color(R.color.tomato_text));
                dayNumber.setTextColor(color(R.color.tomato_text));
                if (todayFont != null) dayNumber.setTypeface(todayFont);
                dot.setBackgroundTintList(ColorStateList.valueOf(color(R.color.tomato)));
            } else {
                pin.setVisibility(View.INVISIBLE);
                weekday.setTextColor(color(R.color.muted_ink));
                dayNumber.setTextColor(color(R.color.ink));
                dot.setBackgroundTintList(ColorStateList.valueOf(color(R.color.line_strong)));
            }
            column.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    openReviewFor(day);
                }
            });
            ruler.addView(column);
        }
        // 首帧布局完成后把今天滚到中间（滚动条本身不常驻，靠手指拖动浏览）
        if (rulerScroll != null) {
            final int todayIndex = (int) ChronoUnit.DAYS.between(start, today);
            final int colWidth = dp(46);
            final int colPad = dp(16);
            rulerScroll.getViewTreeObserver().addOnGlobalLayoutListener(
                    new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                        @Override
                        public void onGlobalLayout() {
                            int viewport = rulerScroll.getWidth();
                            View column = rulerScroll.getChildAt(todayIndex);
                            // 列还没排好时用固定列宽推算，滚到今天为止
                            int left = (column != null && column.getLeft() > 0)
                                    ? column.getLeft()
                                    : colPad + todayIndex * colWidth;
                            int target = left - (viewport - colWidth) / 2;
                            if (viewport > 0 && target > 0) {
                                rulerScroll.scrollTo(target, 0);
                                rulerScroll.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                            }
                        }
                    });
        }
    }

    /** 点日期条上的某一天：跳到回顾页并选中该日。 */
    private void openReviewFor(LocalDate date) {
        if (getActivity() instanceof MainActivity) {
            MainActivity activity = (MainActivity) getActivity();
            activity.setPendingReviewDate(date);
            activity.selectTab(R.id.nav_review);
        }
    }

    /**
     * 今日承诺卡（提交入口上移到主界面）：列出还没承诺的活动，勾选后直接提交。
     * 提交走既有 /api/today/commit；勾选集合与「全部任务」弹层共用同一个 selected。
     */
    private void renderCommitPanel(AppState s) {
        if (commitPendingContainer == null) return;
        commitPendingContainer.removeAllViews();
        List<ActivityItem> pending = new ArrayList<ActivityItem>();
        for (ActivityItem a : s.activityList) {
            if (a == null || a.done) continue;
            if (containsCommitted(s, a.id)) continue;
            pending.add(a);
        }
        if (tvCommitHint != null) {
            tvCommitHint.setText(pending.isEmpty()
                    ? getString(R.string.list_commit_panel_empty)
                    : getString(R.string.list_commit_panel_hint));
        }
        int shown = Math.min(pending.size(), COMMIT_PANEL_MAX);
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (int i = 0; i < shown; i++) {
            final ActivityItem activity = pending.get(i);
            View row = inflater.inflate(R.layout.item_commit_pick, commitPendingContainer, false);
            TodoCheckView check = row.findViewById(R.id.commit_check);
            TextView title = row.findViewById(R.id.commit_title);
            if (title != null) title.setText(activity.title);
            if (check != null) {
                check.setOnCheckedChangeListener(null);
                check.setChecked(selected.contains(activity.id), false);
                check.setContentDescription(getString(R.string.list_check_desc, activity.title));
                check.setOnCheckedChangeListener(new TodoCheckView.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(TodoCheckView view, boolean isChecked) {
                        if (isChecked) {
                            selected.add(activity.id);
                        } else {
                            selected.remove(activity.id);
                        }
                        updateCommitButton();
                    }
                });
            }
            commitPendingContainer.addView(row);
        }
        if (tvCommitMore != null) {
            int rest = pending.size() - shown;
            if (rest > 0) {
                tvCommitMore.setVisibility(View.VISIBLE);
                tvCommitMore.setText(getString(R.string.list_commit_panel_more, rest));
            } else {
                tvCommitMore.setVisibility(View.GONE);
            }
        }
    }

    /** 页面进入：插画带 / 今日任务卡 / 刻度尺 / 入口行 / 底部胶囊错峰 3D 上浮（尊重系统动画开关）。 */
    private void playEntrance() {
        if (entered) return;
        entered = true;
        long step = 70L;
        Motion.enterStagger(step, listHero, todayPanel, weekRuler);
        Motion.enterUp3D(cardFuture, step * 2, 20f, 0.96f, 8f, Motion.ENTER);
        Motion.enterUp3D(cardActivities, step * 3, 20f, 0.96f, 8f, Motion.ENTER);
        Motion.enterUp3D(cardUrgent, step * 4, 20f, 0.96f, 8f, Motion.ENTER);
        Motion.enterUp3D(btnAddTask, step * 5, 18f, 0.97f, 6f, Motion.ENTER);
        Motion.enterUp3D(summaryCapsule, step * 6, 18f, 0.97f, 6f, Motion.ENTER);
        startEntrySheenLoops();
    }

    /** 三张入口浮卡错峰周期微光扫过（PLAN-14 §1.3）：每 11~13s 低 α 扫过一次，不常驻，尊重动画开关。 */
    private void startEntrySheenLoops() {
        if (getContext() == null || !Motion.animationsEnabled(requireContext())) return;
        scheduleEntrySheen(todayPanel, 2600L, 11000L);
        scheduleEntrySheen(summaryCapsule, 5800L, 13000L);
    }

    private void scheduleEntrySheen(final View target, long initialDelay, final long periodMs) {
        if (target == null) return;
        Runnable old = entrySheenLoops.remove(target);
        if (old != null) target.removeCallbacks(old);
        final Runnable loop = new Runnable() {
            @Override
            public void run() {
                if (getView() == null || !isAdded() || target.getParent() == null) return;
                if (Motion.animationsEnabled(requireContext())) {
                    Motion.sheen(target, 22f, 56);
                }
                target.postDelayed(this, periodMs);
            }
        };
        entrySheenLoops.put(target, loop);
        target.postDelayed(loop, initialDelay);
    }

    private void cancelEntrySheenLoops() {
        for (Map.Entry<View, Runnable> entry : entrySheenLoops.entrySet()) {
            entry.getKey().removeCallbacks(entry.getValue());
        }
        entrySheenLoops.clear();
    }

    @Override
    public void onStart() {
        super.onStart();
        controller = ((MainActivity) requireActivity()).controller();
        controller.addListener(this);
        if (controller.state() == null) {
            controller.refresh();
        } else {
            render();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        // 从任务详情页返回后刷新清单（controller 已在 onStart 连接）
        if (controller != null && controller.state() != null) {
            render();
        }
    }

    @Override
    public void onStop() {
        super.onStop();
        if (controller != null) {
            controller.removeListener(this);
        }
    }

    @Override
    public void onDestroyView() {
        dismissSheetQuietly(activitiesSheet);
        dismissSheetQuietly(futureSheet);
        dismissSheetQuietly(urgentSheet);
        clearActivitiesSheetRefs();
        clearFutureSheetRefs();
        urgentContainer = null;
        cancelEntrySheenLoops();
        if (listScroll != null) {
            android.view.ViewTreeObserver vto = listScroll.getViewTreeObserver();
            if (vto.isAlive()) vto.removeOnScrollChangedListener(scrollListener);
        }
        if (getView() != null) {
            android.view.ViewTreeObserver vto = getView().getViewTreeObserver();
            if (vto.isAlive()) vto.removeOnGlobalLayoutListener(backdropLayoutListener);
        }
        if (backdropProvider != null) {
            backdropProvider.release();
            backdropProvider = null;
        }
        listContent = null;
        backdrop = null;
        super.onDestroyView();
    }

    private void dismissSheetQuietly(BottomSheetDialog dialog) {
        try {
            if (dialog != null && dialog.isShowing()) dialog.dismiss();
        } catch (Exception ignored) {
        }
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

    private void setMode(ListFilter.Mode next) {
        if (mode == next) return;
        mode = next;
        render();
    }

    private void clearFilters() {
        mode = ListFilter.Mode.ALL;
        query = "";
        if (etSearch != null) etSearch.setText("");
        render();
    }

    // ---------------- 渲染 ----------------

    private void render() {
        if (controller == null) return;
        final AppState s = controller.state();
        if (s == null) return;

        // 清理已不存在或已完成（不可再提交）的选中项
        Set<String> committable = new LinkedHashSet<String>();
        for (ActivityItem a : s.activityList) {
            if (!a.done) committable.add(a.id);
        }
        selected.retainAll(committable);

        syncSelection(s);
        renderTodayCard(s);
        renderTaskList(s);
        renderCommitPanel(s);
        renderEntryCards(s);
        renderUrgentCard(s);
        renderSummary(s);
        updateCommitButton();

        // 弹窗打开时同步刷新其中的列表（如 pick 后 ● / ○ 立即更新）
        if (activitiesSheet != null && activityContainer != null) {
            renderFilterButtons();
            renderActivities(s);
        }
        if (futureSheet != null && futureContainer != null) {
            renderFutureList(s);
        }
        if (urgentSheet != null && urgentContainer != null) {
            renderUrgentList(s);
        }
    }

    // ---------------- 选中任务（卡片选中态 / 简况卡） ----------------

    private boolean isTimerBusy(AppState s) {
        if (s == null || s.timer == null) return false;
        TimerState t = s.timer;
        return t.isRunning() || t.isPaused();
    }

    private boolean containsCommitted(AppState s, String activityId) {
        if (s == null || activityId == null) return false;
        for (CommittedEntry e : s.today.committed) {
            if (activityId.equals(e.activityId)) return true;
        }
        return false;
    }

    /** 选中态默认 = today.currentActivityId（无则第一张）；当前活动变化时跟随，否则保持用户选择。 */
    private void syncSelection(AppState s) {
        List<CommittedEntry> committed = s.today.committed;
        boolean found = selectedActivityId != null && containsCommitted(s, selectedActivityId);
        String current = s.today.currentActivityId;
        boolean currentChanged = (lastStateCurrentId == null)
                ? (current != null) : !lastStateCurrentId.equals(current);
        if (!found) {
            if (current != null && containsCommitted(s, current)) {
                selectedActivityId = current;
            } else {
                selectedActivityId = committed.isEmpty() ? null : committed.get(0).activityId;
            }
        } else if (currentChanged && current != null && containsCommitted(s, current)) {
            selectedActivityId = current;
        }
        lastStateCurrentId = current;
    }

    private CommittedEntry selectedEntry() {
        AppState s = controller == null ? null : controller.state();
        return selectedEntry(s);
    }

    private CommittedEntry selectedEntry(AppState s) {
        if (s == null || selectedActivityId == null) return null;
        for (CommittedEntry e : s.today.committed) {
            if (selectedActivityId.equals(e.activityId)) return e;
        }
        return null;
    }

    // ---------------- 今日活动总览 + 今日任务卡片舞台 ----------------

    /**
     * 今日任务进度卡（本轮 §C）：左「N / M 已完成」+ 右番茄色圆角进度条 + 鼓励语 + 右上动态日期。
     * 口径：N = 今日承诺任务数（today.committed 条数），M = 其中已完成数（completed 标记）。
     */
    private void renderTodayCard(AppState s) {
        if (tvActivityDate != null) {
            LocalDate today = LocalDate.now();
            String monthDay = String.format(Locale.CHINA, "%d月%d日",
                    today.getMonthValue(), today.getDayOfMonth());
            tvActivityDate.setText(getString(R.string.list_date_fmt,
                    monthDay, WEEKDAYS[today.getDayOfWeek().getValue() - 1]));
        }
        int total = s.today.committed.size();
        int done = 0;
        for (CommittedEntry e : s.today.committed) {
            if (e.completed) done++;
        }
        if (tvTodayRatio != null) {
            tvTodayRatio.setText(numericText(done + " / " + total, R.font.nunito_bold));
        }
        if (todayProgress != null) {
            todayProgress.setProgress(done, total);
        }
        if (tvTodayEncourage != null) {
            if (total <= 0) {
                tvTodayEncourage.setText(R.string.list_encourage_empty);
            } else if (done >= total) {
                tvTodayEncourage.setText(R.string.list_encourage_done);
            } else {
                tvTodayEncourage.setText(R.string.list_encourage_progress);
            }
        }
    }

    /**
     * 任务卡列表（本轮 §C）：today.committed 逐条渲染成纵向玻璃卡。
     * 签名包含当前活动 id 与每条的完成态 / 番茄进度，只有数据变化才重建列表。
     */
    private void renderTaskList(AppState s) {
        renderPickGuide(s);
        if (taskListContainer == null) return;
        final List<CommittedEntry> committed = s.today.committed;
        StringBuilder sig = new StringBuilder();
        sig.append(s.today.currentActivityId).append(';');
        for (CommittedEntry e : committed) {
            sig.append(e.activityId).append('|').append(e.title)
                    .append('|').append(e.completed ? 1 : 0)
                    .append('|').append(e.usedSlots()).append('/').append(e.reservedBoxes())
                    .append(';');
        }
        String nextSig = sig.toString();
        if (nextSig.equals(lastCardsSignature)) return;
        lastCardsSignature = nextSig;
        taskListContainer.removeAllViews();
        if (committed.isEmpty()) {
            addTaskListEmptyState();
            return;
        }
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (CommittedEntry entry : committed) {
            View row = inflater.inflate(R.layout.item_list_task_row, taskListContainer, false);
            bindTaskRow(row, entry, s);
            taskListContainer.addView(row);
        }
        // 卡片位置变了，磨砂背板按节流重抓一次
        if (backdropProvider != null) backdropProvider.requestRefresh();
    }

    /** 任务列表空态：自绘插画 + 引导文案（新建入口由页面下方「＋ 新建任务」按钮承担）。 */
    private void addTaskListEmptyState() {
        EmptyStateView empty = new EmptyStateView(requireContext());
        empty.bind(R.drawable.empty_list, getString(R.string.list_today_empty_hint), "", null);
        taskListContainer.addView(empty);
    }

    /**
     * 任务卡绑定（本轮 §C）：
     *  - 圆形勾选：已完成绿底白勾，未完成浅描边空心圈；点圆圈走完成 / 撤销完成（引擎 today/finish、today/undo-finish）；
     *  - 任务名：已完成加删除线并弱化；
     *  - 分类 chip：口径取活动自身字段（计划外标记 / 期限日期），不另存一套分类数据；
     *  - 计划时间：活动期限（今天 / 明天 / M月d日），无期限显示「未排期」；
     *  - 右侧胶囊：已完成格数 / 预估格数 + 番茄图标（口径同今日总览的 slots 计数）。
     */
    private void bindTaskRow(View row, final CommittedEntry entry, AppState s) {
        View body = row.findViewById(R.id.task_row_body);
        TodoCheckView check = row.findViewById(R.id.task_check);
        TextView title = row.findViewById(R.id.task_title);
        TextView chip = row.findViewById(R.id.task_chip);
        TextView chipCurrent = row.findViewById(R.id.task_chip_current);
        ImageView clockIcon = row.findViewById(R.id.task_clock_icon);
        TextView planTime = row.findViewById(R.id.task_plan_time);
        View pill = row.findViewById(R.id.task_pill);
        TextView pillText = row.findViewById(R.id.task_pill_text);
        if (body == null || check == null || title == null) return;

        // 卡面：GlassCardView 自绘玻璃材质（半透明填充 + 真实背板模糊 + 顶部高光 + 亮边 + 轻柔阴影）
        if (body instanceof GlassCardView) {
            GlassCardView card = (GlassCardView) body;
            card.setCornerRadiusDp(20f);
            card.setBackdropProvider(backdropProvider);
        }

        // 勾选圈配色：已完成绿底白勾；未完成浅描边空心圈
        if (entry.completed) {
            check.setCheckedColors(color(R.color.ok), color(R.color.ok), color(R.color.on_primary));
        } else {
            check.setCheckedColors(color(R.color.tomato), color(R.color.line_strong), color(R.color.on_primary));
        }
        check.setOnCheckedChangeListener(null);
        check.setChecked(entry.completed, false);
        check.setContentDescription(getString(R.string.list_check_desc, entry.title));
        check.setOnCheckedChangeListener(new TodoCheckView.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(TodoCheckView view, boolean isChecked) {
                onTaskCompleteToggle(entry, isChecked);
            }
        });

        title.setText(entry.title);
        title.setPaintFlags(entry.completed
                ? (title.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG)
                : (title.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG));
        // 已完成：降低对比度到 muted_ink 级；未完成：ink
        title.setTextColor(color(entry.completed ? R.color.muted_ink : R.color.ink));

        ActivityItem activity = findActivity(s, entry.activityId);
        bindTaskChip(chip, activity);
        bindPlanTime(planTime, clockIcon, activity);
        bindPomodoroPill(pill, pillText, entry);

        if (chipCurrent != null) {
            boolean isCurrent = entry.activityId.equals(s.today.currentActivityId);
            chipCurrent.setVisibility(isCurrent ? View.VISIBLE : View.GONE);
            chipCurrent.setTextColor(color(R.color.tomato_text));
            chipCurrent.setBackgroundResource(R.drawable.bg_chip_capsule);
            chipCurrent.setBackgroundTintList(ColorStateList.valueOf(color(R.color.tile_tomato)));
        }

        body.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                openTaskDetail(entry.activityId);
            }
        });
        body.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View view) {
                onPickCurrent(entry);
                return true;
            }
        });
    }

    /** 按 id 找活动（任务卡需要活动自身的期限与计划外标记）。 */
    private ActivityItem findActivity(AppState s, String activityId) {
        if (s == null || activityId == null) return null;
        for (ActivityItem a : s.activityList) {
            if (activityId.equals(a.id)) return a;
        }
        return null;
    }

    /**
     * 分类 chip：口径取活动自身字段推导，不另存一套分类数据。
     * 计划外标记 → 计划外（琥珀）；期限为今天 → 今日（番茄）；期限在未来 → 计划（靛蓝）；无期限 → 随时（绿）。
     */
    private void bindTaskChip(TextView chip, ActivityItem activity) {
        if (chip == null) return;
        String text;
        int bgRes;
        int fgRes;
        if (activity != null && activity.unplanned) {
            text = getString(R.string.list_chip_unplanned);
            bgRes = R.color.tile_amber;
            fgRes = R.color.warn_text;
        } else if (activity != null && isTodayDeadline(activity)) {
            text = getString(R.string.list_chip_today);
            bgRes = R.color.tile_tomato;
            fgRes = R.color.tomato_text;
        } else if (activity != null && isFutureDeadline(activity)) {
            text = getString(R.string.list_chip_planned);
            bgRes = R.color.tile_indigo;
            fgRes = R.color.stat_text;
        } else {
            text = getString(R.string.list_chip_anytime);
            bgRes = R.color.tile_teal;
            fgRes = R.color.ok_text;
        }
        chip.setText(text);
        chip.setTextColor(color(fgRes));
        chip.setBackgroundResource(R.drawable.bg_chip_capsule);
        chip.setBackgroundTintList(ColorStateList.valueOf(color(bgRes)));
    }

    /** 活动期限是否为今天（不看完成状态）。 */
    private boolean isTodayDeadline(ActivityItem a) {
        if (a == null) return false;
        LocalDate d = parseDate(a.deadline);
        return d != null && d.equals(LocalDate.now());
    }

    /** 活动期限是否在未来（不看完成状态）。 */
    private boolean isFutureDeadline(ActivityItem a) {
        if (a == null) return false;
        LocalDate d = parseDate(a.deadline);
        return d != null && d.isAfter(LocalDate.now());
    }

    /** 计划时间：取活动期限（今天 / 明天 / M月d日），无期限显示「未排期」。 */
    private void bindPlanTime(TextView planTime, ImageView clockIcon, ActivityItem activity) {
        if (planTime == null) return;
        String text;
        if (activity != null && activity.deadline != null && !activity.deadline.trim().isEmpty()) {
            text = friendlyDate(activity.deadline);
        } else {
            text = getString(R.string.list_plan_anytime);
        }
        planTime.setText(text);
        if (clockIcon != null) {
            clockIcon.setVisibility(View.VISIBLE);
            clockIcon.setImageTintList(ColorStateList.valueOf(color(R.color.muted_ink)));
        }
    }

    /** 右侧番茄胶囊：已完成格数 / 预估格数（口径同今日总览的 slots 计数）。 */
    private void bindPomodoroPill(View pill, TextView pillText, CommittedEntry entry) {
        int used = entry.usedSlots();
        int reserved = entry.reservedBoxes();
        if (pillText == null) return;
        pillText.setText(numericText(used + " / " + reserved, R.font.nunito_bold));
        int bgRes;
        int fgRes;
        if (entry.completed) {
            bgRes = R.color.tile_teal;
            fgRes = R.color.ok_text;
        } else if (used > 0) {
            bgRes = R.color.tile_tomato;
            fgRes = R.color.tomato_text;
        } else {
            bgRes = R.color.tile_indigo;
            fgRes = R.color.stat_text;
        }
        pillText.setTextColor(color(fgRes));
        if (pill != null) {
            // 独立小胶囊：浅色底 + 番茄图标 + 「n / m」，不与卡片背景糊在一起
            pill.setBackgroundResource(R.drawable.bg_chip_capsule);
            pill.setBackgroundTintList(ColorStateList.valueOf(color(bgRes)));
        }
    }

    /** 任务卡勾选：完成 / 撤销完成（沿用引擎 today/finish 与 today/undo-finish 语义）。 */
    private void onTaskCompleteToggle(CommittedEntry entry, boolean completed) {
        if (controller == null || entry == null) return;
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("activityId", entry.activityId);
        controller.write("POST", completed ? "/api/today/finish" : "/api/today/undo-finish", body);
    }

    private void openTaskDetail(String activityId) {
        Intent intent = new Intent(requireContext(), TaskDetailActivity.class);
        if (activityId != null) {
            intent.putExtra(TaskDetailActivity.EXTRA_ACTIVITY_ID, activityId);
        } else {
            // 空态大加号票根卡：进入今日任务清单页并自动展开新建任务表单（PLAN-13 G1）
            intent.putExtra(TaskDetailActivity.EXTRA_OPEN_NEW, true);
        }
        startActivity(intent);
    }

    /** 把字符串里的数字段替换为指定 Nunito 字体，中文保持全局 MiSans。 */
    private CharSequence numericText(String text, int fontRes) {
        if (text == null) return "";
        SpannableStringBuilder sb = new SpannableStringBuilder(text);
        Typeface font = ResourcesCompat.getFont(requireContext(), fontRes);
        if (font == null) return sb;
        int start = -1;
        for (int i = 0; i <= text.length(); i++) {
            boolean digit = i < text.length() && Character.isDigit(text.charAt(i));
            if (digit && start < 0) start = i;
            if (!digit && start >= 0) {
                sb.setSpan(new TypefaceSpan(font), start, i, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                start = -1;
            }
        }
        return sb;
    }

    /**
     * 长按任务卡：设为当前活动（沿用原 pick 语义：计时运行 / 暂停中给锁定提示，已完成的任务不再切换）。
     */
    private void onPickCurrent(CommittedEntry entry) {
        AppState s = controller == null ? null : controller.state();
        if (s == null || entry == null) return;
        if (entry.completed) {
            feedback(getString(R.string.list_pick_done_hint));
            return;
        }
        if (isTimerBusy(s)) {
            feedback(getString(R.string.today_pick_lock_reason));
            return;
        }
        if (entry.activityId.equals(s.today.currentActivityId)) return;
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("activityId", entry.activityId);
        controller.write("POST", "/api/today/pick", body);
    }

    // ---------------- 紧凑入口卡（摘要） ----------------

    /**
     * 选任务引导：没有当前活动时写清下一步。
     * 计时页的「去清单选任务」只是把人带回清单页，没有指引就只会反复弹回；
     * 这里按「已有今日承诺 / 尚无今日承诺」给出两种下一步。
     */
    private void renderPickGuide(AppState s) {
        if (tvPickGuide == null) return;
        if (s.today.currentActivityId != null) {
            tvPickGuide.setVisibility(View.GONE);
            return;
        }
        tvPickGuide.setVisibility(View.VISIBLE);
        tvPickGuide.setBackgroundTintList(ColorStateList.valueOf(color(R.color.tile_tomato)));
        boolean hasCommitted = !s.today.committed.isEmpty();
        tvPickGuide.setText(hasCommitted
                ? getString(R.string.list_pick_guide_task)
                : getString(R.string.list_pick_guide_commit));
    }

    /**
     * 紧凑入口行摘要：未来任务 / 全部任务 / 紧急事项的条数（一行内显示，故只给条数）。
     */
    private void renderEntryCards(AppState s) {
        int futureCount = 0;
        for (ActivityItem a : s.activityList) {
            if (isFuture(a)) futureCount++;
        }
        if (tvFutureSummary != null) {
            tvFutureSummary.setText(countText(futureCount));
        }
        if (tvActivityCount != null) {
            tvActivityCount.setText(countText(s.activityList.size()));
        }
    }

    /** 紧凑入口行的条数文案（0 条显示短横线）。 */
    private String countText(int count) {
        return count > 0
                ? getString(R.string.list_count_fmt, count)
                : getString(R.string.list_count_empty);
    }

    private void renderUrgentCard(AppState s) {
        int total = s.today.unplannedUrgent.size();
        if (tvUrgentSummary != null) {
            tvUrgentSummary.setText(countText(total));
        }
    }

    /**
     * 底部汇总胶囊（本轮 §C）：
     *   今日专注 N 个番茄 = today.pomodorosCompleted（今日已完成的番茄钟数）；
     *   连续专注 M 分钟 = 当前连续达标天数 × 单个番茄时长（settings.pomodoroMinutes）。
     * 连续达标天数口径：从今天往回数连续有番茄记录的天数；今天还没开始专注时从昨天起算
     * （今天尚未专注不算断连）。因此 M = 当前连续专注区间按单番茄时长折算的总专注分钟数，
     * 两个数都取自现有状态，不凭空造数。
     */
    private void renderSummary(AppState s) {
        if (tvSummary == null) return;
        int pomos = s.today.pomodorosCompleted;
        int minutes = streakDays(s) * Math.max(1, s.settings.pomodoroMinutes);
        tvSummary.setText(numericText(
                getString(R.string.list_summary_fmt, pomos, minutes), R.font.nunito_bold));
    }

    /** 当前连续达标天数：从今天（或今天尚未专注时的昨天）向前连续有番茄记录的天数。 */
    private int streakDays(AppState s) {
        Map<String, Integer> byDate = new LinkedHashMap<String, Integer>();
        for (RecordRow row : s.records) {
            if (row == null || row.date == null || row.date.isEmpty()) continue;
            byDate.put(row.date, row.pomodoros);
        }
        LocalDate today = LocalDate.now();
        // 记录表未必含今天这一行，今天的番茄数以 today.pomodorosCompleted 为准
        if (s.today.pomodorosCompleted > 0) {
            Integer exist = byDate.get(today.toString());
            int value = (exist == null) ? s.today.pomodorosCompleted
                    : Math.max(exist.intValue(), s.today.pomodorosCompleted);
            byDate.put(today.toString(), value);
        }
        LocalDate cursor = today;
        if (!hasPomodoros(byDate, cursor)) {
            cursor = cursor.minusDays(1);
        }
        int days = 0;
        while (hasPomodoros(byDate, cursor)) {
            days++;
            cursor = cursor.minusDays(1);
        }
        return days;
    }

    /** 某一天是否有番茄记录。 */
    private boolean hasPomodoros(Map<String, Integer> byDate, LocalDate day) {
        Integer v = byDate.get(day.toString());
        return v != null && v.intValue() > 0;
    }

    private void renderUrgentList(AppState s) {
        if (urgentContainer == null) return;
        urgentContainer.removeAllViews();
        if (s.today.unplannedUrgent.isEmpty()) {
            EmptyStateView empty = new EmptyStateView(requireContext());
            empty.bind(R.drawable.empty_today,
                    getString(R.string.today_urgent_empty),
                    getString(R.string.today_action_start_focus),
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            if (urgentSheet != null) urgentSheet.dismiss();
                            if (selectedEntry() == null) {
                                showActivitiesSheet();
                            } else {
                                onStartFocusClick();
                            }
                        }
                    }, true);
            urgentContainer.addView(empty);
            return;
        }
        int newUrgentIndex = Integer.MAX_VALUE;
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (UnplannedItem item : s.today.unplannedUrgent) {
            View row = inflater.inflate(R.layout.item_urgent, urgentContainer, false);
            TextView mark = row.findViewById(R.id.mark);
            TextView title = row.findViewById(R.id.title);
            boolean internal = "internal".equals(item.from);
            mark.setText(internal ? "'" : "-");
            mark.setTextColor(color(internal ? R.color.tomato_text : R.color.muted_ink));
            title.setText(item.title);
            if (item.done) {
                title.setPaintFlags(title.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
            }
            urgentContainer.addView(row);
            if (!animatedUrgentIds.contains(item.id)) {
                animatedUrgentIds.add(item.id);
                newUrgentIndex = Math.min(newUrgentIndex, urgentContainer.getChildCount() - 1);
            }
        }
        if (newUrgentIndex < urgentContainer.getChildCount()) {
            Motion.staggerIn(urgentContainer, newUrgentIndex);
        }
    }

    /** 弹层内列表滚动区高度封顶（长列表不把底部按钮挤出屏幕；短列表按内容收缩）。 */
    private void capSheetScroll(final ViewGroup list, final ScrollView scroll) {
        if (list == null || scroll == null) return;
        list.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                int contentHeight = bottom - top;
                float density = list.getResources().getDisplayMetrics().density;
                int maxHeight = Math.round(list.getResources().getDisplayMetrics().heightPixels * 0.42f);
                int minHeight = Math.round(120 * density);
                int target = Math.min(Math.max(contentHeight, minHeight), maxHeight);
                ViewGroup.LayoutParams lp = scroll.getLayoutParams();
                if (lp != null && lp.height != target) {
                    lp.height = target;
                    scroll.setLayoutParams(lp);
                }
            }
        });
    }

    // ---------------- 日期工具 ----------------

    private static LocalDate parseDate(String iso) {
        if (iso == null) return null;
        String s = iso.trim();
        if (s.isEmpty()) return null;
        try {
            return LocalDate.parse(s.length() > 10 ? s.substring(0, 10) : s);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private boolean isFuture(ActivityItem a) {
        if (a == null || a.done) return false;
        LocalDate d = parseDate(a.deadline);
        return d != null && d.isAfter(LocalDate.now());
    }

    private String friendlyDate(LocalDate d) {
        if (d == null) return "";
        LocalDate today = LocalDate.now();
        long days = ChronoUnit.DAYS.between(today, d);
        if (days == 0) return getString(R.string.list_date_today);
        if (days == 1) return getString(R.string.list_date_tomorrow);
        if (d.getYear() == today.getYear()) {
            return String.format(Locale.CHINA, "%d月%d日", d.getMonthValue(), d.getDayOfMonth());
        }
        return d.toString();
    }

    /** 列表中日期显示文案：今天 / 明天 / M月d日 / yyyy-MM-dd。 */
    private String friendlyDate(String iso) {
        LocalDate d = parseDate(iso);
        if (d == null) return iso == null ? "" : iso.trim();
        return friendlyDate(d);
    }

    /** 设计任务弹窗未来日期显示：友好文案 · ISO（如「明天 · 2026-12-27」）。 */
    private String dialogDateText(LocalDate d) {
        if (d == null) return "";
        String friendly = friendlyDate(d);
        String iso = d.toString();
        return friendly.equals(iso) ? iso : friendly + " · " + iso;
    }

    // ---------------- 日期按钮样式 ----------------

    private void styleDateToggle(MaterialButton button, boolean active) {
        if (button == null) return;
        Typeface font = ResourcesCompat.getFont(requireContext(),
                active ? R.font.misans_semibold : R.font.misans_regular);
        if (active) {
            button.setBackgroundTintList(ColorStateList.valueOf(color(R.color.tomato_soft)));
            button.setStrokeColor(ColorStateList.valueOf(color(R.color.tomato)));
            button.setTextColor(color(R.color.ink));
        } else {
            button.setBackgroundTintList(ColorStateList.valueOf(color(R.color.paper)));
            button.setStrokeColor(ColorStateList.valueOf(color(R.color.line_strong)));
            button.setTextColor(color(R.color.muted_ink));
        }
        if (font != null) button.setTypeface(font);
    }

    // ---------------- 活动行（全部任务 / 未来任务共用） ----------------

    private void bindActivityRow(View row, final ActivityItem activity, int index) {
        ImageView icon = row.findViewById(R.id.activity_icon);
        final StrikeTextView title = row.findViewById(R.id.title);
        TextView sub = row.findViewById(R.id.sub);
        final TodoCheckView check = row.findViewById(R.id.check);
        MaterialButton more = row.findViewById(R.id.btn_more);

        // 图标块：已完成 → teal/ok_text；计划外 → amber/warn_text；其余按 index 循环 → indigo/tomato
        int slot = index % 2;
        if (activity.done) {
            icon.setBackgroundResource(R.drawable.bg_tile_teal);
            icon.setColorFilter(color(R.color.ok_text));
        } else if (activity.unplanned) {
            icon.setBackgroundResource(R.drawable.bg_tile_amber);
            icon.setColorFilter(color(R.color.warn_text));
        } else {
            icon.setBackgroundResource(slot == 0 ? R.drawable.bg_tile_indigo : R.drawable.bg_tile_tomato);
            icon.setColorFilter(color(slot == 0 ? R.color.stat_text : R.color.tomato_text));
        }

        title.setText((activity.unplanned ? "U " : "") + activity.title);
        if (activity.deadline != null && !activity.deadline.trim().isEmpty()) {
            sub.setText(getString(R.string.list_deadline, activity.estimate, friendlyDate(activity.deadline)));
        } else {
            sub.setText(getString(R.string.list_estimate, activity.estimate));
        }

        if (activity.done) {
            check.setOnCheckedChangeListener(null);
            check.setVisibility(View.INVISIBLE);
            check.setChecked(false, false);
            title.setStruck(true, false);
        } else {
            check.setVisibility(View.VISIBLE);
            check.setContentDescription(getString(R.string.list_check_desc, activity.title));
            check.setOnCheckedChangeListener(null);
            check.setChecked(selected.contains(activity.id), false);
            title.setStruck(selected.contains(activity.id), false);
            check.setOnCheckedChangeListener(new TodoCheckView.OnCheckedChangeListener() {
                @Override
                public void onCheckedChanged(TodoCheckView view, boolean isChecked) {
                    if (isChecked) {
                        selected.add(activity.id);
                    } else {
                        selected.remove(activity.id);
                    }
                    title.setStruck(isChecked, true);
                    updateCommitButton();
                }
            });
        }

        more.setContentDescription(getString(R.string.list_row_more_desc, activity.title));
        more.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showRowMenu(activity);
            }
        });
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                openTaskDetail(activity.id);
            }
        });
        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View view) {
                showRowMenu(activity);
                return true;
            }
        });
    }

    // ---------------- 全部任务（sheet_activities） ----------------

    private void renderFilterButtons() {
        if (filterButtons == null) return;
        for (int i = 0; i < filterButtons.length; i++) {
            MaterialButton button = filterButtons[i];
            if (button == null) continue;
            boolean active = (i == modeIndex());
            button.setTextColor(color(active ? R.color.ink : R.color.muted_ink));
            Typeface font = ResourcesCompat.getFont(requireContext(),
                    active ? R.font.misans_semibold : R.font.misans_regular);
            if (font != null) button.setTypeface(font);
        }
        if (filterIndicator != null) {
            filterIndicator.setActive(modeIndex(), true);
        }
    }

    private int modeIndex() {
        if (mode == ListFilter.Mode.OPEN) return 1;
        if (mode == ListFilter.Mode.DONE) return 2;
        if (mode == ListFilter.Mode.UNPLANNED) return 3;
        return 0;
    }

    private void renderActivities(AppState s) {
        if (activityContainer == null) return;
        if (tvSheetActivityCount != null) {
            tvSheetActivityCount.setText(getString(R.string.list_activity_count, s.activityList.size()));
        }
        activityContainer.removeAllViews();
        final List<ActivityItem> all = s.activityList;
        if (all.isEmpty()) {
            EmptyStateView empty = new EmptyStateView(requireContext());
            empty.bind(R.drawable.empty_list,
                    getString(R.string.list_empty),
                    getString(R.string.list_empty_action),
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            openTaskDetail(null);
                        }
                    });
            addEmptyCard(empty);
            return;
        }
        final List<ActivityItem> filtered = ListFilter.apply(all, query, mode);
        if (filtered.isEmpty()) {
            EmptyStateView empty = new EmptyStateView(requireContext());
            empty.bind(R.drawable.empty_list,
                    getString(R.string.list_empty_filtered),
                    getString(R.string.list_empty_filtered_action),
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            clearFilters();
                        }
                    });
            addEmptyCard(empty);
            return;
        }
        int newIndex = Integer.MAX_VALUE;
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (int i = 0; i < filtered.size(); i++) {
            final ActivityItem activity = filtered.get(i);
            View row = inflater.inflate(R.layout.item_activity, activityContainer, false);
            bindActivityRow(row, activity, i);
            activityContainer.addView(row);
            if (!animatedActivityIds.contains(activity.id)) {
                animatedActivityIds.add(activity.id);
                newIndex = Math.min(newIndex, activityContainer.getChildCount() - 1);
            }
        }
        if (newIndex < activityContainer.getChildCount()) {
            Motion.staggerIn(activityContainer, newIndex);
        }
    }

    private void addEmptyCard(EmptyStateView empty) {
        empty.setBackgroundResource(R.drawable.bg_card);
        empty.setElevation(dp(6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        activityContainer.addView(empty, lp);
    }

    // ---------------- 未来任务（sheet_future） ----------------

    private void renderFutureList(AppState s) {
        if (futureContainer == null) return;
        futureContainer.removeAllViews();
        final List<ActivityItem> future = new ArrayList<ActivityItem>();
        for (ActivityItem a : s.activityList) {
            if (isFuture(a)) future.add(a);
        }
        if (future.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setText(R.string.list_future_empty);
            empty.setTextColor(color(R.color.muted_ink));
            empty.setTextSize(14f);
            int pad = dp(12);
            empty.setPadding(pad, pad, pad, pad);
            futureContainer.addView(empty);
            return;
        }
        int newIndex = Integer.MAX_VALUE;
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (int i = 0; i < future.size(); i++) {
            final ActivityItem activity = future.get(i);
            View row = inflater.inflate(R.layout.item_activity, futureContainer, false);
            bindActivityRow(row, activity, i);
            futureContainer.addView(row);
            if (!animatedFutureIds.contains(activity.id)) {
                animatedFutureIds.add(activity.id);
                newIndex = Math.min(newIndex, futureContainer.getChildCount() - 1);
            }
        }
        if (newIndex < futureContainer.getChildCount()) {
            Motion.staggerIn(futureContainer, newIndex);
        }
    }

    // ---------------- BottomSheet 弹出面板 ----------------

    private void showActivitiesSheet() {
        if (controller == null || controller.state() == null) return;
        if (activitiesSheet != null && activitiesSheet.isShowing()) return;
        activitiesSheet = GlassSheet.show(requireContext(), R.layout.sheet_activities,
                new GlassSheet.Binder() {
                    @Override
                    public void bind(View content, final BottomSheetDialog dialog) {
                        bindActivitiesSheet(content, dialog);
                        AppState s = controller == null ? null : controller.state();
                        if (s != null) {
                            renderFilterButtons();
                            renderActivities(s);
                            updateCommitButton();
                        }
                    }
                });
        activitiesSheet.setOnDismissListener(d -> clearActivitiesSheetRefs());
    }

    private void bindActivitiesSheet(View content, final BottomSheetDialog dialog) {
        etSearch = content.findViewById(R.id.et_search);
        filterAll = content.findViewById(R.id.filter_all);
        filterOpen = content.findViewById(R.id.filter_open);
        filterDone = content.findViewById(R.id.filter_done);
        filterUnplanned = content.findViewById(R.id.filter_unplanned);
        filterTabs = content.findViewById(R.id.filter_tabs);
        filterIndicator = content.findViewById(R.id.filter_indicator);
        activityContainer = content.findViewById(R.id.activity_container);
        tvSheetActivityCount = content.findViewById(R.id.tv_sheet_activity_count);
        btnCommit = content.findViewById(R.id.btn_commit);
        capSheetScroll(activityContainer, (ScrollView) content.findViewById(R.id.sheet_activity_scroll));
        MaterialButton close = content.findViewById(R.id.btn_activities_close);

        filterButtons = new MaterialButton[]{ filterAll, filterOpen, filterDone, filterUnplanned };
        filterIndicator.bind(filterTabs, filterButtons);
        filterIndicator.setActive(modeIndex(), false);

        etSearch.setText(query);
        if (query != null && !query.isEmpty()) {
            etSearch.setSelection(etSearch.getText().length());
        }
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s == null ? "" : s.toString();
                render();
            }
        });
        filterAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                setMode(ListFilter.Mode.ALL);
            }
        });
        filterOpen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                setMode(ListFilter.Mode.OPEN);
            }
        });
        filterDone.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                setMode(ListFilter.Mode.DONE);
            }
        });
        filterUnplanned.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                setMode(ListFilter.Mode.UNPLANNED);
            }
        });
        btnCommit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                commitSelection();
            }
        });
        if (close != null) {
            close.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    dialog.dismiss();
                }
            });
        }
        Motion.pressSquash(btnCommit);
    }

    private void clearActivitiesSheetRefs() {
        activitiesSheet = null;
        etSearch = null;
        filterAll = null;
        filterOpen = null;
        filterDone = null;
        filterUnplanned = null;
        filterTabs = null;
        filterIndicator = null;
        filterButtons = null;
        activityContainer = null;
        tvSheetActivityCount = null;
        btnCommit = null;
    }

    private void showFutureSheet() {
        if (controller == null || controller.state() == null) return;
        if (futureSheet != null && futureSheet.isShowing()) return;
        futureSheet = GlassSheet.show(requireContext(), R.layout.sheet_future,
                new GlassSheet.Binder() {
                    @Override
                    public void bind(View content, final BottomSheetDialog dialog) {
                        futureContainer = content.findViewById(R.id.future_container);
                        btnFutureCommit = content.findViewById(R.id.btn_future_commit);
                        capSheetScroll(futureContainer, (ScrollView) content.findViewById(R.id.sheet_future_scroll));
                        MaterialButton close = content.findViewById(R.id.btn_future_close);
                        btnFutureCommit.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View view) {
                                commitSelection();
                            }
                        });
                        if (close != null) {
                            close.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View view) {
                                    dialog.dismiss();
                                }
                            });
                        }
                        Motion.pressSquash(btnFutureCommit);
                        AppState s = controller == null ? null : controller.state();
                        if (s != null) {
                            renderFutureList(s);
                            updateCommitButton();
                        }
                    }
                });
        futureSheet.setOnDismissListener(d -> clearFutureSheetRefs());
    }

    private void clearFutureSheetRefs() {
        futureSheet = null;
        futureContainer = null;
        btnFutureCommit = null;
    }

    private void showUrgentSheet() {
        if (controller == null || controller.state() == null) return;
        if (urgentSheet != null && urgentSheet.isShowing()) return;
        urgentSheet = GlassSheet.show(requireContext(), R.layout.sheet_urgent,
                new GlassSheet.Binder() {
                    @Override
                    public void bind(View content, final BottomSheetDialog dialog) {
                        urgentContainer = content.findViewById(R.id.urgent_container);
                        MaterialButton close = content.findViewById(R.id.btn_urgent_close);
                        if (close != null) {
                            close.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View view) {
                                    dialog.dismiss();
                                }
                            });
                        }
                        AppState s = controller == null ? null : controller.state();
                        if (s != null) renderUrgentList(s);
                    }
                });
        urgentSheet.setOnDismissListener(d -> {
            urgentSheet = null;
            urgentContainer = null;
        });
    }

    // ---------------- 交互（语义保持与原今日页 / 清单页一致） ----------------

    private void requestNotificationPermission() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).ensureNotificationPermission();
        }
    }

    /**
     * 任务简况卡主按钮「开始专注」（PLAN-10 D1）：
     *  - 计时运行 / 暂停中 → 直接切到计时 Tab；
     *  - 空闲且选中任务已是当前活动 → POST /api/timer/start 并切到计时 Tab；
     *  - 空闲但选中任务不是当前活动 → 先 POST /api/today/pick，成功回调里再 POST /api/timer/start（链式保证顺序）；
     *  - 无选中任务时操作行已隐藏。
     */
    private void onStartFocusClick() {
        AppState s = controller == null ? null : controller.state();
        if (s == null) return;
        MainActivity activity = (getActivity() instanceof MainActivity) ? (MainActivity) getActivity() : null;
        if (isTimerBusy(s)) {
            if (activity != null) activity.selectTab(R.id.nav_today);
            return;
        }
        final CommittedEntry sel = selectedEntry(s);
        if (sel == null) {
            feedback(getString(R.string.today_need_current));
            return;
        }
        requestNotificationPermission();
        final String activityId = sel.activityId;
        final int minutes = s.settings.pomodoroMinutes;
        if (!activityId.equals(s.today.currentActivityId)) {
            Map<String, Object> pickBody = new LinkedHashMap<String, Object>();
            pickBody.put("activityId", activityId);
            controller.write("POST", "/api/today/pick", pickBody, new AppController.WriteCallback() {
                @Override
                public void onSuccess(AppState state) {
                    startFocusOn(activityId, minutes);
                }
            });
        } else {
            startFocusOn(activityId, minutes);
        }
        if (activity != null) activity.selectTab(R.id.nav_today);
    }

    private void startFocusOn(String activityId, int minutes) {
        if (controller == null) return;
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("kind", "focus");
        body.put("minutes", minutes);
        body.put("activityId", activityId);
        controller.write("POST", "/api/timer/start", body);
    }

    // ---------------- 清单原有交互 ----------------
    // ---------------- 清单原有交互 ----------------

    private void updateCommitButton() {
        int count = selected.size();
        String text = count > 0
                ? getString(R.string.list_btn_commit_n, count)
                : getString(R.string.list_btn_commit);
        if (btnCommit != null) {
            btnCommit.setText(text);
            Ui.setEnabledVisible(btnCommit, count > 0);
        }
        if (btnCommitMain != null) {
            btnCommitMain.setText(text);
            Ui.setEnabledVisible(btnCommitMain, count > 0);
        }
        if (btnFutureCommit != null) {
            btnFutureCommit.setText(text);
            Ui.setEnabledVisible(btnFutureCommit, count > 0);
        }
    }

    private void commitSelection() {
        if (selected.isEmpty()) {
            feedback(getString(R.string.list_commit_need_one));
            return;
        }
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("activityIds", new ArrayList<String>(selected));
        controller.write("POST", "/api/today/commit", body);
        selected.clear();
        updateCommitButton();
    }

    /** 行菜单（长按 / ⋮）：编辑或删除（删除带二次确认） */
    private void showRowMenu(final ActivityItem activity) {
        final String[] items = { getString(R.string.list_row_edit), getString(R.string.list_row_delete) };
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.list_row_menu)
                .setItems(items, (dialog, which) -> {
                    if (which == 0) {
                        openTaskDetail(activity.id);
                    } else {
                        confirmDelete(activity);
                    }
                })
                .show();
    }

    private void confirmDelete(final ActivityItem activity) {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.list_delete_title)
                .setMessage(getString(R.string.list_delete_message, activity.title))
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.list_delete_confirm, (dialog, which) -> {
                    controller.write("DELETE", "/api/activities/" + activity.id, null);
                    selected.remove(activity.id);
                    updateCommitButton();
                    feedback(getString(R.string.list_deleted, activity.title));
                })
                .show();
    }

    /** 保存后（日期 = 今天）把活动加入今日承诺：当前已承诺 id 列表 + 该活动 id 合并去重后 POST /api/today/commit。 */
    private void commitTodayIfNeeded(String activityId, AppState state) {
        if (controller == null || activityId == null || state == null) return;
        List<String> ids = new ArrayList<String>();
        boolean already = false;
        for (CommittedEntry e : state.today.committed) {
            if (!ids.contains(e.activityId)) ids.add(e.activityId);
            if (activityId.equals(e.activityId)) already = true;
        }
        // 已在今日承诺中：不重复提交（引擎幂等，但避免重复 warning / 提示）
        if (already) return;
        ids.add(activityId);
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("activityIds", ids);
        controller.write("POST", "/api/today/commit", body);
    }

    /** 新增 / 编辑任务（PLAN-11 E1 票根弹窗；日期今天 / 未来；日期写入 deadline 字段；今天保存后自动加入今日承诺）。 */
    private void showActivityDialog(final ActivityItem existing) {
        final Context ctx = requireContext();
        View view = LayoutInflater.from(ctx).inflate(R.layout.dialog_activity, null, false);
        final View dialogRoot = view.findViewById(R.id.dialog_activity_root);
        final View dialogHeader = view.findViewById(R.id.dialog_header);
        final TextView tvDialogTitle = view.findViewById(R.id.tv_dialog_title);
        final EditText etTitle = view.findViewById(R.id.et_title);
        final EditText etEstimate = view.findViewById(R.id.et_estimate);
        final TextView etDeadline = view.findViewById(R.id.et_deadline);
        final MaterialButton btnDateToday = view.findViewById(R.id.btn_date_today);
        final MaterialButton btnDateFuture = view.findViewById(R.id.btn_date_future);
        final androidx.appcompat.widget.SwitchCompat swUnplanned = view.findViewById(R.id.sw_unplanned);
        final MaterialButton btnCancel = view.findViewById(R.id.btn_dialog_cancel);
        final MaterialButton btnSave = view.findViewById(R.id.btn_dialog_save);

        final boolean isNew = (existing == null);
        tvDialogTitle.setText(isNew ? R.string.dialog_activity_new_title : R.string.dialog_activity_edit_title);
        btnSave.setText(isNew ? R.string.dialog_activity_create : R.string.common_save);

        final TicketDrawable dialogBg = new TicketDrawable(ctx);
        dialogBg.setPaperColor(color(R.color.card));
        dialogBg.setEdgeColor(color(R.color.line));
        dialogBg.setDashColor(color(R.color.line_strong));
        dialogBg.setTearFraction(0.22f);
        dialogBg.setTearRadiusDp(8f);
        dialogBg.setDashInsetDp(12f);
        dialogBg.setShadowEnabled(false);
        dialogRoot.setBackground(dialogBg);

        final LocalDate today = LocalDate.now();
        final LocalDate tomorrow = today.plusDays(1);

        // 回填：deadline 等于今天 → 今天；未来 → 未来 + 日期；无 deadline（或过去）→ 今天
        LocalDate initialFuture = null;
        if (existing != null) {
            etTitle.setText(existing.title);
            etEstimate.setText(String.valueOf(existing.estimate));
            swUnplanned.setChecked(existing.unplanned);
            LocalDate dl = parseDate(existing.deadline);
            if (dl != null && dl.isAfter(today)) {
                initialFuture = dl;
            }
        }
        final LocalDate[] futureDate = new LocalDate[]{ initialFuture != null ? initialFuture : tomorrow };
        final boolean[] useFuture = new boolean[]{ initialFuture != null };

        final Runnable refreshDateUi = new Runnable() {
            @Override
            public void run() {
                boolean future = useFuture[0];
                styleDateToggle(btnDateToday, !future);
                styleDateToggle(btnDateFuture, future);
                etDeadline.setVisibility(future ? View.VISIBLE : View.GONE);
                if (future) {
                    etDeadline.setText(dialogDateText(futureDate[0]));
                }
            }
        };
        btnDateToday.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                useFuture[0] = false;
                refreshDateUi.run();
            }
        });
        btnDateFuture.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                useFuture[0] = true;
                if (futureDate[0] == null || !futureDate[0].isAfter(today)) {
                    futureDate[0] = tomorrow;
                }
                refreshDateUi.run();
            }
        });
        etDeadline.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                LocalDate base = (futureDate[0] != null && futureDate[0].isAfter(today))
                        ? futureDate[0] : tomorrow;
                DatePickerDialog picker = new DatePickerDialog(ctx, new DatePickerDialog.OnDateSetListener() {
                    @Override
                    public void onDateSet(android.widget.DatePicker datePicker, int year, int month, int dayOfMonth) {
                        LocalDate picked = LocalDate.of(year, month + 1, dayOfMonth);
                        LocalDate min = LocalDate.now().plusDays(1);
                        if (picked.isBefore(min)) picked = min;
                        futureDate[0] = picked;
                        useFuture[0] = true;
                        refreshDateUi.run();
                    }
                }, base.getYear(), base.getMonthValue() - 1, base.getDayOfMonth());
                Calendar minCal = Calendar.getInstance();
                LocalDate min = LocalDate.now().plusDays(1);
                minCal.set(min.getYear(), min.getMonthValue() - 1, min.getDayOfMonth(), 0, 0, 0);
                minCal.set(Calendar.MILLISECOND, 0);
                picker.getDatePicker().setMinDate(minCal.getTimeInMillis());
                picker.show();
            }
        });
        refreshDateUi.run();

        final Set<String> beforeIds = new LinkedHashSet<String>();
        AppState before = controller == null ? null : controller.state();
        if (before != null) {
            for (ActivityItem a : before.activityList) beforeIds.add(a.id);
        }

        final AlertDialog dialog = new AlertDialog.Builder(ctx)
                .setView(view)
                .create();
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int screenWidth = ctx.getResources().getDisplayMetrics().widthPixels;
            int targetWidth = Math.min(Math.round(screenWidth * 0.90f), dp(440));
            window.setLayout(targetWidth, WindowManager.LayoutParams.WRAP_CONTENT);
        }
        dialogRoot.post(new Runnable() {
            @Override
            public void run() {
                if (dialogRoot.getHeight() <= 0) return;
                float tearY = dialogHeader.getBottom() + dp(11);
                dialogBg.setTearFraction(Math.max(0.12f, Math.min(0.6f, tearY / dialogRoot.getHeight())));
            }
        });

        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        btnSave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String title = etTitle.getText().toString().trim();
                if (title.isEmpty()) {
                    feedback(getString(R.string.dialog_activity_title_required));
                    return;
                }
                int estimate;
                try {
                    estimate = Integer.parseInt(etEstimate.getText().toString().trim());
                } catch (NumberFormatException e) {
                    estimate = 0;
                }
                LocalDate todayNow = LocalDate.now();
                final boolean commitToday = !useFuture[0];
                final String deadlineIso;
                if (commitToday) {
                    deadlineIso = todayNow.toString();
                } else {
                    LocalDate d = futureDate[0];
                    if (d == null || !d.isAfter(todayNow)) d = todayNow.plusDays(1);
                    deadlineIso = d.toString();
                }
                Map<String, Object> body = new LinkedHashMap<String, Object>();
                body.put("title", title);
                body.put("estimate", estimate);
                body.put("deadline", deadlineIso);
                body.put("unplanned", swUnplanned.isChecked());
                dialog.dismiss();
                if (isNew) {
                    controller.write("POST", "/api/activities", body, new AppController.WriteCallback() {
                        @Override
                        public void onSuccess(AppState state) {
                            if (!commitToday || state == null) return;
                            // 新建后从最新 state 取新活动 id
                            String newId = null;
                            for (ActivityItem a : state.activityList) {
                                if (!beforeIds.contains(a.id)) newId = a.id;
                            }
                            if (newId != null) commitTodayIfNeeded(newId, state);
                        }
                    });
                } else {
                    final String editedId = existing.id;
                    controller.write("PATCH", "/api/activities/" + existing.id, body, new AppController.WriteCallback() {
                        @Override
                        public void onSuccess(AppState state) {
                            if (!commitToday || state == null) return;
                            commitTodayIfNeeded(editedId, state);
                        }
                    });
                }
            }
        });
    }

    private void feedback(String message) {
        if (message == null || message.isEmpty()) return;
        Ui.show(getView(), message);
    }
}
