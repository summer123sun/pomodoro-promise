package com.xy.promisepromise.ui;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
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
import com.xy.promisepromise.engine.Rules;
import com.xy.promisepromise.engine.Values;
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
import java.util.List;
import java.util.Map;

/**
 * 回顾页（依《番茄工作法图解》重排版面，不再在旧实现上打补丁）：
 *
 *   1) 回顾日：这次回顾看的是哪一天（自建日期选择器 / 月历 / 回到今天）；
 *   2) 今天的承诺：书里的「计划」——只读推导（今天看承诺表，历史看当天归档快照）；
 *   3) 今天的实况：跟踪 → 记录 → 处理 → 可视化四步，以及「预估 vs 实际」的对照；
 *   4) 明天的改进：评估（对照原计划差在哪）→ 应用（今日收获 / 明日改进）；
 *   5) 长期基线：近 7 日日均、每活动番茄数、提前天数、缓冲区状态、AI 复盘；
 *   6) 翻到别的日子：月历与每日记录表。
 *
 * 「计划」仍是只读推导，不新增第 5 个持久化阶段：/api/review 依旧只接受
 * tracked / recorded / processed / visualized 四个阶段。
 */
public class ReviewFragment extends Fragment implements AppController.Listener, AiReviewCard.Host {

    private static final String[] WEEKDAYS = { "周一", "周二", "周三", "周四", "周五", "周六", "周日" };
    private static final String[] STAGES = { "tracked", "recorded", "processed", "visualized" };
    private static final int[] STAGE_BUTTON_IDS = {
            R.id.btn_tracked, R.id.btn_recorded, R.id.btn_processed, R.id.btn_visualized
    };
    private static final int[] STAGE_LABEL_RES = {
            R.string.review_stage_tracked, R.string.review_stage_recorded,
            R.string.review_stage_processed, R.string.review_stage_visualized
    };
    /** 近 N 天日均番茄数的取样天数（评估口径）。 */
    private static final int RECENT_DAYS = 7;
    /** 回顾页主卡片的圆角（dp）：与清单页 / 计时页同一套圆角语言。 */
    private static final float CARD_RADIUS_DP = 24f;

    private AppController controller;

    /** 当前回顾的日期；null 表示今天。 */
    private LocalDate selectedDate;
    /** 清单页点某一天传过来的待显示日期（Fragment 每次切页都重建，靠它接力）。 */
    private LocalDate pendingDate;

    private View reviewScroll;
    private TextView tvReviewDate;
    private View btnPickDate;
    private View btnBackToToday;
    private TextView tvCommitSource;
    private TextView tvCommitEmpty;
    private LinearLayout containerCommit;
    private AppCompatButton[] stageButtons;
    private TextView tvStagesHint;
    private TextView tvEstimateValue;
    private TextView tvEstimateNote;
    private TextView tvAssess;
    private EditText etGain;
    private EditText etImprove;
    private View btnNoteSave;
    private TextView statAvgDaily;
    private TextView statAvgPerActivity;
    private TextView statAvgLead;
    private TextView rope;
    private LinearLayout containerRecords;
    private TextView tvRecordsEmpty;
    private GlassCalendarView calendar;
    private AiReviewCard aiCard;

    /** 笔记输入框当前对应的日期（换日期才重新载入，避免覆盖正在输入的内容）。 */
    private String lastNoteDate;

    /** 页面氛围背景（与清单页 / 计时页同一套暖奶油语言）。 */
    private ReviewBackdropDrawable backdrop;
    /** 真实背板模糊：整页唯一一份磨砂背板，卡片各自采样。 */
    private GlassBackdropProvider backdropProvider;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_review, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        tvReviewDate = v.findViewById(R.id.tv_review_date);
        btnPickDate = v.findViewById(R.id.btn_pick_date);
        btnBackToToday = v.findViewById(R.id.btn_back_to_today);
        tvCommitSource = v.findViewById(R.id.tv_commit_source);
        tvCommitEmpty = v.findViewById(R.id.tv_commit_empty);
        containerCommit = v.findViewById(R.id.container_commit);
        tvStagesHint = v.findViewById(R.id.tv_stages_hint);
        tvEstimateValue = v.findViewById(R.id.tv_estimate_value);
        tvEstimateNote = v.findViewById(R.id.tv_estimate_note);
        tvAssess = v.findViewById(R.id.tv_assess);
        etGain = v.findViewById(R.id.et_daily_gain);
        etImprove = v.findViewById(R.id.et_daily_improve);
        btnNoteSave = v.findViewById(R.id.btn_daily_note_save);
        statAvgDaily = v.findViewById(R.id.stat_avg_daily);
        statAvgPerActivity = v.findViewById(R.id.stat_avg_per_activity);
        statAvgLead = v.findViewById(R.id.stat_avg_lead);
        rope = v.findViewById(R.id.rope);
        containerRecords = v.findViewById(R.id.container_records);
        tvRecordsEmpty = v.findViewById(R.id.tv_records_empty);
        calendar = v.findViewById(R.id.glass_calendar);
        reviewScroll = v.findViewById(R.id.review_scroll);

