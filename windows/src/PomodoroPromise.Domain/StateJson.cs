using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace PomodoroPromise.Domain;

/// <summary>
/// 状态序列化。
/// 口径对齐服务端 JSON.stringify(state, null, 2)：两空格缩进、UTF-8 不转义非 ASCII、保留 null 字段。
/// </summary>
public static class StateJson
{
    public static JsonSerializerOptions CreateOptions()
    {
        var options = new JsonSerializerOptions
        {
            WriteIndented = true,
            Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping,
            PropertyNameCaseInsensitive = true,
            DefaultIgnoreCondition = JsonIgnoreCondition.Never,
            NumberHandling = JsonNumberHandling.Strict
        };
        options.Converters.Add(new SlotKindConverter());
        return options;
    }

    public static readonly JsonSerializerOptions Options = CreateOptions();

    /// <summary>序列化为与服务端同构的 JSON 文本。</summary>
    public static string Serialize(AppState state)
    {
        return JsonSerializer.Serialize(state, Options);
    }

    /// <summary>解析状态文本；非法 JSON 抛 JsonException（由 StateStore 转成损坏备份）。</summary>
    public static AppState Deserialize(string text)
    {
        AppState? state = JsonSerializer.Deserialize<AppState>(text, Options);
        if (state is null)
        {
            throw new JsonException("状态文件为空或不是合法对象");
        }
        return state;
    }
}
