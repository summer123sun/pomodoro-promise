using System.Globalization;
using System.Text;
using System.Text.Json;

namespace PomodoroPromise.Domain;

/// <summary>
/// 中断标记入参（对齐 today.mark 的 body）。
/// 用 JsonElement 承载，以便区分「字段未提供」（ValueKind=Undefined，等价 JS 的 undefined）
/// 与「显式 null」——服务端两处语义不同，必须区分。
/// </summary>
public sealed class MarkInput
{
    public JsonElement Type { get; set; }
    public JsonElement Title { get; set; }
    public JsonElement Place { get; set; }
    public JsonElement Deadline { get; set; }
}

/// <summary>JavaScript 值语义工具（与 JS 的 || / String() 行为对齐）。</summary>
public static class JsValue
{
    /// <summary>字段是否被提供（等价 JS 的 x !== undefined）。</summary>
    public static bool Provided(JsonElement e) => e.ValueKind != JsonValueKind.Undefined;

    /// <summary>JS 假值判定（undefined / null / false / 0 / NaN / ""）。</summary>
    public static bool Truthy(JsonElement e) => e.ValueKind switch
    {
        JsonValueKind.Undefined or JsonValueKind.Null or JsonValueKind.False => false,
        JsonValueKind.True => true,
        JsonValueKind.Number => e.GetDouble() != 0d && !double.IsNaN(e.GetDouble()),
        JsonValueKind.String => (e.GetString() ?? "").Length > 0,
        _ => true
    };

    /// <summary>JS 的 String(x)。</summary>
    public static string Str(JsonElement e) => e.ValueKind switch
    {
        JsonValueKind.String => e.GetString() ?? "",
        JsonValueKind.Null => "null",
        JsonValueKind.Undefined => "undefined",
        JsonValueKind.True => "true",
        JsonValueKind.False => "false",
        JsonValueKind.Number => JsMath.ToJsNumberString(e.GetDouble()),
        _ => e.ToString()
    };

    /// <summary>JS 的 String(x || '')，即假值折叠为空串。</summary>
    public static string StrOrEmpty(JsonElement e) => Truthy(e) ? Str(e) : "";

    /// <summary>JS 的 (x || null)，假值折叠为 null。</summary>
    public static string? StrOrNull(JsonElement e) => Truthy(e) ? Str(e) : null;

    /// <summary>JS 的 Number(x)。</summary>
    public static double Number(JsonElement e) => e.ValueKind switch
    {
        JsonValueKind.Number => e.GetDouble(),
        JsonValueKind.String => JsMath.TryParseJsNumber(e.GetString(), out double d) ? d : double.NaN,
        JsonValueKind.True => 1,
        JsonValueKind.False => 0,
        JsonValueKind.Null => 0,
        _ => double.NaN
    };
}

/// <summary>
/// 领域规则层（SPEC §7 R1~R15）。
/// 领域规则实现：同常量、同边界条件、同 localDate 本地自然日口径；行为由 fixtures/golden 冻结。
/// 只做状态变换，不触碰 UI 与文件系统，便于直接单测。
/// </summary>
public sealed class Rules
{
    private static readonly char[] Base36Chars = "0123456789abcdefghijklmnopqrstuvwxyz".ToCharArray();
    private static readonly Random Rng = new();

    private readonly IClock _clock;

    public Rules(IClock clock)
    {
        _clock = clock;
    }

    // ---------------- 基础工具 ----------------

    /// <summary>对齐 rules.js 的 pad2(n)。</summary>
    public static string Pad2(int n)
    {
        string s = n.ToString(CultureInfo.InvariantCulture);
        return s.Length >= 2 ? s : "0" + s;
    }

