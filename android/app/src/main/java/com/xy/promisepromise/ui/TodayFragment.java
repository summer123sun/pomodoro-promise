package com.xy.promisepromise.ui;

import android.app.AlertDialog;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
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
import com.xy.promisepromise.model.CommittedEntry;
import com.xy.promisepromise.model.TimerState;
import com.xy.promisepromise.model.UnplannedItem;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 今日视图：番茄计时器 + 当前活动 + 今日待办 + 计划外紧急。
 * 预估格严格按服务端的 slots 顺序渲染（SlotsView），本端不重排、不另立标记规则。
 */
public class TodayFragment extends Fragment implements AppController.Listener {

    /** 颜色随主题取（深浅两套自动切换，SPEC §15.1） */
    private int colorTomato() {
        return androidx.core.content.ContextCompat.getColor(requireContext(), R.color.tomato);
    }

    private int colorMuted() {
        return androidx.core.content.ContextCompat.getColor(requireContext(), R.color.muted);
    }

    private int colorWarn() {
        return androidx.core.content.ContextCompat.getColor(requireContext(), R.color.warn);
    }

    private int colorInk() {
        return androidx.core.content.ContextCompat.getColor(requireContext(), R.color.ink);
    }

    private AppController controller;

    /** 计时中禁用「设为当前活动」的说明文案（SPEC §16.1 R2-AC3） */
    private static final String PICK_LOCK_REASON = "番茄钟进行中，不能切换当前活动（等响铃后再切换）";

    /** 同步冲突 / 拒绝提示的常驻条（SPEC §16.8 SY-15-AC3 / AC4） */
    private final NoticeHolder noticeHolder = new NoticeHolder();

    /** 常驻提示条到期后触发一次刷新，让它按期消失 */
    private final Handler noticeHandler = new Handler(Looper.getMainLooper());

    /** 常驻提示条到期刷新 */
    private final Runnable noticeExpiry = new Runnable() {
        @Override
        public void run() {
            if (getContext() == null) return;
            render();
        }
    };

    private TimerRingView ring;
    private TextView syncStatus;
    private TextView timerStatus;
    private TextView timerMeta;
    private TextView currentTitle;
    private TextView currentMarks;
    private TextView currentNotice;
    private SlotsView currentSlots;
    private LinearLayout reestimateRow;
    private LinearLayout currentContainer;
    private LinearLayout todoContainer;
    private LinearLayout urgentContainer;
    private TextView noticeBanner;
    private TextView todoLockNotice;

    /** 已经播过进场动画的条目 id（避免轮询刷新时反复重播，SPEC §15.5） */
    private final Set<String> animatedTodoIds = new LinkedHashSet<String>();
    private final Set<String> animatedUrgentIds = new LinkedHashSet<String>();

    private MaterialButton btnStart;
    private MaterialButton btnTransaction;
    private MaterialButton btnPause;
    private MaterialButton btnResume;
    private MaterialButton btnStop;
    private MaterialButton btnFinish;
    private MaterialButton btnUndoFinish;
    private MaterialButton btnInternal;
    private MaterialButton btnExternal;
    private MaterialButton btnReestimate;
    private EditText reestimateCount;

