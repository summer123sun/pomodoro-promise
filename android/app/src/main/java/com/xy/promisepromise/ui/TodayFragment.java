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

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;
import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.account.Profile;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.CommittedEntry;
import com.xy.promisepromise.model.Slot;
import com.xy.promisepromise.model.TimerState;
import com.xy.promisepromise.model.UnplannedItem;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 今日视图：问候与账号入口 → 计时环 → 当前活动 → 单主按钮 → 次级操作 → 今日待办 → 计划外紧急。
 * 预估格严格按引擎返回的 slots 顺序渲染（SlotsView），本端不重排、不另立标记规则。
 */
public class TodayFragment extends Fragment implements AppController.Listener {

    private int colorTomato() {
        return ContextCompat.getColor(requireContext(), R.color.tomato);
    }

    private int colorMuted() {
        return ContextCompat.getColor(requireContext(), R.color.muted);
    }

    private int colorWarn() {
        return ContextCompat.getColor(requireContext(), R.color.warn);
    }

    private int colorInk() {
        return ContextCompat.getColor(requireContext(), R.color.ink);
    }

    private AppController controller;

    /** 同步冲突 / 拒绝提示的常驻条（SPEC §16.8 SY-15-AC3 / AC4） */
    private final NoticeHolder noticeHolder = new NoticeHolder();

    /** 常驻提示条到期后触发一次刷新，让它按期消失 */
    private final Handler noticeHandler = new Handler(Looper.getMainLooper());

    private final Runnable noticeExpiry = new Runnable() {
        @Override
        public void run() {
            if (getContext() == null) return;
            render();
        }
    };

    private TextView greeting;
    private TextView dateText;
    private TextView avatar;
    private TimerRingView ring;
    private TextView timerStatus;
    private TextView timerMeta;
    private TextView currentTitle;
    private TextView currentMarks;
    private TextView currentNotice;
    private SlotsView currentSlots;
    private LinearLayout currentActions;
    private LinearLayout reestimateRow;
    private LinearLayout currentContainer;
    private LinearLayout todoContainer;
    private LinearLayout urgentContainer;
    private TextView noticeBanner;
    private TextView todoLockNotice;

    /** 已经播过进场动画的条目 id（避免轮询刷新时反复重播，SPEC §15.5） */
    private final Set<String> animatedTodoIds = new LinkedHashSet<String>();
    private final Set<String> animatedUrgentIds = new LinkedHashSet<String>();

    private MaterialButton btnPrimary;
    private MaterialButton btnTransaction;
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
        greeting = v.findViewById(R.id.tv_greeting);
        dateText = v.findViewById(R.id.tv_date);
        avatar = v.findViewById(R.id.tv_avatar);
        ring = v.findViewById(R.id.ring);
        timerStatus = v.findViewById(R.id.timer_status);
        timerMeta = v.findViewById(R.id.timer_meta);
        currentTitle = v.findViewById(R.id.current_title);
        currentMarks = v.findViewById(R.id.current_marks);
        currentNotice = v.findViewById(R.id.current_notice);
        currentSlots = v.findViewById(R.id.current_slots);
        currentActions = v.findViewById(R.id.current_actions);
        currentContainer = v.findViewById(R.id.current_container);
        reestimateRow = v.findViewById(R.id.reestimate_row);
        todoContainer = v.findViewById(R.id.todo_container);
        urgentContainer = v.findViewById(R.id.urgent_container);
        noticeBanner = v.findViewById(R.id.notice_banner);
        todoLockNotice = v.findViewById(R.id.todo_lock_notice);
        btnPrimary = v.findViewById(R.id.btn_primary);
        btnTransaction = v.findViewById(R.id.btn_transaction);
        btnStop = v.findViewById(R.id.btn_stop);
        btnFinish = v.findViewById(R.id.btn_finish);
        btnUndoFinish = v.findViewById(R.id.btn_undo_finish);
        btnInternal = v.findViewById(R.id.btn_internal);
        btnExternal = v.findViewById(R.id.btn_external);
        btnReestimate = v.findViewById(R.id.btn_reestimate);
        reestimateCount = v.findViewById(R.id.reestimate_count);

