using System.Globalization;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using PomodoroPromise.Domain;

namespace PomodoroPromise.Parity;

/// <summary>表示 JS 的 undefined（键应被省略，而非 null）。</summary>
internal sealed class Undefined
{
    public static readonly Undefined Instance = new();
}

/// <summary>
/// 双实现一致性比对的 C# 侧 runner。
///
///   dotnet run --project windows/src/PomodoroPromise.Parity -- <cases.json> <cs-output.json>
///
/// 与 windows/tools/parity/parity.js 的 JS 侧输出同形状，由 parity.js compare 逐字节比对。
/// </summary>
internal static class Program
{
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

    private static int Main(string[] args)
    {
        if (args.Length < 2)
        {
            Console.Error.WriteLine("usage: PomodoroPromise.Parity <cases.json> <out.json>");
            return 2;
        }

        using var doc = JsonDocument.Parse(File.ReadAllText(args[0]));
        JsonElement root = doc.RootElement;

        string clockIso = root.GetProperty("clock").GetString()!;
        var clock = new FixedClock(DateTime.Parse(
            clockIso, CultureInfo.InvariantCulture,
            DateTimeStyles.AdjustToUniversal | DateTimeStyles.AssumeUniversal));

        var rules = new Rules(clock);
        var stats = new Stats(clock, rules);
        var timer = new TimerEngine(clock, rules);
        var service = new AppService(rules, stats, timer);

        var ctx = new Ctx
        {
            Clock = clock,
            Rules = rules,
            Stats = stats,
            Timer = timer,
            Service = service
        };

        JsonElement states = root.GetProperty("states");
        var results = new JsonArray();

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
            results.Add(result);
        }

        Directory.CreateDirectory(Path.GetDirectoryName(Path.GetFullPath(args[1]))!);
        File.WriteAllText(args[1], results.ToJsonString(new JsonSerializerOptions { WriteIndented = true }),
            new UTF8Encoding(false));

        Console.WriteLine("CS_CASES " + results.Count);
        return 0;
    }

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

            // ---- 同步合并规则（SPEC §14.3 / §14.4 / §14.7）：与 JS 侧 server/sync/* 逐字节比对 ----
            case "sync.extractEntities":
                return SyncMerger.ExtractEntities(ArgNode(args, "state"));
            case "sync.mergeEntity":
            {
                var merged = SyncMerger.MergeEntity(
                    ArgNode(args, "a") as JsonObject,
                    ArgNode(args, "b") as JsonObject);
                return SyncMerger.MergeResultToJson(merged);
            }
            case "sync.stampDiff":
            {
                var (changes, meta) = SyncMerger.StampDiff(
                    ArgNode(args, "before"),
                    ArgNode(args, "after"),
                    ArgString(args, "now"));
                return new JsonObject
                {
                    ["changes"] = SyncMerger.ChangesToJson(changes),
                    ["meta"] = meta
                };
            }

            default:
                throw new InvalidOperationException("unknown op: " + op);
        }
    }

    private static JsonNode? ArgNode(JsonElement args, string name)
    {
        object? v = Arg(args, name);
        if (v is JsonElement e)
        {
            if (e.ValueKind == JsonValueKind.Null || e.ValueKind == JsonValueKind.Undefined) return null;
            return JsonNode.Parse(e.GetRawText());
        }
        return null;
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
}
