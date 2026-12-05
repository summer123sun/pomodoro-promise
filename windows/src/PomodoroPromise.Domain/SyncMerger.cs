using System.Globalization;
using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace PomodoroPromise.Domain;

/// <summary>
/// 同步合并 / 差分 —— 与服务端 <c>server/sync/{entities,merge,stamp}.js</c> **逐字节一致**。
///
/// 设计口径（SPEC §14.3 / §14.4 / §14.7）：
///   - 一切都在 JSON 层操作（JsonNode），不碰强类型模型：
///     桌面端的 state.json 保持与服务端同构（§13.3），同步账本单独放 sidecar。
///   - 实体信封 envelope = { value, updatedAt, fieldUpdatedAt }，value 只含业务字段。
///   - 合并角色固定：a = 服务端 / 权威侧，b = 客户端侧。
///   - 时间戳一律是定长 ISO 串（yyyy-MM-ddTHH:mm:ss.fffZ），字典序即时间序。
///
/// parity 工具（windows/tools/parity）会把本类与 JS 实现逐字节比对。
/// </summary>
public static class SyncMerger
{
    /// <summary>实体的三个元字段（不参与字段级裁决）。</summary>
    public static readonly string[] MetaKeys = { "updatedAt", "fieldUpdatedAt", "rev" };

    /// <summary>today 参与 LWW 的顶层字段（timer 不参与）。</summary>
    public static readonly string[] TodayFields = { "currentActivityId", "date", "pomodorosByMinutes", "pomodorosCompleted" };

    private static readonly JsonSerializerOptions CanonicalOptions = new()
    {
        Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping
    };

    // ---------------- 规范化与比较 ----------------

    /// <summary>
    /// 规范化 JSON 文本（键排序）——用于「深度相等」比较，消除键序差异。
    /// 与 JS 侧 server/sync/entities.js 的 canonical() 同口径。
    /// </summary>
    public static string Canonical(JsonNode? node)
    {
        if (node is null) return "null";
        if (node is JsonArray arr)
        {
            var parts = new List<string>();
            foreach (var item in arr) parts.Add(Canonical(item));
            return "[" + string.Join(",", parts) + "]";
        }
        if (node is JsonObject obj)
        {
            var keys = obj.Select(kv => kv.Key).ToList();
            keys.Sort(StringComparer.Ordinal);
            var parts = new List<string>();
            foreach (var key in keys)
            {
                parts.Add(JsonSerializer.Serialize(key, CanonicalOptions) + ":" + Canonical(obj[key]));
            }
            return "{" + string.Join(",", parts) + "}";
        }
        if (node is JsonValue value)
        {
            if (value.TryGetValue<JsonElement>(out var element))
            {
                switch (element.ValueKind)
                {
                    case JsonValueKind.String:
                        return JsonSerializer.Serialize(element.GetString(), CanonicalOptions);
                    case JsonValueKind.True:
                        return "true";
                    case JsonValueKind.False:
                        return "false";
                    case JsonValueKind.Number:
                        return Number(element.GetDouble());
                    default:
                        return "null";
                }
            }
            if (value.TryGetValue<string>(out var s)) return JsonSerializer.Serialize(s, CanonicalOptions);
            if (value.TryGetValue<bool>(out var b)) return b ? "true" : "false";
            if (value.TryGetValue<double>(out var d)) return Number(d);
            return "null";
        }
        return "null";
    }

    /// <summary>数字的规范写法（整数不带小数点，与 JS JSON.stringify 一致）。</summary>
    private static string Number(double d)
    {
        if (double.IsNaN(d) || double.IsInfinity(d)) return "null";
        if (Math.Floor(d) == d && Math.Abs(d) < 1e15)
        {
            return ((long)d).ToString(CultureInfo.InvariantCulture);
        }
        return d.ToString("R", CultureInfo.InvariantCulture);
    }

    /// <summary>深度相等（键序无关）。</summary>
    public static bool DeepEqual(JsonNode? a, JsonNode? b) => Canonical(a) == Canonical(b);

    // ---------------- 工具 ----------------

