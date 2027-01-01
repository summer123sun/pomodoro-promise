using System.Globalization;
using System.Text.Json.Serialization;

namespace PomodoroPromise.Domain;

/// <summary>鼓-缓冲区-绳子（对齐 stats.js 的 drumBufferRope 返回值）。</summary>
public sealed class RopeStats
{
    [JsonPropertyName("drum")] public double Drum { get; set; }
    [JsonPropertyName("buffer")] public int Buffer { get; set; }
    [JsonPropertyName("target")] public double Target { get; set; }
    [JsonPropertyName("bufferDays")] public int BufferDays { get; set; }
    [JsonPropertyName("status")] public string Status { get; set; } = "balanced";
    [JsonPropertyName("todayPomodoros")] public int TodayPomodoros { get; set; }
    [JsonPropertyName("hasHistory")] public bool HasHistory { get; set; }
}

/// <summary>统计总览（对齐 stats.js 的 buildStats 返回值）。</summary>
public sealed class StatsResult
{
    [JsonPropertyName("avgDailyPomodoros")] public double AvgDailyPomodoros { get; set; }
    [JsonPropertyName("avgPomodorosPerActivity")] public double AvgPomodorosPerActivity { get; set; }
    [JsonPropertyName("avgLeadTimeDays")] public double AvgLeadTimeDays { get; set; }
    [JsonPropertyName("drumBufferRope")] public RopeStats DrumBufferRope { get; set; } = new();
}

/// <summary>
/// 统计计算（SPEC §7 R13）。
/// 统计计算；行为由双端共享的 fixtures/golden 用例冻结（早期 JS 参考实现已在阶段4移除）。
/// </summary>
public sealed class Stats
{
    private readonly IClock _clock;
    private readonly Rules _rules;

    public Stats(IClock clock, Rules rules)
    {
        _clock = clock;
        _rules = rules;
    }

    /// <summary>对齐 stats.js 的 shiftDate(dateStr, deltaDays)。</summary>
    public static string ShiftDate(string dateStr, int deltaDays)
    {
        string[] parts = dateStr.Split('-');
        int year = int.Parse(parts[0], CultureInfo.InvariantCulture);
        int month = int.Parse(parts[1], CultureInfo.InvariantCulture);
        int day = int.Parse(parts[2], CultureInfo.InvariantCulture);
        // 用「当月 1 号 + 天偏移」复刻 JavaScript Date 的日期溢出语义
        var d = new DateTime(year, month, 1).AddDays(day - 1 + deltaDays);
        return Rules.FormatLocalDate(d);
    }

    /// <summary>
    /// R13 鼓：近 N 日的标准长度番茄钟日均值。
    /// 历史不足 N 天时用现有天数平均；完全没有历史记录时退回当日值。
    /// </summary>
    public double AvgDailyPomodoros(AppState state, int days = 0)
    {
        int window = days == 0 ? 7 : days;
        string today = _rules.LocalDate();
        string cutoff = ShiftDate(today, -(window - 1));

        double sum = 0;
        int count = 0;
        foreach (RecordRow rec in state.Records)
        {
            if (string.IsNullOrEmpty(rec.Date)) continue;
            if (string.CompareOrdinal(rec.Date, today) >= 0) continue;
            if (string.CompareOrdinal(rec.Date, cutoff) < 0) continue;
            sum += rec.Pomodoros;
            count += 1;
        }

        if (count == 0) return state.Today.PomodorosCompleted;
        return sum / count;
    }

    /// <summary>
    /// R13 鼓-缓冲区-绳子。
    /// 鼓 = 最近 6 个已完成自然日（不含当日）的标准长度番茄钟日均；缓冲区 = 活动清单中未完成活动的预估总和；
    /// 目标缓冲区 = 鼓 × bufferDays；实际 &gt; 目标 = 过剩，&lt; 目标 = 萧条。
    /// </summary>
    public RopeStats DrumBufferRope(AppState state)
    {
        return BuildRope(state, AvgDailyPomodoros(state, 7));
    }

    /// <summary>
    /// 鼓-缓冲区-绳子（鼓的取值显式传入）。对齐 Java Stats.buildRope(state, drum)。
    /// </summary>
    public RopeStats BuildRope(AppState state, double drum)
    {
        if (double.IsNaN(drum) || double.IsInfinity(drum)) drum = 0;
        Settings settings = state.Settings ?? new Settings();
        int buffer = 0;
        foreach (ActivityItem a in state.ActivityList)
        {
            if (!a.Done) buffer += a.Estimate;
        }

        int bufferDays = settings.BufferDays == 0 ? 10 : settings.BufferDays;
        double target = drum * bufferDays;

        string status = "balanced";
        if (buffer > target) status = "surplus";
        else if (buffer < target) status = "scarce";

        return new RopeStats
        {
            Drum = drum,
            Buffer = buffer,
            Target = target,
            BufferDays = bufferDays,
            Status = status,
            TodayPomodoros = state.Today.PomodorosCompleted,
            HasHistory = state.Records.Count > 0
        };
    }

    /// <summary>
    /// 日流量（最近 6 个已完成自然日（不含当日）的日均产能，保留 1 位小数）。
    /// 对齐 Java Stats.dailyFlow(state)。
    /// </summary>
    public double DailyFlow(AppState state)
    {
        return JsMath.Round(AvgDailyPomodoros(state, 7) * 10) / 10;
    }

    /// <summary>累计完成番茄钟数（含今日，不重复计今日记录）。</summary>
    public int TotalPomodoros(AppState state)
    {
        int total = state.Today.PomodorosCompleted;
        string today = _rules.LocalDate();
        foreach (RecordRow rec in state.Records)
        {
            if (rec.Date == today) continue;
            total += rec.Pomodoros;
        }
        return total;
    }

    /// <summary>平均每活动番茄数 = 累计完成番茄钟数 / 已完成活动数。</summary>
    public double AvgPomodorosPerActivity(AppState state)
    {
        int done = state.ActivityList.Count(a => a.Done);
        if (done == 0) return 0;
        return (double)TotalPomodoros(state) / done;
    }

    /// <summary>平均滞留天数 = 已完成活动从创建到完成的平均天数。</summary>
    public double AvgLeadTimeDays(AppState state)
    {
        var done = state.ActivityList
            .Where(a => a.Done && !string.IsNullOrEmpty(a.DoneAt) && !string.IsNullOrEmpty(a.CreatedAt))
            .ToList();
        if (done.Count == 0) return 0;

        double sum = 0;
        foreach (ActivityItem a in done)
        {
            long created = ParseIsoMs(a.CreatedAt!);
            long finished = ParseIsoMs(a.DoneAt!);
            sum += (finished - created) / 86400000.0;
        }
        return sum / done.Count;
    }

    /// <summary>统计总览。</summary>
    public StatsResult BuildStats(AppState state)
    {
        double avg = AvgDailyPomodoros(state, 7);
        RopeStats rope = BuildRope(state, avg);
        return new StatsResult
        {
            AvgDailyPomodoros = avg,
            AvgPomodorosPerActivity = AvgPomodorosPerActivity(state),
            AvgLeadTimeDays = AvgLeadTimeDays(state),
            DrumBufferRope = rope
        };
    }

    /// <summary>
    /// ISO 字符串 → Unix 毫秒（对齐 JavaScript new Date(iso).getTime()）。
    /// 解析失败返回 0（与 Java Rules.parseIso 同口径，不再抛 FormatException）。
    /// </summary>
    public static long ParseIsoMs(string iso) => Rules.ParseIso(iso);
}
