package com.xy.promisepromise.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一枚成就徽章。
 *
 * 徽章本身不落引擎状态：可派生的徽章由 records / dayArchive 现算，
 * 事件型的徽章（首次 AI 复盘 / 首次导入）由本机 sidecar 记首次发生时间。
 * 解锁日期是回溯出来的 —— 扫历史找到最早满足条件的那一天，不是「今天」。
 */
public final class Achievement {

    /* ---------------- 分层 ---------------- */

    /** 第一层 · 起步。 */
    public static final int TIER_STARTER = 1;
    /** 第二层 · 稳进。 */
    public static final int TIER_STEADY = 2;
    /** 第三层 · 里程碑。 */
    public static final int TIER_MILESTONE = 3;

    /** 各层名称（与分层文案一致）。 */
    public static final String[] TIER_NAMES = { "", "起步", "稳进", "里程碑" };

    /* ---------------- 判定口径名 ---------------- */

    /** 累计番茄数。 */
    public static final String METRIC_TOTAL_POMODOROS = "total_pomodoros";
    /** 单日番茄数峰值。 */
    public static final String METRIC_DAILY_MAX = "daily_max";
    /** 累计专注分钟。 */
    public static final String METRIC_MINUTES = "minutes";
    /** 连续专注天数（当天至少完成 1 个番茄）。 */
    public static final String METRIC_STREAK = "streak";
    /**
     * 连续有记录的天数（不要求当天有番茄）。
     *
     * 与 METRIC_STREAK 是两种不同的习惯：这里是「每天都留下记录」，那里是「每天都真的有产出」。
     */
    public static final String METRIC_RECORD_STREAK = "record_streak";
    /** 完成的承诺条目数。 */
    public static final String METRIC_TASKS_DONE = "tasks_done";
    /** 回顾四阶段全部完成的天数。 */
    public static final String METRIC_FULL_REVIEW = "full_review_days";
    /** 预估偏差收敛。 */
    public static final String METRIC_CONVERGE = "estimate_converge";
    /** 单个自然年的番茄数。 */
    public static final String METRIC_YEAR_POMODOROS = "year_pomodoros";
    /** 单个自然年有产出的天数（当天至少完成 1 个番茄）。 */
    public static final String METRIC_YEAR_ACTIVE_DAYS = "year_active_days";
    /** 一次性事件（读本机 sidecar）。 */
    public static final String METRIC_EVENT = "event";

    /* ---------------- 徽章本体 ---------------- */

    /** 徽章 id（与定义表一致）。 */
    public final String id;
    /** 所属层级（1/2/3）。 */
    public final int tier;
    /** 徽章名。 */
    public final String title;
    /** 徽章说明（写清「在做什么」）。 */
    public final String description;
    /** 是否已解锁。 */
    public final boolean unlocked;
    /** 解锁日期（yyyy-MM-dd）；未解锁为空串。 */
    public final String unlockDate;
    /** 当前进度。 */
    public final double progress;
    /** 目标值。 */
    public final double target;

    public Achievement(String id, int tier, String title, String description,
                       boolean unlocked, String unlockDate, double progress, double target) {
        this.id = (id == null) ? "" : id;
        this.tier = tier;
        this.title = (title == null) ? "" : title;
        this.description = (description == null) ? "" : description;
        this.unlocked = unlocked;
        this.unlockDate = (unlockDate == null) ? "" : unlockDate;
        this.progress = progress;
        this.target = target;
    }

    /** 进度比例（0~1；目标为 0 时返回 0）。 */
    public double progressRatio() {
        if (target <= 0) return 0;
        double r = progress / target;
        if (r < 0) return 0;
        if (r > 1) return 1;
        return r;
    }

    /** 层级名。 */
    public String tierName() {
        if (tier < 1 || tier >= TIER_NAMES.length) return "";
        return TIER_NAMES[tier];
    }

    /* ---------------- 定义表 ---------------- */

    /** 一条徽章定义（静态，不含进度）。 */
    public static final class Definition {
        /** 徽章 id。 */
        public final String id;
        /** 所属层级（1/2/3）。 */
        public final int tier;
        /** 徽章名。 */
        public final String title;
        /** 徽章说明。 */
        public final String description;
        /** 判定口径名（见 METRIC_* 常量）。 */
        public final String metric;
        /** 达标阈值。 */
        public final double target;

        public Definition(String id, int tier, String title, String description,
                          String metric, double target) {
            this.id = id;
            this.tier = tier;
            this.title = title;
            this.description = description;
            this.metric = metric;
            this.target = target;
        }
    }

    /**
     * 徽章定义表（27 条，三层递进）。
     *
     * 只写死「标题 / 说明 / 判定口径 / 阈值」，进度与解锁日期由引擎按历史数据算。
     */
    public static final List<Definition> DEFINITIONS = buildDefinitions();

