using System.Globalization;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace PomodoroPromise.Domain;

// ---------------- 入参（JsonElement 口径，区分「未提供」与「显式 null」） ----------------

public sealed class ActivityInput
{
    public JsonElement Title { get; set; }
    public JsonElement Estimate { get; set; }
    public JsonElement Deadline { get; set; }
    public JsonElement Unplanned { get; set; }
}

public sealed class CommitInput
{
    public JsonElement ActivityIds { get; set; }
}

public sealed class ActivityIdInput
{
    public JsonElement ActivityId { get; set; }
}

public sealed class SlotInput
{
    public JsonElement ActivityId { get; set; }
    public JsonElement ReestimateCount { get; set; }
}

public sealed class ReviewInput
{
    public JsonElement Date { get; set; }
    public JsonElement Stage { get; set; }
}

public sealed class SettingsInput
{
    public JsonElement UserName { get; set; }
    public JsonElement PomodoroMinutes { get; set; }
    public JsonElement ShortBreakMinutes { get; set; }
    public JsonElement LongBreakMinutes { get; set; }
    public JsonElement LongBreakEvery { get; set; }
    public JsonElement BufferDays { get; set; }
    public JsonElement SoundEnabled { get; set; }
}

public sealed class ImportInput
{
    public JsonElement State { get; set; }
}

// ---------------- 出参（属性顺序 = 服务端 common.ok(state, extra) 的键序） ----------------

public sealed class ActivitiesListResult
{
    [JsonPropertyName("ok")] public bool Ok { get; set; } = true;
    [JsonPropertyName("activities")] public List<ActivityItem> Activities { get; set; } = new();
}

public sealed class ActivityResult
{
    [JsonPropertyName("ok")] public bool Ok { get; set; } = true;
    [JsonPropertyName("activity")] public ActivityItem Activity { get; set; } = new();
    [JsonPropertyName("warnings")] public List<string> Warnings { get; set; } = new();
}

public sealed class RemovedResult
{
    [JsonPropertyName("ok")] public bool Ok { get; set; } = true;
    [JsonPropertyName("removed")] public string Removed { get; set; } = "";
}

public sealed class OkResult
{
    [JsonPropertyName("ok")] public bool Ok { get; set; } = true;
}

public sealed class WarningsResult
{
    [JsonPropertyName("ok")] public bool Ok { get; set; } = true;
    [JsonPropertyName("warnings")] public List<string> Warnings { get; set; } = new();
}

public sealed class MarkResult
{
    [JsonPropertyName("ok")] public bool Ok { get; set; } = true;
    [JsonPropertyName("mark")] public Mark Mark { get; set; } = new();
}

public sealed class SlotDrawnResult
{
    [JsonPropertyName("ok")] public bool Ok { get; set; } = true;
    [JsonPropertyName("drawn")] public bool Drawn { get; set; }
    [JsonPropertyName("entry")] public CommittedEntry Entry { get; set; } = new();
}

public sealed class SlotReestimatedResult
{
    [JsonPropertyName("ok")] public bool Ok { get; set; } = true;
    [JsonPropertyName("reestimated")] public int Reestimated { get; set; }
    [JsonPropertyName("kind")] public string Kind { get; set; } = "";
    [JsonPropertyName("entry")] public CommittedEntry Entry { get; set; } = new();
}

