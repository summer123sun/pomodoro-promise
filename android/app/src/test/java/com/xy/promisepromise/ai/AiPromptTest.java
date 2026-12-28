package com.xy.promisepromise.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.model.ActivityItem;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.RecordRow;
import com.xy.promisepromise.model.Settings;
import com.xy.promisepromise.model.Stats;
import com.xy.promisepromise.model.TimerState;
import com.xy.promisepromise.model.Today;

import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 提示词边界与摘要构造的单测。
 *
 * 核心断言：提示词只含聚合统计与活动名称，不含任何原始记录文本与活动内部字段。
 */
public class AiPromptTest {

    private static RecordRow row(String date, int pomodoros, int error, int reestimates,
                                 boolean tracked, boolean recorded, boolean processed, boolean visualized) {
        Map<String, Boolean> stages = new LinkedHashMap<String, Boolean>();
        stages.put("tracked", Boolean.valueOf(tracked));
        stages.put("recorded", Boolean.valueOf(recorded));
        stages.put("processed", Boolean.valueOf(processed));
        stages.put("visualized", Boolean.valueOf(visualized));
        return new RecordRow(date, pomodoros, error, reestimates, false, stages);
    }

    private static AppState state() {
        List<ActivityItem> activities = new ArrayList<ActivityItem>();
        activities.add(new ActivityItem("act-1", "客厅整洁", 3, "2026-12-30", false, false,
                "2026-12-20T00:00:00.000Z", "2026-12-20"));
        activities.add(new ActivityItem("act-2", "写季度总结", 5, null, true, false,
                "2026-12-21T00:00:00.000Z", "2026-12-21"));
        Today today = new Today("2026-12-29", new ArrayList<com.xy.promisepromise.model.CommittedEntry>(),
                new ArrayList<com.xy.promisepromise.model.UnplannedItem>(), null, 6,
                new LinkedHashMap<String, Integer>());
        return new AppState(new Settings("", 25, 5, 20, 4, 10, true), activities, today,
                new ArrayList<RecordRow>(),
                new TimerState("idle", "focus", 25, null, null, null, 0, 0, false, false));
    }

    private static AiSummary summary() {
        List<RecordRow> records = new ArrayList<RecordRow>();
        records.add(row("2026-12-28", 5, 2, 1, true, true, true, true));
        records.add(row("2026-12-27", 3, -1, 0, true, true, false, false));
        Stats stats = new Stats(4.25d, 2.5d, 1.5d, null);
        return AiSummary.build("2026-12-29", records, null, stats, state());
    }

    @Test
    public void 摘要覆盖近七日逐日数据与三项均值() {
        AiSummary s = summary();
        assertEquals(7, s.dailyLines.size());
        assertTrue(s.dailyLines.get(0).startsWith("2026-12-23"));
        assertTrue(s.dailyLines.get(6).startsWith("2026-12-29"));
        assertTrue(s.dailyLines.get(5).contains("2026-12-28：番茄 5 个"));
        assertEquals(4.25d, s.avgDailyPomodoros, 0.0001d);
        assertEquals(2.5d, s.avgPomodorosPerActivity, 0.0001d);
        assertEquals(1.5d, s.avgLeadTimeDays, 0.0001d);
        assertEquals(1, s.totalEstimateError);
        assertEquals(1, s.totalReestimates);
        assertEquals(2, s.daysWithRecord);
        assertEquals(1, s.daysWithFullReview);
        assertEquals(2, s.activityCount);
    }

    @Test
    public void 提示词含统计摘要与活动名称() {
        String prompt = AiPrompt.userPrompt(summary());
        assertTrue(prompt.contains("2026-12-28：番茄 5 个"));
        assertTrue(prompt.contains("日均番茄数：4.25"));
        assertTrue(prompt.contains("平均每活动番茄数：2.5"));
        assertTrue(prompt.contains("平均滞留天数：1.5"));
        assertTrue(prompt.contains("预估偏差合计：+1"));
        assertTrue(prompt.contains("客厅整洁"));
        assertTrue(prompt.contains("写季度总结"));
    }

    @Test
    public void 提示词不含活动内部字段与记录原文() {
        String prompt = AiPrompt.userPrompt(summary());
        // 活动 id、期限、创建时间与计划外标记都属于活动内部字段，不进入提示词
        assertFalse(prompt.contains("act-1"));
        assertFalse(prompt.contains("act-2"));
        assertFalse(prompt.contains("2026-12-30"));
        assertFalse(prompt.contains("2026-12-20T00:00:00.000Z"));
        // 提示词里只有活动名称与聚合统计，没有逐条记录文本
        assertFalse(prompt.contains("tracked"));
        assertFalse(prompt.contains("visualized"));
    }

    @Test
    public void 摘要为空时不带任何活动行() {
        AiSummary empty = AiSummary.build("2026-12-29", new ArrayList<RecordRow>(), null, null, null);
        String prompt = AiPrompt.userPrompt(empty);
        // 近 7 日窗口仍逐日给出（没有记录的日子是 0 个番茄）
        assertTrue(prompt.contains("2026-12-29：番茄 0 个"));
        assertTrue(prompt.contains("2026-12-23：番茄 0 个"));
        assertTrue(prompt.contains("暂无活动"));
        assertFalse(prompt.contains("客厅整洁"));

        // 完全空的摘要走「暂无记录」分支
        String emptyPrompt = AiPrompt.userPrompt(AiSummary.empty());
        assertTrue(emptyPrompt.contains("暂无记录"));
        assertTrue(emptyPrompt.contains("暂无活动"));
    }

    @Test
    public void 系统提示词留空时用内置默认() {
        assertEquals(AiPrompt.DEFAULT_SYSTEM_PROMPT,
                AiPrompt.systemPrompt(new AiConfig("https://x/v1", "m", "k", false, 30, "")));
        assertEquals("自定义提示词",
                AiPrompt.systemPrompt(new AiConfig("https://x/v1", "m", "k", false, 30, " 自定义提示词 ")));
    }

    @Test
    public void 系统提示词要求固定四段() {
        assertTrue(AiPrompt.DEFAULT_SYSTEM_PROMPT.contains("完成情况"));
        assertTrue(AiPrompt.DEFAULT_SYSTEM_PROMPT.contains("主要问题"));
        assertTrue(AiPrompt.DEFAULT_SYSTEM_PROMPT.contains("改进建议"));
        assertTrue(AiPrompt.DEFAULT_SYSTEM_PROMPT.contains("下一步行动"));
        assertEquals(4, AiPrompt.SECTION_TITLES.length);
    }
}
