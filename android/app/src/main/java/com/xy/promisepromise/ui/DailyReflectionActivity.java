package com.xy.promisepromise.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.res.ResourcesCompat;

import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.engine.Rules;
import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.local.DailyReflectionStore;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.CommittedEntry;
import com.xy.promisepromise.model.RecordRow;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 每日反思页：回顾页里的独立入口页。
 *
 * 五段：今日发现（系统按当天真实数据生成）→ 今天遇到了什么问题（多选 + 补充说明）
 * → 明天可以怎样改进（单选改进措施 + 自定义）→ 明日计划（番茄数与重要任务）
 * → AI 分析（从回顾页搬过来，读当天的真实数据）。
 *
 * 反思内容存本机扩展元数据，不进引擎状态、不进对等同步账本；保存时不动任何任务。
 */
public class DailyReflectionActivity extends AppCompatActivity implements AiReviewCard.Host {

    public static final String EXTRA_DATE = "date";

    private static final int MIN_POMODOROS = 0;
    private static final int MAX_POMODOROS = 30;

    private AppController controller;
    private DailyReflectionStore store;
    private LocalDate date;
    /** 整页渲染用的状态快照（读一次、复用）：避免主线程反复读盘 + 全量 JSON 解析。 */
    private Map<String, Object> stateSnapshot;
    /** 快照是否已读过（读过就不再重复读盘）。 */
    private boolean stateSnapshotLoaded;

    private TextView tvDate;
    private TextView tvFindings;
    /** 卡片小标题：今天叫「今日发现」，往期日叫「当日发现」。 */
    private TextView tvFindingsTitle;
    private TextView tvProblemTitle;
    private TextView tvTomorrowPomodoros;
    private EditText etProblemNote;
    private EditText etCustomPlan;
    private EditText etTomorrowFocus;
    private LinearLayout containerImprovements;
    private TextView btnCustomPlan;

    private final Map<String, TextView> problemChips = new LinkedHashMap<String, TextView>();
    private final List<String> selectedProblemTypes = new ArrayList<String>();
    private final Map<String, TextView> improvementRows = new LinkedHashMap<String, TextView>();
    private final List<String> selectedImprovements = new ArrayList<String>();
    private String customPlan = "";
    private int tomorrowPomodoros = 6;

    private AiReviewCard aiCard;

    /** 活动根容器：暖色氛围背板挂在这里，卡片的真实背板模糊从这里取样。 */
    private FrameLayout rootFrame;
    private ScrollView reflectionScroll;
    private ReviewBackdropDrawable backdrop;
    /** 真实背板模糊：整页唯一一份磨砂背板，卡片各自采样自己位置的那一块。 */
    private GlassBackdropProvider backdropProvider;
    private int lastBackdropW;
    private int lastBackdropH;

    /** 滚动时按 ≥90ms 节流刷新磨砂背板（与清单页同一套节奏）。 */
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
        setContentView(R.layout.activity_daily_reflection);
        date = resolveDate(getIntent());
        // 进程内单例：不再依赖 MainActivity 已经创建过控制器（否则下一行会 NPE）
        controller = AppController.get(this);
        store = new DailyReflectionStore(controller.localStore());

        // 暖色氛围背板挂在活动根容器上（与回顾页同一做法）：
        // 卡片的真实背板模糊要从根容器的背景取样，若背板挂在滚动容器里，
        // 卡片采样到的就不是这层暖底色，卡片会整块发灰发雾。
        rootFrame = (FrameLayout) findViewById(R.id.reflection_root);
        backdrop = new ReviewBackdropDrawable(this);
        rootFrame.setBackground(backdrop);
        reflectionScroll = findViewById(R.id.reflection_scroll);
        // 滚动容器背景透明，让根容器的暖底色透出来
        reflectionScroll.setBackground(null);
        // 真实背板模糊：整页唯一一份磨砂背板，卡片各自采样自己位置的那一块。
        backdropProvider = new GlassBackdropProvider();
        backdropProvider.setSource(rootFrame, null);
        rootFrame.getViewTreeObserver().addOnGlobalLayoutListener(backdropLayoutListener);
        reflectionScroll.getViewTreeObserver().addOnScrollChangedListener(scrollListener);

