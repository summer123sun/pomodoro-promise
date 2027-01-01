using System.Text.Json;
using PomodoroPromise.Domain;
using Xunit;

namespace PomodoroPromise.Domain.Tests;

/// <summary>
/// 导入链路回归（批次 5 审查 BUG-1 / BUG-2）：
/// 1) 带今日承诺（slot kind 是枚举）的状态导入必须成功 —— 此前用默认序列化选项
///    会把 SlotKind 写成数字，而 StateJson 的转换器只认字符串，导致导入必然失败；
/// 2) 自由文本里的反斜杠 / 引号必须按 JSON 规范转义（此前只转义双引号，
///    标题含反斜杠会让 JsonDocument.Parse 抛异常并逃到 UI 未处理异常）。
/// </summary>
public sealed class ImportRoundTripTests
{
    private static (AppService Service, AppState State, Rules Rules) Build()
    {
        Rules rules = TestData.NewRules();
        Stats stats = TestData.NewStats(rules);
        TimerEngine timer = TestData.NewTimer(rules);
        return (new AppService(rules, stats, timer), TestData.FreshState(rules), rules);
    }

    [Fact]
    public void 导入带今日承诺的状态_槽位枚举能原样往返()
    {
        (AppService service, AppState state, Rules rules) = Build();
        ActivityItem activity = TestData.AddActivity(state, rules, "写周报", 2);
        rules.CommitActivities(state, new[] { activity.Id });
        CommittedEntry committed = Assert.Single(state.Today.Committed);
        Assert.NotEmpty(committed.Slots);

        // 应用层的做法：载荷由 AppService.ToImportPayload 统一生成（内部用 StateJson.Options）
        JsonElement payload = AppService.ToImportPayload(state);
        AppState target = TestData.FreshState(rules);
        ImportResult result = service.SettingsImport(target, new ImportInput { State = payload });

        Assert.True(result.Ok);
        Assert.True(result.Imported);
        CommittedEntry imported = Assert.Single(target.Today.Committed);
        Assert.Equal(committed.ActivityId, imported.ActivityId);
        Assert.Equal(committed.Slots.Count, imported.Slots.Count);
        for (int i = 0; i < imported.Slots.Count; i++)
        {
            Assert.Equal(committed.Slots[i].Kind, imported.Slots[i].Kind);
        }
    }

    [Fact]
    public void 导入带反斜杠与引号的标题_不会解析失败()
    {
        (AppService service, AppState state, Rules rules) = Build();
        const string tricky = "C:\\路径\\\"引号\"";
        state.ActivityList.Add(new ActivityItem
        {
            Id = "a_win",
            Title = tricky,
            Estimate = 1,
            CreatedAt = rules.NowIso()
        });

        JsonElement payload = JsonSerializer.SerializeToElement(state, StateJson.Options);
        AppState target = TestData.FreshState(rules);
        ImportResult result = service.SettingsImport(target, new ImportInput { State = payload });

        Assert.True(result.Ok);
        Assert.Equal(tricky, Assert.Single(target.ActivityList).Title);
    }
}
