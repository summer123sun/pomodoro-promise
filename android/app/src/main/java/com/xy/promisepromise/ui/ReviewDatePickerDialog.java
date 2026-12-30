package com.xy.promisepromise.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.xy.promisepromise.R;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * 回顾页的日期选择器：项目主题自绘，替代系统 DatePickerDialog。
 *
 * 系统 DatePickerDialog 默认走 Material 蓝白主题，与本项目的暖奶油 + 珊瑚色语言完全冲突，
 * 因此回顾页改用这个自绘选择器：窗口背景透明，卡面是暖奶油纸底圆角卡（带落影），
 * 页面暖色背景从卡外透出来。
 *
 * 结构：顶部月份导航（‹ 2026年12月 ›）→ 星期表头 → 6×7 日期网格 → 取消 / 今天 / 确定。
 * 日期格五种视觉：普通日 / 今天（珊瑚描边）/ 选中日（珊瑚实心圆 + 白字）/ 未来日（置灰且不可选）/ 区间外补空格。
 *
 * 与既有自绘月历（ui/GlassCalendarView）保持一致的两条口径：
 *  - 星期起始为周日（索引 0 = 日）；
 *  - 不能翻到今天之后的月份，且晚于今天的日期不可选。
 *
 * 约束：不落库、不改引擎；选中结果以 LocalDate 回调，取消回调 null。
 */
public class ReviewDatePickerDialog extends Dialog {

    /** 选中回调：date 为选中的日期；取消时为 null。 */
    public interface OnPickedListener {
        void onPicked(LocalDate date);
    }

    /** 日期网格的纯计算（周起始、单元状态、可选性），与 Android 控件无关，可直接单测。 */
    public static final class Grid {

        /** 网格行数（6 行 × 7 列 = 42 格）。 */
        public static final int ROWS = 6;
        /** 网格列数。 */
        public static final int COLS = 7;

        /** 补空格（区间外）。 */
        public static final int CELL_BLANK = 0;
        /** 普通日。 */
        public static final int CELL_NORMAL = 1;
        /** 今天。 */
        public static final int CELL_TODAY = 2;
        /** 选中日。 */
        public static final int CELL_SELECTED = 3;
        /** 未来日（不可选）。 */
        public static final int CELL_FUTURE = 4;

        private Grid() {
        }

        /**
         * 当月 1 号之前的补空格数（周起始 = 周日）。
         * java.time 的 DayOfWeek.getValue()：周一=1 … 周日=7，取模 7 后周日=0、周一=1 … 周六=6。
         */
        public static int leadingBlanks(YearMonth month) {
            if (month == null) return 0;
            return month.atDay(1).getDayOfWeek().getValue() % 7;
        }

        /** 某个日期在网格里的显示状态。 */
        public static int cellState(LocalDate date, LocalDate selected, LocalDate today) {
            if (date == null) return CELL_BLANK;
            if (selected != null && date.equals(selected)) return CELL_SELECTED;
            if (today != null && date.equals(today)) return CELL_TODAY;
            if (today != null && date.isAfter(today)) return CELL_FUTURE;
            return CELL_NORMAL;
        }

        /** 某天是否可选：晚于今天的日期不可选。 */
        public static boolean selectable(LocalDate date, LocalDate today) {
            if (date == null) return false;
            if (today == null) return true;
            return !date.isAfter(today);
        }

        /** 当月 42 格对应的日期（区间外的补空格为 null）。 */
        public static List<LocalDate> monthGrid(YearMonth month) {
            List<LocalDate> out = new ArrayList<LocalDate>(ROWS * COLS);
            if (month == null) {
                while (out.size() < ROWS * COLS) out.add(null);
                return out;
            }
            int blanks = leadingBlanks(month);
            for (int i = 0; i < blanks; i++) out.add(null);
            int length = month.lengthOfMonth();
            for (int day = 1; day <= length; day++) out.add(month.atDay(day));
            while (out.size() < ROWS * COLS) out.add(null);
            return out;
        }
    }

    private final LocalDate today;
    private final OnPickedListener listener;
    /** 当前选中的日期。 */
    private LocalDate selected;
    /** 当前显示的月份。 */
    private YearMonth month;
    /** 已经回调过一次（取消 / 确定只回调一次）。 */
    private boolean notified;

