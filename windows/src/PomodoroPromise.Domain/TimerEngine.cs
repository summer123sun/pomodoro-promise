using System.Globalization;
using System.Text.Json.Serialization;

namespace PomodoroPromise.Domain;

/// <summary>计时器入参（对齐 timer.start 的 body）。</summary>
public sealed class TimerInput
{
    public string? Kind { get; set; }
    public object? Minutes { get; set; }
    public string? ActivityId { get; set; }
}

/// <summary>计时器对外视图（对齐 timer.js 的 timerState 返回值）。</summary>
public sealed class TimerView
{
    [JsonPropertyName("status")] public string Status { get; set; } = "idle";
    [JsonPropertyName("kind")] public string Kind { get; set; } = "focus";
    [JsonPropertyName("minutes")] public int Minutes { get; set; }
    [JsonPropertyName("activityId")] public string? ActivityId { get; set; }
    [JsonPropertyName("startedAt")] public string? StartedAt { get; set; }
    [JsonPropertyName("endsAt")] public string? EndsAt { get; set; }
    [JsonPropertyName("remainingSeconds")] public int RemainingSeconds { get; set; }
    [JsonPropertyName("voidedCount")] public int VoidedCount { get; set; }
    [JsonPropertyName("ringing")] public bool Ringing { get; set; }
    [JsonPropertyName("settled")] public SettledInfo? Settled { get; set; }
}

/// <summary>
/// 番茄钟计时状态机。
/// 与 server/domain/timer.js **逐函数一一对应**。
/// 桌面端由本机计时（离线自包含，无服务端），但字段口径与惰性结算语义完全一致。
/// </summary>
public sealed class TimerEngine
{
    public static readonly string[] KINDS = { "focus", "shortBreak", "longBreak", "transaction" };

    private readonly IClock _clock;
    private readonly Rules _rules;

    public TimerEngine(IClock clock, Rules rules)
    {
        _clock = clock;
        _rules = rules;
    }

    /// <summary>各类型默认时长（分钟）。</summary>
    public static int DefaultMinutes(AppState state, string kind)
    {
        Settings s = state.Settings ?? new Settings();
        if (kind == "focus") return s.PomodoroMinutes == 0 ? 25 : s.PomodoroMinutes;
        if (kind == "shortBreak") return s.ShortBreakMinutes == 0 ? 5 : s.ShortBreakMinutes;
        if (kind == "longBreak") return s.LongBreakMinutes == 0 ? 20 : s.LongBreakMinutes;
        return 40;
    }

    /// <summary>启动计时。</summary>
    public TimerState StartTimer(AppState state, TimerInput? payload)
    {
        string kind = string.IsNullOrEmpty(payload?.Kind) ? "focus" : payload!.Kind!;
        if (!KINDS.Contains(kind))
        {
            throw new RuleError("未知的计时类型：" + kind);
        }

        TimerState t = state.Timer;
        if (t.Status == "running")
        {
            throw new RuleError("已有计时器在运行");
        }

        double minutes;
        if (payload?.Minutes is null)
        {
            minutes = DefaultMinutes(state, kind);
        }
        else
        {
            minutes = ToJsNumber(payload.Minutes);
        }

        if (double.IsNaN(minutes) || double.IsInfinity(minutes) || minutes <= 0 || minutes > 240)
        {
            throw new RuleError("计时长度必须是 1~240 分钟");
        }
        minutes = JsMath.Round(minutes);

        string? activityId = null;
        if (kind == "focus")
        {
            activityId = string.IsNullOrEmpty(payload?.ActivityId) ? state.Today.CurrentActivityId : payload!.ActivityId;
            CommittedEntry? entry = activityId is null ? null : _rules.FindCommitted(state, activityId);
            if (entry is null)
            {
                throw new RuleError("请先在今日待办中选一个当前活动");
            }
            if (entry.Completed)
            {
                throw new RuleError("该活动已完成");
            }
        }

        long now = _clock.UnixMilliseconds;
        t.Status = "running";
        t.Kind = kind;
        t.Minutes = (int)minutes;
        t.ActivityId = activityId;
        t.StartedAt = IsoFromMs(now);
        t.EndsAt = IsoFromMs(now + (long)minutes * 60000L);
        t.RemainingSeconds = (int)minutes * 60;
        t.Settled = null;
        t.Ringing = false;
        return t;
    }

    /// <summary>暂停（不计入完成）。</summary>
    public TimerState PauseTimer(AppState state)
    {
        TimerState t = state.Timer;
        if (t.Status != "running")
        {
            throw new RuleError("没有正在运行的计时器");
        }
        t.RemainingSeconds = RemainingSeconds(state);
        t.Status = "paused";
        return t;
    }

