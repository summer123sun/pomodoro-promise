using System.Globalization;
using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace PomodoroPromise.Domain;

/// <summary>
/// 对称字段级 LWW 合并（双端对等同步的核心算法，无权威端）。
/// 与 fixtures/golden/README.md 的「对称字段级 LWW 合并契约」以及
/// fixtures/golden/merge-vectors.json / snapshot-vectors.json 逐条一致。
/// </summary>
public static class SymmetricMerge
{
    private static readonly JsonSerializerOptions JsonOptions = new()
    {
        Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping
    };

    // ---------------- 信封 ----------------

    public static JsonObject EmptyEnvelope()
    {
        return new JsonObject
        {
            ["value"] = null,
            ["updatedAt"] = null,
            ["fieldUpdatedAt"] = new JsonObject()
        };
    }

    public static JsonObject MakeEnvelope(JsonNode? value, string? updatedAt, JsonObject fieldUpdatedAt)
    {
        return new JsonObject
        {
            ["value"] = value?.DeepClone(),
            ["updatedAt"] = updatedAt,
            ["fieldUpdatedAt"] = fieldUpdatedAt.DeepClone()
        };
    }

    /// <summary>规范化信封；非对象输入返回 null（视为「该实体不存在」）。</summary>
    public static JsonObject? NormalizeEnvelope(JsonNode? raw)
    {
        if (raw is not JsonObject obj) return null;
        JsonNode? rawValue = obj["value"];
        JsonNode? value = rawValue is JsonObject or JsonArray ? rawValue.DeepClone() : null;
        string? updatedAt = TryString(obj["updatedAt"], out var u) ? u : null;
        JsonObject fieldTs = SortedFieldTs(obj["fieldUpdatedAt"]);
        return MakeEnvelope(value, updatedAt, fieldTs);
    }

    /// <summary>把路径映射规范化并按路径字典序重排。</summary>
    public static JsonObject NormalizeSnapshot(JsonObject? map)
    {
        var output = new JsonObject();
        if (map is null) return output;
        foreach (string key in SortedKeys(map))
        {
            JsonObject? env = NormalizeEnvelope(map[key]);
            if (env is not null) output[key] = env;
        }
        return output;
    }

    // ---------------- 对称合并 ----------------

    /// <summary>对称合并两个信封（a、b 任意先后结果一致；幂等）。</summary>
    public static JsonObject MergeEnvelope(JsonNode? aRaw, JsonNode? bRaw)
    {
        JsonObject? a = NormalizeEnvelope(aRaw);
        JsonObject? b = NormalizeEnvelope(bRaw);

        if (a is null && b is null) return EmptyEnvelope();
        if (a is null) return (JsonObject)b!.DeepClone();
        if (b is null) return (JsonObject)a!.DeepClone();

        bool aDeleted = a["value"] is null;
        bool bDeleted = b["value"] is null;

        if (aDeleted && bDeleted)
        {
            return MakeEnvelope(null, MaxTs(GetString(a, "updatedAt"), GetString(b, "updatedAt")), new JsonObject());
        }

        if (aDeleted != bDeleted)
        {
            JsonObject d = aDeleted ? a : b;
            JsonObject v = aDeleted ? b : a;
            string? vUpdated = GetString(v, "updatedAt");
            string? dUpdated = GetString(d, "updatedAt");
            if (vUpdated is not null && (dUpdated is null || string.CompareOrdinal(vUpdated, dUpdated) > 0))
            {
                JsonObject ft = FillFromEntityTs(v);
                return MakeEnvelope(v["value"]?.DeepClone(), MaxTs(vUpdated, MaxOfFieldTs(ft)), ft);
            }
            return MakeEnvelope(null, dUpdated, new JsonObject());
        }

        JsonObject aObj = a["value"] as JsonObject ?? new JsonObject();
        JsonObject bObj = b["value"] as JsonObject ?? new JsonObject();
        JsonObject aFieldTs = a["fieldUpdatedAt"] as JsonObject ?? new JsonObject();
        JsonObject bFieldTs = b["fieldUpdatedAt"] as JsonObject ?? new JsonObject();
        string? aUpdated = GetString(a, "updatedAt");
        string? bUpdated = GetString(b, "updatedAt");

        var outValue = new JsonObject();
        var outTs = new JsonObject();

        foreach (string field in SortedUnionKeys(aObj, bObj))
        {
            bool inA = aObj.ContainsKey(field);
            bool inB = bObj.ContainsKey(field);
            string? tsA = GetString(aFieldTs, field);
            string? tsB = GetString(bFieldTs, field);

            if (inA && !inB)
            {
                outValue[field] = aObj[field]?.DeepClone();
                string? ts = tsA ?? aUpdated;
                if (ts is not null) outTs[field] = ts;
            }
            else if (!inA && inB)
            {
                outValue[field] = bObj[field]?.DeepClone();
                string? ts = tsB ?? bUpdated;
                if (ts is not null) outTs[field] = ts;
            }
            else
            {
                bool pickA;
                if (tsA is not null && tsB is null) pickA = true;
                else if (tsA is null && tsB is not null) pickA = false;
                else if (!string.Equals(tsA, tsB, StringComparison.Ordinal))
                {
                    pickA = string.CompareOrdinal(tsA, tsB) > 0;
                }
                else
                {
                    string ca = CanonicalValue(aObj[field]);
                    string cb = CanonicalValue(bObj[field]);
                    pickA = string.CompareOrdinal(ca, cb) >= 0;
                }

                outValue[field] = pickA ? aObj[field]?.DeepClone() : bObj[field]?.DeepClone();
                string? chosenTs = pickA ? tsA : tsB;
                if (chosenTs is not null) outTs[field] = chosenTs;
            }
        }

        JsonObject ftOut = SortedFieldTs(outTs);
        string? updatedAt = MaxTs(MaxTs(aUpdated, bUpdated), MaxOfFieldTs(ftOut));
        return MakeEnvelope(outValue, updatedAt, ftOut);
    }