public sealed class EntryResult
{
    [JsonPropertyName("ok")] public bool Ok { get; set; } = true;
    [JsonPropertyName("entry")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public CommittedEntry? Entry { get; set; }
}

public sealed class TimerResult
{
    [JsonPropertyName("ok")] public bool Ok { get; set; } = true;
    [JsonPropertyName("timer")] public TimerView Timer { get; set; } = new();
}

public sealed class TodayRecordRow
{
    [JsonPropertyName("date")] public string Date { get; set; } = "";
    [JsonPropertyName("pomodoros")] public int Pomodoros { get; set; }
    [JsonPropertyName("estimateError")] public int EstimateError { get; set; }
    [JsonPropertyName("reestimates")] public int Reestimates { get; set; }
    [JsonPropertyName("reviewed")] public bool Reviewed { get; set; }
    [JsonPropertyName("stages")] public ReviewStages Stages { get; set; } = new();
    [JsonPropertyName("live")] public bool Live { get; set; }
}

/// <summary>
/// 某一天的承诺明细与聚合量（只读）。对齐 Java LocalEndpoints.todayDay(state, date)。
/// 今天取活数据（today.committed），历史取 dayArchive 里的快照，未来没有归档即为空。
/// </summary>
public sealed class TodayDayResult
{
    [JsonPropertyName("ok")] public bool Ok { get; set; } = true;
    [JsonPropertyName("date")] public string Date { get; set; } = "";
    [JsonPropertyName("committed")] public List<ArchivedEntry> Committed { get; set; } = new();
    [JsonPropertyName("isToday")] public bool IsToday { get; set; }
    [JsonPropertyName("pomodoros")] public int Pomodoros { get; set; }
    [JsonPropertyName("estimateError")] public int EstimateError { get; set; }
    [JsonPropertyName("reestimates")] public int Reestimates { get; set; }
}

public sealed class RecordsListResult
{
    [JsonPropertyName("ok")] public bool Ok { get; set; } = true;
    [JsonPropertyName("records")] public List<RecordRow> Records { get; set; } = new();
    [JsonPropertyName("today")] public TodayRecordRow Today { get; set; } = new();
}

public sealed class ReviewPayload
{
    [JsonPropertyName("date")] public string Date { get; set; } = "";
    [JsonPropertyName("pomodoros")] public int Pomodoros { get; set; }
    [JsonPropertyName("estimateError")] public int EstimateError { get; set; }
    [JsonPropertyName("reestimates")] public int Reestimates { get; set; }
    [JsonPropertyName("stages")] public ReviewStages Stages { get; set; } = new();
    [JsonPropertyName("reviewed")] public bool Reviewed { get; set; }
    [JsonPropertyName("stats")] public StatsResult Stats { get; set; } = new();
    [JsonPropertyName("notes")] public List<string> Notes { get; set; } = new();
}

public sealed class ReviewResult
{
    [JsonPropertyName("ok")] public bool Ok { get; set; } = true;
    [JsonPropertyName("review")] public ReviewPayload Review { get; set; } = new();
}

public sealed class StatsOnlyResult
{
    [JsonPropertyName("ok")] public bool Ok { get; set; } = true;
    [JsonPropertyName("stats")] public StatsResult Stats { get; set; } = new();
}

public sealed class SettingsResult
{
    [JsonPropertyName("ok")] public bool Ok { get; set; } = true;
    [JsonPropertyName("settings")] public Settings Settings { get; set; } = new();
}

public sealed class ImportResult
{
    [JsonPropertyName("ok")] public bool Ok { get; set; } = true;
    [JsonPropertyName("imported")] public bool Imported { get; set; }
}

/// <summary>
/// 应用服务层（用例语义）。
/// 本地业务服务：activities / today / timer / records / settings 五组操作。
/// 桌面端离线自包含，没有 REST 层，这些用户可见行为（warning 文案、回顾结论、取值范围校验、
/// 导入覆盖语义）必须内联，否则与 Web / 安卓端行为不一致。
/// </summary>
public sealed class AppService
{
    private readonly Rules _rules;
    private readonly Stats _stats;
    private readonly TimerEngine _timer;

    public AppService(Rules rules, Stats stats, TimerEngine timer)
    {
        _rules = rules;
        _stats = stats;
        _timer = timer;
    }

    // ---------------- activities ----------------

    /// <summary>活动清单（只列未完成的）。</summary>
    public ActivitiesListResult ActivitiesList(AppState state)
    {
        return new ActivitiesListResult
        {
            Ok = true,
            Activities = state.ActivityList.Where(a => !a.Done).ToList()
        };
    }

    /// <summary>新增活动。</summary>
    public ActivityResult ActivitiesCreate(AppState state, ActivityInput? body)
    {
        JsonElement titleEl = body?.Title ?? default;
        JsonElement estimateEl = body?.Estimate ?? default;
        JsonElement deadlineEl = body?.Deadline ?? default;
        JsonElement unplannedEl = body?.Unplanned ?? default;

        string title = JsValue.StrOrEmpty(titleEl).Trim();
        if (title.Length == 0)
        {
            throw new RuleError("活动标题不能为空");
        }

        int estimate = _rules.ValidateEstimate(
            JsValue.Provided(estimateEl) ? estimateEl : (object?)0d);

        var activity = new ActivityItem
        {
            Id = _rules.Uid("a"),
            Title = title,
            Estimate = estimate,
            Deadline = JsValue.StrOrNull(deadlineEl),
            Unplanned = JsValue.Truthy(unplannedEl),
            Done = false,
            DoneAt = null,
            CreatedAt = _rules.NowIso(),
            CommittedOn = null
        };
        state.ActivityList.Add(activity);

        return new ActivityResult { Ok = true, Activity = activity, Warnings = WarningsFor(activity) };
    }

