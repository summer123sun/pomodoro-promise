using System.Text.Json;
using PomodoroPromise.Domain;
using Xunit;

namespace PomodoroPromise.Domain.Tests;

/// <summary>
/// 移植自 server/__tests__/stats.test.js（7 个用例，同输入同期望值）。
/// </summary>
public class StatsTests
{
    private static AppState StateWith(Rules rules, List<RecordRow>? records, int[]? activityEstimates)
    {
        AppState state = rules.CreateInitialState();
        state.Today.Date = rules.LocalDate();
        state.Records = records ?? new List<RecordRow>();
        if (activityEstimates is not null)
        {
            for (int i = 0; i < activityEstimates.Length; i++)
            {
                state.ActivityList.Add(new ActivityItem
                {
                    Id = "a_" + i,
                    Title = "活动" + i,
                    Estimate = activityEstimates[i],
                    Deadline = null,
                    Unplanned = false,
                    Done = false,
                    DoneAt = null,
                    CreatedAt = rules.NowIso(),
                    CommittedOn = null
                });
            }
        }
        return state;
    }

    private static RecordRow Record(Rules rules, IClock clock, int daysAgo, int pomodoros)
    {
        return new RecordRow
        {
            Date = TestData.DaysAgo(clock, daysAgo),
            Pomodoros = pomodoros,
            EstimateError = 0,
            Reestimates = 0,
            Reviewed = true,
            Stages = new ReviewStages()
        };
    }

    [Fact]
    public void R13_鼓等于近七日标准长度番茄钟日均值_历史不足则用现有天数平均()
    {
        Rules rules = TestData.NewRules();
        Stats stats = TestData.NewStats(rules);
        IClock clock = TestData.Clock();

        AppState state = StateWith(rules, new List<RecordRow>
        {
            Record(rules, clock, 1, 6),
            Record(rules, clock, 2, 4),
            Record(rules, clock, 3, 5)
        }, null);

        Assert.Equal(5, stats.AvgDailyPomodoros(state, 7)); // (6+4+5)/3 = 5
    }

    [Fact]
    public void R13_完全没有历史记录时退回当日值()
    {
        Rules rules = TestData.NewRules();
        Stats stats = TestData.NewStats(rules);

        AppState state = StateWith(rules, new List<RecordRow>(), null);
        state.Today.PomodorosCompleted = 3;

        Assert.Equal(3, stats.AvgDailyPomodoros(state, 7));
    }

    [Fact]
    public void R13_目标缓冲区等于鼓乘以缓冲区天数()
    {
        Rules rules = TestData.NewRules();
        Stats stats = TestData.NewStats(rules);
        IClock clock = TestData.Clock();

        AppState state = StateWith(rules, new List<RecordRow>
        {
            Record(rules, clock, 1, 9),
            Record(rules, clock, 2, 9)
        }, null);
        state.Settings.BufferDays = 10;

        RopeStats rope = stats.DrumBufferRope(state);
        Assert.Equal(9, rope.Drum);
        Assert.Equal(90, rope.Target); // 目标缓冲区 = 9 × 10 = 90（原书例子）
    }

    [Fact]
    public void R13_缓冲区等于未完成活动的预估总和_过剩判定()
    {
        Rules rules = TestData.NewRules();
        Stats stats = TestData.NewStats(rules);
        IClock clock = TestData.Clock();

        AppState state = StateWith(rules, new List<RecordRow> { Record(rules, clock, 1, 9) }, new[] { 30, 20, 50 });
        state.Settings.BufferDays = 10;

        RopeStats rope = stats.DrumBufferRope(state);
        Assert.Equal(100, rope.Buffer);      // 缓冲区 = 30+20+50
        Assert.Equal(90, rope.Target);
        Assert.Equal("surplus", rope.Status); // 100 > 90 应为过剩
    }

    [Fact]
    public void R13_已完成的活动不计入缓冲区()
    {
        Rules rules = TestData.NewRules();
        Stats stats = TestData.NewStats(rules);
        IClock clock = TestData.Clock();

        AppState state = StateWith(rules, new List<RecordRow> { Record(rules, clock, 1, 9) }, new[] { 40, 10 });
        state.ActivityList[0].Done = true;
        state.Settings.BufferDays = 10;

        RopeStats rope = stats.DrumBufferRope(state);
        Assert.Equal(10, rope.Buffer);
        Assert.Equal("scarce", rope.Status);  // 10 < 90 应为萧条
    }

    [Fact]
    public void R13_萧条判定_缓冲区低于目标()
    {
        Rules rules = TestData.NewRules();
        Stats stats = TestData.NewStats(rules);
        IClock clock = TestData.Clock();

        AppState state = StateWith(rules, new List<RecordRow> { Record(rules, clock, 1, 9) }, new[] { 30 });
        state.Settings.BufferDays = 10;

        RopeStats rope = stats.DrumBufferRope(state);
        Assert.Equal(30, rope.Buffer);
        Assert.Equal("scarce", rope.Status);
    }

    [Fact]
    public void R13_判定只用日均鼓_同时返回当日番茄数()
    {
        Rules rules = TestData.NewRules();
        Stats stats = TestData.NewStats(rules);
        IClock clock = TestData.Clock();

        AppState state = StateWith(rules, new List<RecordRow> { Record(rules, clock, 1, 9) }, new[] { 90 });
        state.Today.PomodorosCompleted = 0;
        state.Settings.BufferDays = 10;

        RopeStats rope = stats.DrumBufferRope(state);
        Assert.Equal(9, rope.Drum);
        Assert.Equal(0, rope.TodayPomodoros);     // 当日数单独返回，不参与判定
        Assert.Equal("balanced", rope.Status);    // 90 == 90 应为平衡
    }
}
