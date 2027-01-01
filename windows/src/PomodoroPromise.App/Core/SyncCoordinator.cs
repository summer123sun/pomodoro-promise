using System.Net;
using System.Text.Json.Nodes;
using PomodoroPromise.Domain;

namespace PomodoroPromise.App.Core;

/// <summary>
/// 对等局域网同步协调器：本机监听（Windows 作为被连接方），零权威端。
///
/// 手机端（发起方）POST /api/peer/sync 提交自己的实体快照；
/// 本机把收到的快照与本地账本按路径并集执行对称合并（SymmetricMerge），
/// 合并结果写回本地状态与账本，并把合并后的完整快照返回给手机端。
/// 未连接/未监听时两端都照常独立离线使用。
/// </summary>
public sealed class SyncCoordinator : IDisposable
{
    private readonly AppController _controller;
    private readonly Action<Action> _marshal;
    private readonly object _syncGate = new();
    private PeerHttpServer? _server;
    private string _addressSummary = "未监听";

    public SyncCoordinator(AppController controller, Action<Action>? marshal = null)
    {
        _controller = controller;
        _marshal = marshal ?? DefaultMarshal;
    }

    public string Status { get; private set; } = "未启动";

    public event EventHandler? StatusChanged;

    public PeerLedger Ledger => _controller.Ledger;

    public bool Enabled => Ledger.Enabled;

    public int Port => Ledger.Port;

    public string Token => Ledger.Token;

    public string LastSyncAt => Ledger.LastSyncAt;

    public bool Listening => _server?.Running == true;

    /// <summary>本机当前可供手机端填写的同步地址摘要（未监听时提示未监听）。</summary>
    public string AddressSummary()
    {
        return _addressSummary;
    }

    /// <summary>启动/重启监听（应用启动时调用）。监听失败只更新状态，不抛出、不影响启动。</summary>
    public void Start()
    {
        RestartListener();
    }

    /// <summary>保存设置页的监听端口 / 配对令牌 / 启用开关并立即重启监听。</summary>
    public void ApplyConfig(int port, string token, bool enabled)
    {
        if (port < 1 || port > 65535)
        {
            SetStatus("端口必须在 1~65535 之间");
            return;
        }
        Ledger.Port = port;
        Ledger.Token = (token ?? "").Trim();
        Ledger.Enabled = enabled;
        _controller.SaveLedger();
        RestartListener();
    }

    private void RestartListener()
    {
        StopListener();
        if (!Ledger.Enabled)
        {
            _addressSummary = "未监听";
            SetStatus("局域网同步已关闭（两端各自独立离线使用）");
            return;
        }
        // 未设置配对令牌 = 不开放写入权限：直接不开启监听。
        // 否则用户会看到「正在监听」却怎么都同步不上，是个误导性状态。
        if (string.IsNullOrWhiteSpace(Ledger.Token))
        {
            _addressSummary = "未监听";
            const string noToken = "未设置配对令牌，已拒绝开启监听（请先在「设置 → 局域网同步」里填写配对令牌）";
            SetStatus(noToken);
            _controller.SetStatus(noToken);
            return;
        }
        try
        {
            var server = new PeerHttpServer(Ledger.Port, () => _controller.Ledger.Token, HandleIncomingSync);
            server.Start();
            _server = server;
            _addressSummary = FormatAddresses(server);
            SetStatus("正在监听：" + _addressSummary);
        }
        catch (Exception ex)
        {
            _server = null;
            _addressSummary = "未监听";
            string reason = "开启监听失败：" + ex.Message;
            SetStatus(reason);
            _controller.SetStatus(reason);
        }
    }

    /// <summary>实际绑定到的局域网地址（手机端可访问的），排除仅本机可达的回环地址。</summary>
    private static string FormatAddresses(PeerHttpServer server)
    {
        var urls = new List<string>();
        foreach (IPAddress address in server.BoundAddresses)
        {
            if (IPAddress.IsLoopback(address)) continue;
            urls.Add("http://" + address + ":" + server.Port);
        }
        if (urls.Count == 0) urls.AddRange(PeerHttpServer.LocalAddresses(server.Port));
        return string.Join(" ｜ ", urls);
    }

    private void StopListener()
    {
        PeerHttpServer? server = _server;
        _server = null;
        _addressSummary = "未监听";
        if (server is null) return;
        try { server.Dispose(); } catch (Exception) { }
    }

    /// <summary>对端提交快照 → 在 UI 线程合并、应用、返回合并后的完整快照。</summary>
    private JsonObject HandleIncomingSync(JsonObject remoteSnapshot)
    {
        JsonObject? merged = null;
        Exception? failure = null;
        _marshal(() =>
        {
            lock (_syncGate)
            {
                try
                {
                    JsonObject local = _controller.SnapshotForSync();
                    JsonObject result = SymmetricMerge.MergeSnapshots(local, remoteSnapshot);
                    merged = _controller.ApplyPeerSnapshot(result);
                }
                catch (Exception ex)
                {
                    failure = ex;
                }
            }
        });
        if (failure is not null)
        {
            throw new InvalidOperationException("合并失败：" + failure.Message, failure);
        }
        SetStatus("已与对端同步（" + _controller.Ledger.LastSyncAt + "）");
        return merged!;
    }

    private void SetStatus(string message)
    {
        void Apply()
        {
            Status = message;
            StatusChanged?.Invoke(this, EventArgs.Empty);
        }
        _marshal(Apply);
    }

    private static void DefaultMarshal(Action action)
    {
        var dispatcher = System.Windows.Application.Current?.Dispatcher;
        if (dispatcher is not null && !dispatcher.CheckAccess())
        {
            dispatcher.Invoke(action);
            return;
        }
        action();
    }

    public void Dispose()
    {
        StopListener();
    }
}
