using System.Text.Json;
using System.Text.Json.Nodes;

namespace PomodoroPromise.Domain;

/// <summary>
/// 状态实体抽取 / 合并结果写回 / 深度比较（双端对等同步的状态层适配）。
///   - 一切都在 JSON 层操作（JsonNode），不碰强类型模型。
///   - 抽取出的实体信封 = { value, updatedAt, fieldUpdatedAt }，value 只含业务字段；
///     时间戳与墓碑由对等账本 sidecar（<see cref="PeerLedger"/>）维护，本类不生成元数据。
///   - 对称字段级 LWW 合并本身在 <see cref="SymmetricMerge"/> 中实现。
/// </summary>
public static class SyncMerger
{
    /// <summary>实体的三个元字段（不参与字段级裁决）。</summary>
    public static readonly string[] MetaKeys = { "updatedAt", "fieldUpdatedAt", "rev" };

    /// <summary>today 参与 LWW 的顶层字段（timer 不参与）。</summary>
    public static readonly string[] TodayFields = { "currentActivityId", "date", "pomodorosByMinutes", "pomodorosCompleted" };

    // ---------------- 规范化与比较 ----------------

    /// <summary>深度相等（键序无关）。直接递归比较结构，避免 CanonicalValue() 构造整棵 JSON 字符串。</summary>
    public static bool DeepEqual(JsonNode? a, JsonNode? b)
    {
        if (ReferenceEquals(a, b)) return true;
        if (a is null || b is null) return a is null && b is null;
        if (a is JsonObject aObj && b is JsonObject bObj)
        {
            if (aObj.Count != bObj.Count) return false;
            foreach (var kv in aObj)
            {
                if (!bObj.TryGetPropertyValue(kv.Key, out var bValue)) return false;
                if (!DeepEqual(kv.Value, bValue)) return false;
            }
            return true;
        }
        if (a is JsonArray aArr && b is JsonArray bArr)
        {
            if (aArr.Count != bArr.Count) return false;
            for (int i = 0; i < aArr.Count; i++)
            {
                if (!DeepEqual(aArr[i], bArr[i])) return false;
            }
            return true;
        }
        if (a is JsonValue av && b is JsonValue bv)
        {
            if (av.TryGetValue<string>(out var aStr) && bv.TryGetValue<string>(out var bStr)) return aStr == bStr;
            if (av.TryGetValue<bool>(out var aBool) && bv.TryGetValue<bool>(out var bBool)) return aBool == bBool;
            if (av.TryGetValue<double>(out var aNum) && bv.TryGetValue<double>(out var bNum))
            {
                if (double.IsNaN(aNum) || double.IsInfinity(aNum) || double.IsNaN(bNum) || double.IsInfinity(bNum))
                {
                    return SymmetricMerge.CanonicalValue(a) == SymmetricMerge.CanonicalValue(b);
                }
                return aNum == bNum;
            }
        }
        return SymmetricMerge.CanonicalValue(a) == SymmetricMerge.CanonicalValue(b);
    }

    // ---------------- 工具 ----------------

    private static List<string> SortedKeys(JsonObject obj)
    {
        var keys = obj.Select(kv => kv.Key).ToList();
        keys.Sort(StringComparer.Ordinal);
        return keys;
    }

    private static bool TryString(JsonNode? node, out string value)
    {
        if (node is JsonValue jv && jv.TryGetValue<string>(out var s))
        {
            value = s;
            return true;
        }
        value = "";
        return false;
    }

    private static JsonObject EnsureObject(JsonObject parent, string key)
    {
        if (parent[key] is JsonObject obj) return obj;
        obj = new JsonObject();
        parent[key] = obj;
        return obj;
    }

    private static JsonArray EnsureArray(JsonObject parent, string key)
    {
        if (parent[key] is JsonArray arr) return arr;
        arr = new JsonArray();
        parent[key] = arr;
        return arr;
    }

    private static int FindIndexBy(JsonArray list, string field, string key)
    {
        for (int i = 0; i < list.Count; i++)
        {
            if (list[i] is JsonObject item && TryString(item[field], out var text) && text == key) return i;
        }
        return -1;
    }

    private static JsonObject CloneWithKey(JsonObject? source, string keyField, string key)
    {
        var output = new JsonObject();
        if (source is not null)
        {
            foreach (var kv in source) output[kv.Key] = kv.Value?.DeepClone();
        }
        output[keyField] = key;
        return output;
    }

    /// <summary>取对象的业务字段（剥掉三个元字段）。</summary>
    public static JsonObject BusinessValue(JsonObject? entity)
    {
        var output = new JsonObject();
        if (entity is null) return output;
        foreach (var kv in entity)
        {
            if (Array.IndexOf(MetaKeys, kv.Key) >= 0) continue;
            output[kv.Key] = kv.Value?.DeepClone();
        }
        return output;
    }

    // ---------------- 实体抽取（SPEC §14.3） ----------------

