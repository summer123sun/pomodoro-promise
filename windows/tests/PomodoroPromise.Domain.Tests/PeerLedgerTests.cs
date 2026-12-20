using System.Text.Json.Nodes;
using PomodoroPromise.Domain;
using Xunit;

namespace PomodoroPromise.Domain.Tests;

/// <summary>对等账本：基线种子、字段级时间戳、墓碑、同一毫秒单调递增、落盘与损坏备份。</summary>
public class PeerLedgerTests
{
    private const string T1 = "2026-12-03T01:00:00.000Z";
    private const string T2 = "2026-12-03T02:00:00.000Z";
    private const string T3 = "2026-12-03T03:00:00.000Z";
    private const string T4 = "2026-12-03T04:00:00.000Z";
    private const string T5 = "2026-12-03T05:00:00.000Z";

    private static JsonObject NewStateNode()
    {
        var clock = new FixedClock(new DateTime(2026, 12, 3, 2, 0, 0, DateTimeKind.Utc));
        var rules = new Rules(clock);
        AppState state = rules.CreateInitialState();
        rules.EnsureCurrentDay(state);
        return (JsonObject)JsonNode.Parse(StateJson.Serialize(state))!;
    }

    private static JsonObject Activity(string id, string title)
    {
        return new JsonObject
        {
            ["id"] = id,
            ["title"] = title,
            ["estimate"] = 2,
            ["deadline"] = null,
            ["unplanned"] = false,
            ["done"] = false,
            ["doneAt"] = null,
            ["createdAt"] = T1,
            ["committedOn"] = null
        };
    }

    [Fact]
    public void SeedBaseline_DoesNotStampExistingEntities()
    {
        JsonObject state = NewStateNode();
        var ledger = new PeerLedger();

        bool changed = ledger.RecordState(state, T1, seedMissingAsBaseline: true);
        Assert.True(changed);
        Assert.True(ledger.Meta.ContainsKey("settings/userName"));
        Assert.True(ledger.Meta.ContainsKey("today/date"));

        var userName = (JsonObject)ledger.Meta["settings/userName"]!;
        Assert.Null(userName["updatedAt"]);
        Assert.Equal("{}", userName["fieldUpdatedAt"]!.ToJsonString());
        Assert.Equal("{\"userName\":\"\"}", SymmetricMerge.CanonicalValue(userName["value"]));

        bool again = ledger.RecordState(state, T2, seedMissingAsBaseline: true);
        Assert.False(again);
        Assert.Null(((JsonObject)ledger.Meta["settings/userName"]!)["updatedAt"]);
    }

    [Fact]
    public void FieldChange_StampsOnlyChangedFields_DeleteWritesTombstone()
    {
        JsonObject state = NewStateNode();
        var ledger = new PeerLedger();
        ledger.RecordState(state, T1, seedMissingAsBaseline: true);

        ((JsonObject)state["settings"]!)["userName"] = "夏天";
        ((JsonArray)state["activityList"]!).Add(Activity("a_1", "写报告"));
        Assert.True(ledger.RecordState(state, T2, seedMissingAsBaseline: false));

        var userName = (JsonObject)ledger.Meta["settings/userName"]!;
        Assert.Equal(T2, userName["updatedAt"]!.GetValue<string>());
        Assert.Equal(T2, ((JsonObject)userName["fieldUpdatedAt"]!)["userName"]!.GetValue<string>());
        Assert.Null(((JsonObject)ledger.Meta["settings/pomodoroMinutes"]!)["updatedAt"]);

        var activity = (JsonObject)ledger.Meta["activityList/a_1"]!;
        Assert.Equal(T2, activity["updatedAt"]!.GetValue<string>());
        Assert.Equal(T2, ((JsonObject)activity["fieldUpdatedAt"]!)["title"]!.GetValue<string>());
        Assert.Equal(T2, ((JsonObject)activity["fieldUpdatedAt"]!)["estimate"]!.GetValue<string>());

        ((JsonArray)state["activityList"]!)[0]!["title"] = "新标题";
        Assert.True(ledger.RecordState(state, T3, seedMissingAsBaseline: false));
        activity = (JsonObject)ledger.Meta["activityList/a_1"]!;
        Assert.Equal(T3, activity["updatedAt"]!.GetValue<string>());
        var ft = (JsonObject)activity["fieldUpdatedAt"]!;
        Assert.Equal(T3, ft["title"]!.GetValue<string>());
        Assert.Equal(T2, ft["estimate"]!.GetValue<string>());
        Assert.Equal(T2, ft["done"]!.GetValue<string>());

        ((JsonArray)state["activityList"]!).RemoveAt(0);
        Assert.True(ledger.RecordState(state, T4, seedMissingAsBaseline: false));
        var tombstone = (JsonObject)ledger.Meta["activityList/a_1"]!;
        Assert.Null(tombstone["value"]);
        Assert.Equal(T4, tombstone["updatedAt"]!.GetValue<string>());
        Assert.Equal("{}", tombstone["fieldUpdatedAt"]!.ToJsonString());

        Assert.False(ledger.RecordState(state, T5, seedMissingAsBaseline: false));
        Assert.Equal(T4, ((JsonObject)ledger.Meta["activityList/a_1"]!)["updatedAt"]!.GetValue<string>());
    }

