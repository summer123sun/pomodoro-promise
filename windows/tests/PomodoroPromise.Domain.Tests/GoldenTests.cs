using System.Globalization;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;
using PomodoroPromise.Domain;
using Xunit;

namespace PomodoroPromise.Domain.Tests;

/// <summary>
/// 共享 golden 夹具回放（阶段0）：与 server JS 参考实现冻结的 68 个业务用例逐例比对。
/// 夹具来源与归一化规则见 fixtures/golden/README.md。
/// </summary>
public class GoldenTests
{
    private sealed class Undefined
    {
        public static readonly Undefined Instance = new();
    }

    private sealed class Ctx
    {
        public FixedClock Clock { get; init; } = null!;
        public Rules Rules { get; init; } = null!;
        public Stats Stats { get; init; } = null!;
        public TimerEngine Timer { get; init; } = null!;
        public AppService Service { get; init; } = null!;

        public string IsoFromMs(long ms)
        {
            return DateTimeOffset.FromUnixTimeMilliseconds(ms).UtcDateTime
                .ToString("yyyy-MM-ddTHH:mm:ss.fffZ", CultureInfo.InvariantCulture);
        }
    }

    [Fact]
    public void Golden_核心用例与共享夹具逐字节一致()
    {
        RunGolden("core-cases.json", "core-expected.json");
    }

    /// <summary>批次2b 新增：自动安排 / 按天归档 / 分类 / 展示排序 / TodayDay / 统计入口。</summary>
    [Fact]
    public void Golden_自动安排与归档用例与共享夹具逐字节一致()
    {
        RunGolden("core-cases-autoarrange.json", "core-expected-autoarrange.json");
    }

    private static void RunGolden(string casesFile, string expectedFile)
    {
        string goldenDir = Path.Combine(AppContext.BaseDirectory, "golden");
        using JsonDocument doc = JsonDocument.Parse(
            File.ReadAllText(Path.Combine(goldenDir, casesFile), Encoding.UTF8));
        using JsonDocument expectedDoc = JsonDocument.Parse(
            File.ReadAllText(Path.Combine(goldenDir, expectedFile), Encoding.UTF8));

        var expectedById = new Dictionary<string, JsonElement>();
        foreach (JsonElement item in expectedDoc.RootElement.EnumerateArray())
        {
            expectedById[item.GetProperty("id").GetString()!] = item;
        }

        JsonElement root = doc.RootElement;
        string clockIso = root.GetProperty("clock").GetString()!;
        var clock = new FixedClock(DateTime.Parse(
            clockIso, CultureInfo.InvariantCulture,
            DateTimeStyles.AdjustToUniversal | DateTimeStyles.AssumeUniversal));

        var rules = new Rules(clock);
        var stats = new Stats(clock, rules);
        var timer = new TimerEngine(clock, rules);
        var ctx = new Ctx
        {
            Clock = clock,
            Rules = rules,
            Stats = stats,
            Timer = timer,
            Service = new AppService(rules, stats, timer)
        };

        JsonElement states = root.GetProperty("states");
        var failures = new List<string>();
        int checkedCount = 0;

        foreach (JsonElement caseEl in root.GetProperty("cases").EnumerateArray())
        {
            string id = caseEl.GetProperty("id").GetString()!;
            string stateName = caseEl.GetProperty("state").GetString()!;
            AppState state = StateJson.Deserialize(states.GetProperty(stateName).GetRawText());

            var result = new JsonObject { ["id"] = id };
            try
            {
                object? value = null;
                foreach (JsonElement step in caseEl.GetProperty("steps").EnumerateArray())
                {
                    string op = step.GetProperty("op").GetString()!;
                    JsonElement stepArgs = step.TryGetProperty("args", out var a) ? a : default;
                    value = Dispatch(op, state, stepArgs, ctx);
                }
                result["ok"] = true;
                if (value is not Undefined)
                {
                    result["value"] = ToNode(value);
                }
            }
            catch (RuleError ex)
            {
                result["ok"] = false;
                result["error"] = ex.Message;
            }
            result["state"] = JsonNode.Parse(StateJson.Serialize(state));

            if (!expectedById.TryGetValue(id, out JsonElement expected))
            {
                failures.Add("[" + id + "] MISSING in core-expected.json");
                continue;
            }

            using JsonDocument actualDoc = JsonDocument.Parse(result.ToJsonString());
            int actualCounter = 0;
            int expectedCounter = 0;
            string actualCanon = Canonicalize(actualDoc.RootElement, "", new Dictionary<string, string>(StringComparer.Ordinal), ref actualCounter);
            string expectedCanon = Canonicalize(expected, "", new Dictionary<string, string>(StringComparer.Ordinal), ref expectedCounter);
            checkedCount++;
            if (actualCanon != expectedCanon)
            {
                failures.Add("[" + id + "] MISMATCH\n  expected: " + Truncate(expectedCanon, 700) + "\n  actual  : " + Truncate(actualCanon, 700));
            }
        }

        Assert.True(failures.Count == 0,
            "golden 夹具比对失败 " + failures.Count + "/" + checkedCount + "：\n" + string.Join("\n", failures));
        Assert.Equal(expectedById.Count, checkedCount);
    }

