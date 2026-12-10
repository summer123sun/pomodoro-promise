using System.IO;
using System.Text.Json.Nodes;
using PomodoroPromise.App.Core;
using PomodoroPromise.Domain;
using Xunit;

namespace PomodoroPromise.App.Tests;

/// <summary>
/// 同步冲突提示的**驻留**行为（SPEC §14.9 + 本批修复）。
///
/// 修复前：SyncAsync() 开头无条件把提示清空，下一个同步周期就把
/// 「部分本地改动被服务端较新版本覆盖（N 处）」冲成普通「已同步 rev=N」，
/// 用户几乎看不到冲突。修复后：提示保留 15 秒窗口，窗口内的后续同步周期
/// 继续显示它；超时后才回落为普通状态。
/// </summary>
public sealed class SyncNoticeTests : IDisposable
{
    private readonly string _dir = Path.Combine(
        Path.GetTempPath(), "pp-sync-" + Guid.NewGuid().ToString("N"));

    public SyncNoticeTests() => Directory.CreateDirectory(_dir);

    public void Dispose()
    {
        try { Directory.Delete(_dir, true); } catch (Exception) { /* 清理失败不影响断言 */ }
    }

    /// <summary>假传输：第一次 push 返回一条冲突记录，之后不再产生冲突。</summary>
    private sealed class FakeTransport : ISyncTransport
    {
        private readonly Func<JsonObject> _stateProvider;

        public int PushCount { get; private set; }

        public FakeTransport(Func<JsonObject> stateProvider) => _stateProvider = stateProvider;

        public Task<(long Rev, JsonObject State)> GetStateAsync(string server, string token)
            => Task.FromResult((1L, _stateProvider()));

        public Task<(long Rev, JsonArray Changes, bool HasMore, bool Truncated)> GetChangesAsync(
            string server, string token, long since)
            => Task.FromResult((1L, new JsonArray(), false, false));

        public Task<(long Rev, JsonObject State, JsonArray Applied, JsonArray Merged, JsonArray Conflicts, JsonArray Errors)> PushAsync(
            string server, string token, long baseRev, JsonArray changes)
        {
            PushCount++;
            var conflicts = new JsonArray();
            if (PushCount == 1)
            {
                conflicts.Add(new JsonObject
                {
                    ["path"] = "settings/pomodoroMinutes",
                    ["field"] = "pomodoroMinutes",
                    ["serverTs"] = "2026-12-10T00:00:00.000Z",
                    ["clientTs"] = "2026-12-09T00:00:00.000Z"
                });
            }
            return Task.FromResult((1L, _stateProvider(), new JsonArray(), new JsonArray(), conflicts, new JsonArray()));
        }

        public void Dispose() { }
    }

    private sealed class Fixture
    {
        public AppController Controller { get; init; } = default!;
        public FakeTransport Transport { get; init; } = default!;
        public SyncCoordinator Coordinator { get; init; } = default!;
    }

    private Fixture CreateFixture(bool autoSync = true, TimeSpan? noticeWindow = null)
    {
        var controller = new AppController(Path.Combine(_dir, "state.json"));
        var transport = new FakeTransport(() => (JsonObject)JsonNode.Parse(StateJson.Serialize(controller.State))!);
        var coordinator = new SyncCoordinator(
            controller,
            new SyncConfigStore(Path.Combine(_dir, "sync.json")),
            null,
            transport,
            noticeWindow);
        coordinator.SaveConfig(new SyncConfig
        {
            Server = "http://127.0.0.1:9",
            Token = "",
            AutoSync = autoSync,
            IntervalSeconds = 10
        });
        return new Fixture { Controller = controller, Transport = transport, Coordinator = coordinator };
    }

    /// <summary>登记一条本地改动（设置项），使下一次同步会走 push。</summary>
    private static void RecordChange(AppController controller, SyncCoordinator coordinator)
    {
        string before = StateJson.Serialize(controller.State);
        JsonObject after = (JsonObject)JsonNode.Parse(before)!;
        after["settings"]!.AsObject()["pomodoroMinutes"] = 30;
        coordinator.RecordLocalChanges(before, after.ToJsonString());
    }

    [Fact]
    public async Task ConflictNotice_SurvivesNextSyncCycle()
    {
        var f = CreateFixture();
        using var coordinator = f.Coordinator;
        RecordChange(f.Controller, coordinator);

        await coordinator.SyncAsync();
        Assert.Contains("被服务端较新版本覆盖", coordinator.Status);

        // 紧接着的下一个同步周期：提示必须**仍然在**
        await coordinator.SyncAsync();
        Assert.Contains("被服务端较新版本覆盖", coordinator.Status);
        Assert.Contains("已同步 rev=", coordinator.Status);
    }

    [Fact]
    public async Task ConflictNotice_FallsBackToNormalAfterWindow()
    {
        var f = CreateFixture(noticeWindow: TimeSpan.FromMilliseconds(80));
        using var coordinator = f.Coordinator;
        RecordChange(f.Controller, coordinator);

        await coordinator.SyncAsync();
        Assert.Contains("被服务端较新版本覆盖", coordinator.Status);

        await Task.Delay(200);
        await coordinator.SyncAsync();

        Assert.DoesNotContain("被服务端较新版本覆盖", coordinator.Status);
        Assert.Contains("已同步 rev=", coordinator.Status);
    }

    [Fact]
    public async Task FocusSync_RespectsAutoSyncSwitch()
    {
        var f = CreateFixture(autoSync: false);
        using var coordinator = f.Coordinator;
        RecordChange(f.Controller, coordinator);

        coordinator.TriggerFocusSync();
        await Task.Delay(120);

        Assert.Equal(0, f.Transport.PushCount);
        Assert.DoesNotContain("已同步 rev=", coordinator.Status);
    }

    [Fact]
    public async Task FocusSync_RunsWhenAutoSyncEnabled()
    {
        var f = CreateFixture();
        using var coordinator = f.Coordinator;
        RecordChange(f.Controller, coordinator);

        coordinator.TriggerFocusSync();
        await Task.Delay(200);

        Assert.Equal(1, f.Transport.PushCount);
    }

    [Fact]
    public async Task NoPendingChange_DoesNotPush()
    {
        var f = CreateFixture();
        using var coordinator = f.Coordinator;

        await coordinator.SyncAsync();

        Assert.Equal(0, f.Transport.PushCount);
        Assert.Contains("已同步 rev=", coordinator.Status);
    }
}
