using System.Threading;

namespace PomodoroPromise.App.Core;

/// <summary>
/// 单实例锁（SPEC §13.1）。
/// 两个进程同时原子写同一份 state.json 会互相覆盖，原子写无法防止，故必须加锁。
/// </summary>
public sealed class SingleInstanceGuard : IDisposable
{
    private Mutex? _mutex;

    public SingleInstanceGuard()
    {
        _mutex = new Mutex(true, @"Local\PomodoroPromise.SingleInstance", out bool createdNew);
        IsPrimary = createdNew;
    }

    /// <summary>true 表示本进程是唯一实例。</summary>
    public bool IsPrimary { get; }

    public void Dispose()
    {
        if (_mutex is null) return;
        try { _mutex.ReleaseMutex(); } catch (Exception) { /* 非拥有者忽略 */ }
        _mutex.Dispose();
        _mutex = null;
    }
}
