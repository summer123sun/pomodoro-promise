using System.Text.Json;
using System.Text.Json.Serialization;

namespace PomodoroPromise.Domain;

/// <summary>预估格类型（对齐 rules.js 的 KIND 常量）。</summary>
public enum SlotKind
{
    Box,
    Circle,
    Triangle
}

/// <summary>SlotKind 与 "box"/"circle"/"triangle" 的精确互转（避免枚举默认序列化名漂移）。</summary>
public sealed class SlotKindConverter : JsonConverter<SlotKind>
{
    public static string ToText(SlotKind kind) => kind switch
    {
        SlotKind.Box => "box",
        SlotKind.Circle => "circle",
        SlotKind.Triangle => "triangle",
        _ => throw new JsonException("未知 slot kind: " + kind)
    };

    public static SlotKind FromText(string text) => text switch
    {
        "box" => SlotKind.Box,
        "circle" => SlotKind.Circle,
        "triangle" => SlotKind.Triangle,
        _ => throw new JsonException("未知 slot kind: " + text)
    };

    public override SlotKind Read(ref Utf8JsonReader reader, Type typeToConvert, JsonSerializerOptions options)
    {
        string? s = reader.GetString();
        return FromText(s ?? "");
    }

    public override void Write(Utf8JsonWriter writer, SlotKind value, JsonSerializerOptions options)
    {
        writer.WriteStringValue(ToText(value));
    }
}
