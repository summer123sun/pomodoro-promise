using System.Media;

namespace PomodoroPromise.App.Core;

/// <summary>
/// 音效：用 .NET 自带的系统提示音，**不引入任何外部音频文件**（对齐 SPEC §13.1）。
/// 响铃 = Exclamation（对应 Web 端 sound.js 的 bell）；作废 = Hand（对应 thunk）。
/// </summary>
public static class SoundService
{
    /// <summary>是否启用（受 settings.soundEnabled 控制）。</summary>
    public static bool Enabled { get; set; } = true;

    /// <summary>番茄钟响铃。</summary>
    public static void Bell()
    {
        if (!Enabled) return;
        try { SystemSounds.Exclamation.Play(); } catch (Exception) { /* 静音设备忽略 */ }
    }

    /// <summary>放弃作废的低沉提示音。</summary>
    public static void Thunk()
    {
        if (!Enabled) return;
        try { SystemSounds.Hand.Play(); } catch (Exception) { /* 静音设备忽略 */ }
    }
}
