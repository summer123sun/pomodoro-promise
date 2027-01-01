using System.Text.Json;
using System.Text.Json.Serialization;

namespace PomodoroPromise.Domain;

/// <summary>
/// 状态数据模型。
///
/// 重要：属性声明顺序 = 服务端对象字面量的键顺序。
/// 序列化键序有既有契约（golden 回放与前版本数据兼容），因此**不可随意调整声明顺序**。
/// </summary>
public sealed class AppState
{
    [JsonPropertyName("version")] public int Version { get; set; } = 1;
    [JsonPropertyName("settings")] public Settings Settings { get; set; } = new();
    [JsonPropertyName("activityList")] public List<ActivityItem> ActivityList { get; set; } = new();
    [JsonPropertyName("today")] public TodayState Today { get; set; } = new();
    [JsonPropertyName("records")] public List<RecordRow> Records { get; set; } = new();
    [JsonPropertyName("timer")] public TimerState Timer { get; set; } = new();

    /// <summary>
    /// 按天归档的承诺明细（**本机扩展字段**，不参与对等同步；对应 Java Rules.KEY_DAY_ARCHIVE）。
    /// 键 = 自然日 YYYY-MM-DD，值 = 当天承诺明细的渲染快照。
    /// 缺省为 null（键不存在）：与 Java 侧一致——只有状态里已经存在该键时才写入归档。
    /// </summary>
    [JsonPropertyName("dayArchive")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public Dictionary<string, List<ArchivedEntry>>? DayArchive { get; set; }

    /// <summary>
    /// 未识别的顶层字段原样保留（导入备份时形状不变，避免往返后与对端不同形）。
    /// System.Text.Json 把这些字段写在**已声明属性之后**，既有键的相对顺序不变。
    /// </summary>
    [JsonExtensionData]
    public Dictionary<string, JsonElement>? ExtensionData { get; set; }
}

/// <summary>
/// 按天归档里的单条承诺快照（只保留渲染需要的字段，对齐 Java Rules.snapshotCommitted）。
/// </summary>
public sealed class ArchivedEntry
{
    [JsonPropertyName("activityId")] public string ActivityId { get; set; } = "";
    [JsonPropertyName("title")] public string Title { get; set; } = "";
    [JsonPropertyName("completed")] public bool Completed { get; set; }
    [JsonPropertyName("used")] public int Used { get; set; }
    [JsonPropertyName("reserved")] public int Reserved { get; set; }
    [JsonPropertyName("category")] public string Category { get; set; } = "";
    [JsonPropertyName("deadline")] public string? Deadline { get; set; }
}

public sealed class Settings
{
    [JsonPropertyName("userName")] public string UserName { get; set; } = "";
    [JsonPropertyName("pomodoroMinutes")] public int PomodoroMinutes { get; set; } = 25;
    [JsonPropertyName("shortBreakMinutes")] public int ShortBreakMinutes { get; set; } = 5;
    [JsonPropertyName("longBreakMinutes")] public int LongBreakMinutes { get; set; } = 20;
    [JsonPropertyName("longBreakEvery")] public int LongBreakEvery { get; set; } = 4;
    [JsonPropertyName("bufferDays")] public int BufferDays { get; set; } = 10;
    [JsonPropertyName("soundEnabled")] public bool SoundEnabled { get; set; } = true;
}

public sealed class ActivityItem
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("title")] public string Title { get; set; } = "";
    [JsonPropertyName("estimate")] public int Estimate { get; set; }
    [JsonPropertyName("deadline")] public string? Deadline { get; set; }
    [JsonPropertyName("unplanned")] public bool Unplanned { get; set; }
    [JsonPropertyName("done")] public bool Done { get; set; }
    [JsonPropertyName("doneAt")] public string? DoneAt { get; set; }
    [JsonPropertyName("createdAt")] public string? CreatedAt { get; set; }
    [JsonPropertyName("committedOn")] public string? CommittedOn { get; set; }
}

public sealed class TodayState
{
    [JsonPropertyName("date")] public string Date { get; set; } = "";
    [JsonPropertyName("committed")] public List<CommittedEntry> Committed { get; set; } = new();
    [JsonPropertyName("unplannedUrgent")] public List<UnplannedUrgent> UnplannedUrgent { get; set; } = new();
    [JsonPropertyName("currentActivityId")] public string? CurrentActivityId { get; set; }
    [JsonPropertyName("pomodorosCompleted")] public int PomodorosCompleted { get; set; }
    [JsonPropertyName("pomodorosByMinutes")] public SortedDictionary<string, int> PomodorosByMinutes { get; set; } = new(NumericStringComparer.Instance);