    /// <summary>修改活动（改预估时会同步重算已承诺条目的 slots）。</summary>
    public ActivityResult ActivitiesUpdate(AppState state, string id, ActivityInput? body)
    {
        ActivityItem? activity = state.ActivityList.FirstOrDefault(a => a.Id == id);
        if (activity is null)
        {
            throw new RuleError("活动不存在");
        }

        JsonElement titleEl = body?.Title ?? default;
        JsonElement estimateEl = body?.Estimate ?? default;
        JsonElement deadlineEl = body?.Deadline ?? default;
        JsonElement unplannedEl = body?.Unplanned ?? default;

        if (JsValue.Provided(titleEl))
        {
            string title = JsValue.Str(titleEl).Trim();
            if (title.Length == 0)
            {
                throw new RuleError("活动标题不能为空");
            }
            activity.Title = title;
        }

        if (JsValue.Provided(estimateEl))
        {
            activity.Estimate = _rules.ValidateEstimate(estimateEl);
        }

        if (JsValue.Provided(deadlineEl))
        {
            activity.Deadline = JsValue.StrOrNull(deadlineEl);
        }

        if (JsValue.Provided(unplannedEl))
        {
            activity.Unplanned = JsValue.Truthy(unplannedEl);
        }

        CommittedEntry? entry = _rules.FindCommitted(state, activity.Id);
        if (entry is not null)
        {
            entry.Title = activity.Title;
            if (JsValue.Provided(estimateEl))
            {
                var boxes = entry.Slots.Where(s => s.Kind == SlotKind.Box).ToList();
                int filled = boxes.Count(s => s.Filled);
                if (activity.Estimate < filled)
                {
                    throw new RuleError("预估不能小于已完成的番茄钟数（" + filled + "）");
                }
                var rest = entry.Slots.Where(s => s.Kind != SlotKind.Box).ToList();
                var newBoxes = new List<Slot>();
                for (int i = 0; i < activity.Estimate; i++)
                {
                    newBoxes.Add(new Slot { Kind = SlotKind.Box, Filled = i < filled });
                }
                entry.Slots = newBoxes.Concat(rest).ToList();
            }
        }

        return new ActivityResult { Ok = true, Activity = activity, Warnings = WarningsFor(activity) };
    }

    /// <summary>删除活动。</summary>
    public RemovedResult ActivitiesRemove(AppState state, string id)
    {
        int idx = state.ActivityList.FindIndex(a => a.Id == id);
        if (idx == -1)
        {
            throw new RuleError("活动不存在");
        }
        ActivityItem removed = state.ActivityList[idx];
        state.ActivityList.RemoveAt(idx);
        state.Today.Committed = state.Today.Committed.Where(e => e.ActivityId != id).ToList();
        if (state.Today.CurrentActivityId == id)
        {
            state.Today.CurrentActivityId = null;
        }
        return new RemovedResult { Ok = true, Removed = removed.Id };
    }

    /// <summary>R5：预估超过 7 个番茄钟必须拆分（UI 强提示，服务端只提示不阻断）。</summary>
    private static List<string> WarningsFor(ActivityItem activity)
    {
        var warnings = new List<string>();
        if (activity.Estimate > 7)
        {
            warnings.Add("预估 " + activity.Estimate + " 个番茄钟已超过 7 个，建议拆分成多个活动（太复杂则预估不准）。");
        }
        return warnings;
    }

    // ---------------- today ----------------