    /// <summary>取对象的业务字段（剥掉三个元字段）。</summary>
    public static JsonObject BusinessValue(JsonObject? entity)
    {
        var output = new JsonObject();
        if (entity is null) return output;
        foreach (var kv in entity.ToList())
        {
            if (Array.IndexOf(MetaKeys, kv.Key) >= 0) continue;
            output[kv.Key] = kv.Value?.DeepClone();
        }
        return output;
    }

    /// <summary>字段时间戳映射：只保留字符串值，键按字典序排列。</summary>
    public static JsonObject SortedFieldTs(JsonNode? raw)
    {
        var output = new JsonObject();
        if (raw is not JsonObject obj) return output;
        var keys = obj.Select(kv => kv.Key).ToList();
        keys.Sort(StringComparer.Ordinal);
        foreach (var key in keys)
        {
            var value = obj[key];
            if (value is JsonValue jv && jv.TryGetValue<string>(out var s)) output[key] = s;
        }
        return output;
    }

    /// <summary>读某个 path 的元数据（updatedAt / fieldUpdatedAt / rev）。</summary>
    public static (string? UpdatedAt, JsonObject FieldUpdatedAt, long Rev) MetaOf(JsonObject state, string path)
    {
        var sync = state["sync"] as JsonObject;
        var meta = sync?["meta"] as JsonObject;
        var entry = meta?[path] as JsonObject;
        if (entry is null) return (null, new JsonObject(), 0L);
        string? updatedAt = entry["updatedAt"] is JsonValue uv && uv.TryGetValue<string>(out var us) ? us : null;
        var fieldTs = SortedFieldTs(entry["fieldUpdatedAt"]);
        long rev = entry["rev"] is JsonValue rv && rv.TryGetValue<long>(out var rl) ? rl : 0L;
        return (updatedAt, fieldTs, rev);
    }

    /// <summary>把实体信封转成 JSON（键序：value, updatedAt, fieldUpdatedAt）。</summary>
    public static JsonObject EnvelopeToJson(JsonObject? value, string? updatedAt, JsonObject fieldUpdatedAt)
    {
        var output = new JsonObject
        {
            ["value"] = value?.DeepClone(),
            ["updatedAt"] = updatedAt,
            ["fieldUpdatedAt"] = fieldUpdatedAt.DeepClone()
        };
        return output;
    }

    /// <summary>从 JSON 读出实体信封（兼容 value 为 null / 缺字段）。</summary>
    public static (JsonObject? Value, string? UpdatedAt, JsonObject FieldUpdatedAt) EnvelopeFromJson(JsonNode? node)
    {
        if (node is not JsonObject obj) return (null, null, new JsonObject());
        JsonObject? value = obj["value"] as JsonObject;
        string? updatedAt = obj["updatedAt"] is JsonValue uv && uv.TryGetValue<string>(out var us) ? us : null;
        var fieldTs = SortedFieldTs(obj["fieldUpdatedAt"]);
        return (value, updatedAt, fieldTs);
    }
    // ---------------- 实体抽取（SPEC §14.3） ----------------

