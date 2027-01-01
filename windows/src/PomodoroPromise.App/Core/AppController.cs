using System.Collections.Generic;
using System.Globalization;
using System.Text.Json.Nodes;
using PomodoroPromise.Domain;

namespace PomodoroPromise.App.Core;

/// <summary>
/// UI 侧门面：持有唯一 AppState 内存副本与对等同步账本。
/// 写操作 → 原子落盘 → 账本按字段打时间戳/墓碑 → StateChanged 事件 → 各视图整体重渲染。
/// </summary>
public sealed class AppController
{
    private readonly IClock _clock;
    private readonly Rules _rules;
    private readonly Stats _stats;
    private readonly TimerEngine _timer;
    private readonly AppService _service;
    private readonly StateStore _store;
    private readonly PeerLedgerStore _ledgerStore;
    private readonly PeerLedger _ledger;

    public AppController(string? dataFile = null, IClock? clock = null, string? peerFile = null)
    {
        _clock = clock ?? new SystemClock();
        _rules = new Rules(_clock);
        _stats = new Stats(_clock, _rules);
        _timer = new TimerEngine(_clock, _rules);
        _service = new AppService(_rules, _stats, _timer);
        _store = new StateStore(dataFile ?? StateStore.DefaultDataFile(), _clock);
        _ledgerStore = new PeerLedgerStore(peerFile ?? PeerLedgerStore.DefaultFile(_store.DataFile));
        _ledger = _ledgerStore.Load();

        AppState? loaded = _store.Load();
        // 文件解析失败 → StateStore 已备份为 state.json.corrupt-<epochMs> 并以初始状态启动，
        // 这里把备份路径转成界面提示文案（SPEC §13.3 损坏恢复的最后半句）。
        CorruptNotice = UiText.CorruptNotice(_store.LastCorruptBackupPath);
        State = loaded ?? _rules.CreateInitialState();
        // 老状态补一个空的按天归档容器（与 Android 端 dispatch 的 ensureDayArchive 同口径）
        AppService.EnsureDayArchive(State);
        if (loaded is null)
        {
            _rules.EnsureCurrentDay(State);
            _store.Save(State);
            RecordLedger(seedMissingAsBaseline: true);
        }
        else
        {
            RecordLedger(seedMissingAsBaseline: true);
            Prepare();
        }
        SoundService.Enabled = State.Settings.SoundEnabled;
    }

    /// <summary>当前状态（唯一真源）。</summary>
    public AppState State { get; private set; }

    /// <summary>数据文件路径。</summary>
    public string DataFile => _store.DataFile;

    /// <summary>状态文件损坏时的备份路径（供 UI 提示）。</summary>
    public string? CorruptBackupPath => _store.LastCorruptBackupPath;

    /// <summary>
    /// 状态文件损坏时的界面提示文案（SPEC §13.3：损坏恢复必须在界面明确提示）。
    /// 启动时检测到损坏即写入，驻留整个会话（不会被后续写操作清掉）。
    /// </summary>
    public string CorruptNotice { get; private set; } = "";

    /// <summary>对等同步账本（含监听端口/令牌与各实体信封）。</summary>
    public PeerLedger Ledger => _ledger;

    /// <summary>保存账本（监听配置修改后由 SyncCoordinator 调用）。</summary>
    public void SaveLedger()
    {
        _ledgerStore.Save(_ledger);
    }

    /// <summary>状态提示（错误信息等）。</summary>
    public string StatusMessage { get; private set; } = "";

    /// <summary>状态变化（写操作后、跨日归档后、对等同步合并后）。</summary>
    public event EventHandler? StateChanged;

    /// <summary>计时推进（每秒一次，仅刷新时钟显示）。</summary>
    public event EventHandler? Ticked;

    /// <summary>本地写入时间戳：UTC 定长 ISO（与 golden 夹具同口径）。</summary>
    private string NowIso()
    {
        return _clock.UtcNow.ToString("yyyy-MM-ddTHH:mm:ss.fffZ", CultureInfo.InvariantCulture);
    }

    private JsonObject StateNode()
    {
        return JsonNode.Parse(StateJson.Serialize(State)) as JsonObject ?? new JsonObject();
    }

