using System.Text.Json;
using System.Text.Json.Nodes;
using IzBridge.Phone;
using IzBridge.Storage;

namespace IzBridge.Tests;

/// <summary>The provider of <see cref="ProviderContract"/>, in memory: bridge_log, updatedAt conflicts, meal_items cascade.</summary>
public sealed class FakePhone : IPhone
{
    public bool Connected = true;
    /// <summary>The next write is applied but its answer is lost (the cable comes out before the result read).</summary>
    public bool LoseNextAnswer;
    public readonly List<string> Calls = [];
    public readonly Dictionary<string, SortedDictionary<long, JsonObject>> Tables = new();
    public readonly Dictionary<string, WriteResult> BridgeLog = new();
    public int Applied;
    /// <summary>The last full backup written to the <c>restore</c> path.</summary>
    public string? Restored;
    /// <summary>The last payload written to the <c>pair</c> path, and what the <c>pair</c> read answers (İz's trial round).</summary>
    public string? PairWritten;
    public Func<string>? PairAnswer;
    public bool FailPairWrite;
    private long _nextId = 100;
    private long _clock = 1_000;

    /// <summary>A `status` read from the emulator (synthetic data): what İz's provider answers.</summary>
    public static readonly string StatusFixture = File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "Fixtures", "status_emulator.json"));

    public JsonArray Trackers = new()
    {
        new JsonObject { ["id"] = 1, ["name"] = "Uyku", ["type"] = "SLEEP", ["builtinKey"] = "sleep", ["unit"] = null },
        new JsonObject { ["id"] = 2, ["name"] = "Yemek", ["type"] = "SESSION", ["builtinKey"] = "meal", ["unit"] = null },
        new JsonObject { ["id"] = 3, ["name"] = "Su", ["type"] = "INSTANT", ["builtinKey"] = "water", ["unit"] = "ml" },
        new JsonObject { ["id"] = 4, ["name"] = "Kilo", ["type"] = "INSTANT", ["builtinKey"] = "weight", ["unit"] = "kg" },
        new JsonObject { ["id"] = 5, ["name"] = "Ruh hali", ["type"] = "MOOD", ["builtinKey"] = "mood", ["unit"] = null },
    };

    public SortedDictionary<long, JsonObject> Table(string name) =>
        Tables.TryGetValue(name, out var t) ? t : Tables[name] = new SortedDictionary<long, JsonObject>();

    public long Seed(string table, JsonObject row)
    {
        var id = row["id"]?.GetValue<long>() ?? ++_nextId;
        row["id"] = id;
        row["updatedAt"] ??= ++_clock;
        row["addedBy"] ??= "user";
        Table(table)[id] = row;
        return id;
    }

    public bool IsConnected() => Connected;

    public string Read(string path)
    {
        Calls.Add("read " + path);
        if (!Connected) throw new PhoneUnavailableException("not connected");
        if (path == ProviderContract.Trackers) return new JsonObject { ["trackers"] = Trackers.DeepClone() }.ToJsonString();
        if (path == ProviderContract.Backup) return BackupJson();
        if (path == ProviderContract.Cleanup) return CleanupList().ToJsonString();
        if (path == ProviderContract.Pair) return PairAnswer?.Invoke() ?? new JsonObject { ["paired"] = PairWritten != null }.ToJsonString();
        if (path == ProviderContract.Foods)
            return new JsonObject
            {
                ["version"] = 1,
                ["foods"] = new JsonArray(new JsonObject { ["key"] = "makarna", ["name"] = "Makarna", ["aliases"] = new JsonArray("kuskus", "spagetti"), ["category"] = "pilav_makarna",
                    ["units"] = new JsonArray(new JsonObject { ["unit"] = "tabak", ["grams"] = 157 }, new JsonObject { ["unit"] = "kase", ["grams"] = 131 }) },
                    new JsonObject { ["key"] = "ayran", ["name"] = "Ayran", ["aliases"] = new JsonArray(), ["category"] = "sut_urunleri",
                    ["units"] = new JsonArray(new JsonObject { ["unit"] = "su_bardagi", ["grams"] = 200 }) }),
            }.ToJsonString();
        if (path.StartsWith("result?request=", StringComparison.Ordinal))
        {
            var id = path["result?request=".Length..];
            return BridgeLog.TryGetValue(id, out var r) ? JsonSerializer.Serialize(r, ProviderContract.Json) : throw new PhoneUnavailableException("no such request");
        }
        if (path.StartsWith("row?", StringComparison.Ordinal))
        {
            var q = Query(path);
            var table = q["table"];
            var rowId = long.Parse(q["id"]);
            if (!Table(table).TryGetValue(rowId, out var row)) return new JsonObject { ["row"] = null }.ToJsonString();
            var children = new JsonObject();
            if (table == "sessions")
                // İz's MealItemDao.forSession: ORDER BY position (the backup's getAll is ORDER BY id)
                children["meal_items"] = new JsonArray(Table("meal_items").Values.Where(m => m["sessionId"]!.GetValue<long>() == rowId)
                    .OrderBy(m => L(m["position"])).Select(m => (JsonNode)m.DeepClone()).ToArray());
            return new JsonObject { ["row"] = row.DeepClone(), ["children"] = children }.ToJsonString();
        }
        if (path == ProviderContract.Profile) return (Table("profile").Values.FirstOrDefault()?.DeepClone() ?? new JsonObject()).ToJsonString();
        if (path.StartsWith("status?", StringComparison.Ordinal)) return StatusFixture;
        if (path.StartsWith("day?", StringComparison.Ordinal)) return new JsonObject { ["day"] = long.Parse(Query(path)["day"]), ["from"] = "phone" }.ToJsonString();
        if (path.StartsWith("records?", StringComparison.Ordinal))
        {
            var tracker = long.Parse(Query(path)["tracker"]);
            var rows = Tables.SelectMany(t => t.Value.Values.Where(r => r["trackerId"]?.GetValue<long>() == tracker)
                .Select(r => { var c = (JsonObject)r.DeepClone(); c["table"] = t.Key; return (JsonNode)c; })).ToArray();
            return new JsonObject { ["records"] = new JsonArray(rows) }.ToJsonString();
        }
        throw new InvalidOperationException("unknown path " + path);
    }

    public void Write(string path, string payload)
    {
        Calls.Add("write " + path);
        if (!Connected) throw new PhoneUnavailableException("not connected");
        if (path == ProviderContract.Restore) { Restored = payload; return; }
        if (path == ProviderContract.Pair)
        {
            if (FailPairWrite) throw new PhoneUnavailableException("pair write failed");
            PairWritten = payload;
            return;
        }
        if (path == ProviderContract.CleanupDelete) { Once(payload, CleanupDelete); return; }
        if (path == ProviderContract.RestoreTrackers) { Once(payload, RestoreTrackersWrite); return; }
        if (path != ProviderContract.Apply) throw new InvalidOperationException("unexpected write " + path);
        var r = JsonSerializer.Deserialize<WriteRequest>(payload, ProviderContract.Json)!;
        if (!BridgeLog.ContainsKey(r.RequestId)) BridgeLog[r.RequestId] = ApplyOne(r);
        if (LoseNextAnswer) { LoseNextAnswer = false; Connected = false; }
    }

    private WriteResult ApplyOne(WriteRequest r)
    {
        var t = Table(r.Table);
        WriteResult Res(string result, long? id, string? msg = null) => new(r.RequestId, result, id, msg);
        switch (r.Op)
        {
            case "insert":
            {
                var row = (JsonObject)r.Values!.DeepClone();
                var id = ++_nextId;
                row["id"] = id; row["updatedAt"] = ++_clock;
                t[id] = row; Applied++;
                return Res("applied", id);
            }
            case "restore":
            {
                var row = (JsonObject)r.Values!.DeepClone();
                var id = row["id"]!.GetValue<long>();
                if (t.ContainsKey(id)) return Res("rejected", id, "row exists");
                row["updatedAt"] = ++_clock;
                t[id] = row;
                foreach (var (childTable, rows) in r.Children ?? new JsonObject())
                    foreach (var c in rows!.AsArray()) { var cr = (JsonObject)c!.DeepClone(); Table(childTable)[cr["id"]!.GetValue<long>()] = cr; }
                Applied++;
                return Res("applied", id);
            }
            case "update":
            case "delete":
            {
                if (!t.TryGetValue(r.RowId!.Value, out var row)) return Res("rejected", r.RowId, "no such row");
                if (row["updatedAt"]!.GetValue<long>() != r.ExpectedUpdatedAt) return Res("conflict", r.RowId, "çakışma: kayıt değişti");
                if (r.Op == "delete")
                {
                    t.Remove(r.RowId.Value);
                    if (r.Table == "sessions")
                        foreach (var k in Table("meal_items").Where(m => m.Value["sessionId"]!.GetValue<long>() == r.RowId).Select(m => m.Key).ToList())
                            Table("meal_items").Remove(k);
                }
                else
                {
                    foreach (var (k, v) in r.Values!) row[k] = v?.DeepClone();
                    row["updatedAt"] = ++_clock;
                }
                Applied++;
                return Res("applied", r.RowId);
            }
            default: return Res("rejected", null, "unknown op");
        }
    }

    private string BackupJson()
    {
        var tables = new JsonObject();
        foreach (var (name, rows) in Tables) tables[name] = new JsonArray(rows.Values.Select(r => (JsonNode)r.DeepClone()).ToArray());
        return new JsonObject { ["version"] = 3, ["trackers"] = Trackers.DeepClone(), ["tables"] = tables, ["status"] = JsonNode.Parse(StatusFixture) }.ToJsonString();
    }

    // ------------------------------------------------------------------ v0.2 cleanup (İz's V02Cleanup.kt, in memory)

    private static long L(JsonNode? n) => long.Parse(n!.ToJsonString());

    private static readonly HashSet<string> Generic = ["NUMBER", "DURATION", "BOOLEAN", "RATING", "CHOICE"];

    private List<(JsonObject Tracker, bool RemovesField, string Table)> Candidates() =>
        Trackers.Select(t => (JsonObject)t!).Select(t => (t, type: t["type"]!.GetValue<string>(), builtin: t["builtinKey"]?.GetValue<string>()))
            .Where(x => (x.builtin == null && Generic.Contains(x.type)) || x.type == "LOCATION")
            .Select(x => (x.t, x.builtin == null, x.type == "LOCATION" ? "location_days" : "day_entries")).ToList();

    private List<JsonObject> RowsOf(string table, long tracker) =>
        Table(table).Values.Where(r => L(r["trackerId"]) == tracker).ToList();

    private JsonObject CleanupCounts()
    {
        var c = Candidates();
        var o = new JsonObject
        {
            ["trackers"] = c.Count(x => x.RemovesField),
            ["day_entries"] = c.Where(x => x.Table == "day_entries").Sum(x => RowsOf("day_entries", L(x.Tracker["id"])).Count),
            ["location_days"] = c.Where(x => x.Table == "location_days").Sum(x => RowsOf("location_days", L(x.Tracker["id"])).Count),
        };
        foreach (var x in c) o[$"tracker:{x.Tracker["id"]}"] = RowsOf(x.Table, L(x.Tracker["id"])).Count;
        return o;
    }

    private JsonObject CleanupList()
    {
        var c = Candidates();
        return new JsonObject
        {
            ["candidates"] = new JsonArray(c.Select(x => (JsonNode)new JsonObject
            {
                ["id"] = x.Tracker["id"]!.DeepClone(), ["name"] = x.Tracker["name"]!.DeepClone(), ["type"] = x.Tracker["type"]!.DeepClone(),
                ["builtinKey"] = x.Tracker["builtinKey"]?.DeepClone(), ["createdAt"] = x.Tracker["createdAt"]?.DeepClone() ?? 0,
                ["records"] = RowsOf(x.Table, L(x.Tracker["id"])).Count, ["removesField"] = x.RemovesField,
            }).ToArray()),
            ["counts"] = CleanupCounts(),
            ["records"] = new JsonObject
            {
                ["day_entries"] = new JsonArray(c.Where(x => x.Table == "day_entries").SelectMany(x => RowsOf("day_entries", L(x.Tracker["id"]))).Select(r => r.DeepClone()).ToArray()),
                ["location_days"] = new JsonArray(c.Where(x => x.Table == "location_days").SelectMany(x => RowsOf("location_days", L(x.Tracker["id"]))).Select(r => r.DeepClone()).ToArray()),
            },
            ["protected"] = new JsonObject
            {
                ["sessions"] = Table("sessions").Count, ["mood_entries"] = Table("mood_entries").Count,
                ["fields_kept"] = Trackers.Count - c.Count(x => x.RemovesField),
                ["ready_fields"] = Trackers.Count(t => t!["builtinKey"] != null),
            },
        };
    }

    private void Once(string payload, Func<JsonObject, string> work)
    {
        var req = JsonNode.Parse(payload)!.AsObject();
        var id = req["requestId"]!.GetValue<string>();
        if (BridgeLog.ContainsKey(id)) return;
        try { BridgeLog[id] = new WriteResult(id, "applied", null, work(req)); }
        catch (InvalidDataException e) { BridgeLog[id] = new WriteResult(id, "rejected", null, e.Message); }
    }

    private string CleanupDelete(JsonObject req)
    {
        if (req["backupSha256"]?.GetValue<string>() is not { Length: 64 } sha) throw new InvalidDataException("yedek özeti yok");
        var ids = req["trackerIds"]!.AsArray().Select(n => L(n)).ToHashSet();
        var c = Candidates().ToDictionary(x => L(x.Tracker["id"]));
        if (ids.Count == 0 || ids.Any(i => !c.ContainsKey(i))) throw new InvalidDataException("alan kümede değil");
        if (!JsonNode.DeepEquals(req["counts"], CleanupCounts())) throw new InvalidDataException("sayımlar 1. adımdan beri değişti");
        foreach (var i in ids)
        {
            var x = c[i];
            foreach (var r in RowsOf(x.Table, i)) Table(x.Table).Remove(L(r["id"]));
            if (x.RemovesField) Trackers.Remove(x.Tracker);
        }
        return $"v0.2 cleanup sha256={sha} fields={ids.Count}";
    }

    private string RestoreTrackersWrite(JsonObject req)
    {
        var map = new Dictionary<long, long>();
        foreach (var t in req["trackers"]!.AsArray().Select(n => n!.AsObject()))
        {
            var same = Trackers.Select(x => x!.AsObject()).FirstOrDefault(x => x["name"]!.GetValue<string>() == t["name"]!.GetValue<string>() && x["type"]!.GetValue<string>() == t["type"]!.GetValue<string>());
            if (same == null) { same = (JsonObject)t.DeepClone(); same["id"] = ++_nextId; Trackers.Add(same); }
            map[L(t["id"])] = L(same["id"]);
        }
        foreach (var table in new[] { "day_entries", "location_days" })
            foreach (var r in req[table]?.AsArray().Select(n => n!.AsObject()) ?? [])
            {
                if (!map.TryGetValue(L(r["trackerId"]), out var to)) continue;
                if (RowsOf(table, to).Any(x => L(x["epochDay"]) == L(r["epochDay"]))) continue;
                var row = (JsonObject)r.DeepClone(); row.Remove("id"); row["trackerId"] = to; Seed(table, row);
            }
        return "restore-trackers";
    }

    private static Dictionary<string, string> Query(string path) =>
        path[(path.IndexOf('?') + 1)..].Split('&').Select(p => p.Split('=')).ToDictionary(p => p[0], p => p[1]);
}

