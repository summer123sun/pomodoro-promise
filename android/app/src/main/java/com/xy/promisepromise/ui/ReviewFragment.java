package com.xy.promisepromise.ui;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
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
 * 三项统计、鼓-缓冲区-绳子仪表、每日回顾四步步骤条。
 */
public class ReviewFragment extends Fragment implements AppController.Listener {

    private static final String[] STAGES = { "tracked", "recorded", "processed", "visualized" };
    private static final int[] STAGE_LABEL_RES = {
            R.string.review_stage_tracked, R.string.review_stage_recorded,
            R.string.review_stage_processed, R.string.review_stage_visualized
    };
    private static final int[] STAGE_BUTTON_IDS = {
            R.id.btn_tracked, R.id.btn_recorded, R.id.btn_processed, R.id.btn_visualized
    };

    private AppController controller;
    private LinearLayout recordContainer;
    private TextView statAvgDaily;
    private TextView statAvgPerActivity;
    private TextView statAvgLead;
    private TextView rope;
    private TextView reviewStatus;
    private MaterialButton[] stageButtons;

    /** 已经播过进场动画的记录日期（避免刷新时反复重播，SPEC §15.5） */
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
        stageButtons = new MaterialButton[STAGES.length];

        for (int i = 0; i < STAGES.length; i++) {
            final String stage = STAGES[i];
            MaterialButton button = v.findViewById(STAGE_BUTTON_IDS[i]);
            stageButtons[i] = button;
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
        Ui.show(getView(), message);
    }

    @Override
    public void onNotice(String message) {
        Ui.show(getView(), message);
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
            statAvgDaily.setText(R.string.review_stat_pending);
            statAvgPerActivity.setText(R.string.review_stat_per_activity_pending);
            statAvgLead.setText(R.string.review_stat_lead_pending);
            rope.setText(R.string.review_rope_pending);
            return;
        }
        statAvgDaily.setText(getString(R.string.review_stat_daily, trim(s.avgDailyPomodoros)));
        statAvgPerActivity.setText(getString(R.string.review_stat_per_activity, trim(s.avgPomodorosPerActivity)));
        statAvgLead.setText(getString(R.string.review_stat_lead, trim(s.avgLeadTimeDays)));

        DrumBufferRope r = s.drumBufferRope;
        rope.setText(getString(R.string.review_rope_fmt, trim(r.drum), r.buffer,
                Math.round(r.target), r.bufferDays, r.statusLabel(), r.todayPomodoros));
    }

    private void renderStages() {
        RecordRow today = controller.todayRecord();
        int done = 0;
        for (int i = 0; i < STAGES.length; i++) {
            boolean finished = today != null && today.stageDone(STAGES[i]);
            if (finished) done++;
            MaterialButton button = stageButtons[i];
            String label = getString(STAGE_LABEL_RES[i]);
            button.setText(finished ? getString(R.string.review_stage_done, label) : label);
            styleStageButton(button, finished);
        }
        if (done == STAGES.length) {
            reviewStatus.setText(R.string.review_status_done);
        } else if (done > 0) {
            reviewStatus.setText(getString(R.string.review_status_progress, done));
        } else {
            reviewStatus.setText(R.string.review_status_idle);
        }
    }

    /** 已完成步骤：番茄淡底 + 番茄描边 + 墨色文字（彩色只做记号，不做正文色） */
    private void styleStageButton(MaterialButton button, boolean finished) {
        if (finished) {
            button.setBackgroundTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(requireContext(), R.color.tomato_soft)));
            button.setTextColor(ContextCompat.getColor(requireContext(), R.color.ink));
            button.setStrokeColor(ColorStateList.valueOf(
                    ContextCompat.getColor(requireContext(), R.color.tomato)));
        } else {
            button.setBackgroundTintList(ColorStateList.valueOf(android.graphics.Color.TRANSPARENT));
            button.setTextColor(ContextCompat.getColor(requireContext(), R.color.ink));
            button.setStrokeColor(ColorStateList.valueOf(
                    ContextCompat.getColor(requireContext(), R.color.line_strong)));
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
}