    /// <summary>把当前状态同步进对等账本（见 PeerLedger.RecordState）。</summary>
    private bool UpdateLedger(bool seedMissingAsBaseline)
    {
        return _ledger.RecordState(StateNode(), NowIso(), seedMissingAsBaseline);
    }

    private void RecordLedger(bool seedMissingAsBaseline)
    {
        if (UpdateLedger(seedMissingAsBaseline)) _ledgerStore.Save(_ledger);
    }

    /// <summary>读路径：惰性日切 + 惰性结算 + 系统自动安排今天。</summary>
    private bool Prepare()
    {
        bool dirty = false;
        if (AppService.EnsureDayArchive(State)) dirty = true;
        if (_rules.EnsureCurrentDay(State)) dirty = true;
        if (ApplyAutoArrange()) dirty = true;
        if (_timer.SettleIfDue(State))
        {
            dirty = true;
            Rules.RefreshTodayRecord(State);
            SoundService.Bell();
            StatusMessage = "番茄钟结束！";
        }
        if (dirty)
        {
            _store.Save(State);
            RecordLedger(false);
        }
        return dirty;
    }

    /// <summary>
    /// 系统自动安排今天（对齐 Android LocalEndpoints.handle：每次请求处理完都重排今天的承诺表）。
    /// 返回状态是否被改动；改动才需要落盘并给账本打时间戳。
    /// </summary>
    private bool ApplyAutoArrange()
    {
        string before = AutoArrangeSignature(State);
        _rules.AutoArrangeToday(State);
        return !string.Equals(before, AutoArrangeSignature(State), StringComparison.Ordinal);
    }

    /// <summary>
    /// 自动安排会动的字段的指纹：今天的承诺表（顺序 + 完成态 + 已消耗格）、当前活动、活动的归属日期。
    /// 只比这些字段，不必每次都为整份状态算一次 JSON。
    /// </summary>
    private static string AutoArrangeSignature(AppState state)
    {
        var sb = new System.Text.StringBuilder();
        sb.Append(state.Today?.CurrentActivityId ?? "").Append('|');
        foreach (CommittedEntry e in state.Today?.Committed ?? new List<CommittedEntry>())
        {
            sb.Append(e.ActivityId).Append(':')
              .Append(e.Completed ? '1' : '0').Append(':')
              .Append(e.Used).Append(',');
        }
        sb.Append('#');
        foreach (ActivityItem a in state.ActivityList ?? new List<ActivityItem>())
        {
            sb.Append(a.Id).Append(':').Append(a.CommittedOn ?? "").Append(',');
        }
        return sb.ToString();
    }

    /// <summary>写操作：执行 → 刷新今日记录 → 原子落盘 → 账本打时间戳 → 通知视图。</summary>
    public T? Mutate<T>(Func<AppService, AppState, T> action)
    {
        try
        {
            Prepare();
            T? result = action(_service, State);
            ApplyAutoArrange();
            Rules.RefreshTodayRecord(State);
            _store.Save(State);
            RecordLedger(false);
            SoundService.Enabled = State.Settings.SoundEnabled;
            if (StatusMessage.Length == 0 || StatusMessage == "番茄钟结束！") StatusMessage = "";
            Notify();
            return result;
        }
        catch (RuleError ex)
        {
            StatusMessage = ex.Message;
            Notify();
            return default;
        }
    }

    /// <summary>无返回值的写操作。</summary>
    public void MutateVoid(Action<AppService, AppState> action)
    {
        Mutate<object?>((service, state) =>
        {
            action(service, state);
            return null;
        });
    }

    /// <summary>只读操作（不落盘）。</summary>
    public T Read<T>(Func<AppService, AppState, T> action)
    {
        try
        {
            return action(_service, State);
        }
        catch (RuleError ex)
        {
            StatusMessage = ex.Message;
            Notify();
            return default!;
        }
    }

    /// <summary>每秒推进计时器。</summary>
    public void Tick()
    {
        if (_timer.SettleIfDue(State))
        {
            Rules.RefreshTodayRecord(State);
            _store.Save(State);
            RecordLedger(false);
            SoundService.Bell();
            StatusMessage = "番茄钟结束！";
            Notify();
        }
        Ticked?.Invoke(this, EventArgs.Empty);
    }

    /// <summary>当前番茄钟剩余秒数。</summary>
    public int RemainingSeconds => _timer.RemainingSeconds(State);