    /// <summary>本地日期（YYYY-MM-DD）。对齐 rules.js 的 localDate(date)。</summary>
    public static string FormatLocalDate(DateTime localTime)
    {
        return localTime.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture);
    }

    /// <summary>用当前（可注入）时钟取本地日期。</summary>
    public string LocalDate() => FormatLocalDate(_clock.LocalNow);

    /// <summary>ISO 字符串，对齐 rules.js 的 nowIso()（new Date().toISOString()）。</summary>
    public string NowIso() => _clock.UtcNow.ToString("yyyy-MM-ddTHH:mm:ss.fffZ", CultureInfo.InvariantCulture);

    /// <summary>
    /// ISO 字符串 → Unix 毫秒。**解析失败返回 0 且不抛异常**（对齐 Java Rules.parseIso）。
    /// Java 侧 parseIso 失败时返回 0L，Windows 侧原来会抛 FormatException，两端口径不一致。
    /// </summary>
    public static long ParseIso(string? iso)
    {
        if (string.IsNullOrEmpty(iso)) return 0;
        string[] formats = { "yyyy-MM-dd'T'HH:mm:ss.fff'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'" };
        foreach (string format in formats)
        {
            if (DateTimeOffset.TryParseExact(
                    iso, format, CultureInfo.InvariantCulture,
                    DateTimeStyles.AssumeUniversal | DateTimeStyles.AdjustToUniversal,
                    out DateTimeOffset parsed))
            {
                return parsed.ToUnixTimeMilliseconds();
            }
        }
        return 0;
    }

    /// <summary>对齐 rules.js 的 uid(prefix)。</summary>
    public string Uid(string prefix)
    {
        string time = JsMath.ToBase36(_clock.UnixMilliseconds);
        var sb = new StringBuilder(5);
        for (int i = 0; i < 5; i++)
        {
            sb.Append(Base36Chars[Rng.Next(36)]);
        }
        return prefix + "_" + time + sb;
    }

    /// <summary>初始状态，对齐 rules.js 的 createInitialState()。</summary>
    public AppState CreateInitialState()
    {
        return new AppState
        {
            Version = 1,
            Settings = new Settings
            {
                UserName = "",
                PomodoroMinutes = 25,
                ShortBreakMinutes = 5,
                LongBreakMinutes = 20,
                LongBreakEvery = 4,
                BufferDays = 10,
                SoundEnabled = true
            },
            ActivityList = new List<ActivityItem>(),
            Today = NewTodayState(LocalDate()),
            Records = new List<RecordRow>(),
            Timer = new TimerState
            {
                Status = "idle",
                Kind = "focus",
                Minutes = 25,
                ActivityId = null,
                StartedAt = null,
                EndsAt = null,
                RemainingSeconds = 0,
                VoidedCount = 0,
                Settled = null,
                Ringing = false
            }
        };
    }

    /// <summary>空白的今日待办（键序与 createInitialState 内的字面量一致）。</summary>
    public static TodayState NewTodayState(string date)
    {
        return new TodayState
        {
            Date = date,
            Committed = new List<CommittedEntry>(),
            UnplannedUrgent = new List<UnplannedUrgent>(),
            CurrentActivityId = null,
            PomodorosCompleted = 0,
            PomodorosByMinutes = new SortedDictionary<string, int>(NumericStringComparer.Instance)
        };
    }

    // ---------------- R5 预估校验 ----------------

    /// <summary>
    /// R5：预估只能是整数个番茄钟；&lt;1 记 0；&gt;7 由 UI 强提示拆分（服务端只提示不阻断）。
    /// 对齐 rules.js 的 validateEstimate(raw)。
    /// </summary>
    public int ValidateEstimate(object? raw)
    {
        double value = ToJsNumber(raw);

        if (double.IsNaN(value) || double.IsInfinity(value))
        {
            throw new RuleError("预估番茄数必须是数字");
        }
        if (value != Math.Floor(value))
        {
            throw new RuleError("预估番茄数必须是整数个番茄钟，不能用小数");
        }
        if (value < 0)
        {
            throw new RuleError("预估番茄数不能小于 0");
        }
        if (value > 99)
        {
            throw new RuleError("预估番茄数过大，请拆分活动（上限 99）");
        }
        return (int)value;
    }

    /// <summary>把 JSON 值转成 JavaScript Number 语义。</summary>
    private static double ToJsNumber(object? raw)
    {
        switch (raw)
        {
            case null:
                return 0;                                   // Number(null) === 0
            case JsonElement je:
                return je.ValueKind switch
                {
                    JsonValueKind.Number => je.GetDouble(),
                    JsonValueKind.String => JsMath.TryParseJsNumber(je.GetString(), out double d1) ? d1 : double.NaN,
                    JsonValueKind.True => 1,
                    JsonValueKind.False => 0,
                    JsonValueKind.Null => 0,
                    _ => double.NaN
                };
            case double d:
                return d;
            case float f:
                return f;
            case int i:
                return i;
            case long l:
                return l;
            case decimal m:
                return (double)m;
            case bool b:
                return b ? 1 : 0;
            case string s:
                return JsMath.TryParseJsNumber(s, out double d2) ? d2 : double.NaN;
            default:
                return double.NaN;
        }
    }

    /// <summary>预估值 → 方格序列。box = 原始预估（§6 slots 规则）。</summary>
    public List<Slot> BuildSlots(int estimate)
    {
        var slots = new List<Slot>();
        for (int i = 0; i < estimate; i++)
        {
            slots.Add(new Slot { Kind = SlotKind.Box, Filled = false });
        }
        return slots;
    }

    // ---------------- R10 承诺制 ----------------

    /// <summary>
    /// R10 承诺制：从活动清单挑选今日待办。
    /// 合并语义：已承诺的活动保留其进度，新勾选的活动追加进来。
    /// 对齐 rules.js 的 commitActivities(state, activityIds)。
    /// </summary>
    public List<CommittedEntry> CommitActivities(AppState state, IReadOnlyList<string>? activityIds)
    {
        var ids = activityIds ?? (IReadOnlyList<string>)Array.Empty<string>();
        if (ids.Count == 0)
        {
            throw new RuleError("请先选择要承诺的活动");
        }

        var next = new List<CommittedEntry>();
        foreach (string id in ids)
        {
            ActivityItem? activity = state.ActivityList.FirstOrDefault(a => a.Id == id);
            if (activity is null)
            {
                throw new RuleError("活动不存在：" + id);
            }
            if (activity.Done)
            {
                continue;
            }
            CommittedEntry? existing = state.Today.Committed.FirstOrDefault(e => e.ActivityId == id);
            if (existing is not null)
            {
                next.Add(existing);
                continue;
            }
            next.Add(new CommittedEntry
            {
                ActivityId = activity.Id,
                Title = activity.Title,
                Slots = BuildSlots(activity.Estimate),
                Completed = false,
                Used = 0,
                InternalMarks = new List<Mark>(),
                ExternalMarks = new List<Mark>(),
                ReestimateLevel = 0,
                PendingReestimate = null,
                NeedsSplit = false
            });
            activity.CommittedOn = state.Today.Date;
        }

        // 保留今天已承诺但本次未勾选的活动，避免丢失当日进度
        foreach (CommittedEntry e in state.Today.Committed)
        {
            if (!next.Any(x => x.ActivityId == e.ActivityId))
            {
                next.Add(e);
            }
        }

        state.Today.Committed = next;
        return next;
    }

    // ---------------- R14 当下清单 ----------------

    /// <summary>
    /// R14：当下清单是二进制的，选中即成为唯一当前活动。
    /// R2：一个番茄钟内不切换活动 —— 计时进行中（含暂停）切换会让结算落到另一个活动上。
    /// </summary>
    public CommittedEntry PickActivity(AppState state, string activityId)
    {
        CommittedEntry? entry = state.Today.Committed.FirstOrDefault(e => e.ActivityId == activityId);
        if (entry is null)
        {
            throw new RuleError("该活动不在今日待办中");
        }
        if (entry.Completed)
        {
            throw new RuleError("该活动已完成");
        }
        string status = state.Timer?.Status ?? "idle";
        if (status == "running" || status == "paused")
        {
            throw new RuleError("番茄钟进行中，不能切换当前活动（等响铃后再切换）");
        }
        state.Today.CurrentActivityId = activityId;
        return entry;
    }

    // ---------------- R7/R8/R9 中断标记 ----------------

    /// <summary>R7/R8/R9：内部中断记撇号、外部中断记减号；中断不打断计时。</summary>
    public Mark MarkInterruption(AppState state, MarkInput? payload)
    {
        JsonElement typeEl = payload?.Type ?? default;
        JsonElement titleEl = payload?.Title ?? default;
        JsonElement placeEl = payload?.Place ?? default;
        JsonElement deadlineEl = payload?.Deadline ?? default;

        string type = (JsValue.Provided(typeEl) && typeEl.ValueKind == JsonValueKind.String && typeEl.GetString() == "external")
            ? "external" : "internal";
        string title = JsValue.StrOrEmpty(titleEl).Trim();
        if (title.Length == 0)
        {
            throw new RuleError("中断事项标题不能为空");
        }
        string place = (JsValue.Provided(placeEl) && placeEl.ValueKind == JsonValueKind.String && placeEl.GetString() == "list")
            ? "list" : "today";

        var mark = new Mark { Id = Uid("m"), At = NowIso(), Title = title };

        CommittedEntry? entry = state.Today.Committed.FirstOrDefault(e => e.ActivityId == state.Today.CurrentActivityId);
        if (entry is not null)
        {
            if (type == "internal") entry.InternalMarks.Add(mark);
            else entry.ExternalMarks.Add(mark);
        }

        if (place == "today")
        {
            state.Today.UnplannedUrgent.Add(new UnplannedUrgent
            {
                Id = Uid("u"),
                Title = title,
                From = type,
                At = mark.At,
                Done = false
            });
        }
        else
        {
            state.ActivityList.Add(new ActivityItem
            {
                Id = Uid("a"),
                Title = title,
                Estimate = 0,
                Deadline = JsValue.StrOrNull(deadlineEl),
                Unplanned = true,
                Done = false,
                DoneAt = null,
                CreatedAt = mark.At,
                CommittedOn = null
            });
        }

        return mark;
    }

    // ---------------- 活动完成 ----------------

    /// <summary>活动完成：划掉今日待办条目，并从活动清单移除（done=true 保留归档）。</summary>
    public CommittedEntry? FinishActivity(AppState state, string activityId)
    {
        CommittedEntry? entry = state.Today.Committed.FirstOrDefault(e => e.ActivityId == activityId);
        ActivityItem? activity = state.ActivityList.FirstOrDefault(a => a.Id == activityId);
        if (entry is null && activity is null)
        {
            throw new RuleError("活动不存在");
        }
        if (entry is not null)
        {
            entry.Completed = true;
            entry.PendingReestimate = null;
        }
        if (activity is not null)
        {
            activity.Done = true;
            activity.DoneAt = NowIso();
            activity.CommittedOn = null;
        }
        if (state.Today.CurrentActivityId == activityId)
        {
            state.Today.CurrentActivityId = null;
        }
        return entry;
    }

    /// <summary>撤销完成。</summary>
    public CommittedEntry? UndoFinish(AppState state, string activityId)
    {
        CommittedEntry? entry = state.Today.Committed.FirstOrDefault(e => e.ActivityId == activityId);
        ActivityItem? activity = state.ActivityList.FirstOrDefault(a => a.Id == activityId);
        if (entry is null && activity is null)
        {
            throw new RuleError("活动不存在");
        }
        if (entry is not null) entry.Completed = false;
        if (activity is not null)
        {
            activity.Done = false;
            activity.DoneAt = null;
        }
        return entry;
    }

    // ---------------- slots / 重估序列（R6） ----------------

    public CommittedEntry? FindCommitted(AppState state, string activityId)
    {
        return state.Today.Committed.FirstOrDefault(e => e.ActivityId == activityId);
    }

    public static bool EmptySlotsLeft(CommittedEntry entry)
    {
        return entry.Slots.Any(s => !s.Filled);
    }

    public static int ConsumedSlots(CommittedEntry entry)
    {
        return entry.Slots.Count(s => s.Filled);
    }

    public static int ReservedSlots(CommittedEntry entry)
    {
        return entry.Slots.Count(s => s.Kind == SlotKind.Box);
    }

    /// <summary>tier 扩展：0 → 补圆圈（二次预估），1 → 补三角形（三次预估），2 → 提示拆分活动。</summary>
    public static SlotKind? NextTier(int level)
    {
        if (level == 0) return SlotKind.Circle;
        if (level == 1) return SlotKind.Triangle;
        return null;
    }

    /// <summary>
    /// 画一个 X（R6 / §12 的消耗口径）。
    /// - 有空 slot：填上；若已全部填满且活动未完成 → 触发重估提示
    /// - 没有空 slot 且活动未完成：置 pendingFill（已消耗但无处安放）并请求二次预估
    /// </summary>
    public (bool Drawn, CommittedEntry Entry) DrawX(AppState state, string activityId)
    {
        CommittedEntry? entry = FindCommitted(state, activityId);
        if (entry is null)
        {
            throw new RuleError("该活动不在今日待办中");
        }
        if (entry.Completed)
        {
            throw new RuleError("该活动已完成");
        }

        int idx = entry.Slots.FindIndex(s => !s.Filled);
        if (idx == -1)
        {
            entry.PendingFill = true;
            MarkNeedsReestimate(entry);
            return (false, entry);
        }

        entry.Slots[idx] = new Slot { Kind = entry.Slots[idx].Kind, Filled = true };
        entry.Used = ConsumedSlots(entry);
        if (!EmptySlotsLeft(entry))
        {
            MarkNeedsReestimate(entry);
        }
        return (true, entry);
    }

    /// <summary>
    /// 触发 R6 重估序列：
    /// 方格填满未完成 → 请求圆圈；圆圈填满未完成 → 请求三角形；三角形仍不够 → needsSplit。
    /// </summary>
    public static void MarkNeedsReestimate(CommittedEntry entry)
    {
        if (entry.Completed) return;

        if (entry.ReestimateLevel >= 2)
        {
            entry.NeedsSplit = true;
            return;
        }

        SlotKind? target = NextTier(entry.ReestimateLevel);
        if (target is null)
        {
            entry.NeedsSplit = true;
            return;
        }

        entry.PendingReestimate = new PendingReestimate { Next = SlotKindConverter.ToText(target.Value), Count = 1 };
        entry.ReestimateLevel = target.Value == SlotKind.Circle ? 1 : 2;
    }

    /// <summary>
    /// 应用二次/三次预估（数量 = 二次预估的数目，UI 弹窗输入，默认 1）。
    /// 追加 count 个圆圈或三角形；若有待安置的 X（pendingFill）立即画上。
    /// </summary>
    public (CommittedEntry Entry, int Added, string Kind) ApplyReestimate(AppState state, string activityId, double count)
    {
        CommittedEntry? entry = FindCommitted(state, activityId);
        if (entry is null)
        {
            throw new RuleError("该活动不在今日待办中");
        }
        if (double.IsNaN(count) || double.IsInfinity(count) || count != Math.Floor(count) || count < 1)
        {
            throw new RuleError("二次预估的数目必须是 >= 1 的整数");
        }
        int n = (int)count;

        SlotKind? target = entry.PendingReestimate is not null
            ? SlotKindConverter.FromText(entry.PendingReestimate.Next)
            : NextTier(entry.ReestimateLevel);

        if (target is null)
        {
            throw new RuleError("三次预估已用尽，请把活动拆开");
        }

        int cap = Math.Min(n, 99);
        for (int i = 0; i < cap; i++)
        {
            entry.Slots.Add(new Slot { Kind = target.Value, Filled = false });
        }

        if (target.Value == SlotKind.Circle) entry.ReestimateLevel = Math.Max(entry.ReestimateLevel, 1);
        else entry.ReestimateLevel = 2;

        entry.PendingReestimate = null;
        entry.NeedsSplit = false;

        if (entry.PendingFill == true)
        {
            entry.PendingFill = false;
            int idx = entry.Slots.FindIndex(s => !s.Filled);
            if (idx != -1)
            {
                entry.Slots[idx] = new Slot { Kind = entry.Slots[idx].Kind, Filled = true };
            }
            entry.Used = ConsumedSlots(entry);
        }

        return (entry, cap, SlotKindConverter.ToText(target.Value));
    }

    // ---------------- 记录与预估误差（R12） ----------------

    /// <summary>R12：预估误差 = 预留方格总数 − 实际消耗番茄钟数（原书口径：只看已完成活动）。</summary>
    public static int ComputeEstimateError(IReadOnlyList<CommittedEntry>? committed)
    {
        int sum = 0;
        if (committed is null) return sum;
        foreach (CommittedEntry entry in committed)
        {
            if (!entry.Completed) continue;
            sum += ReservedSlots(entry) - ConsumedSlots(entry);
        }
        return sum;
    }

    /// <summary>R12：重估次数 = 当天出现圆圈或三角形的活动条数。</summary>
    public static int CountReestimates(IReadOnlyList<CommittedEntry>? committed)
    {
        int n = 0;
        if (committed is null) return n;
        foreach (CommittedEntry entry in committed)
        {
            if (entry.Slots.Any(s => s.Kind != SlotKind.Box)) n += 1;
        }
        return n;
    }

    public static RecordRow? RecordFor(AppState state, string date)
    {
        if (state.Records is null) return null;
        return state.Records.FirstOrDefault(r => r.Date == date);
    }

    public static RecordRow NewRecord(string date)
    {
        return new RecordRow
        {
            Date = date,
            Pomodoros = 0,
            EstimateError = 0,
            Reestimates = 0,
            Reviewed = false,
            Stages = new ReviewStages
            {
                Tracked = false,
                Recorded = false,
                Processed = false,
                Visualized = false
            }
        };
    }

    /// <summary>对齐 rules.js 的 upsertRecord：按 date 覆盖合并，不存在则追加。</summary>
    public static RecordRow UpsertRecord(AppState state, RecordRow record)
    {
        List<RecordRow> list = state.Records ?? new List<RecordRow>();
        state.Records = list;
        int idx = list.FindIndex(r => r.Date == record.Date);
        if (idx >= 0)
        {
            var merged = new RecordRow
            {
                Date = list[idx].Date,
                Pomodoros = record.Pomodoros,
                EstimateError = record.EstimateError,
                Reestimates = record.Reestimates,
                Reviewed = record.Reviewed,
                Stages = record.Stages
            };
            list[idx] = merged;
            return merged;
        }
        list.Add(record);
        return record;
    }

    /// <summary>关闭一天：把当日数据固化成一条记录（保留已有的 reviewed / stages）。</summary>
    public RecordRow FinalizeDay(AppState state)
    {
        TodayState? day = state.Today;
        string date = day?.Date ?? "";
        // 关闭一天前先按天归档（只有状态里已有 dayArchive 键时才写）
        ArchiveDay(state, date);
        RecordRow? existing = RecordFor(state, date);
        RecordRow record = existing ?? NewRecord(date);
        record.Pomodoros = day?.PomodorosCompleted ?? 0;
        record.EstimateError = ComputeEstimateError(day?.Committed);
        record.Reestimates = CountReestimates(day?.Committed);
        UpsertRecord(state, record);
        return record;
    }

    /// <summary>G4 惰性日切：跨自然日时归档昨天并重建今日待办（未完成活动退回活动清单）。</summary>
    public bool EnsureCurrentDay(AppState state)
    {
        string today = LocalDate();
        if (state.Today is null)
        {
            state.Today = NewTodayState(today);
            return true;
        }
        if (state.Today.Date == today) return false;

        FinalizeDay(state);
        string prevDate = state.Today.Date ?? "";
        state.Today = NewTodayState(today);
        if (state.Timer is not null) state.Timer.VoidedCount = 0;
        foreach (ActivityItem a in state.ActivityList ?? new List<ActivityItem>())
        {
            if (a.CommittedOn == prevDate) a.CommittedOn = null;
        }
        return true;
    }

    /// <summary>今天的记录行（若已建立则同步最新数据）。</summary>
    public static RecordRow? RefreshTodayRecord(AppState state)
    {
        if (state.Today is null) return null;
        string date = state.Today.Date ?? "";
        RecordRow? existing = RecordFor(state, date);
        if (existing is null) return null;
        existing.Pomodoros = state.Today.PomodorosCompleted;
        existing.EstimateError = ComputeEstimateError(state.Today.Committed);
        existing.Reestimates = CountReestimates(state.Today.Committed);
        return existing;
    }

    // ---------------- 按天归档（本机扩展字段，不参与对等同步） ----------------

    /// <summary>按天归档的承诺明细在状态里的键（对齐 Java Rules.KEY_DAY_ARCHIVE）。</summary>
    public const string KeyDayArchive = "dayArchive";

    /// <summary>承诺明细的分类标记（对齐 Java Rules.CAT_*）。</summary>
    public const string CatUnplanned = "unplanned";
    public const string CatToday = "today";
    public const string CatPlanned = "planned";
    public const string CatAnytime = "anytime";

    /// <summary>
    /// 按天归档当天的承诺明细（快照）。
    /// 只有状态里已经存在 dayArchive 键时才写入：归档是本机扩展字段，
    /// 共享 golden 夹具等其它来源的状态没有这个键，写进去会破坏与参考引擎一致的 state 形状。
    /// 对齐 Java Rules.archiveDay(state, date)。
    /// </summary>
    public void ArchiveDay(AppState state, string? date)
    {
        if (state is null || string.IsNullOrEmpty(date)) return;
        if (state.DayArchive is null) return;
        state.DayArchive[date] = SnapshotCommitted(state, state.Today?.Committed, date);
    }

    /// <summary>
    /// 承诺明细快照：activityId / title / completed / used / reserved / category / deadline。
    /// 只留渲染需要的字段，且每项都是新对象，不持有 today.committed 里的可变引用。
    /// 对齐 Java Rules.snapshotCommitted(state, committed, date)。
    /// </summary>
    public static List<ArchivedEntry> SnapshotCommitted(AppState state, IReadOnlyList<CommittedEntry>? committed, string? date)
    {
        var snap = new List<ArchivedEntry>();
        if (committed is null) return snap;
        foreach (CommittedEntry entry in committed)
        {
            string activityId = entry.ActivityId ?? "";
            ActivityItem? activity = state.ActivityList?.FirstOrDefault(a => a.Id == activityId);
            bool unplanned = activity is not null && activity.Unplanned;
            string? deadline = activity is null ? null : StrOrNull(activity.Deadline);
            snap.Add(new ArchivedEntry
            {
                ActivityId = activityId,
                Title = entry.Title ?? "",
                Completed = entry.Completed,
                Used = ConsumedSlots(entry),
                Reserved = ReservedSlots(entry),
                Category = CategoryOf(unplanned, deadline, date),
                Deadline = deadline
            });
        }
        return snap;
    }

    /// <summary>
    /// 分类标记：计划外 → 当日（期限等于参照日）→ 计划（期限晚于参照日）→ 随时。
    /// 对齐 Java Rules.categoryOf(unplanned, deadline, refDate)。
    /// </summary>
    public static string CategoryOf(bool unplanned, string? deadline, string? refDate)
    {
        if (unplanned) return CatUnplanned;
        if (StrOrNull(deadline) is null) return CatAnytime;
        if (refDate is null) return CatAnytime;
        string d = deadline!.Trim();
        if (d == refDate) return CatToday;
        if (string.CompareOrdinal(d, refDate) > 0) return CatPlanned;
        return CatAnytime;
    }

    /// <summary>取某日归档的承诺明细快照（没有归档时返回空列表）。对齐 Java Rules.archivedCommitted。</summary>
    public static List<ArchivedEntry> ArchivedCommitted(AppState state, string? date)
    {
        if (state is null || date is null) return new List<ArchivedEntry>();
        if (state.DayArchive is null) return new List<ArchivedEntry>();
        return state.DayArchive.TryGetValue(date, out List<ArchivedEntry>? list) && list is not null
            ? list
            : new List<ArchivedEntry>();
    }

    // ---------------- 自动安排今天 ----------------

    /// <summary>
    /// 自动安排今天要做的事（清单页「今天」板块的数据来源）。对齐 Java Rules.autoArrangeToday。
    ///
    /// 口径：
    ///   - 候选（今天要做）= 未完成 且（计划外 或 期限已到；期限早于今天的算逾期，仍归今天）；
    ///   - 候选自动进入 today.committed：已有条目原样保留（slots / used / marks / completed 都不动），
    ///     新条目的字段结构与 commitActivities 一致，活动的 committedOn 记为今天；
    ///   - 不再属于今天的条目在「未完成 + 没有消耗过 + 不是当前活动」时移出承诺表；
    ///   - 承诺表保持既有顺序（引擎只回答「谁属于今天」，展示顺序由清单页按期限与预估排）；
    ///   - 没有当前活动且计时空闲时，当前活动自动设为按期限与预估排在最前的未完成条目；
    ///   - 计时进行中（running / paused）绝不改当前活动。
    /// </summary>
    public void AutoArrangeToday(AppState state)
    {
        if (state is null) return;
        TodayState? todayMap = state.Today;
        if (todayMap is null) return;
        string today = (todayMap.Date ?? "").Trim();
        if (today.Length == 0) today = LocalDate();

        List<ActivityItem> activities = state.ActivityList ?? new List<ActivityItem>();
        var byId = new Dictionary<string, ActivityItem>();
        foreach (ActivityItem a in activities)
        {
            if (!string.IsNullOrEmpty(a.Id)) byId[a.Id] = a;
        }

        List<CommittedEntry> committed = todayMap.Committed ?? new List<CommittedEntry>();
        string currentId = (todayMap.CurrentActivityId ?? "").Trim();

        // 候选自动进入承诺表：只补新条目，已有条目的进度一律不动
        var ids = new HashSet<string>();
        foreach (CommittedEntry e in committed)
        {
            if (!string.IsNullOrEmpty(e.ActivityId)) ids.Add(e.ActivityId);
        }
        foreach (ActivityItem a in activities)
        {
            if (string.IsNullOrEmpty(a.Id) || ids.Contains(a.Id)) continue;
            if (!BelongsToToday(a, today)) continue;
            committed.Add(NewCommittedEntry(a));
            ids.Add(a.Id);
            a.CommittedOn = today;
        }

        // 不再属于今天的条目移出承诺表（已完成 / 已消耗 / 计时中的当前活动保留）
        bool timerBusy = !TimerIdle(state);
        var kept = new List<CommittedEntry>();
        foreach (CommittedEntry e in committed)
        {
            string id = e.ActivityId ?? "";
            bool keep = e.Completed
                        || ConsumedSlots(e) > 0
                        || (timerBusy && id == currentId)
                        || StillToday(byId.TryGetValue(id, out ActivityItem? act) ? act : null, today);
            if (keep) kept.Add(e);
        }
        todayMap.Committed = kept;

        // 当前活动已经不在承诺表里（期限改了 / 活动删了）：先置空，再按下面的规则重选
        if (currentId.Length > 0 && !kept.Any(e => e.ActivityId == currentId))
        {
            currentId = "";
            todayMap.CurrentActivityId = "";
        }

        // 没有当前活动且计时空闲时，自动选按期限与预估排在最前的未完成条目
        if (currentId.Length == 0 && TimerIdle(state))
        {
            foreach (CommittedEntry e in SortedCommitted(kept, activities))
            {
                if (e.Completed) continue;
                currentId = e.ActivityId ?? "";
                break;
            }
            if (currentId.Length > 0) todayMap.CurrentActivityId = currentId;
        }
    }

    /// <summary>
    /// 清单页「今天」板块的展示顺序（纯函数，不改状态）。
    /// 未完成在前：期限先后 → 预估由小到大 → 标题；已完成排最后并保持相对顺序。
    /// 对齐 Java Rules.sortedCommitted(entries, activities)。
    /// </summary>
    public static List<CommittedEntry> SortedCommitted(IReadOnlyList<CommittedEntry>? entries, IReadOnlyList<ActivityItem>? activities)
    {
        var result = new List<CommittedEntry>();
        if (entries is null) return result;

        var byId = new Dictionary<string, ActivityItem>();
        if (activities is not null)
        {
            foreach (ActivityItem a in activities)
            {
                if (a is not null) byId[a.Id] = a;
            }
        }

        var open = new List<CommittedEntry>();
        var done = new List<CommittedEntry>();
        foreach (CommittedEntry e in entries)
        {
            if (e is null) continue;
            if (e.Completed) done.Add(e); else open.Add(e);
        }

        // OrderBy 是稳定排序（与 Java Collections.sort 的稳定性一致）
        var sortedOpen = open
            .OrderBy(e => DeadlineOf(byId, e) is null ? 1 : 0)
            .ThenBy(e => DeadlineOf(byId, e) ?? "", StringComparer.Ordinal)
            .ThenBy(e => EstimateOf(byId, e))
            .ThenBy(e => e.Title ?? "", StringComparer.Ordinal)
            .ToList();

        result.AddRange(sortedOpen);
        result.AddRange(done);
        return result;
    }

    /// <summary>活动的期限文本（活动不存在或没有期限时为 null）。</summary>
    private static string? DeadlineOf(IReadOnlyDictionary<string, ActivityItem> byId, CommittedEntry entry)
    {
        ActivityItem? a = byId.TryGetValue(entry.ActivityId ?? "", out ActivityItem? found) ? found : null;
        if (a is null) return null;
        string? d = StrOrNull(a.Deadline);
        return d is null ? null : d.Trim();
    }

    /// <summary>预估番茄数：优先取活动自身预估，活动不在了退回条目预留格数。</summary>
    private static int EstimateOf(IReadOnlyDictionary<string, ActivityItem> byId, CommittedEntry entry)
    {
        ActivityItem? a = byId.TryGetValue(entry.ActivityId ?? "", out ActivityItem? found) ? found : null;
        if (a is not null) return a.Estimate;
        return entry is null ? 0 : ReservedSlots(entry);
    }

    /// <summary>候选（今天要做）：未完成 且（计划外 或 期限已到，含逾期）。</summary>
    private static bool BelongsToToday(ActivityItem? activity, string today)
    {
        if (activity is null) return false;
        if (activity.Done) return false;
        if (activity.Unplanned) return true;
        string? deadline = StrOrNull(activity.Deadline);
        if (deadline is null) return false;
        return string.CompareOrdinal(deadline.Trim(), today) <= 0;
    }

    /// <summary>条目是否仍算今天的事：活动已删除 → 不算；期限排在今天之后 → 不算；今天到期 / 逾期 / 随时 → 算。</summary>
    private static bool StillToday(ActivityItem? activity, string today)
    {
        if (activity is null) return false;
        string? deadline = StrOrNull(activity.Deadline);
        if (deadline is null) return true;
        return string.CompareOrdinal(deadline.Trim(), today) <= 0;
    }

    /// <summary>新承诺条目：字段结构与 commitActivities 的新条目保持一致。</summary>
    private CommittedEntry NewCommittedEntry(ActivityItem activity)
    {
        return new CommittedEntry
        {
            ActivityId = activity.Id,
            Title = activity.Title,
            Slots = BuildSlots(activity.Estimate),
            Completed = false,
            Used = 0,
            InternalMarks = new List<Mark>(),
            ExternalMarks = new List<Mark>(),
            ReestimateLevel = 0,
            PendingReestimate = null,
            NeedsSplit = false
        };
    }

    /// <summary>计时空闲（没有 running / paused 的番茄钟）。</summary>
    private static bool TimerIdle(AppState state)
    {
        TimerState? t = state.Timer;
        if (t is null) return true;
        string status = t.Status ?? "idle";
        return status != "running" && status != "paused";
    }

    /// <summary>JS 的 (x || null)：空串折叠为 null。</summary>
    private static string? StrOrNull(string? value)
    {
        return string.IsNullOrEmpty(value) ? null : value;
    }
}
