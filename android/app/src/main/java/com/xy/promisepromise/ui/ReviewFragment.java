package com.xy.promisepromise.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.res.ResourcesCompat;
import androidx.fragment.app.Fragment;

import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.engine.Rules;
import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.local.DailyReflectionStore;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.CommittedEntry;
import com.xy.promisepromise.model.RecordRow;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 回顾页（参考设计稿重构）：月历 → 今日专注 → 任务表现分析 → 专注趋势 → 每日反思入口。
 *
 * 数据全部来自真实记录：今天的承诺看活数据，往期看按天归档的快照；
 * 专注趋势取记录表里的每日番茄数，不写死任何数字。
 */
public class ReviewFragment extends Fragment implements AppController.Listener {

    private static final String[] WEEK_HEADS = { "日", "一", "二", "三", "四", "五", "六" };
    private static final float CARD_RADIUS_DP = 24f;
    private static final int TREND_WEEK_DAYS = 7;
    private static final int TREND_MONTH_DAYS = 30;

    private AppController controller;
    private LocalDate selectedDate;
    private YearMonth shownMonth;
    private int trendDays = TREND_WEEK_DAYS;

    private TextView tvMonthTitle;
    private LinearLayout calendarHeader;
    private LinearLayout calendarGrid;
    private TextView tvFocusPomodoros;
    private TextView tvFocusMinutes;
    private TextView tvFocusTasks;
    private ReviewRingView ringRate;
    private TextView tvPlanCount;
    private TextView tvActualCount;
    private TextView tvPerformanceTip;
    private TrendChartView trendChart;
    private TextView btnTrendWeek;
    private TextView btnTrendMonth;
    private TextView tvReflectionState;
    private View rowReflection;
    /** 年度总结 · 成就入口行。 */
    private View rowSummaryEntry;
    /** 专注卡的标题：看今天叫「今日专注」，看往期日叫「当日专注」。 */
    private TextView tvFocusTitle;
    /** 每日反思入口的副标题：看今天叫「回顾今日表现」，往期日叫「回顾当日表现」。 */
    private TextView tvReflectionSub;

    private ReviewBackdropDrawable backdrop;
    private GlassBackdropProvider backdropProvider;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_review, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        tvMonthTitle = v.findViewById(R.id.tv_month_title);
        calendarHeader = v.findViewById(R.id.calendar_header);
        calendarGrid = v.findViewById(R.id.calendar_grid);
        tvFocusTitle = v.findViewById(R.id.tv_focus_title);
        tvFocusPomodoros = v.findViewById(R.id.tv_focus_pomodoros);
        tvFocusMinutes = v.findViewById(R.id.tv_focus_minutes);
        tvFocusTasks = v.findViewById(R.id.tv_focus_tasks);
        ringRate = v.findViewById(R.id.ring_rate);
        tvPlanCount = v.findViewById(R.id.tv_plan_count);
        tvActualCount = v.findViewById(R.id.tv_actual_count);
        tvPerformanceTip = v.findViewById(R.id.tv_performance_tip);
        trendChart = v.findViewById(R.id.trend_chart);
        btnTrendWeek = v.findViewById(R.id.btn_trend_week);
        btnTrendMonth = v.findViewById(R.id.btn_trend_month);
        tvReflectionState = v.findViewById(R.id.tv_reflection_state);
        tvReflectionSub = v.findViewById(R.id.tv_reflection_sub);
        rowReflection = v.findViewById(R.id.row_reflection);
        rowSummaryEntry = v.findViewById(R.id.row_summary_entry);

        backdrop = new ReviewBackdropDrawable(requireContext());
        v.setBackground(backdrop);
        backdropProvider = new GlassBackdropProvider();
        backdropProvider.setSource(v, null);

        bindGlassCard(v.findViewById(R.id.card_calendar_top));
        bindGlassCard(v.findViewById(R.id.card_focus));
        bindGlassCard(v.findViewById(R.id.card_performance));
        bindGlassCard(v.findViewById(R.id.card_trend));

        selectedDate = LocalDate.now();
        shownMonth = YearMonth.from(selectedDate);
        buildWeekHead();