    /// <summary>
    /// 快照级对称合并：按路径并集逐路径对称合并，并做确定性删除级联清理
    /// （活动墓碑同时清理今日待办与「当前活动」引用；见 fixtures/golden/README.md）。
    /// </summary>
    public static JsonObject MergeSnapshots(JsonObject? localMap, JsonObject? remoteMap)
    {
        var output = new JsonObject();
        var keys = SortedUnionKeys(localMap ?? new JsonObject(), remoteMap ?? new JsonObject());
        foreach (string key in keys)
        {
            JsonNode? localNode = localMap is not null && localMap.TryGetPropertyValue(key, out var lv) ? lv : null;
            JsonNode? remoteNode = remoteMap is not null && remoteMap.TryGetPropertyValue(key, out var rv) ? rv : null;
            output[key] = MergeEnvelope(localNode, remoteNode);
        }

        const string activityPrefix = "activityList/";
        const string currentKey = "today/currentActivityId";
        foreach (string key in keys)
        {
            if (!key.StartsWith(activityPrefix, StringComparison.Ordinal)) continue;
            if (output[key] is not JsonObject env || env["value"] is not null) continue;
            string id = key.Substring(activityPrefix.Length);
            string? delTs = GetString(env, "updatedAt");

            string committedKey = "today/committed/" + id;
            if (output.TryGetPropertyValue(committedKey, out JsonNode? committedNode)
                && committedNode is JsonObject committed
                && committed["value"] is not null)
            {
                string? committedUpdated = MaxTs(GetString(committed, "updatedAt"), delTs);
                output[committedKey] = MakeEnvelope(null, committedUpdated, new JsonObject());
            }

            if (output.TryGetPropertyValue(currentKey, out JsonNode? currentNode)
                && currentNode is JsonObject current
                && current["value"] is JsonObject currentValue
                && TryString(currentValue["currentActivityId"], out string currentId)
                && currentId == id)
            {
                JsonObject currentFt = current["fieldUpdatedAt"] as JsonObject ?? new JsonObject();
                string? newFieldTs = MaxTs(GetString(currentFt, "currentActivityId"), delTs);
                var newFt = new JsonObject();
                if (newFieldTs is not null) newFt["currentActivityId"] = newFieldTs;
                var newValue = new JsonObject { ["currentActivityId"] = null };
                output[currentKey] = MakeEnvelope(
                    newValue,
                    MaxTs(GetString(current, "updatedAt"), newFieldTs),
                    SortedFieldTs(newFt));
            }
        }

        return output;
    }

    // ---------------- 内部助手 ----------------

    private static JsonObject FillFromEntityTs(JsonObject v)
    {
        var output = new JsonObject();
        JsonObject value = v["value"] as JsonObject ?? new JsonObject();
        string? updatedAt = GetString(v, "updatedAt");
        JsonObject fieldTs = v["fieldUpdatedAt"] as JsonObject ?? new JsonObject();
        foreach (string key in SortedKeys(value))
        {
            string? ts = GetString(fieldTs, key);
            if (ts is not null) output[key] = ts;
            else if (updatedAt is not null) output[key] = updatedAt;
        }
        return output;
    }