    private CommittedEntry reestimateTarget;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_today, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        ring = v.findViewById(R.id.ring);
        syncStatus = v.findViewById(R.id.sync_status);
        timerStatus = v.findViewById(R.id.timer_status);
        timerMeta = v.findViewById(R.id.timer_meta);
        currentTitle = v.findViewById(R.id.current_title);
        currentMarks = v.findViewById(R.id.current_marks);
        currentNotice = v.findViewById(R.id.current_notice);
        currentSlots = v.findViewById(R.id.current_slots);
        currentContainer = v.findViewById(R.id.current_container);
        reestimateRow = v.findViewById(R.id.reestimate_row);
        todoContainer = v.findViewById(R.id.todo_container);
        urgentContainer = v.findViewById(R.id.urgent_container);
        noticeBanner = v.findViewById(R.id.notice_banner);
        todoLockNotice = v.findViewById(R.id.todo_lock_notice);
        btnStart = v.findViewById(R.id.btn_start);
        btnTransaction = v.findViewById(R.id.btn_transaction);
        btnPause = v.findViewById(R.id.btn_pause);
        btnResume = v.findViewById(R.id.btn_resume);
        btnStop = v.findViewById(R.id.btn_stop);
        btnFinish = v.findViewById(R.id.btn_finish);
        btnUndoFinish = v.findViewById(R.id.btn_undo_finish);
        btnInternal = v.findViewById(R.id.btn_internal);
        btnExternal = v.findViewById(R.id.btn_external);
        btnReestimate = v.findViewById(R.id.btn_reestimate);
        reestimateCount = v.findViewById(R.id.reestimate_count);

