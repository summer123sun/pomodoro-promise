using System.Globalization;
using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.Json.Serialization;

namespace PomodoroPromise.Domain;

/// <summary>
/// 对等同步账本 + 本机监听配置（sidecar 文件，默认与 state.json 同目录的 peer.json）。
///
/// meta[path] = 实体信封 { value, updatedAt, fieldUpdatedAt }：
///   - value 为业务字段对象：实体存在；
///   - value 为 null：删除墓碑（不会因实体消失而丢失，保证删除能传播到对端）。
/// 每次本地状态写入后由 RecordState 按字段与账本比较，仅给变化字段打时间戳；
/// 同步合并后的快照由 ReplaceMerged 整体覆盖账本（不打新时间戳）。
/// </summary>
public sealed class PeerLedger
{
    public const int ProtocolVersion = 1;
    public const int DefaultPort = 3017;

    [JsonPropertyName("version")] public int Version { get; set; } = ProtocolVersion;
    [JsonPropertyName("port")] public int Port { get; set; } = DefaultPort;
    [JsonPropertyName("token")] public string Token { get; set; } = "";
    [JsonPropertyName("enabled")] public bool Enabled { get; set; } = true;
    [JsonPropertyName("lastSyncAt")] public string LastSyncAt { get; set; } = "";
    [JsonPropertyName("meta")] public JsonObject Meta { get; set; } = new();

    /// <summary>规范化后的账本快照副本（路径字典序、信封规范化）。</summary>
    public JsonObject Snapshot()
    {
        return SymmetricMerge.NormalizeSnapshot(Meta);
    }

    /// <summary>
    /// 用当前状态刷新账本：
    ///   - 新实体：全部字段打 now（首次启动 seedMissingAsBaseline=true 时以 null 时间戳做基线，不当作本地写入）；
    ///   - 已存在实体：仅变化字段打新时间戳，未变字段保留原时间戳；
    ///   - 本机状态中消失的实体：写为墓碑 { value:null, updatedAt:now, fieldUpdatedAt:{} }；
    ///   - 恒等时返回 false（不落盘）。
    /// </summary>
    public bool RecordState(JsonObject state, string now, bool seedMissingAsBaseline)
    {
        JsonObject live = SyncMerger.ExtractEntities(state);
        JsonObject old = SymmetricMerge.NormalizeSnapshot(Meta);
        var paths = new SortedSet<string>(StringComparer.Ordinal);
        foreach (var kv in live) paths.Add(kv.Key);
        foreach (var kv in old) paths.Add(kv.Key);

        var next = new JsonObject();
        foreach (string path in paths)
        {
            JsonObject? curValue = live.TryGetPropertyValue(path, out JsonNode? liveNode) && liveNode is JsonObject liveEnv
                ? liveEnv["value"] as JsonObject
                : null;
            JsonObject? oldEnv = old.TryGetPropertyValue(path, out JsonNode? oldNode) && oldNode is JsonObject oe ? oe : null;

            if (curValue is not null)
            {
                if (oldEnv is null)
                {
                    if (seedMissingAsBaseline)
                    {
                        next[path] = SymmetricMerge.MakeEnvelope(curValue, null, new JsonObject());
                    }
                    else
                    {
                        next[path] = EnvelopeAllFields(curValue, NextStamp(now, null));
                    }
                    continue;
                }

                JsonObject? oldValue = oldEnv["value"] as JsonObject;
                if (oldValue is null)
                {
                    // 墓碑之后重新出现（复活或同路径新建）：全部字段打新时间戳，确保盖过墓碑。
                    next[path] = EnvelopeAllFields(curValue, NextStamp(now, oldEnv));
                    continue;
                }

                var changed = new List<string>();
                var fieldUnion = new SortedSet<string>(StringComparer.Ordinal);
                foreach (var kv in oldValue) fieldUnion.Add(kv.Key);
                foreach (var kv in curValue) fieldUnion.Add(kv.Key);
                foreach (string field in fieldUnion)
                {
                    bool inOld = oldValue.ContainsKey(field);
                    bool inCur = curValue.ContainsKey(field);
                    if (inOld != inCur) { changed.Add(field); continue; }
                    if (!SyncMerger.DeepEqual(oldValue[field], curValue[field])) changed.Add(field);
                }

                if (changed.Count == 0)
                {
                    next[path] = oldEnv.DeepClone();
                    continue;
                }

                string stamp = NextStamp(now, oldEnv);
                JsonObject oldFt = oldEnv["fieldUpdatedAt"] as JsonObject ?? new JsonObject();
                var newFt = new JsonObject();
                foreach (string field in SortedKeys(curValue))
                {
                    if (changed.Contains(field))
                    {
                        newFt[field] = stamp;
                    }
                    else if (oldFt.TryGetPropertyValue(field, out JsonNode? oldTsNode)
                        && oldTsNode is JsonValue oldTsValue
                        && oldTsValue.TryGetValue<string>(out string? oldTs))
                    {
                        newFt[field] = oldTs;
                    }
                }
                next[path] = SymmetricMerge.MakeEnvelope(curValue, stamp, SymmetricMerge.SortedFieldTs(newFt));
                continue;
            }

            if (oldEnv is not null)
            {
                if (oldEnv["value"] is null)
                {
                    next[path] = oldEnv.DeepClone();
                }
                else
                {
                    next[path] = SymmetricMerge.MakeEnvelope(null, NextStamp(now, oldEnv), new JsonObject());
                }
            }
        }

        string oldText = old.ToJsonString();
        string newText = next.ToJsonString();
        if (string.Equals(oldText, newText, StringComparison.Ordinal)) return false;
        Meta = next;
        return true;
    }

