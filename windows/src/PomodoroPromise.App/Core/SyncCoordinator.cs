using System.Text.Json.Nodes;
using System.Windows.Threading;
using PomodoroPromise.Domain;

namespace PomodoroPromise.App.Core;

/// <summary>
/// 同步编排：推送本地改动 -> 拉取服务端增量 -> 合并回本地。
///
/// 规则（SPEC §14.9 / §14.16）：
///   - 未配置服务器地址时**完全不影响**现有行为（纯离线）。
///   - 拉取**必须**走增量端点（since = lastRev），不得用全量拉取冒充增量。
///   - 合并规则与服务端完全一致（SyncMerger），裁决以服务端为准。
///   - 冲突（服务端值覆盖了本地改动）要提示用户，并且**提示要留住**：
///     冲突提示保留 15 秒窗口，窗口内的后续同步周期**不得**把提示冲掉
///     （本批修复：此前每次同步开头无条件清空提示，用户几乎看不到冲突）。
/// </summary>
public sealed class SyncCoordinator : IDisposable
{
    /// <summary>冲突 / 拒绝提示的保留窗口（秒）。</summary>
    public const double NoticeHoldSeconds = 15;

    private readonly AppController _controller;
    private readonly SyncConfigStore _store;
    private readonly ISyncTransport _transport;
    private readonly Dispatcher _dispatcher;
    private readonly TimeSpan _noticeWindow;
    private DispatcherTimer? _timer;
    private DispatcherTimer? _noticeTimer;
    private bool _busy;

    /// <summary>最近一次 push 的冲突 / 拒绝提示（比「已同步」优先显示）</summary>
    private string _lastPushNotice = "";

    /// <summary>提示的到期时刻（UTC）。</summary>
    private DateTime _noticeExpiresAtUtc = DateTime.MinValue;

    public SyncCoordinator(
        AppController controller,
        SyncConfigStore? store = null,
        Dispatcher? dispatcher = null,
        ISyncTransport? transport = null,
        TimeSpan? noticeWindow = null)
    {
        _controller = controller;
        _store = store ?? new SyncConfigStore();
        _transport = transport ?? new SyncClient();
        _dispatcher = dispatcher ?? Dispatcher.CurrentDispatcher;
        _noticeWindow = noticeWindow ?? TimeSpan.FromSeconds(NoticeHoldSeconds);
        Config = _store.Load();
    }

    public SyncConfig Config { get; private set; }

    /// <summary>最近一次同步的说明（成功 / 失败 / 冲突摘要）。</summary>
    public string Status { get; private set; } = "未启用同步";

    public event EventHandler? StatusChanged;

    public bool Configured => Config.Configured;

    public int PendingCount => Config.Pending?.Count ?? 0;

    public long LastRev => Config.LastRev;

    public string LastSyncAt => Config.LastSyncAt;

    /// <summary>保存设置页改过的配置。</summary>
    public void SaveConfig(SyncConfig config)
    {
        Config = config;
        _store.Save(Config);
        _controller.SyncCaptureEnabled = Configured;
        ApplyTimer();
        SetStatus(Configured ? "同步已配置，等待下一次自动同步" : "未配置服务端地址（纯离线）");
    }

    /// <summary>本地写操作后登记改动（字段级 LWW 的客户端侧输入）。</summary>
    public void RecordLocalChanges(string beforeJson, string afterJson)
    {
        if (!Configured) return;
        try
        {
            var before = JsonNode.Parse(beforeJson);
            var after = JsonNode.Parse(afterJson);
            var (changes, meta) = SyncMerger.StampDiff(before, after, NowIso());
            if (changes.Count == 0) return;
            foreach (var change in changes)
            {
                Config.Pending.Add(new JsonObject
                {
                    ["path"] = change.Path,
                    ["value"] = change.Value?.DeepClone(),
                    ["updatedAt"] = change.UpdatedAt,
                    ["fieldUpdatedAt"] = change.FieldUpdatedAt.DeepClone()
                });
            }
            foreach (var kv in meta)
            {
                Config.Meta[kv.Key] = kv.Value?.DeepClone();
            }
            _store.Save(Config);
        }
        catch (Exception ex)
        {
            SetStatus("记录本地改动失败：" + ex.Message);
        }
    }

