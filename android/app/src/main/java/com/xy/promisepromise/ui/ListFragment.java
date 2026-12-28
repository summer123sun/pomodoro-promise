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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.model.ActivityItem;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.CommittedEntry;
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
 * 清单页（PLAN-12 F1 卡片舞台，业务逻辑沿用 PLAN-10 D1）：无页头卡片舞台 + 周刻度尺 + 选中任务简况票根 + 3 张票签入口行。
 *
 * 结构（PLAN-12 F2）：
 *   1) 卡片舞台（TicketFanView today_cards_container）：数据 = today.committed，item_ticket_card 190×268dp，
 *      七套纸色 + 主插画与漂浮小装饰按索引轮换，票面只显示任务名称，TicketDrawable 撕口虚线约在 0.56 处（F4）；
 *      有今日承诺时卡组只放任务卡（左上一张 + 右下一张）；无承诺时舞台居中另显示虚线加号票根卡 item_ticket_add_card
 *      （add_ticket_body 整卡点击进入今日任务清单页并自动展开新建表单；新建入口已迁入详情页，PLAN-13 G1）；
 *      点选中卡 / 「详情 ›」→ TaskDetailActivity 今日任务清单页；点侧卡或左右滑动沿用 POST /api/today/pick（计时中锁定提示）；
 *   2) 一周刻度尺（view_week_ruler，周一~周日 + 日号 + 圆点，今天番茄红细针，纯装饰）；
 *   3) 今日活动大卡 today_activity_panel（PLAN-13 G2：LiquidGlassPanelView 浅色磨砂液态玻璃，32dp 圆角，标题行 + 动态日期）：
 *      内部白色悬浮小卡：overview_card（今日总览：LiquidOrbView 番茄液面球 + RollingNumberView 滚动数字 + SegmentProgressView
 *      分段进度 + MarkBeadsView 打断珠，tv_overview_pomo/done/marks 标签保留）、
 *      current_card（当前任务：标题 / TomatoTokensView 番茄图形 / current_metrics 标签 / current_marks 内外部打断徽章；
 *      已移除「当前任务」标题行、详情入口、开始专注 / 更多操作、提示与锁定提示、SlotsView）、
 *      card_future（sheet_future）/ card_activities（sheet_activities）/ card_urgent（sheet_urgent）三张入口浮卡。
 *
 * 任务新建 / 编辑 / 删除已迁入今日任务清单页（TaskDetailActivity，PLAN-13 G1）；原 showActivityDialog 保留供内部兼容。
 */
public class ListFragment extends Fragment implements AppController.Listener {

    /** 七套票根卡装饰插画（按索引轮换，对应纸色在 bindTicketCard 中决定） */
    private static final int[] CARD_DECO = {
            R.drawable.deco_tomato_garden, R.drawable.deco_night_cat, R.drawable.deco_mint_leaf,
            R.drawable.deco_cream_bird, R.drawable.deco_cloud_whale, R.drawable.deco_paper_rabbit,
            R.drawable.deco_butterfly_garden
    };
    /** 每套样式右上角（task_float_a）/ 左边缘（task_float_b）的漂浮小装饰（PLAN-12 F4） */
    private static final int[][] CARD_FLOAT_DECO = {
            { R.drawable.deco_float_leaf, R.drawable.deco_float_sparkle },
            { R.drawable.deco_float_sparkle, R.drawable.deco_float_bubble },
            { R.drawable.deco_float_leaf, R.drawable.deco_float_bubble },
            { R.drawable.deco_float_cloud, R.drawable.deco_float_sparkle },
            { R.drawable.deco_float_bubble, R.drawable.deco_float_cloud },
            { R.drawable.deco_float_paw, R.drawable.deco_float_leaf },
            { R.drawable.deco_float_butterfly, R.drawable.deco_float_sparkle }
    };
    /** 漂浮小装饰着色（夜间猫用 tile_amber / tile_teal 浅色，浅色纸用柔和深色 token） */
    private static final int[][] CARD_FLOAT_TINT = {
            { R.color.ok_text, R.color.warn_text },
            { R.color.tile_amber, R.color.tile_teal },
            { R.color.ok_text, R.color.stat_text },
            { R.color.stat_text, R.color.warn_text },
            { R.color.stat_text, R.color.indigo },
            { R.color.tomato, R.color.ok },
            { R.color.stat_text, R.color.warn_text }
    };
    private static final String[] WEEKDAYS = { "周一", "周二", "周三", "周四", "周五", "周六", "周日" };

    private AppController controller;