    /// <summary>
    /// 桌面端相对服务器 state.json 的**唯一**扩展（SPEC §13.3）：回顾页每日笔记（Markdown）。
    /// 桌面端唯一扩展字段（不参与对等同步，同步合并时保留本机值）。
    /// </summary>
    [JsonPropertyName("notes")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Notes { get; set; }
}

public sealed class CommittedEntry
{
    [JsonPropertyName("activityId")] public string ActivityId { get; set; } = "";
    [JsonPropertyName("title")] public string Title { get; set; } = "";
    [JsonPropertyName("slots")] public List<Slot> Slots { get; set; } = new();
    [JsonPropertyName("completed")] public bool Completed { get; set; }
    [JsonPropertyName("used")] public int Used { get; set; }
    [JsonPropertyName("internalMarks")] public List<Mark> InternalMarks { get; set; } = new();
    [JsonPropertyName("externalMarks")] public List<Mark> ExternalMarks { get; set; } = new();
    [JsonPropertyName("reestimateLevel")] public int ReestimateLevel { get; set; }
    [JsonPropertyName("pendingReestimate")] public PendingReestimate? PendingReestimate { get; set; }
    [JsonPropertyName("needsSplit")] public bool NeedsSplit { get; set; }

    /// <summary>
    /// drawX 在没有空 slot 时追加的标记。
    /// 服务端是**动态追加**的键（只有触发过才存在），因此这里用可空 + 缺省省略，
    /// 保证 C# 序列化出的键集合与既有契约一致（golden 回放逐键序比对依赖这一点）。
    /// </summary>
    [JsonPropertyName("pendingFill")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public bool? PendingFill { get; set; }
}

public sealed class Slot
{
    [JsonPropertyName("kind")] public SlotKind Kind { get; set; } = SlotKind.Box;
    [JsonPropertyName("filled")] public bool Filled { get; set; }
}

public sealed class Mark
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("at")] public string At { get; set; } = "";
    [JsonPropertyName("title")] public string Title { get; set; } = "";
}

public sealed class UnplannedUrgent
{
    [JsonPropertyName("id")] public string Id { get; set; } = "";
    [JsonPropertyName("title")] public string Title { get; set; } = "";
    [JsonPropertyName("from")] public string From { get; set; } = "";
    [JsonPropertyName("at")] public string At { get; set; } = "";
    [JsonPropertyName("done")] public bool Done { get; set; }
}

public sealed class RecordRow
{
    [JsonPropertyName("date")] public string Date { get; set; } = "";
    [JsonPropertyName("pomodoros")] public int Pomodoros { get; set; }
    [JsonPropertyName("estimateError")] public int EstimateError { get; set; }
    [JsonPropertyName("reestimates")] public int Reestimates { get; set; }
    [JsonPropertyName("reviewed")] public bool Reviewed { get; set; }
    [JsonPropertyName("stages")] public ReviewStages Stages { get; set; } = new();
}

public sealed class ReviewStages
{
    [JsonPropertyName("tracked")] public bool Tracked { get; set; }
    [JsonPropertyName("recorded")] public bool Recorded { get; set; }
    [JsonPropertyName("processed")] public bool Processed { get; set; }
    [JsonPropertyName("visualized")] public bool Visualized { get; set; }
}

public sealed class TimerState
{
    [JsonPropertyName("status")] public string Status { get; set; } = "idle";
    [JsonPropertyName("kind")] public string Kind { get; set; } = "focus";
    [JsonPropertyName("minutes")] public int Minutes { get; set; } = 25;
    [JsonPropertyName("activityId")] public string? ActivityId { get; set; }
    [JsonPropertyName("startedAt")] public string? StartedAt { get; set; }
    [JsonPropertyName("endsAt")] public string? EndsAt { get; set; }
    [JsonPropertyName("remainingSeconds")] public int RemainingSeconds { get; set; }
    [JsonPropertyName("voidedCount")] public int VoidedCount { get; set; }
    [JsonPropertyName("settled")] public SettledInfo? Settled { get; set; }
    [JsonPropertyName("ringing")] public bool Ringing { get; set; }
}

public sealed class SettledInfo
{
    [JsonPropertyName("at")] public string At { get; set; } = "";
    [JsonPropertyName("kind")] public string Kind { get; set; } = "";
    [JsonPropertyName("minutes")] public int Minutes { get; set; }
    [JsonPropertyName("activityId")] public string? ActivityId { get; set; }
}

public sealed class PendingReestimate
{
    [JsonPropertyName("next")] public string Next { get; set; } = "";
    [JsonPropertyName("count")] public int Count { get; set; }
}

/// <summary>
/// 字符串键排序器：数字型字符串按**数值**升序（与 JavaScript 对象整型键的枚举顺序一致），
/// 其余按序号比较。这样 pomodorosByMinutes 的键序在 C# 与 JS 两侧完全相同。
/// </summary>
public sealed class NumericStringComparer : IComparer<string>
{
    public static readonly NumericStringComparer Instance = new();

    public int Compare(string? x, string? y)
    {
        if (ReferenceEquals(x, y)) return 0;
        if (x is null) return -1;
        if (y is null) return 1;

        bool nx = long.TryParse(x, out long xv);
        bool ny = long.TryParse(y, out long yv);
        if (nx && ny) return xv.CompareTo(yv);
        if (nx) return -1;
        if (ny) return 1;
        return string.CompareOrdinal(x, y);
    }
}
