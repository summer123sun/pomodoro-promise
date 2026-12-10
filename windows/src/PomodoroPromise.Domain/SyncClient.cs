using System.Net.Http;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace PomodoroPromise.Domain;

/// <summary>
/// 同步协议客户端：只依赖协议（HTTP + JSON），不依赖 Node 服务端的任何代码。
/// 三个端点见 SPEC §14.6。
/// </summary>
public sealed class SyncClient : ISyncTransport
{
    private static readonly JsonSerializerOptions Options = new()
    {
        WriteIndented = true,
        PropertyNameCaseInsensitive = true
    };

    private readonly HttpClient _http;

    public SyncClient()
    {
        _http = new HttpClient { Timeout = TimeSpan.FromSeconds(15) };
    }

    /// <summary>拉取权威全量状态。</summary>
    public async Task<(long Rev, JsonObject State)> GetStateAsync(string server, string token)
    {
        var (rev, _, state) = await GetRawAsync(server, token, "/api/sync/state");
        return (rev, state as JsonObject ?? new JsonObject());
    }

    /// <summary>增量拉取（since = 最后同步到的 rev）。</summary>
    public async Task<(long Rev, JsonArray Changes, bool HasMore, bool Truncated)> GetChangesAsync(string server, string token, long since)
    {
        string url = "/api/sync/changes?since=" + since.ToString();
        var (_, data, _) = await GetRawAsync(server, token, url);
        var changes = data["changes"] as JsonArray ?? new JsonArray();
        bool hasMore = data["hasMore"]?.GetValue<bool>() ?? false;
        bool truncated = data["truncated"]?.GetValue<bool>() ?? false;
        return (data["rev"]?.GetValue<long>() ?? since, changes, hasMore, truncated);
    }

    /// <summary>推送本地改动，返回服务端合并后的权威状态与冲突记录。</summary>
    public async Task<(long Rev, JsonObject State, JsonArray Applied, JsonArray Merged, JsonArray Conflicts, JsonArray Errors)> PushAsync(
        string server, string token, long baseRev, JsonArray changes)
    {
        var payload = new JsonObject
        {
            ["baseRev"] = baseRev,
            ["changes"] = changes.DeepClone()
        };
        string body = payload.ToJsonString();
        using var request = new HttpRequestMessage(HttpMethod.Post, Normalize(server) + "/api/sync/push");
        AddAuth(request, token);
        request.Content = new StringContent(body, Encoding.UTF8, "application/json");
        using var response = await _http.SendAsync(request);
        string text = await response.Content.ReadAsStringAsync();
        if (!response.IsSuccessStatusCode)
        {
            throw new InvalidOperationException("推送失败（" + (int)response.StatusCode + "）：" + text);
        }
        var data = JsonNode.Parse(text) as JsonObject ?? new JsonObject();
        return (
            data["rev"]?.GetValue<long>() ?? baseRev,
            data["state"] as JsonObject ?? new JsonObject(),
            data["applied"] as JsonArray ?? new JsonArray(),
            data["merged"] as JsonArray ?? new JsonArray(),
            data["conflicts"] as JsonArray ?? new JsonArray(),
            data["errors"] as JsonArray ?? new JsonArray()
        );
    }

    private async Task<(long Rev, JsonObject Data, JsonNode State)> GetRawAsync(string server, string token, string path)
    {
        using var request = new HttpRequestMessage(HttpMethod.Get, Normalize(server) + path);
        AddAuth(request, token);
        using var response = await _http.SendAsync(request);
        string text = await response.Content.ReadAsStringAsync();
        if (!response.IsSuccessStatusCode)
        {
            throw new InvalidOperationException("请求失败（" + (int)response.StatusCode + "）：" + text);
        }
        var data = JsonNode.Parse(text) as JsonObject ?? new JsonObject();
        long rev = data["rev"]?.GetValue<long>() ?? 0;
        return (rev, data, data["state"] ?? new JsonObject());
    }

    private static void AddAuth(HttpRequestMessage request, string token)
    {
        if (!string.IsNullOrWhiteSpace(token))
        {
            request.Headers.TryAddWithoutValidation("Authorization", "Bearer " + token.Trim());
        }
    }

    private static string Normalize(string server)
    {
        string url = (server ?? "").Trim();
        while (url.EndsWith("/", StringComparison.Ordinal)) url = url.Substring(0, url.Length - 1);
        return url;
    }

    public void Dispose() => _http.Dispose();
}