        avatar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).showAccount();
                }
            }
        });
        btnPrimary.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                onPrimaryClick();
            }
        });
        btnTransaction.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                requestNotificationPermission();
                Map<String, Object> body = new LinkedHashMap<String, Object>();
                body.put("kind", "transaction");
                body.put("minutes", 40);
                controller.write("POST", "/api/timer/start", body);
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
        Ui.show(getView(), message);
    }

    @Override
    public void onNotice(String message) {
        // 重要提醒常驻 15 秒，且不被后续普通提示冲掉（SPEC §16.8 SY-15-AC3 / AC4）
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

        renderHeader();
        ring.setProgress(t.totalSeconds(), controller.displayRemainingSeconds(), kindLabel(t.kind));
        timerStatus.setText(statusText(t) + " · " + kindLabel(t.kind));
        timerMeta.setText(getString(R.string.today_meta, s.today.pomodorosCompleted,
                t.voidedCount, s.today.totalReserved()));

        boolean running = t.isRunning();
        boolean paused = t.isPaused();
        if (running) {
            btnPrimary.setText(R.string.today_btn_pause);
        } else if (paused) {
            btnPrimary.setText(R.string.today_btn_resume);
        } else {
            btnPrimary.setText(R.string.today_btn_start);
        }
        // 空闲且没有当前活动时无法开始专注：主按钮置灰，让空状态里的「去清单挑选活动」成为唯一主行动
        Ui.setEnabledVisible(btnPrimary, running || paused || s.today.currentActivityId != null);
        btnTransaction.setVisibility(running || paused ? View.GONE : View.VISIBLE);
        btnStop.setVisibility(running || paused ? View.VISIBLE : View.GONE);

        renderCurrent(s);
        renderTodo(s);
        renderUrgent(s);
    }

    private void renderHeader() {
        Profile profile = controller.profileStore().load();
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        String text;
        if (hour >= 5 && hour < 12) {
            text = getString(R.string.today_greeting_morning, profile.nickname);
        } else if (hour >= 12 && hour < 18) {
            text = getString(R.string.today_greeting_afternoon, profile.nickname);
        } else {
            text = getString(R.string.today_greeting_evening, profile.nickname);
        }
        greeting.setText(text);
        dateText.setText(new SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(new Date()));
        Ui.applyAvatar(avatar, profile);
        avatar.setContentDescription(getString(R.string.today_avatar_desc, profile.nickname));
    }

    /**
     * 常驻提示条：只有到期才消失（SPEC §16.8 SY-15-AC3 / AC4）。
     * 一次刷新（没有新提醒）不会把它清掉 —— 判定权在 NoticeHolder 上。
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
            reestimateTarget = null;
            currentTitle.setVisibility(View.GONE);
            currentMarks.setVisibility(View.GONE);
            currentSlots.setVisibility(View.GONE);
            currentNotice.setVisibility(View.GONE);
            currentActions.setVisibility(View.GONE);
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
        currentActions.setVisibility(View.VISIBLE);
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
                notice = getString(R.string.today_needs_split);
            }
            if (e.pendingReestimate != null && reestimateTarget == null) {
                reestimateTarget = e;
            }
        }
        if (reestimateTarget != null) {
            boolean circle = "circle".equals(reestimateTarget.pendingReestimate);
            notice = (circle
                    ? getString(R.string.today_reestimate_circle, reestimateTarget.title)
                    : getString(R.string.today_reestimate_triangle, reestimateTarget.title));
            reestimateRow.setVisibility(View.VISIBLE);
        } else {
            reestimateRow.setVisibility(View.GONE);
        }
        currentNotice.setText(notice);
    }

    /** 图形化空状态：还没有当前活动（SPEC §15.4）。 */
    private void showCurrentEmpty() {
        currentContainer.removeAllViews();
        EmptyStateView empty = new EmptyStateView(requireContext());
        empty.bind(R.drawable.empty_today,
                getString(R.string.today_current_empty),
                getString(R.string.today_action_go_list),
                new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        toListTab();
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
        // 番茄钟进行中不允许切换当前活动（SPEC §16.1 R2-AC3）
        final boolean timerBusy = s.timer != null
                && ("running".equals(s.timer.status) || "paused".equals(s.timer.status));
        if (todoLockNotice != null) {
            todoLockNotice.setVisibility(timerBusy ? View.VISIBLE : View.GONE);
        }
        todoContainer.removeAllViews();
        if (s.today.committed.isEmpty()) {
            EmptyStateView empty = new EmptyStateView(requireContext());
            empty.bind(R.drawable.empty_today,
                    getString(R.string.today_todo_empty),
                    getString(R.string.today_action_go_list),
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            toListTab();
                        }
                    }, true);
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
            pick.setContentDescription(timerBusy
                    ? getString(R.string.today_pick_lock_reason)
                    : getString(isCurrent ? R.string.today_current_desc : R.string.today_pick_desc, entry.title));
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
                    getString(R.string.today_urgent_empty),
                    getString(R.string.today_action_start_focus),
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            if (currentEntry() == null) {
                                toListTab();
                            } else {
                                startFocus();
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

    private void toListTab() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).selectTab(R.id.nav_list);
        }
    }

    private void requestNotificationPermission() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).ensureNotificationPermission();
        }
    }

    private void onPrimaryClick() {
        AppState s = controller.state();
        if (s == null) return;
        TimerState t = s.timer;
        if (t.isRunning()) {
            controller.write("POST", "/api/timer/pause", null);
        } else if (t.isPaused()) {
            controller.write("POST", "/api/timer/resume", null);
        } else {
            startFocus();
        }
    }

    private void startFocus() {
        AppState s = controller.state();
        if (s == null) return;
        if (s.today.currentActivityId == null) {
            feedback(getString(R.string.today_need_current));
            return;
        }
        requestNotificationPermission();
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("kind", "focus");
        body.put("minutes", s.settings.pomodoroMinutes);
        body.put("activityId", s.today.currentActivityId);
        controller.write("POST", "/api/timer/start", body);
    }

    private void confirmVoid() {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.today_void_title)
                .setMessage(R.string.today_void_message)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.today_void_confirm, (dialog, which) -> {
                    Map<String, Object> body = new LinkedHashMap<String, Object>();
                    body.put("reason", "void");
                    controller.write("POST", "/api/timer/stop", body);
                    feedback(getString(R.string.today_void_done));
                })
                .show();
    }

    /** 中断标记弹窗：输入事项标题后 POST /api/today/mark（place = today / list） */
    private void showMarkDialog(final String type) {
        final boolean internal = "internal".equals(type);
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_mark, null, false);
        TextView hint = view.findViewById(R.id.hint);
        final EditText input = view.findViewById(R.id.input);
        hint.setText(internal ? R.string.today_mark_internal_hint : R.string.today_mark_external_hint);

        final AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(internal ? R.string.today_mark_internal_title : R.string.today_mark_external_title)
                .setView(view)
                .setNegativeButton(R.string.common_cancel, null)
                .setNeutralButton(R.string.today_mark_to_list, null)
                .setPositiveButton(R.string.today_mark_to_today, null)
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
            feedback(getString(R.string.today_mark_empty));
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
        int n;
        try {
            n = Integer.parseInt(reestimateCount.getText().toString().trim());
        } catch (NumberFormatException e) {
            n = 0;
        }
        if (n < 1) {
            feedback(getString(R.string.today_need_reestimate_int));
            return;
        }
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("activityId", reestimateTarget.activityId);
        body.put("reestimateCount", n);
        controller.write("POST", "/api/today/slot", body);
    }

    private String statusText(TimerState t) {
        if (t.isRunning()) return getString(R.string.today_status_running);
        if (t.isPaused()) return getString(R.string.today_status_paused);
        return getString(R.string.today_status_idle);
    }

    private String kindLabel(String kind) {
        if ("shortBreak".equals(kind)) return getString(R.string.today_kind_short_break);
        if ("longBreak".equals(kind)) return getString(R.string.today_kind_long_break);
        if ("transaction".equals(kind)) return getString(R.string.today_kind_transaction);
        return getString(R.string.today_kind_focus);
    }

    private void feedback(String message) {
        if (message == null || message.isEmpty()) return;
        Ui.show(getView(), message);
    }
}