    private static string Truncate(string s, int max)
    {
        return s.Length <= max ? s : s.Substring(0, max) + "...";
    }

    private static bool IsStrippedPath(string kp)
    {
        return kp == "state.today.notes" || kp == "state.sync" || kp.StartsWith("state.sync.", StringComparison.Ordinal);
    }

    private static readonly Regex IdPattern = new("^[amu]_[0-9a-z]+$", RegexOptions.Compiled);

    private static string Canonicalize(JsonElement el, string path,
        Dictionary<string, string> ids, ref int counter)
    {
        switch (el.ValueKind)
        {
            case JsonValueKind.Object:
            {
                var props = new List<JsonProperty>();
                foreach (JsonProperty p in el.EnumerateObject()) props.Add(p);
                props.Sort((x, y) => string.CompareOrdinal(x.Name, y.Name));
                var sb = new StringBuilder();
                sb.Append('{');
                bool first = true;
                foreach (JsonProperty p in props)
                {
                    string kp = path.Length == 0 ? p.Name : path + "." + p.Name;
                    if (IsStrippedPath(kp)) continue;
                    if (!first) sb.Append(',');
                    first = false;
                    sb.Append(JsonSerializer.Serialize(p.Name));
                    sb.Append(':');
                    sb.Append(Canonicalize(p.Value, kp, ids, ref counter));
                }
                sb.Append('}');
                return sb.ToString();
            }
            case JsonValueKind.Array:
            {
                var sb = new StringBuilder();
                sb.Append('[');
                int i = 0;
                foreach (JsonElement item in el.EnumerateArray())
                {
                    if (i > 0) sb.Append(',');
                    sb.Append(Canonicalize(item, path + "[" + i + "]", ids, ref counter));
                    i++;
                }
                sb.Append(']');
                return sb.ToString();
            }
            case JsonValueKind.String:
            {
                string s = el.GetString() ?? "";
                if (IdPattern.IsMatch(s))
                {
                    if (!ids.TryGetValue(s, out string? mapped))
                    {
                        mapped = "<ID#" + (++counter) + ">";
                        ids[s] = mapped;
                    }
                    s = mapped;
                }
                return JsonSerializer.Serialize(s);
            }
            case JsonValueKind.Number:
            {
                if (el.TryGetInt64(out long l))
                {
                    return l.ToString(CultureInfo.InvariantCulture);
                }
                if (el.TryGetDecimal(out decimal d))
                {
                    if (d == decimal.Truncate(d) && d >= long.MinValue && d <= long.MaxValue)
                    {
                        return ((long)d).ToString(CultureInfo.InvariantCulture);
                    }
                    return d.ToString(CultureInfo.InvariantCulture);
                }
                return el.GetDouble().ToString("R", CultureInfo.InvariantCulture);
            }
            case JsonValueKind.True: return "true";
            case JsonValueKind.False: return "false";
            case JsonValueKind.Null: return "null";
            default: return "null";
        }
    }

    // ---------------- golden 夹具回放 dispatch（与阶段0 冻结的用例步骤口径一致） ----------------

    private static object? Arg(JsonElement args, string name)
    {
        if (args.ValueKind == JsonValueKind.Object && args.TryGetProperty(name, out JsonElement v))
        {
            return v;
        }
        return null;
    }

    private static string ArgString(JsonElement args, string name, string fallback = "")
    {
        object? v = Arg(args, name);
        if (v is JsonElement e && e.ValueKind == JsonValueKind.String)
        {
            return e.GetString() ?? fallback;
        }
        return fallback;
    }

    /// <summary>字符串参数：缺失或不是字符串时返回 null（对齐 Java Values.strOrNull）。</summary>
    private static string? ArgStringOrNull(JsonElement args, string name)
    {
        if (args.ValueKind == JsonValueKind.Object && args.TryGetProperty(name, out JsonElement v)
            && v.ValueKind == JsonValueKind.String)
        {
            return v.GetString();
        }
        return null;
    }

    /// <summary>真值参数：缺失按 false（对齐 Java Values.truthy）。</summary>
    private static bool ArgTruthy(JsonElement args, string name)
    {
        object? v = Arg(args, name);
        return v is JsonElement e && JsValue.Truthy(e);
    }