    /// <summary>合并后的快照整体写回账本（规范化、不打时间戳）。</summary>
    public void ReplaceMerged(JsonObject merged)
    {
        Meta = SymmetricMerge.NormalizeSnapshot(merged);
    }

    private static JsonObject EnvelopeAllFields(JsonObject value, string stamp)
    {
        var ft = new JsonObject();
        foreach (string field in SortedKeys(value)) ft[field] = stamp;
        return SymmetricMerge.MakeEnvelope(value, stamp, SymmetricMerge.SortedFieldTs(ft));
    }

    /// <summary>保证本地新写入时间戳严格晚于该实体账本里已有的最大时间戳（同一毫秒连写/时钟回拨也不倒退）。</summary>
    private static string NextStamp(string now, JsonObject? oldEnv)
    {
        string? max = null;
        if (oldEnv is not null)
        {
            if (oldEnv["updatedAt"] is JsonValue uv && uv.TryGetValue<string>(out string? uts)) max = uts;
            if (oldEnv["fieldUpdatedAt"] is JsonObject ft)
            {
                foreach (var kv in ft)
                {
                    if (kv.Value is JsonValue v && v.TryGetValue<string>(out string? ts))
                    {
                        if (max is null || string.CompareOrdinal(ts, max) > 0) max = ts;
                    }
                }
            }
        }
        if (max is null || string.CompareOrdinal(now, max) > 0) return now;
        if (!DateTimeOffset.TryParse(max, CultureInfo.InvariantCulture,
                DateTimeStyles.AssumeUniversal | DateTimeStyles.AdjustToUniversal, out DateTimeOffset parsed))
        {
            return now;
        }
        return parsed.UtcDateTime.AddMilliseconds(1)
            .ToString("yyyy-MM-ddTHH:mm:ss.fffZ", CultureInfo.InvariantCulture);
    }

    private static List<string> SortedKeys(JsonObject obj)
    {
        var keys = new List<string>();
        foreach (var kv in obj) keys.Add(kv.Key);
        keys.Sort(StringComparer.Ordinal);
        return keys;
    }
}

/// <summary>对等账本的读写（原子写 + 损坏备份，与 StateStore 同口径）。</summary>
public sealed class PeerLedgerStore
{
    private static readonly JsonSerializerOptions Options = new()
    {
        WriteIndented = true,
        PropertyNameCaseInsensitive = true,
        DefaultIgnoreCondition = JsonIgnoreCondition.Never,
        Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping
    };

    public PeerLedgerStore(string file)
    {
        File = file;
    }

    public string File { get; }

    /// <summary>默认与数据文件同目录的 peer.json；可用 PP_PEER_FILE 覆盖。</summary>
    public static string DefaultFile(string stateDataFile)
    {
        string? overridePath = Environment.GetEnvironmentVariable("PP_PEER_FILE");
        if (!string.IsNullOrWhiteSpace(overridePath)) return System.IO.Path.GetFullPath(overridePath);
        string dir = System.IO.Path.GetDirectoryName(System.IO.Path.GetFullPath(stateDataFile)) ?? ".";
        return System.IO.Path.Combine(dir, "peer.json");
    }

    public PeerLedger Load()
    {
        try
        {
            if (!System.IO.File.Exists(File)) return new PeerLedger();
            string text = System.IO.File.ReadAllText(File);
            PeerLedger? ledger = JsonSerializer.Deserialize<PeerLedger>(text, Options);
            if (ledger is null) return new PeerLedger();
            if (ledger.Port < 1 || ledger.Port > 65535) ledger.Port = PeerLedger.DefaultPort;
            ledger.Token ??= "";
            ledger.LastSyncAt ??= "";
            ledger.Meta = SymmetricMerge.NormalizeSnapshot(ledger.Meta);
            return ledger;
        }
        catch (Exception)
        {
            try
            {
                System.IO.File.Move(File, File + ".corrupt-" + DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
            }
            catch (Exception)
            {
                // 备份失败不阻断
            }
            return new PeerLedger();
        }
    }

    public void Save(PeerLedger ledger)
    {
        string dir = System.IO.Path.GetDirectoryName(System.IO.Path.GetFullPath(File)) ?? ".";
        System.IO.Directory.CreateDirectory(dir);
        string tmp = File + ".tmp";
        System.IO.File.WriteAllText(tmp, JsonSerializer.Serialize(ledger, Options), new System.Text.UTF8Encoding(false));
        if (System.IO.File.Exists(File))
        {
            try
            {
                System.IO.File.Replace(tmp, File, null);
                return;
            }
            catch (Exception)
            {
                // 回退
            }
        }
        System.IO.File.Move(tmp, File, true);
    }
}
