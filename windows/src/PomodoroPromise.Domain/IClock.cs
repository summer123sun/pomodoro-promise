namespace PomodoroPromise.Domain;

/// <summary>
/// 可注入时钟。生产用 <see cref="SystemClock"/>；单测与 golden 回放用固定时钟，
/// 使两侧的时间戳/日期口径逐字节一致。
/// </summary>
public interface IClock
{
    /// <summary>UTC 时刻（nowIso 的基准）。</summary>
    DateTime UtcNow { get; }

    /// <summary>本地时刻（localDate 的基准，必须与 JS 的 new Date() 本地时区口径一致）。</summary>
    DateTime LocalNow { get; }

    /// <summary>Unix 毫秒（Date.now() 的基准）。</summary>
    long UnixMilliseconds { get; }
}

/// <summary>系统时钟。</summary>
public sealed class SystemClock : IClock
{
    public DateTime UtcNow => DateTime.UtcNow;

    public DateTime LocalNow => DateTime.Now;

    public long UnixMilliseconds => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
}

/// <summary>固定时钟（golden 回放与单测用）。</summary>
public sealed class FixedClock : IClock
{
    private readonly DateTime _utc;

    public FixedClock(DateTime utc)
    {
        _utc = utc.Kind == DateTimeKind.Utc ? utc : utc.ToUniversalTime();
    }

    public DateTime UtcNow => _utc;

    public DateTime LocalNow => _utc.ToLocalTime();

    public long UnixMilliseconds => new DateTimeOffset(_utc).ToUnixTimeMilliseconds();
}
