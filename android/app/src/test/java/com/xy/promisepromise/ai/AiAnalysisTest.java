package com.xy.promisepromise.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 复盘结果容错解析的单测：四段式识别与纯文本兜底（内容不丢）。 */
public class AiAnalysisTest {

    @Test
    public void 解析标准四段式() {
        String raw = "完成情况：本周完成 20 个番茄。\n"
                + "主要问题：预估偏差偏大。\n"
                + "改进建议：先拆任务再预估。\n"
                + "下一步行动：明天先做 3 个番茄的拆分。";
        AiAnalysis analysis = AiAnalysis.parse(raw, "2026-12-29T00:00:00.000Z");
        assertTrue(analysis.structured);
        assertEquals("本周完成 20 个番茄。", analysis.section(0));
        assertEquals("预估偏差偏大。", analysis.section(1));
        assertEquals("先拆任务再预估。", analysis.section(2));
        assertEquals("明天先做 3 个番茄的拆分。", analysis.section(3));
        assertEquals(raw, analysis.rawText);
    }

    @Test
    public void 兼容markdown装饰与中文冒号() {
        String raw = "**完成情况**：甲\n"
                + "### 主要问题：乙\n"
                + "- 改进建议：丙\n"
                + "1. 下一步行动：丁";
        AiAnalysis analysis = AiAnalysis.parse(raw, "2026-12-29T00:00:00.000Z");
        assertTrue(analysis.structured);
        assertEquals("甲", analysis.section(0));
        assertEquals("乙", analysis.section(1));
        assertEquals("丙", analysis.section(2));
        assertEquals("丁", analysis.section(3));
    }

    @Test
    public void 标题独占一行时正文取后续行() {
        String raw = "完成情况：\n第一行\n第二行\n主要问题：乙\n改进建议：丙\n下一步行动：丁";
        AiAnalysis analysis = AiAnalysis.parse(raw, "2026-12-29T00:00:00.000Z");
        assertTrue(analysis.structured);
        assertEquals("第一行\n第二行", analysis.section(0));
    }

    @Test
    public void 未按格式返回时按纯文本兜底且内容不丢() {
        String raw = "模型今天不太想说话，只回了这一句。";
        AiAnalysis analysis = AiAnalysis.parse(raw, "2026-12-29T00:00:00.000Z");
        assertFalse(analysis.structured);
        assertEquals(raw, analysis.rawText);
        assertTrue(analysis.hasContent());
    }

    @Test
    public void 缺少段落时也走纯文本兜底() {
        String raw = "完成情况：甲\n主要问题：乙";
        AiAnalysis analysis = AiAnalysis.parse(raw, "2026-12-29T00:00:00.000Z");
        assertFalse(analysis.structured);
        assertEquals(raw, analysis.rawText);
    }

    @Test
    public void 段落顺序颠倒时仍能按标题归位() {
        String raw = "下一步行动：丁\n完成情况：甲\n改进建议：丙\n主要问题：乙";
        AiAnalysis analysis = AiAnalysis.parse(raw, "2026-12-29T00:00:00.000Z");
        assertTrue(analysis.structured);
        assertEquals("甲", analysis.section(0));
        assertEquals("乙", analysis.section(1));
        assertEquals("丙", analysis.section(2));
        assertEquals("丁", analysis.section(3));
    }

    @Test
    public void 空回复没有可展示内容() {
        AiAnalysis analysis = AiAnalysis.parse("   ", "2026-12-29T00:00:00.000Z");
        assertFalse(analysis.hasContent());
    }

    @Test
    public void 序列化后可以还原() {
        String raw = "完成情况：甲\n主要问题：乙\n改进建议：丙\n下一步行动：丁";
        AiAnalysis analysis = AiAnalysis.parse(raw, "2026-12-29T00:00:00.000Z");
        AiAnalysis back = AiAnalysis.fromJsonText(com.xy.promisepromise.json.JsonWriter.write(analysis.toJson()));
        assertEquals(analysis.structured, back.structured);
        assertEquals(analysis.generatedAt, back.generatedAt);
        assertEquals(analysis.rawText, back.rawText);
        assertEquals(analysis.section(2), back.section(2));
    }
}
