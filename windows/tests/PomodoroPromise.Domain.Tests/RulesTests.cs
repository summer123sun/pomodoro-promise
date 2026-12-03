using PomodoroPromise.Domain;
using Xunit;

namespace PomodoroPromise.Domain.Tests;

/// <summary>
/// 移植自 server/__tests__/rules.test.js（12 个用例，同输入同期望值）。
/// </summary>
public class RulesTests
{
    // ---------------- R1 原子性 ----------------

    [Fact]
    public void R1_放弃番茄钟_该钟作废计数不变作废计数加一()
    {
        Rules rules = TestData.NewRules();
        TimerEngine timer = TestData.NewTimer(rules);
        AppState state = TestData.FreshState(rules);

        ActivityItem activity = TestData.AddActivity(state, rules, "客厅整洁", 3);
        CommittedEntry entry = TestData.CommitOne(state, rules, activity);
        state.Today.CurrentActivityId = activity.Id;

        timer.StartTimer(state, new TimerInput { Kind = "focus", Minutes = 25, ActivityId = activity.Id });
        Assert.Equal("running", state.Timer.Status);
        Assert.Equal(0, state.Today.PomodorosCompleted);

        timer.StopTimer(state);

        Assert.Equal(0, state.Today.PomodorosCompleted);      // 作废的钟不得计入番茄数
        Assert.Equal(1, state.Timer.VoidedCount);              // 作废计数应 +1
        Assert.Equal("idle", state.Timer.Status);
        Assert.Equal(0, entry.Slots.Count(s => s.Filled));     // 不得画 X
        Assert.False(state.Today.PomodorosByMinutes.ContainsKey("25")); // 不得进入分桶统计
    }

    [Fact]
    public void R1_R3_中途停下_暂停后放弃半截钟不计入统计()
    {
        Rules rules = TestData.NewRules();
        TimerEngine timer = TestData.NewTimer(rules);
        AppState state = TestData.FreshState(rules);

        ActivityItem activity = TestData.AddActivity(state, rules, "打电话订票", 2);
        TestData.CommitOne(state, rules, activity);
        state.Today.CurrentActivityId = activity.Id;

        timer.StartTimer(state, new TimerInput { Kind = "focus", Minutes = 25, ActivityId = activity.Id });
        timer.PauseTimer(state);
        timer.StopTimer(state);

        Assert.Equal(0, state.Today.PomodorosCompleted);
        Assert.Equal(1, state.Timer.VoidedCount);
        Assert.Empty(state.Today.PomodorosByMinutes); // 记录中不得存在小于完整长度的 focus 记录
    }

    // ---------------- R6 重估序列 ----------------

    [Fact]
    public void R6_方格填满未完成追加圆圈_圆圈填满未完成追加三角形()
    {
        Rules rules = TestData.NewRules();
        TimerEngine timer = TestData.NewTimer(rules);
        AppState state = TestData.FreshState(rules);

        ActivityItem activity = TestData.AddActivity(state, rules, "写季度报告", 2);
        CommittedEntry entry = TestData.CommitOne(state, rules, activity);
        state.Today.CurrentActivityId = activity.Id;

        Assert.Equal(2, entry.Slots.Count);
        Assert.All(entry.Slots, s => Assert.Equal(SlotKind.Box, s.Kind));

        // 第一次画 X：还有空方格，不触发重估
        timer.StartTimer(state, new TimerInput { Kind = "focus", Minutes = 25, ActivityId = activity.Id });
        TestData.ForceElapsed(state, new FixedClock(TestData.FixedUtc));
        timer.SettleIfDue(state);
        Assert.Equal(0, entry.ReestimateLevel);               // 仍有空方格时不应重估
        Assert.Equal(1, entry.Slots.Count(s => s.Filled));

        // 第二次画 X：方格填满且未完成 → 圆圈
        timer.StartTimer(state, new TimerInput { Kind = "focus", Minutes = 25, ActivityId = activity.Id });
        TestData.ForceElapsed(state, new FixedClock(TestData.FixedUtc));
        timer.SettleIfDue(state);
        Assert.Equal(1, entry.ReestimateLevel);               // 方格填满后应进入二次预估
        Assert.NotNull(entry.PendingReestimate);               // 应挂起重估请求
        Assert.Equal("circle", entry.PendingReestimate!.Next);

        // 应用重估（数量 = 二次预估的数目）
        var res = rules.ApplyReestimate(state, activity.Id, 2);
        Assert.Equal(2, res.Added);
        Assert.Equal("circle", res.Kind);
        Assert.Equal(2, entry.Slots.Count(s => s.Kind == SlotKind.Circle));
        Assert.Null(entry.PendingReestimate);

        // 画满圆圈 → 三角形
        for (int i = 0; i < 2; i++)
        {
            timer.StartTimer(state, new TimerInput { Kind = "focus", Minutes = 25, ActivityId = activity.Id });
            TestData.ForceElapsed(state, new FixedClock(TestData.FixedUtc));
            timer.SettleIfDue(state);
        }
        Assert.Equal(2, entry.ReestimateLevel);               // 圆圈填满后应进入三次预估
        Assert.Equal("triangle", entry.PendingReestimate!.Next);

        rules.ApplyReestimate(state, activity.Id, 1);
        Assert.Equal(1, entry.Slots.Count(s => s.Kind == SlotKind.Triangle));

        // 三角形填满仍未完成 → 提示拆分活动
        timer.StartTimer(state, new TimerInput { Kind = "focus", Minutes = 25, ActivityId = activity.Id });
        TestData.ForceElapsed(state, new FixedClock(TestData.FixedUtc));
        timer.SettleIfDue(state);
        Assert.True(entry.NeedsSplit);                         // 三次预估仍不够应提示拆分活动
        Assert.Null(entry.PendingReestimate);
    }