    private static double ArgNumber(JsonElement args, string name, double fallback = 0)
    {
        object? v = Arg(args, name);
        if (v is JsonElement e)
        {
            return JsValue.Number(e);
        }
        return fallback;
    }

    private static List<string> ArgStringList(JsonElement args, string name)
    {
        var list = new List<string>();
        object? v = Arg(args, name);
        if (v is JsonElement e && e.ValueKind == JsonValueKind.Array)
        {
            foreach (JsonElement item in e.EnumerateArray())
            {
                list.Add(JsValue.Str(item));
            }
        }
        return list;
    }

    private static T? Body<T>(JsonElement args, string name) where T : class
    {
        object? v = Arg(args, name);
        if (v is JsonElement e && e.ValueKind == JsonValueKind.Object)
        {
            return JsonSerializer.Deserialize<T>(e.GetRawText(), StateJson.Options);
        }
        return null;
    }

    private static JsonNode? ToNode(object? value)
    {
        switch (value)
        {
            case null: return JsonNode.Parse("null");
            case Undefined: return null;
            case bool b: return JsonValue.Create(b);
            case int i: return JsonValue.Create(i);
            case double d: return JsonValue.Create(d);
            case string s: return JsonValue.Create(s);
            case JsonNode n: return n;
            default:
                return JsonNode.Parse(JsonSerializer.Serialize(value, StateJson.Options));
        }
    }

    private static CommittedEntry EntryArg(JsonElement args)
    {
        object? v = Arg(args, "entry");
        if (v is JsonElement e && e.ValueKind == JsonValueKind.Object)
        {
            return JsonSerializer.Deserialize<CommittedEntry>(e.GetRawText(), StateJson.Options) ?? new CommittedEntry();
        }
        return new CommittedEntry();
    }

