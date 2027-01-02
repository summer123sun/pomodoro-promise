package com.xy.promisepromise.ui;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.res.ResourcesCompat;

import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.engine.Achievements;
import com.xy.promisepromise.engine.Summary;
import com.xy.promisepromise.engine.SystemClock;
import com.xy.promisepromise.local.AchievementStore;
import com.xy.promisepromise.model.Achievement;
import com.xy.promisepromise.model.SummaryData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 总结 · 成就页（批次 7）。
 *
 * 两段：
 *   - 总结段：年 / 月两个口径的聚合（Summary），数字全部来自引擎状态，
 *     日均番茄按「有记录日」分母（avgPerRecordDay），最长连做是范围内、
 *     当前连做是全局（两者口径不同，卡片上分别标注「本区间」「至今」）；
 *   - 成就段：27 枚徽章墙（Achievements），进度与解锁日期都是现算的。
 *
 * 取数走后台线程：引擎状态从本机存储读（读盘 + 全量 JSON 解析），
 * 算完再回主线程渲染，onCreate 里不做同步读盘。
 */
public class SummaryActivity extends AppCompatActivity
        implements AppController.Listener, SummaryAiCard.Host {

    private static final int SEG_SUMMARY = 0;
    private static final int SEG_ACHIEVEMENT = 1;
    private static final int MODE_YEAR = 0;
    private static final int MODE_MONTH = 1;
    private static final float CARD_RADIUS_DP = 24f;

    private AppController controller;
    private Summary summary;
    private Achievements achievements;
    private AchievementStore achievementStore;
    private SummaryAiCard aiCard;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private int segment = SEG_SUMMARY;
    private int mode = MODE_YEAR;
    /** 所看年份（"2026"）。 */
    private String selectedYear = "";
    /** 所看月份（"2026-01"；跨年时年份跟着月份走）。 */
    private String selectedMonth = "";
    /** 今天（yyyy-MM-dd）。 */
    private String today = "";

    private FrameLayout rootFrame;
    private ScrollView scroll;
    private ReviewBackdropDrawable backdrop;
    private GlassBackdropProvider backdropProvider;
    private int lastBackdropW;
    private int lastBackdropH;

    private TextView btnSegSummary;
    private TextView btnSegAchievement;
    private TextView btnModeYear;
    private TextView btnModeMonth;
    private View scrollYears;
    private LinearLayout containerYears;
    private View rowMonthNav;
    private TextView tvMonthTitle;
    private View emptyBox;
    private View dataBox;
    private TextView tvPomodoros;
    private TextView tvMinutes;
    private TextView tvActiveDays;
    private TextView tvRate;
    private TextView tvAvg;
    private TextView tvLongest;
    private TextView tvCurrent;
    private TextView tvBest;
    private TextView tvBestDate;
    private TrendChartView chart;
    private TextView tvTrendCaption;
    private TextView tvTip;
    private TextView tvAchOverview;
    private LinearLayout containerAchGroups;
    private View segmentSummary;
    private View segmentAchievement;

    /** 滚动时按 ≥90ms 节流刷新磨砂背板（与回顾页 / 反思页同一套节奏）。 */
    private final ViewTreeObserver.OnScrollChangedListener scrollListener =
            new ViewTreeObserver.OnScrollChangedListener() {
                @Override
                public void onScrollChanged() {
                    if (backdropProvider != null) backdropProvider.requestRefresh();
                }
            };

    /** 页面尺寸变化（首帧布局 / 旋转）后重抓一次磨砂背板。 */
    private final ViewTreeObserver.OnGlobalLayoutListener backdropLayoutListener =
            new ViewTreeObserver.OnGlobalLayoutListener() {
                @Override
                public void onGlobalLayout() {
                    if (backdropProvider == null || rootFrame == null) return;
                    int w = rootFrame.getWidth();
                    int h = rootFrame.getHeight();
                    if (w == lastBackdropW && h == lastBackdropH) return;
                    lastBackdropW = w;
                    lastBackdropH = h;
                    backdropProvider.requestRefresh();
                }
            };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_summary);

        controller = AppController.get(this);
        summary = new Summary(new SystemClock(), controller.rules());
        achievements = new Achievements(new SystemClock(), controller.rules());
        achievementStore = new AchievementStore(controller.localStore());

        rootFrame = (FrameLayout) findViewById(R.id.summary_root);
        backdrop = new ReviewBackdropDrawable(this);
        rootFrame.setBackground(backdrop);
        scroll = findViewById(R.id.summary_scroll);
        scroll.setBackground(null);
        backdropProvider = new GlassBackdropProvider();
        backdropProvider.setSource(rootFrame, null);
        rootFrame.getViewTreeObserver().addOnGlobalLayoutListener(backdropLayoutListener);
        scroll.getViewTreeObserver().addOnScrollChangedListener(scrollListener);

        bindViews();
        bindGlassCards();
        bindListeners();

        today = summary.today();
        if (today.length() >= 7) {
            selectedYear = today.substring(0, 4);
            selectedMonth = today.substring(0, 7);
        }

        aiCard = new SummaryAiCard(findViewById(R.id.card_summary_ai), this);
        aiCard.attach(controller);

        applySegment();
        applyMode();
        reload();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (controller == null) return;
        controller.addListener(this);
        // 拉一次状态：触发惰性日切与惰性结算，拿到当天真实数据
        controller.refresh();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (controller != null) controller.removeListener(this);
    }

    @Override
    protected void onDestroy() {
        if (aiCard != null) {
            aiCard.release();
            aiCard = null;
        }
        executor.shutdownNow();
        if (scroll != null) {
            ViewTreeObserver vto = scroll.getViewTreeObserver();
            if (vto.isAlive()) vto.removeOnScrollChangedListener(scrollListener);
        }
        if (rootFrame != null) {
            ViewTreeObserver vto = rootFrame.getViewTreeObserver();
            if (vto.isAlive()) vto.removeOnGlobalLayoutListener(backdropLayoutListener);
        }
        if (backdropProvider != null) {
            backdropProvider.release();
            backdropProvider = null;
        }
        if (backdrop != null) {
            backdrop.stop();
            backdrop = null;
        }
        super.onDestroy();
    }

    @Override
    public void onChanged() {
        reload();
    }

    @Override
    public void onError(String message) {
        Ui.show(scroll, message);
    }

    @Override
    public void onNotice(String message) {
        Ui.show(scroll, message);
    }

    @Override
    public void openAiSettings() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra(MainActivity.EXTRA_OPEN_AI_SETTINGS, true);
        startActivity(intent);
    }

    // ---------------- 绑定 ----------------

    private void bindViews() {
        btnSegSummary = findViewById(R.id.btn_seg_summary);
        btnSegAchievement = findViewById(R.id.btn_seg_achievement);
        btnModeYear = findViewById(R.id.btn_mode_year);
        btnModeMonth = findViewById(R.id.btn_mode_month);
        scrollYears = findViewById(R.id.scroll_years);
        containerYears = findViewById(R.id.container_years);
        rowMonthNav = findViewById(R.id.row_month_nav);
        tvMonthTitle = findViewById(R.id.tv_summary_month_title);
        emptyBox = findViewById(R.id.summary_empty_box);
        dataBox = findViewById(R.id.summary_data_box);
        segmentSummary = findViewById(R.id.segment_summary);
        segmentAchievement = findViewById(R.id.segment_achievement);
        tvPomodoros = findViewById(R.id.tv_sum_pomodoros);
        tvMinutes = findViewById(R.id.tv_sum_minutes);
        tvActiveDays = findViewById(R.id.tv_sum_active_days);
        tvRate = findViewById(R.id.tv_sum_rate);
        tvAvg = findViewById(R.id.tv_sum_avg);
        tvLongest = findViewById(R.id.tv_sum_longest);
        tvCurrent = findViewById(R.id.tv_sum_current);
        tvBest = findViewById(R.id.tv_sum_best);
        tvBestDate = findViewById(R.id.tv_sum_best_date);
        chart = findViewById(R.id.chart_summary);
        tvTrendCaption = findViewById(R.id.tv_summary_trend_caption);
        tvTip = findViewById(R.id.tv_summary_tip);
        tvAchOverview = findViewById(R.id.tv_ach_overview);
        containerAchGroups = findViewById(R.id.container_ach_groups);
    }

    private void bindGlassCards() {
        int[] cards = { R.id.card_overview, R.id.card_stats, R.id.card_trend,
                R.id.card_summary_tip, R.id.card_summary_ai };
        for (int id : cards) {
            View view = findViewById(id);
            if (!(view instanceof GlassCardView)) continue;
            GlassCardView card = (GlassCardView) view;
            card.setCornerRadiusDp(CARD_RADIUS_DP);
            card.setElevation(0f);
            card.setBackdropProvider(backdropProvider);
        }
    }

    private void bindListeners() {
        findViewById(R.id.btn_summary_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                finish();
            }
        });
        btnSegSummary.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                segment = SEG_SUMMARY;
                applySegment();
            }
        });
        btnSegAchievement.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                segment = SEG_ACHIEVEMENT;
                applySegment();
            }
        });
        btnModeYear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                mode = MODE_YEAR;
                applyMode();
                reload();
            }
        });
        btnModeMonth.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                mode = MODE_MONTH;
                applyMode();
                reload();
            }
        });
        findViewById(R.id.btn_summary_month_prev).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                shiftMonth(-1);
                reload();
            }
        });
        findViewById(R.id.btn_summary_month_next).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                shiftMonth(1);
                reload();
            }
        });
    }

    // ---------------- 取数与渲染 ----------------

    /** 后台读盘 + 聚合，回主线程渲染。 */
    private void reload() {
        if (controller == null) return;
        final int md = mode;
        final String year = selectedYear;
        final String month = selectedMonth;
        executor.execute(new Runnable() {
            @Override
            public void run() {
                Map<String, Object> state = controller.localStore().loadState();
                SummaryData data = (md == MODE_YEAR)
                        ? summary.year(state, year)
                        : summary.month(state, month);
                List<Achievement> list = achievements.evaluate(state, data, achievementStore.load());
                Map<String, Integer> yearTotals = achievements.yearPomodoros(state);
                final SummaryData fData = data;
                final List<Achievement> fList = list;
                final Map<String, Integer> fYears = yearTotals;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        render(fData, fList, fYears);
                    }
                });
            }
        });
    }

    private void render(SummaryData data, List<Achievement> list, Map<String, Integer> yearTotals) {
        boolean empty = (data == null) || data.isEmpty();
        emptyBox.setVisibility(empty ? View.VISIBLE : View.GONE);
        dataBox.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (!empty) {
            renderNumbers(data);
            renderTrend(data);
            renderTip(data);
        }
        renderScope(data, yearTotals);
        renderAchievements(list);
        if (aiCard != null) {
            aiCard.setScope(scopeKey(), scopeLabel(), data);
        }
    }

    /** 范围控件（年份胶囊 / 月份导航）。 */
    private void renderScope(SummaryData data, Map<String, Integer> yearTotals) {
        if (mode == MODE_YEAR) {
            renderYearChips(yearTotals);
        } else {
            tvMonthTitle.setText(monthTitle());
        }
    }

    /**
     * 年份胶囊：只列出现过记录的年份（口径取 Achievements.yearPomodoros 的 key），
     * 外加今年与当前所选年份（保证它们一定可选）。
     */
    private void renderYearChips(Map<String, Integer> yearTotals) {
        containerYears.removeAllViews();
        Map<String, Integer> totals = new LinkedHashMap<String, Integer>();
        if (yearTotals != null) {
            totals.putAll(yearTotals);
        }
        if (today.length() >= 4 && !totals.containsKey(today.substring(0, 4))) {
            totals.put(today.substring(0, 4), Integer.valueOf(0));
        }
        if (selectedYear != null && !selectedYear.isEmpty() && !totals.containsKey(selectedYear)) {
            totals.put(selectedYear, Integer.valueOf(0));
        }
        List<String> years = new ArrayList<String>(totals.keySet());
        Collections.sort(years, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return b.compareTo(a);
            }
        });
        for (final String year : years) {
            containerYears.addView(buildYearChip(year, totals.get(year)));
        }
    }

    /** 一个年份胶囊（显示该年的累计番茄数，方便直接比较）。 */
    private View buildYearChip(final String year, Integer count) {
        TextView chip = new TextView(this);
        chip.setText(getString(R.string.summary_year_chip_fmt, year,
                count == null ? Integer.valueOf(0) : count));
        chip.setTextSize(13f);
        chip.setTypeface(ResourcesCompat.getFont(this, R.font.misans));
        chip.setPadding(dp(16), dp(8), dp(16), dp(8));
        boolean on = year.equals(selectedYear);
        chip.setBackgroundResource(on ? R.drawable.bg_reflect_chip_on : R.drawable.bg_reflect_chip_off);
        chip.setTextColor(getResources().getColor(on ? R.color.tomato_text : R.color.muted_ink));
        chip.setClickable(true);
        chip.setFocusable(true);
        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                selectedYear = year;
                applyMode();
                reload();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        chip.setLayoutParams(lp);
        return chip;
    }

    /** 概览与副数据两排数字。 */
    private void renderNumbers(SummaryData data) {
        tvPomodoros.setText(String.valueOf(data.totalPomodoros));
        tvMinutes.setText(String.valueOf(data.totalMinutes));
        tvActiveDays.setText(String.valueOf(data.activeDays));
        tvRate.setText(data.completionRate + "%");
        tvAvg.setText(fmt1(data.avgPerRecordDay));
        tvLongest.setText(String.valueOf(data.longestStreak));
        tvCurrent.setText(String.valueOf(data.currentStreak));
        tvBest.setText(String.valueOf(data.bestDayPomodoros));
        tvBestDate.setText((data.bestDay == null || data.bestDay.isEmpty()) ? "-" : data.bestDay);
    }

    /** 趋势：年视图每月一根，月视图每天一根。 */
    private void renderTrend(SummaryData data) {
        Map<String, Integer> byDate = new LinkedHashMap<String, Integer>();
        for (SummaryData.DayPoint point : data.daily) {
            byDate.put(point.date, Integer.valueOf(point.pomodoros));
        }
        int[] values;
        String[] labels;
        if (mode == MODE_YEAR) {
            values = new int[12];
            labels = new String[12];
            for (int i = 0; i < 12; i++) {
                labels[i] = String.valueOf(i + 1);
            }
            for (SummaryData.DayPoint point : data.daily) {
                int m = monthOf(point.date);
                if (m >= 1 && m <= 12) {
                    values[m - 1] += point.pomodoros;
                }
            }
            tvTrendCaption.setText(getString(R.string.summary_trend_caption_year_fmt, scopeLabel()));
        } else {
            int days = Math.max(1, data.calendarDays);
            values = new int[days];
            labels = new String[days];
            String prefix = data.scope + "-";
            for (int d = 1; d <= days; d++) {
                String date = prefix + (d < 10 ? "0" + d : String.valueOf(d));
                Integer v = byDate.get(date);
                values[d - 1] = (v == null) ? 0 : v.intValue();
                // 每天一根时只标 1 / 5 / 10 …，避免标签挤在一起
                labels[d - 1] = (d == 1 || d % 5 == 0) ? String.valueOf(d) : "";
            }
            tvTrendCaption.setText(getString(R.string.summary_trend_caption_month_fmt, scopeLabel()));
        }
        chart.setData(values, labels);
    }

    /** 重点提示：一句话结论，数字全部取自聚合结果。 */
    private void renderTip(SummaryData data) {
        String word = scopeWord();
        String avgError = fmt1(data.avgEstimateError);
        if (data.tasksTotal > 0) {
            tvTip.setText(getString(R.string.summary_tip_scope_fmt, word,
                    Integer.valueOf(data.activeDays), Integer.valueOf(data.longestStreak),
                    avgError, Integer.valueOf(data.completionRate)));
        } else {
            tvTip.setText(getString(R.string.summary_tip_scope_no_task_fmt, word,
                    Integer.valueOf(data.activeDays), Integer.valueOf(data.longestStreak), avgError));
        }
    }

    /** 成就墙：按层级分组，每枚徽章一行。 */
    private void renderAchievements(List<Achievement> list) {
        containerAchGroups.removeAllViews();
        if (list == null || list.isEmpty()) return;
        int unlocked = 0;
        for (Achievement a : list) {
            if (a.unlocked) unlocked++;
        }
        tvAchOverview.setText(getString(R.string.summary_ach_overview_fmt,
                Integer.valueOf(unlocked), Integer.valueOf(list.size())));
        for (int tier = 1; tier < Achievement.TIER_NAMES.length; tier++) {
            List<Achievement> group = new ArrayList<Achievement>();
            int groupUnlocked = 0;
            for (Achievement a : list) {
                if (a.tier != tier) continue;
                group.add(a);
                if (a.unlocked) groupUnlocked++;
            }
            if (group.isEmpty()) continue;
            containerAchGroups.addView(buildTierHeader(tier, groupUnlocked, group.size()));
            for (Achievement a : group) {
                containerAchGroups.addView(buildBadgeRow(a));
            }
        }
    }

    /** 层级分组标题（层级名 + 该组解锁计数）。 */
    private View buildTierHeader(int tier, int unlocked, int total) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(18);
        header.setLayoutParams(lp);

        TextView name = new TextView(this);
        name.setText(Achievement.TIER_NAMES[tier]);
        name.setTextSize(15f);
        name.setTextColor(getResources().getColor(R.color.ink));
        name.setTypeface(ResourcesCompat.getFont(this, R.font.misans), android.graphics.Typeface.BOLD);
        header.addView(name);

        TextView count = new TextView(this);
        count.setText(getString(R.string.summary_ach_tier_count_fmt,
                Integer.valueOf(unlocked), Integer.valueOf(total)));
        count.setTextSize(12f);
        count.setTextColor(getResources().getColor(R.color.muted_ink));
        count.setTypeface(ResourcesCompat.getFont(this, R.font.misans));
        LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        countLp.leftMargin = dp(8);
        header.addView(count, countLp);
        return header;
    }

    /** 一枚徽章：自绘图标 + 标题 + 说明 + 进度（未解锁）或解锁日期（已解锁）。 */
    private View buildBadgeRow(Achievement a) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(12);
        row.setLayoutParams(rowLp);

        AchievementBadgeView badge = new AchievementBadgeView(this);
        badge.setAchievement(a);
        badge.setContentDescription(getString(R.string.summary_ach_badge_desc_fmt, a.title,
                getString(a.unlocked ? R.string.summary_ach_state_unlocked
                        : R.string.summary_ach_state_locked)));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(dp(46), dp(46));
        row.addView(badge, badgeLp);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams columnLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        columnLp.leftMargin = dp(12);
        row.addView(column, columnLp);

        TextView title = new TextView(this);
        title.setText(a.title);
        title.setTextSize(15f);
        title.setTextColor(getResources().getColor(R.color.ink));
        title.setTypeface(ResourcesCompat.getFont(this, R.font.misans), android.graphics.Typeface.BOLD);
        column.addView(title);

        TextView desc = new TextView(this);
        desc.setText(a.description);
        desc.setTextSize(12f);
        desc.setTextColor(getResources().getColor(R.color.muted_ink));
        desc.setTypeface(ResourcesCompat.getFont(this, R.font.misans));
        desc.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        column.addView(desc);

        TextView meta = new TextView(this);
        meta.setTextSize(11f);
        meta.setTextColor(getResources().getColor(R.color.muted_ink));
        meta.setTypeface(ResourcesCompat.getFont(this, R.font.misans));
        if (a.unlocked) {
            meta.setText(getString(R.string.summary_ach_unlocked_fmt, a.unlockDate));
        } else {
            meta.setText(getString(R.string.summary_ach_progress_fmt,
                    fmtNum(a.progress), fmtNum(a.target)));
        }
        column.addView(meta);
        return row;
    }

    // ---------------- 状态切换 ----------------

    private void applySegment() {
        boolean summaryOn = (segment == SEG_SUMMARY);
        segmentSummary.setVisibility(summaryOn ? View.VISIBLE : View.GONE);
        segmentAchievement.setVisibility(summaryOn ? View.GONE : View.VISIBLE);
        btnSegSummary.setBackgroundResource(summaryOn
                ? R.drawable.bg_reflect_chip_on : R.drawable.bg_reflect_chip_off);
        btnSegSummary.setTextColor(getResources().getColor(summaryOn
                ? R.color.tomato_text : R.color.muted_ink));
        btnSegAchievement.setBackgroundResource(summaryOn
                ? R.drawable.bg_reflect_chip_off : R.drawable.bg_reflect_chip_on);
        btnSegAchievement.setTextColor(getResources().getColor(summaryOn
                ? R.color.muted_ink : R.color.tomato_text));
    }

    private void applyMode() {
        boolean yearOn = (mode == MODE_YEAR);
        scrollYears.setVisibility(yearOn ? View.VISIBLE : View.GONE);
        rowMonthNav.setVisibility(yearOn ? View.GONE : View.VISIBLE);
        btnModeYear.setBackgroundResource(yearOn
                ? R.drawable.bg_reflect_chip_on : R.drawable.bg_reflect_chip_off);
        btnModeYear.setTextColor(getResources().getColor(yearOn
                ? R.color.tomato_text : R.color.muted_ink));
        btnModeMonth.setBackgroundResource(yearOn
                ? R.drawable.bg_reflect_chip_off : R.drawable.bg_reflect_chip_on);
        btnModeMonth.setTextColor(getResources().getColor(yearOn
                ? R.color.muted_ink : R.color.tomato_text));
        if (!yearOn) {
            tvMonthTitle.setText(monthTitle());
        }
    }

    /** 月份前后翻（跨年时年份跟着月份走）。 */
    private void shiftMonth(int delta) {
        if (selectedMonth.length() < 7) return;
        int year = Integer.parseInt(selectedMonth.substring(0, 4));
        int month = Integer.parseInt(selectedMonth.substring(5, 7));
        int total = year * 12 + (month - 1) + delta;
        int newYear = total / 12;
        int newMonth = total % 12 + 1;
        selectedMonth = String.format(Locale.US, "%04d-%02d",
                Integer.valueOf(newYear), Integer.valueOf(newMonth));
    }

    // ---------------- 文案辅助 ----------------

    /** 当前区间的存储分桶键（年 "2026" / 月 "2026-01"）。 */
    private String scopeKey() {
        return (mode == MODE_YEAR) ? selectedYear : selectedMonth;
    }

    /** 当前区间的展示名（"2026 年" / "2026 年 1 月"）。 */
    private String scopeLabel() {
        if (mode == MODE_YEAR) {
            return getString(R.string.summary_scope_year_fmt, Integer.valueOf(yearOf(selectedYear)));
        }
        return monthTitle();
    }

    /** 提示语里的范围称呼（今年 / 本月 / 某年某月）。 */
    private String scopeWord() {
        if (mode == MODE_YEAR) {
            if (selectedYear.equals(today.substring(0, 4))) {
                return getString(R.string.summary_scope_this_year);
            }
            return getString(R.string.summary_scope_year_fmt, Integer.valueOf(yearOf(selectedYear)));
        }
        if (selectedMonth.equals(today.substring(0, 7))) {
            return getString(R.string.summary_scope_this_month);
        }
        return monthTitle();
    }

    private String monthTitle() {
        if (selectedMonth.length() < 7) return selectedMonth;
        return getString(R.string.summary_scope_month_fmt,
                Integer.valueOf(yearOf(selectedMonth)),
                Integer.valueOf(monthOf(selectedMonth)));
    }

    private static int yearOf(String date) {
        if (date == null || date.length() < 4) return 0;
        try {
            return Integer.parseInt(date.substring(0, 4));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int monthOf(String date) {
        if (date == null || date.length() < 7) return 0;
        try {
            return Integer.parseInt(date.substring(5, 7));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** 小数保留一位（整数不带小数点）。 */
    private static String fmt1(double value) {
        double v = Math.round(value * 10d) / 10d;
        if (v == Math.rint(v)) return String.valueOf((long) v);
        return String.valueOf(v);
    }

    /** 进度数值（整数不带小数点）。 */
    private static String fmtNum(double value) {
        double v = Math.round(value * 10d) / 10d;
        if (v == Math.rint(v)) return String.valueOf((long) v);
        return String.valueOf(v);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