    private static List<Definition> buildDefinitions() {
        List<Definition> list = new ArrayList<Definition>();

        // 第一层 · 起步
        list.add(new Definition("first_pomodoro", TIER_STARTER, "第一次专注",
                "完成第一个番茄钟：把一件事从「想做」推到「做完」。",
                METRIC_TOTAL_POMODOROS, 1));
        list.add(new Definition("first_task", TIER_STARTER, "第一个完成的任务",
                "划掉今天承诺里的第一个任务，让写下的计划变成结果。",
                METRIC_TASKS_DONE, 1));
        list.add(new Definition("day4", TIER_STARTER, "一天的四个番茄",
                "一天里连着做完 4 个番茄钟，找出属于自己的专注节奏。",
                METRIC_DAILY_MAX, 4));
        list.add(new Definition("pom10", TIER_STARTER, "累计十个番茄",
                "累计完成 10 个番茄钟，专注开始有了手感。",
                METRIC_TOTAL_POMODOROS, 10));
        list.add(new Definition("streak2", TIER_STARTER, "连续两天",
                "连续两天都有产出，习惯的雏形出现了。",
                METRIC_STREAK, 2));
        list.add(new Definition("first_review", TIER_STARTER, "第一次完成回顾",
                "完整走完跟踪、记录、处理、可视化四步回顾。",
                METRIC_FULL_REVIEW, 1));
        list.add(new Definition("first_ai", TIER_STARTER, "首次 AI 复盘",
                "第一次让 AI 看你的专注与预估偏差，拿到一份旁观者的复盘。",
                METRIC_EVENT, 1));
        list.add(new Definition("first_import", TIER_STARTER, "首次导入数据",
                "第一次导入旧数据，把过去的专注接进现在。",
                METRIC_EVENT, 1));

        // 第二层 · 稳进
        list.add(new Definition("pom100", TIER_STEADY, "累计一百个番茄",
                "累计完成 100 个番茄钟，四个多小时的专注已经成了日常。",
                METRIC_TOTAL_POMODOROS, 100));
        list.add(new Definition("pom300", TIER_STEADY, "累计三百个番茄",
                "累计完成 300 个番茄钟，专注开始有了复利。",
                METRIC_TOTAL_POMODOROS, 300));
        list.add(new Definition("minutes600", TIER_STEADY, "专注十小时",
                "累计专注满 600 分钟，也就是 10 小时。",
                METRIC_MINUTES, 600));
        list.add(new Definition("streak7", TIER_STEADY, "连续七天",
                "连续 7 天都有产出，一周的节奏稳住了。",
                METRIC_STREAK, 7));
        list.add(new Definition("streak14", TIER_STEADY, "连续十四天",
                "连续 14 天都有产出，两周没断。",
                METRIC_STREAK, 14));
        list.add(new Definition("streak30", TIER_STEADY, "连续三十天",
                "连续 30 天都有产出，整整一个月没断。",
                METRIC_STREAK, 30));
        list.add(new Definition("day8", TIER_STEADY, "一天的八个番茄",
                "一天完成 8 个番茄钟，状态好时的一天。",
                METRIC_DAILY_MAX, 8));
        list.add(new Definition("task10", TIER_STEADY, "完成十个任务",
                "划掉 10 个任务，承诺兑现了十次。",
                METRIC_TASKS_DONE, 10));
        list.add(new Definition("error_converge", TIER_STEADY, "预估收敛",
                "最早 7 天的平均预估偏差 ≥ 4，最近 7 天 ≤ 2：你越来越会估了。",
                METRIC_CONVERGE, 1));
        list.add(new Definition("week_full", TIER_STEADY, "连续七天都有记录",
                "连续 7 天每天都留下了记录，一天没漏（含没做番茄的日子；与「连续七天」不同，那个要求每天都有产出）。",
                METRIC_RECORD_STREAK, 7));

        // 第三层 · 里程碑
        list.add(new Definition("pom500", TIER_MILESTONE, "累计五百个番茄",
                "累计完成 500 个番茄钟，专注已经是生活的一部分。",
                METRIC_TOTAL_POMODOROS, 500));
        list.add(new Definition("pom1000", TIER_MILESTONE, "累计一千个番茄",
                "累计完成 1000 个番茄钟，一千个番茄钟换来的方法论。",
                METRIC_TOTAL_POMODOROS, 1000));
        list.add(new Definition("hours50", TIER_MILESTONE, "专注五十小时",
                "累计专注满 50 小时（3000 分钟）。",
                METRIC_MINUTES, 3000));
        list.add(new Definition("hours100", TIER_MILESTONE, "专注一百小时",
                "累计专注满 100 小时（6000 分钟）。",
                METRIC_MINUTES, 6000));
        list.add(new Definition("streak100", TIER_MILESTONE, "连续一百天",
                "连续 100 天都有产出，习惯已经不需要意志力撑着。",
                METRIC_STREAK, 100));
        list.add(new Definition("year300", TIER_MILESTONE, "一年三百个番茄",
                "某个自然年累计完成 300 个番茄钟。",
                METRIC_YEAR_POMODOROS, 300));
        list.add(new Definition("day12", TIER_MILESTONE, "一天的十二个番茄",
                "一天完成 12 个番茄钟，爆发力拉满的一天。",
                METRIC_DAILY_MAX, 12));
        list.add(new Definition("task100", TIER_MILESTONE, "完成一百个任务",
                "划掉 100 个任务，一百件确定完成的事。",
                METRIC_TASKS_DONE, 100));
        list.add(new Definition("year_full", TIER_MILESTONE, "一年活跃三百天",
                "某个自然年有 300 天有产出（当天至少完成 1 个番茄）。",
                METRIC_YEAR_ACTIVE_DAYS, 300));

        return Collections.unmodifiableList(list);
    }

    /** 按 id 取定义（找不到返回 null）。 */
    public static Definition definitionOf(String id) {
        if (id == null) return null;
        for (Definition d : DEFINITIONS) {
            if (id.equals(d.id)) return d;
        }
        return null;
    }

    /** 按 id 取徽章定义表（展示层用；找不到返回空表）。 */
    public static Map<String, Definition> definitionMap() {
        Map<String, Definition> map = new LinkedHashMap<String, Definition>();
        for (Definition d : DEFINITIONS) {
            map.put(d.id, d);
        }
        return map;
    }
}
