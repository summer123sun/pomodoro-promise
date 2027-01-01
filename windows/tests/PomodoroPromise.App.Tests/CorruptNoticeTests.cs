using System;
using System.IO;
using System.Text;
using PomodoroPromise.App.Core;
using PomodoroPromise.Domain;
using Xunit;

namespace PomodoroPromise.App.Tests;

/// <summary>
/// SPEC §13.3 损坏恢复：状态文件解析失败 → 备份为 state.json.corrupt-&lt;epochMs&gt; →
/// 以初始状态启动 → **在界面明确提示**。
/// 这里守护最后那半句的可测接缝：AppController 必须把备份路径变成界面提示文案，
/// 且提示驻留整个会话（不被后续写操作清掉，否则用户根本看不到）。
/// </summary>
public sealed class CorruptNoticeTests : IDisposable
{
    private readonly string _dir = Path.Combine(
        Path.GetTempPath(), "pp-corrupt-" + Guid.NewGuid().ToString("N"));

    public CorruptNoticeTests() => Directory.CreateDirectory(_dir);

    public void Dispose()
    {
        try { Directory.Delete(_dir, true); } catch (Exception) { /* 清理失败不影响断言 */ }
    }

    private string DataFile => Path.Combine(_dir, "state.json");

    /// <summary>固定时钟：2026-12-30T04:00:00Z（备份文件名里的 epochMs 由此确定）。</summary>
    private static FixedClock Clock() => new FixedClock(new DateTime(2026, 12, 30, 4, 0, 0, DateTimeKind.Utc));

    [Fact]
    public void Controller_CorruptStateFile_BacksUpAndExposesNotice()
    {
        File.WriteAllText(DataFile, "{ this is not json ", Encoding.UTF8);

        var controller = new AppController(DataFile, Clock());

        // 备份文件存在，路径符合 state.json.corrupt-<epochMs> 约定
        Assert.NotNull(controller.CorruptBackupPath);
        Assert.True(File.Exists(controller.CorruptBackupPath!));
        Assert.StartsWith(DataFile + ".corrupt-", controller.CorruptBackupPath);

        // 界面提示文案包含备份路径，且是明确的中文提示
        Assert.Contains("状态文件损坏", controller.CorruptNotice);
        Assert.Contains(controller.CorruptBackupPath!, controller.CorruptNotice);
    }

    [Fact]
    public void Controller_HealthyStateFile_HasNoCorruptNotice()
    {
        var controller = new AppController(DataFile, Clock());

        Assert.Null(controller.CorruptBackupPath);
        Assert.Equal("", controller.CorruptNotice);
    }

    [Fact]
    public void Controller_CorruptNotice_SurvivesLaterMutations()
    {
        File.WriteAllText(DataFile, "{ broken", Encoding.UTF8);
        var controller = new AppController(DataFile, Clock());
        string notice = controller.CorruptNotice;
        Assert.NotEqual("", notice);

        // 之后发生写操作与状态提示，损坏提示都必须还在
        controller.MutateVoid((_, state) => state.ActivityList.Add(new ActivityItem
        {
            Id = "a_after_corrupt",
            Title = "写周报",
            Estimate = 1,
            CreatedAt = "2026-12-30"
        }));
        controller.SetStatus("设置已保存");

        Assert.Equal(notice, controller.CorruptNotice);
    }
}
