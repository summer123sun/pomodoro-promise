package com.xy.promisepromise.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.DrumBufferRope;
import com.xy.promisepromise.model.RecordRow;
import com.xy.promisepromise.model.Stats;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 回顾视图：记录表四列（日期 / 番茄钟数 / 预估误差 / 重估次数）、
 * 三项统计、鼓-缓冲区-绳子仪表、每日回顾四阶段。
 */
public class ReviewFragment extends Fragment implements AppController.Listener {

    private static final String[] STAGES = { "tracked", "recorded", "processed", "visualized" };
    private static final String[] STAGE_LABELS = { "跟踪", "记录", "处理", "可视化" };

    private AppController controller;
    private LinearLayout recordContainer;
    private TextView statAvgDaily;
    private TextView statAvgPerActivity;
    private TextView statAvgLead;
    private TextView rope;
    private TextView reviewStatus;

    /** 已经播过进场动画的记录日期（避免轮询刷新时反复重播，SPEC §15.5） */
    private final Set<String> animatedDates = new LinkedHashSet<String>();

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
        rope = v.findViewById(R.id.rope);
        reviewStatus = v.findViewById(R.id.review_status);

        int[] ids = { R.id.btn_tracked, R.id.btn_recorded, R.id.btn_processed, R.id.btn_visualized };
        for (int i = 0; i < ids.length; i++) {
            final String stage = STAGES[i];
            MaterialButton button = v.findViewById(ids[i]);
            button.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    sendStage(stage);
                }
            });
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        controller = ((MainActivity) requireActivity()).controller();
        controller.addListener(this);
        controller.refreshReview();
        render();
    }

    @Override
    public void onStop() {
        super.onStop();
        if (controller != null) {
            controller.removeListener(this);
        }
    }

    @Override
    public void onChanged() {
        render();
    }

    @Override
    public void onError(String message) {
        toast(message);
    }

    @Override
    public void onNotice(String message) {
        toast(message);
    }

    private void render() {
        renderRecords();
        renderStats();
        renderStages();
    }

    private void renderRecords() {
        recordContainer.removeAllViews();
        final List<RecordRow> rows = controller.records();
        if (rows == null || rows.isEmpty()) {
            EmptyStateView empty = new EmptyStateView(requireContext());
            empty.bind(R.drawable.empty_review,
                    "还没有记录。今天的回顾走完四步后，这里会出现一行。",
                    "先完成今天的回顾",
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            scrollToStages();
                        }
                    });
            recordContainer.addView(empty);
            return;
        }
        int newIndex = Integer.MAX_VALUE;
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (RecordRow row : rows) {
            View item = inflater.inflate(R.layout.item_record, recordContainer, false);
            ((TextView) item.findViewById(R.id.col_date)).setText(row.date);
            ((TextView) item.findViewById(R.id.col_pomodoros)).setText(String.valueOf(row.pomodoros));
            ((TextView) item.findViewById(R.id.col_error)).setText(String.valueOf(row.estimateError));
            ((TextView) item.findViewById(R.id.col_reestimates)).setText(String.valueOf(row.reestimates));
            recordContainer.addView(item);
            if (!animatedDates.contains(row.date)) {
                animatedDates.add(row.date);
                newIndex = Math.min(newIndex, recordContainer.getChildCount() - 1);
            }
        }
        if (newIndex < recordContainer.getChildCount()) {
            Motion.staggerIn(recordContainer, newIndex);
        }
    }

    /** 滚动到「每日回顾」四阶段分区（空状态的主行动按钮） */
    private void scrollToStages() {
        View scroll = requireView().findViewById(R.id.review_scroll);
        View stages = requireView().findViewById(R.id.review_stages);
        if (scroll == null || stages == null) return;
        scroll.scrollTo(0, stages.getTop());
    }

    private void renderStats() {
        Stats s = controller.stats();
        if (s == null) {
            statAvgDaily.setText("日均番茄数：—");
            statAvgPerActivity.setText("平均每活动番茄数：—");
            statAvgLead.setText("平均滞留天数：—");
            rope.setText("鼓 · 缓冲区 · 绳子：—");
            return;
        }
        statAvgDaily.setText("日均番茄数：" + trim(s.avgDailyPomodoros));
        statAvgPerActivity.setText("平均每活动番茄数：" + trim(s.avgPomodorosPerActivity));
        statAvgLead.setText("平均滞留天数：" + trim(s.avgLeadTimeDays));

        DrumBufferRope r = s.drumBufferRope;
        rope.setText("鼓 " + trim(r.drum)
                + "　缓冲区 " + r.buffer
                + "　目标 " + Math.round(r.target)
                + "（" + r.bufferDays + " 天）　状态：" + r.statusLabel()
                + "　今日番茄 " + r.todayPomodoros);
    }

    private void renderStages() {
        RecordRow today = controller.todayRecord();
        StringBuilder sb = new StringBuilder();
        if (today == null) {
            sb.append("今天的回顾尚未开始。");
        } else {
            for (int i = 0; i < STAGES.length; i++) {
                sb.append(STAGE_LABELS[i]).append(today.stageDone(STAGES[i]) ? " ✓" : " ○");
                if (i < STAGES.length - 1) sb.append("　");
            }
            if (today.reviewed) {
                sb.append("　—— 今天的回顾已完成");
            }
        }
        reviewStatus.setText(sb.toString());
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
        toast("回顾阶段：" + stage);
    }

    private static String trim(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.0001) {
            return String.valueOf((long) Math.rint(v));
        }
        return String.format(java.util.Locale.US, "%.2f", v);
    }

    private void toast(String message) {
        if (message == null || message.isEmpty()) return;
        if (getContext() == null) return;
        Toast.makeText(getContext(), message, Toast.LENGTH_LONG).show();
    }
}