    /// <summary>
    /// 抽取全部 LWW 实体 -> { path: envelope }。
    /// **插入顺序必须与 JS 侧完全一致**（settings 按键排序 -> activityList -> today.committed
    /// -> today.unplannedUrgent -> records -> today 顶层字段），parity 逐键序比对依赖这一点。
    /// </summary>
    public static JsonObject ExtractEntities(JsonNode? state)
    {
        var output = new JsonObject();
        if (state is not JsonObject obj) return output;

        if (obj["settings"] is JsonObject settings)
        {
            var settingKeys = settings.Select(kv => kv.Key).ToList();
            settingKeys.Sort(StringComparer.Ordinal);
            foreach (var key in settingKeys)
            {
                var path = "settings/" + key;
                var (updatedAt, fieldTs, _) = MetaOf(obj, path);
                var wrapped = new JsonObject { [key] = settings[key]?.DeepClone() };
                output[path] = EnvelopeToJson(wrapped, updatedAt, fieldTs);
            }
        }

        if (obj["activityList"] is JsonArray list)
        {
            foreach (var item in list)
            {
                if (item is not JsonObject entity) continue;
                if (entity["id"] is not JsonValue idValue || !idValue.TryGetValue<string>(out var id)) continue;
                var path = "activityList/" + id;
                var (updatedAt, fieldTs, _) = MetaOf(obj, path);
                output[path] = EnvelopeToJson(BusinessValue(entity), updatedAt, fieldTs);
            }
        }

        if (obj["today"] is JsonObject today)
        {
            if (today["committed"] is JsonArray committed)
            {
                foreach (var item in committed)
                {
                    if (item is not JsonObject entity) continue;
                    if (entity["activityId"] is not JsonValue idValue || !idValue.TryGetValue<string>(out var id)) continue;
                    var path = "today/committed/" + id;
                    var (updatedAt, fieldTs, _) = MetaOf(obj, path);
                    output[path] = EnvelopeToJson(BusinessValue(entity), updatedAt, fieldTs);
                }
            }

            if (today["unplannedUrgent"] is JsonArray urgent)
            {
                foreach (var item in urgent)
                {
                    if (item is not JsonObject entity) continue;
                    if (entity["id"] is not JsonValue idValue || !idValue.TryGetValue<string>(out var id)) continue;
                    var path = "today/unplannedUrgent/" + id;
                    var (updatedAt, fieldTs, _) = MetaOf(obj, path);
                    output[path] = EnvelopeToJson(BusinessValue(entity), updatedAt, fieldTs);
                }
            }
        }

        if (obj["records"] is JsonArray records)
        {
            foreach (var item in records)
            {
                if (item is not JsonObject entity) continue;
                if (entity["date"] is not JsonValue dateValue || !dateValue.TryGetValue<string>(out var date)) continue;
                var path = "records/" + date;
                var (updatedAt, fieldTs, _) = MetaOf(obj, path);
                output[path] = EnvelopeToJson(BusinessValue(entity), updatedAt, fieldTs);
            }
        }

        if (obj["today"] is JsonObject todayFields)
        {
            foreach (var field in TodayFields)
            {
                if (!todayFields.ContainsKey(field)) continue;
                var path = "today/" + field;
                var (updatedAt, fieldTs, _) = MetaOf(obj, path);
                var wrapped = new JsonObject { [field] = todayFields[field]?.DeepClone() };
                output[path] = EnvelopeToJson(wrapped, updatedAt, fieldTs);
            }
        }

        return output;
    }

    // ---------------- 合并（SPEC §14.4） ----------------

    /// <summary>冲突记录（服务端值胜出时写入 sync.conflicts）。</summary>
    public sealed class Conflict
    {
        public string Type { get; init; } = "";
        public string? Field { get; init; }
        public string? ServerTs { get; init; }
        public string? ClientTs { get; init; }
    }

    /// <summary>合并结果。</summary>
    public sealed class MergeResult
    {
        public JsonObject? Value { get; set; }
        public string? UpdatedAt { get; set; }
        public JsonObject FieldUpdatedAt { get; set; } = new();
        public List<Conflict> Conflicts { get; } = new();
    }

    /// <summary>b 是否比 a 更晚（两边都必须有字符串时间戳）。</summary>
    public static bool IsNewer(string? tsB, string? tsA)
    {
        if (tsB is null || tsA is null) return false;
        return string.CompareOrdinal(tsB, tsA) > 0;
    }

    /// <summary>取两个时间戳的较大者。</summary>
    public static string? MaxTs(string? a, string? b)
    {
        if (a is null) return b;
        if (b is null) return a;
        return string.CompareOrdinal(a, b) >= 0 ? a : b;
    }

    /// <summary>一组字段时间戳里的最大值。</summary>
    public static string? MaxOfFieldTs(JsonObject fieldTs)
    {
        string? best = null;
        foreach (var kv in fieldTs.ToList())
        {
            if (kv.Value is not JsonValue value) continue;
            if (!value.TryGetValue<string>(out var s)) continue;
            if (best is null || string.CompareOrdinal(s, best) > 0) best = s;
        }
        return best;
    }