        backdrop = new ReviewBackdropDrawable(requireContext());
        v.setBackground(backdrop);
        backdropProvider = new GlassBackdropProvider();
        backdropProvider.setSource(v, null);

        bindGlassCard(v.findViewById(R.id.card_day));
        bindGlassCard(v.findViewById(R.id.card_commit));
        bindGlassCard(v.findViewById(R.id.card_reality));
        bindGlassCard(v.findViewById(R.id.card_improve));
        bindGlassCard(v.findViewById(R.id.card_baseline));
        bindGlassCard(v.findViewById(R.id.card_ai));
        bindGlassCard(v.findViewById(R.id.card_calendar));

        if (reviewScroll != null) {
            reviewScroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
                @Override
                public void onScrollChange(View view, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
                    if (backdrop != null) backdrop.setScrollOffset(scrollY);
                    if (calendar != null) {
                        calendar.setAnimationsPaused(true);
                        view.removeCallbacks(resumeCalendar);
                        view.postDelayed(resumeCalendar, 160L);
                    }
                    if (backdropProvider != null) backdropProvider.requestRefresh();
                }
            });
        }

        if (calendar != null) {
            calendar.setOnDaySelectedListener(new GlassCalendarView.OnDaySelectedListener() {
                @Override
                public void onDaySelected(LocalDate date) {
                    // 月历选中即回调：同一天不重复渲染，否则会与 render 里的 selectDate 形成回环
                    if (date == null || date.equals(reviewDate())) return;
                    selectedDate = date;
                    render();
                }
            });
        }
        if (btnPickDate != null) {
            btnPickDate.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    showDatePicker();
                }
            });
        }
        if (btnBackToToday != null) {
            btnBackToToday.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    selectedDate = null;
                    render();
                }
            });
        }
        if (btnNoteSave != null) {
            btnNoteSave.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    saveNote();
                }
            });
        }

        stageButtons = new AppCompatButton[STAGES.length];
        for (int i = 0; i < STAGES.length; i++) {
            final String stage = STAGES[i];
            AppCompatButton button = v.findViewById(STAGE_BUTTON_IDS[i]);
            stageButtons[i] = button;
            if (button == null) continue;
            button.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    sendStage(stage);
                }
            });
        }

        aiCard = new AiReviewCard(v.findViewById(R.id.card_ai), this);

        // 清单页点某一天 → 回顾页选中该日（Fragment 每次切页都重建，靠 MainActivity 的持有者接力）
        if (getActivity() instanceof MainActivity) {
            pendingDate = ((MainActivity) getActivity()).consumePendingReviewDate();
        }
        if (pendingDate != null) selectedDate = pendingDate;
    }

    /** 滚动停止后恢复日历花园动画。 */
    private final Runnable resumeCalendar = new Runnable() {
        @Override
        public void run() {
            if (calendar != null) calendar.setAnimationsPaused(false);
        }
    };

    @Override
    public void onStart() {
        super.onStart();
        controller = ((MainActivity) requireActivity()).controller();
        controller.addListener(this);
        aiCard.attach(controller);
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
        aiCard.release();
        aiCard = null;
        controller = null;
        calendar = null;
        backdropProvider = null;
        backdrop = null;
        containerCommit = null;
        containerRecords = null;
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
        if (controller == null) return;
        AppState s = controller.state();
        if (s == null) return;
        LocalDate date = reviewDate();
        boolean isToday = date.equals(LocalDate.now());

        if (tvReviewDate != null) {
            tvReviewDate.setText(getString(R.string.list_date_fmt, monthDay(date), weekdayLabel(date)));
        }
        if (btnBackToToday != null) {
            btnBackToToday.setVisibility(isToday ? View.GONE : View.VISIBLE);
        }
        if (calendar != null) {
            calendar.setRecords(controller.records(), LocalDate.now().toString());
            if (!date.equals(calendar.getSelectedDate())) {
                calendar.selectDate(date);
            }
        }

        renderCommit(s, date, isToday);
        renderReality(s, date, isToday);
        renderImprove(s, date, isToday);
        renderBaseline();
        renderRecords();
    }

    /** 2) 今天的承诺：计划（只读推导）。 */
    private void renderCommit(AppState s, LocalDate date, boolean isToday) {
        if (containerCommit == null) return;
        List<Promise> promises = isToday ? promisesOfToday(s) : promisesOfArchive(date);
        if (tvCommitSource != null) {
            tvCommitSource.setText(isToday
                    ? getString(R.string.review_section_commit_source_today)
                    : getString(R.string.review_section_commit_source_history));
        }
        containerCommit.removeAllViews();
        if (promises.isEmpty()) {
            if (tvCommitEmpty != null) {
                tvCommitEmpty.setVisibility(View.VISIBLE);
                tvCommitEmpty.setText(isToday
                        ? getString(R.string.review_section_commit_empty_today)
                        : getString(R.string.review_section_commit_empty_history));
            }
            return;
        }
        if (tvCommitEmpty != null) tvCommitEmpty.setVisibility(View.GONE);
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (Promise p : promises) {
            View row = inflater.inflate(R.layout.item_review_promise, containerCommit, false);
            TextView title = row.findViewById(R.id.promise_title);
            TextView state = row.findViewById(R.id.promise_state);
            TextView meta = row.findViewById(R.id.promise_meta);
            if (title != null) title.setText(p.title);
            if (meta != null) {
                meta.setText(getString(R.string.review_promise_meta_fmt, p.reserved, p.used));
            }
            if (state != null) {
                state.setText(p.completed
                        ? getString(R.string.review_promise_state_done)
                        : getString(R.string.review_promise_state_doing));
                state.setTextColor(color(p.completed ? R.color.ok_text : R.color.tomato_text));
                state.setBackgroundTintList(ColorStateList.valueOf(
                        color(p.completed ? R.color.tile_teal : R.color.tile_tomato)));
            }
            containerCommit.addView(row);
        }
    }

    /** 3) 今天的实况：四步 + 预估 vs 实际。 */
    private void renderReality(AppState s, LocalDate date, boolean isToday) {
        RecordRow row = recordFor(date.toString());
        if (tvStagesHint != null) {
            tvStagesHint.setText(isToday
                    ? getString(R.string.review_section_reality_stages_hint)
                    : getString(R.string.review_section_reality_stages_hint_history, monthDay(date)));
        }
        for (int i = 0; i < stageButtons.length; i++) {
            AppCompatButton button = stageButtons[i];
            if (button == null) continue;
            boolean done = (row != null) && row.stageDone(STAGES[i]);
            button.setText(getString(STAGE_LABEL_RES[i]) + (done ? " ✓" : ""));
            button.setTextColor(color(done ? R.color.ok_text : R.color.tomato_text));
            button.setAlpha(done ? 1f : 0.92f);
        }

        List<Promise> promises = isToday ? promisesOfToday(s) : promisesOfArchive(date);
        int reserved = 0;
        int used = 0;
        for (Promise p : promises) {
            reserved += p.reserved;
            used += p.used;
        }
        if (tvEstimateValue != null) {
            tvEstimateValue.setText(getString(R.string.review_actual_estimate_fmt, used, reserved));
        }
        if (tvEstimateNote != null) {
            if (reserved == 0 && used == 0) {
                tvEstimateNote.setText(getString(R.string.review_assess_empty));
            } else if (used < reserved) {
                tvEstimateNote.setText(getString(R.string.review_actual_estimate_over, reserved - used));
            } else if (used > reserved) {
                tvEstimateNote.setText(getString(R.string.review_actual_estimate_under, used - reserved));
            } else {
                tvEstimateNote.setText(getString(R.string.review_actual_estimate_equal));
            }
        }
    }

    /** 4) 明天的改进：评估 → 应用。 */
    private void renderImprove(AppState s, LocalDate date, boolean isToday) {
        List<Promise> promises = isToday ? promisesOfToday(s) : promisesOfArchive(date);
        int total = promises.size();
        int completed = 0;
        for (Promise p : promises) {
            if (p.completed) completed++;
        }
        int rate = (total <= 0) ? 0 : Math.round(completed * 100f / total);
        if (tvAssess != null) {
            if (total <= 0) {
                tvAssess.setText(getString(R.string.review_assess_empty));
            } else if (isToday) {
                int overestimated = 0;
                for (Promise p : promises) {
                    if (p.used < p.reserved) overestimated++;
                }
                tvAssess.setText(getString(R.string.review_assess_fmt, rate, overestimated,
                        trim(recentDailyAverage())));
            } else {
                RecordRow row = recordFor(date.toString());
                int pomodoros = (row == null) ? 0 : row.pomodoros;
                int deviation = (row == null) ? 0 : row.estimateError;
                tvAssess.setText(getString(R.string.review_assess_history_fmt, rate, pomodoros,
                        (deviation > 0 ? "+" : "") + deviation));
            }
        }
        loadNoteFields(date.toString());
    }

    /** 5) 长期基线：统计 + 缓冲区状态。 */
    private void renderBaseline() {
        Stats stats = controller.stats();
        if (stats != null) {
            if (statAvgDaily != null) {
                statAvgDaily.setText(trim(stats.avgDailyPomodoros));
            }
            if (statAvgPerActivity != null) {
                statAvgPerActivity.setText(trim(stats.avgPomodorosPerActivity));
            }
            if (statAvgLead != null) {
                statAvgLead.setText(trim(stats.avgLeadTimeDays));
            }
        }
        if (rope != null) {
            DrumBufferRope r = (stats == null) ? null : stats.drumBufferRope;
            int pending = 0;
            for (Promise p : promisesOfToday(controller.state())) {
                pending += p.reserved;
            }
            rope.setText(r == null ? "" : buildRopeText(r, pending));
        }
    }

    /** 6) 翻到别的日子：每日记录表。 */
    private void renderRecords() {
        if (containerRecords == null) return;
        containerRecords.removeAllViews();
        List<RecordRow> rows = controller.records();
        if (rows == null || rows.isEmpty()) {
            if (tvRecordsEmpty != null) tvRecordsEmpty.setVisibility(View.VISIBLE);
            return;
        }
        if (tvRecordsEmpty != null) tvRecordsEmpty.setVisibility(View.GONE);
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        int shown = 0;
        for (RecordRow row : rows) {
            if (row == null) continue;
            if (shown >= 12) break;
            shown++;
            TextView line = new TextView(requireContext());
            line.setText(getString(R.string.review_record_row_fmt, row.date, row.pomodoros,
                    (row.estimateError > 0 ? "+" : "") + row.estimateError));
            line.setTextSize(12f);
            line.setTextColor(color(R.color.muted_ink));
            line.setPadding(0, dp(4), 0, dp(4));
            containerRecords.addView(line);
        }
    }

    // ---------------- 数据 ----------------

    /** 承诺条目（今天取活数据，历史取归档快照）。 */
    private static final class Promise {
        final String title;
        final int reserved;
        final int used;
        final boolean completed;

        Promise(String title, int reserved, int used, boolean completed) {
            this.title = (title == null) ? "" : title;
            this.reserved = reserved;
            this.used = used;
            this.completed = completed;
        }
    }

    /** 今天的承诺（活数据）。 */
    private List<Promise> promisesOfToday(AppState s) {
        List<Promise> out = new ArrayList<Promise>();
        if (s == null || s.today == null) return out;
        for (CommittedEntry entry : s.today.committed) {
            if (entry == null) continue;
            out.add(new Promise(entry.title, entry.reservedBoxes(), entry.usedSlots(), entry.completed));
        }
        return out;
    }

    /** 某一天的承诺（当天归档快照）。 */
    private List<Promise> promisesOfArchive(LocalDate date) {
        List<Promise> out = new ArrayList<Promise>();
        Map<String, Object> raw = rawState();
        if (raw == null) return out;
        for (Object o : Rules.archivedCommitted(raw, date.toString())) {
            Map<String, Object> e = Values.asMap(o);
            if (e == null) continue;
            out.add(new Promise(
                    Values.str(e, "title", ""),
                    (int) Values.lng(e, "reserved", 0),
                    (int) Values.lng(e, "used", 0),
                    Values.truthy(e.get("completed"))));
        }
        return out;
    }

    /** 本机原始状态（含按天归档的承诺快照）：状态变化时失效。 */
    private Map<String, Object> rawState() {
        return controller == null ? null : controller.localStore().loadState();
    }

    /** 某一天的记录行：今天取实时行（写阶段后立即更新），往期取记录列表。 */
    private RecordRow recordFor(String iso) {
        RecordRow today = controller == null ? null : controller.todayRecord();
        if (today != null && iso.equals(today.date)) return today;
        return findRecord(iso);
    }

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

    // ---------------- 动作 ----------------

    /** 上报回顾阶段：跟踪 / 记录 / 处理 / 可视化（协议语义不变）。 */
    private void sendStage(String stage) {
        if (controller == null) return;
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("date", reviewDate().toString());
        body.put("stage", stage);
        controller.write("POST", "/api/review", body, new AppController.WriteCallback() {
            @Override
            public void onSuccess(AppState state) {
                feedback(getString(R.string.review_daily_saved));
            }
        });
    }

    /** 保存「今日收获 / 明日改进」。 */
    private void saveNote() {
        if (controller == null) return;
        String date = reviewDate().toString();
        noteStore().save(date, text(etGain), text(etImprove));
        feedback(getString(R.string.review_daily_saved));
    }

    /** 载入某一天的笔记（换日期才重载，不覆盖正在输入的内容）。 */
    private void loadNoteFields(String dateIso) {
        if (etGain == null || etImprove == null) return;
        if (dateIso.equals(lastNoteDate)) return;
        lastNoteDate = dateIso;
        Map<String, Object> note = noteStore().load(dateIso);
        etGain.setText(String.valueOf(note.get("gain")));
        etImprove.setText(String.valueOf(note.get("improve")));
    }

    private DailyNoteStore noteStore() {
        return new DailyNoteStore(controller.localStore());
    }

    /** 自建日期选择器（暖奶油纸底，不与系统蓝白弹窗混搭）。 */
    private void showDatePicker() {
        if (!isAdded()) return;
        ReviewDatePickerDialog.show(requireContext(), reviewDate(), LocalDate.now(),
                new ReviewDatePickerDialog.OnPickedListener() {
                    @Override
                    public void onPicked(LocalDate date) {
                        selectedDate = date;
                        render();
                    }
                });
    }

    private LocalDate reviewDate() {
        if (selectedDate != null) return selectedDate;
        return LocalDate.now();
    }

    private String monthDay(LocalDate date) {
        return String.format(java.util.Locale.CHINA, "%d月%d日", date.getMonthValue(), date.getDayOfMonth());
    }

    private String weekdayLabel(LocalDate date) {
        return WEEKDAYS[date.getDayOfWeek().getValue() - 1];
    }

    private String buildRopeText(DrumBufferRope r, int pendingEstimate) {
        if (r == null) return "";
        String statusText;
        if ("surplus".equals(r.status)) {
            statusText = getString(R.string.review_status_surplus);
        } else if ("scarce".equals(r.status)) {
            statusText = getString(R.string.review_status_scarce);
        } else {
            statusText = getString(R.string.review_status_balanced);
        }
        Stats stats = controller.stats();
        String avg = (stats == null) ? "0" : trim(stats.avgDailyPomodoros);
        return getString(R.string.review_rope_fmt, avg, pendingEstimate,
                (int) Math.round(r.target), r.bufferDays, statusText, r.todayPomodoros);
    }

    /** 把一个容器挂成玻璃卡：真实背板模糊 + 圆角。 */
    private void bindGlassCard(View view) {
        if (!(view instanceof GlassCardView)) return;
        GlassCardView card = (GlassCardView) view;
        card.setCornerRadiusDp(CARD_RADIUS_DP);
        card.setBackdropProvider(backdropProvider);
        card.setElevation(0f);
    }

    private int color(int res) {
        return ContextCompat.getColor(requireContext(), res);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static String text(EditText field) {
        if (field == null) return "";
        CharSequence cs = field.getText();
        return cs == null ? "" : cs.toString().trim();
    }

    /** 去掉多余的 .0，保留一位小数。 */
    private static String trim(double v) {
        if (v == Math.rint(v)) return String.valueOf((long) v);
        return String.format(java.util.Locale.CHINA, "%.1f", v);
    }

    private void feedback(String message) {
        if (message == null || message.isEmpty() || !isAdded()) return;
        android.widget.Toast.makeText(requireContext(), message, android.widget.Toast.LENGTH_SHORT).show();
    }

    /** AI 复盘卡：打开「AI 分析设置」子页。 */
    @Override
    public void openAiSettings() {
        if (!isAdded()) return;
        MainActivity activity = (MainActivity) requireActivity();
        activity.showAiSettings();
    }
}
