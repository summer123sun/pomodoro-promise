using PomodoroPromise.Domain;

namespace PomodoroPromise.App.Core;

/// <summary>
/// UI 侧门面：持有唯一 AppState 内存副本。
/// 写操作 → 原子落盘 → StateChanged 事件 → 各视图整体重渲染（与 §8「返回完整新状态」语义等价）。
/// </summary>
public sealed class AppController
{
    private readonly IClock _clock = new SystemClock();
    private readonly Rules _rules;
    private readonly Stats _stats;
    private readonly TimerEngine _timer;
    private readonly AppService _service;
    private readonly StateStore _store;

    public AppController(string? dataFile = null)
    {
        _rules = new Rules(_clock);
        _stats = new Stats(_clock, _rules);
        _timer = new TimerEngine(_clock, _rules);
        _service = new AppService(_rules, _stats, _timer);
        _store = new StateStore(dataFile ?? StateStore.DefaultDataFile(), _clock);

        AppState? loaded = _store.Load();
        State = loaded ?? _rules.CreateInitialState();
        if (loaded is null)
        {
            _rules.EnsureCurrentDay(State);
            _store.Save(State);
        }
        else
        {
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

    /// <summary>状态提示（错误信息等）。</summary>
    public string StatusMessage { get; private set; } = "";

    /// <summary>状态变化（写操作后、跨日归档后）。</summary>
    public event EventHandler? StateChanged;

    /// <summary>同步协调器（未启用同步时为 null；桌面端默认仍是纯离线）。</summary>
    public SyncCoordinator? Sync { get; set; }

    /// <summary>是否捕获本地写操作的改动（启用同步时才捕获，避免无谓开销）。</summary>
    public bool SyncCaptureEnabled { get; set; }

    /// <summary>本地写操作后触发（携带写前 / 写后的状态快照，供同步登记改动）。</summary>
    public event EventHandler<LocalChangeEventArgs>? LocalChanged;

    public sealed class LocalChangeEventArgs : EventArgs
    {
        public string BeforeJson { get; init; } = "";
        public string AfterJson { get; init; } = "";
    }

    /// <summary>计时推进（每秒一次，仅刷新时钟显示）。</summary>
    public event EventHandler? Ticked;

    /// <summary>读路径：等价 server/index.js 的 readState()（惰性日切 + 惰性结算）。</summary>
    private bool Prepare()
    {
        bool dirty = false;
        if (_rules.EnsureCurrentDay(State)) dirty = true;
        if (_timer.SettleIfDue(State))
        {
            dirty = true;
            Rules.RefreshTodayRecord(State);
            SoundService.Bell();
            StatusMessage = "番茄钟结束！";
        }
        if (dirty) _store.Save(State);
        return dirty;
    }

    /// <summary>写操作：执行 → 刷新今日记录 → 原子落盘 → 通知视图。</summary>
    public T? Mutate<T>(Func<AppService, AppState, T> action)
    {
        try
        {
            Prepare();
            string beforeJson = SyncCaptureEnabled ? StateJson.Serialize(State) : "";
            T? result = action(_service, State);
            Rules.RefreshTodayRecord(State);
            string afterJson = SyncCaptureEnabled ? StateJson.Serialize(State) : "";
            _store.Save(State);
            SoundService.Enabled = State.Settings.SoundEnabled;
            if (StatusMessage.Length == 0 || StatusMessage == "番茄钟结束！") StatusMessage = "";
            if (SyncCaptureEnabled) LocalChanged?.Invoke(this, new LocalChangeEventArgs { BeforeJson = beforeJson, AfterJson = afterJson });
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

    /// <summary>
    /// 用服务端返回的权威状态整体覆盖本地（同步用）。
    /// 保留桌面端独有的 today.notes（SPEC §13.3 的唯一扩展，服务端没有这个键）。
    /// </summary>
    public void ReplaceState(AppState incoming, string? notes)
    {
        if (notes != null) incoming.Today.Notes = notes;
        State = incoming;
        _rules.EnsureCurrentDay(State);
        _store.Save(State);
        SoundService.Enabled = State.Settings.SoundEnabled;
        Notify();
    }
}
