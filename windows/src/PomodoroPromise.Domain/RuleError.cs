namespace PomodoroPromise.Domain;

/// <summary>
/// 业务规则错误类型。
/// StatusCode 固定 400，与服务端 REST 契约一致。
/// </summary>
public sealed class RuleError : Exception
{
    public int StatusCode { get; }

    public RuleError(string message) : base(message)
    {
        StatusCode = 400;
    }
}
