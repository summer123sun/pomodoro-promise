package com.xy.promisepromise.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.model.CommittedEntry;
import com.xy.promisepromise.model.RecordRow;
import com.xy.promisepromise.model.Slot;
import com.xy.promisepromise.model.SlotKind;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一天的循环进度判定（计划 → 跟踪 → 记录 → 处理 → 可视化）。
 *
 * 口径：计划 = 那天有承诺；跟踪 = 那天跑过番茄；记录 / 处理 / 可视化 = 记录行里既有的三个阶段。
 * 只读展示，不落库，也不新增任何持久化阶段。
 */
public class ReviewDayLoopTest {

    /** 造一条承诺（reserved 个预估格，used 个已消耗）。 */
    private static CommittedEntry entry(String title, boolean completed, int reserved, int used) {
        List<Slot> slots = new ArrayList<Slot>();
        for (int i = 0; i < used; i++) slots.add(new Slot(SlotKind.BOX, true));
        for (int i = used; i < reserved; i++) slots.add(new Slot(SlotKind.BOX, false));
        return new CommittedEntry("a_" + title, title, slots, completed,
                null, null, 0, false, false, null, 0);
    }

    /** 造一条记录行（stages 里点亮的阶段）。 */
    private static RecordRow row(int pomodoros, int estimateError, int reestimates, String... stages) {
        Map<String, Boolean> map = new LinkedHashMap<String, Boolean>();
        for (String stage : stages) map.put(stage, Boolean.TRUE);
        return new RecordRow("2026-12-30", pomodoros, estimateError, reestimates, false, map);
    }

    @Test
    public void 有承诺即算已计划() {
        List<CommittedEntry> committed = Arrays.asList(entry("写周报", false, 2, 1));
        ReviewFragment.DayLoop.State state =
                ReviewFragment.DayLoop.compute(committed, 3, row(3, 0, 0));
        assertTrue("当天有承诺 → 已计划", state.done(ReviewFragment.DayLoop.STEP_PLAN));
        assertEquals("承诺条数", 1, state.committedCount);
        assertEquals("承诺完成条数", 0, state.completedCount);
        assertEquals("五步里走完几步", 2, state.doneCount);
    }

    @Test
    public void 没有承诺即未计划() {
        ReviewFragment.DayLoop.State state =
                ReviewFragment.DayLoop.compute(new ArrayList<CommittedEntry>(), 0, null);
        assertFalse("当天没有承诺 → 未计划", state.done(ReviewFragment.DayLoop.STEP_PLAN));
        assertEquals("承诺条数", 0, state.committedCount);
        assertEquals("什么都没做 → 五步都没走", 0, state.doneCount);
    }

    @Test
    public void 承诺列表为null时也按未计划处理() {
        ReviewFragment.DayLoop.State state = ReviewFragment.DayLoop.compute(null, 0, null);
        assertFalse(state.done(ReviewFragment.DayLoop.STEP_PLAN));
        assertEquals(0, state.committedCount);
    }

    @Test
    public void 跑过番茄即算已跟踪() {
        ReviewFragment.DayLoop.State state =
                ReviewFragment.DayLoop.compute(null, 4, row(4, 0, 0));
        assertTrue("跑过番茄 → 已跟踪", state.done(ReviewFragment.DayLoop.STEP_TRACKED));
        assertEquals("番茄数", 4, state.pomodoros);
        assertFalse("没点亮阶段 → 未记录", state.done(ReviewFragment.DayLoop.STEP_RECORDED));
    }

    @Test
    public void 没跑过番茄即未跟踪() {
        ReviewFragment.DayLoop.State state =
                ReviewFragment.DayLoop.compute(null, 0, row(0, 0, 0));
        assertFalse(state.done(ReviewFragment.DayLoop.STEP_TRACKED));
    }

    @Test
    public void 三个既有阶段各自映射到对应步骤() {
        ReviewFragment.DayLoop.State state = ReviewFragment.DayLoop.compute(null, 1,
                row(1, 0, 0, "recorded", "processed"));
        assertTrue(state.done(ReviewFragment.DayLoop.STEP_RECORDED));
        assertTrue(state.done(ReviewFragment.DayLoop.STEP_PROCESSED));
        assertFalse(state.done(ReviewFragment.DayLoop.STEP_VISUALIZED));
        assertEquals("没有承诺时走了跟踪 / 记录 / 处理 三步", 3, state.doneCount);
    }

    @Test
    public void 五步全走完时计数为五() {
        List<CommittedEntry> committed = Arrays.asList(entry("写周报", true, 2, 2));
        ReviewFragment.DayLoop.State state = ReviewFragment.DayLoop.compute(committed, 2,
                row(2, 0, 0, "recorded", "processed", "visualized"));
        for (int step = 0; step < ReviewFragment.DayLoop.STEP_COUNT; step++) {
            assertTrue("第 " + step + " 步应完成", state.done(step));
        }
        assertEquals(5, state.doneCount);
        assertEquals("已完成承诺条数", 1, state.completedCount);
    }

    @Test
    public void 空记录日五步全未完成() {
        ReviewFragment.DayLoop.State state =
                ReviewFragment.DayLoop.compute(null, 0, row(0, 0, 0));
        for (int step = 0; step < ReviewFragment.DayLoop.STEP_COUNT; step++) {
            assertFalse("第 " + step + " 步不应完成", state.done(step));
        }
        assertEquals(0, state.doneCount);
    }

    @Test
    public void 越界步骤索引不抛异常() {
        ReviewFragment.DayLoop.State state =
                ReviewFragment.DayLoop.compute(null, 0, null);
        assertFalse(state.done(-1));
        assertFalse(state.done(ReviewFragment.DayLoop.STEP_COUNT));
    }
}