    /// <summary>R10 承诺制：从活动清单挑选今日待办；超过日流量给出软提示（不阻断）。</summary>
    public WarningsResult TodayCommit(AppState state, CommitInput? body)
    {
        JsonElement idsEl = body?.ActivityIds ?? default;
        var ids = new List<string>();
        if (JsValue.Truthy(idsEl) && idsEl.ValueKind == JsonValueKind.Array)
        {
            foreach (JsonElement item in idsEl.EnumerateArray())
            {
                ids.Add(JsValue.Str(item));
            }
        }
        if (ids.Count == 0)
        {
            throw new RuleError("请至少选择一个活动");
        }

        List<CommittedEntry> committed = _rules.CommitActivities(state, ids);

        var warnings = new List<string>();
        int total = 0;
        var reserved = new List<int>(committed.Count);
        foreach (CommittedEntry e in committed)
        {
            int n = Rules.ReservedSlots(e);
            reserved.Add(n);
            total += n;
        }
        double flow = state.Settings.PomodoroMinutes != 0 ? DailyFlow(state) : 0;
        if (flow > 0 && total > flow)
        {
            warnings.Add("今日承诺共 " + total + " 个番茄钟，超过你近 6 个已完成自然日的日均产能（" + JsMath.ToJsNumberString(flow) + " 个），建议精简一些。");
        }
        for (int i = 0; i < committed.Count; i++)
        {
            if (reserved[i] > 7)
            {
                warnings.Add("「" + committed[i].Title + "」预估超过 7 个番茄钟，建议拆分。");
            }
        }

        return new WarningsResult { Ok = true, Warnings = warnings };
    }

    /// <summary>R14：当下清单是二进制的。</summary>
    public OkResult TodayPick(AppState state, ActivityIdInput? body)
    {
        JsonElement idEl = body?.ActivityId ?? default;
        string activityId = JsValue.Provided(idEl) ? JsValue.Str(idEl) : "";
        CommittedEntry? entry = _rules.FindCommitted(state, activityId);
        if (entry is null)
        {
            throw new RuleError("该活动不在今日待办中");
        }
        _rules.PickActivity(state, activityId);
        return new OkResult { Ok = true };
    }

    /// <summary>R7/R8/R9：中断只做标记，计时继续跑。</summary>
    public MarkResult TodayMark(AppState state, MarkInput? body)
    {
        Mark mark = _rules.MarkInterruption(state, body);
        return new MarkResult { Ok = true, Mark = mark };
    }

    /// <summary>画 X：给下一个空 slot 打叉；并触发 R6 重估序列。</summary>
    public object TodaySlot(AppState state, SlotInput? body)
    {
        JsonElement idEl = body?.ActivityId ?? default;
        JsonElement countEl = body?.ReestimateCount ?? default;
        string activityId = JsValue.Provided(idEl) ? JsValue.Str(idEl) : "";

        CommittedEntry? entry = _rules.FindCommitted(state, activityId);
        if (entry is null)
        {
            throw new RuleError("该活动不在今日待办中");
        }

        if (JsValue.Provided(countEl))
        {
            var res = _rules.ApplyReestimate(state, activityId, JsValue.Number(countEl));
            return new SlotReestimatedResult
            {
                Ok = true,
                Reestimated = res.Added,
                Kind = res.Kind,
                Entry = res.Entry
            };
        }

        var drawn = _rules.DrawX(state, activityId);
        return new SlotDrawnResult { Ok = true, Drawn = drawn.Drawn, Entry = drawn.Entry };
    }

    /// <summary>活动完成：划掉并从活动清单移除（done=true 保留归档）。</summary>
    public EntryResult TodayFinish(AppState state, ActivityIdInput? body)
    {
        JsonElement idEl = body?.ActivityId ?? default;
        string activityId = JsValue.Provided(idEl) ? JsValue.Str(idEl) : "";
        CommittedEntry? entry = _rules.FinishActivity(state, activityId);
        return new EntryResult { Ok = true, Entry = entry };
    }

    /// <summary>撤销完成。</summary>
    public EntryResult TodayUndoFinish(AppState state, ActivityIdInput? body)
    {
        JsonElement idEl = body?.ActivityId ?? default;
        string activityId = JsValue.Provided(idEl) ? JsValue.Str(idEl) : "";
        CommittedEntry? entry = _rules.UndoFinish(state, activityId);
        return new EntryResult { Ok = true, Entry = entry };
    }

    /// <summary>日流量（最近 6 个已完成自然日（不含当日）的日均产能，保留 1 位小数）。</summary>
    public double DailyFlow(AppState state)
    {
        return _stats.DailyFlow(state);
    }