    /// <summary>启动 / 重配定时拉取（间隔可配置，默认 10 秒）。</summary>
    public void ApplyTimer()
    {
        _timer?.Stop();
        _timer = null;
        if (!Configured || !Config.AutoSync) return;
        int seconds = Config.IntervalSeconds > 0 ? Config.IntervalSeconds : 10;
        _timer = new DispatcherTimer(DispatcherPriority.Background, _dispatcher)
        {
            Interval = TimeSpan.FromSeconds(seconds)
        };
        _timer.Tick += (_, _) => _ = SyncAsync();
        _timer.Start();
    }

    /// <summary>
    /// 窗口获得焦点时触发一次增量拉取（SPEC §14.9）。
    /// 受「自动同步」开关约束：关闭自动同步时，焦点**不**触发同步。
    /// </summary>
    public void TriggerFocusSync()
    {
        if (!Config.AutoSync) return;
        _ = SyncAsync();
    }

    /// <summary>立即同步（推送 + 拉取）。</summary>
    public async Task SyncAsync()
    {
        if (!Configured || _busy) return;
        _busy = true;
        try
        {
            if (PendingCount > 0) await PushAsync();
            await PullAsync();
            // 冲突 / 拒绝提示优先于「已同步」状态，且在保留窗口内不会被下一个周期冲掉
            SetStatus(ComposeStatus());
        }
        catch (Exception ex)
        {
            SetStatus("同步失败：" + ex.Message);
        }
        finally
        {
            _busy = false;
        }
    }

    /// <summary>
    /// 组装状态文案：冲突 / 拒绝提示在保留窗口内优先，其余时候回落为普通同步状态。
    /// </summary>
    private string ComposeStatus()
    {
        bool noticeActive = _lastPushNotice.Length > 0 && DateTime.UtcNow < _noticeExpiresAtUtc;
        if (noticeActive)
        {
            return _lastPushNotice + "　（已同步 rev=" + Config.LastRev + "）";
        }
        return "已同步 rev=" + Config.LastRev + "（" + Config.LastSyncAt + "）";
    }

    /// <summary>登记一条冲突 / 拒绝提示，并启动保留窗口计时器。</summary>
    private void SetNotice(string text)
    {
        _lastPushNotice = text;
        _noticeExpiresAtUtc = DateTime.UtcNow.Add(_noticeWindow);
        _noticeTimer?.Stop();
        _noticeTimer = new DispatcherTimer(DispatcherPriority.Background, _dispatcher)
        {
            Interval = _noticeWindow
        };
        _noticeTimer.Tick += (_, _) =>
        {
            _noticeTimer?.Stop();
            // 窗口到期：回落为普通状态
            SetStatus(ComposeStatus());
        };
        _noticeTimer.Start();
        SetStatus(ComposeStatus());
    }

    private async Task PushAsync()
    {
        var (rev, serverState, applied, merged, conflicts, errors) =
            await _transport.PushAsync(Config.Server, Config.Token, Config.LastRev, Config.Pending);

        if (errors.Count > 0)
        {
            var messages = new List<string>();
            foreach (var error in errors)
            {
                if (error is JsonObject e)
                {
                    messages.Add((e["path"]?.GetValue<string>() ?? "") + "：" + (e["error"]?.GetValue<string>() ?? ""));
                }
            }
            SetNotice("部分本地改动被服务端拒绝：" + string.Join("；", messages));
        }

        if (conflicts.Count > 0)
        {
            SetNotice("部分本地改动被服务端较新版本覆盖（" + conflicts.Count + " 处）");
        }

        RunOnUi(() => ApplyServerState(serverState));
        Config.LastRev = rev;
        Config.LastSyncAt = NowIso();
        Config.Pending = new JsonArray();
        _store.Save(Config);
    }