    /// <summary>客户端新增实体：字段时间戳缺失时用实体级 updatedAt 兜底。</summary>
    public static JsonObject FillFromEntityTs(JsonObject? value, JsonObject fieldTs, string? updatedAt)
    {
        var output = new JsonObject();
        if (value is null) return output;
        var keys = value.Select(kv => kv.Key).ToList();
        keys.Sort(StringComparer.Ordinal);
        foreach (var key in keys)
        {
            string? ts = fieldTs[key] is JsonValue fv && fv.TryGetValue<string>(out var fs) ? fs : null;
            output[key] = ts ?? updatedAt;
        }
        return output;
    }

    /// <summary>
    /// 字段级 LWW 合并。a = 服务端 / 权威侧，b = 客户端侧（SPEC §14.4 全表）。
    /// </summary>
    public static MergeResult MergeEntity(JsonObject? aEnvelope, JsonObject? bEnvelope)
    {
        var result = new MergeResult();

        if (bEnvelope is null)
        {
            if (aEnvelope is null) return result;
            var (keptValue, keptUpdated, keptFieldTs) = EnvelopeFromJson(aEnvelope);
            result.Value = keptValue;
            result.UpdatedAt = keptUpdated;
            result.FieldUpdatedAt = keptFieldTs;
            return result;
        }

        var (bValue, bUpdated, bFieldTs) = EnvelopeFromJson(bEnvelope);

        if (aEnvelope is null)
        {
            var ft = FillFromEntityTs(bValue, bFieldTs, bUpdated);
            result.Value = bValue?.DeepClone() as JsonObject;
            result.UpdatedAt = MaxTs(bUpdated, MaxOfFieldTs(ft));
            result.FieldUpdatedAt = ft;
            return result;
        }

        var (aValue, aUpdated, aFieldTs) = EnvelopeFromJson(aEnvelope);
        bool aDeleted = aValue is null;
        bool bDeleted = bValue is null;

        if (aDeleted && bDeleted)
        {
            result.Value = null;
            result.UpdatedAt = aUpdated;
            result.FieldUpdatedAt = aFieldTs;
            return result;
        }

        if (aDeleted && !bDeleted)
        {
            if (IsNewer(bUpdated, aUpdated))
            {
                var ft = FillFromEntityTs(bValue, bFieldTs, bUpdated);
                result.Value = bValue?.DeepClone() as JsonObject;
                result.UpdatedAt = MaxTs(bUpdated, MaxOfFieldTs(ft));
                result.FieldUpdatedAt = ft;
                return result;
            }
            result.Value = null;
            result.UpdatedAt = aUpdated;
            result.FieldUpdatedAt = aFieldTs;
            result.Conflicts.Add(new Conflict { Type = "delete", Field = null, ServerTs = aUpdated, ClientTs = bUpdated });
            return result;
        }

        if (!aDeleted && bDeleted)
        {
            if (IsNewer(bUpdated, aUpdated))
            {
                result.Value = null;
                result.UpdatedAt = bUpdated;
                result.FieldUpdatedAt = new JsonObject();
                return result;
            }
            result.Value = aValue;
            result.UpdatedAt = aUpdated;
            result.FieldUpdatedAt = aFieldTs;
            result.Conflicts.Add(new Conflict { Type = "delete", Field = null, ServerTs = aUpdated, ClientTs = bUpdated });
            return result;
        }

        var merged = new JsonObject();
        var mergedTs = new JsonObject();
        var fieldSet = new SortedSet<string>(StringComparer.Ordinal);
        foreach (var kv in aValue!) fieldSet.Add(kv.Key);
        foreach (var kv in bValue!) fieldSet.Add(kv.Key);

        foreach (var field in fieldSet)
        {
            bool inA = aValue!.ContainsKey(field);
            bool inB = bValue!.ContainsKey(field);
            string? tsA = aFieldTs[field] is JsonValue av && av.TryGetValue<string>(out var aText) ? aText : null;
            string? tsB = bFieldTs[field] is JsonValue bv && bv.TryGetValue<string>(out var bText) ? bText : null;

            if (inA && !inB)
            {
                merged[field] = aValue[field]?.DeepClone();
                if (tsA is not null) mergedTs[field] = tsA;
            }
            else if (!inA && inB)
            {
                merged[field] = bValue[field]?.DeepClone();
                mergedTs[field] = tsB ?? bUpdated;
            }
            else if (IsNewer(tsB, tsA))
            {
                merged[field] = bValue[field]?.DeepClone();
                mergedTs[field] = tsB;
            }
            else
            {
                merged[field] = aValue[field]?.DeepClone();
                if (tsA is not null) mergedTs[field] = tsA;
                if (!DeepEqual(aValue[field], bValue[field]))
                {
                    result.Conflicts.Add(new Conflict { Type = "field", Field = field, ServerTs = tsA, ClientTs = tsB });
                }
            }
        }

        result.Value = merged;
        result.FieldUpdatedAt = SortedFieldTs(mergedTs);
        result.UpdatedAt = MaxOfFieldTs(result.FieldUpdatedAt);
        return result;
    }
    // ---------------- 差分捕获（SPEC §14.7） ----------------