    [Fact]
    public void R6_重估数量等于二次预估的数目_不是固定一()
    {
        Rules rules = TestData.NewRules();
        TimerEngine timer = TestData.NewTimer(rules);
        AppState state = TestData.FreshState(rules);

        ActivityItem activity = TestData.AddActivity(state, rules, "重构模块", 1);
        CommittedEntry entry = TestData.CommitOne(state, rules, activity);
        state.Today.CurrentActivityId = activity.Id;

        timer.StartTimer(state, new TimerInput { Kind = "focus", Minutes = 25, ActivityId = activity.Id });
        TestData.ForceElapsed(state, new FixedClock(TestData.FixedUtc));
        timer.SettleIfDue(state);
        Assert.Equal("circle", entry.PendingReestimate!.Next);

        var res = rules.ApplyReestimate(state, activity.Id, 3);
        Assert.Equal(3, res.Added);
        Assert.Equal(3, entry.Slots.Count(s => s.Kind == SlotKind.Circle));
    }

    // ---------------- R12 预估误差符号 ----------------

    [Fact]
    public void R12_低估为负高估为正()
    {
        Rules rules = TestData.NewRules();
        TimerEngine timer = TestData.NewTimer(rules);
        AppState state = TestData.FreshState(rules);

        // 活动A：预估 3 格，实际用 5 格 → 低估 -2
        ActivityItem a = TestData.AddActivity(state, rules, "活动A", 3);
        CommittedEntry ea = TestData.CommitOne(state, rules, a);
        state.Today.CurrentActivityId = a.Id;
        rules.ApplyReestimate(state, a.Id, 2);
        for (int i = 0; i < 5; i++)
        {
            timer.StartTimer(state, new TimerInput { Kind = "focus", Minutes = 25, ActivityId = a.Id });
            TestData.ForceElapsed(state, new FixedClock(TestData.FixedUtc));
            timer.SettleIfDue(state);
        }
        rules.FinishActivity(state, a.Id);

        // 活动B：预估 4 格，实际用 1 格 → 高估 +3
        ActivityItem b = TestData.AddActivity(state, rules, "活动B", 4);
        rules.CommitActivities(state, new[] { b.Id });
        CommittedEntry eb = state.Today.Committed.First(e => e.ActivityId == b.Id);
        state.Today.CurrentActivityId = b.Id;
        timer.StartTimer(state, new TimerInput { Kind = "focus", Minutes = 25, ActivityId = b.Id });
        TestData.ForceElapsed(state, new FixedClock(TestData.FixedUtc));
        timer.SettleIfDue(state);
        rules.FinishActivity(state, b.Id);

        int err = Rules.ComputeEstimateError(state.Today.Committed);
        Assert.Equal(1, err);                                 // 总误差 = -2 + 3 = 1
        Assert.Equal(5, Rules.ConsumedSlots(ea));
        Assert.Equal(1, Rules.ConsumedSlots(eb));
    }

