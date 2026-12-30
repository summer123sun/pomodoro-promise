package com.xy.promisepromise.ui;

import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.CommittedEntry;
import com.xy.promisepromise.local.TaskOrderStore;
import com.xy.promisepromise.model.TimerState;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 计时页（PLAN-15 I1 重做）：整页只有一个大圆环计时器 + 唯一主按钮。
 *
 * 结构：
 *  - 根 FrameLayout 背景 = {@link PageBackdropDrawable}（纸纹 + 柔光色斑 + 暗角；onStart / onStop 启停 ticker，滚动视差）；
 *  - 大圆环 ring（{@link TimerRingView}，默认 356dp，窄屏按 屏宽−24dp 收缩）：环内只显示类型小标签 + 超大倒计时
 *      + 状态小字 + 番茄苗成长插画（PLAN-16 J1 不再绘制任务名，长任务名不再有越界风险）；
 *      空闲时环显示完整番茄时长（沿用原口径）；
 *  - 唯一主按钮 btn_primary（PLAN-16 J2 液态玻璃胶囊：LiquidButtonDrawable 自绘背景 + lucian #007 播放/暂停变形图标；
 *      空闲 / 暂停中（继续）/ 无当前任务 = 番茄液态玻璃 tomato→tomato_dark，运行中（暂停）= 深蓝液态玻璃 deep→deep_2，
 *      白字 on_primary 粗体 18sp + 轻阴影）四态文案：
 *      空闲有任务「开始任务」→ POST /api/timer/start（activityId = today.currentActivityId）；
 *      运行中「暂停任务」→ 先打开打断选择窗口（不直接暂停）；暂停中「继续任务」→ POST /api/timer/resume；
 *      无当前任务「去清单选任务」→ 切清单 Tab + Toast；
 *  - 点击圆环 = 与主按钮相同的 onPrimaryClick；按住 / 拖动环面只做高亮光弧拖尾（纯视觉，不改计时 / 不发请求）。
 *
 * 打断流程（保留）：运行中点暂停 → sheet_interrupt.xml 选择内部 / 外部打断 → dialog_mark.xml 记录事项 →
 * 先 POST /api/today/mark（type / title / place）→ 成功后再 POST /api/timer/pause；取消记录或关闭窗口则计时保持运行。
 */
public class TodayFragment extends Fragment implements AppController.Listener {

    private AppController controller;
    private ScrollView todayScroll;
    private View ringWrap;
    private TimerRingView ring;
    private View btnPrimary;
    private TextView btnPrimaryLabel;
    private ImageView btnPrimaryIcon;
    private LiquidButtonDrawable liquid;
    private PlayPauseDrawable playPause;
    private PageBackdropDrawable backdrop;
    private TimerAmbientView ambientBack;
    private View todayRoot;
    /** 动作行（设计稿 §2.5）：暂停 / 继续 / 完成 / 更多 */
    private View actionPause;
    private View actionResume;
    private View actionComplete;
    private View actionMore;
    /** 动作卡抬头的状态小字（空闲 / 进行中 / 已暂停）。 */
    private TextView tvActionsState;
    /** 动作行「更多」打开的今日番茄统计弹层（既有布局 sheet_today_stats）。 */
    private BottomSheetDialog statsSheet;
    /** 今日番茄统计弹层的内容视图：刷新统计数字与当前任务列表用。 */
    private View statsSheetContent;
    /** 计时页「选择今日任务」弹层：计时页点「开始任务」就地弹出，不再把人弹回清单页。 */
    private BottomSheetDialog pickSheet;
    /** 任务选择弹层的内容视图：任务列表 + ↑ ↓ 顺序按钮。 */
    private View pickSheetContent;
    /** 真实背板模糊：整页唯一一份磨砂背板，动作卡采样自己位置的那一块。 */
    private GlassBackdropProvider backdropProvider;
    private final int[] rootLoc = new int[2];
    private final int[] ringLoc = new int[2];

    /** 滚动视差：today_scroll 的 scrollY 传给背景（色斑 / 纸纹 / 光点 / 氛围层按不同系数缓移），并重算 ring 中心 */
    private final ViewTreeObserver.OnScrollChangedListener scrollListener =
            new ViewTreeObserver.OnScrollChangedListener() {
                @Override
                public void onScrollChanged() {
                    if (todayScroll == null) return;
                    int sy = todayScroll.getScrollY();
                    if (backdrop != null) backdrop.setScrollOffset(sy);
                    if (ambientBack != null) ambientBack.setScrollOffset(sy);
                    updateAmbientFocus();
                }
            };

