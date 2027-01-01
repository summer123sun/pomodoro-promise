using System;
using System.IO;
using System.Linq;
using PomodoroPromise.App.Core;
using PomodoroPromise.Domain;
using Xunit;

namespace PomodoroPromise.App.Tests;

/// <summary>
/// 批次2b：Windows 端接入「系统自动安排今天」
/// （对齐 Android LocalEndpoints.handle：每次请求处理完都重排今天的承诺表）。
/// 覆盖：
/// 1) 新建的活动（期限=今天）自动进入今天的承诺表，并落盘；
/// 2) 期限改到明天后自动移出承诺表；
/// 3) 计时进行中不改当前活动。
/// </summary>
public sealed class AutoArrangeWiringTests : IDisposable
{
    private readonly string _dir = Path.Combine(
        Path.GetTempPath(), "pp-autoarrange-" + Guid.NewGuid().ToString("N"));

    public AutoArrangeWiringTests() => Directory.CreateDirectory(_dir);

    public void Dispose()
    {
        try { Directory.Delete(_dir, true); } catch (Exception) { /* 清理失败不影响断言 */ }
    }

    /// <summary>固定时钟：2026-12-30T04:00:00Z。</summary>
    private static FixedClock Clock() => new FixedClock(new DateTime(2026, 12, 30, 4, 0, 0, DateTimeKind.Utc));

    [Fact]
    public void Controller_NewActivityWithTodayDeadline_EntersCommittedAndPersists()
    {
        string stateFile = Path.Combine(_dir, "state.json");
        var controller = new AppController(stateFile, Clock());
        string today = controller.State.Today.Date;

        controller.MutateVoid((_, state) => state.ActivityList.Add(new ActivityItem
        {
            Id = "a_today",
            Title = "写周报",
            Estimate = 2,
            Deadline = today,
            CreatedAt = today
        }));

        CommittedEntry? entry = controller.State.Today.Committed.FirstOrDefault(e => e.ActivityId == "a_today");
        Assert.NotNull(entry);
        Assert.Equal("写周报", entry!.Title);
        Assert.Equal(2, entry.Slots.Count);
        // 没有当前活动且计时空闲时，当前活动自动设为排在最前的未完成条目
        Assert.Equal("a_today", controller.State.Today.CurrentActivityId);

        // 已落盘：重开还在承诺表里
        var reopened = new AppController(stateFile, Clock());
        Assert.Contains(reopened.State.Today.Committed, e => e.ActivityId == "a_today");
    }

    [Fact]
    public void Controller_DeadlineMovedToTomorrow_LeavesCommitted()
    {
        string stateFile = Path.Combine(_dir, "state.json");
        var controller = new AppController(stateFile, Clock());
        string today = controller.State.Today.Date;
        string tomorrow = Stats.ShiftDate(today, 1);

        controller.MutateVoid((_, state) => state.ActivityList.Add(new ActivityItem
        {
            Id = "a_moved",
            Title = "改期限的事",
            Estimate = 1,
            Deadline = today,
            CreatedAt = today
        }));
        Assert.Contains(controller.State.Today.Committed, e => e.ActivityId == "a_moved");

        controller.MutateVoid((_, state) =>
        {
            ActivityItem activity = state.ActivityList.First(a => a.Id == "a_moved");
            activity.Deadline = tomorrow;
        });

        // 不再属于今天，且没有消耗过格数 → 移出承诺表
        Assert.DoesNotContain(controller.State.Today.Committed, e => e.ActivityId == "a_moved");
    }

    [Fact]
    public void Controller_TimerRunning_KeepsCurrentActivity()
    {
        string stateFile = Path.Combine(_dir, "state.json");
        var controller = new AppController(stateFile, Clock());
        string today = controller.State.Today.Date;

        controller.MutateVoid((_, state) => state.ActivityList.Add(new ActivityItem
        {
            Id = "a_first",
            Title = "先做这件",
            Estimate = 1,
            Deadline = today,
            CreatedAt = today
        }));
        Assert.Equal("a_first", controller.State.Today.CurrentActivityId);

        controller.MutateVoid((_, state) => state.Timer.Status = "running");
        controller.MutateVoid((_, state) => state.ActivityList.Add(new ActivityItem
        {
            Id = "a_second",
            Title = "新来的一件",
            Estimate = 1,
            Deadline = today,
            CreatedAt = today
        }));

        // 计时进行中绝不改当前活动，但新活动仍然进入今天的承诺表
        Assert.Equal("a_first", controller.State.Today.CurrentActivityId);
        Assert.Contains(controller.State.Today.Committed, e => e.ActivityId == "a_second");
    }
}
