package com.xy.promisepromise.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/**
 * 今日回顾进度矩阵与完成率的单测。
 *
 * 口径来自《番茄工作法图解》的进度表格：早晨画圈＝承诺，晚上画星＝完成，
 * 空圈偏多说明预估偏乐观（该拆小一点）。
 */
public class DailyReviewTest {

    private static CommittedEntry entry(String id, String title, boolean completed, int boxes, int filled) {
        List<Slot> slots = new ArrayList<Slot>();
        for (int i = 0; i < boxes; i++) {
            slots.add(new Slot(SlotKind.BOX, i < filled));
        }
        return new CommittedEntry(id, title, slots, completed,
                new ArrayList<Mark>(), new ArrayList<Mark>(), 0, false, false, null, 0);
    }

    @Test
    public void 未完成的承诺留下空圈() {
        List<CommittedEntry> list = new ArrayList<CommittedEntry>();
        list.add(entry("a", "写方案", false, 3, 1));
        List<DailyReview.Row> rows = DailyReview.rows(list);
        assertEquals(1, rows.size());
        DailyReview.Row row = rows.get(0);
        assertEquals("写方案", row.title);
        assertEquals(3, row.reserved);
        assertEquals(1, row.stars);
        assertEquals(2, row.circles);
    }

    @Test
    public void 已完成的承诺整条按星计() {
        List<CommittedEntry> list = new ArrayList<CommittedEntry>();
        list.add(entry("a", "写方案", true, 3, 1));
        DailyReview.Row row = DailyReview.rows(list).get(0);
        assertEquals(3, row.stars);
        assertEquals(0, row.circles);
        assertFalse("已完成的承诺不算高估", row.overestimated());
    }

    @Test
    public void 空圈偏多的条数标为高估() {
        List<CommittedEntry> list = new ArrayList<CommittedEntry>();
        list.add(entry("a", "空圈多", false, 3, 0));
        list.add(entry("b", "刚刚好", false, 2, 1));
        list.add(entry("c", "已完成", true, 2, 2));
        List<DailyReview.Row> rows = DailyReview.rows(list);
        assertTrue(rows.get(0).overestimated());
        assertFalse(rows.get(1).overestimated());
        assertEquals(1, DailyReview.overestimatedCount(rows));
        assertTrue("空圈总数多于星总数＝整体高估", DailyReview.overallOverestimated(rows));
    }

    @Test
    public void 完成率按承诺条数算() {
        List<CommittedEntry> list = new ArrayList<CommittedEntry>();
        list.add(entry("a", "一", true, 1, 1));
        list.add(entry("b", "二", false, 1, 0));
        list.add(entry("c", "三", true, 1, 1));
        list.add(entry("d", "四", false, 1, 0));
        assertEquals(50, DailyReview.completionRatePercent(list));
        assertEquals(0, DailyReview.completionRatePercent(new ArrayList<CommittedEntry>()));
    }
}