    // ---- 滚动容器 ----
    private ScrollView listScroll;
    private PageBackdropDrawable backdrop;
    /** 三张入口浮卡错峰周期微光扫过任务（重建 / onDestroyView 时取消） */
    private final LinkedHashMap<View, Runnable> entrySheenLoops = new LinkedHashMap<View, Runnable>();
    private final android.view.ViewTreeObserver.OnScrollChangedListener scrollListener =
            new android.view.ViewTreeObserver.OnScrollChangedListener() {
                @Override
                public void onScrollChanged() {
                    if (backdrop != null && listScroll != null) {
                        backdrop.setScrollOffset(listScroll.getScrollY());
                    }
                }
            };

    // ---- 今日任务卡片舞台 ----
    private TicketFanView todayCardsContainer;
    private View weekRuler;
    private String selectedActivityId;
    private String lastStateCurrentId;
    private String lastCardsSignature;
    private String lastStyledSelectedId;
    /** 卡片存根插画漂浮 / 摇摆持续动效（重建卡片与 onDestroyView 时取消，防泄漏） */
    private final List<Animator> cardAnimators = new ArrayList<Animator>();

    // ---- 今日活动大卡 / 今日总览浮卡 ----
    private View overviewCard;
    private TextView tvActivityDate;
    private LiquidOrbView overviewOrb;
    private RollingNumberView tvOverviewPomos;
    private TextView tvOverviewDone;
    private TextView tvOverviewMarks;
    private SegmentProgressView overviewSegments;
    private MarkBeadsView overviewBeads;

    // ---- 当前选中任务浮卡 ----
    private View currentCard;
    private TextView currentTitle;
    private TextView currentMetrics;
    private TextView currentEmptyHint;
    private TomatoTokensView currentTokens;
    private LinearLayout currentMarks;
    private View badgeInner;
    private View badgeOuter;
    private TextView tvInnerMarks;
    private TextView tvOuterMarks;
    private int lastBadgeInner = -1;
    private int lastBadgeOuter = -1;
    private Animator badgeInnerBreath;
    private Animator badgeOuterBreath;
    private ObjectAnimator currentCardFloatAnimator;

    // ---- 紧凑入口卡 ----
    private View cardFuture;
    private TextView tvFutureSummary;
    private View cardActivities;
    private TextView tvActivityCount;
    private View cardUrgent;
    private TextView tvUrgentSummary;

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
        todayCardsContainer = v.findViewById(R.id.today_cards_container);
        todayCardsContainer.setOnFanSelectListener(new TicketFanView.OnFanSelectListener() {
            @Override
            public void onFanSelect(int index) {
                onFanStubSelect(index);
            }
        });
        setupWeekRuler(v);

        overviewCard = v.findViewById(R.id.overview_card);
        tvActivityDate = v.findViewById(R.id.tv_activity_date);
        overviewOrb = v.findViewById(R.id.overview_orb);
        tvOverviewPomos = v.findViewById(R.id.tv_overview_pomos);
        tvOverviewDone = v.findViewById(R.id.tv_overview_done);
        tvOverviewMarks = v.findViewById(R.id.tv_overview_marks);
        overviewSegments = v.findViewById(R.id.overview_segments);
        overviewBeads = v.findViewById(R.id.overview_beads);

        currentCard = v.findViewById(R.id.current_card);
        currentTitle = v.findViewById(R.id.current_title);
        currentEmptyHint = v.findViewById(R.id.current_empty_hint);
        currentTokens = v.findViewById(R.id.current_tokens);
        currentMetrics = v.findViewById(R.id.current_metrics);
        currentMarks = v.findViewById(R.id.current_marks);
        badgeInner = v.findViewById(R.id.badge_inner_marks);
        badgeOuter = v.findViewById(R.id.badge_outer_marks);
        tvInnerMarks = v.findViewById(R.id.tv_inner_marks);
        tvOuterMarks = v.findViewById(R.id.tv_outer_marks);
        lastBadgeInner = -1;
        lastBadgeOuter = -1;

        cardFuture = v.findViewById(R.id.card_future);
        tvFutureSummary = v.findViewById(R.id.tv_future_summary);
        cardActivities = v.findViewById(R.id.card_activities);
        tvActivityCount = v.findViewById(R.id.tv_activity_count);
        cardUrgent = v.findViewById(R.id.card_urgent);
        tvUrgentSummary = v.findViewById(R.id.tv_urgent_summary);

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

        // 按压回弹 / 玻璃高光（PLAN-9 §3）
        Motion.pressSquash(cardFuture);
        Motion.pressSquash(cardActivities);
        Motion.pressSquash(cardUrgent);