    /// <summary>供视图读取统计。</summary>
    public StatsResult CurrentStats => _stats.BuildStats(State);

    public void Notify() => StateChanged?.Invoke(this, EventArgs.Empty);

    public void SetStatus(string message)
    {
        StatusMessage = message;
        Notify();
    }

    /// <summary>本地对等账本快照（发给对端/参与合并的信封映射副本）。</summary>
    public JsonObject SnapshotForSync()
    {
        return _ledger.Snapshot();
    }

    /// <summary>
    /// 应用对等合并后的完整快照：逐路径写回本地状态（保留 timer 与 today.notes），
    /// 账本整体替换为合并结果（不打新时间戳），原子落盘并通知视图。
    /// 必须在 UI 线程调用（SyncCoordinator 已做调度）。
    /// </summary>
    public JsonObject ApplyPeerSnapshot(JsonObject merged)
    {
        var stateObj = StateNode();
        List<string> paths = SortedKeys(merged);

        foreach (string path in paths)
        {
            if (merged[path] is not JsonObject env) continue;
            string? updatedAt = env["updatedAt"] is JsonValue uv && uv.TryGetValue<string>(out string? uts) ? uts : null;
            var result = new SyncMerger.MergeResult
            {
                Value = env["value"] is JsonObject valueObj ? (JsonObject)valueObj.DeepClone() : null,
                UpdatedAt = updatedAt,
                FieldUpdatedAt = SymmetricMerge.SortedFieldTs(env["fieldUpdatedAt"])
            };
            SyncMerger.ApplyEntity(stateObj, path, result);
        }

        AppState incoming = StateJson.Deserialize(stateObj.ToJsonString());
        State = incoming;
        JsonObject reconciled = ReconcileLedger(StateNode(), merged);
        _ledger.ReplaceMerged(reconciled);
        bool dayChanged = _rules.EnsureCurrentDay(State);
        _ledger.LastSyncAt = NowIso();
        if (dayChanged) _ledger.RecordState(StateNode(), NowIso(), false);
        _store.Save(State);
        _ledgerStore.Save(_ledger);
        SoundService.Enabled = State.Settings.SoundEnabled;
        Notify();
        return _ledger.Snapshot();
    }

    /// <summary>
    /// 把合并快照对齐到本地状态序列化后的实体形状：模型默认字段补进信封值时沿用实体既有时间戳，
    /// 不把补默认字段当作本地新写入，避免下一次本地写操作给合并结果补打时间戳。
    /// </summary>
    private static JsonObject ReconcileLedger(JsonObject stateNode, JsonObject merged)
    {
        JsonObject live = SyncMerger.ExtractEntities(stateNode);
        var output = new JsonObject();
        foreach (string path in SortedKeys(merged))
        {
            if (merged[path] is not JsonObject env) continue;
            string? updatedAt = env["updatedAt"] is JsonValue uv && uv.TryGetValue<string>(out string? uts) ? uts : null;
            JsonObject? mergedValue = env["value"] as JsonObject;
            JsonObject? liveValue = live.TryGetPropertyValue(path, out JsonNode? liveNode)
                && liveNode is JsonObject liveEnv
                ? liveEnv["value"] as JsonObject
                : null;

            if (env["value"] is null || liveValue is null)
            {
                output[path] = SymmetricMerge.NormalizeEnvelope(env) ?? SymmetricMerge.EmptyEnvelope();
                continue;
            }

            var oldFt = SymmetricMerge.SortedFieldTs(env["fieldUpdatedAt"]);
            var newFt = new JsonObject();
            foreach (string field in SortedKeys(liveValue))
            {
                string? ts = oldFt[field] is JsonValue fv && fv.TryGetValue<string>(out string? s) ? s : null;
                if (ts is null && mergedValue is not null && !mergedValue.ContainsKey(field) && updatedAt is not null)
                {
                    ts = updatedAt;
                }
                if (ts is not null) newFt[field] = ts;
            }
            output[path] = SymmetricMerge.MakeEnvelope(liveValue, updatedAt, SymmetricMerge.SortedFieldTs(newFt));
        }
        return output;
    }

    private static List<string> SortedKeys(JsonObject obj)
    {
        var keys = new List<string>();
        foreach (var kv in obj) keys.Add(kv.Key);
        keys.Sort(StringComparer.Ordinal);
        return keys;
    }
}