    /// <summary>
    /// 抽取全部 LWW 实体 -> { path: envelope }（value 只含业务字段，元字段时间戳由对等账本维护）。
    /// 插入顺序：settings 按键排序 -> activityList -> today.committed -> today.unplannedUrgent
    /// -> records -> today 顶层字段。
    /// </summary>
    public static JsonObject ExtractEntities(JsonNode? state)
    {
        var output = new JsonObject();
        if (state is not JsonObject obj) return output;

        if (obj["settings"] is JsonObject settings)
        {
            foreach (var key in SortedKeys(settings))
            {
                var wrapped = new JsonObject { [key] = settings[key]?.DeepClone() };
                output["settings/" + key] = SymmetricMerge.MakeEnvelope(wrapped, null, new JsonObject());
            }
        }

        if (obj["activityList"] is JsonArray list)
        {
            foreach (var item in list)
            {
                if (item is not JsonObject entity) continue;
                if (!TryString(entity["id"], out var id)) continue;
                output["activityList/" + id] = SymmetricMerge.MakeEnvelope(BusinessValue(entity), null, new JsonObject());
            }
        }

        if (obj["today"] is JsonObject today)
        {
            if (today["committed"] is JsonArray committed)
            {
                foreach (var item in committed)
                {
                    if (item is not JsonObject entity) continue;
                    if (!TryString(entity["activityId"], out var id)) continue;
                    output["today/committed/" + id] = SymmetricMerge.MakeEnvelope(BusinessValue(entity), null, new JsonObject());
                }
            }

            if (today["unplannedUrgent"] is JsonArray urgent)
            {
                foreach (var item in urgent)
                {
                    if (item is not JsonObject entity) continue;
                    if (!TryString(entity["id"], out var id)) continue;
                    output["today/unplannedUrgent/" + id] = SymmetricMerge.MakeEnvelope(BusinessValue(entity), null, new JsonObject());
                }
            }
        }

        if (obj["records"] is JsonArray records)
        {
            foreach (var item in records)
            {
                if (item is not JsonObject entity) continue;
                if (!TryString(entity["date"], out var date)) continue;
                output["records/" + date] = SymmetricMerge.MakeEnvelope(BusinessValue(entity), null, new JsonObject());
            }
        }

        if (obj["today"] is JsonObject todayFields)
        {
            foreach (var field in TodayFields)
            {
                if (!todayFields.ContainsKey(field)) continue;
                var wrapped = new JsonObject { [field] = todayFields[field]?.DeepClone() };
                output["today/" + field] = SymmetricMerge.MakeEnvelope(wrapped, null, new JsonObject());
            }
        }

        return output;
    }

    // ---------------- 合并结果（对等快照写回用） ----------------

    /// <summary>合并结果：写回状态所需的最小信封字段。</summary>
    public sealed class MergeResult
    {
        public JsonObject? Value { get; set; }
        public string? UpdatedAt { get; set; }
        public JsonObject FieldUpdatedAt { get; set; } = new();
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

    /// <summary>把合并结果写回状态（不写元数据：字段级时间戳由对等账本 sidecar 维护）。</summary>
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
            JsonObject settings = EnsureObject(state, "settings");
            settings[key] = merged.Value![key]?.DeepClone();
            return true;
        }

        if (kind == "todayField")
        {
            if (removed) return false;
            JsonObject today = EnsureObject(state, "today");
            today[key] = merged.Value![key]?.DeepClone();
            return true;
        }

        if (kind == "activity")
        {
            JsonArray list = EnsureArray(state, "activityList");
            int index = FindIndexBy(list, "id", key);
            if (removed)
            {
                if (index >= 0) list.RemoveAt(index);
                if (state["today"] is JsonObject today && today["committed"] is JsonArray committed)
                {
                    for (int i = committed.Count - 1; i >= 0; i--)
                    {
                        if (committed[i] is JsonObject entry && TryString(entry["activityId"], out var aidText) && aidText == key)
                        {
                            committed.RemoveAt(i);
                        }
                    }
                }
                if (state["today"] is JsonObject today2 && TryString(today2["currentActivityId"], out var curText) && curText == key)
                {
                    today2["currentActivityId"] = null;
                }
                return index >= 0;
            }
            JsonObject newItem = CloneWithKey(merged.Value, "id", key);
            if (index >= 0) list[index] = newItem; else list.Add(newItem);
            // 本地改标题路径一致：级联今日待办标题
            if (TryString(newItem["title"], out string titleText)
                && state["today"] is JsonObject todayForTitle
                && todayForTitle["committed"] is JsonArray committedForTitle)
            {
                foreach (JsonNode? entryNode in committedForTitle)
                {
                    if (entryNode is JsonObject entryForTitle
                        && TryString(entryForTitle["activityId"], out string entryActivityId)
                        && entryActivityId == key)
                    {
                        entryForTitle["title"] = titleText;
                    }
                }
            }
            return true;
        }

        if (kind == "committed")
        {
            JsonObject today = EnsureObject(state, "today");
            JsonArray committed = EnsureArray(today, "committed");
            int index = FindIndexBy(committed, "activityId", key);
            if (removed)
            {
                if (index >= 0) committed.RemoveAt(index);
                return index >= 0;
            }
            JsonObject entry2 = CloneWithKey(merged.Value, "activityId", key);
            if (index >= 0) committed[index] = entry2; else committed.Add(entry2);
            return true;
        }

        if (kind == "unplannedUrgent")
        {
            JsonObject today = EnsureObject(state, "today");
            JsonArray urgent = EnsureArray(today, "unplannedUrgent");
            int index = FindIndexBy(urgent, "id", key);
            if (removed)
            {
                if (index >= 0) urgent.RemoveAt(index);
                return index >= 0;
            }
            JsonObject entry3 = CloneWithKey(merged.Value, "id", key);
            if (index >= 0) urgent[index] = entry3; else urgent.Add(entry3);
            return true;
        }

        if (kind == "record")
        {
            JsonArray records = EnsureArray(state, "records");
            int index = FindIndexBy(records, "date", key);
            if (removed)
            {
                if (index >= 0) records.RemoveAt(index);
                return index >= 0;
            }
            JsonObject row = CloneWithKey(merged.Value, "date", key);
            if (index >= 0) records[index] = row; else records.Add(row);
            return true;
        }

        return false;
    }
}