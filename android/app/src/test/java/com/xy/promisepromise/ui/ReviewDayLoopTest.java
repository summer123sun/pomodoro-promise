package com.xy.promisepromise.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.engine.Rules;
import com.xy.promisepromise.model.RecordRow;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 回顾页「一天」的回顾口径：预估偏差、归档快照与回顾四阶段的判定。
 *
 * 注意：本文件原名沿用历史（ReviewDayLoopTest）。回顾页重做后页面上不再展示
 * 「一天的五步」进度条，ReviewFragment 里的 DayLoop 也随之移除，
 * 因此这里改为固定住仍在生效的三个口径：预估偏差怎么算、往期日的承诺从哪来、
 * 回顾四步（跟踪 / 记录 / 处理 / 可视化）怎么判定。
 */
public class ReviewDayLoopTest {

    /** 造一条引擎口径的承诺条目（slots + completed）。 */
    private static Map<String, Object> rawEntry(boolean completed, int boxes, int usedBoxes,
                                                int circles, int triangles) {
        List<Object> slots = new ArrayList<Object>();
        for (int i = 0; i < usedBoxes; i++) slots.add(slot("box", true));
        for (int i = usedBoxes; i < boxes; i++) slots.add(slot("box", false));
        for (int i = 0; i < circles; i++) slots.add(slot("circle", true));
        for (int i = 0; i < triangles; i++) slots.add(slot("triangle", true));
        Map<String, Object> entry = new LinkedHashMap<String, Object>();
        entry.put("slots", slots);
        entry.put("completed", Boolean.valueOf(completed));
        return entry;
    }

    private static Map<String, Object> slot(String kind, boolean filled) {
        Map<String, Object> s = new LinkedHashMap<String, Object>();
        s.put("kind", kind);
        s.put("filled", Boolean.valueOf(filled));
        return s;
    }

    /** 造一条记录行（stages 里点亮的阶段）。 */
    private static RecordRow row(int pomodoros, int estimateError, int reestimates, String... stages) {
        Map<String, Boolean> map = new LinkedHashMap<String, Boolean>();
        for (String stage : stages) map.put(stage, Boolean.TRUE);
        return new RecordRow("2026-12-30", pomodoros, estimateError, reestimates, false, map);
    }

    @Test
    public void 预估偏差只统计已完成的承诺() {
        List<Object> committed = Arrays.asList(
                rawEntry(true, 3, 2, 0, 0),
                rawEntry(false, 3, 0, 0, 0));
        assertEquals("已完成条目：预估 3 - 消耗 2 = 1；未完成条目不计",
                1L, Rules.computeEstimateError(committed));
    }

    @Test
    public void 预估偏差按预估格减消耗格() {
        // 2 个预估方格全部划掉，再补 1 个追加预估的圆：消耗 3 格 > 预估 2 格
        List<Object> committed = Arrays.asList(rawEntry(true, 2, 2, 1, 0));
        assertEquals("消耗 3 > 预估 2 → 偏差为负", -1L, Rules.computeEstimateError(committed));
    }

    @Test
    public void 没有承诺时预估偏差为零() {
        assertEquals(0L, Rules.computeEstimateError(new ArrayList<Object>()));
        assertEquals(0L, Rules.computeEstimateError(null));
    }

    @Test
    public void 往期日的承诺来自当天的归档快照() {
        Map<String, Object> snap = new LinkedHashMap<String, Object>();
        snap.put("activityId", "a_1");
        snap.put("title", "写周报");
        snap.put("completed", Boolean.TRUE);
        snap.put("used", 2L);
        snap.put("reserved", 3L);

        Map<String, Object> archive = new LinkedHashMap<String, Object>();
        archive.put("2026-12-29", Arrays.asList(snap));
        Map<String, Object> state = new LinkedHashMap<String, Object>();
        state.put("dayArchive", archive);

        List<Object> got = Rules.archivedCommitted(state, "2026-12-29");
        assertEquals("归档里有 1 条", 1, got.size());
        Map<String, Object> entry = (Map<String, Object>) got.get(0);
        assertEquals("写周报", entry.get("title"));
        assertEquals("预估格", 3L, ((Number) entry.get("reserved")).longValue());
        assertEquals("消耗格", 2L, ((Number) entry.get("used")).longValue());
        assertTrue("完成标记", Boolean.TRUE.equals(entry.get("completed")));
    }

    @Test
    public void 没有归档的日期取到空列表() {
        Map<String, Object> state = new LinkedHashMap<String, Object>();
        state.put("dayArchive", new LinkedHashMap<String, Object>());
        assertTrue(Rules.archivedCommitted(state, "2026-12-29").isEmpty());
        assertTrue(Rules.archivedCommitted(null, "2026-12-29").isEmpty());
    }

    @Test
    public void 回顾四步各自映射到记录行里点亮的阶段() {
        RecordRow row = row(3, 0, 0, "tracked", "recorded");
        assertTrue("跟踪", row.stageDone("tracked"));
        assertTrue("记录", row.stageDone("recorded"));
        assertFalse("处理未点亮", row.stageDone("processed"));
        assertFalse("可视化未点亮", row.stageDone("visualized"));
    }
}