    [Fact]
    public void R12_重估次数等于出现圆圈或三角形的活动条数()
    {
        Rules rules = TestData.NewRules();
        TimerEngine timer = TestData.NewTimer(rules);
        AppState state = TestData.FreshState(rules);

        ActivityItem a = TestData.AddActivity(state, rules, "活动A", 1);
        TestData.CommitOne(state, rules, a);
        state.Today.CurrentActivityId = a.Id;
        timer.StartTimer(state, new TimerInput { Kind = "focus", Minutes = 25, ActivityId = a.Id });
        TestData.ForceElapsed(state, new FixedClock(TestData.FixedUtc));
        timer.SettleIfDue(state);
        rules.ApplyReestimate(state, a.Id, 1);

        ActivityItem b = TestData.AddActivity(state, rules, "活动B", 2);
        rules.CommitActivities(state, new[] { b.Id });

        Assert.Equal(1, Rules.CountReestimates(state.Today.Committed)); // 只有活动A发生过重估
    }

    // ---------------- R5 预估校验 ----------------

    [Fact]
    public void R5_预估值必须是整数且小于一记零()
    {
        Rules rules = TestData.NewRules();

        Assert.Equal(0, rules.ValidateEstimate(0));
        Assert.Equal(3, rules.ValidateEstimate(3));

        RuleError e1 = Assert.Throws<RuleError>(() => rules.ValidateEstimate(1.5));
        Assert.Contains("整数", e1.Message);

        RuleError e2 = Assert.Throws<RuleError>(() => rules.ValidateEstimate(-1));
        Assert.Contains("小于 0", e2.Message);
    }

    // ---------------- R4 计数口径 ----------------

    [Fact]
    public void R4_不同长度的番茄钟分桶统计不合并比较()
    {
        Rules rules = TestData.NewRules();
        TimerEngine timer = TestData.NewTimer(rules);
        AppState state = TestData.FreshState(rules);

        ActivityItem activity = TestData.AddActivity(state, rules, "晨间事务", 1);
        TestData.CommitOne(state, rules, activity);
        state.Today.CurrentActivityId = activity.Id;

        // 25 分钟专注钟
        timer.StartTimer(state, new TimerInput { Kind = "focus", Minutes = 25, ActivityId = activity.Id });
        TestData.ForceElapsed(state, new FixedClock(TestData.FixedUtc));
        timer.SettleIfDue(state);
        Assert.Equal(1, state.Today.PomodorosByMinutes["25"]);
        Assert.Equal(1, state.Today.PomodorosCompleted);

        // 40 分钟事务钟：进 40 桶，不进 25 桶，不计入鼓
        timer.StartTimer(state, new TimerInput { Kind = "transaction", Minutes = 40 });
        TestData.ForceElapsed(state, new FixedClock(TestData.FixedUtc));
        timer.SettleIfDue(state);
        Assert.Equal(1, state.Today.PomodorosByMinutes["40"]);
        Assert.Equal(1, state.Today.PomodorosCompleted);     // 40 分钟事务钟不得计入标准长度番茄数
    }

    // ---------------- R7/R8/R9 中断标记 ----------------

    [Fact]
    public void R7_R8_R9_中断只做标记计时继续跑()
    {
        Rules rules = TestData.NewRules();
        TimerEngine timer = TestData.NewTimer(rules);
        AppState state = TestData.FreshState(rules);

        ActivityItem activity = TestData.AddActivity(state, rules, "写代码", 3);
        CommittedEntry entry = TestData.CommitOne(state, rules, activity);
        state.Today.CurrentActivityId = activity.Id;

        timer.StartTimer(state, new TimerInput { Kind = "focus", Minutes = 25, ActivityId = activity.Id });
        string? before = state.Timer.EndsAt;

        rules.MarkInterruption(state, new MarkInput
        {
            Type = JsonDoc("internal"), Title = JsonDoc("想喝水"), Place = JsonDoc("today")
        });
        Assert.Single(entry.InternalMarks);                   // 内部中断应记撇号
        Assert.Single(state.Today.UnplannedUrgent);            // 事项应落在计划外紧急区
        Assert.Equal(before, state.Timer.EndsAt);              // 中断不得打断计时（R9）
        Assert.Equal("running", state.Timer.Status);

        rules.MarkInterruption(state, new MarkInput
        {
            Type = JsonDoc("external"), Title = JsonDoc("电话比娜"), Place = JsonDoc("list")
        });
        Assert.Single(entry.ExternalMarks);                   // 外部中断应记减号
        Assert.NotNull(state.ActivityList.FirstOrDefault(a => a.Unplanned)); // 外部中断事项应写入活动清单并标 U
        Assert.Equal("running", state.Timer.Status);
    }