    /// <summary>
    /// 老状态升级：补一个空的按天归档容器（本地扩展字段，不参与同步）。
    /// 对齐 Java LocalEndpoints.dispatch 里的 ensureDayArchive。
    /// </summary>
    public static bool EnsureDayArchive(AppState state)
    {
        if (state.DayArchive is not null) return false;
        state.DayArchive = new Dictionary<string, List<ArchivedEntry>>();
        return true;
    }

    /// <summary>
    /// 取某一天的承诺明细与聚合量（只读）：
    /// 今天取活数据（today.committed 的快照），历史取 dayArchive 里的快照，未来没有归档即为空。
    /// 对齐 Java LocalEndpoints.todayDay(state, date)。
    /// </summary>
    public TodayDayResult TodayDay(AppState state, string? date)
    {
        string day = string.IsNullOrEmpty(date) || date.Trim().Length == 0
            ? _rules.LocalDate()
            : date.Trim();
        bool isToday = day == _rules.LocalDate();

        List<ArchivedEntry> committed;
        int pomodoros;
        int estimateError;
        int reestimates;
        if (isToday)
        {
            var live = state.Today?.Committed;
            committed = Rules.SnapshotCommitted(state, live, day);
            pomodoros = state.Today?.PomodorosCompleted ?? 0;
            estimateError = Rules.ComputeEstimateError(live);
            reestimates = Rules.CountReestimates(live);
        }
        else
        {
            committed = Rules.ArchivedCommitted(state, day);
            RecordRow? record = Rules.RecordFor(state, day);
            pomodoros = record?.Pomodoros ?? 0;
            estimateError = record?.EstimateError ?? 0;
            reestimates = record?.Reestimates ?? 0;
        }

        return new TodayDayResult
        {
            Ok = true,
            Date = day,
            Committed = committed,
            IsToday = isToday,
            Pomodoros = pomodoros,
            EstimateError = estimateError,
            Reestimates = reestimates
        };
    }

    // ---------------- timer ----------------

    public TimerResult TimerStart(AppState state, TimerInput? body)
    {
        _timer.StartTimer(state, body);
        return new TimerResult { Ok = true, Timer = _timer.TimerState(state) };
    }

    public TimerResult TimerPause(AppState state)
    {
        _timer.PauseTimer(state);
        return new TimerResult { Ok = true, Timer = _timer.TimerState(state) };
    }

    public TimerResult TimerResume(AppState state)
    {
        _timer.ResumeTimer(state);
        return new TimerResult { Ok = true, Timer = _timer.TimerState(state) };
    }

    /// <summary>R1：主动放弃 → 该钟作废，不计入任何统计。</summary>
    public TimerResult TimerStop(AppState state)
    {
        _timer.StopTimer(state);
        return new TimerResult { Ok = true, Timer = _timer.TimerState(state) };
    }

    public TimerResult TimerAck(AppState state)
    {
        _timer.AckTimer(state);
        return new TimerResult { Ok = true, Timer = _timer.TimerState(state) };
    }

    public TimerResult TimerStateOnly(AppState state)
    {
        _timer.SettleIfDue(state);
        return new TimerResult { Ok = true, Timer = _timer.TimerState(state) };
    }

    // ---------------- records / review ----------------

    /// <summary>全部记录（按日期倒序）+ 今日实时记录。</summary>
    public RecordsListResult RecordsList(AppState state)
    {
        var sorted = state.Records.OrderByDescending(r => r.Date, StringComparer.Ordinal).ToList();
        string today = _rules.LocalDate();
        RecordRow? todayRecord = Rules.RecordFor(state, today);

        var todayRow = new TodayRecordRow
        {
            Date = today,
            Pomodoros = state.Today.PomodorosCompleted,
            EstimateError = Rules.ComputeEstimateError(state.Today.Committed),
            Reestimates = Rules.CountReestimates(state.Today.Committed),
            Reviewed = todayRecord?.Reviewed ?? false,
            Stages = todayRecord?.Stages ?? new ReviewStages
            {
                Tracked = false,
                Recorded = false,
                Processed = false,
                Visualized = false
            },
            Live = true
        };

        return new RecordsListResult { Ok = true, Records = sorted, Today = todayRow };
    }

