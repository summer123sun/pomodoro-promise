using System.Text.Json.Nodes;

namespace PomodoroPromise.Domain;

/// <summary>
/// 同步传输抽象（SPEC §14.6 的三个端点）。
///
/// 抽出接口的目的只有一个：**让 SyncCoordinator 可被单测驱动**——
/// 单测里塞一个假传输，就能模拟「推送返回冲突 → 紧接着又一次同步」的时序，
/// 不必真的起一个 Node 服务端，也就不必联网。
///
/// 真实实现见 <see cref="SyncClient"/>（System.Net.Http，零新依赖）。
/// </summary>
public interface ISyncTransport : IDisposable
{
    /// <summary>拉取权威全量状态。</summary>
    Task<(long Rev, JsonObject State)> GetStateAsync(string server, string token);

    /// <summary>增量拉取（since = 最后同步到的 rev）。</summary>
    Task<(long Rev, JsonArray Changes, bool HasMore, bool Truncated)> GetChangesAsync(string server, string token, long since);

    /// <summary>推送本地改动，返回服务端合并后的权威状态与冲突记录。</summary>
    Task<(long Rev, JsonObject State, JsonArray Applied, JsonArray Merged, JsonArray Conflicts, JsonArray Errors)> PushAsync(
        string server, string token, long baseRev, JsonArray changes);
}