        // 本轮 §A：当前任务浮卡挂一层微动装饰（叶片轻摆 + 光点闪烁）。
        // 装饰层以 index 0 加在卡片容器内，绘制层级落在卡片内容之下，压不住卡片里的文字与数字。
        GardenDecorView.attach(currentCard,
                GardenDecorView.mask(GardenDecorView.KIND_LEAF, GardenDecorView.KIND_SPARKLE),
                GardenDecorView.ANCHOR_BOTTOM_RIGHT, 11, 1, 0.8f);

        v.post(new Runnable() {
            @Override
            public void run() {
                if (getView() == null || !isAdded()) return;
                if (entered) {
                    startEntrySheenLoops();
                } else {
                    playEntrance();
                }
            }
        });
    }

    /** 一周刻度尺：周一到周日 7 列（周几 + 日号 Nunito + 圆点），今天上方番茄红细针 + tomato_text 加粗（纯装饰无点击）。 */
    private void setupWeekRuler(View root) {
        weekRuler = root.findViewById(R.id.week_ruler);
        if (!(weekRuler instanceof LinearLayout)) return;
        LinearLayout ruler = (LinearLayout) weekRuler;
        ruler.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        LocalDate today = LocalDate.now();
        LocalDate monday = today.minusDays(today.getDayOfWeek().getValue() - 1);
        Typeface todayFont = ResourcesCompat.getFont(requireContext(), R.font.nunito_black);
        for (int i = 0; i < 7; i++) {
            LocalDate day = monday.plusDays(i);
            View column = inflater.inflate(R.layout.item_week_ruler_day, ruler, false);
            View pin = column.findViewById(R.id.week_pin);
            TextView weekday = column.findViewById(R.id.week_weekday);
            TextView dayNumber = column.findViewById(R.id.week_day);
            View dot = column.findViewById(R.id.week_dot);
            boolean isToday = day.equals(today);
            weekday.setText(WEEKDAYS[i]);
            dayNumber.setText(String.valueOf(day.getDayOfMonth()));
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
            ruler.addView(column);
        }
    }

    /** 票扇滑动切换回调：交给现有点击/选中逻辑（计时忙时同样锁定提示，不改 pick 语义）。 */
    private void onFanStubSelect(int index) {
        AppState s = controller == null ? null : controller.state();
        if (s == null) return;
        List<CommittedEntry> committed = s.today.committed;
        // 卡组只包含今日承诺任务卡（空态仅有加号卡，不会触发滑动回调）
        if (index < 0 || index >= committed.size()) return;
        onTaskCardClick(committed.get(index));
    }

    /** 页面进入：页头 / 分区 / 简况卡 / 入口卡错峰 3D 上浮 + 玻璃高光扫过一次（尊重系统动画开关）。 */
    private void playEntrance() {
        if (entered) return;
        entered = true;
        long step = 70L;
        Motion.enterStagger(step, todayCardsContainer, weekRuler);
        // PLAN-14 §1.3：总览卡 / 当前任务卡入场略加强（上浮 28dp + 0.94 缩放 + 11° 轻 3D 翻入）
        Motion.enterUp3D(overviewCard, step * 2, 28f, 0.94f, 11f, 520L);
        Motion.enterUp3D(currentCard, step * 3, 28f, 0.94f, 11f, 520L);
        Motion.enterUp3D(cardFuture, step * 4, 20f, 0.96f, 8f, Motion.ENTER);
        Motion.enterUp3D(cardActivities, step * 5, 20f, 0.96f, 8f, Motion.ENTER);
        Motion.enterUp3D(cardUrgent, step * 6, 20f, 0.96f, 8f, Motion.ENTER);
        startEntrySheenLoops();
        currentCard.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (getView() == null) return;
                Motion.sheen(currentCard, 22f);
            }
        }, 140L);
        currentCard.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (getView() == null) return;
                startCurrentCardFloat();
            }
        }, 800L);
    }

    /** 三张入口浮卡错峰周期微光扫过（PLAN-14 §1.3）：每 11~13s 低 α 扫过一次，不常驻，尊重动画开关。 */
    private void startEntrySheenLoops() {
        if (getContext() == null || !Motion.animationsEnabled(requireContext())) return;
        scheduleEntrySheen(cardFuture, 2600L, 11000L);
        scheduleEntrySheen(cardActivities, 5800L, 13000L);
        scheduleEntrySheen(cardUrgent, 9000L, 12000L);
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
        backdrop = null;
        cancelCurrentCardAnimators();
        cancelCardAnimators();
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
        renderOverview(s);
        renderTodayCards(s);
        renderDetail(s);
        renderEntryCards(s);
        renderUrgentCard(s);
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

    /** 今日总览浮卡（PLAN-13 G2）：动态日期 / 液面球 + 滚动数字 / 分段完成进度 / 打断珠（每次 render 刷新并平滑过渡）。 */
    private void renderOverview(AppState s) {
        if (tvActivityDate != null) {
            LocalDate today = LocalDate.now();
            String monthDay = String.format(Locale.CHINA, "%d月%d日",
                    today.getMonthValue(), today.getDayOfMonth());
            tvActivityDate.setText(getString(R.string.list_date_fmt,
                    monthDay, WEEKDAYS[today.getDayOfWeek().getValue() - 1]));
        }
        // PLAN-13 G3：总览口径统一为「今日番茄进度」= 今日已完成番茄数 / 今日承诺任务的预估槽位（slots）总数
        int completedPomos = s.today.pomodorosCompleted;
        int plannedPomos = 0;
        int innerMarks = 0;
        int outerMarks = 0;
        for (CommittedEntry e : s.today.committed) {
            plannedPomos += e.slots.size();
            innerMarks += e.internalMarks.size();
            outerMarks += e.externalMarks.size();
        }
        int marks = innerMarks + outerMarks;
        float ratio = plannedPomos <= 0 ? 0f : Math.min(1f, completedPomos / (float) plannedPomos);
        if (overviewOrb != null) overviewOrb.setLevel(ratio);
        if (tvOverviewPomos != null) tvOverviewPomos.setNumber(completedPomos, true);
        if (overviewSegments != null) overviewSegments.setProgress(completedPomos, plannedPomos);
        if (overviewBeads != null) overviewBeads.setCounts(innerMarks, outerMarks);
        if (tvOverviewDone != null) {
            tvOverviewDone.setText(plannedPomos <= 0
                    ? getString(R.string.overview_pomo_empty)
                    : getString(R.string.overview_pomo_progress_fmt, completedPomos, plannedPomos));
        }
        if (tvOverviewMarks != null) {
            tvOverviewMarks.setText(getString(R.string.overview_marks_today_fmt, marks));
        }
    }

    private void renderTodayCards(AppState s) {
        if (todayCardsContainer == null) return;
        final List<CommittedEntry> committed = s.today.committed;
        final boolean empty = committed.isEmpty();
        // 新建入口已迁入今日任务清单页（PLAN-13 G1）；空态舞台居中仍显示加号票根卡 item_ticket_add_card
        StringBuilder sig = new StringBuilder();
        for (CommittedEntry e : committed) {
            sig.append(e.activityId).append('|').append(e.title)
                    .append('|').append(e.completed ? 1 : 0)
                    .append(';');
        }
        String nextSig = sig.toString();
        boolean rebuild = !nextSig.equals(lastCardsSignature);
        if (rebuild) {
            lastCardsSignature = nextSig;
            cancelCardAnimators();
            LayoutInflater inflater = LayoutInflater.from(requireContext());
            List<View> cards = new ArrayList<View>();
            int selectedIndex = 0;
            if (empty) {
                // 空态：舞台居中只显示虚线加号票根卡 item_ticket_add_card（add_ticket_body 点击新建）
                View addCard = inflater.inflate(R.layout.item_ticket_add_card, todayCardsContainer, false);
                bindAddTicketCard(addCard);
                final View addBody = addCard.findViewById(R.id.add_ticket_body);
                if (addBody != null) {
                    addBody.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            openTaskDetail(null);
                        }
                    });
                    Motion.pressSquash(addBody);
                }
                ImageView sprout = addCard.findViewById(R.id.add_deco);
                if (sprout != null) startCardDecoAnimation(sprout, 0);
                cards.add(addCard);
                todayCardsContainer.setCards(cards, 0, true);
                lastStyledSelectedId = null;
                return;
            }
            for (int i = 0; i < committed.size(); i++) {
                final CommittedEntry entry = committed.get(i);
                View card = inflater.inflate(R.layout.item_ticket_card, todayCardsContainer, false);
                card.setTag(entry.activityId);
                bindTicketCard(card, entry, i);
                View body = card.findViewById(R.id.task_card_body);
                if (body != null) {
                    body.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            onTaskCardClick(entry);
                        }
                    });
                }
                cards.add(card);
                if (entry.activityId.equals(selectedActivityId)) selectedIndex = i;
            }
            todayCardsContainer.setCards(cards, selectedIndex, true);
            lastStyledSelectedId = selectedActivityId;
        } else {
            if (empty) return;
            int selectedIndex = 0;
            if (selectedActivityId != null) {
                for (int i = 0; i < committed.size(); i++) {
                    if (selectedActivityId.equals(committed.get(i).activityId)) {
                        selectedIndex = i;
                        break;
                    }
                }
            }
            boolean selectionChanged = lastStyledSelectedId != null
                    && !lastStyledSelectedId.equals(selectedActivityId);
            if (selectionChanged) {
                todayCardsContainer.setSelectedIndex(selectedIndex, true);
                lastStyledSelectedId = selectedActivityId;
            }
        }
    }

    /** 加号票根卡纸面：白纸 TicketDrawable（撕口 + 虚线位于 0.72，存根区放小芽）。 */
    private void bindAddTicketCard(View addCard) {
        if (addCard == null) return;
        View addBody = addCard.findViewById(R.id.add_ticket_body);
        if (addBody == null) return;
        TicketDrawable bg = new TicketDrawable(requireContext());
        bg.setPaperColor(color(R.color.card));
        bg.setEdgeColor(color(R.color.line_strong));
        bg.setDashColor(color(R.color.line_strong));
        bg.setTearFraction(0.72f);
        bg.setTearRadiusDp(8f);
        bg.setDashInsetDp(12f);
        bg.setShadowEnabled(true);
        bg.setHighlightEnabled(true);
        addBody.setBackground(bg);
    }

    /** 票根卡绑定（PLAN-12 F1 / F4）：只显示任务名称，七套纸色 + 放大主插画 + 两枚漂浮小装饰按索引轮换，撕口虚线约 0.56。 */
    private void bindTicketCard(View card, final CommittedEntry entry, int index) {
        View body = card.findViewById(R.id.task_card_body);
        TextView title = card.findViewById(R.id.task_title);
        ImageView deco = card.findViewById(R.id.task_deco);
        if (body == null || title == null) return;

        int style = index % 7;
        int titleColor = R.color.ink;
        TicketDrawable bg = new TicketDrawable(requireContext());
        bg.setTearFraction(0.56f);
        bg.setTearRadiusDp(8f);
        bg.setDashInsetDp(12f);
        bg.setShadowEnabled(true);
        bg.setDepthEnabled(true);
        bg.setLift(6f);
        switch (style) {
            case 1:
                // 1 夜色猫：deep → deep_2 渐变 + on_deep 字
                bg.setGradient(color(R.color.deep), color(R.color.deep_2));
                bg.setDashColor(color(R.color.on_deep_muted));
                bg.setEdgeColor(color(R.color.glass_rim));
                bg.setHighlightEnabled(true);
                titleColor = R.color.on_deep;
                break;
            case 2:
                // 2 薄荷叶：tile_teal
                bg.setPaperColor(color(R.color.tile_teal));
                bg.setDashColor(color(R.color.line_strong));
                bg.setEdgeColor(color(R.color.line_strong));
                bg.setHighlightEnabled(true);
                break;
            case 3:
                // 3 奶油小鸟：tile_amber
                bg.setPaperColor(color(R.color.tile_amber));
                bg.setDashColor(color(R.color.line_strong));
                bg.setEdgeColor(color(R.color.line_strong));
                bg.setHighlightEnabled(true);
                break;
            case 4:
                // 4 云朵鲸鱼：tile_indigo
                bg.setPaperColor(color(R.color.tile_indigo));
                bg.setDashColor(color(R.color.line_strong));
                bg.setEdgeColor(color(R.color.line_strong));
                bg.setHighlightEnabled(true);
                break;
            case 5:
                // 5 白纸兔：白纸 card
                bg.setPaperColor(color(R.color.card));
                bg.setDashColor(color(R.color.line_strong));
                bg.setEdgeColor(color(R.color.line));
                bg.setHighlightEnabled(true);
                break;
            case 6:
                // 6 蝴蝶花园：tile_tomato
                bg.setPaperColor(color(R.color.tile_tomato));
                bg.setDashColor(color(R.color.line_strong));
                bg.setEdgeColor(color(R.color.line_strong));
                bg.setHighlightEnabled(true);
                break;
            default:
                // 0 番茄园：tile_tomato
                bg.setPaperColor(color(R.color.tile_tomato));
                bg.setDashColor(color(R.color.line_strong));
                bg.setEdgeColor(color(R.color.line_strong));
                bg.setHighlightEnabled(true);
                break;
        }
        body.setBackground(bg);

        title.setText(entry.title);
        title.setTextColor(color(titleColor));
        title.setPaintFlags(entry.completed
                ? (title.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG)
                : (title.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG));
        body.setAlpha(entry.completed ? 0.86f : 1f);

        if (deco != null) {
            deco.setImageResource(CARD_DECO[style]);
            startCardFloatAnimation(deco, index, 0, 4f, 2f, 0.98f, 1.02f);
        }
        ImageView floatA = card.findViewById(R.id.task_float_a);
        ImageView floatB = card.findViewById(R.id.task_float_b);
        float completionAlpha = entry.completed ? 0.86f : 1f;
        if (floatA != null) {
            floatA.setImageResource(CARD_FLOAT_DECO[style][0]);
            floatA.setImageTintList(ColorStateList.valueOf(color(CARD_FLOAT_TINT[style][0])));
            floatA.setAlpha(completionAlpha);
            startCardFloatAnimation(floatA, index, 1, 4f, 4f, 0.96f, 1.04f);
        }
        if (floatB != null) {
            floatB.setImageResource(CARD_FLOAT_DECO[style][1]);
            floatB.setImageTintList(ColorStateList.valueOf(color(CARD_FLOAT_TINT[style][1])));
            floatB.setAlpha(completionAlpha);
            startCardFloatAnimation(floatB, index, 2, 4f, 4f, 0.96f, 1.04f);
        }
    }

    /**
     * 任务卡主插画 / 漂浮小装饰持续微动效（PLAN-12 F4）：上下漂浮 ±ampDp、左右摇摆 ±swayDeg、
     * 缩放 scaleMin↔scaleMax，全部 REVERSE INFINITE（往返周期约 3.3~4.9s），按卡片索引与图层相位错开；
     * 尊重 Motion.animationsEnabled()，关闭动画时复位为静止帧；同 View 重复绑定时先取消旧 Animator，
     * View detach 时取消并从 cardAnimators 移除，重建卡片与 onDestroyView 统一取消防叠加 / 泄漏。
     */
    private void startCardFloatAnimation(final View view, int index, int slot, float ampDp,
                                         float swayDeg, float scaleMin, float scaleMax) {
        if (view == null || getContext() == null) return;
        Object old = view.getTag(R.id.task_deco);
        if (old instanceof Animator) {
            ((Animator) old).cancel();
            cardAnimators.remove(old);
            view.setTag(R.id.task_deco, null);
        }
        if (!Motion.animationsEnabled(requireContext())) {
            view.setTranslationY(0f);
            view.setRotation(0f);
            view.setScaleX(1f);
            view.setScaleY(1f);
            return;
        }
        float floatPx = ampDp * getResources().getDisplayMetrics().density;
        long floatDuration = 1750L + ((index + slot) % 3) * 280L;
        long swayDuration = 1650L + ((index + slot) % 4) * 240L;
        long scaleDuration = 1900L + ((index + slot * 2) % 3) * 260L;
        long phase = (index % 4) * 180L + slot * 320L;
        android.view.animation.AccelerateDecelerateInterpolator ease =
                new android.view.animation.AccelerateDecelerateInterpolator();
        ObjectAnimator floatAnim = ObjectAnimator.ofFloat(view, "translationY", 0f, -floatPx);
        floatAnim.setDuration(floatDuration);
        floatAnim.setRepeatCount(ValueAnimator.INFINITE);
        floatAnim.setRepeatMode(ValueAnimator.REVERSE);
        floatAnim.setInterpolator(ease);
        floatAnim.setStartDelay(phase);
        ObjectAnimator swayAnim = ObjectAnimator.ofFloat(view, "rotation", -swayDeg, swayDeg);
        swayAnim.setDuration(swayDuration);
        swayAnim.setRepeatCount(ValueAnimator.INFINITE);
        swayAnim.setRepeatMode(ValueAnimator.REVERSE);
        swayAnim.setInterpolator(ease);
        swayAnim.setStartDelay(phase + 140L);
        ObjectAnimator scaleXAnim = ObjectAnimator.ofFloat(view, "scaleX", scaleMin, scaleMax);
        scaleXAnim.setDuration(scaleDuration);
        scaleXAnim.setRepeatCount(ValueAnimator.INFINITE);
        scaleXAnim.setRepeatMode(ValueAnimator.REVERSE);
        scaleXAnim.setInterpolator(ease);
        scaleXAnim.setStartDelay(phase + 280L);
        ObjectAnimator scaleYAnim = ObjectAnimator.ofFloat(view, "scaleY", scaleMin, scaleMax);
        scaleYAnim.setDuration(scaleDuration);
        scaleYAnim.setRepeatCount(ValueAnimator.INFINITE);
        scaleYAnim.setRepeatMode(ValueAnimator.REVERSE);
        scaleYAnim.setInterpolator(ease);
        scaleYAnim.setStartDelay(phase + 280L);
        final AnimatorSet set = new AnimatorSet();
        set.playTogether(floatAnim, swayAnim, scaleXAnim, scaleYAnim);
        view.setTag(R.id.task_deco, set);
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                set.cancel();
                cardAnimators.remove(set);
            }
        });
        cardAnimators.add(set);
        set.start();
    }

    /** 存根插画持续微动效：上下漂浮 ±4dp + 轻微摇摆 ±3°（3~6s 往返）；尊重关闭动画；卡片 detach 时取消。 */
    private void startCardDecoAnimation(final View deco, int index) {
        if (deco == null || getContext() == null) return;
        if (!Motion.animationsEnabled(requireContext())) return;
        float floatPx = dp(4);
        long floatDuration = 3200L + (index % 3) * 400L;
        ObjectAnimator floatAnim = ObjectAnimator.ofFloat(deco, "translationY", 0f, -floatPx, 0f);
        floatAnim.setDuration(floatDuration);
        floatAnim.setRepeatCount(ValueAnimator.INFINITE);
        floatAnim.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        ObjectAnimator swayAnim = ObjectAnimator.ofFloat(deco, "rotation", -3f, 3f);
        swayAnim.setDuration(1900L + (index % 2) * 300L);
        swayAnim.setRepeatCount(ValueAnimator.INFINITE);
        swayAnim.setRepeatMode(ValueAnimator.REVERSE);
        swayAnim.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        final AnimatorSet set = new AnimatorSet();
        set.playTogether(floatAnim, swayAnim);
        set.setStartDelay((index % 4) * 220L);
        deco.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                set.cancel();
                cardAnimators.remove(set);
            }
        });
        cardAnimators.add(set);
        set.start();
    }

    private void cancelCardAnimators() {
        for (Animator animator : cardAnimators) {
            animator.cancel();
        }
        cardAnimators.clear();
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

    private void onTaskCardClick(final CommittedEntry entry) {
        AppState s = controller == null ? null : controller.state();
        if (s == null || entry == null) return;
        // 点选中的任务卡 → 打开任务详情页编辑（不改变选中；计时进行中也允许，详情页按锁定态显示操作）
        if (entry.activityId.equals(selectedActivityId)) {
            openTaskDetail(entry.activityId);
            return;
        }
        // 点侧卡 / 滑动切换：沿用原 pick 逻辑（计时运行 / 暂停中提示锁定）
        if (isTimerBusy(s)) {
            feedback(getString(R.string.today_pick_lock_reason));
            return;
        }
        selectedActivityId = entry.activityId;
        if (!entry.activityId.equals(s.today.currentActivityId)) {
            Map<String, Object> body = new LinkedHashMap<String, Object>();
            body.put("activityId", entry.activityId);
            controller.write("POST", "/api/today/pick", body);
        }
        render();
    }

    // ---------------- 当前任务卡（PLAN-13 G2 简化 + 图形化） ----------------

    private void renderDetail(AppState s) {
        final CommittedEntry sel = selectedEntry(s);
        if (sel == null) {
            currentEmptyHint.setVisibility(View.VISIBLE);
            currentTitle.setVisibility(View.GONE);
            currentTokens.setVisibility(View.GONE);
            currentMetrics.setVisibility(View.GONE);
            currentMarks.setVisibility(View.GONE);
            lastBadgeInner = -1;
            lastBadgeOuter = -1;
            cancelCurrentCardBadgeAnimators();
            return;
        }
        currentEmptyHint.setVisibility(View.GONE);
        currentTitle.setVisibility(View.VISIBLE);
        currentTokens.setVisibility(View.VISIBLE);
        currentMetrics.setVisibility(View.VISIBLE);
        currentMarks.setVisibility(View.VISIBLE);

        currentTitle.setText(sel.title);
        currentTitle.setPaintFlags(sel.completed
                ? (currentTitle.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG)
                : (currentTitle.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG));

        int total = sel.reservedBoxes();
        int used = sel.usedSlots();
        currentTokens.setTokens(total, used);
        currentMetrics.setText(numericText(
                getString(R.string.current_tokens_fmt, total, used), R.font.nunito_bold));

        bindMarkBadge(badgeInner, tvInnerMarks, sel.internalMarks.size(), true);
        bindMarkBadge(badgeOuter, tvOuterMarks, sel.externalMarks.size(), false);
    }

    /** 打断徽章（PLAN-13 G2）：内部 / 外部独立徽章；n>0 轻呼吸（数量变化先弹跳），n=0 低饱和静态。 */
    private void bindMarkBadge(final View badge, TextView label, int count, final boolean inner) {
        if (badge == null || label == null) return;
        label.setText(getString(inner ? R.string.current_inner_fmt : R.string.current_outer_fmt, count));
        int last = inner ? lastBadgeInner : lastBadgeOuter;
        if (last == count) return;
        if (inner) lastBadgeInner = count;
        else lastBadgeOuter = count;
        cancelBadgeBreath(inner);
        badge.animate().cancel();
        boolean animate = Motion.animationsEnabled(requireContext());
        if (!animate || count <= 0) {
            badge.setAlpha(count > 0 ? 1f : 0.55f);
            badge.setScaleX(1f);
            badge.setScaleY(1f);
            return;
        }
        badge.setAlpha(1f);
        if (last > 0) {
            // 数量变化：先弹跳一下再进入轻呼吸
            badge.setScaleX(0.82f);
            badge.setScaleY(0.82f);
            badge.animate().scaleX(1f).scaleY(1f)
                    .setDuration(280L)
                    .setInterpolator(new OvershootInterpolator(2.2f))
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            int latest = inner ? lastBadgeInner : lastBadgeOuter;
                            if (latest > 0 && Motion.animationsEnabled(requireContext())) {
                                startBadgeBreath(badge, inner);
                            }
                        }
                    })
                    .start();
        } else {
            badge.setScaleX(1f);
            badge.setScaleY(1f);
            startBadgeBreath(badge, inner);
        }
    }

    private void startBadgeBreath(final View badge, final boolean inner) {
        if (badge == null || !Motion.animationsEnabled(requireContext())) return;
        cancelBadgeBreath(inner);
        ObjectAnimator anim = ObjectAnimator.ofPropertyValuesHolder(badge,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.045f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.045f));
        anim.setDuration(1500L);
        anim.setStartDelay(inner ? 0L : 380L);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setRepeatMode(ValueAnimator.REVERSE);
        anim.setInterpolator(new AccelerateDecelerateInterpolator());
        anim.start();
        if (inner) badgeInnerBreath = anim;
        else badgeOuterBreath = anim;
    }

    private void cancelBadgeBreath(boolean inner) {
        Animator anim = inner ? badgeInnerBreath : badgeOuterBreath;
        if (anim != null) {
            anim.cancel();
            if (inner) badgeInnerBreath = null;
            else badgeOuterBreath = null;
        }
    }

    private void cancelCurrentCardBadgeAnimators() {
        cancelBadgeBreath(true);
        cancelBadgeBreath(false);
        if (badgeInner != null) {
            badgeInner.animate().cancel();
            badgeInner.setScaleX(1f);
            badgeInner.setScaleY(1f);
            badgeInner.setAlpha(1f);
        }
        if (badgeOuter != null) {
            badgeOuter.animate().cancel();
            badgeOuter.setScaleX(1f);
            badgeOuter.setScaleY(1f);
            badgeOuter.setAlpha(1f);
        }
    }

    /** 当前任务卡整体缓慢漂浮：translationY 0 → -3dp 往返（6s 周期），尊重动画开关。 */
    private void startCurrentCardFloat() {
        if (currentCard == null || !Motion.animationsEnabled(requireContext())) return;
        if (currentCardFloatAnimator != null && currentCardFloatAnimator.isRunning()) return;
        currentCardFloatAnimator = ObjectAnimator.ofFloat(currentCard, View.TRANSLATION_Y, 0f, -dp(3));
        currentCardFloatAnimator.setDuration(3000L);
        currentCardFloatAnimator.setRepeatMode(ValueAnimator.REVERSE);
        currentCardFloatAnimator.setRepeatCount(ValueAnimator.INFINITE);
        currentCardFloatAnimator.setInterpolator(new AccelerateDecelerateInterpolator());
        currentCardFloatAnimator.start();
    }

    private void cancelCurrentCardAnimators() {
        if (currentCardFloatAnimator != null) {
            currentCardFloatAnimator.cancel();
            currentCardFloatAnimator = null;
        }
        cancelCurrentCardBadgeAnimators();
    }

    // ---------------- 紧凑入口卡（摘要） ----------------

    private void renderEntryCards(AppState s) {
        int futureCount = 0;
        for (ActivityItem a : s.activityList) {
            if (isFuture(a)) futureCount++;
        }
        if (tvFutureSummary != null) {
            tvFutureSummary.setText(futureCount == 0
                    ? getString(R.string.list_future_empty_summary)
                    : getString(R.string.list_future_summary, futureCount));
        }
        if (tvActivityCount != null) {
            tvActivityCount.setText(getString(R.string.list_activity_count, s.activityList.size()));
        }
    }

    private void renderUrgentCard(AppState s) {
        int total = s.today.unplannedUrgent.size();
        int pending = 0;
        for (UnplannedItem item : s.today.unplannedUrgent) {
            if (!item.done) pending++;
        }
        if (total == 0) {
            tvUrgentSummary.setText(R.string.list_urgent_empty_card);
        } else {
            tvUrgentSummary.setText(getString(R.string.list_urgent_summary, total, pending));
        }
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
