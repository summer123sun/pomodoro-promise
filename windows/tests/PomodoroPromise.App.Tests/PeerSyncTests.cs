using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.Sockets;
using System.Text;
using System.Text.Json.Nodes;
using PomodoroPromise.App.Core;
using PomodoroPromise.Domain;
using Xunit;

namespace PomodoroPromise.App.Tests;

/// <summary>
/// 对等局域网同步（阶段2）：AppController 写后时间戳/墓碑、跨日、应用合并快照，
/// 以及 PeerHttpServer 回环 HTTP（鉴权、合并、幂等、端口占用不崩、并发同步）。
/// </summary>
public class PeerSyncTests : IDisposable
{
    private const string RemoteTs = "2099-01-01T00:00:00.000Z";
    private readonly List<string> _dirs = new();

    public void Dispose()
    {
        foreach (string dir in _dirs)
        {
            try { Directory.Delete(dir, true); } catch (Exception) { }
        }
    }

    private string NewDir()
    {
        string dir = Path.Combine(Path.GetTempPath(), "pp-peer-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(dir);
        _dirs.Add(dir);
        return dir;
    }

    private static int FreePort()
    {
        var listener = new TcpListener(IPAddress.Loopback, 0);
        listener.Start();
        int port = ((IPEndPoint)listener.LocalEndpoint).Port;
        listener.Stop();
        return port;
    }

    private static JsonObject ActivityValue(string id, string title, int estimate)
    {
        return new JsonObject
        {
            ["id"] = id,
            ["title"] = title,
            ["estimate"] = estimate,
            ["deadline"] = null,
            ["unplanned"] = false,
            ["done"] = false,
            ["doneAt"] = null,
            ["createdAt"] = null,
            ["committedOn"] = null
        };
    }

    private static JsonObject Envelope(JsonObject value, string ts)
    {
        var ft = new JsonObject();
        foreach (var kv in value) ft[kv.Key] = ts;
        return new JsonObject
        {
            ["value"] = value.DeepClone(),
            ["updatedAt"] = ts,
            ["fieldUpdatedAt"] = ft
        };
    }

    private static async Task<(int Status, JsonObject Body)> PostSyncAsync(int port, string? token, JsonObject snapshot)
    {
        using var client = new HttpClient { Timeout = TimeSpan.FromSeconds(10) };
        using var request = new HttpRequestMessage(HttpMethod.Post, "http://127.0.0.1:" + port + "/api/peer/sync");
        if (token is not null)
        {
            request.Headers.TryAddWithoutValidation("Authorization", "Bearer " + token);
        }
        var payload = new JsonObject { ["snapshot"] = snapshot.DeepClone() };
        request.Content = new StringContent(payload.ToJsonString(), Encoding.UTF8, "application/json");
        using HttpResponseMessage response = await client.SendAsync(request);
        string text = await response.Content.ReadAsStringAsync();
        JsonObject body = JsonNode.Parse(text) as JsonObject ?? new JsonObject();
        return ((int)response.StatusCode, body);
    }

    [Fact]
    public void Controller_WriteStampsFields_DeleteWritesTombstone_AndReloads()
    {
        string dir = NewDir();
        string stateFile = Path.Combine(dir, "state.json");
        var controller = new AppController(stateFile);

        var baseline = (JsonObject)controller.Ledger.Meta["settings/userName"]!;
        Assert.Null(baseline["updatedAt"]);

        controller.MutateVoid((_, state) => state.Settings.UserName = "夏天");
        var userName = (JsonObject)controller.Ledger.Meta["settings/userName"]!;
        Assert.Equal("夏天", userName["value"]!["userName"]!.GetValue<string>());
        Assert.NotNull(userName["updatedAt"]);
        Assert.NotNull(((JsonObject)userName["fieldUpdatedAt"]!)["userName"]);
        Assert.Null(((JsonObject)controller.Ledger.Meta["settings/pomodoroMinutes"]!)["updatedAt"]);

        controller.MutateVoid((_, state) => state.ActivityList.Add(new ActivityItem
        {
            Id = "a_1",
            Title = "写报告",
            Estimate = 2,
            CreatedAt = controller.State.Today.Date
        }));
        var activity = (JsonObject)controller.Ledger.Meta["activityList/a_1"]!;
        Assert.Equal("写报告", activity["value"]!["title"]!.GetValue<string>());
        Assert.NotNull(activity["updatedAt"]);

        controller.MutateVoid((_, state) => state.ActivityList.Clear());
        var tombstone = (JsonObject)controller.Ledger.Meta["activityList/a_1"]!;
        Assert.Null(tombstone["value"]);
        Assert.NotNull(tombstone["updatedAt"]);
        Assert.Equal("{}", tombstone["fieldUpdatedAt"]!.ToJsonString());

        var reopened = new AppController(stateFile);
        Assert.Equal("夏天", reopened.State.Settings.UserName);
        Assert.Null(((JsonObject)reopened.Ledger.Meta["activityList/a_1"]!)["value"]);
        Assert.NotNull(((JsonObject)reopened.Ledger.Meta["settings/userName"]!)["updatedAt"]);
    }

    [Fact]
    public void Controller_DayRollover_StampsNewDayWithoutRestampingUntouchedEntities()
    {
        string dir = NewDir();
        string stateFile = Path.Combine(dir, "state.json");
        var day1 = new FixedClock(new DateTime(2026, 12, 3, 2, 0, 0, DateTimeKind.Utc));
        var controller1 = new AppController(stateFile, day1);
        Assert.Equal("2026-12-03", controller1.State.Today.Date);

        var day2 = new FixedClock(new DateTime(2026, 12, 4, 2, 0, 0, DateTimeKind.Utc));
        var controller2 = new AppController(stateFile, day2);
        Assert.Equal("2026-12-04", controller2.State.Today.Date);
        var dateEnv = (JsonObject)controller2.Ledger.Meta["today/date"]!;
        Assert.Equal("2026-12-04", dateEnv["value"]!["date"]!.GetValue<string>());
        Assert.Equal("2026-12-04T02:00:00.000Z", dateEnv["updatedAt"]!.GetValue<string>());
        Assert.Null(((JsonObject)controller2.Ledger.Meta["settings/userName"]!)["updatedAt"]);
    }

    [Fact]
    public void Controller_ApplyPeerSnapshot_MergesAndPreservesNotesTimer()
    {
        string dir = NewDir();
        string stateFile = Path.Combine(dir, "state.json");
        var controller = new AppController(stateFile);
        controller.MutateVoid((_, state) =>
        {
            state.Today.Notes = "# 今日笔记";
            state.Timer.Status = "running";
            state.Timer.RemainingSeconds = 123;
            state.Settings.UserName = "本地";
            state.ActivityList.Add(new ActivityItem { Id = "a_local", Title = "本地活动", Estimate = 2 });
        });

        JsonObject localSnapshot = controller.SnapshotForSync();
        var remote = (JsonObject)localSnapshot.DeepClone();
        remote["settings/userName"] = Envelope(new JsonObject { ["userName"] = "夏天" }, RemoteTs);
        remote["activityList/a_remote"] = Envelope(ActivityValue("a_remote", "远端活动", 3), RemoteTs);
        remote["activityList/a_local"] = new JsonObject
        {
            ["value"] = null,
            ["updatedAt"] = RemoteTs,
            ["fieldUpdatedAt"] = new JsonObject()
        };

        JsonObject merged = SymmetricMerge.MergeSnapshots(localSnapshot, remote);
        controller.ApplyPeerSnapshot(merged);

        Assert.Equal("夏天", controller.State.Settings.UserName);
        Assert.Contains(controller.State.ActivityList, a => a.Id == "a_remote");
        Assert.DoesNotContain(controller.State.ActivityList, a => a.Id == "a_local");
        Assert.Equal("# 今日笔记", controller.State.Today.Notes);
        Assert.Equal("running", controller.State.Timer.Status);
        Assert.Equal(123, controller.State.Timer.RemainingSeconds);
        Assert.Equal(SymmetricMerge.CanonicalValue(merged), SymmetricMerge.CanonicalValue(controller.SnapshotForSync()));
        Assert.NotEqual("", controller.Ledger.LastSyncAt);

        JsonObject remoteBefore = (JsonObject)controller.SnapshotForSync()["activityList/a_remote"]!.DeepClone();
        controller.MutateVoid((_, state) => state.Settings.PomodoroMinutes = 30);
        JsonObject remoteAfter = (JsonObject)controller.SnapshotForSync()["activityList/a_remote"]!;
        Assert.Equal(SymmetricMerge.CanonicalValue(remoteBefore), SymmetricMerge.CanonicalValue(remoteAfter));
    }

    [Fact]
    public async Task Server_PingAuthMergeAndIdempotence()
    {
        string dir = NewDir();
        var controller = new AppController(Path.Combine(dir, "state.json"));
        using var coordinator = new SyncCoordinator(controller, action => action());
        int port = FreePort();
        coordinator.ApplyConfig(port, "pair-token", true);
        Assert.True(coordinator.Listening);
        Assert.Contains("正在监听", coordinator.Status);
        Assert.NotEqual("未监听", coordinator.AddressSummary());

        using (var client = new HttpClient { Timeout = TimeSpan.FromSeconds(10) })
        {
            using HttpResponseMessage ping = await client.GetAsync("http://127.0.0.1:" + port + "/api/peer/ping");
            Assert.Equal(HttpStatusCode.OK, ping.StatusCode);
            JsonObject pingBody = (JsonObject)JsonNode.Parse(await ping.Content.ReadAsStringAsync())!;
            Assert.True(pingBody["ok"]!.GetValue<bool>());
            Assert.Equal("pomodoro-promise", pingBody["app"]!.GetValue<string>());
            Assert.Equal(1, pingBody["protocol"]!.GetValue<int>());
        }

        var remote = new JsonObject
        {
            ["settings/userName"] = Envelope(new JsonObject { ["userName"] = "夏天" }, RemoteTs),
            ["activityList/a_remote"] = Envelope(ActivityValue("a_remote", "远端活动", 3), RemoteTs)
        };

        var (unauthorized, unauthorizedBody) = await PostSyncAsync(port, null, remote);
        Assert.Equal(401, unauthorized);
        Assert.False(unauthorizedBody["ok"]!.GetValue<bool>());

        var (wrongToken, _) = await PostSyncAsync(port, "wrong", remote);
        Assert.Equal(401, wrongToken);

        var (ok1, body1) = await PostSyncAsync(port, "pair-token", remote);
        Assert.Equal(200, ok1);
        Assert.True(body1["ok"]!.GetValue<bool>());
        var snapshot1 = (JsonObject)body1["snapshot"]!;
        Assert.Equal("夏天", snapshot1["settings/userName"]!["value"]!["userName"]!.GetValue<string>());
        Assert.True(snapshot1.ContainsKey("settings/pomodoroMinutes"));
        Assert.True(snapshot1.ContainsKey("activityList/a_remote"));
        Assert.Equal("夏天", controller.State.Settings.UserName);
        Assert.Contains(controller.State.ActivityList, a => a.Id == "a_remote");
        Assert.Equal(SymmetricMerge.CanonicalValue(snapshot1), SymmetricMerge.CanonicalValue(controller.SnapshotForSync()));
        Assert.Contains("已与对端同步", coordinator.Status);

        var (ok2, body2) = await PostSyncAsync(port, "pair-token", remote);
        Assert.Equal(200, ok2);
        Assert.Equal(SymmetricMerge.CanonicalValue(snapshot1), SymmetricMerge.CanonicalValue(body2["snapshot"]!));
    }

    [Fact]
    public async Task Server_ConcurrentSyncRequests_AllMerge()
    {
        string dir = NewDir();
        var controller = new AppController(Path.Combine(dir, "state.json"));
        using var coordinator = new SyncCoordinator(controller, action => action());
        int port = FreePort();
        coordinator.ApplyConfig(port, "pair-token", true);
        Assert.True(coordinator.Listening);

        var requests = new List<JsonObject>
        {
            new() { ["settings/shortBreakMinutes"] = Envelope(new JsonObject { ["shortBreakMinutes"] = 7 }, RemoteTs) },
            new() { ["settings/longBreakMinutes"] = Envelope(new JsonObject { ["longBreakMinutes"] = 31 }, RemoteTs) },
            new() { ["settings/longBreakEvery"] = Envelope(new JsonObject { ["longBreakEvery"] = 5 }, RemoteTs) },
            new() { ["settings/bufferDays"] = Envelope(new JsonObject { ["bufferDays"] = 12 }, RemoteTs) },
            new() { ["settings/soundEnabled"] = Envelope(new JsonObject { ["soundEnabled"] = false }, RemoteTs) }
        };

        var tasks = requests.Select(snapshot => PostSyncAsync(port, "pair-token", snapshot)).ToArray();
        var results = await Task.WhenAll(tasks);
        foreach (var result in results)
        {
            Assert.Equal(200, result.Status);
            Assert.True(result.Body["ok"]!.GetValue<bool>());
        }

        Assert.Equal(7, controller.State.Settings.ShortBreakMinutes);
        Assert.Equal(31, controller.State.Settings.LongBreakMinutes);
        Assert.Equal(5, controller.State.Settings.LongBreakEvery);
        Assert.Equal(12, controller.State.Settings.BufferDays);
        Assert.False(controller.State.Settings.SoundEnabled);
        JsonObject finalSnapshot = controller.SnapshotForSync();
        Assert.True(finalSnapshot.ContainsKey("settings/bufferDays"));
    }

    [Fact]
    public void Server_PortInUse_ReportsFailureWithoutThrowing_AndDisabledClosesListener()
    {
        string dir = NewDir();
        int port = FreePort();
        var blockers = new List<TcpListener>();
        try
        {
            // 监听改为逐个私有网段地址绑定，因此占用要落在实际候选地址上
            foreach (IPAddress address in PeerHttpServer.BindCandidates())
            {
                var blocker = new TcpListener(address, port);
                try
                {
                    blocker.Start();
                    blockers.Add(blocker);
                }
                catch (SocketException)
                {
                    // 该地址上端口不可用，忽略
                }
            }
            Assert.NotEmpty(blockers);

            var controller = new AppController(Path.Combine(dir, "state.json"));
            using var coordinator = new SyncCoordinator(controller, action => action());
            coordinator.ApplyConfig(port, "pair-token", true);
            Assert.False(coordinator.Listening);
            Assert.Contains("开启监听失败", coordinator.Status);
            Assert.Equal("未监听", coordinator.AddressSummary());

            coordinator.ApplyConfig(FreePort(), "pair-token", false);
            Assert.False(coordinator.Listening);
            Assert.Contains("已关闭", coordinator.Status);
        }
        finally
        {
            foreach (var blocker in blockers)
            {
                try { blocker.Stop(); } catch (Exception) { }
            }
        }
    }
}
