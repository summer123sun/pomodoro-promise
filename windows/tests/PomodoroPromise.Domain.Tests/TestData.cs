using System.Globalization;
using PomodoroPromise.Domain;

namespace PomodoroPromise.Domain.Tests;

/// <summary>
/// 测试夹具：与 server/__tests__/rules.test.js 的 freshState / addActivity /
/// commitOne / forceElapsed 一一对应。
/// 使用**固定时钟**，保证测试可重复。
/// </summary>
internal static class TestData
{
    /// <summary>固定时刻：2026-12-03T02:00:00Z（本地 2026-12-03 10:00）。</summary>
    public static readonly DateTime FixedUtc = new(2026, 12, 3, 2, 0, 0, DateTimeKind.Utc);

    public static FixedClock Clock() => new(FixedUtc);

    public static Rules NewRules() => new(Clock());

    public static Stats NewStats(Rules rules) => new(Clock(), rules);

    public static TimerEngine NewTimer(Rules rules) => new(Clock(), rules);

    /// <summary>造一个可控的初始状态：今天日期、干净的活动清单。</summary>
    public static AppState FreshState(Rules rules)
    {
        AppState state = rules.CreateInitialState();
        state.Today.Date = rules.LocalDate();
        return state;
    }

    public static ActivityItem AddActivity(AppState state, Rules rules, string title, int estimate)
    {
        var activity = new ActivityItem
        {
            Id = rules.Uid("a"),
            Title = title,
            Estimate = estimate,
            Deadline = null,
            Unplanned = false,
            Done = false,
            DoneAt = null,
            CreatedAt = rules.NowIso(),
            CommittedOn = null
        };
        state.ActivityList.Add(activity);
        return activity;
    }

    public static CommittedEntry CommitOne(AppState state, Rules rules, ActivityItem activity)
    {
        rules.CommitActivities(state, new[] { activity.Id });
        return state.Today.Committed[0];
    }

    /// <summary>把计时器推到「刚刚结束」，模拟钟走完。</summary>
    public static void ForceElapsed(AppState state, IClock clock)
    {
        state.Timer.EndsAt = Iso(clock.UnixMilliseconds - 1000);
    }

    public static string Iso(long ms)
    {
        return DateTimeOffset.FromUnixTimeMilliseconds(ms).UtcDateTime
            .ToString("yyyy-MM-ddTHH:mm:ss.fffZ", CultureInfo.InvariantCulture);
    }

    /// <summary>n 天前的本地日期（对齐 stats.test.js 的 daysAgo）。</summary>
    public static string DaysAgo(IClock clock, int n)
    {
        return Rules.FormatLocalDate(clock.UtcNow.AddDays(-n).ToLocalTime());
    }
}