    private TextView monthTitle;
    private TextView prevButton;
    private TextView nextButton;
    private LinearLayout weekdayRow;
    private LinearLayout gridContainer;

    private final int colorInk;
    private final int colorMuted;
    private final int colorMutedInk;
    private final int colorTomatoText;
    private final int colorOnPrimary;
    private final String[] weekdayNames;

    /**
     * 打开日期选择器。
     *
     * @param ctx     上下文
     * @param initial 初始选中的日期（晚于今天时按今天处理）
     * @param today   今天
     * @param l       选中回调；取消时回调 null
     */
    public static void show(Context ctx, LocalDate initial, LocalDate today, OnPickedListener l) {
        if (ctx == null) return;
        new ReviewDatePickerDialog(ctx, initial, today, l).show();
    }

    private ReviewDatePickerDialog(Context ctx, LocalDate initial, LocalDate today, OnPickedListener l) {
        super(ctx);
        this.today = (today == null) ? LocalDate.now() : today;
        this.listener = l;
        LocalDate start = (initial == null) ? this.today : initial;
        if (start.isAfter(this.today)) start = this.today;
        this.selected = start;
        this.month = YearMonth.from(start);
        this.colorInk = ContextCompat.getColor(ctx, R.color.ink);
        this.colorMuted = ContextCompat.getColor(ctx, R.color.muted);
        this.colorMutedInk = ContextCompat.getColor(ctx, R.color.muted_ink);
        this.colorTomatoText = ContextCompat.getColor(ctx, R.color.tomato_text);
        this.colorOnPrimary = ContextCompat.getColor(ctx, R.color.on_primary);
        this.weekdayNames = ctx.getResources().getString(R.string.calendar_weekdays).split(",");
    }

    @Override
    protected void onCreate(android.os.Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.dialog_review_date_picker);
        Window window = getWindow();
        if (window != null) {
            // 窗口背景透明：卡面之外透出页面暖色背景
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setDimAmount(0.32f);
        }
        monthTitle = findViewById(R.id.rp_month_title);
        prevButton = findViewById(R.id.rp_prev);
        nextButton = findViewById(R.id.rp_next);
        weekdayRow = findViewById(R.id.rp_weekdays);
        gridContainer = findViewById(R.id.rp_grid);

        prevButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                shiftMonth(-1);
            }
        });
        nextButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                shiftMonth(1);
            }
        });
        findViewById(R.id.rp_cancel).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                cancel();
            }
        });
        findViewById(R.id.rp_today).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                pickToday();
            }
        });
        findViewById(R.id.rp_confirm).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                confirm();
            }
        });
        buildWeekdayRow();
        rebuild();
    }

    @Override
    public void show() {
        super.show();
        Window window = getWindow();
        if (window != null) {
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.WRAP_CONTENT);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.gravity = Gravity.CENTER;
            window.setAttributes(lp);
        }
    }

    /** 取消：回调 null 并关闭（系统 DatePickerDialog 的 onDateSet 在取消时不会回调，这里显式给 null）。 */
    @Override
    public void cancel() {
        notifyPicked(null);
        super.cancel();
    }

    // ---------------- 月份与网格 ----------------

    /** 切月：与既有自绘月历一致，不能翻到今天之后的月份。 */
    private void shiftMonth(int delta) {
        YearMonth target = month.plusMonths(delta);
        if (delta > 0 && target.isAfter(YearMonth.from(today))) return;
        month = target;
        rebuild();
    }

    /** 「今天」：把选中的日期拉回今天并翻到今天所在的月（不关闭弹窗）。 */
    private void pickToday() {
        selected = today;
        month = YearMonth.from(today);
        rebuild();
    }

    /** 「确定」：回调当前选中的日期并关闭。 */
    private void confirm() {
        notifyPicked(selected);
        dismiss();
    }

    private void notifyPicked(LocalDate date) {
        if (notified) return;
        notified = true;
        if (listener != null) listener.onPicked(date);
    }

    /** 重建表头与网格。 */
    private void rebuild() {
        if (monthTitle != null) {
            monthTitle.setText(getContext().getString(R.string.review_picker_month_fmt,
                    month.getYear(), month.getMonthValue()));
        }
        if (prevButton != null) {
            prevButton.setAlpha(1f);
            prevButton.setEnabled(true);
        }
        if (nextButton != null) {
            // 不能翻到今天之后的月份：越界时置灰并禁用
            boolean forward = !month.plusMonths(1).isAfter(YearMonth.from(today));
            nextButton.setAlpha(forward ? 1f : 0.35f);
            nextButton.setEnabled(forward);
        }
        buildGrid();
    }

    /** 星期表头：周日起始，顺序取自 calendar_weekdays（与自绘月历同一份）。 */
    private void buildWeekdayRow() {
        if (weekdayRow == null) return;
        weekdayRow.removeAllViews();
        for (int i = 0; i < Grid.COLS; i++) {
            TextView label = new TextView(getContext());
            label.setLayoutParams(new LinearLayout.LayoutParams(0, dp(26), 1f));
            label.setGravity(Gravity.CENTER);
            label.setIncludeFontPadding(false);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            label.setTextColor(colorMutedInk);
            label.setText(i < weekdayNames.length ? weekdayNames[i].trim() : "");
            weekdayRow.addView(label);
        }
    }

    /** 日期网格：6 行 × 7 列，区间外补空格。 */
    private void buildGrid() {
        if (gridContainer == null) return;
        gridContainer.removeAllViews();
        List<LocalDate> dates = Grid.monthGrid(month);
        for (int row = 0; row < Grid.ROWS; row++) {
            LinearLayout line = new LinearLayout(getContext());
            line.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            gridContainer.addView(line, lineParams);
            for (int col = 0; col < Grid.COLS; col++) {
                LocalDate date = dates.get(row * Grid.COLS + col);
                View cell = buildCell(date);
                line.addView(cell, new LinearLayout.LayoutParams(0, dp(44), 1f));
            }
        }
    }

    /** 生成一个日期格：补空格 / 普通日 / 今天 / 选中日 / 未来日。 */
    private View buildCell(final LocalDate date) {
        Context ctx = getContext();
        if (date == null) {
            View blank = new View(ctx);
            blank.setContentDescription(null);
            return blank;
        }
        int state = Grid.cellState(date, selected, today);
        TextView cell = new TextView(ctx);
        cell.setGravity(Gravity.CENTER);
        cell.setIncludeFontPadding(false);
        cell.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        cell.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        cell.setText(String.valueOf(date.getDayOfMonth()));
        cell.setContentDescription(describe(date, state));
        switch (state) {
            case Grid.CELL_SELECTED:
                cell.setBackgroundResource(R.drawable.bg_review_date_cell_selected);
                cell.setTextColor(colorOnPrimary);
                break;
            case Grid.CELL_TODAY:
                cell.setBackgroundResource(R.drawable.bg_review_date_cell_today);
                cell.setTextColor(colorTomatoText);
                break;
            case Grid.CELL_FUTURE:
                cell.setBackgroundResource(R.drawable.bg_review_date_cell_future);
                cell.setTextColor(colorMuted);
                cell.setEnabled(false);
                cell.setClickable(false);
                break;
            default:
                cell.setBackgroundResource(R.drawable.bg_review_date_cell);
                cell.setTextColor(colorInk);
                break;
        }
        if (state != Grid.CELL_FUTURE) {
            cell.setClickable(true);
            cell.setFocusable(true);
            cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    if (!Grid.selectable(date, today)) return;
                    selected = date;
                    rebuild();
                }
            });
        }
        return cell;
    }

    /** 日期格的无障碍描述。 */
    private String describe(LocalDate date, int state) {
        int wd = date.getDayOfWeek().getValue() % 7;
        String name = (wd >= 0 && wd < weekdayNames.length) ? weekdayNames[wd].trim() : "";
        String text = getContext().getString(R.string.calendar_day_desc,
                date.getYear(), date.getMonthValue(), date.getDayOfMonth(), name);
        if (state == Grid.CELL_TODAY) {
            text = text + "，" + getContext().getString(R.string.calendar_today);
        }
        if (state == Grid.CELL_FUTURE) {
            text = text + "，" + getContext().getString(R.string.review_picker_future_desc);
        }
        return text;
    }

    private int dp(float value) {
        return Math.round(value * getContext().getResources().getDisplayMetrics().density);
    }
}