    private static string? GetString(JsonObject obj, string key)
    {
        return obj.TryGetPropertyValue(key, out JsonNode? node) && TryString(node, out string value) ? value : null;
    }

    private static bool TryString(JsonNode? node, out string value)
    {
        if (node is JsonValue jv && jv.TryGetValue<string>(out string? s))
        {
            value = s;
            return true;
        }
        value = "";
        return false;
    }

    private static string? MaxTs(string? a, string? b)
    {
        if (a is null) return b;
        if (b is null) return a;
        return string.CompareOrdinal(a, b) >= 0 ? a : b;
    }

    private static string? MaxOfFieldTs(JsonObject fieldTs)
    {
        string? best = null;
        foreach (var kv in fieldTs)
        {
            if (kv.Value is not JsonValue value || !value.TryGetValue<string>(out string? s)) continue;
            if (best is null || string.CompareOrdinal(s, best) > 0) best = s;
        }
        return best;
    }

    public static JsonObject SortedFieldTs(JsonNode? raw)
    {
        var output = new JsonObject();
        if (raw is not JsonObject obj) return output;
        foreach (string key in SortedKeys(obj))
        {
            if (TryString(obj[key], out string value)) output[key] = value;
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

    private static List<string> SortedUnionKeys(JsonObject a, JsonObject b)
    {
        var set = new SortedSet<string>(StringComparer.Ordinal);
        foreach (var kv in a) set.Add(kv.Key);
        foreach (var kv in b) set.Add(kv.Key);
        return new List<string>(set);
    }

    /// <summary>规范化 JSON 文本：与 JS entities.canonical 一致（键排序、数字按 JSON 最短表示）。</summary>
    public static string CanonicalValue(JsonNode? node)
    {
        if (node is null) return "null";
        if (node is JsonArray arr)
        {
            var parts = new List<string>();
            foreach (JsonNode? item in arr) parts.Add(CanonicalValue(item));
            return "[" + string.Join(",", parts) + "]";
        }
        if (node is JsonObject obj)
        {
            var parts = new List<string>();
            foreach (string key in SortedKeys(obj))
            {
                parts.Add(JsonSerializer.Serialize(key, JsonOptions) + ":" + CanonicalValue(obj[key]));
            }
            return "{" + string.Join(",", parts) + "}";
        }
        if (node is JsonValue value)
        {
            if (value.TryGetValue<JsonElement>(out JsonElement element))
            {
                return CanonicalElement(element);
            }
            if (value.TryGetValue<string>(out string? s)) return JsonSerializer.Serialize(s, JsonOptions);
            if (value.TryGetValue<bool>(out bool b)) return b ? "true" : "false";
            if (value.TryGetValue<int>(out int i)) return Number(i);
            if (value.TryGetValue<long>(out long l)) return Number(l);
            if (value.TryGetValue<double>(out double d)) return Number(d);
            if (value.TryGetValue<decimal>(out decimal dec)) return Number(dec);
            return "null";
        }
        return "null";
    }

    private static string CanonicalElement(JsonElement element)
    {
        switch (element.ValueKind)
        {
            case JsonValueKind.String:
                return JsonSerializer.Serialize(element.GetString(), JsonOptions);
            case JsonValueKind.True:
                return "true";
            case JsonValueKind.False:
                return "false";
            case JsonValueKind.Number:
                return element.TryGetInt64(out long l) ? l.ToString(CultureInfo.InvariantCulture) : Number(element.GetDouble());
            default:
                return "null";
        }
    }

    private static string Number(double d)
    {
        if (double.IsNaN(d) || double.IsInfinity(d)) return "null";
        if (Math.Floor(d) == d && Math.Abs(d) < 1e15)
        {
            return ((long)d).ToString(CultureInfo.InvariantCulture);
        }
        return d.ToString("R", CultureInfo.InvariantCulture);
    }

    private static string Number(long l)
    {
        return l.ToString(CultureInfo.InvariantCulture);
    }

    private static string Number(decimal dec)
    {
        if (dec == decimal.Truncate(dec))
        {
            try
            {
                return ((long)dec).ToString(CultureInfo.InvariantCulture);
            }
            catch (OverflowException)
            {
                // 超出 long 范围时退回 double 表示
            }
        }
        return Number((double)dec);
    }
}
