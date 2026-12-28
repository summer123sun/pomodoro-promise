package com.xy.promisepromise.ai;

/**
 * 提示词拼装（需求 §1.3）。
 *
 * 发送内容只有统计摘要：近 7 日逐日番茄数、日均番茄数、平均每活动番茄数、平均滞留天数、
 * 预估偏差合计、每日回顾四步完成情况、活动名称清单。
 * 不发送逐条记录原文、打断事项文本与任何备注。
 *
 * 输出格式固定为四段（完成情况 / 主要问题 / 改进建议 / 下一步行动），
 * App 侧对未按格式返回的回复做纯文本兜底（见 {@link AiAnalysis}）。
 */
public final class AiPrompt {

    /** 内置默认 System 提示词（用户在设置页留空时使用）。 */
    public static final String DEFAULT_SYSTEM_PROMPT =
            "你是一名番茄工作法复盘助手。只依据用户给出的统计数据回答，不编造未给出的事实。\n"
                    + "严格按下面四段输出，每段一行标题加正文，不要输出其它内容：\n"
                    + "完成情况：这一段说明近 7 天的执行情况。\n"
                    + "主要问题：这一段指出最主要的问题。\n"
                    + "改进建议：这一段给出可执行的改进办法。\n"
                    + "下一步行动：这一段列出下一步要做的具体动作。\n"
                    + "每段正文不超过 120 字，全文用中文。";

    /** 输出段标题（顺序即解析顺序）。 */
    public static final String[] SECTION_TITLES = {
            "完成情况", "主要问题", "改进建议", "下一步行动"
    };

    private AiPrompt() {
    }

    /** System 提示词：用户自定义优先，留空用内置默认。 */
    public static String systemPrompt(AiConfig config) {
        if (config == null) return DEFAULT_SYSTEM_PROMPT;
        String custom = config.systemPrompt;
        if (custom == null || custom.trim().isEmpty()) return DEFAULT_SYSTEM_PROMPT;
        return custom.trim();
    }

    /** User 提示词：只有统计摘要，没有任何原始记录文本。 */
    public static String userPrompt(AiSummary summary) {
        AiSummary s = (summary == null) ? AiSummary.empty() : summary;
        StringBuilder sb = new StringBuilder();
        sb.append("以下是一个番茄工作法档案最近 7 天的统计摘要（只有聚合数字与活动名称，不含任何逐条记录原文）。\n\n");

        sb.append("近 7 日每日数据：\n");
        if (s.dailyLines.isEmpty()) {
            sb.append("- 暂无记录\n");
        } else {
            for (String line : s.dailyLines) {
                sb.append("- ").append(line).append("\n");
            }
        }

        sb.append("\n日均番茄数：").append(AiSummary.num(s.avgDailyPomodoros)).append("\n");
        sb.append("平均每活动番茄数：").append(AiSummary.num(s.avgPomodorosPerActivity)).append("\n");
        sb.append("平均滞留天数：").append(AiSummary.num(s.avgLeadTimeDays)).append("\n");
        sb.append("预估偏差合计：").append(AiSummary.signed(s.totalEstimateError)).append("\n");
        sb.append("追加预估合计：").append(s.totalReestimates).append(" 次\n");
        sb.append("每日回顾四步：近 7 日有 ").append(s.daysWithRecord).append(" 天有记录，其中 ")
                .append(s.daysWithFullReview).append(" 天四步全部完成\n");

        sb.append("\n活动名称清单（共 ").append(s.activityCount).append(" 项）：\n");
        if (s.activityLines.isEmpty()) {
            sb.append("- 暂无活动\n");
        } else {
            for (String line : s.activityLines) {
                sb.append("- ").append(line).append("\n");
            }
        }
        if (s.activityCount > s.activityLines.size()) {
            sb.append("- 其余 ").append(s.activityCount - s.activityLines.size()).append(" 项未列出\n");
        }

        sb.append("\n请据此输出四段复盘：完成情况 / 主要问题 / 改进建议 / 下一步行动。");
        return sb.toString();
    }
}
