package com.xy.promisepromise.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.model.CommittedEntry;
import com.xy.promisepromise.model.DailyReview;
import com.xy.promisepromise.model.Slot;
import com.xy.promisepromise.model.SlotKind;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 回顾页「今天的承诺」的纯计算口径（对应书里「早晨画圈＝承诺，晚上画星＝实际」）。
 *
 *  - 预估格 = 原始预估方格数（追加预估画上去的圆 / 三角不计入预估）；
 *  - 已消耗格 = 已划掉的格数（上限不超过预估格，与进度矩阵的星一致）；
 *  - 剩余格 = 预估格 - 已消耗格（还留着的空圈，空圈偏多即高估）。
 *
 * 口径落在 model 层：界面只做渲染，算法由 CommittedEntry 与 DailyReview 承担，
 * 这里只固定住这些数字的含义。
 */
public class ReviewPromiseTest {

    /** 造一条承诺：reserved 个预估方格，其中前 used 个已划掉。 */
    private static CommittedEntry entry(String title, boolean completed, int reserved, int used) {
        List<Slot> slots = new ArrayList<Slot>();
        for (int i = 0; i < used; i++) slots.add(new Slot(SlotKind.BOX, true));
        for (int i = used; i < reserved; i++) slots.add(new Slot(SlotKind.BOX, false));
        return new CommittedEntry("a_" + title, title, slots, completed,
                null, null, 0, false, false, null, 0);
    }

    /** 造一条带追加预估（圆 / 三角）的承诺。 */
    private static CommittedEntry entryWithExtra(String title, int boxes, int usedBoxes,
                                                 int circles, int triangles) {
        List<Slot> slots = new ArrayList<Slot>();
        for (int i = 0; i < usedBoxes; i++) slots.add(new Slot(SlotKind.BOX, true));
        for (int i = usedBoxes; i < boxes; i++) slots.add(new Slot(SlotKind.BOX, false));
        for (int i = 0; i < circles; i++) slots.add(new Slot(SlotKind.CIRCLE, true));
        for (int i = 0; i < triangles; i++) slots.add(new Slot(SlotKind.TRIANGLE, true));
        return new CommittedEntry("a_" + title, title, slots, false,
                null, null, 0, false, false, null, 0);
    }

    @Test
    public void 预估格只数原始方格() {
        CommittedEntry e = entryWithExtra("写周报", 2, 1, 1, 1);
        assertEquals("追加预估的圆与三角不计入预估格", 2, e.reservedBoxes());
    }

    @Test
    public void 已消耗格数所有划掉的格() {
        CommittedEntry e = entryWithExtra("写周报", 2, 1, 1, 1);
        assertEquals("含追加预估画上去的格", 3, e.usedSlots());
    }

    @Test
    public void 进度矩阵按星与圈还原预估与消耗() {
        List<CommittedEntry> committed = Arrays.asList(entry("写周报", false, 3, 1));
        List<DailyReview.Row> rows = DailyReview.rows(committed);
        assertEquals(1, rows.size());
        DailyReview.Row row = rows.get(0);
        assertEquals("写周报", row.title);
        assertEquals("预估格", 3, row.reserved);
        assertEquals("已完成的番茄数（星）", 1, row.stars);
        assertEquals("还没消耗的预估格（圈）", 2, row.circles);
    }

    @Test
    public void 已完成的承诺整条按星计不留空圈() {
        List<CommittedEntry> committed = Arrays.asList(entry("写周报", true, 3, 3));
        DailyReview.Row row = DailyReview.rows(committed).get(0);
        assertEquals(3, row.stars);
        assertEquals(0, row.circles);
        assertFalse("已完成不算高估", row.overestimated());
    }

    @Test
    public void 空圈偏多且未完成才算高估() {
        DailyReview.Row over = DailyReview.rows(
                Arrays.asList(entry("写周报", false, 3, 1))).get(0);
        assertTrue("空圈 2 个且未完成 → 高估", over.overestimated());

        DailyReview.Row fine = DailyReview.rows(
                Arrays.asList(entry("写周报", false, 3, 2))).get(0);
        assertFalse("空圈 1 个 → 不算高估", fine.overestimated());
    }

    @Test
    public void 承诺完成率按已完成条数算() {
        List<CommittedEntry> committed = Arrays.asList(
                entry("写周报", true, 2, 2),
                entry("读论文", false, 2, 1));
        assertEquals("完成 1 条 / 共 2 条", 50, DailyReview.completionRatePercent(committed));
        assertEquals("没有承诺时完成率为 0", 0,
                DailyReview.completionRatePercent(new ArrayList<CommittedEntry>()));
    }

    @Test
    public void 高估条数与整体高估按空圈统计() {
        List<CommittedEntry> committed = Arrays.asList(
                entry("写周报", false, 3, 1),
                entry("读论文", false, 2, 2));
        List<DailyReview.Row> rows = DailyReview.rows(committed);
        assertEquals("空圈偏多的条数", 1, DailyReview.overestimatedCount(rows));
        assertFalse("空圈总数 2 不多于星总数 3 → 不算整体高估",
                DailyReview.overallOverestimated(rows));

        List<CommittedEntry> worse = Arrays.asList(entry("写周报", false, 4, 1));
        assertTrue("空圈 3 > 星 1 → 整体高估",
                DailyReview.overallOverestimated(DailyReview.rows(worse)));
    }
}