    private async Task PullAsync()
    {
        var (rev, changes, hasMore, truncated) = await _transport.GetChangesAsync(Config.Server, Config.Token, Config.LastRev);

        if (truncated)
        {
            // 增量日志已超出保留窗口 -> 退回全量拉取
            var (fullRev, fullState) = await _transport.GetStateAsync(Config.Server, Config.Token);
            RunOnUi(() => ApplyServerState(fullState));
            Config.LastRev = fullRev;
            Config.LastSyncAt = NowIso();
            _store.Save(Config);
            return;
        }

        if (changes.Count > 0)
        {
            string localJson = StateJson.Serialize(_controller.State);
            var localState = JsonNode.Parse(localJson) as JsonObject ?? new JsonObject();
            ApplyChanges(localState, changes);
            var merged = StateJson.Deserialize(localState.ToJsonString());
            string? notes = _controller.State.Today.Notes;
            RunOnUi(() => _controller.ReplaceState(merged, notes));
        }

        Config.LastRev = rev;
        Config.LastSyncAt = NowIso();
        _store.Save(Config);
    }

    /// <summary>把服务端返回的权威状态整体覆盖到本地。</summary>
    private void ApplyServerState(JsonObject serverState)
    {
        var state = StateJson.Deserialize(serverState.ToJsonString());
        _controller.ReplaceState(state, _controller.State.Today.Notes);
        var meta = serverState["sync"]?["meta"] as JsonObject;
        Config.Meta = meta?.DeepClone() as JsonObject ?? new JsonObject();
    }

    /// <summary>把服务端增量合并进本地（与服务端同一套 LWW 规则）。</summary>
    private void ApplyChanges(JsonObject localState, JsonArray changes)
    {
        var localEnts = SyncMerger.ExtractEntities(localState);
        foreach (var item in changes)
        {
            if (item is not JsonObject change) continue;
            string path = change["path"]?.GetValue<string>() ?? "";
            if (path.Length == 0) continue;

            var serverEnvelope = new JsonObject
            {
                ["value"] = change["value"]?.DeepClone(),
                ["updatedAt"] = change["updatedAt"]?.DeepClone(),
                ["fieldUpdatedAt"] = SyncMerger.SortedFieldTs(change["fieldUpdatedAt"])
            };
            var localEnvelope = BuildLocalEnvelope(localEnts, path);
            var merged = SyncMerger.MergeEntity(serverEnvelope, localEnvelope);
            SyncMerger.ApplyEntity(localState, path, merged);
            localEnts[path] = SyncMerger.EnvelopeToJson(merged.Value, merged.UpdatedAt, merged.FieldUpdatedAt);
            Config.Meta[path] = new JsonObject
            {
                ["updatedAt"] = merged.UpdatedAt,
                ["fieldUpdatedAt"] = merged.FieldUpdatedAt.DeepClone()
            };
        }
    }

    /// <summary>本地侧的实体信封（业务值取本地，字段时间戳取本地账本）。</summary>
    private JsonObject BuildLocalEnvelope(JsonObject localEnts, string path)
    {
        var localEnt = localEnts[path] as JsonObject;
        var meta = Config.Meta[path] as JsonObject;
        return new JsonObject
        {
            ["value"] = localEnt?["value"]?.DeepClone(),
            ["updatedAt"] = meta?["updatedAt"]?.DeepClone(),
            ["fieldUpdatedAt"] = SyncMerger.SortedFieldTs(meta?["fieldUpdatedAt"])
        };
    }

    private void SetStatus(string message)
    {
        Status = message;
        var handler = StatusChanged;
        if (handler is null) return;
        // 同步跑在后台线程，界面相关的回调必须切回 UI 线程（WPF 不允许跨线程访问控件）
        if (_dispatcher.CheckAccess()) handler(this, EventArgs.Empty);
        else _dispatcher.BeginInvoke(new Action(() => handler(this, EventArgs.Empty)));
    }

    /// <summary>把「会触发界面刷新」的动作切到 UI 线程执行。</summary>
    private void RunOnUi(Action action)
    {
        if (_dispatcher.CheckAccess()) action();
        else _dispatcher.BeginInvoke(action);
    }

    private static string NowIso() => DateTime.UtcNow.ToString("yyyy-MM-ddTHH:mm:ss.fffZ");

    public void Dispose()
    {
        _timer?.Stop();
        _timer = null;
        _noticeTimer?.Stop();
        _noticeTimer = null;
        _transport.Dispose();
    }
}