    /// <summary>R11 每日回顾四步：跟踪 → 记录 → 处理 → 可视化；每一步留痕，visualized 时置 reviewed=true。</summary>
    public ReviewResult Review(AppState state, ReviewInput? body)
    {
        JsonElement dateEl = body?.Date ?? default;
        JsonElement stageEl = body?.Stage ?? default;

        string date = JsValue.Provided(dateEl) ? JsValue.Str(dateEl) : _rules.LocalDate();
        string stage = JsValue.Provided(stageEl) ? JsValue.Str(stageEl) : "recorded";

        var order = new[] { "tracked", "recorded", "processed", "visualized" };
        if (!order.Contains(stage))
        {
            throw new RuleError("未知的回顾阶段：" + stage);
        }

        RecordRow? existing = Rules.RecordFor(state, date);
        RecordRow record = existing ?? Rules.NewRecord(date);

        if (date == _rules.LocalDate())
        {
            record.Pomodoros = state.Today.PomodorosCompleted;
            record.EstimateError = Rules.ComputeEstimateError(state.Today.Committed);
            record.Reestimates = Rules.CountReestimates(state.Today.Committed);
        }

        record.Stages ??= new ReviewStages();
        switch (stage)
        {
            case "tracked": record.Stages.Tracked = true; break;
            case "recorded": record.Stages.Recorded = true; break;
            case "processed": record.Stages.Processed = true; break;
            case "visualized": record.Stages.Visualized = true; break;
        }
        if (stage == "visualized") record.Reviewed = true;

        Rules.UpsertRecord(state, record);

        return new ReviewResult { Ok = true, Review = BuildReview(state, record) };
    }

    private ReviewPayload BuildReview(AppState state, RecordRow record)
    {
        StatsResult s = _stats.BuildStats(state);
        return new ReviewPayload
        {
            Date = record.Date,
            Pomodoros = record.Pomodoros,
            EstimateError = record.EstimateError,
            Reestimates = record.Reestimates,
            Stages = record.Stages,
            Reviewed = record.Reviewed,
            Stats = s,
            Notes = NotesFor(record, s)
        };
    }

    private static List<string> NotesFor(RecordRow record, StatsResult s)
    {
        var notes = new List<string>();
        int err = record.EstimateError;
        if (err > 0) notes.Add("总体高估 " + err + " 个番茄钟：可以适当压低预估。");
        else if (err < 0) notes.Add("总体低估 " + Math.Abs(err) + " 个番茄钟：预估偏乐观，考虑上调或拆分活动。");
        else notes.Add("预估误差为 0：估计与实际刚好吻合。");

        if (record.Reestimates != 0) notes.Add("有 " + record.Reestimates + " 条活动发生过重估：反复低估说明活动太复杂。");
        else notes.Add("没有重估：预估一次到位。");

        RopeStats rope = s.DrumBufferRope;
        if (rope.Status == "surplus")
        {
            notes.Add("缓冲区过剩（" + rope.Buffer + " > 目标 " + JsMath.RoundToInt(rope.Target) + "）：清单里选项太多，容易挑花眼。");
        }
        else if (rope.Status == "scarce")
        {
            notes.Add("缓冲区萧条（" + rope.Buffer + " < 目标 " + JsMath.RoundToInt(rope.Target) + "）：清单太空，可以再补充一些活动。");
        }
        else
        {
            notes.Add("缓冲区与目标相当（" + rope.Buffer + " ≈ 目标 " + JsMath.RoundToInt(rope.Target) + "），节奏健康。");
        }

        return notes;
    }

    /// <summary>统计：日均番茄数、平均每活动番茄数、平均滞留天数、鼓-缓冲区-绳子。</summary>
    public StatsOnlyResult StatsOnly(AppState state)
    {
        return new StatsOnlyResult { Ok = true, Stats = _stats.BuildStats(state) };
    }

    // ---------------- settings ----------------

    public SettingsResult SettingsGet(AppState state)
    {
        return new SettingsResult { Ok = true, Settings = state.Settings };
    }

