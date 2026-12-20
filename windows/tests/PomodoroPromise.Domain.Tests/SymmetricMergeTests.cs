using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using PomodoroPromise.Domain;
using Xunit;

namespace PomodoroPromise.Domain.Tests;

/// <summary>
/// 对等同步对称合并回放：fixtures/golden/merge-vectors.json（信封级）
/// 与 snapshot-vectors.json（快照级 + 删除级联清理）。
/// </summary>
public class SymmetricMergeTests
{
    private static string GoldenPath(string name)
    {
        return Path.Combine(AppContext.BaseDirectory, "golden", name);
    }

    [Fact]
    public void MergeEnvelope_MatchesGoldenVectors()
    {
        using JsonDocument doc = JsonDocument.Parse(
            File.ReadAllText(GoldenPath("merge-vectors.json"), Encoding.UTF8));
        var failures = new List<string>();
        int count = 0;
        foreach (JsonElement v in doc.RootElement.GetProperty("vectors").EnumerateArray())
        {
            count++;
            string id = v.GetProperty("id").GetString()!;
            JsonNode? a = NodeOrNull(v, "a");
            JsonNode? b = NodeOrNull(v, "b");
            JsonNode expected = JsonNode.Parse(v.GetProperty("expected").GetRawText())!;
            string expectedCanon = SymmetricMerge.CanonicalValue(expected);

            JsonObject actual = SymmetricMerge.MergeEnvelope(a, b);
            JsonObject swapped = SymmetricMerge.MergeEnvelope(b, a);
            JsonObject idemA = SymmetricMerge.MergeEnvelope(a, actual);
            JsonObject idemB = SymmetricMerge.MergeEnvelope(b, actual);

            if (SymmetricMerge.CanonicalValue(actual) != expectedCanon)
            {
                failures.Add("[" + id + "] actual mismatch\n  expected: " + expectedCanon
                    + "\n  actual  : " + SymmetricMerge.CanonicalValue(actual));
            }
            if (SymmetricMerge.CanonicalValue(swapped) != expectedCanon)
            {
                failures.Add("[" + id + "] symmetry violated");
            }
            if (SymmetricMerge.CanonicalValue(idemA) != expectedCanon
                || SymmetricMerge.CanonicalValue(idemB) != expectedCanon)
            {
                failures.Add("[" + id + "] idempotence violated");
            }
        }
        Assert.True(failures.Count == 0, string.Join("\n", failures));
        Assert.True(count >= 25, "merge-vectors.json 向量不足");
    }

    [Fact]
    public void MergeSnapshots_MatchesGoldenVectors()
    {
        using JsonDocument doc = JsonDocument.Parse(
            File.ReadAllText(GoldenPath("snapshot-vectors.json"), Encoding.UTF8));
        var failures = new List<string>();
        int count = 0;
        foreach (JsonElement v in doc.RootElement.GetProperty("vectors").EnumerateArray())
        {
            count++;
            string id = v.GetProperty("id").GetString()!;
            JsonObject local = (JsonObject)JsonNode.Parse(v.GetProperty("local").GetRawText())!;
            JsonObject remote = (JsonObject)JsonNode.Parse(v.GetProperty("remote").GetRawText())!;
            JsonObject expected = (JsonObject)JsonNode.Parse(v.GetProperty("expected").GetRawText())!;
            string expectedCanon = SymmetricMerge.CanonicalValue(expected);

            JsonObject actual = SymmetricMerge.MergeSnapshots(local, remote);
            JsonObject swapped = SymmetricMerge.MergeSnapshots(remote, local);
            JsonObject idem = SymmetricMerge.MergeSnapshots(expected, remote);
            JsonObject idemSelf = SymmetricMerge.MergeSnapshots(expected, expected);

            if (SymmetricMerge.CanonicalValue(actual) != expectedCanon)
            {
                failures.Add("[" + id + "] actual mismatch\n  expected: " + expectedCanon
                    + "\n  actual  : " + SymmetricMerge.CanonicalValue(actual));
            }
            if (SymmetricMerge.CanonicalValue(swapped) != expectedCanon)
            {
                failures.Add("[" + id + "] symmetry violated");
            }
            if (SymmetricMerge.CanonicalValue(idem) != expectedCanon
                || SymmetricMerge.CanonicalValue(idemSelf) != expectedCanon)
            {
                failures.Add("[" + id + "] idempotence violated");
            }
        }
        Assert.True(failures.Count == 0, string.Join("\n", failures));
        Assert.True(count >= 4, "snapshot-vectors.json 向量不足");
    }

    [Fact]
    public void MergeEnvelope_NormalizesNullAndInvalidInputs()
    {
        Assert.Null(SymmetricMerge.NormalizeEnvelope(null));
        Assert.Null(SymmetricMerge.NormalizeEnvelope(JsonValue.Create("x")));

        JsonObject bothMissing = SymmetricMerge.MergeEnvelope(null, null);
        Assert.Equal("{\"fieldUpdatedAt\":{},\"updatedAt\":null,\"value\":null}",
            SymmetricMerge.CanonicalValue(bothMissing));

        var onlyOne = new JsonObject
        {
            ["value"] = new JsonObject { ["title"] = "旧" },
            ["updatedAt"] = "2026-12-03T01:00:00.000Z",
            ["fieldUpdatedAt"] = new JsonObject { ["title"] = 123 }
        };
        JsonObject merged = SymmetricMerge.MergeEnvelope(onlyOne, null);
        Assert.Equal("{\"title\":\"旧\"}", SymmetricMerge.CanonicalValue(merged["value"]));
        Assert.Equal("{}", SymmetricMerge.CanonicalValue(merged["fieldUpdatedAt"]));
    }

    [Fact]
    public void MergeEnvelope_NumberTieBreakUsesCanonicalText()
    {
        var a = new JsonObject
        {
            ["value"] = new JsonObject { ["estimate"] = 1.5 },
            ["updatedAt"] = "2026-12-03T01:00:00.000Z",
            ["fieldUpdatedAt"] = new JsonObject { ["estimate"] = "2026-12-03T01:00:00.000Z" }
        };
        var b = new JsonObject
        {
            ["value"] = new JsonObject { ["estimate"] = 1.25 },
            ["updatedAt"] = "2026-12-03T01:00:00.000Z",
            ["fieldUpdatedAt"] = new JsonObject { ["estimate"] = "2026-12-03T01:00:00.000Z" }
        };
        JsonObject merged = SymmetricMerge.MergeEnvelope(a, b);
        Assert.Equal("1.5", SymmetricMerge.CanonicalValue(((JsonObject)merged["value"]!)["estimate"]));
    }

    private static JsonNode? NodeOrNull(JsonElement parent, string name)
    {
        if (!parent.TryGetProperty(name, out JsonElement el)) return null;
        if (el.ValueKind == JsonValueKind.Null) return null;
        return JsonNode.Parse(el.GetRawText());
    }
}