/// <summary>Identity "encryption" for tests that are not about DPAPI.</summary>
public sealed class PlainProtector : IProtector
{
    public byte[] Protect(byte[] data) => data;
    public byte[] Unprotect(byte[] data) => data;
}

/// <summary>A backup store whose writes fail (disk full, no permission).</summary>
public sealed class FailingBackups(IBackupStore inner) : IBackupStore
{
    public void SaveOpBackup(OpBackup backup) => throw new IOException("disk full");
    public OpBackup? FindOpBackup(string requestId) => inner.FindOpBackup(requestId);
    public void SetOutcome(string requestId, string outcome) => inner.SetOutcome(requestId, outcome);
    public void SetUndone(string requestId, string undoRequestId) => inner.SetUndone(requestId, undoRequestId);
    public void SetUndoes(string undoRequestId, string requestId) => inner.SetUndoes(undoRequestId, requestId);
    public void SaveFullBackup(string backupJson) => inner.SaveFullBackup(backupJson);
    public DateOnly? LastFullBackupDay() => inner.LastFullBackupDay();
}

/// <summary>Records the order of backup saves and phone writes.</summary>
public sealed class OrderRecorder(IBackupStore inner, List<string> events) : IBackupStore
{
    public void SaveOpBackup(OpBackup backup) { events.Add("opbackup " + backup.RequestId); inner.SaveOpBackup(backup); }
    public OpBackup? FindOpBackup(string requestId) => inner.FindOpBackup(requestId);
    public void SetOutcome(string requestId, string outcome) => inner.SetOutcome(requestId, outcome);
    public void SetUndone(string requestId, string undoRequestId) => inner.SetUndone(requestId, undoRequestId);
    public void SetUndoes(string undoRequestId, string requestId) => inner.SetUndoes(undoRequestId, requestId);
    public void SaveFullBackup(string backupJson) { events.Add("fullbackup"); inner.SaveFullBackup(backupJson); }
    public DateOnly? LastFullBackupDay() => inner.LastFullBackupDay();
}

public sealed class ManualClock(DateTimeOffset now) : TimeProvider
{
    public DateTimeOffset Now = now;
    public override DateTimeOffset GetUtcNow() => Now;
    /// <summary>The computer's time zone; UTC unless a test sets the user's.</summary>
    public TimeZoneInfo Zone = TimeZoneInfo.Utc;
    public override TimeZoneInfo LocalTimeZone => Zone;
}

/// <summary>A fresh data folder beside the build output (local/developer/bridge/build/test-data/), never %LOCALAPPDATA%.</summary>
public static class TestDirs
{
    public static string New()
    {
        var root = Path.GetFullPath(Path.Combine(AppContext.BaseDirectory, "..", "..", "..", "..", "test-data", Guid.NewGuid().ToString("N")));
        Directory.CreateDirectory(root);
        return root;
    }
}
