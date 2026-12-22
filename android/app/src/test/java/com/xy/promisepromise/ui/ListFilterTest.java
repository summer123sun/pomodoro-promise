package com.xy.promisepromise.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.model.ActivityItem;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 清单搜索 / 筛选纯函数逻辑测试。 */
public class ListFilterTest {

    private static final List<ActivityItem> ALL = Arrays.asList(
            item("a1", "写季度报告", false, false),
            item("a2", "Review PR", false, true),
            item("a3", "客厅整洁", true, false),
            item("a4", "交房租", true, true));

    private static ActivityItem item(String id, String title, boolean done, boolean unplanned) {
        return new ActivityItem(id, title, 2, null, unplanned, done, "2026-12-03T02:00:00.000Z", null);
    }

    private static List<String> ids(List<ActivityItem> list) {
        List<String> out = new ArrayList<String>();
        for (ActivityItem a : list) out.add(a.id);
        return out;
    }

    @Test
    public void 无关键词无筛选返回全部且保持顺序() {
        assertEquals(Arrays.asList("a1", "a2", "a3", "a4"),
                ids(ListFilter.apply(ALL, "", ListFilter.Mode.ALL)));
        assertEquals(Arrays.asList("a1", "a2", "a3", "a4"),
                ids(ListFilter.apply(ALL, null, null)));
    }

    @Test
    public void 关键词忽略大小写与空白() {
        assertEquals(Arrays.asList("a2"), ids(ListFilter.apply(ALL, "  review pr ", ListFilter.Mode.ALL)));
        assertEquals(Arrays.asList("a3"), ids(ListFilter.apply(ALL, "客厅 整洁", ListFilter.Mode.ALL)));
        assertTrue(ListFilter.apply(ALL, "不存在的关键词", ListFilter.Mode.ALL).isEmpty());
    }

    @Test
    public void 未完成筛选只保留未完成活动() {
        assertEquals(Arrays.asList("a1", "a2"), ids(ListFilter.apply(ALL, "", ListFilter.Mode.OPEN)));
    }

    @Test
    public void 已完成筛选只保留已完成活动() {
        assertEquals(Arrays.asList("a3", "a4"), ids(ListFilter.apply(ALL, "", ListFilter.Mode.DONE)));
    }

    @Test
    public void 计划外筛选只保留计划外活动() {
        assertEquals(Arrays.asList("a2", "a4"), ids(ListFilter.apply(ALL, "", ListFilter.Mode.UNPLANNED)));
    }

    @Test
    public void 关键词与筛选可组合() {
        assertEquals(Arrays.asList("a2"), ids(ListFilter.apply(ALL, "review", ListFilter.Mode.OPEN)));
        assertEquals(Arrays.asList("a4"), ids(ListFilter.apply(ALL, "房租", ListFilter.Mode.UNPLANNED)));
        assertTrue(ListFilter.apply(ALL, "review", ListFilter.Mode.DONE).isEmpty());
        assertTrue(ListFilter.apply(ALL, "客厅", ListFilter.Mode.UNPLANNED).isEmpty());
    }

    @Test
    public void 空列表与空项容错() {
        assertTrue(ListFilter.apply(null, "x", ListFilter.Mode.ALL).isEmpty());
        assertTrue(ListFilter.apply(new ArrayList<ActivityItem>(), "", ListFilter.Mode.ALL).isEmpty());
        assertFalse(ListFilter.matches(null, "", ListFilter.Mode.ALL));
    }
}