        tvDate = findViewById(R.id.tv_reflection_date);
        tvFindings = findViewById(R.id.tv_findings);
        tvFindingsTitle = findViewById(R.id.tv_findings_title);
        tvProblemTitle = findViewById(R.id.tv_problem_title);
        tvTomorrowPomodoros = findViewById(R.id.tv_tomorrow_pomodoros);
        etProblemNote = findViewById(R.id.et_problem_note);
        etCustomPlan = findViewById(R.id.et_custom_plan);
        etTomorrowFocus = findViewById(R.id.et_tomorrow_focus);
        containerImprovements = findViewById(R.id.container_improvements);
        btnCustomPlan = findViewById(R.id.btn_custom_plan);

        bindGlassCards();
        bindBack();
        bindProblemChips();
        buildImprovementRows();
        bindTomorrowPlan();
        bindSave();

        aiCard = new AiReviewCard(findViewById(R.id.card_ai), this);
        aiCard.attach(controller);

        loadSaved();
        renderDate();
        renderSectionTitles();
        renderFindings();
    }

    @Override
    protected void onDestroy() {
        if (aiCard != null) {
            aiCard.release();
            aiCard = null;
        }
        if (reflectionScroll != null) {
            ViewTreeObserver vto = reflectionScroll.getViewTreeObserver();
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

    // ---------------- 绑定 ----------------

    private void bindGlassCards() {
        int[] cards = { R.id.card_findings, R.id.card_problems, R.id.card_improve,
                R.id.card_tomorrow, R.id.card_ai };
        for (int id : cards) {
            View view = findViewById(id);
            if (!(view instanceof GlassCardView)) continue;
            GlassCardView card = (GlassCardView) view;
            card.setCornerRadiusDp(24f);
            card.setElevation(0f);
            // 与回顾页/清单页同一套玻璃：卡片自绘半透明填充 + 从暖色背板采样真实磨砂背板
            card.setBackdropProvider(backdropProvider);
        }
    }

    private void bindBack() {
        findViewById(R.id.btn_reflection_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                finish();
            }
        });
    }

    /** 问题原因胶囊（可多选）。 */
    private void bindProblemChips() {
        problemChips.put(getString(R.string.reflection_problem_complex),
                findViewById(R.id.chip_problem_complex));
        problemChips.put(getString(R.string.reflection_problem_estimate),
                findViewById(R.id.chip_problem_estimate));
        problemChips.put(getString(R.string.reflection_problem_disturb),
                findViewById(R.id.chip_problem_disturb));
        problemChips.put(getString(R.string.reflection_problem_urgent),
                findViewById(R.id.chip_problem_urgent));
        problemChips.put(getString(R.string.reflection_problem_energy),
                findViewById(R.id.chip_problem_energy));
        problemChips.put(getString(R.string.reflection_problem_other),
                findViewById(R.id.chip_problem_other));
        for (final Map.Entry<String, TextView> entry : problemChips.entrySet()) {
            entry.getValue().setText(entry.getKey());
            entry.getValue().setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    toggleProblem(entry.getKey(), entry.getValue());
                }
            });
        }
    }

    /** 改进措施选项（单选）+ 自定义输入。 */
    private void buildImprovementRows() {
        String[] labels = {
                getString(R.string.reflection_improve_split),
                getString(R.string.reflection_improve_buffer),
                getString(R.string.reflection_improve_notify),
                getString(R.string.reflection_improve_focus) };
        for (final String label : labels) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setClickable(true);
            row.setFocusable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(10);
            row.setLayoutParams(lp);

            TextView radio = new TextView(this);
            radio.setBackgroundResource(R.drawable.bg_reflect_radio_off);
            radio.setContentDescription(label);
            LinearLayout.LayoutParams radioLp = new LinearLayout.LayoutParams(dp(20), dp(20));
            radio.setLayoutParams(radioLp);
            row.addView(radio);

            TextView text = new TextView(this);
            text.setText(label);
            text.setTextSize(14f);
            text.setTextColor(getResources().getColor(R.color.ink));
            text.setTypeface(ResourcesCompat.getFont(this, R.font.misans));
            LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            textLp.leftMargin = dp(10);
            text.setLayoutParams(textLp);
            row.addView(text);

            final TextView radioView = radio;
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    toggleImprovement(label, radioView);
                }
            });
            containerImprovements.addView(row);
            improvementRows.put(label, radio);
        }

        btnCustomPlan.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                boolean visible = etCustomPlan.getVisibility() == View.VISIBLE;
                etCustomPlan.setVisibility(visible ? View.GONE : View.VISIBLE);
                if (!visible) etCustomPlan.requestFocus();
            }
        });
    }

    /** 明日计划的番茄数加减与重要任务输入。 */
    private void bindTomorrowPlan() {
        findViewById(R.id.btn_pomodoros_minus).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                tomorrowPomodoros = Math.max(MIN_POMODOROS, tomorrowPomodoros - 1);
                renderTomorrowPomodoros();
            }
        });
        findViewById(R.id.btn_pomodoros_plus).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                tomorrowPomodoros = Math.min(MAX_POMODOROS, tomorrowPomodoros + 1);
                renderTomorrowPomodoros();
            }
        });
    }

    private void bindSave() {
        findViewById(R.id.btn_reflection_save).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                save();
            }
        });
    }

    // ---------------- 状态 ----------------

    private void toggleProblem(String label, TextView chip) {
        if (selectedProblemTypes.contains(label)) {
            selectedProblemTypes.remove(label);
        } else {
            selectedProblemTypes.add(label);
        }
        boolean on = selectedProblemTypes.contains(label);
        chip.setBackgroundResource(on ? R.drawable.bg_reflect_chip_on : R.drawable.bg_reflect_chip_off);
        chip.setTextColor(getResources().getColor(on ? R.color.tomato_text : R.color.ink));
        chip.setText(on ? "✓ " + label : label);
    }

    private void toggleImprovement(String label, TextView radio) {
        boolean on = selectedImprovements.contains(label);
        if (on) {
            selectedImprovements.remove(label);
            radio.setBackgroundResource(R.drawable.bg_reflect_radio_off);
        } else {
            selectedImprovements.clear();
            selectedImprovements.add(label);
            for (Map.Entry<String, TextView> entry : improvementRows.entrySet()) {
                entry.getValue().setBackgroundResource(
                        entry.getKey().equals(label) ? R.drawable.bg_reflect_radio_on : R.drawable.bg_reflect_radio_off);
            }
        }
    }

    private void renderTomorrowPomodoros() {
        tvTomorrowPomodoros.setText(String.valueOf(tomorrowPomodoros));
    }

    private void renderDate() {
        String weekday = date.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.CHINA);
        tvDate.setText(date.getYear() + " 年 " + date.getMonthValue() + " 月 " + date.getDayOfMonth()
                + " 日 · " + weekday);
    }

    /** 卡片小标题按日期切换：看今天是「今日」，看往期日是「当日」。 */
    private void renderSectionTitles() {
        boolean isToday = date.equals(LocalDate.now());
        if (tvFindingsTitle != null) {
            tvFindingsTitle.setText(isToday
                    ? getString(R.string.reflection_findings_title)
                    : getString(R.string.reflection_findings_title_day));
        }
        if (tvProblemTitle != null) {
            tvProblemTitle.setText(isToday
                    ? getString(R.string.reflection_problem_title)
                    : getString(R.string.reflection_problem_title_day));
        }
    }

    /** 今日发现：按当天真实数据生成，不让用户重复填已记录的东西。 */
    private void renderFindings() {
        StringBuilder sb = new StringBuilder();
        boolean isToday = date.equals(LocalDate.now());
        // 今天看活数据，往期日看当天的归档快照：不能把今天的未完成数串到往期日
        int undone = isToday ? undoneToday() : undoneArchived(date.toString());
        RecordRow row = recordOf(date.toString());
        int estimateError = (row == null) ? 0 : row.estimateError;
        int reestimates = (row == null) ? 0 : row.reestimates;

        String dayWord = isToday ? "今天" : "当天";
        if (undone > 0) {
            sb.append(dayWord).append("有 ").append(undone).append(" 项任务没有完成，")
                    .append("可能是任务预估不够准，下次记得预留更多时间。");
        }
        if (estimateError > 0) {
            if (sb.length() > 0) sb.append(" ");
            sb.append(dayWord).append("的预估整体偏松，实际用得比计划少，")
                    .append("明天可以把预估压低一点。");
        } else if (estimateError < 0) {
            if (sb.length() > 0) sb.append(" ");
            sb.append(dayWord).append("实际用得比预估多，任务比预期复杂，")
                    .append("可以先拆成更小的块再开始。");
        }
        if (reestimates > 0) {
            if (sb.length() > 0) sb.append(" ");
            sb.append("有 ").append(reestimates).append(" 条活动发生过重估，")
                    .append("说明低估了它们的复杂度。");
        }
        if (sb.length() == 0) {
            sb.append(dayWord).append("没有明显的问题，节奏保持得不错，继续保持。");
        }
        tvFindings.setText(sb.toString());
    }

    /** 今天的未完成数：来自本机活数据（today.committed；读的是内存里的 AppState，不碰磁盘）。 */
    private int undoneToday() {
        AppState s = controller.state();
        int undone = 0;
        if (s != null && s.today != null) {
            for (CommittedEntry entry : s.today.committed) {
                if (entry != null && !entry.completed) undone++;
            }
        }
        return undone;
    }

    /** 往期日的未完成数：来自状态里的 dayArchive 当天快照（没有归档就是 0）。 */
    private int undoneArchived(String iso) {
        if (controller == null) return 0;
        Map<String, Object> raw = stateSnapshot();
        if (raw == null) return 0;
        int undone = 0;
        for (Object o : Rules.archivedCommitted(raw, iso)) {
            Map<String, Object> entry = Values.asMap(o);
            if (entry == null) continue;
            if (!Values.truthy(entry.get("completed"))) undone++;
        }
        return undone;
    }

    /**
     * 本页用的状态快照：整页只读一次（读 SharedPreferences + 全量 JSON 解析），
     * 卡片渲染时反复复用，不再逐卡片重新读盘与解析。
     */
    private Map<String, Object> stateSnapshot() {
        if (!stateSnapshotLoaded) {
            stateSnapshotLoaded = true;
            stateSnapshot = (controller == null) ? null : controller.localStore().loadState();
        }
        return stateSnapshot;
    }

    /** 回填已存的反思。 */
    private void loadSaved() {
        DailyReflectionStore.Reflection saved = store.load(date.toString());
        if (saved == null) return;
        for (String type : saved.problemTypes) {
            TextView chip = problemChips.get(type);
            if (chip == null) continue;
            if (!selectedProblemTypes.contains(type)) {
                selectedProblemTypes.add(type);
            }
            chip.setBackgroundResource(R.drawable.bg_reflect_chip_on);
            chip.setTextColor(getResources().getColor(R.color.tomato_text));
            chip.setText("✓ " + type);
        }
        if (!saved.improvements.isEmpty()) {
            String label = saved.improvements.get(0);
            selectedImprovements.add(label);
            for (Map.Entry<String, TextView> entry : improvementRows.entrySet()) {
                entry.getValue().setBackgroundResource(
                        entry.getKey().equals(label) ? R.drawable.bg_reflect_radio_on : R.drawable.bg_reflect_radio_off);
            }
        }
        if (!saved.customPlan.isEmpty()) {
            customPlan = saved.customPlan;
            etCustomPlan.setText(saved.customPlan);
            etCustomPlan.setVisibility(View.VISIBLE);
        }
        tomorrowPomodoros = saved.tomorrowPomodoros;
        etTomorrowFocus.setText(saved.tomorrowFocus);
        renderTomorrowPomodoros();
    }

    private void save() {
        DailyReflectionStore.Reflection reflection = new DailyReflectionStore.Reflection();
        reflection.findings = tvFindings.getText().toString();
        reflection.problemTypes.addAll(selectedProblemTypes);
        reflection.problemNote = etProblemNote.getText().toString().trim();
        reflection.improvements.addAll(selectedImprovements);
        reflection.customPlan = etCustomPlan.getText().toString().trim();
        reflection.tomorrowPomodoros = tomorrowPomodoros;
        reflection.tomorrowFocus = etTomorrowFocus.getText().toString().trim();
        store.save(date.toString(), reflection);
        Ui.show(findViewById(R.id.reflection_scroll), getString(R.string.reflection_saved));
        finish();
    }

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

    private LocalDate resolveDate(Intent intent) {
        if (intent != null) {
            String raw = intent.getStringExtra(EXTRA_DATE);
            if (raw != null && !raw.isEmpty()) {
                try {
                    return LocalDate.parse(raw);
                } catch (RuntimeException e) {
                    return LocalDate.now();
                }
            }
        }
        return LocalDate.now();
    }

    @Override
    public void openAiSettings() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra(MainActivity.EXTRA_OPEN_AI_SETTINGS, true);
        startActivity(intent);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