    /// <summary>变更条目。</summary>
    public sealed class Change
    {
        public string Path { get; init; } = "";
        public JsonObject? Value { get; init; }
        public string? UpdatedAt { get; init; }
        public JsonObject FieldUpdatedAt { get; init; } = new();
    }

    /// <summary>差分捕获：写前 / 写后两份状态 -> 变更列表 + 新的字段时间戳。</summary>
    public static (List<Change> Changes, JsonObject Meta) StampDiff(JsonNode? before, JsonNode? after, string now)
    {
        return DiffEnvelopes(ExtractEntities(before), ExtractEntities(after), now);
    }

    /// <summary>信封级差分（与 JS server/sync/stamp.js 的 diffEnvelopes 同口径）。</summary>
    public static (List<Change> Changes, JsonObject Meta) DiffEnvelopes(JsonObject beforeEnts, JsonObject afterEnts, string now)
    {
        var changes = new List<Change>();
        var meta = new JsonObject();

        var pathSet = new SortedSet<string>(StringComparer.Ordinal);
        foreach (var kv in beforeEnts) pathSet.Add(kv.Key);
        foreach (var kv in afterEnts) pathSet.Add(kv.Key);

        foreach (var path in pathSet)
        {
            JsonObject? a = beforeEnts[path] as JsonObject;
            JsonObject? b = afterEnts[path] as JsonObject;

            if (b is null)
            {
                changes.Add(new Change { Path = path, Value = null, UpdatedAt = now, FieldUpdatedAt = new JsonObject() });
                meta[path] = new JsonObject { ["updatedAt"] = now, ["fieldUpdatedAt"] = new JsonObject() };
                continue;
            }

            var (bValue, _, bFieldTs) = EnvelopeFromJson(b);

            if (a is null)
            {
                var addedTs = new JsonObject();
                var addedKeys = bValue?.Select(kv => kv.Key).ToList() ?? new List<string>();
                addedKeys.Sort(StringComparer.Ordinal);
                foreach (var key in addedKeys) addedTs[key] = now;
                changes.Add(new Change { Path = path, Value = bValue, UpdatedAt = now, FieldUpdatedAt = addedTs });
                meta[path] = new JsonObject { ["updatedAt"] = now, ["fieldUpdatedAt"] = addedTs.DeepClone() };
                continue;
            }

            var (aValue, _, _) = EnvelopeFromJson(a);
            var aObj = aValue ?? new JsonObject();
            var bObj = bValue ?? new JsonObject();

            var fieldSet = new SortedSet<string>(StringComparer.Ordinal);
            foreach (var kv in aObj) fieldSet.Add(kv.Key);
            foreach (var kv in bObj) fieldSet.Add(kv.Key);

            var changed = new List<string>();
            foreach (var field in fieldSet)
            {
                bool inA = aObj.ContainsKey(field);
                bool inB = bObj.ContainsKey(field);
                if (inA != inB) { changed.Add(field); continue; }
                if (!DeepEqual(aObj[field], bObj[field])) changed.Add(field);
            }
            if (changed.Count == 0) continue;

            var mergedTs = SortedFieldTs(bFieldTs);
            foreach (var field in changed) mergedTs[field] = now;
            var updatedAt = MaxOfFieldTs(mergedTs);
            changes.Add(new Change { Path = path, Value = bObj, UpdatedAt = updatedAt, FieldUpdatedAt = mergedTs });
            meta[path] = new JsonObject { ["updatedAt"] = updatedAt, ["fieldUpdatedAt"] = mergedTs.DeepClone() };
        }

        return (changes, meta);
    }

