package com.xy.promisepromise.ui;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.TypefaceSpan;
import android.view.GestureDetector;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.AppCompatImageButton;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.OnApplyWindowInsetsListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.android.material.button.MaterialButton;
import com.xy.promisepromise.R;
import com.xy.promisepromise.model.ActivityItem;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.CommittedEntry;

import java.time.LocalDate;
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
 * 今日任务清单页（PLAN-13 G1：由原任务详情页重写，保留 Activity 注册与文件名）。
 *
 * 入口：清单页点选中的任务卡 / 空态大加号票根卡进入本页；Intent extra {@link #EXTRA_ACTIVITY_ID} 仅保留兼容，
 * {@link #EXTRA_OPEN_NEW} = true 时进入后自动展开新建任务表单。
 * 数据 = AppState.today.committed（今日承诺任务），行只显示任务名称 + 小号「预估 n 个番茄」，无进度 / 打断 / 操作按钮。
 *  - 单击行仅按压反馈（前景 ripple）；双击（GestureDetector onDoubleTap）原地切换为编辑卡片：
 *    PATCH /api/activities/{id}（保持原 deadline 不变）→ commitTodayIfNeeded；删除走确认弹窗 + DELETE /api/activities/{id}。
 *  - 列表末尾 btn_add「＋ 新建任务」在按钮下方展开新建票根表单：POST /api/activities；日期 = 今天时成功后链式
 *    POST /api/today/commit（已承诺 id + 新 id 去重），未来不提交且不出现在今日清单。
 *  - 同一时间只允许一行处于编辑态；打开新建表单时关闭行编辑，打开行编辑时关闭新建表单。
 */
public class TaskDetailActivity extends AppCompatActivity implements AppController.Listener {

    public static final String EXTRA_ACTIVITY_ID = "activity_id";
    public static final String EXTRA_OPEN_NEW = "open_new";

    private static final String[] WEEKDAYS = { "周一", "周二", "周三", "周四", "周五", "周六", "周日" };

    /** PLAN-14 H2：行错峰 3D 入场（stagger 70ms / 420ms，20dp 上浮 / 0.96 缩放 / rotationX 8°→0） */
    private static final long ROW_ENTER_MS = 420L;
    private static final long ROW_STAGGER_MS = 70L;
    /** PLAN-14 H2：btn_add 周期扫光（首次 1.4s 后每 8.8s 一次，每次 600ms 不常驻） */
    private static final long ADD_SHEEN_FIRST_MS = 1400L;
    private static final long ADD_SHEEN_PERIOD_MS = 8800L;

    /** 列表行：常态票根行 + 原地编辑卡片 */
    private static final class RowBinding {
        String activityId;
        View root;
        View viewArea;
        View editArea;
        TextView titleView;
        TextView estimateView;
        FormHolder form;
    }

    /** 一张票根表单的控件引用（行编辑卡片 / 新建任务表单共用；行编辑不绑定日期控件） */
    private static final class FormHolder {
        EditText etTitle;
        EditText etEstimate;
        MaterialButton btnMinus;
        MaterialButton btnPlus;
        SwitchCompat swUnplanned;
        MaterialButton btnSave;
        MaterialButton btnCancel;
        MaterialButton btnDelete;
        TextView etDeadline;
        MaterialButton btnDateToday;
        MaterialButton btnDateFuture;
        LocalDate futureDate = LocalDate.now().plusDays(1);
        boolean useFuture;
    }

    private AppController controller;

    private View detailRoot;
    private ScrollView detailScroll;
    private PageBackdropDrawable backdrop;
    private AppCompatImageButton btnDetailBack;
    private TextView tvDetailDate;
    private TextView tvDetailHint;
    private LinearLayout detailListContainer;
    /** 空态组合容器（PLAN-14 H2：id 仍为 tv_detail_empty，可见性逻辑不变） */
    private View tvDetailEmpty;
    private View emptyDeco;
    private MaterialButton btnAdd;
    private View newTaskCard;
    private FormHolder newForm;
    private View detailFooterCard;
    private TextView tvDetailFooter;
    private View footerDeco;
    private View topSparkle;
    private View topCloud;

    /** 页尾信息签上次展示值（变化时弹跳；首次不弹） */
    private boolean footerInitialized;
    private boolean footerEmpty;
    private int footerTasks = -1;
    private int footerPomos = -1;

    /** 持续漂浮 / 摇摆动效集合：页面级（顶部装饰 / 页尾插画 / 空态插画）与行级分开管理，防泄漏 */
    private final List<Animator> pageAnimators = new ArrayList<Animator>();
    private final List<Animator> rowAnimators = new ArrayList<Animator>();

    /** 滚动视差：detail_scroll 滚动量传给 PageBackdropDrawable */
    private final ViewTreeObserver.OnScrollChangedListener scrollListener =
            new ViewTreeObserver.OnScrollChangedListener() {
                @Override
                public void onScrollChanged() {
                    if (backdrop != null && detailScroll != null) {
                        backdrop.setScrollOffset(detailScroll.getScrollY());
                    }
                }
            };

    /** btn_add 周期扫光（不常驻；关闭动画不启动） */
    private final Runnable addSheenLoop = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed() || btnAdd == null) return;
            if (!Motion.animationsEnabled(TaskDetailActivity.this)) return;
            Motion.sheen(btnAdd, 28f, 96);
            btnAdd.postDelayed(this, ADD_SHEEN_PERIOD_MS);
        }
    };

    /** 当前处于编辑态的行（activityId）与表单；null = 无行处于编辑态 */
    private String editingRowId;
    private FormHolder editingForm;

    private final Map<String, RowBinding> rows = new LinkedHashMap<String, RowBinding>();
    private boolean newFormOpen;
    /** 最近一次构建行列表时的签名（id | 标题 | 预估；null = 下次 render 强制重建） */
    private String lastSignature;
    /** 行编辑期间状态发生变化 → 退出编辑后补一次列表重建 */
    private boolean pendingRebuild;

    private int color(int res) {
        return ContextCompat.getColor(this, res);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_task_detail);
        controller = AppController.shared();
        if (controller == null) {
            controller = new AppController(getApplicationContext());
        }
        bindViews();
        applyInsets();
        applySystemBarAppearance();
        setupStaticViews();
        AppState s = controller.state();
        if (s == null) {
            controller.refresh();
        } else {
            render(s);
        }
        if (getIntent() != null && getIntent().getBooleanExtra(EXTRA_OPEN_NEW, false)) {
            openNewForm();
        }
    }

    private void bindViews() {
        detailRoot = findViewById(R.id.detail_root);
        detailScroll = findViewById(R.id.detail_scroll);
        btnDetailBack = findViewById(R.id.btn_detail_back);
        tvDetailDate = findViewById(R.id.tv_detail_date);
        tvDetailHint = findViewById(R.id.tv_detail_hint);
        detailListContainer = findViewById(R.id.detail_list_container);
        tvDetailEmpty = findViewById(R.id.tv_detail_empty);
        btnAdd = findViewById(R.id.btn_add);
        newTaskCard = findViewById(R.id.new_task_card);
        newForm = bindForm(newTaskCard, true);
        detailFooterCard = findViewById(R.id.detail_footer_card);
        tvDetailFooter = findViewById(R.id.tv_detail_footer);
        footerDeco = findViewById(R.id.iv_detail_footer_deco);
        topSparkle = findViewById(R.id.deco_detail_top_sparkle);
        topCloud = findViewById(R.id.deco_detail_top_cloud);
        emptyDeco = findViewById(R.id.iv_detail_empty_deco);
    }

    /** 绑定一张票根表单内的控件（withDate = true 时额外绑定日期切换与截止日行）。 */
    private FormHolder bindForm(View container, boolean withDate) {
        FormHolder h = new FormHolder();
        h.etTitle = container.findViewById(R.id.et_title);
        h.etEstimate = container.findViewById(R.id.et_estimate);
        h.btnMinus = container.findViewById(R.id.btn_estimate_minus);
        h.btnPlus = container.findViewById(R.id.btn_estimate_plus);
        h.swUnplanned = container.findViewById(R.id.sw_unplanned);
        h.btnSave = container.findViewById(R.id.btn_detail_save);
        h.btnCancel = container.findViewById(R.id.btn_detail_cancel);
        if (withDate) {
            h.etDeadline = container.findViewById(R.id.et_deadline);
            h.btnDateToday = container.findViewById(R.id.btn_date_today);
            h.btnDateFuture = container.findViewById(R.id.btn_date_future);
        } else {
            h.btnDelete = container.findViewById(R.id.btn_detail_delete);
        }
        return h;
    }

    private void setupStaticViews() {
        updateHeaderDate();
        setupBackdrop();
        applyNewFormPaper(newTaskCard);
        applyFooterPaper(detailFooterCard);
        // 顶部 / 页尾极淡装饰缓慢漂浮（关闭动画静态）
        startAmbientMotion(topSparkle, pageAnimators, 2.6f, 3400L, 5f, 2600L, 0L);
        startAmbientMotion(topCloud, pageAnimators, 3.2f, 4200L, 2.5f, 3300L, 320L);
        startAmbientMotion(footerDeco, pageAnimators, 4f, 4400L, 3f, 3300L, 180L);
        btnDetailBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        btnAdd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleNewForm();
            }
        });
        Motion.pressSquash(btnAdd);
        btnAdd.postDelayed(addSheenLoop, ADD_SHEEN_FIRST_MS);

        newForm.btnMinus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stepEstimate(newForm, -1);
            }
        });
        newForm.btnPlus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stepEstimate(newForm, 1);
            }
        });
        newForm.btnDateToday.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                newForm.useFuture = false;
                refreshDateUi(newForm);
            }
        });
        newForm.btnDateFuture.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                newForm.useFuture = true;
                LocalDate today = LocalDate.now();
                if (newForm.futureDate == null || !newForm.futureDate.isAfter(today)) {
                    newForm.futureDate = today.plusDays(1);
                }
                refreshDateUi(newForm);
            }
        });
        newForm.etDeadline.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickFutureDate(newForm);
            }
        });
        newForm.btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeNewForm();
            }
        });
        newForm.btnSave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                submitNewForm();
            }
        });
        Motion.pressSquash(newForm.btnSave);

        // 顶部轻量提示：轻微淡入（尊重系统动画开关）
        tvDetailHint.post(new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) return;
                Motion.fadeIn(tvDetailHint);
            }
        });
    }

    /** 背景：与清单页同款 PageBackdropDrawable（暖纸渐变 + 色斑呼吸 + 纸纹颗粒 + 底部暗角），滚动传视差。 */
    private void setupBackdrop() {
        backdrop = new PageBackdropDrawable(this);
        detailRoot.setBackground(backdrop);
        if (detailScroll != null) {
            detailScroll.getViewTreeObserver().addOnScrollChangedListener(scrollListener);
            backdrop.setScrollOffset(detailScroll.getScrollY());
        }
    }

    private void applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(detailRoot, new OnApplyWindowInsetsListener() {
            @Override
            public WindowInsetsCompat onApplyWindowInsets(View view, WindowInsetsCompat insets) {
                Insets bars = insets.getInsets(
                        WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                view.setPadding(bars.left, bars.top, bars.right, view.getPaddingBottom());
                return insets;
            }
        });
    }

    private void applySystemBarAppearance() {
        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        WindowInsetsControllerCompat bars =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(!night);
        bars.setAppearanceLightNavigationBars(!night);
    }

    // ---------------- 生命周期 / 状态订阅 ----------------

    @Override
    protected void onStart() {
        super.onStart();
        if (backdrop != null) backdrop.setVisible(true, false);
        controller.addListener(this);
        if (controller.state() == null) {
            controller.refresh();
        } else {
            render(controller.state());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (controller != null) controller.refresh();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (backdrop != null) backdrop.setVisible(false, false);
        if (controller != null) controller.removeListener(this);
    }

    @Override
    protected void onDestroy() {
        if (detailScroll != null) {
            ViewTreeObserver vto = detailScroll.getViewTreeObserver();
            if (vto.isAlive()) vto.removeOnScrollChangedListener(scrollListener);
        }
        if (btnAdd != null) btnAdd.removeCallbacks(addSheenLoop);
        cancelBucket(pageAnimators);
        cancelBucket(rowAnimators);
        backdrop = null;
        super.onDestroy();
    }

    @Override
    public void onChanged() {
        AppState s = controller == null ? null : controller.state();
        if (s != null) render(s);
    }

    @Override
    public void onError(String message) {
        feedback(message);
    }

    @Override
    public void onNotice(String message) {
        feedback(message);
    }

    // ---------------- 今日任务清单渲染 ----------------

    private void updateHeaderDate() {
        if (tvDetailDate == null) return;
        LocalDate today = LocalDate.now();
        String monthDay = String.format(Locale.CHINA, "%d月%d日", today.getMonthValue(), today.getDayOfMonth());
        tvDetailDate.setText(getString(R.string.list_date_fmt,
                monthDay, WEEKDAYS[today.getDayOfWeek().getValue() - 1]));
    }

    /** 按 AppState 刷新列表：签名不变不重建；行编辑期间状态变化 → 退出编辑后补重建。 */
    private void render(AppState s) {
        if (s == null) return;
        updateHeaderDate();
        List<CommittedEntry> committed = s.today.committed;
        updateFooter(s, committed);
        StringBuilder sig = new StringBuilder();
        for (CommittedEntry e : committed) {
            ActivityItem a = findActivity(s, e.activityId);
            sig.append(e.activityId).append('|').append(e.title)
                    .append('|').append(estimateOf(e, a)).append(';');
        }
        String nextSig = sig.toString();
        if (editingRowId != null) {
            if (!nextSig.equals(lastSignature)) pendingRebuild = true;
            return;
        }
        if (nextSig.equals(lastSignature)) {
            updateEmptyState(committed.isEmpty());
            return;
        }
        lastSignature = nextSig;
        pendingRebuild = false;
        rebuildRows(s, committed);
    }

    private void rebuildRows(AppState s, List<CommittedEntry> committed) {
        cancelBucket(rowAnimators);
        detailListContainer.removeAllViews();
        rows.clear();
        editingRowId = null;
        editingForm = null;
        LayoutInflater inflater = LayoutInflater.from(this);
        Typeface numFont = ResourcesCompat.getFont(this, R.font.nunito_bold);
        int index = 0;
        for (CommittedEntry entry : committed) {
            ActivityItem a = findActivity(s, entry.activityId);
            final View root = inflater.inflate(R.layout.item_today_task_row, detailListContainer, false);
            final RowBinding rb = new RowBinding();
            rb.activityId = entry.activityId;
            rb.root = root;
            rb.viewArea = root.findViewById(R.id.task_row_view);
            rb.editArea = root.findViewById(R.id.task_row_edit);
            rb.titleView = root.findViewById(R.id.task_row_title);
            rb.estimateView = root.findViewById(R.id.task_row_estimate);
            rb.form = bindForm(rb.editArea, false);
            TextView noView = root.findViewById(R.id.task_row_no);
            View decoView = root.findViewById(R.id.task_row_deco);

            String title = (entry.title != null && !entry.title.isEmpty())
                    ? entry.title : (a != null ? a.title : "");
            rb.titleView.setText(title);
            rb.estimateView.setText(estimateText(estimateOf(entry, a), numFont));
            if (noView != null) {
                noView.setText(String.format(Locale.US, "NO.%02d", index + 1));
            }

            final TicketDrawable rowBg = applyRowPaper(rb.viewArea);
            applyEditPaper(rb.editArea);

            final String id = entry.activityId;
            final GestureDetector detector = new GestureDetector(this,
                    new GestureDetector.SimpleOnGestureListener() {
                        @Override
                        public boolean onDown(MotionEvent e) {
                            return true;
                        }

                        @Override
                        public boolean onDoubleTap(MotionEvent e) {
                            openEdit(id);
                            return true;
                        }
                    });
            rb.viewArea.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    detector.onTouchEvent(event);
                    // 返回 false：让 View 自己处理点击（保留前景 ripple 按压反馈），不触发单击编辑
                    return false;
                }
            });
            bindEditListeners(rb);

            detailListContainer.addView(root);
            // 撕口虚线落在任务名称与「预估 n 个番茄」之间（布局完成后按实际位置计算）
            rb.viewArea.post(new Runnable() {
                @Override
                public void run() {
                    int h = rb.viewArea.getHeight();
                    if (h <= 0) return;
                    // 深度模式纸面内边距：左右 / 顶 3dp、底 8dp（与 TicketDrawable 深度模式一致）
                    int padTop = dp(3);
                    int padBottom = dp(8);
                    float usable = h - padTop - padBottom;
                    if (usable <= 0f) return;
                    View estParent = (View) rb.estimateView.getParent();
                    float tearY = rb.estimateView.getTop()
                            + (estParent != null ? estParent.getTop() : 0) - dp(5);
                    rowBg.setTearFraction(Math.max(0.2f, Math.min(0.85f, (tearY - padTop) / usable)));
                }
            });
            // 错峰 3D 上浮入场（20dp / 0.96 / rotationX 8°→0 / 420ms，stagger 70ms；尊重动画开关）
            Motion.enterUp3D(root, index * ROW_STAGGER_MS, 20f, 0.96f, 8f, ROW_ENTER_MS);
            // 行装饰：极淡小装饰轻漂浮 / 摇摆，票根号轻微呼吸（关闭动画静态）
            startAmbientMotion(decoView, rowAnimators, 2.4f, 2600L + (index % 3) * 220L,
                    5f, 2200L + (index % 2) * 300L, (index % 4) * 160L);
            startAlphaBreathe(noView, rowAnimators, 0.55f, 0.85f,
                    2700L + (index % 3) * 300L, (index % 4) * 120L);
            rows.put(entry.activityId, rb);
            index++;
        }
        updateEmptyState(committed.isEmpty());
    }

    private void updateEmptyState(boolean empty) {
        if (tvDetailEmpty != null) {
            boolean wasVisible = tvDetailEmpty.getVisibility() == View.VISIBLE;
            tvDetailEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
            if (empty) {
                if (!wasVisible) {
                    Motion.enterUp3D(tvDetailEmpty, 0L, 14f, 0.96f, 6f, 380L);
                }
                if (!(emptyDeco != null && emptyDeco.getTag(R.id.task_deco) instanceof Animator)) {
                    startAmbientMotion(emptyDeco, pageAnimators, 4f, 3200L, 3.5f, 2400L, 0L);
                }
            } else {
                cancelAmbientMotion(emptyDeco, pageAnimators);
            }
        }
        if (btnAdd != null) {
            btnAdd.setVisibility(View.VISIBLE);
        }
    }

    private TicketDrawable applyRowPaper(View view) {
        TicketDrawable bg = new TicketDrawable(this);
        bg.setPaperColor(color(R.color.card));
        bg.setEdgeColor(color(R.color.line));
        bg.setDashColor(color(R.color.line_strong));
        bg.setTearFraction(0.55f);
        bg.setTearRadiusDp(8f);
        bg.setDashInsetDp(12f);
        bg.setShadowEnabled(true);
        bg.setHighlightEnabled(true);
        // PLAN-14 §2：与清单页任务卡一致的深度纸面（双层投影 / 纸面渐变 / 顶部高光 / 底边纸厚线）
        bg.setDepthEnabled(true);
        bg.setLift(6f);
        view.setBackground(bg);
        return bg;
    }

    private void applyEditPaper(View card) {
        TicketDrawable bg = new TicketDrawable(this);
        bg.setPaperColor(color(R.color.card));
        bg.setEdgeColor(color(R.color.line));
        bg.setDashColor(color(R.color.line_strong));
        bg.setNotchesEnabled(false);
        bg.setShadowEnabled(true);
        bg.setHighlightEnabled(true);
        bg.setDepthEnabled(true);
        bg.setLift(6f);
        card.setBackground(bg);
    }

    private void applyNewFormPaper(View card) {
        TicketDrawable bg = new TicketDrawable(this);
        bg.setPaperColor(color(R.color.card));
        bg.setEdgeColor(color(R.color.line));
        bg.setDashColor(color(R.color.line_strong));
        bg.setTearFraction(0.12f);
        bg.setTearRadiusDp(8f);
        bg.setDashInsetDp(12f);
        bg.setShadowEnabled(true);
        bg.setHighlightEnabled(true);
        bg.setDepthEnabled(true);
        bg.setLift(6f);
        card.setBackground(bg);
    }

    /** 页尾信息签：轻票根纸面（深度模式，lift 4.5dp）。 */
    private void applyFooterPaper(View card) {
        if (card == null) return;
        TicketDrawable bg = new TicketDrawable(this);
        bg.setPaperColor(color(R.color.card));
        bg.setEdgeColor(color(R.color.line));
        bg.setDashColor(color(R.color.line_strong));
        bg.setNotchesEnabled(false);
        bg.setShadowEnabled(true);
        bg.setHighlightEnabled(true);
        bg.setDepthEnabled(true);
        bg.setLift(4.5f);
        card.setBackground(bg);
    }

    private int estimateOf(CommittedEntry entry, ActivityItem a) {
        if (a != null && a.estimate > 0) return a.estimate;
        if (entry != null) return Math.max(1, entry.reservedBoxes());
        return 1;
    }

    /** 「预估 n 个番茄」：中文 MiSans，数字段替换为 Nunito Bold。 */
    private CharSequence estimateText(int n, Typeface numFont) {
        return withNunitoDigits(getString(R.string.detail_estimate_fmt, n), numFont);
    }

    /** 中文 MiSans，数字段替换为 Nunito Bold（row 预估 / 页尾信息签共用）。 */
    private CharSequence withNunitoDigits(String raw, Typeface numFont) {
        SpannableStringBuilder sb = new SpannableStringBuilder(raw);
        if (raw == null || numFont == null) return sb;
        int start = -1;
        for (int i = 0; i <= raw.length(); i++) {
            boolean digit = i < raw.length() && Character.isDigit(raw.charAt(i));
            if (digit && start < 0) start = i;
            if (!digit && start >= 0) {
                sb.setSpan(new TypefaceSpan(numFont), start, i, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                start = -1;
            }
        }
        return sb;
    }

    private void bindEditListeners(final RowBinding rb) {
        rb.form.btnMinus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stepEstimate(rb.form, -1);
            }
        });
        rb.form.btnPlus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stepEstimate(rb.form, 1);
            }
        });
        rb.form.btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cancelEdit();
            }
        });
        rb.form.btnSave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveEdit();
            }
        });
        rb.form.btnDelete.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmDelete(rb.activityId);
            }
        });
        Motion.pressSquash(rb.form.btnSave);
    }

    // ---------------- 行内编辑 ----------------

    /** 双击行：原地切换为编辑卡片（先关闭其他行的编辑态与新建表单）。 */
    private void openEdit(String id) {
        RowBinding rb = rows.get(id);
        AppState s = controller == null ? null : controller.state();
        if (rb == null || s == null) return;
        ActivityItem a = findActivity(s, id);
        if (a == null) return;
        exitEditState();
        closeNewFormState();
        rb.form.etTitle.setText(a.title);
        int estimate = Math.max(1, Math.min(99, a.estimate));
        rb.form.etEstimate.setText(String.valueOf(estimate));
        rb.form.etEstimate.setSelection(rb.form.etEstimate.getText().length());
        rb.form.swUnplanned.setChecked(a.unplanned);
        rb.viewArea.setVisibility(View.GONE);
        rb.editArea.setVisibility(View.VISIBLE);
        editingRowId = id;
        editingForm = rb.form;
        resetView3D(rb.editArea);
        enterEdit3D(rb.editArea);
        scrollToRow(rb);
    }

    /** 收起当前行编辑态（不改数据）。 */
    private void exitEditState() {
        if (editingRowId == null) return;
        RowBinding prev = rows.get(editingRowId);
        if (prev != null) {
            prev.editArea.animate().cancel();
            resetView3D(prev.editArea);
            prev.editArea.setVisibility(View.GONE);
            prev.viewArea.setVisibility(View.VISIBLE);
            playRowRebound(prev);
        }
        editingRowId = null;
        editingForm = null;
    }

    private void cancelEdit() {
        exitEditState();
        flushPendingRebuild();
    }

    /** 行编辑态保存：PATCH /api/activities/{id}（deadline 保持原值），成功后退出编辑并刷新列表。 */
    private void saveEdit() {
        final String id = editingRowId;
        final FormHolder f = editingForm;
        if (id == null || f == null || controller == null) return;
        final String title = f.etTitle.getText().toString().trim();
        if (title.isEmpty()) {
            feedback(getString(R.string.dialog_activity_title_required));
            return;
        }
        int estimate;
        try {
            estimate = Integer.parseInt(f.etEstimate.getText().toString().trim());
        } catch (NumberFormatException e) {
            estimate = 0;
        }
        if (estimate < 1 || estimate > 99) {
            feedback(getString(R.string.detail_estimate_invalid));
            return;
        }
        AppState s = controller.state();
        final ActivityItem existing = findActivity(s, id);
        if (existing == null) {
            exitEditState();
            flushPendingRebuild();
            return;
        }
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("title", title);
        body.put("estimate", estimate);
        // 已有任务编辑不提供日期切换：原样回传原 deadline（null 也保持 null）
        body.put("deadline", existing.deadline);
        body.put("unplanned", f.swUnplanned.isChecked());
        controller.write("PATCH", "/api/activities/" + id, body, new AppController.WriteCallback() {
            @Override
            public void onSuccess(AppState state) {
                commitTodayIfNeeded(id, state);
                editingRowId = null;
                editingForm = null;
                pendingRebuild = false;
                lastSignature = null;
                render(state != null ? state : (controller == null ? null : controller.state()));
            }
        });
    }

    /** 编辑态内「删除任务」：确认弹窗 → DELETE /api/activities/{id} → 刷新列表。 */
    private void confirmDelete(final String id) {
        AppState s = controller == null ? null : controller.state();
        ActivityItem a = findActivity(s, id);
        final String title = a != null ? a.title
                : (editingForm != null ? editingForm.etTitle.getText().toString().trim() : "");
        new AlertDialog.Builder(this)
                .setTitle(R.string.list_delete_title)
                .setMessage(getString(R.string.list_delete_message, title))
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.list_delete_confirm, (dialog, which) -> {
                    if (controller == null) return;
                    controller.write("DELETE", "/api/activities/" + id, null,
                            new AppController.WriteCallback() {
                                @Override
                                public void onSuccess(AppState state) {
                                    feedback(getString(R.string.list_deleted, title));
                                    editingRowId = null;
                                    editingForm = null;
                                    pendingRebuild = false;
                                    lastSignature = null;
                                    render(state != null ? state : (controller == null ? null : controller.state()));
                                }
                            });
                })
                .show();
    }

    private void scrollToRow(final RowBinding rb) {
        detailScroll.post(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || detailScroll == null) return;
                int y = rb.root.getTop();
                View parent = (View) rb.root.getParent();
                if (parent != null) y += parent.getTop();
                detailScroll.smoothScrollTo(0, Math.max(0, y - dp(8)));
            }
        });
    }

    // ---------------- 新建任务表单（列表末尾 btn_add 下方展开） ----------------

    private void toggleNewForm() {
        if (newFormOpen) {
            closeNewForm();
        } else {
            openNewForm();
        }
    }

    private void openNewForm() {
        if (newFormOpen) return;
        exitEditState();
        resetNewForm();
        newFormOpen = true;
        newTaskCard.setVisibility(View.VISIBLE);
        enterNewFormCard();
        detailScroll.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || detailScroll == null || newTaskCard == null || !newFormOpen) return;
                detailScroll.smoothScrollTo(0, Math.max(0, newTaskCard.getTop() - dp(8)));
            }
        }, 80L);
    }

    private void closeNewForm() {
        closeNewFormState();
        flushPendingRebuild();
    }

    /** 收起新建表单（不改数据、复位输入）。 */
    private void closeNewFormState() {
        if (!newFormOpen) return;
        newFormOpen = false;
        resetNewForm();
        collapseNewFormCard();
    }

    private void resetNewForm() {
        if (newForm == null) return;
        newForm.etTitle.setText("");
        newForm.etEstimate.setText("1");
        newForm.swUnplanned.setChecked(false);
        newForm.useFuture = false;
        newForm.futureDate = LocalDate.now().plusDays(1);
        refreshDateUi(newForm);
    }

    /** 行编辑 / 新建表单都收起后，若编辑期间状态有变化则补一次列表重建。 */
    private void flushPendingRebuild() {
        if (editingRowId != null || newFormOpen || !pendingRebuild) return;
        pendingRebuild = false;
        lastSignature = null;
        AppState s = controller == null ? null : controller.state();
        if (s != null) render(s);
    }

    private void refreshDateUi(FormHolder f) {
        if (f == null || f.btnDateToday == null || f.btnDateFuture == null) return;
        boolean future = f.useFuture;
        styleDateToggle(f.btnDateToday, !future);
        styleDateToggle(f.btnDateFuture, future);
        if (f.etDeadline != null) {
            f.etDeadline.setVisibility(future ? View.VISIBLE : View.GONE);
            if (future && f.futureDate != null) {
                f.etDeadline.setText(dialogDateText(f.futureDate));
            }
        }
    }

    /** 未来日期选择：DatePickerDialog，minDate = 明天，ISO yyyy-MM-dd。 */
    private void pickFutureDate(final FormHolder f) {
        final LocalDate today = LocalDate.now();
        LocalDate base = (f.futureDate != null && f.futureDate.isAfter(today)) ? f.futureDate : today.plusDays(1);
        DatePickerDialog picker = new DatePickerDialog(this, new DatePickerDialog.OnDateSetListener() {
            @Override
            public void onDateSet(android.widget.DatePicker datePicker, int year, int month, int dayOfMonth) {
                LocalDate picked = LocalDate.of(year, month + 1, dayOfMonth);
                LocalDate min = LocalDate.now().plusDays(1);
                if (picked.isBefore(min)) picked = min;
                f.futureDate = picked;
                f.useFuture = true;
                refreshDateUi(f);
            }
        }, base.getYear(), base.getMonthValue() - 1, base.getDayOfMonth());
        Calendar minCal = Calendar.getInstance();
        LocalDate min = LocalDate.now().plusDays(1);
        minCal.set(min.getYear(), min.getMonthValue() - 1, min.getDayOfMonth(), 0, 0, 0);
        minCal.set(Calendar.MILLISECOND, 0);
        picker.getDatePicker().setMinDate(minCal.getTimeInMillis());
        picker.show();
    }

    private void stepEstimate(FormHolder f, int delta) {
        if (f == null || f.etEstimate == null) return;
        int current;
        try {
            current = Integer.parseInt(f.etEstimate.getText().toString().trim());
        } catch (NumberFormatException e) {
            current = delta > 0 ? 0 : 2;
        }
        int next = Math.max(1, Math.min(99, current + delta));
        f.etEstimate.setText(String.valueOf(next));
        f.etEstimate.setSelection(f.etEstimate.getText().length());
    }

    /** 新建任务：POST /api/activities；日期 = 今天时成功后链式 commit（已承诺 id + 新 id 去重），未来不提交。 */
    private void submitNewForm() {
        if (controller == null || newForm == null) return;
        final String title = newForm.etTitle.getText().toString().trim();
        if (title.isEmpty()) {
            feedback(getString(R.string.dialog_activity_title_required));
            return;
        }
        int estimate;
        try {
            estimate = Integer.parseInt(newForm.etEstimate.getText().toString().trim());
        } catch (NumberFormatException e) {
            estimate = 0;
        }
        if (estimate < 1 || estimate > 99) {
            feedback(getString(R.string.detail_estimate_invalid));
            return;
        }
        LocalDate todayNow = LocalDate.now();
        final boolean commitToday = !newForm.useFuture;
        final String deadlineIso;
        if (commitToday) {
            deadlineIso = todayNow.toString();
        } else {
            LocalDate d = newForm.futureDate;
            if (d == null || !d.isAfter(todayNow)) d = todayNow.plusDays(1);
            deadlineIso = d.toString();
        }
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("title", title);
        body.put("estimate", estimate);
        body.put("deadline", deadlineIso);
        body.put("unplanned", newForm.swUnplanned.isChecked());

        final Set<String> beforeIds = new LinkedHashSet<String>();
        AppState before = controller.state();
        if (before != null) {
            for (ActivityItem a : before.activityList) beforeIds.add(a.id);
        }
        controller.write("POST", "/api/activities", body, new AppController.WriteCallback() {
            @Override
            public void onSuccess(AppState state) {
                if (commitToday && state != null) {
                    String newId = null;
                    for (ActivityItem a : state.activityList) {
                        if (!beforeIds.contains(a.id)) newId = a.id;
                    }
                    if (newId != null) commitTodayIfNeeded(newId, state);
                }
                newFormOpen = false;
                hideNewFormCardImmediately();
                resetNewForm();
                pendingRebuild = false;
                lastSignature = null;
                render(state != null ? state : (controller == null ? null : controller.state()));
            }
        });
    }

    /** 今日承诺：当前已承诺 id 列表 + 该活动 id 合并去重后 POST /api/today/commit（已在其中则不重复提交）。 */
    private void commitTodayIfNeeded(String id, AppState state) {
        if (controller == null || id == null || state == null) return;
        List<String> ids = new ArrayList<String>();
        boolean already = false;
        for (CommittedEntry e : state.today.committed) {
            if (!ids.contains(e.activityId)) ids.add(e.activityId);
            if (id.equals(e.activityId)) already = true;
        }
        if (already) return;
        ids.add(id);
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("activityIds", ids);
        controller.write("POST", "/api/today/commit", body);
    }

    // ---------------- 背景 / 页尾 / 行与表单动效（PLAN-14 H2） ----------------

    /** 页尾信息签：今日共 n 个任务 · 预计 m 个番茄（MiSans + Nunito 数字）；数值变化轻弹跳，空清单显示温和文案。 */
    private void updateFooter(AppState s, List<CommittedEntry> committed) {
        if (tvDetailFooter == null) return;
        int tasks = committed == null ? 0 : committed.size();
        int pomos = 0;
        if (committed != null) {
            for (CommittedEntry e : committed) {
                pomos += estimateOf(e, findActivity(s, e.activityId));
            }
        }
        boolean empty = tasks == 0;
        if (footerInitialized && footerEmpty == empty && footerTasks == tasks && footerPomos == pomos) {
            return;
        }
        boolean animate = footerInitialized && Motion.animationsEnabled(this);
        footerInitialized = true;
        footerEmpty = empty;
        footerTasks = tasks;
        footerPomos = pomos;
        if (empty) {
            tvDetailFooter.setText(R.string.detail_footer_empty);
        } else {
            Typeface numFont = ResourcesCompat.getFont(this, R.font.nunito_bold);
            tvDetailFooter.setText(withNunitoDigits(getString(R.string.detail_footer_fmt, tasks, pomos), numFont));
        }
        if (animate) bounceFooter();
    }

    /** 页尾数值变化：轻弹跳 1 → 1.07 → 1（尊重动画开关）。 */
    private void bounceFooter() {
        final View v = tvDetailFooter;
        if (v == null) return;
        v.animate().cancel();
        v.setScaleX(1f);
        v.setScaleY(1f);
        v.animate().scaleX(1.07f).scaleY(1.07f)
                .setDuration(110L)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        v.animate().scaleX(1f).scaleY(1f)
                                .setDuration(340L)
                                .setInterpolator(Motion.springInterpolator())
                                .withEndAction(new Runnable() {
                                    @Override
                                    public void run() {
                                        v.setScaleX(1f);
                                        v.setScaleY(1f);
                                    }
                                }).start();
                    }
                }).start();
    }

    private static void resetView3D(View v) {
        if (v == null) return;
        v.setAlpha(1f);
        v.setTranslationY(0f);
        v.setScaleX(1f);
        v.setScaleY(1f);
        v.setRotationX(0f);
    }

    /** 双击编辑：编辑卡 0.96 → 1 弹性放大 + 淡入 + rotationX 6°→0 + 10dp 上浮（340ms spring；关闭动画归位）。 */
    private void enterEdit3D(final View v) {
        if (v == null) return;
        if (!Motion.animationsEnabled(this)) {
            resetView3D(v);
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        v.setCameraDistance(8000f * density);
        v.setAlpha(0f);
        v.setTranslationY(10f * density);
        v.setScaleX(0.96f);
        v.setScaleY(0.96f);
        v.setRotationX(6f);
        v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).rotationX(0f)
                .setDuration(340L)
                .setInterpolator(Motion.springInterpolator())
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        v.setRotationX(0f);
                    }
                }).start();
    }

    /** 退出编辑切回行：行轻微回弹 scale 1 → 1.02 → 1（尊重动画开关）。 */
    private void playRowRebound(final RowBinding rb) {
        if (rb == null || rb.viewArea == null) return;
        final View v = rb.viewArea;
        v.animate().cancel();
        v.setScaleX(1f);
        v.setScaleY(1f);
        if (!Motion.animationsEnabled(this)) return;
        float density = getResources().getDisplayMetrics().density;
        v.setCameraDistance(8000f * density);
        v.animate().scaleX(1.02f).scaleY(1.02f)
                .setDuration(120L)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        v.animate().scaleX(1f).scaleY(1f)
                                .setDuration(300L)
                                .setInterpolator(Motion.springInterpolator())
                                .withEndAction(new Runnable() {
                                    @Override
                                    public void run() {
                                        v.setScaleX(1f);
                                        v.setScaleY(1f);
                                        v.setRotationX(0f);
                                    }
                                }).start();
                    }
                }).start();
    }

    /** 新建表单展开：弹性翻入 rotationX 6°→0 + 16dp 上浮 + 0.97 缩放 + 淡入（360ms spring；关闭动画归位）。 */
    private void enterNewFormCard() {
        final View card = newTaskCard;
        if (card == null) return;
        card.animate().cancel();
        if (!Motion.animationsEnabled(this)) {
            resetView3D(card);
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        card.setCameraDistance(8000f * density);
        card.setAlpha(0f);
        card.setTranslationY(16f * density);
        card.setScaleX(0.97f);
        card.setScaleY(0.97f);
        card.setRotationX(6f);
        card.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).rotationX(0f)
                .setDuration(360L)
                .setInterpolator(Motion.springInterpolator())
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        card.setRotationX(0f);
                        if (newFormOpen) resetView3D(card);
                    }
                }).start();
    }

    /** 新建表单收起：反向轻翻淡出 200ms 后 GONE 并归位；关闭动画时立即归位隐藏。 */
    private void collapseNewFormCard() {
        final View card = newTaskCard;
        if (card == null) return;
        card.animate().cancel();
        if (!Motion.animationsEnabled(this)) {
            resetView3D(card);
            card.setVisibility(View.GONE);
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        card.setCameraDistance(8000f * density);
        card.animate().alpha(0f).translationY(10f * density).rotationX(-4f).scaleX(0.98f).scaleY(0.98f)
                .setDuration(200L)
                .setInterpolator(new AccelerateInterpolator())
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (!newFormOpen) {
                            card.setVisibility(View.GONE);
                            resetView3D(card);
                        }
                    }
                }).start();
    }

    /** 新建成功后立即隐藏表单并归位（列表随后错峰重建入场）。 */
    private void hideNewFormCardImmediately() {
        if (newTaskCard == null) return;
        newTaskCard.animate().cancel();
        resetView3D(newTaskCard);
        newTaskCard.setVisibility(View.GONE);
    }

    /** 持续漂浮 + 轻摇摆（translationY / rotation 往返）；关闭动画静态；view detach 时自动取消。 */
    private void startAmbientMotion(final View view, final List<Animator> bucket,
                                    float floatDp, long floatMs, float swayDeg, long swayMs, long delayMs) {
        if (view == null) return;
        Object old = view.getTag(R.id.task_deco);
        if (old instanceof Animator) {
            ((Animator) old).cancel();
            bucket.remove(old);
        }
        view.setTag(R.id.task_deco, null);
        if (!Motion.animationsEnabled(this)) {
            view.setTranslationY(0f);
            view.setRotation(0f);
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        AccelerateDecelerateInterpolator ease = new AccelerateDecelerateInterpolator();
        ObjectAnimator floatAnim = ObjectAnimator.ofFloat(view, "translationY", 0f, -floatDp * density);
        floatAnim.setDuration(floatMs);
        floatAnim.setRepeatCount(ValueAnimator.INFINITE);
        floatAnim.setRepeatMode(ValueAnimator.REVERSE);
        floatAnim.setInterpolator(ease);
        floatAnim.setStartDelay(Math.max(0L, delayMs));
        ObjectAnimator swayAnim = ObjectAnimator.ofFloat(view, "rotation", -swayDeg, swayDeg);
        swayAnim.setDuration(swayMs);
        swayAnim.setRepeatCount(ValueAnimator.INFINITE);
        swayAnim.setRepeatMode(ValueAnimator.REVERSE);
        swayAnim.setInterpolator(ease);
        swayAnim.setStartDelay(Math.max(0L, delayMs) + 120L);
        final AnimatorSet set = new AnimatorSet();
        set.playTogether(floatAnim, swayAnim);
        view.setTag(R.id.task_deco, set);
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                set.cancel();
                bucket.remove(set);
            }
        });
        bucket.add(set);
        set.start();
    }

    /** 票根号轻呼吸（alpha min↔max）；关闭动画时落到 maxAlpha 静态；view detach 时自动取消。 */
    private void startAlphaBreathe(final View view, final List<Animator> bucket,
                                   float minAlpha, float maxAlpha, long durationMs, long delayMs) {
        if (view == null) return;
        Object old = view.getTag(R.id.task_deco);
        if (old instanceof Animator) {
            ((Animator) old).cancel();
            bucket.remove(old);
        }
        view.setTag(R.id.task_deco, null);
        if (!Motion.animationsEnabled(this)) {
            view.setAlpha(maxAlpha);
            return;
        }
        final ObjectAnimator anim = ObjectAnimator.ofFloat(view, "alpha", minAlpha, maxAlpha);
        anim.setDuration(durationMs);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setRepeatMode(ValueAnimator.REVERSE);
        anim.setInterpolator(new AccelerateDecelerateInterpolator());
        anim.setStartDelay(Math.max(0L, delayMs));
        view.setTag(R.id.task_deco, anim);
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                anim.cancel();
                bucket.remove(anim);
            }
        });
        bucket.add(anim);
        anim.start();
    }

    private void cancelAmbientMotion(View view, List<Animator> bucket) {
        if (view == null) return;
        Object tag = view.getTag(R.id.task_deco);
        if (tag instanceof Animator) {
            ((Animator) tag).cancel();
            bucket.remove(tag);
            view.setTag(R.id.task_deco, null);
        }
        view.setTranslationY(0f);
        view.setRotation(0f);
    }

    private void cancelBucket(List<Animator> bucket) {
        if (bucket == null) return;
        List<Animator> copy = new ArrayList<Animator>(bucket);
        for (Animator a : copy) {
            if (a != null) a.cancel();
        }
        bucket.clear();
    }

    // ---------------- 工具 ----------------

    private ActivityItem findActivity(AppState s, String id) {
        if (s == null || id == null) return null;
        for (ActivityItem a : s.activityList) {
            if (id.equals(a.id)) return a;
        }
        return null;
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

    /** 未来日期显示：友好文案 · ISO（如「明天 · 2026-12-28」）。 */
    private String dialogDateText(LocalDate d) {
        if (d == null) return "";
        String friendly = friendlyDate(d);
        String iso = d.toString();
        return friendly.equals(iso) ? iso : friendly + " · " + iso;
    }

    private void styleDateToggle(MaterialButton button, boolean active) {
        if (button == null) return;
        Typeface font = ResourcesCompat.getFont(this,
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

    private void feedback(String message) {
        if (message == null || message.isEmpty()) return;
        Ui.show(detailRoot, message);
    }
}