    /// <summary>继续。</summary>
    public TimerState ResumeTimer(AppState state)
    {
        TimerState t = state.Timer;
        if (t.Status != "paused")
        {
            throw new RuleError("没有已暂停的计时器");
        }
        long now = _clock.UnixMilliseconds;
        t.EndsAt = IsoFromMs(now + (long)t.RemainingSeconds * 1000L);
        t.Status = "running";
        return t;
    }

    /// <summary>R1 主动放弃：作废当前钟，不计入任何统计。</summary>
    public TimerState StopTimer(AppState state)
    {
        TimerState t = state.Timer;
        if (t.Status == "idle")
        {
            throw new RuleError("没有正在运行的计时器");
        }
        t.VoidedCount += 1;
        t.Status = "idle";
        t.StartedAt = null;
        t.EndsAt = null;
        t.RemainingSeconds = 0;
        t.ActivityId = null;
        t.Settled = null;
        t.Ringing = false;
        return t;
    }

    /// <summary>剩余秒数。</summary>
    public int RemainingSeconds(AppState state)
    {
        TimerState t = state.Timer;
        if (t.Status == "paused") return Math.Max(0, t.RemainingSeconds);
        if (t.Status != "running" || string.IsNullOrEmpty(t.EndsAt)) return 0;

        long endsMs = Stats.ParseIsoMs(t.EndsAt!);
        long left = (long)Math.Ceiling((endsMs - _clock.UnixMilliseconds) / 1000.0);
        return left > 0 ? (int)left : 0;
    }

    /// <summary>惰性结算：钟走完但前端没调 ack 时，由任何读请求按 endsAt 自动判定并结算。</summary>
    public bool SettleIfDue(AppState state)
    {
        TimerState t = state.Timer;
        if (t.Status != "running" || string.IsNullOrEmpty(t.EndsAt) || t.Settled is not null) return false;
        if (_clock.UnixMilliseconds < Stats.ParseIsoMs(t.EndsAt!)) return false;
        Settle(state);
        return true;
    }

    /// <summary>结算：分桶计数 + 画 X。</summary>
    public SettledInfo Settle(AppState state)
    {
        TimerState t = state.Timer;
        TodayState today = state.Today;
        int minutes = t.Minutes;
        string bucket = JsMath.ToJsNumberString(minutes);

        t.Settled = new SettledInfo
        {
            At = _rules.NowIso(),
            Kind = t.Kind,
            Minutes = minutes,
            ActivityId = t.ActivityId
        };
        t.Ringing = true;
        t.Status = "idle";
        t.StartedAt = null;
        t.EndsAt = null;
        t.RemainingSeconds = 0;

        if (t.Kind == "focus")
        {
            today.PomodorosByMinutes[bucket] = today.PomodorosByMinutes.TryGetValue(bucket, out int c) ? c + 1 : 1;
            int std = state.Settings.PomodoroMinutes == 0 ? 25 : state.Settings.PomodoroMinutes;
            if (minutes == std) today.PomodorosCompleted += 1;
            if (!string.IsNullOrEmpty(t.ActivityId))
            {
                CommittedEntry? entry = _rules.FindCommitted(state, t.ActivityId!);
                if (entry is not null && !entry.Completed)
                {
                    _rules.DrawX(state, t.ActivityId!);
                }
            }
        }
        else if (t.Kind == "transaction")
        {
            today.PomodorosByMinutes[bucket] = today.PomodorosByMinutes.TryGetValue(bucket, out int c2) ? c2 + 1 : 1;
        }

        return t.Settled;
    }

    /// <summary>响铃后回执：确认结算并停止响铃。</summary>
    public TimerState AckTimer(AppState state)
    {
        TimerState t = state.Timer;
        SettleIfDue(state);
        t.Ringing = false;
        return t;
    }

    /// <summary>计时器对外视图。</summary>
    public TimerView TimerState(AppState state)
    {
        TimerState t = state.Timer;
        return new TimerView
        {
            Status = t.Status,
            Kind = t.Kind,
            Minutes = t.Minutes,
            ActivityId = t.ActivityId,
            StartedAt = t.StartedAt,
            EndsAt = t.EndsAt,
            RemainingSeconds = RemainingSeconds(state),
            VoidedCount = t.VoidedCount,
            Ringing = t.Ringing,
            Settled = t.Settled
        };
    }

    private static string IsoFromMs(long ms)
    {
        return DateTimeOffset.FromUnixTimeMilliseconds(ms).UtcDateTime
            .ToString("yyyy-MM-ddTHH:mm:ss.fffZ", CultureInfo.InvariantCulture);
    }

    private static double ToJsNumber(object? raw)
    {
        return raw switch
        {
            null => 0,
            System.Text.Json.JsonElement je => JsValue.Number(je),
            double d => d,
            int i => i,
            long l => l,
            float f => f,
            decimal m => (double)m,
            bool b => b ? 1 : 0,
            string s => JsMath.TryParseJsNumber(s, out double d2) ? d2 : double.NaN,
            _ => double.NaN
        };
    }
}