    // ---------------- 写回状态 ----------------

    /// <summary>解析 path -> (kind, key)。</summary>
    public static (string Kind, string Key)? ParsePath(string? path)
    {
        if (string.IsNullOrEmpty(path)) return null;
        int slash = path.IndexOf('/');
        if (slash < 0) return null;
        string head = path.Substring(0, slash);
        string rest = path.Substring(slash + 1);
        if (head == "settings") return ("settings", rest);
        if (head == "today")
        {
            if (rest.StartsWith("committed/", StringComparison.Ordinal)) return ("committed", rest.Substring("committed/".Length));
            if (rest.StartsWith("unplannedUrgent/", StringComparison.Ordinal)) return ("unplannedUrgent", rest.Substring("unplannedUrgent/".Length));
            return ("todayField", rest);
        }
        if (head == "activityList") return ("activity", rest);
        if (head == "records") return ("record", rest);
        return null;
    }

    /// <summary>把合并结果写回状态（不写元数据：元数据由桌面端放在 sidecar 里）。</summary>
    public static bool ApplyEntity(JsonObject state, string path, MergeResult merged)
    {
        var parsed = ParsePath(path);
        if (parsed is null) return false;
        string kind = parsed.Value.Kind;
        string key = parsed.Value.Key;
        bool removed = merged.Value is null;

        if (kind == "settings")
        {
            if (removed) return false;
            if (state["settings"] is not JsonObject settings)
            {
                settings = new JsonObject();
                state["settings"] = settings;
            }
            settings[key] = merged.Value![key]?.DeepClone();
            return true;
        }

        if (kind == "todayField")
        {
            if (removed) return false;
            if (state["today"] is not JsonObject today)
            {
                today = new JsonObject();
                state["today"] = today;
            }
            today[key] = merged.Value![key]?.DeepClone();
            return true;
        }

        if (kind == "activity")
        {
            if (state["activityList"] is not JsonArray list)
            {
                list = new JsonArray();
                state["activityList"] = list;
            }
            int index = -1;
            for (int i = 0; i < list.Count; i++)
            {
                if (list[i] is JsonObject item && item["id"] is JsonValue id && id.TryGetValue<string>(out var text) && text == key)
                {
                    index = i;
                    break;
                }
            }
            if (removed)
            {
                if (index >= 0) list.RemoveAt(index);
                if (state["today"] is JsonObject today && today["committed"] is JsonArray committed)
                {
                    for (int i = committed.Count - 1; i >= 0; i--)
                    {
                        if (committed[i] is JsonObject entry && entry["activityId"] is JsonValue aid && aid.TryGetValue<string>(out var aidText) && aidText == key)
                        {
                            committed.RemoveAt(i);
                        }
                    }
                }
                if (state["today"] is JsonObject today2 && today2["currentActivityId"] is JsonValue cur && cur.TryGetValue<string>(out var curText) && curText == key)
                {
                    today2["currentActivityId"] = null;
                }
                return index >= 0;
            }
            var newItem = new JsonObject();
            foreach (var kv in merged.Value!) newItem[kv.Key] = kv.Value?.DeepClone();
            newItem["id"] = key;
            if (index >= 0) list[index] = newItem; else list.Add(newItem);
            return true;
        }

        if (kind == "committed")
        {
            if (state["today"] is not JsonObject today)
            {
                today = new JsonObject();
                state["today"] = today;
            }
            if (today["committed"] is not JsonArray committed)
            {
                committed = new JsonArray();
                today["committed"] = committed;
            }
            int index = -1;
            for (int i = 0; i < committed.Count; i++)
            {
                if (committed[i] is JsonObject entry && entry["activityId"] is JsonValue aid && aid.TryGetValue<string>(out var text) && text == key)
                {
                    index = i;
                    break;
                }
            }
            if (removed)
            {
                if (index >= 0) committed.RemoveAt(index);
                return index >= 0;
            }
            var entry2 = new JsonObject();
            foreach (var kv in merged.Value!) entry2[kv.Key] = kv.Value?.DeepClone();
            entry2["activityId"] = key;
            if (index >= 0) committed[index] = entry2; else committed.Add(entry2);
            return true;
        }

        if (kind == "unplannedUrgent")
        {
            if (state["today"] is not JsonObject today)
            {
                today = new JsonObject();
                state["today"] = today;
            }
            if (today["unplannedUrgent"] is not JsonArray urgent)
            {
                urgent = new JsonArray();
                today["unplannedUrgent"] = urgent;
            }
            int index = -1;
            for (int i = 0; i < urgent.Count; i++)
            {
                if (urgent[i] is JsonObject entry && entry["id"] is JsonValue id && id.TryGetValue<string>(out var text) && text == key)
                {
                    index = i;
                    break;
                }
            }
            if (removed)
            {
                if (index >= 0) urgent.RemoveAt(index);
                return index >= 0;
            }
            var entry3 = new JsonObject();
            foreach (var kv in merged.Value!) entry3[kv.Key] = kv.Value?.DeepClone();
            entry3["id"] = key;
            if (index >= 0) urgent[index] = entry3; else urgent.Add(entry3);
            return true;
        }

        if (kind == "record")
        {
            if (state["records"] is not JsonArray records)
            {
                records = new JsonArray();
                state["records"] = records;
            }
            int index = -1;
            for (int i = 0; i < records.Count; i++)
            {
                if (records[i] is JsonObject entry && entry["date"] is JsonValue date && date.TryGetValue<string>(out var text) && text == key)
                {
                    index = i;
                    break;
                }
            }
            if (removed)
            {
                if (index >= 0) records.RemoveAt(index);
                return index >= 0;
            }
            var row = new JsonObject();
            foreach (var kv in merged.Value!) row[kv.Key] = kv.Value?.DeepClone();
            row["date"] = key;
            if (index >= 0) records[index] = row; else records.Add(row);
            return true;
        }

        return false;
    }

