namespace PomodoroPromise.Domain;

/// <summary>
/// 业务规则错误（对齐 server/domain/rules.js 的 RuleError）。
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