    private static object? Dispatch(string op, AppState state, JsonElement args, Ctx ctx)
    {
        switch (op)
        {
            case "test.forceElapsed":
                state.Timer.EndsAt = ctx.IsoFromMs(ctx.Clock.UnixMilliseconds - 1000);
                return Undefined.Instance;

            case "rules.validateEstimate":
                return ctx.Rules.ValidateEstimate(Arg(args, "raw"));
            case "rules.buildSlots":
                return ctx.Rules.BuildSlots((int)ArgNumber(args, "estimate"));
            case "rules.commitActivities":
                return ctx.Rules.CommitActivities(state, ArgStringList(args, "activityIds"));
            case "rules.pickActivity":
                return ctx.Rules.PickActivity(state, ArgString(args, "activityId"));
            case "rules.markInterruption":
                return ctx.Rules.MarkInterruption(state, Body<MarkInput>(args, "payload") ?? new MarkInput());
            case "rules.finishActivity":
                return (object?)ctx.Rules.FinishActivity(state, ArgString(args, "activityId")) ?? Undefined.Instance;
            case "rules.undoFinish":
                return (object?)ctx.Rules.UndoFinish(state, ArgString(args, "activityId")) ?? Undefined.Instance;
            case "rules.drawX":
            {
                var res = ctx.Rules.DrawX(state, ArgString(args, "activityId"));
                return new Dictionary<string, object?> { ["drawn"] = res.Drawn, ["entry"] = res.Entry };
            }
            case "rules.applyReestimate":
            {
                var res = ctx.Rules.ApplyReestimate(state, ArgString(args, "activityId"), ArgNumber(args, "count"));
                return new Dictionary<string, object?> { ["entry"] = res.Entry, ["added"] = res.Added, ["kind"] = res.Kind };
            }
            case "rules.computeEstimateError":
                return Rules.ComputeEstimateError(state.Today.Committed);
            case "rules.countReestimates":
                return Rules.CountReestimates(state.Today.Committed);
            case "rules.finalizeDay":
                return ctx.Rules.FinalizeDay(state);
            case "rules.ensureCurrentDay":
                return ctx.Rules.EnsureCurrentDay(state);
            case "rules.refreshTodayRecord":
                return (object?)Rules.RefreshTodayRecord(state) ?? Undefined.Instance;
            case "rules.consumedSlots":
                return Rules.ConsumedSlots(EntryArg(args));
            case "rules.reservedSlots":
                return Rules.ReservedSlots(EntryArg(args));
            case "rules.archiveDay":
                ctx.Rules.ArchiveDay(state, ArgStringOrNull(args, "date"));
                return Undefined.Instance;
            case "rules.snapshotCommitted":
                return Rules.SnapshotCommitted(state, state.Today?.Committed, ArgStringOrNull(args, "date"));
            case "rules.categoryOf":
                return Rules.CategoryOf(ArgTruthy(args, "unplanned"), ArgStringOrNull(args, "deadline"), ArgStringOrNull(args, "refDate"));
            case "rules.archivedCommitted":
                return Rules.ArchivedCommitted(state, ArgStringOrNull(args, "date"));
            case "rules.autoArrangeToday":
                ctx.Rules.AutoArrangeToday(state);
                return Undefined.Instance;
            case "rules.sortedCommitted":
                return Rules.SortedCommitted(state.Today?.Committed, state.ActivityList)
                    .Select(e => e.ActivityId).ToList();

            case "stats.avgDailyPomodoros":
                return ctx.Stats.AvgDailyPomodoros(state, (int)ArgNumber(args, "days"));
            case "stats.drumBufferRope":
                return ctx.Stats.DrumBufferRope(state);
            case "stats.totalPomodoros":
                return ctx.Stats.TotalPomodoros(state);
            case "stats.avgPomodorosPerActivity":
                return ctx.Stats.AvgPomodorosPerActivity(state);
            case "stats.avgLeadTimeDays":
                return ctx.Stats.AvgLeadTimeDays(state);
            case "stats.buildStats":
                return ctx.Stats.BuildStats(state);
            case "stats.buildRope":
                return ctx.Stats.BuildRope(state, ArgNumber(args, "drum"));
            case "stats.dailyFlow":
                return ctx.Stats.DailyFlow(state);
            case "stats.shiftDate":
                return Stats.ShiftDate(ArgString(args, "date"), (int)ArgNumber(args, "deltaDays"));

            case "timer.startTimer":
                return ctx.Timer.StartTimer(state, Body<TimerInput>(args, "payload") ?? new TimerInput());
            case "timer.pauseTimer":
                return ctx.Timer.PauseTimer(state);
            case "timer.resumeTimer":
                return ctx.Timer.ResumeTimer(state);
            case "timer.stopTimer":
                return ctx.Timer.StopTimer(state);
            case "timer.remainingSeconds":
                return ctx.Timer.RemainingSeconds(state);
            case "timer.settleIfDue":
                return ctx.Timer.SettleIfDue(state);
            case "timer.settle":
                return ctx.Timer.Settle(state);
            case "timer.ackTimer":
                return ctx.Timer.AckTimer(state);
            case "timer.timerState":
                return ctx.Timer.TimerState(state);

            case "api.activitiesList":
                return ctx.Service.ActivitiesList(state);
            case "api.activitiesCreate":
                return ctx.Service.ActivitiesCreate(state, Body<ActivityInput>(args, "body"));
            case "api.activitiesUpdate":
                return ctx.Service.ActivitiesUpdate(state, ArgString(args, "id"), Body<ActivityInput>(args, "body"));
            case "api.activitiesRemove":
                return ctx.Service.ActivitiesRemove(state, ArgString(args, "id"));
            case "api.todayCommit":
                return ctx.Service.TodayCommit(state, Body<CommitInput>(args, "body"));
            case "api.todayPick":
                return ctx.Service.TodayPick(state, Body<ActivityIdInput>(args, "body"));
            case "api.todayMark":
                return ctx.Service.TodayMark(state, Body<MarkInput>(args, "body"));
            case "api.todaySlot":
                return ctx.Service.TodaySlot(state, Body<SlotInput>(args, "body"));
            case "api.todayFinish":
                return ctx.Service.TodayFinish(state, Body<ActivityIdInput>(args, "body"));
            case "api.todayUndoFinish":
                return ctx.Service.TodayUndoFinish(state, Body<ActivityIdInput>(args, "body"));
            case "api.timerStart":
                return ctx.Service.TimerStart(state, Body<TimerInput>(args, "body"));
            case "api.timerPause":
                return ctx.Service.TimerPause(state);
            case "api.timerResume":
                return ctx.Service.TimerResume(state);
            case "api.timerStop":
                return ctx.Service.TimerStop(state);
            case "api.timerAck":
                return ctx.Service.TimerAck(state);
            case "api.timerState":
                return ctx.Service.TimerStateOnly(state);
            case "api.recordsList":
                return ctx.Service.RecordsList(state);
            case "api.review":
                return ctx.Service.Review(state, Body<ReviewInput>(args, "body"));
            case "api.statsOnly":
                return ctx.Service.StatsOnly(state);
            case "api.settingsGet":
                return ctx.Service.SettingsGet(state);
            case "api.settingsUpdate":
                return ctx.Service.SettingsUpdate(state, Body<SettingsInput>(args, "body"));
            case "api.settingsImport":
                return ctx.Service.SettingsImport(state, Body<ImportInput>(args, "body"));
            case "api.todayDay":
                return ctx.Service.TodayDay(state, ArgStringOrNull(args, "date"));

            default:
                throw new InvalidOperationException("unknown op: " + op);
        }
    }
}