    // ---------------- 输出（parity 用） ----------------

    /// <summary>合并结果 -> JSON（键序：value, updatedAt, fieldUpdatedAt, conflicts）。</summary>
    public static JsonObject MergeResultToJson(MergeResult result)
    {
        var conflicts = new JsonArray();
        foreach (var conflict in result.Conflicts)
        {
            conflicts.Add(new JsonObject
            {
                ["type"] = conflict.Type,
                ["field"] = conflict.Field,
                ["serverTs"] = conflict.ServerTs,
                ["clientTs"] = conflict.ClientTs
            });
        }
        return new JsonObject
        {
            ["value"] = result.Value?.DeepClone(),
            ["updatedAt"] = result.UpdatedAt,
            ["fieldUpdatedAt"] = result.FieldUpdatedAt.DeepClone(),
            ["conflicts"] = conflicts
        };
    }

    /// <summary>变更列表 -> JSON（键序：path, value, updatedAt, fieldUpdatedAt）。</summary>
    public static JsonArray ChangesToJson(IEnumerable<Change> changes)
    {
        var array = new JsonArray();
        foreach (var change in changes)
        {
            array.Add(new JsonObject
            {
                ["path"] = change.Path,
                ["value"] = change.Value?.DeepClone(),
                ["updatedAt"] = change.UpdatedAt,
                ["fieldUpdatedAt"] = change.FieldUpdatedAt.DeepClone()
            });
        }
        return array;
    }
}
