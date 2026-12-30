package com.xy.promisepromise.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * 回顾页日期选择器的日期网格（周起始、单元状态、可选性）。
 *
 * 口径与既有自绘月历（ui/GlassCalendarView）一致：星期起始为周日；晚于今天的日期不可选。
 */
public class ReviewDatePickerGridTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 30);

    @Test
    public void 星期起始为周日与既有月历一致() {
        YearMonth month = YearMonth.of(2026, 12);
        assertEquals("2026 年 12 月 1 号是周二", DayOfWeek.TUESDAY, month.atDay(1).getDayOfWeek());
        // GlassCalendarView 用 getDayOfWeek().getValue() % 7 定位列：周日=0、周一=1、周二=2
        assertEquals("与既有月历同一套列位", month.atDay(1).getDayOfWeek().getValue() % 7,
                ReviewDatePickerDialog.Grid.leadingBlanks(month));
        assertEquals("周二前面补两格", 2, ReviewDatePickerDialog.Grid.leadingBlanks(month));
    }

    @Test
    public void 月初是周日时不补空格() {
        YearMonth month = YearMonth.of(2026, 11);
        assertEquals("2026 年 11 月 1 号是周日", DayOfWeek.SUNDAY, month.atDay(1).getDayOfWeek());
        assertEquals(0, ReviewDatePickerDialog.Grid.leadingBlanks(month));
    }

    @Test
    public void 网格恒为六行七列且区间外补空格() {
        YearMonth month = YearMonth.of(2026, 12);
        List<LocalDate> grid = ReviewDatePickerDialog.Grid.monthGrid(month);
        assertEquals("42 格", 42, grid.size());
        assertNull("月初前的补空格", grid.get(0));
        assertNull("月初前的补空格", grid.get(1));
        assertEquals("1 号落在第 3 格", LocalDate.of(2026, 12, 1), grid.get(2));
        assertEquals("31 号", LocalDate.of(2026, 12, 31), grid.get(32));
        assertNull("月末后的补空格", grid.get(33));
        assertNull("月末后的补空格", grid.get(41));
    }

    @Test
    public void 普通日今天选中日未来日与补空格五种状态() {
        LocalDate normal = LocalDate.of(2026, 12, 10);
        LocalDate selected = LocalDate.of(2026, 12, 20);
        LocalDate future = LocalDate.of(2026, 12, 31);
        assertEquals("普通日", ReviewDatePickerDialog.Grid.CELL_NORMAL,
                ReviewDatePickerDialog.Grid.cellState(normal, selected, TODAY));
        assertEquals("今天", ReviewDatePickerDialog.Grid.CELL_TODAY,
                ReviewDatePickerDialog.Grid.cellState(TODAY, selected, TODAY));
        assertEquals("选中日", ReviewDatePickerDialog.Grid.CELL_SELECTED,
                ReviewDatePickerDialog.Grid.cellState(selected, selected, TODAY));
        assertEquals("未来日", ReviewDatePickerDialog.Grid.CELL_FUTURE,
                ReviewDatePickerDialog.Grid.cellState(future, selected, TODAY));
        assertEquals("补空格", ReviewDatePickerDialog.Grid.CELL_BLANK,
                ReviewDatePickerDialog.Grid.cellState(null, selected, TODAY));
    }

    @Test
    public void 选中日就是今天时以选中态优先() {
        assertEquals("今天被选中时走选中态", ReviewDatePickerDialog.Grid.CELL_SELECTED,
                ReviewDatePickerDialog.Grid.cellState(TODAY, TODAY, TODAY));
    }

    @Test
    public void 未来日不可选() {
        assertTrue("今天可选", ReviewDatePickerDialog.Grid.selectable(TODAY, TODAY));
        assertTrue("昨天可选", ReviewDatePickerDialog.Grid.selectable(TODAY.minusDays(1), TODAY));
        assertFalse("明天不可选", ReviewDatePickerDialog.Grid.selectable(TODAY.plusDays(1), TODAY));
        assertFalse("空格子不可选", ReviewDatePickerDialog.Grid.selectable(null, TODAY));
    }

    @Test
    public void 网格月份为null时只补空格() {
        List<LocalDate> grid = ReviewDatePickerDialog.Grid.monthGrid(null);
        assertNotNull(grid);
        assertEquals(42, grid.size());
        for (LocalDate date : grid) {
            assertNull(date);
        }
    }
}