    // ---------------- R14 当下清单二进制 ----------------

    [Fact]
    public void R14_任一时刻只有一个当前活动()
    {
        Rules rules = TestData.NewRules();
        AppState state = TestData.FreshState(rules);

        ActivityItem a = TestData.AddActivity(state, rules, "活动A", 1);
        ActivityItem b = TestData.AddActivity(state, rules, "活动B", 1);
        rules.CommitActivities(state, new[] { a.Id, b.Id });

        rules.PickActivity(state, a.Id);
        Assert.Equal(a.Id, state.Today.CurrentActivityId);
        rules.PickActivity(state, b.Id);
        Assert.Equal(b.Id, state.Today.CurrentActivityId);
    }

    // ---------------- G4 惰性日切 ----------------

    [Fact]
    public void G4_跨自然日昨日归档进记录今日待办清空()
    {
        Rules rules = TestData.NewRules();
        TimerEngine timer = TestData.NewTimer(rules);
        AppState state = TestData.FreshState(rules);

        ActivityItem activity = TestData.AddActivity(state, rules, "昨日活动", 2);
        TestData.CommitOne(state, rules, activity);
        state.Today.CurrentActivityId = activity.Id;
        timer.StartTimer(state, new TimerInput { Kind = "focus", Minutes = 25, ActivityId = activity.Id });
        TestData.ForceElapsed(state, new FixedClock(TestData.FixedUtc));
        timer.SettleIfDue(state);
        Assert.Equal(1, state.Today.PomodorosCompleted);

        // 把今天改成昨天
        string yesterday = TestData.DaysAgo(new FixedClock(TestData.FixedUtc), 1);
        state.Today.Date = yesterday;
        rules.EnsureCurrentDay(state);

        Assert.Single(state.Records);                        // 昨日应归档成一条记录
        Assert.Equal(yesterday, state.Records[0].Date);
        Assert.Equal(1, state.Records[0].Pomodoros);
        Assert.Empty(state.Today.Committed);                 // 今日待办应重建为空
        Assert.Equal(0, state.Today.PomodorosCompleted);
        Assert.Equal(rules.LocalDate(), state.Today.Date);
    }

    // ---------------- 惰性结算 ----------------

    [Fact]
    public void 惰性结算_前端未调ack时读请求也会完成结算()
    {
        Rules rules = TestData.NewRules();
        TimerEngine timer = TestData.NewTimer(rules);
        AppState state = TestData.FreshState(rules);

        ActivityItem activity = TestData.AddActivity(state, rules, "惰性结算", 2);
        CommittedEntry entry = TestData.CommitOne(state, rules, activity);
        state.Today.CurrentActivityId = activity.Id;

        timer.StartTimer(state, new TimerInput { Kind = "focus", Minutes = 25, ActivityId = activity.Id });
        TestData.ForceElapsed(state, new FixedClock(TestData.FixedUtc));

        Assert.Equal(0, state.Today.PomodorosCompleted);     // 结算前不得计数
        Assert.True(timer.SettleIfDue(state));
        Assert.Equal(1, state.Today.PomodorosCompleted);     // 惰性结算必须补上计数
        Assert.Equal(1, entry.Slots.Count(s => s.Filled));    // 惰性结算必须补上画 X
    }

    // ---------------- 测试辅助 ----------------

    private static System.Text.Json.JsonElement JsonDoc(string value)
    {
        return System.Text.Json.JsonDocument.Parse("\"" + value + "\"").RootElement.Clone();
    }
}