    /// <summary>更新设置（取值范围与服务端一致）。</summary>
    public SettingsResult SettingsUpdate(AppState state, SettingsInput? body)
    {
        Settings s = state.Settings;

        JsonElement userNameEl = body?.UserName ?? default;
        JsonElement pomoEl = body?.PomodoroMinutes ?? default;
        JsonElement sbEl = body?.ShortBreakMinutes ?? default;
        JsonElement lbEl = body?.LongBreakMinutes ?? default;
        JsonElement everyEl = body?.LongBreakEvery ?? default;
        JsonElement daysEl = body?.BufferDays ?? default;
        JsonElement soundEl = body?.SoundEnabled ?? default;

        if (JsValue.Provided(userNameEl))
        {
            string name = JsValue.Str(userNameEl);
            s.UserName = name.Length > 40 ? name[..40] : name;
        }
        if (JsValue.Provided(pomoEl)) s.PomodoroMinutes = IntInRange(pomoEl, 1, 180, "番茄钟长度");
        if (JsValue.Provided(sbEl)) s.ShortBreakMinutes = IntInRange(sbEl, 1, 60, "短休息长度");
        if (JsValue.Provided(lbEl)) s.LongBreakMinutes = IntInRange(lbEl, 1, 120, "长休息长度");
        if (JsValue.Provided(everyEl)) s.LongBreakEvery = IntInRange(everyEl, 1, 12, "长休息间隔");
        if (JsValue.Provided(daysEl)) s.BufferDays = IntInRange(daysEl, 1, 90, "缓冲区天数");
        if (JsValue.Provided(soundEl)) s.SoundEnabled = JsValue.Truthy(soundEl);

        return new SettingsResult { Ok = true, Settings = s };
    }

    private static int IntInRange(JsonElement raw, int min, int max, string label)
    {
        double n = JsValue.Number(raw);
        if (double.IsNaN(n) || double.IsInfinity(n) || n != Math.Floor(n) || n < min || n > max)
        {
            throw new RuleError(label + "必须是 " + min + "~" + max + " 的整数");
        }
        return (int)n;
    }

    /// <summary>
    /// 导入载荷：把状态序列化成 SettingsImport 用的 JsonElement。
    /// **必须用 StateJson.Options** —— 默认选项会把 SlotKind 枚举写成数字，
    /// 而 StateJson 的转换器只认字符串，用默认选项的载荷导入必然抛 JsonException（审查 BUG-1）。
    /// </summary>
    public static JsonElement ToImportPayload(AppState state)
    {
        return JsonSerializer.SerializeToElement(state, StateJson.Options);
    }

    /// <summary>导入 = 覆盖当前状态（UI 需二次确认）。</summary>
    public ImportResult SettingsImport(AppState state, ImportInput? body)
    {
        JsonElement incoming = body?.State ?? default;
        if (!JsValue.Provided(incoming) || incoming.ValueKind != JsonValueKind.Object)
        {
            throw new RuleError("导入的数据格式不正确");
        }
        if (!incoming.TryGetProperty("activityList", out JsonElement activityList) || activityList.ValueKind != JsonValueKind.Array)
        {
            throw new RuleError("导入的数据格式不正确");
        }

        AppState parsed = StateJson.Deserialize(incoming.GetRawText());
        AppState fresh = _rules.CreateInitialState();
        fresh.Version = 1;
        if (parsed.Settings is not null) fresh.Settings = parsed.Settings;
        fresh.ActivityList = parsed.ActivityList ?? new List<ActivityItem>();
        if (parsed.Today is not null) fresh.Today = parsed.Today;
        fresh.Records = parsed.Records ?? new List<RecordRow>();
        if (parsed.Timer is not null) fresh.Timer = parsed.Timer;
        // 按天归档（本机扩展字段）与未识别的顶层字段都要原样带过来：
        // 导入是「整体覆盖」，丢掉字段会让两端往返备份后形状不同。
        fresh.DayArchive = parsed.DayArchive;
        fresh.ExtensionData = parsed.ExtensionData;
        _rules.EnsureCurrentDay(fresh);

        state.Version = fresh.Version;
        state.Settings = fresh.Settings;
        state.ActivityList = fresh.ActivityList;
        state.Today = fresh.Today;
        state.Records = fresh.Records;
        state.Timer = fresh.Timer;
        state.DayArchive = fresh.DayArchive;
        state.ExtensionData = fresh.ExtensionData;

        return new ImportResult { Ok = true, Imported = true };
    }
}
