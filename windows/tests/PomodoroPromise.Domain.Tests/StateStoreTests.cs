using System.IO;
using System.Text;
using PomodoroPromise.Domain;
using Xunit;

namespace PomodoroPromise.Domain.Tests;

/// <summary>
/// 状态存储层测试（新增）：原子写 + 损坏恢复 + 日切归档。
/// </summary>
public class StateStoreTests : IDisposable
{
    private readonly string _dir;

    public StateStoreTests()
    {
        _dir = Path.Combine(Path.GetTempPath(), "pp-store-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(_dir);
    }

    public void Dispose()
    {
        try
        {
            if (Directory.Exists(_dir)) Directory.Delete(_dir, true);
        }
        catch (Exception)
        {
            // 清理失败不影响断言结果
        }
    }

    private string DataFile => Path.Combine(_dir, "state.json");

    [Fact]
    public void 原子写_写完不留临时文件()
    {
        Rules rules = TestData.NewRules();
        var store = new StateStore(DataFile, TestData.Clock());
        AppState state = rules.CreateInitialState();

        store.Save(state);

        Assert.True(File.Exists(DataFile));
        Assert.False(File.Exists(DataFile + ".tmp"));
    }

    [Fact]
    public void 原子写_覆盖已有文件后仍是合法JSON()
    {
        Rules rules = TestData.NewRules();
        var store = new StateStore(DataFile, TestData.Clock());
        AppState state = rules.CreateInitialState();

        store.Save(state);
        state.Settings.UserName = "小明";
        store.Save(state);

        string text = File.ReadAllText(DataFile, Encoding.UTF8);
        AppState reloaded = StateJson.Deserialize(text);
        Assert.Equal("小明", reloaded.Settings.UserName);
        Assert.False(File.Exists(DataFile + ".tmp"));
    }

    [Fact]
    public void 往返_保存后重新加载得到等价状态()
    {
        Rules rules = TestData.NewRules();
        var store = new StateStore(DataFile, TestData.Clock());
        AppState state = rules.CreateInitialState();

        ActivityItem activity = TestData.AddActivity(state, rules, "客厅整洁", 3);
        rules.CommitActivities(state, new[] { activity.Id });
        state.Today.PomodorosCompleted = 2;
        state.Today.Notes = "# 今天\n- 记了一笔";

        store.Save(state);

        var reloaded = new StateStore(DataFile, TestData.Clock()).Load();
        Assert.NotNull(reloaded);
        Assert.Equal(2, reloaded!.Today.PomodorosCompleted);
        Assert.Single(reloaded.Today.Committed);
        Assert.Equal(3, reloaded.Today.Committed[0].Slots.Count);
        Assert.Equal("# 今天\n- 记了一笔", reloaded.Today.Notes);
        Assert.Equal("客厅整洁", reloaded.ActivityList[0].Title);
    }

    [Fact]
    public void 损坏恢复_文件损坏时备份并以初始状态启动()
    {
        Rules rules = TestData.NewRules();
        var store = new StateStore(DataFile, TestData.Clock());

        File.WriteAllText(DataFile, "{ this is not json ", Encoding.UTF8);

        AppState? loaded = store.Load();

        Assert.Null(loaded);                                     // 以初始状态启动
        Assert.False(File.Exists(DataFile));                      // 原文件已被移走
        Assert.NotNull(store.LastCorruptBackupPath);
        Assert.True(File.Exists(store.LastCorruptBackupPath!));  // 备份文件存在
        Assert.StartsWith(DataFile + ".corrupt-", store.LastCorruptBackupPath);
    }

    [Fact]
    public void 文件不存在时读取返回空()
    {
        var store = new StateStore(DataFile, TestData.Clock());
        Assert.Null(store.Load());
    }

    [Fact]
    public void 日切_跨自然日昨日归档今日待办清空()
    {
        Rules rules = TestData.NewRules();
        var store = new StateStore(DataFile, TestData.Clock());
        AppState state = rules.CreateInitialState();

        ActivityItem activity = TestData.AddActivity(state, rules, "昨日活动", 2);
        rules.CommitActivities(state, new[] { activity.Id });
        state.Today.PomodorosCompleted = 3;
        state.Today.Date = TestData.DaysAgo(TestData.Clock(), 1);

        bool changed = rules.EnsureCurrentDay(state);
        store.Save(state);

        Assert.True(changed);
        Assert.Single(state.Records);
        Assert.Equal(3, state.Records[0].Pomodoros);
        Assert.Empty(state.Today.Committed);
        Assert.Equal(rules.LocalDate(), state.Today.Date);
        Assert.Equal(0, state.Timer.VoidedCount);

        AppState? reloaded = new StateStore(DataFile, TestData.Clock()).Load();
        Assert.NotNull(reloaded);
        Assert.Single(reloaded!.Records);
    }
}