    [Fact]
    public void SameMillisecondWrites_StampStrictlyIncreases()
    {
        JsonObject state = NewStateNode();
        var ledger = new PeerLedger();
        ledger.RecordState(state, T1, seedMissingAsBaseline: true);
        ((JsonArray)state["activityList"]!).Add(Activity("a_2", "第一版"));
        ledger.RecordState(state, T2, seedMissingAsBaseline: false);

        ((JsonArray)state["activityList"]!)[0]!["title"] = "第二版";
        Assert.True(ledger.RecordState(state, T2, seedMissingAsBaseline: false));
        var first = (JsonObject)ledger.Meta["activityList/a_2"]!;
        Assert.Equal("2026-12-03T02:00:00.001Z", first["updatedAt"]!.GetValue<string>());

        ((JsonArray)state["activityList"]!)[0]!["title"] = "第三版";
        Assert.True(ledger.RecordState(state, T2, seedMissingAsBaseline: false));
        var second = (JsonObject)ledger.Meta["activityList/a_2"]!;
        Assert.Equal("2026-12-03T02:00:00.002Z", second["updatedAt"]!.GetValue<string>());
        var ft = (JsonObject)second["fieldUpdatedAt"]!;
        Assert.Equal("2026-12-03T02:00:00.002Z", ft["title"]!.GetValue<string>());
        Assert.Equal(T2, ft["estimate"]!.GetValue<string>());
    }

    [Fact]
    public void ReplaceMerged_OverwritesWithoutStamping_AndSnapshotIsAClone()
    {
        var ledger = new PeerLedger();
        var merged = new JsonObject
        {
            ["today/date"] = new JsonObject
            {
                ["value"] = new JsonObject { ["date"] = "2026-12-03" },
                ["updatedAt"] = T2,
                ["fieldUpdatedAt"] = new JsonObject { ["date"] = T2 }
            },
            ["activityList/a_x"] = new JsonObject
            {
                ["value"] = null,
                ["updatedAt"] = T3,
                ["fieldUpdatedAt"] = new JsonObject()
            }
        };
        ledger.ReplaceMerged(merged);
        JsonObject snapshot = ledger.Snapshot();
        Assert.Equal(T3, ((JsonObject)snapshot["activityList/a_x"]!)["updatedAt"]!.GetValue<string>());
        Assert.Null(((JsonObject)snapshot["activityList/a_x"]!)["value"]);

        snapshot["activityList/a_x"] = null;
        Assert.NotNull(ledger.Meta["activityList/a_x"]);
    }

    [Fact]
    public void Store_RoundTripsAndBacksUpCorruptFile()
    {
        string dir = Path.Combine(Path.GetTempPath(), "pp-peer-ledger-" + Guid.NewGuid().ToString("N"));
        Directory.CreateDirectory(dir);
        try
        {
            string file = Path.Combine(dir, "peer.json");
            var store = new PeerLedgerStore(file);
            var ledger = new PeerLedger
            {
                Port = 4010,
                Token = "pair-token",
                Enabled = false,
                LastSyncAt = T5,
                Meta = new JsonObject
                {
                    ["settings/userName"] = new JsonObject
                    {
                        ["value"] = new JsonObject { ["userName"] = "夏天" },
                        ["updatedAt"] = T2,
                        ["fieldUpdatedAt"] = new JsonObject { ["userName"] = T2 }
                    }
                }
            };
            store.Save(ledger);

            PeerLedger loaded = new PeerLedgerStore(file).Load();
            Assert.Equal(4010, loaded.Port);
            Assert.Equal("pair-token", loaded.Token);
            Assert.False(loaded.Enabled);
            Assert.Equal(T5, loaded.LastSyncAt);
            Assert.Equal(SymmetricMerge.CanonicalValue(ledger.Meta), SymmetricMerge.CanonicalValue(loaded.Meta));

            File.WriteAllText(file, "{ not-json");
            PeerLedger fallback = store.Load();
            Assert.Equal(PeerLedger.DefaultPort, fallback.Port);
            Assert.True(fallback.Enabled);
            Assert.Equal("", fallback.Token);
            Assert.Empty(fallback.Meta);
            Assert.NotEmpty(Directory.GetFiles(dir, "peer.json.corrupt-*"));

            string defaultFile = PeerLedgerStore.DefaultFile(Path.Combine(dir, "state.json"));
            Assert.EndsWith("peer.json", defaultFile);
        }
        finally
        {
            try { Directory.Delete(dir, true); } catch (Exception) { }
        }
    }
}