        btnStart.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                startFocus();
            }
        });
        btnTransaction.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                Map<String, Object> body = new LinkedHashMap<String, Object>();
                body.put("kind", "transaction");
                body.put("minutes", 40);
                controller.write("POST", "/api/timer/start", body);
            }
        });
        btnPause.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                controller.write("POST", "/api/timer/pause", null);
            }
        });
        btnResume.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                controller.write("POST", "/api/timer/resume", null);
            }
        });
        btnStop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                confirmVoid();
            }
        });
        btnFinish.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                CommittedEntry cur = currentEntry();
                if (cur == null) return;
                Map<String, Object> body = new LinkedHashMap<String, Object>();
                body.put("activityId", cur.activityId);
                controller.write("POST", "/api/today/finish", body);
            }
        });
        btnUndoFinish.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                CommittedEntry cur = currentEntry();
                if (cur == null) return;
                Map<String, Object> body = new LinkedHashMap<String, Object>();
                body.put("activityId", cur.activityId);
                controller.write("POST", "/api/today/undo-finish", body);
            }
        });
        btnInternal.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showMarkDialog("internal");
            }
        });
        btnExternal.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                showMarkDialog("external");
            }
        });
        btnReestimate.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                applyReestimate();
            }
        });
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
    public void onStop() {
        super.onStop();
        noticeHandler.removeCallbacksAndMessages(null);
        if (controller != null) {
            controller.removeListener(this);
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        noticeHandler.removeCallbacksAndMessages(null);
        noticeBanner = null;
        todoLockNotice = null;
    }

    // ---------------- 渲染 ----------------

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
        // 冲突 / 拒绝提示必须常驻，且不被后续同步周期冲掉（SPEC §16.8 SY-15-AC3 / AC4）
        long now = System.currentTimeMillis();
        if (noticeHolder.show(message, now)) {
            scheduleNoticeExpiry();
        }
        renderNotice(now);
    }

    private void render() {
        long now = System.currentTimeMillis();
        noticeHolder.expireIfNeeded(now);
        renderNotice(now);

        final AppState s = controller.state();
        if (s == null) return;
        final TimerState t = s.timer;

        ring.setProgress(t.totalSeconds(), controller.displayRemainingSeconds(), kindLabel(t.kind));
        if (syncStatus != null) {
            syncStatus.setText(controller.syncStatus());
            syncStatus.setTextColor(controller.isOffline()
                    ? androidx.core.content.ContextCompat.getColor(requireContext(), R.color.danger)
                    : androidx.core.content.ContextCompat.getColor(requireContext(), R.color.muted));
        }
        timerStatus.setText(statusText(t) + " · " + kindLabel(t.kind));
        timerMeta.setText("今日番茄 " + s.today.pomodorosCompleted
                + "　作废 " + t.voidedCount
                + "　未完成预估 " + s.today.totalReserved());

        boolean running = t.isRunning();
        boolean paused = t.isPaused();
        btnStart.setVisibility(running || paused ? View.GONE : View.VISIBLE);
        btnTransaction.setVisibility(running || paused ? View.GONE : View.VISIBLE);
        btnPause.setVisibility(running ? View.VISIBLE : View.GONE);
        btnStop.setVisibility(running ? View.VISIBLE : View.GONE);
        btnResume.setVisibility(paused ? View.VISIBLE : View.GONE);

        renderCurrent(s);
        renderTodo(s);
        renderUrgent(s);
    }

    /**
     * 常驻提示条：只有到期才消失（SPEC §16.8 SY-15-AC3 / AC4）。
     * 一次同步周期结束（没有冲突）不会把它清掉 —— 判定权在 NoticeHolder 上。
     */
    private void renderNotice(long now) {
        if (noticeBanner == null) return;
        boolean visible = noticeHolder.isVisible(now);
        noticeBanner.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) return;
        noticeBanner.setText(noticeHolder.message());
        noticeBanner.setTextColor(noticeHolder.grade() == NoticeHolder.GRADE_WARN
                ? colorWarn() : colorInk());
    }

    /** 提示条到期后刷新一次：常驻条只在这里（或用户手动关闭时）消失 */
    private void scheduleNoticeExpiry() {
        noticeHandler.removeCallbacks(noticeExpiry);
        noticeHandler.postDelayed(noticeExpiry, NoticeHolder.HOLD_MS + 200L);
    }

    private void renderCurrent(AppState s) {
        final CommittedEntry cur = s.today.currentEntry();
        if (cur == null) {
            currentTitle.setText("还没有当前活动");
            currentTitle.setPaintFlags(currentTitle.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG);
            currentMarks.setText("");
            currentSlots.setSlots(Collections.<com.xy.promisepromise.model.Slot>emptyList());
            currentNotice.setText("");
            reestimateRow.setVisibility(View.GONE);
            btnFinish.setEnabled(false);
            btnUndoFinish.setEnabled(false);
            btnInternal.setEnabled(false);
            btnExternal.setEnabled(false);
            showCurrentEmpty();
            return;
        }
        currentContainer.removeAllViews();
        currentTitle.setVisibility(View.VISIBLE);
        currentMarks.setVisibility(View.VISIBLE);
        currentSlots.setVisibility(View.VISIBLE);
        currentNotice.setVisibility(View.VISIBLE);
        currentTitle.setText(cur.title);
        currentTitle.setPaintFlags(cur.completed
                ? (currentTitle.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG)
                : (currentTitle.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG));
        currentMarks.setText(marksText(cur));
        currentSlots.setSlots(cur.slots);
        btnFinish.setEnabled(true);
        btnUndoFinish.setEnabled(true);
        btnInternal.setEnabled(true);
        btnExternal.setEnabled(true);

        reestimateTarget = null;
        String notice = "";
        for (CommittedEntry e : s.today.committed) {
            if (e.needsSplit) {
                notice = "建议拆分活动：三次预估仍不够，说明这项活动太复杂。停下来分析原因，拆成更小的活动。";
            }
            if (e.pendingReestimate != null && reestimateTarget == null) {
                reestimateTarget = e;
            }
        }
        if (reestimateTarget != null) {
            boolean circle = "circle".equals(reestimateTarget.pendingReestimate);
            notice = (circle ? "方格用完了 —— 二次预估：" : "圆圈用完了 —— 三次预估：")
                    + "「" + reestimateTarget.title + "」还需要几个番茄钟？（数量 = 二次预估的数目）";
            reestimateRow.setVisibility(View.VISIBLE);
        } else {
            reestimateRow.setVisibility(View.GONE);
        }
        currentNotice.setText(notice);
    }

    /**
     * 图形化空状态：还没有当前活动（SPEC §15.4）。
     * 原纯文字提示升级为「自绘图标 + 引导语 + 主行动按钮」。
     */
    private void showCurrentEmpty() {
        currentContainer.removeAllViews();
        currentTitle.setVisibility(View.GONE);
        currentMarks.setVisibility(View.GONE);
        currentSlots.setVisibility(View.GONE);
        currentNotice.setVisibility(View.GONE);
        EmptyStateView empty = new EmptyStateView(requireContext());
        empty.bind(R.drawable.empty_today,
                "还没有当前活动。先到「清单」写下一件想做的事，把它提交为今日承诺。",
                "去清单添加活动",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        ((MainActivity) requireActivity()).selectTab(R.id.nav_list);
                    }
                });
        currentContainer.addView(empty);
    }

    /** 中断标记：内部中断记撇号，外部中断记减号（每个标记一个字形） */
    private CharSequence marksText(CommittedEntry entry) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        for (int i = 0; i < entry.internalMarks.size(); i++) {
            int start = sb.length();
            sb.append("'");
            sb.setSpan(new ForegroundColorSpan(colorTomato()), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        for (int i = 0; i < entry.externalMarks.size(); i++) {
            int start = sb.length();
            sb.append("-");
            sb.setSpan(new ForegroundColorSpan(colorMuted()), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return sb;
    }

    private void renderTodo(AppState s) {
        // 番茄钟进行中不允许切换当前活动（SPEC §16.1 R2-AC3，与服务端守卫同口径）
        final boolean timerBusy = s.timer != null
                && ("running".equals(s.timer.status) || "paused".equals(s.timer.status));
        if (todoLockNotice != null) {
            todoLockNotice.setVisibility(timerBusy ? View.VISIBLE : View.GONE);
        }
        todoContainer.removeAllViews();
        if (s.today.committed.isEmpty()) {
            EmptyStateView empty = new EmptyStateView(requireContext());
            empty.bind(R.drawable.empty_today,
                    "今日待办是空的。早晨从活动清单挑几项填进来 —— 挑中即代表拒绝了没选的，这就是专注力的来源。",
                    "去清单添加活动",
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            ((MainActivity) requireActivity()).selectTab(R.id.nav_list);
                        }
                    });
            todoContainer.addView(empty);
            return;
        }
        int newTodoIndex = Integer.MAX_VALUE;
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (final CommittedEntry entry : s.today.committed) {
            View row = inflater.inflate(R.layout.item_today_entry, todoContainer, false);
            TextView title = row.findViewById(R.id.title);
            TextView marks = row.findViewById(R.id.marks);
            SlotsView slots = row.findViewById(R.id.slots);
            MaterialButton pick = row.findViewById(R.id.btn_pick);

            title.setText(entry.title);
            title.setPaintFlags(entry.completed
                    ? (title.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG)
                    : (title.getPaintFlags() & ~Paint.STRIKE_THRU_TEXT_FLAG));
            marks.setText(marksText(entry));
            slots.setSlots(entry.slots);

            boolean isCurrent = entry.activityId.equals(s.today.currentActivityId);
            pick.setText(isCurrent ? "●" : "○");
            // 计时中禁用「设为当前活动」，并给出说明文案（SPEC §16.1 R2-AC3）
            pick.setEnabled(!timerBusy);
            pick.setContentDescription(timerBusy ? PICK_LOCK_REASON : null);
            pick.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (timerBusy) return;
                    Map<String, Object> body = new LinkedHashMap<String, Object>();
                    body.put("activityId", entry.activityId);
                    controller.write("POST", "/api/today/pick", body);
                }
            });
            todoContainer.addView(row);
            if (!animatedTodoIds.contains(entry.activityId)) {
                animatedTodoIds.add(entry.activityId);
                newTodoIndex = Math.min(newTodoIndex, todoContainer.getChildCount() - 1);
            }
        }
        if (newTodoIndex < todoContainer.getChildCount()) {
            Motion.staggerIn(todoContainer, newTodoIndex);
        }
    }

    private void renderUrgent(AppState s) {
        urgentContainer.removeAllViews();
        if (s.today.unplannedUrgent.isEmpty()) {
            EmptyStateView empty = new EmptyStateView(requireContext());
            empty.bind(R.drawable.empty_today,
                    "计划外紧急区是空的。中断时把事情记在这里，就不用记在脑子里。",
                    "开始一个番茄钟",
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            startFocus();
                        }
                    });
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
            mark.setTextColor(internal ? colorTomato() : colorMuted());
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

    // ---------------- 交互 ----------------

    private CommittedEntry currentEntry() {
        AppState s = controller.state();
        return (s == null) ? null : s.today.currentEntry();
    }

    private void startFocus() {
        AppState s = controller.state();
        if (s == null) return;
        if (s.today.currentActivityId == null) {
            toast("请先选一个当前活动");
            return;
        }
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("kind", "focus");
        body.put("minutes", s.settings.pomodoroMinutes);
        body.put("activityId", s.today.currentActivityId);
        controller.write("POST", "/api/timer/start", body);
    }

    private void confirmVoid() {
        new AlertDialog.Builder(requireContext())
                .setTitle("放弃当前番茄钟？")
                .setMessage("该钟将作废，不计入任何统计。")
                .setNegativeButton("取消", null)
                .setPositiveButton("放弃", (dialog, which) -> {
                    Map<String, Object> body = new LinkedHashMap<String, Object>();
                    body.put("reason", "void");
                    controller.write("POST", "/api/timer/stop", body);
                    toast("该番茄钟已作废");
                })
                .show();
    }

    /** 中断标记弹窗：输入事项标题后 POST /api/today/mark（place = today / list） */
    private void showMarkDialog(final String type) {
        final boolean internal = "internal".equals(type);
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_mark, null, false);
        TextView hint = view.findViewById(R.id.hint);
        final EditText input = view.findViewById(R.id.input);
        hint.setText(internal
                ? "内部中断：想到什么事？记下来，然后继续。"
                : "外部中断：谁来打断你？记下来，然后继续。");

        final AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(internal ? "内部中断" : "外部中断")
                .setView(view)
                .setNegativeButton("取消", null)
                .setNeutralButton("记到活动清单", null)
                .setPositiveButton("记到今日待办", null)
                .create();
        dialog.setOnShowListener(d -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (sendMark(internal, input.getText().toString(), "today")) {
                    dialog.dismiss();
                }
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                if (sendMark(internal, input.getText().toString(), "list")) {
                    dialog.dismiss();
                }
            });
        });
        dialog.show();
    }

    private boolean sendMark(boolean internal, String title, String place) {
        String trimmed = title == null ? "" : title.trim();
        if (trimmed.isEmpty()) {
            toast("中断事项标题不能为空");
            return false;
        }
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("type", internal ? "internal" : "external");
        body.put("title", trimmed);
        body.put("place", place);
        controller.write("POST", "/api/today/mark", body);
        return true;
    }

    private void applyReestimate() {
        if (reestimateTarget == null) return;
        int n = 1;
        try {
            n = Integer.parseInt(reestimateCount.getText().toString().trim());
        } catch (NumberFormatException e) {
            n = 1;
        }
        if (n < 1) {
            toast("请输入 >= 1 的整数");
            return;
        }
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("activityId", reestimateTarget.activityId);
        body.put("reestimateCount", n);
        controller.write("POST", "/api/today/slot", body);
    }

    private static String statusText(TimerState t) {
        if (t.isRunning()) return "进行中";
        if (t.isPaused()) return "已暂停";
        return "空闲";
    }

    private static String kindLabel(String kind) {
        if ("shortBreak".equals(kind)) return "短休息";
        if ("longBreak".equals(kind)) return "长休息";
        if ("transaction".equals(kind)) return "事务番茄钟";
        return "专注";
    }

    private void toast(String message) {
        if (message == null || message.isEmpty()) return;
        if (getContext() == null) return;
        Toast.makeText(getContext(), message, Toast.LENGTH_LONG).show();
    }
}
