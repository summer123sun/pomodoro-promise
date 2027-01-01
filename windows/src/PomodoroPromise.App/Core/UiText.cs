namespace PomodoroPromise.App.Core;

/// <summary>
/// 界面文案与格式化的小工具。
/// 原先「秒 → MM:SS」与「计时类型 → 文案」在便签视图 / 预览卡窗口 / 今日视图里各抄了一份，
/// 现统一到此处，调用点只保留一行调用。
/// </summary>
public static class UiText
{
    /// <summary>秒数 → "MM:SS"（分钟上限 99，与既有实现逐位一致）。</summary>
    public static string FormatClock(int totalSeconds)
    {
        int s = Math.Max(0, totalSeconds);
        int m = Math.Min(99, s / 60);
        return m.ToString("00") + ":" + (s % 60).ToString("00");
    }

    /// <summary>计时类型 → 界面文案（便签 / 预览卡口径）。</summary>
    public static string KindLabel(string kind) => kind switch
    {
        "shortBreak" => "短休息",
        "longBreak" => "长休息",
        "transaction" => "事务钟",
        _ => "专注"
    };
}
