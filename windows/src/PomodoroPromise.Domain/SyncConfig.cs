using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.Json.Serialization;

namespace PomodoroPromise.Domain;

/// <summary>
/// 同步配置 + 本地同步账本（sidecar 文件 %APPDATA%\PomodoroPromise\sync.json）。
///
/// 为什么单独放 sidecar：SPEC §13.3 要求桌面端的 state.json 与服务端同构、
/// 唯一扩展只有 today.notes。同步账本（rev / 字段时间戳 / 待推送队列）是
/// 同步机制的实现细节，不属于业务状态，放进 state.json 会破坏同构约定。
/// </summary>
public sealed class SyncConfig
{
    [JsonPropertyName("pp_server")] public string Server { get; set; } = "";
    [JsonPropertyName("pp_token")] public string Token { get; set; } = "";
    [JsonPropertyName("autoSync")] public bool AutoSync { get; set; } = true;
    [JsonPropertyName("intervalSeconds")] public int IntervalSeconds { get; set; } = 10;
    [JsonPropertyName("lastRev")] public long LastRev { get; set; }
    [JsonPropertyName("lastSyncAt")] public string LastSyncAt { get; set; } = "";

    /// <summary>各实体在**本地**视角下的字段时间戳（path -> {updatedAt, fieldUpdatedAt}）。</summary>
    [JsonPropertyName("meta")] public JsonObject Meta { get; set; } = new();

    /// <summary>待推送的本地改动（字段级 LWW 的客户端侧输入）。</summary>
    [JsonPropertyName("pending")] public JsonArray Pending { get; set; } = new();

    [JsonIgnore]
    public bool Configured => !string.IsNullOrWhiteSpace(Server);
}

/// <summary>同步账本的读写（原子写 + 损坏备份，与 StateStore 同口径）。</summary>
public sealed class SyncConfigStore
{
    private static readonly JsonSerializerOptions Options = new()
    {
        WriteIndented = true,
        PropertyNameCaseInsensitive = true,
        DefaultIgnoreCondition = JsonIgnoreCondition.Never
    };

    public SyncConfigStore(string? file = null)
    {
        File = file ?? DefaultFile();
    }

    public string File { get; }

    public SyncConfig Load()
    {
        try
        {
            if (!System.IO.File.Exists(File)) return new SyncConfig();
            string text = System.IO.File.ReadAllText(File);
            SyncConfig? config = JsonSerializer.Deserialize<SyncConfig>(text, Options);
            return config ?? new SyncConfig();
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
            return new SyncConfig();
        }
    }

    public void Save(SyncConfig config)
    {
        string dir = System.IO.Path.GetDirectoryName(System.IO.Path.GetFullPath(File)) ?? ".";
        System.IO.Directory.CreateDirectory(dir);
        string tmp = File + ".tmp";
        System.IO.File.WriteAllText(tmp, JsonSerializer.Serialize(config, Options), new System.Text.UTF8Encoding(false));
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

    public static string DefaultFile()
    {
        string? overridePath = Environment.GetEnvironmentVariable("PP_SYNC_FILE");
        if (!string.IsNullOrWhiteSpace(overridePath)) return System.IO.Path.GetFullPath(overridePath);
        string appData = Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData);
        return System.IO.Path.Combine(appData, "PomodoroPromise", "sync.json");
    }
}
