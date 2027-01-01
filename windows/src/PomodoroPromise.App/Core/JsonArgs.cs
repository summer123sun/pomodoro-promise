using System.Text.Encodings.Web;
using System.Text.Json;

namespace PomodoroPromise.App.Core;

/// <summary>
/// 领域入参（JsonElement 口径）的构造helper。
/// 原先在今日视图 / 回顾视图 / 预览卡窗口 / 胶囊几何测试里各抄了一份完全相同的实现，
/// 现统一到此处。
///
/// 转义交给 System.Text.Json：反斜杠、控制字符、引号都按 JSON 规范转义，
/// 中文保持原样（UnsafeRelaxedJsonEscaping，与 StateJson.Options 同一口径）。
/// </summary>
public static class JsonArgs
{
    private static readonly JsonSerializerOptions Options = new()
    {
        Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping
    };

    /// <summary>字符串 → JSON 字符串元素。</summary>
    public static JsonElement String(string value)
    {
        return JsonSerializer.SerializeToElement(value, Options);
    }

    /// <summary>整数 → JSON 数字元素。</summary>
    public static JsonElement Number(int value)
    {
        return JsonSerializer.SerializeToElement(value, Options);
    }

    /// <summary>字符串数组 → JSON 数组元素。</summary>
    public static JsonElement Array(params string[] values)
    {
        return JsonSerializer.SerializeToElement(values, Options);
    }
}