        v.findViewById(R.id.btn_month_prev).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                shownMonth = shownMonth.minusMonths(1);
                renderCalendar();
            }
        });
        v.findViewById(R.id.btn_month_next).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                shownMonth = shownMonth.plusMonths(1);
                renderCalendar();
            }
        });
        rowReflection.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                openReflection();
            }
        });
        rowSummaryEntry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                openSummary();
            }
        });
        v.findViewById(R.id.btn_focus_detail).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                openReflection();
            }
        });
        btnTrendWeek.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                trendDays = TREND_WEEK_DAYS;
                applyTrendToggle();
            }
        });
        btnTrendMonth.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                trendDays = TREND_MONTH_DAYS;
                applyTrendToggle();
            }
        });
    }

    @Override
    public void onStart() {
        super.onStart();
        controller = ((MainActivity) requireActivity()).controller();
        controller.addListener(this);
        // 从别的 Tab 切回回顾页时也要刷新记录与统计（否则趋势图 / 日历绿点 / 往期专注分钟是旧数据）
        controller.refreshReview();
        if (controller.state() == null) {
            controller.refresh();
        } else {
            render();
        }
    }

    @Override
    public void onStop() {
        super.onStop();
        if (controller != null) controller.removeListener(this);
    }

    @Override
    public void onDestroyView() {
        if (backdropProvider != null) backdropProvider.release();
        backdropProvider = null;
        backdrop = null;
        controller = null;
        super.onDestroyView();
    }

    @Override
    public void onChanged() {
        render();
    }

    @Override
    public void onError(String message) {
        feedback(message);
    }

    @Override
    public void onNotice(String message) {
        feedback(message);
    }

    // ---------------- 渲染 ----------------

    private void render() {
        if (controller == null || calendarGrid == null) return;
        renderCalendar();
        renderFocus();
        renderPerformance();
        renderTrend();
        renderReflectionState();
    }

    /** 月历：所看月份的日期格（选中 / 今天 / 未来 / 有记录四种格态）。 */
    private void renderCalendar() {
        tvMonthTitle.setText(shownMonth.getYear() + " 年 " + shownMonth.getMonthValue() + " 月");
        calendarGrid.removeAllViews();
        LocalDate today = LocalDate.now();
        int offset = shownMonth.atDay(1).getDayOfWeek().getValue() % 7;
        int day = 1;
        for (int row = 0; row < 6; row++) {
            LinearLayout line = new LinearLayout(requireContext());
            line.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 7; col++) {
                LocalDate date = null;
                if (row == 0 && col < offset) {
                    date = null;
                } else if (day <= shownMonth.lengthOfMonth()) {
                    date = shownMonth.atDay(day++);
                }
                line.addView(buildDayCell(date, today));
            }
            calendarGrid.addView(line);
        }
    }

    /** 一个日期格：圆形底 + 日期数字 + 有记录时的小绿点。 */
    private View buildDayCell(final LocalDate date, LocalDate today) {
        LinearLayout cell = new LinearLayout(requireContext());
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cell.setLayoutParams(lp);

        TextView num = new TextView(requireContext());
        num.setGravity(Gravity.CENTER);
        num.setTextSize(13f);
        num.setTypeface(ResourcesCompat.getFont(requireContext(), R.font.misans));
        LinearLayout.LayoutParams numLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        num.setLayoutParams(numLp);
        if (date == null) {
            cell.addView(num);
            return cell;
        }
        num.setText(String.valueOf(date.getDayOfMonth()));
        boolean future = date.isAfter(today);
        boolean selected = date.equals(selectedDate);
        if (selected) {
            num.setBackgroundResource(R.drawable.bg_review_date_cell_selected);
            num.setTextColor(getResources().getColor(R.color.on_primary));
        } else if (date.equals(today)) {
            num.setBackgroundResource(R.drawable.bg_review_date_cell_today);
            num.setTextColor(getResources().getColor(R.color.tomato_text));
        } else if (future) {
            num.setBackgroundResource(R.drawable.bg_review_date_cell_future);
            num.setTextColor(getResources().getColor(R.color.muted));
        } else {
            num.setBackgroundResource(R.drawable.bg_review_date_cell);
            num.setTextColor(getResources().getColor(R.color.ink));
        }
        cell.addView(num);

        View dot = new View(requireContext());
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(5), dp(5));
        dotLp.topMargin = dp(2);
        dot.setLayoutParams(dotLp);
        dot.setBackgroundResource(R.drawable.bg_dot_green);
        RecordRow row = recordOf(date.toString());
        int pomodoros = (row == null) ? 0 : row.pomodoros;
        dot.setVisibility(pomodoros > 0 ? View.VISIBLE : View.INVISIBLE);
        cell.addView(dot);

        if (!future) {
            cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    selectedDate = date;
                    render();
                }
            });
        }
        return cell;
    }

    /** 星期表头。 */
    private void buildWeekHead() {
        calendarHeader.removeAllViews();
        for (String head : WEEK_HEADS) {
            TextView view = new TextView(requireContext());
            view.setGravity(Gravity.CENTER);
            view.setText(head);
            view.setTextSize(12f);
            view.setTextColor(getResources().getColor(R.color.muted_ink));
            view.setTypeface(ResourcesCompat.getFont(requireContext(), R.font.misans));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            view.setLayoutParams(lp);
            calendarHeader.addView(view);
        }
    }

    /** 今日专注：完成番茄 / 专注分钟 / 完成任务。 */
    private void renderFocus() {
        AppState s = controller.state();
        String iso = selectedDate.toString();
        boolean isToday = selectedDate.equals(LocalDate.now());
        RecordRow row = recordOf(iso);
        int pomodoros = isToday ? ((s != null && s.today != null) ? s.today.pomodorosCompleted : 0)
                : ((row != null) ? row.pomodoros : 0);
        int minutes = focusMinutes(s, isToday, pomodoros);
        List<Promise> promises = promisesOf(s);
        int tasks = 0;
        for (Promise p : promises) {
            if (p.completed) tasks++;
        }
        // 往期日期看的是那一天的专注，标题不能一律写「今日专注」
        if (tvFocusTitle != null) {
            tvFocusTitle.setText(isToday
                    ? getString(R.string.review2_focus_title)
                    : getString(R.string.review2_focus_title_day));
        }
        if (tvReflectionSub != null) {
            tvReflectionSub.setText(isToday
                    ? getString(R.string.review2_reflection_subtitle)
                    : getString(R.string.review2_reflection_subtitle_day));
        }
        tvFocusPomodoros.setText(String.valueOf(pomodoros));
        tvFocusMinutes.setText(String.valueOf(minutes));
        tvFocusTasks.setText(String.valueOf(tasks));
    }

    /** 任务表现分析：完成率圆环 + 计划 vs 实际 + 建议。 */
    private void renderPerformance() {
        AppState s = controller.state();
        List<Promise> promises = promisesOf(s);
        int total = promises.size();
        int done = 0;
        int plan = 0;
        int actual = 0;
        for (Promise p : promises) {
            if (p.completed) done++;
            plan += p.reserved;
            actual += p.used;
        }
        int rate = (total == 0) ? 0 : Math.round(done * 100f / total);
        ringRate.setPercent(rate, getString(R.string.review2_rate_label));
        tvPlanCount.setText(getString(R.string.review2_plan_fmt, plan));
        tvActualCount.setText(getString(R.string.review2_actual_fmt, actual));
        tvPerformanceTip.setText(performanceTip(rate, plan, actual, total));
    }

    /** 建议语按当天真实数据给。 */
    private String performanceTip(int rate, int plan, int actual, int total) {
        if (total == 0) return getString(R.string.review2_tip_empty);
        if (actual > plan) return getString(R.string.review2_tip_under);
        if (rate < 60) return getString(R.string.review2_tip_more);
        if (plan - actual >= 2) return getString(R.string.review2_tip_lower);
        return getString(R.string.review2_tip_ok);
    }

    /** 专注趋势：最近 7 天或 30 天的每日番茄数。 */
    private void renderTrend() {
        List<RecordRow> rows = controller.records();
        LocalDate today = LocalDate.now();
        int count = trendDays;
        int[] values = new int[count];
        String[] labels = new String[count];
        for (int i = 0; i < count; i++) {
            LocalDate date = today.minusDays(count - 1 - i);
            String iso = date.toString();
            int value = 0;
            if (rows != null) {
                for (RecordRow row : rows) {
                    if (row != null && iso.equals(row.date)) value = row.pomodoros;
                }
            }
            values[i] = value;
            labels[i] = (count == TREND_WEEK_DAYS)
                    ? date.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.CHINA)
                    : String.valueOf(date.getDayOfMonth());
        }
        trendChart.setData(values, labels);
    }

    /** 周 / 月切换的胶囊态。 */
    private void applyTrendToggle() {
        boolean week = trendDays == TREND_WEEK_DAYS;
        btnTrendWeek.setBackgroundResource(week ? R.drawable.bg_reflect_chip_on : R.drawable.bg_reflect_chip_off);
        btnTrendWeek.setTextColor(getResources().getColor(week ? R.color.tomato_text : R.color.muted_ink));
        btnTrendMonth.setBackgroundResource(week ? R.drawable.bg_reflect_chip_off : R.drawable.bg_reflect_chip_on);
        btnTrendMonth.setTextColor(getResources().getColor(week ? R.color.muted_ink : R.color.tomato_text));
        renderTrend();
    }

    /** 每日反思入口：当天已存过反思时显示标记。 */
    private void renderReflectionState() {
        DailyReflectionStore store = new DailyReflectionStore(controller.localStore());
        DailyReflectionStore.Reflection reflection = store.load(selectedDate.toString());
        boolean saved = (reflection != null) && !reflection.isEmpty();
        tvReflectionState.setVisibility(saved ? View.VISIBLE : View.GONE);
    }

    // ---------------- 数据 ----------------

    /** 承诺条目（今天取活数据，往期取按天归档的快照）。 */
    private static final class Promise {
        final int reserved;
        final int used;
        final boolean completed;

        Promise(int reserved, int used, boolean completed) {
            this.reserved = reserved;
            this.used = used;
            this.completed = completed;
        }
    }

    private List<Promise> promisesOf(AppState s) {
        List<Promise> out = new ArrayList<Promise>();
        if (selectedDate.equals(LocalDate.now())) {
            if (s == null || s.today == null) return out;
            for (CommittedEntry entry : s.today.committed) {
                if (entry == null) continue;
                out.add(new Promise(entry.reservedBoxes(), entry.usedSlots(), entry.completed));
            }
            return out;
        }
        Map<String, Object> raw = (controller == null) ? null : controller.localStore().loadState();
        if (raw == null) return out;
        for (Object o : Rules.archivedCommitted(raw, selectedDate.toString())) {
            Map<String, Object> entry = Values.asMap(o);
            if (entry == null) continue;
            out.add(new Promise(
                    (int) Values.lng(entry, "reserved", 0),
                    (int) Values.lng(entry, "used", 0),
                    Values.truthy(entry.get("completed"))));
        }
        return out;
    }

    /** 专注分钟：当天按分钟桶精确求和，往期按番茄数折算。 */
    private int focusMinutes(AppState s, boolean isToday, int pomodoros) {
        if (isToday && s != null && s.today != null) {
            int sum = 0;
            for (Map.Entry<String, Integer> entry : s.today.pomodorosByMinutes.entrySet()) {
                int length = 0;
                try {
                    length = Integer.parseInt(entry.getKey());
                } catch (NumberFormatException e) {
                    length = 0;
                }
                sum += length * entry.getValue();
            }
            return sum;
        }
        int minutes = (s != null && s.settings != null) ? s.settings.pomodoroMinutes : 25;
        return pomodoros * minutes;
    }

    /** 某天的记录行：今天取实时行，往期取记录列表。 */
    private RecordRow recordOf(String iso) {
        if (controller == null) return null;
        RecordRow today = controller.todayRecord();
        if (today != null && iso.equals(today.date)) return today;
        List<RecordRow> rows = controller.records();
        if (rows == null) return null;
        for (RecordRow row : rows) {
            if (row != null && iso.equals(row.date)) return row;
        }
        return null;
    }

    // ---------------- 交互 ----------------

    private void openReflection() {
        Intent intent = new Intent(requireContext(), DailyReflectionActivity.class);
        intent.putExtra(DailyReflectionActivity.EXTRA_DATE, selectedDate.toString());
        startActivity(intent);
    }

    /** 年度总结 · 成就页（总结与成就徽章墙）。 */
    private void openSummary() {
        startActivity(new Intent(requireContext(), SummaryActivity.class));
    }

    private void bindGlassCard(View view) {
        if (!(view instanceof GlassCardView)) return;
        GlassCardView card = (GlassCardView) view;
        card.setCornerRadiusDp(CARD_RADIUS_DP);
        card.setBackdropProvider(backdropProvider);
        card.setElevation(0f);
    }

    private void feedback(String message) {
        if (getView() == null) return;
        Ui.show(getView(), message);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