    /** 布局 / 尺寸变化（首帧、旋转、分屏、insets 变化）后把 ring 中心与环外半径重算给两层氛围背景 */
    private final View.OnLayoutChangeListener rootLayoutListener =
            new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                           int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    updateAmbientFocus();
                }
            };

    /** 上一次按钮图标形态，用于只在状态切换时播放 #007 变形（首次不播） */
    private Boolean lastPlaying;
    /** 上一次主按钮文案资源（变化时轻微淡入） */
    private int lastBtnTextRes;
    private ValueAnimator btnTextAnimator;
    private boolean entered;
    /** 上一次主按钮计时态（-1 首次不脉冲；0 空闲 / 1 暂停 / 2 运行），用于状态切换触发液面涌动 */
    private int lastBtnState = -1;

    /** 入场一次高光（首屏 240ms 后扫过一次；周期扫光由 LiquidButtonDrawable 自己实现，不重复叠加） */
    private final Runnable entranceSheen = new Runnable() {
        @Override
        public void run() {
            if (getView() == null || !isAdded() || btnPrimary == null || btnPrimary.getParent() == null) return;
            Motion.sheen(btnPrimary, 30f, 110, 4f, 2f, 4f, 4f);
        }
    };

    // ---- 打断选择窗口 / 记录对话框 ----
    private BottomSheetDialog interruptSheet;
    private AlertDialog markDialog;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_today, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        todayScroll = v.findViewById(R.id.today_scroll);
        ringWrap = v.findViewById(R.id.ring_wrap);
        ring = v.findViewById(R.id.ring);
        btnPrimary = v.findViewById(R.id.btn_primary);
        btnPrimaryLabel = v.findViewById(R.id.btn_primary_label);
        btnPrimaryIcon = v.findViewById(R.id.btn_primary_icon);

        // 动作行四格（设计稿 §2.5）：
        //  · 暂停 = 既有能力（运行中走打断流程 → POST /api/timer/pause）；
        //  · 继续 = 既有能力（暂停中 → POST /api/timer/resume）；
        //  · 完成 = 引擎与本地端点都没有「提前完成本次番茄」的能力
        //    （/api/timer/stop 的语义是作废本次番茄并计一次 voidedCount，与「完成」相反），
        //    因此保持禁用，不凭空造业务、不改引擎与协议；
        //  · 更多 = 接既有弹层 sheet_today_stats（今日番茄统计 + 设置当前任务 + 去清单）。
        actionPause = v.findViewById(R.id.action_pause);
        actionResume = v.findViewById(R.id.action_resume);
        actionComplete = v.findViewById(R.id.action_complete);
        actionMore = v.findViewById(R.id.action_more);
        tvActionsState = v.findViewById(R.id.tv_actions_state);
        if (actionPause != null) {
            actionPause.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    onActionPause();
                }
            });
        }
        if (actionResume != null) {
            actionResume.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    onActionResume();
                }
            });
        }
        if (actionMore != null) {
            actionMore.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    onActionMore();
                }
            });
        }
        Ui.setEnabledVisible(actionComplete, false);
        Ui.setEnabledVisible(actionMore, true);

        // 真实背板模糊：氛围背景层 + 顶部插画带渲染成整页唯一一份磨砂背板，动作卡各自采样。
        backdropProvider = new GlassBackdropProvider();
        backdropProvider.setSource(v, null);
        View cardActions = v.findViewById(R.id.card_actions);
        if (cardActions instanceof GlassCardView) {
            GlassCardView card = (GlassCardView) cardActions;
            card.setCornerRadiusDp(24f);
            card.setBackdropProvider(backdropProvider);
        }

        // 计时页氛围层（ambient_back 在 today_scroll 之下，触摸穿透）
        todayRoot = v;
        ambientBack = v.findViewById(R.id.ambient_back);
        if (ambientBack != null) {
            ambientBack.setScrollOffset(todayScroll == null ? 0 : todayScroll.getScrollY());
        }
        v.addOnLayoutChangeListener(rootLayoutListener);

        // 大圆环自适应（PLAN-16 §1.2 / PLAN-17 K2）：默认 356dp（环外径约 328dp），窄屏按 min(屏宽 − 24dp, 356dp) 收缩
        if (ringWrap != null) {
            float density = getResources().getDisplayMetrics().density;
            int screenDp = Math.round(getResources().getDisplayMetrics().widthPixels / density);
            int ringDp = Math.max(220, Math.min(320, screenDp - 24));
            ViewGroup.LayoutParams lp = ringWrap.getLayoutParams();
            if (lp != null) {
                lp.width = dp(ringDp);
                lp.height = dp(ringDp);
                ringWrap.setLayoutParams(lp);
            }
        }

        // 页面氛围背景（同清单页 / 今日任务页）：纸纹 + 柔光色斑 + 暗角，随滚动视差；
        // 计时页额外开启层次坡地（设计稿 §2.1）：奶油层 + 鼠尾草绿层
        backdrop = new PageBackdropDrawable(requireContext());
        backdrop.setHillsEnabled(true);
        v.setBackground(backdrop);
        if (todayScroll != null) {
            todayScroll.getViewTreeObserver().addOnScrollChangedListener(scrollListener);
            backdrop.setScrollOffset(todayScroll.getScrollY());
        }

        // PLAN-16 J2：主按钮液态玻璃背景（番茄液态玻璃默认；运行中由 render 切深蓝）
        liquid = new LiquidButtonDrawable(requireContext());
        liquid.setStyle(LiquidButtonDrawable.STYLE_TOMATO);
        if (btnPrimary != null) btnPrimary.setBackground(liquid);

        // lucian #007：主按钮上的播放 / 暂停变形图标（on_primary 白色，番茄 / 深蓝玻璃底）
        playPause = new PlayPauseDrawable(requireContext());
        if (btnPrimaryIcon != null) btnPrimaryIcon.setImageDrawable(playPause);
        if (btnPrimary != null) {
            btnPrimary.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    onPrimaryClick();
                }
            });
            // lucian #001：按压回弹挂到主按钮
            Motion.pressSquash(btnPrimary);
        }

        // 点击圆环本体 = 与主按钮相同的 onPrimaryClick（拖尾为纯视觉，不触发业务）
        ring.setOnRingClickListener(new TimerRingView.OnRingClickListener() {
            @Override
            public void onRingClick() {
                onPrimaryClick();
            }
        });

        v.post(new Runnable() {
            @Override
            public void run() {
                if (getView() == null || !isAdded()) return;
                updateAmbientFocus();
                playEntrance();
            }
        });
    }

    /** 把 ring 中心与环外半径传给氛围层（坐标相对 today_root：getLocationInWindow 差值）。 */
    private void updateAmbientFocus() {
        if (ambientBack == null) return;
        View root = todayRoot != null ? todayRoot : getView();
        if (root == null || ring == null) return;
        int rw = ring.getWidth();
        int rh = ring.getHeight();
        if (rw <= 0 || rh <= 0) return;
        root.getLocationInWindow(rootLoc);
        ring.getLocationInWindow(ringLoc);
        float cx = ringLoc[0] - rootLoc[0] + rw * 0.5f;
        float cy = ringLoc[1] - rootLoc[1] + rh * 0.5f;
        float outerR = ring.getOuterRadiusPx();
        if (outerR <= 0f) outerR = Math.max(1f, Math.min(rw, rh) * 0.5f - dp(14));
        if (ambientBack != null) ambientBack.setFocus(cx, cy, outerR);
    }

    /** 页面进入：圆环 → 主按钮错峰 3D 上浮淡入（ring_wrap 入场避免与圆环自身按压缩放冲突），按钮高光扫过一次（周期扫光由 LiquidButtonDrawable 负责）。 */
    private void playEntrance() {
        if (entered) return;
        entered = true;
        Motion.enterStagger(90L, ringWrap != null ? ringWrap : ring, btnPrimary);
        if (btnPrimary == null) return;
        btnPrimary.postDelayed(entranceSheen, 240L);
    }

    private void cancelEntranceSheen() {
        if (btnPrimary != null) btnPrimary.removeCallbacks(entranceSheen);
    }

    private void cancelBtnTextAnimator() {
        if (btnTextAnimator != null) {
            btnTextAnimator.cancel();
            btnTextAnimator = null;
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        controller = ((MainActivity) requireActivity()).controller();
        controller.addListener(this);
        if (backdrop != null) backdrop.setVisible(true, false);
        if (backdropProvider != null) backdropProvider.setActive(true);
        if (liquid != null) {
            liquid.setVisible(true, false);
            liquid.start();
        }
        if (controller.state() == null) {
            controller.refresh();
        } else {
            render();
        }
    }

    @Override
    public void onStop() {
        super.onStop();
        if (controller != null) {
            controller.removeListener(this);
        }
        cancelEntranceSheen();
        cancelBtnTextAnimator();
        if (liquid != null) {
            liquid.setVisible(false, false);
            liquid.stop();
        }
        if (backdrop != null) backdrop.setVisible(false, false);
        if (backdropProvider != null) backdropProvider.setActive(false);
        // 离开页面时关闭仍打开的弹层 / 对话框，避免窗口泄漏
        if (interruptSheet != null) {
            interruptSheet.dismiss();
            interruptSheet = null;
        }
        if (statsSheet != null) {
            statsSheet.dismiss();
            statsSheet = null;
        }
        statsSheetContent = null;
        if (pickSheet != null) {
            pickSheet.dismiss();
            pickSheet = null;
        }
        pickSheetContent = null;
        if (markDialog != null && markDialog.isShowing()) {
            markDialog.dismiss();
        }
        markDialog = null;
    }

    @Override
    public void onDestroyView() {
        cancelEntranceSheen();
        cancelBtnTextAnimator();
        if (liquid != null) {
            liquid.stop();
            liquid.setVisible(false, false);
        }
        if (todayScroll != null) {
            ViewTreeObserver vto = todayScroll.getViewTreeObserver();
            if (vto.isAlive()) vto.removeOnScrollChangedListener(scrollListener);
        }
        if (todayRoot != null) {
            todayRoot.removeOnLayoutChangeListener(rootLayoutListener);
        }
        if (backdropProvider != null) {
            backdropProvider.release();
            backdropProvider = null;
        }
        actionPause = null;
        actionResume = null;
        actionComplete = null;
        actionMore = null;
        statsSheet = null;
        statsSheetContent = null;
        ambientBack = null;
        todayRoot = null;
        backdrop = null;
        liquid = null;
        todayScroll = null;
        ringWrap = null;
        ring = null;
        btnPrimaryLabel = null;
        btnPrimaryIcon = null;
        btnPrimary = null;
        super.onDestroyView();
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
        if (message == null || message.isEmpty() || getContext() == null) return;
        Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
    }

    private void render() {
        final AppState s = controller == null ? null : controller.state();
        if (s == null) return;
        final TimerState t = s.timer;

        final boolean running = t.isRunning();
        final boolean paused = t.isPaused();
        final boolean timerBusy = running || paused;
        // 休息（短休息 / 长休息）用休息色 teal→ok_text；专注 / 事务钟用 tomato→tomato_dark
        final boolean rest = "shortBreak".equals(t.kind) || "longBreak".equals(t.kind);

        // 空闲（未运行 / 未暂停）时环显示完整的一个番茄时长（环满进度 = 1），
        // 运行 / 暂停才用真实剩余秒数；仅显示口径，不改业务状态。
        int ringTotal = t.totalSeconds();
        int ringRemaining = controller.displayRemainingSeconds();
        if (!timerBusy) {
            ringTotal = Math.max(60, s.settings.pomodoroMinutes * 60);
            ringRemaining = ringTotal;
        }

        if (ring != null) {
            // 先更新状态（开始冲击波 / 弹性起转标记），再设进度（PLAN-16 J1：不再传递 / 绘制任务名）
            ring.setTimerState(running ? TimerRingView.STATE_RUNNING
                    : paused ? TimerRingView.STATE_PAUSED : TimerRingView.STATE_IDLE);
            ring.setProgress(ringTotal, ringRemaining, kindLabel(t.kind), statusText(t, t.kind), rest);
        }

        // PLAN-17 K1：两层氛围背景随计时状态 / 末段紧迫感变化（0 空闲 / 1 运行 / 2 暂停；运行且剩 ≤10s = urgent）
        int ambientState = running ? 1 : (paused ? 2 : 0);
        boolean ambientUrgent = running && ringRemaining <= 10;
        if (ambientBack != null) ambientBack.setTimerState(ambientState, ambientUrgent);

        // 主按钮四态
        final int textRes;
        if (running) {
            textRes = R.string.timer_btn_pause_focus;
        } else if (paused) {
            textRes = R.string.timer_btn_resume_focus;
        } else if (currentEntry(s) == null) {
            textRes = R.string.timer_btn_pick_task;
        } else {
            textRes = R.string.timer_btn_start_focus;
        }
        applyPrimaryText(textRes);

        // 动作行可用态（设计稿 §2.5）：
        //  · 暂停仅运行中可用；
        //  · 继续仅暂停中可用；
        //  · 完成恒不可用（引擎无「提前完成本次番茄」端点，/api/timer/stop 是作废语义）；
        //  · 更多恒可用（打开既有今日番茄统计弹层）。
        Ui.setEnabledVisible(actionPause, running);
        Ui.setEnabledVisible(actionResume, paused);
        Ui.setEnabledVisible(actionComplete, false);
        Ui.setEnabledVisible(actionMore, true);
        if (tvActionsState != null) {
            tvActionsState.setText(running ? R.string.today_status_running
                    : paused ? R.string.today_status_paused : R.string.today_status_idle);
        }
        // 弹层开着时同步刷新统计数字与当前任务列表
        if (statsSheet != null && statsSheet.isShowing()) {
            refreshStatsSheet();
        }
        if (pickSheet != null && pickSheet.isShowing()) {
            refreshPickSheet();
        }

        // PLAN-16 J2：运行中 = 深蓝液态玻璃（与番茄环对比）；空闲 / 暂停中 / 去清单 = 番茄液态玻璃；
        // 状态切换瞬间触发液面涌动（开始 / 继续 = burst，其余 pulse），首次渲染不播。
        if (liquid != null) {
            // PLAN-17 K3：运行且剩 ≤10s 时外发光与边缘流光 0.8s 快脉冲并改 tomato 色；其余复原
            liquid.setUrgent(ambientUrgent);
            boolean styleChanged = liquid.setStyle(running
                    ? LiquidButtonDrawable.STYLE_DEEP : LiquidButtonDrawable.STYLE_TOMATO);
            liquid.setFlowBoost(running ? 1.3f : 1f);
            int state = running ? 2 : (paused ? 1 : 0);
            if (lastBtnState != -1 && (styleChanged || lastBtnState != state)) {
                if (state == 2) {
                    liquid.burst();
                } else {
                    liquid.pulse();
                }
            }
            lastBtnState = state;
        }

        // 计时中 = 暂停双竖条；空闲 / 暂停 = 播放三角；只在形态变化时播放变形
        boolean animate = lastPlaying != null && lastPlaying.booleanValue() != running;
        if (playPause != null) playPause.setPlaying(running, animate);
        lastPlaying = Boolean.valueOf(running);
    }

    /** 主按钮文案切换：资源变化时轻微淡入（ValueAnimator 独立于 ViewPropertyAnimator，不与按压 squash 冲突）。 */
    private void applyPrimaryText(int textRes) {
        if (btnPrimary == null) return;
        if (lastBtnTextRes == textRes) return;
        boolean first = (lastBtnTextRes == 0);
        lastBtnTextRes = textRes;
        if (btnPrimaryLabel != null) btnPrimaryLabel.setText(textRes);
        btnPrimary.setContentDescription(getString(textRes));
        cancelBtnTextAnimator();
        if (first || !Motion.animationsEnabled(requireContext())) {
            btnPrimary.setAlpha(1f);
            return;
        }
        btnTextAnimator = ValueAnimator.ofFloat(0.5f, 1f);
        btnTextAnimator.setDuration(200L);
        btnTextAnimator.setInterpolator(new DecelerateInterpolator());
        btnTextAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                if (btnPrimary != null) {
                    btnPrimary.setAlpha((Float) animation.getAnimatedValue());
                }
            }
        });
        btnTextAnimator.start();
    }

    // ---------------- 交互 ----------------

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
        AppState s = controller == null ? null : controller.state();
        if (s == null) return;
        TimerState t = s.timer;
        if (t.isRunning()) {
            // 运行中点击「暂停任务」不直接暂停：先弹出打断选择窗口
            showInterruptSheet();
        } else if (t.isPaused()) {
            controller.write("POST", "/api/timer/resume", null);
        } else if (currentEntry(s) == null) {
            // 无当前活动：就地弹出任务选择弹窗（可挑任务、可调顺序），不再把人弹回清单页
            showTaskPickerSheet();
        } else {
            startFocus();
        }
    }

    /**
     * 动作行「暂停」：运行中走既有打断流程（内部 / 外部打断 → 记录事项 → 暂停），与主按钮运行态同一条链路。
     */
    private void onActionPause() {
        if (controller == null) return;
        AppState s = controller.state();
        if (s == null || !s.timer.isRunning()) return;
        showInterruptSheet();
    }

    /**
     * 动作行「继续」：暂停中直接 POST /api/timer/resume，与主按钮暂停态同一条链路。
     */
    private void onActionResume() {
        if (controller == null) return;
        AppState s = controller.state();
        if (s == null || !s.timer.isPaused()) return;
        controller.write("POST", "/api/timer/resume", null);
    }

    /**
     * 动作行「更多」：打开既有弹层 sheet_today_stats。
     * 该布局与文案（今日番茄 / 作废 / 剩余三格统计 + 设置当前任务 + 去清单 + 关闭）是项目既有资产，
     * 此前没有入口，本轮把它接到动作行上；不新增业务，只复用既有布局与既有接口。
     */
    private void onActionMore() {
        if (getContext() == null) return;
        if (statsSheet != null && statsSheet.isShowing()) return;
        statsSheet = GlassSheet.show(requireContext(), R.layout.sheet_today_stats, new GlassSheet.Binder() {
            @Override
            public void bind(View content, final BottomSheetDialog dialog) {
                statsSheetContent = content;
                content.setBackground(createSheetTicket(0.18f));
                content.findViewById(R.id.btn_today_go_list).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        dialog.dismiss();
                        toListTab();
                    }
                });
                content.findViewById(R.id.btn_today_close).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        dialog.dismiss();
                    }
                });
                dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
                    @Override
                    public void onDismiss(DialogInterface d) {
                        statsSheet = null;
                        statsSheetContent = null;
                    }
                });
                refreshStatsSheet();
            }
        });
    }

    /** 刷新今日番茄统计弹层：今日番茄数 / 作废数 / 剩余方格数 + 当前任务列表。 */
    private void refreshStatsSheet() {
        View content = statsSheetContent;
        if (content == null || controller == null) return;
        AppState s = controller.state();
        if (s == null) return;
        TextView todayStat = (TextView) content.findViewById(R.id.tv_stat_today);
        TextView voidedStat = (TextView) content.findViewById(R.id.tv_stat_voided);
        TextView remainStat = (TextView) content.findViewById(R.id.tv_stat_remaining);
        if (todayStat != null) todayStat.setText(String.valueOf(s.today.pomodorosCompleted));
        if (voidedStat != null) voidedStat.setText(String.valueOf(s.timer.voidedCount));
        if (remainStat != null) remainStat.setText(String.valueOf(remainingBoxes(s)));
        // 计时中（运行或暂停）不允许切换当前任务，与清单页同一条口径
        boolean locked = s.timer.isRunning() || s.timer.isPaused();
        View lockHint = content.findViewById(R.id.tv_today_pick_lock);
        if (lockHint != null) lockHint.setVisibility(locked ? View.VISIBLE : View.GONE);
        rebuildPickList(content, s, locked);
    }

    /** 今日剩余未消耗的预估方格数 = 原始预估总数 − 已消耗方格数。 */
    private int remainingBoxes(AppState s) {
        int used = 0;
        for (CommittedEntry e : s.today.committed) {
            used += e.usedSlots();
        }
        return Math.max(0, s.today.totalReserved() - used);
    }

    /** 重建「设置当前任务」列表：点选一行 → POST /api/today/pick（计时中锁定并提示）；↑ ↓ 调整今日顺序。 */
    private void rebuildPickList(View content, AppState s, boolean locked) {
        ViewGroup container = (ViewGroup) content.findViewById(R.id.today_pick_container);
        if (container == null) return;
        container.removeAllViews();
        List<CommittedEntry> list = orderedEntries(s);
        if (list.isEmpty()) {
            container.addView(buildEmptyLine(R.string.sheet_today_no_committed));
            return;
        }
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (int i = 0; i < list.size(); i++) {
            View row = inflater.inflate(R.layout.item_today_pick_order, container, false);
            bindPickRow(row, list.get(i), s, locked, i, list.size(), new Runnable() {
                @Override
                public void run() {
                    refreshStatsSheet();
                }
            });
            container.addView(row);
        }
    }

    /**
     * 任务行绑定（计时页两个弹层共用）：任务名 / 番茄进度 / 当前活动标记 / ↑ ↓ 顺序按钮。
     * 已完成的任务不进列表；计时锁定时收起顺序按钮并置灰整行
     * （不改变「计时中不能切换当前活动」这条既有口径）。
     */
    private void bindPickRow(View row, final CommittedEntry entry, AppState s, boolean locked,
                             int index, int size, final Runnable afterOrder) {
        TextView title = (TextView) row.findViewById(R.id.pick_title);
        TextView meta = (TextView) row.findViewById(R.id.pick_meta);
        TextView check = (TextView) row.findViewById(R.id.pick_check);
        TextView up = (TextView) row.findViewById(R.id.pick_up);
        TextView down = (TextView) row.findViewById(R.id.pick_down);
        if (title != null) title.setText(entry.title);
        if (meta != null) {
            meta.setText(getString(R.string.timer_pick_meta, entry.usedSlots(), entry.reservedBoxes()));
        }
        boolean isCurrent = entry.activityId.equals(s.today.currentActivityId);
        if (check != null) check.setVisibility(isCurrent ? View.VISIBLE : View.GONE);
        if (up != null) {
            boolean can = !locked && index > 0;
            up.setVisibility(locked ? View.GONE : View.VISIBLE);
            up.setEnabled(can);
            up.setAlpha(can ? 1f : 0.3f);
            up.setContentDescription(getString(R.string.timer_pick_up_desc));
            up.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    moveInOrder(entry.activityId, -1);
                    if (afterOrder != null) afterOrder.run();
                }
            });
        }
        if (down != null) {
            boolean can = !locked && index < size - 1;
            down.setVisibility(locked ? View.GONE : View.VISIBLE);
            down.setEnabled(can);
            down.setAlpha(can ? 1f : 0.3f);
            down.setContentDescription(getString(R.string.timer_pick_down_desc));
            down.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    moveInOrder(entry.activityId, 1);
                    if (afterOrder != null) afterOrder.run();
                }
            });
        }
        if (locked) {
            row.setEnabled(false);
            row.setAlpha(0.45f);
        } else {
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    pickCurrentActivity(entry.activityId);
                }
            });
        }
    }

    /** 弹层里的空态提示行。 */
    private View buildEmptyLine(int textRes) {
        TextView empty = new TextView(requireContext());
        empty.setText(textRes);
        empty.setTextColor(ContextCompat.getColor(requireContext(), R.color.muted_ink));
        empty.setTextSize(13f);
        empty.setLineSpacing(dp(3), 1f);
        empty.setPadding(dp(4), dp(6), dp(4), dp(6));
        return empty;
    }

    /** 当前活动对应的那条承诺：已完成的任务不算（计时页不再显示已完成的任务）。 */
    private CommittedEntry currentEntry(AppState s) {
        if (s == null || s.today == null) return null;
        String id = s.today.currentActivityId;
        if (id == null || id.isEmpty()) return null;
        for (CommittedEntry e : s.today.committed) {
            if (e != null && id.equals(e.activityId) && !e.completed) return e;
        }
        return null;
    }

    /** 今日承诺里尚未完成的任务（计时页两个弹层只列这些）。 */
    private List<CommittedEntry> pendingEntries(AppState s) {
        List<CommittedEntry> out = new ArrayList<CommittedEntry>();
        if (s == null || s.today == null) return out;
        for (CommittedEntry e : s.today.committed) {
            if (e != null && !e.completed) out.add(e);
        }
        return out;
    }

    /** 今日承诺的显示顺序：顺序存在本机扩展元数据里，不改引擎的提交顺序。 */
    private List<CommittedEntry> orderedEntries(AppState s) {
        return TaskOrderStore.apply(pendingEntries(s), loadOrder());
    }

    private List<String> loadOrder() {
        if (controller == null) return new ArrayList<String>();
        return new TaskOrderStore(controller.localStore()).load(todayIso());
    }

    private void saveOrder(List<String> ids) {
        if (controller == null) return;
        new TaskOrderStore(controller.localStore()).save(todayIso(), ids);
    }

    /** 今日日期（引擎给的今日账期日期，缺失时退回系统日期）。 */
    private String todayIso() {
        AppState s = controller == null ? null : controller.state();
        if (s != null && s.today != null && !s.today.date.isEmpty()) return s.today.date;
        return LocalDate.now().toString();
    }

    /** 上移 / 下移一行：改完立刻存到本机扩展元数据（只影响显示顺序，不动引擎状态）。 */
    private void moveInOrder(String activityId, int delta) {
        if (controller == null || activityId == null) return;
        List<CommittedEntry> list = orderedEntries(controller.state());
        int index = -1;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).activityId.equals(activityId)) {
                index = i;
                break;
            }
        }
        if (index < 0) return;
        int target = index + delta;
        if (target < 0 || target >= list.size()) return;
        CommittedEntry moved = list.remove(index);
        list.add(target, moved);
        List<String> ids = new ArrayList<String>();
        for (CommittedEntry e : list) ids.add(e.activityId);
        saveOrder(ids);
    }

    /**
     * 计时页「选择今日任务」弹层：点「开始任务」就地弹出。
     * 列表是今日承诺中尚未完成的任务；点一行把它设为当前任务（POST /api/today/pick）；
     * ↑ ↓ 调整今日显示顺序；底部「开始任务」在已有当前任务时立刻起一个番茄钟。
     */
    private void showTaskPickerSheet() {
        if (getContext() == null) return;
        if (pickSheet != null && pickSheet.isShowing()) return;
        pickSheet = GlassSheet.show(requireContext(), R.layout.sheet_today_pick_tasks,
                new GlassSheet.Binder() {
                    @Override
                    public void bind(View content, final BottomSheetDialog dialog) {
                        pickSheetContent = content;
                        content.findViewById(R.id.btn_pick_close).setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View view) {
                                dialog.dismiss();
                            }
                        });
                        content.findViewById(R.id.btn_pick_start).setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View view) {
                                AppState state = controller == null ? null : controller.state();
                                if (currentEntry(state) == null) {
                                    feedback(getString(R.string.timer_pick_need_select));
                                    return;
                                }
                                dialog.dismiss();
                                startFocus();
                            }
                        });
                        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
                            @Override
                            public void onDismiss(DialogInterface d) {
                                pickSheet = null;
                                pickSheetContent = null;
                            }
                        });
                        refreshPickSheet();
                    }
                });
    }

    /** 刷新任务选择弹层：任务列表（未完成 + 今日顺序）+ 当前活动标记 + ↑ ↓ 顺序按钮。 */
    private void refreshPickSheet() {
        View content = pickSheetContent;
        if (content == null || controller == null) return;
        AppState s = controller.state();
        if (s == null) return;
        ViewGroup container = (ViewGroup) content.findViewById(R.id.pick_tasks_container);
        if (container == null) return;
        container.removeAllViews();
        List<CommittedEntry> list = orderedEntries(s);
        if (list.isEmpty()) {
            container.addView(buildEmptyLine(R.string.timer_pick_empty));
            return;
        }
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (int i = 0; i < list.size(); i++) {
            View row = inflater.inflate(R.layout.item_today_pick_order, container, false);
            bindPickRow(row, list.get(i), s, false, i, list.size(), new Runnable() {
                @Override
                public void run() {
                    refreshPickSheet();
                }
            });
            container.addView(row);
        }
    }

    /** 切换当前任务（POST /api/today/pick）；计时中给出既有锁定提示。 */
    private void pickCurrentActivity(String activityId) {
        if (controller == null) return;
        AppState s = controller.state();
        if (s == null) return;
        if (s.timer.isRunning() || s.timer.isPaused()) {
            feedback(getString(R.string.today_pick_lock_reason));
            return;
        }
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("activityId", activityId);
        controller.write("POST", "/api/today/pick", body);
    }

    private void startFocus() {
        AppState s = controller == null ? null : controller.state();
        if (s == null) return;
        CommittedEntry current = currentEntry(s);
        if (current == null) {
            // 还没有当前活动：就地弹任务选择弹窗
            showTaskPickerSheet();
            return;
        }
        requestNotificationPermission();
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("kind", "focus");
        body.put("minutes", s.settings.pomodoroMinutes);
        body.put("activityId", current.activityId);
        controller.write("POST", "/api/timer/start", body);
    }

    // ---------------- 打断选择窗口 + 记录对话框（计时页专属，保留） ----------------

    /** 点击运行中的「暂停任务」→ 打断选择窗口：内部打断 / 外部打断 → 记录事项 → mark 成功后再 pause。 */
    private void showInterruptSheet() {
        if (getContext() == null) return;
        if (interruptSheet != null && interruptSheet.isShowing()) return;
        interruptSheet = GlassSheet.show(requireContext(), R.layout.sheet_interrupt, new GlassSheet.Binder() {
            @Override
            public void bind(View content, final BottomSheetDialog dialog) {
                final TicketDrawable ticket = createSheetTicket(0.24f);
                content.setBackground(ticket);
                final View hint = content.findViewById(R.id.sheet_interrupt_hint);
                final View internalOption = content.findViewById(R.id.btn_internal);
                if (hint != null && internalOption != null) {
                    content.getViewTreeObserver().addOnGlobalLayoutListener(
                            new ViewTreeObserver.OnGlobalLayoutListener() {
                                @Override
                                public void onGlobalLayout() {
                                    int height = content.getHeight();
                                    if (height <= 0) return;
                                    float tearY = (hint.getBottom() + internalOption.getTop()) / 2f;
                                    float fraction = Math.max(0.06f, Math.min(0.8f, tearY / height));
                                    ticket.setTearFraction(fraction);
                                }
                            });
                }
                content.findViewById(R.id.btn_internal).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        dialog.dismiss();
                        showMarkDialog("internal");
                    }
                });
                content.findViewById(R.id.btn_external).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        dialog.dismiss();
                        showMarkDialog("external");
                    }
                });
                content.findViewById(R.id.btn_interrupt_cancel).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View view) {
                        dialog.dismiss();
                    }
                });
                dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
                    @Override
                    public void onDismiss(DialogInterface d) {
                        interruptSheet = null;
                    }
                });
            }
        });
    }

    /** 票根纸面弹层背景（PLAN-11 E2）：白纸 + 撕口 / 虚线，透明弹层根布局共用。 */
    private TicketDrawable createSheetTicket(float tearFraction) {
        Context ctx = requireContext();
        TicketDrawable bg = new TicketDrawable(ctx);
        bg.setPaperColor(ContextCompat.getColor(ctx, R.color.card));
        bg.setEdgeColor(ContextCompat.getColor(ctx, R.color.line));
        bg.setDashColor(ContextCompat.getColor(ctx, R.color.line_strong));
        bg.setTearFraction(tearFraction);
        bg.setTearRadiusDp(9f);
        bg.setDashInsetDp(12f);
        bg.setShadowEnabled(false);
        return bg;
    }

    /** 中断标记弹窗（PLAN-11 E2 票根纸面弹窗，沿用原 dialog_mark.xml 与提示文案）：
     *  记录事项标题后 POST /api/today/mark（place = today / list），保留 AlertDialog 三个按钮机制与 mark→pause 链路。 */
    private void showMarkDialog(final String type) {
        if (getContext() == null) return;
        final boolean internal = "internal".equals(type);
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_mark, null, false);
        TextView title = view.findViewById(R.id.tv_mark_title);
        TextView hint = view.findViewById(R.id.hint);
        final EditText input = view.findViewById(R.id.input);
        if (title != null) {
            title.setText(internal ? R.string.today_mark_internal_title : R.string.today_mark_external_title);
        }
        hint.setText(internal ? R.string.today_mark_internal_hint : R.string.today_mark_external_hint);

        final AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setView(view)
                .setNegativeButton(R.string.common_cancel, null)
                .setNeutralButton(R.string.today_mark_to_list, null)
                .setPositiveButton(R.string.today_mark_to_today, null)
                .create();
        dialog.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface d) {
                Window window = dialog.getWindow();
                if (window != null) {
                    final TicketDrawable ticket = createSheetTicket(0.20f);
                    window.setBackgroundDrawable(ticket);
                    window.setDimAmount(0.4f);
                    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);
                    final View decor = window.getDecorView();
                    decor.getViewTreeObserver().addOnGlobalLayoutListener(
                            new ViewTreeObserver.OnGlobalLayoutListener() {
                                @Override
                                public void onGlobalLayout() {
                                    updateMarkDialogTear(decor, view, ticket);
                                }
                            });
                }
                styleMarkDialogButton(dialog.getButton(AlertDialog.BUTTON_NEUTRAL));
                styleMarkDialogButton(dialog.getButton(AlertDialog.BUTTON_NEGATIVE));
                styleMarkDialogButton(dialog.getButton(AlertDialog.BUTTON_POSITIVE));
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (sendMark(internal, input.getText().toString(), "today")) {
                            dialog.dismiss();
                        }
                    }
                });
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (sendMark(internal, input.getText().toString(), "list")) {
                            dialog.dismiss();
                        }
                    }
                });
            }
        });
        markDialog = dialog;
        dialog.show();
    }

    /** 记录弹窗：撕痕取标题底与提示顶之间的中点（相对窗口背景坐标，键盘/字体变化时自动重算）。 */
    private void updateMarkDialogTear(View decor, View root, TicketDrawable ticket) {
        if (decor == null || root == null || ticket == null) return;
        int decorHeight = decor.getHeight();
        if (decorHeight <= 0) return;
        View titleView = root.findViewById(R.id.tv_mark_title);
        View hintView = root.findViewById(R.id.hint);
        if (titleView == null || hintView == null) return;
        int[] decorLoc = new int[2];
        int[] titleLoc = new int[2];
        int[] hintLoc = new int[2];
        decor.getLocationInWindow(decorLoc);
        titleView.getLocationInWindow(titleLoc);
        hintView.getLocationInWindow(hintLoc);
        float titleBottom = titleLoc[1] - decorLoc[1] + titleView.getHeight();
        float hintTop = hintLoc[1] - decorLoc[1];
        if (hintTop <= titleBottom) return;
        float tearY = (titleBottom + hintTop) / 2f;
        float fraction = Math.max(0.05f, Math.min(0.9f, tearY / decorHeight));
        ticket.setTearFraction(fraction);
    }

    /** 记录弹窗底部三枚文字按钮：MiSans Bold + 统一字号 / 左右内边距与最小宽度。 */
    private void styleMarkDialogButton(Button button) {
        if (button == null) return;
        button.setAllCaps(false);
        Typeface bold = ResourcesCompat.getFont(requireContext(), R.font.misans_bold);
        if (bold != null) button.setTypeface(bold);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        button.setMinWidth(dp(48));
        button.setMinimumWidth(dp(48));
        int padH = dp(8);
        button.setPadding(padH, button.getPaddingTop(), padH, button.getPaddingBottom());
    }

    /**
     * 确认记录：校验标题非空 → POST /api/today/mark（type / title / place，沿用原请求体）→
     * 成功回调里再 POST /api/timer/pause（随后计时暂停、主按钮变「继续任务」）。
     */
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
        controller.write("POST", "/api/today/mark", body, new AppController.WriteCallback() {
            @Override
            public void onSuccess(AppState state) {
                AppState latest = controller == null ? null : controller.state();
                if (latest != null && latest.timer.isRunning()) {
                    controller.write("POST", "/api/timer/pause", null);
                }
            }
        });
        return true;
    }

    /** 环内状态小字：待开始 / 专注中（休息类运行中显示 休息中）/ 已暂停 */
    private String statusText(TimerState t, String kind) {
        if (t.isRunning()) {
            boolean rest = "shortBreak".equals(kind) || "longBreak".equals(kind);
            return getString(rest ? R.string.timer_ring_status_rest : R.string.timer_ring_status_running);
        }
        if (t.isPaused()) return getString(R.string.timer_ring_status_paused);
        return getString(R.string.timer_ring_status_idle);
    }

    private String kindLabel(String kind) {
        if ("shortBreak".equals(kind)) return getString(R.string.today_kind_short_break);
        if ("longBreak".equals(kind)) return getString(R.string.today_kind_long_break);
        if ("transaction".equals(kind)) return getString(R.string.today_kind_transaction);
        return getString(R.string.today_kind_focus);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void feedback(String message) {
        if (message == null || message.isEmpty()) return;
        Ui.show(getView(), message);
    }
}
