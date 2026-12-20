using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.Json.Serialization;
using System.Text.RegularExpressions;
using IzBridge.Phone;
using IzBridge.Storage;

namespace IzBridge.Core;

/// <summary>
/// One tailnet round as İz sends it in <c>POST /phone/sync</c> (claude-bridge.md section 7, "Eşitleme turu"):
/// <c>backup</c> (the JSON full backup, version 3, with its <c>status</c>; left out when <c>backupSha256</c> equals the
/// digest the bridge answered last), <c>status</c> (only without <c>backup</c>), <c>backupSha256</c> (64 lowercase hex),
/// <c>days</c> (the provider's <c>day</c> answers, each with its <c>day</c>), <c>results</c> (<see cref="WriteResult"/>s
/// not yet seen in <c>ackedResults</c>), <c>catalogSha256</c> (the digest of the provider's <c>foods</c> answer) and
/// <c>catalog</c> (that answer, only when the digest differs from the one the bridge answered last), <c>duetRequest</c>
/// and <c>duetUrlSha256</c> (the Claude connection). Unknown keys are ignored.
/// </summary>
public sealed partial record SyncRound(JsonObject? Backup, JsonObject? Status, string BackupSha256, IReadOnlyList<JsonObject> Days, IReadOnlyList<WriteResult> Results,
    JsonObject? Catalog = null, string? CatalogSha256 = null, DuetRequest? DuetRequest = null, string? DuetUrlSha256 = null)
{
    [GeneratedRegex("^[0-9a-f]{64}$")]
    private static partial Regex Sha();

    private static readonly HashSet<string> Outcomes = ["applied", "conflict", "rejected"];

    /// <exception cref="FormatException">the body does not follow the contract</exception>
    public static SyncRound Parse(JsonNode? body)
    {
        try
        {
            var o = body as JsonObject ?? throw new FormatException("the round is not a JSON object");
            var sha = Sha256(o["backupSha256"]) ?? throw new FormatException("backupSha256 is not 64 lowercase hex digits");
            var backup = OptionalObject(o, "backup");
            var status = OptionalObject(o, "status");
            var days = (o["days"] as JsonArray ?? throw new FormatException("days is missing")).Select(d =>
                d is JsonObject day && (day["day"] as JsonValue)?.TryGetValue<long>(out _) == true ? day : throw new FormatException("a day has no epoch day")).ToList();
            var results = (o["results"] as JsonArray ?? throw new FormatException("results is missing")).Select(ParseResult).ToList();
            var catalog = OptionalObject(o, "catalog");
            var catalogSha = OptionalSha256(o, "catalogSha256");
            if (catalog != null && catalogSha == null) throw new FormatException("a catalog comes with its catalogSha256");
            var duet = o["duetRequest"] switch
            {
                null => null,
                JsonObject d when Text(d["id"]) is { } id && Guid.TryParseExact(id, "D", out _) && Text(d["want"]) is "on" or "off" => new DuetRequest(id, Text(d["want"])!),
                _ => throw new FormatException("duetRequest is not {id: UUID, want: on|off}"),
            };
            var urlSha = OptionalSha256(o, "duetUrlSha256");
            return new SyncRound(backup, status, sha, days, results, catalog, catalogSha, duet, urlSha);
        }
        catch (Exception e) when (e is JsonException or InvalidOperationException) { throw new FormatException("the round does not follow the contract", e); }
    }

    private static string? Text(JsonNode? node) => (node as JsonValue)?.TryGetValue<string>(out var s) == true ? s : null;

    private static string? Sha256(JsonNode? node) => Text(node) is { } s && Sha().IsMatch(s) ? s : null;

    private static string? OptionalSha256(JsonObject o, string key) =>
        o[key] == null ? null : Sha256(o[key]) ?? throw new FormatException($"{key} is not 64 lowercase hex digits");

    private static JsonObject? OptionalObject(JsonObject o, string key) => o[key] switch
    {
        null => null,
        JsonObject x => x,
        _ => throw new FormatException($"{key} is not an object"),
    };

    private static WriteResult ParseResult(JsonNode? node)
    {
        var w = node?.Deserialize<WriteResult>(ProviderContract.Json) ?? throw new FormatException("a result is empty");
        if (!Guid.TryParseExact(w.RequestId, "D", out _)) throw new FormatException("a result's requestId is not a UUID");
        if (!Outcomes.Contains(w.Result)) throw new FormatException("a result is not applied, conflict or rejected");
        return w;
    }
}

/// <summary>
/// The answer to a round: <c>ops</c> (the queue's first <see cref="BridgeConfig.SyncMaxOps"/> writes, each a
/// <see cref="WriteRequest"/> with <c>expectedBefore</c> on edits), <c>backupSha256</c> (the digest of the snapshot the
/// bridge holds, null when it has none from a round: İz then sends the backup), <c>ackedResults</c> (the request ids of
/// the results this round carried; İz stops sending a result once it sees it here), <c>catalogSha256</c> (the digest
/// of the catalog the bridge holds, null when none: İz then sends the catalog), <c>duet</c> (the Claude connection's
/// state; left out by a bridge without it).
/// </summary>
public sealed record SyncAnswer(IReadOnlyList<WriteRequest> Ops, string? BackupSha256, IReadOnlyList<string> AckedResults, string? CatalogSha256 = null,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] JsonObject? Duet = null)
{
    public string ToJson() => JsonSerializer.Serialize(this, ProviderContract.Json);
}

public sealed partial class Bridge
{
    /// <summary>Set at start when the computer's tailnet name differs from the paired one; get_status carries it.</summary>
    public string? PhoneNotice { get; set; }

    /// <summary>The Claude connection; null in a bridge set up without it (the answer then has no duet part).</summary>
    public DuetLink? Duet { get; set; }

    /// <summary>
    /// One round (claude-bridge.md section 7): the snapshot and its digest, the days, the results (each request leaves
    /// the queue once; its outcome goes beside its backup and into Claude's next read), the day's full backup from the
    /// round, then the ops. A failed full backup sends no op. Runs under the write gate the USB drain also takes.
    /// </summary>
    public SyncAnswer Sync(SyncRound round)
    {
        SyncAnswer answer;
        lock (_writeGate)
        {
            SaveRoundData(round);
            var queue = store.LoadQueue().ToList();
            var acked = TakeResults(round.Results, queue);
            store.SaveQueue(queue);

            IReadOnlyList<WriteRequest> ops = queue.Take(cfg.SyncMaxOps).ToList();
            try { FullBackupFromSnapshot(ops.Count > 0); }
            catch (BackupFailedException e)
            {
                store.Log($"tailnet round: full backup not written ({e.InnerException?.GetType().Name}); no op sent");
                ops = [];
            }
            answer = new SyncAnswer(ops, store.LoadSnapshotSha(), acked, store.LoadCatalog()?.Sha256);
        }
        // outside the write gate: a request runs tailscale; applied before the answer is written, so one round shows it
        return Duet is { } link ? answer with { Duet = link.Answer(round.DuetRequest, round.DuetUrlSha256) } : answer;
    }

    /// <summary>The snapshot (or only its status, onto the snapshot with the same digest), the days and the catalog.</summary>
    private void SaveRoundData(SyncRound round)
    {
        if (round.Backup != null) store.SaveSnapshot(round.Backup.ToJsonString(), round.BackupSha256);
        else if (round.Status != null && store.LoadSnapshotSha() == round.BackupSha256 && store.LoadSnapshot() is { } snap)
        {
            var data = JsonNode.Parse(snap.Json)!.AsObject();
            data["status"] = round.Status.DeepClone();
            store.SaveSnapshot(data.ToJsonString(), round.BackupSha256);
        }
        store.SaveDays(round.Days);
        if (round.Catalog != null) store.SaveCatalog(round.Catalog.ToJsonString(), round.CatalogSha256!);
    }

    /// <summary>Takes the answered requests out of <paramref name="queue"/> and records their outcomes; returns the ids
    /// of every result the round carried, answered before or not.</summary>
    private List<string> TakeResults(IReadOnlyList<WriteResult> results, List<WriteRequest> queue)
    {
        var acked = new List<string>();
        foreach (var result in results)
        {
            acked.Add(result.RequestId);
            var i = queue.FindIndex(q => q.RequestId == result.RequestId);
            if (i < 0) continue;                       // already answered (over USB or in an earlier round)
            RecordOutcome(queue[i], result);
            store.AddPendingResult(result);
            store.Log($"{queue[i].Op} {queue[i].Table} {result.RowId} {result.RequestId} {result.Result} (tailnet)");
            queue.RemoveAt(i);
        }
        return acked;
    }

    /// <summary>The day's full backup before its first write, and the weekly one, from the round's snapshot
    /// (claude-bridge.md section 7, "Günün tam yedeği"): the phone is not read here.</summary>
    private void FullBackupFromSnapshot(bool writesFollow)
    {
        var last = backups.LastFullBackupDay();
        var due = (writesFollow && last != Today) || last == null || Today.DayNumber - last.Value.DayNumber >= cfg.FullBackupMaxAgeDays;
        if (!due) return;
        var snap = store.LoadSnapshot() ?? throw new BackupFailedException(new IOException("no snapshot yet"));
        SaveFullBackup(snap.Json);
    }

    /// <summary>
    /// An edit while the phone is not on USB (claude-bridge.md section 7): the row and its children from the snapshot
    /// become the operation backup and the request's <c>expectedBefore</c>. A row missing from the snapshot or with
    /// another updatedAt refuses the request. A backup the USB path already saved for this request is used as it is.
    /// </summary>
    private WriteResult? PrepareOffline(ref WriteRequest r)
    {
        if (r.Op == "restore")
        {
            SaveBackup(new OpBackup(r.RequestId, r.Op, r.Table, r.RowId, null, null, clock.GetUtcNow()));
            return null;
        }
        if (r.Op is not ("update" or "delete")) return null;
        var saved = backups.FindOpBackup(r.RequestId);
        if (saved?.Before == null)
        {
            var row = SnapshotRow(r.Table, r.RowId!.Value);
            if (row == null || row.Value.Row["updatedAt"]?.GetValue<long>() != r.ExpectedUpdatedAt)
                return new WriteResult(r.RequestId, "rejected", r.RowId, "kopya eski; eşitlemeden sonra yeniden oku");
            SaveBackup(new OpBackup(r.RequestId, r.Op, r.Table, r.RowId, row.Value.Row, row.Value.Children, clock.GetUtcNow()));
            saved = backups.FindOpBackup(r.RequestId);
        }
        r = r with { ExpectedBefore = new JsonObject { ["row"] = saved!.Before!.DeepClone(), ["children"] = saved.Children?.DeepClone() ?? new JsonObject() } };
        return null;
    }

    /// <summary>A row of the snapshot with its children in the provider's <c>row</c> shape: a session's meal items in the
    /// row path's order (<c>MealItemDao.forSession</c>: by position; the backup lists them by id).</summary>
    private (JsonObject Row, JsonObject Children)? SnapshotRow(string table, long id)
    {
        if (store.LoadSnapshot() is not { } snap) return null;
        var tables = JsonNode.Parse(snap.Json)!["tables"] as JsonObject;
        var row = (tables?[table] as JsonArray)?.OfType<JsonObject>().FirstOrDefault(x => x["id"]?.GetValue<long>() == id);
        if (row == null) return null;
        var children = new JsonObject();
        if (table == "sessions")
            children["meal_items"] = new JsonArray((tables?["meal_items"] as JsonArray ?? []).OfType<JsonObject>()
                .Where(m => m["sessionId"]?.GetValue<long>() == id)
                .OrderBy(m => m["position"]?.GetValue<long>()).ThenBy(m => m["id"]?.GetValue<long>())
                .Select(m => (JsonNode)m.DeepClone()).ToArray());
        return ((JsonObject)row.DeepClone(), children);
    }

    /// <summary>The phone's answer beside the request's backup, however it came: an insert's backup gets its new row id
    /// (for undo), and an applied undo marks the operation it undid.</summary>
    private void RecordOutcome(WriteRequest r, WriteResult result)
    {
        try
        {
            if (r.Op == "insert") backups.SaveOpBackup(new OpBackup(r.RequestId, r.Op, r.Table, result.RowId, null, null, clock.GetUtcNow()));
            backups.SetOutcome(r.RequestId, result.Result);
            if (result.Result == "applied" && backups.FindOpBackup(r.RequestId)?.Undoes is { } undone) backups.SetUndone(undone, r.RequestId);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { store.Log($"{r.Op} {r.RequestId}: outcome not recorded ({e.GetType().Name})"); }
    }

    /// <summary>A row's updatedAt from the phone on USB, otherwise from the snapshot.</summary>
    private long CurrentUpdatedAt(string table, long rowId)
    {
        if (phone.IsConnected())
        {
            try
            {
                return (JsonNode.Parse(phone.Phone.Read(ProviderContract.Row(table, rowId)))!["row"] ?? throw new RowGoneException())["updatedAt"]!.GetValue<long>();
            }
            catch (PhoneUnavailableException) { }
        }
        return SnapshotRow(table, rowId)?.Row["updatedAt"]?.GetValue<long>() ?? throw new RowGoneException();
    }

    private sealed class RowGoneException() : Exception("the row is not there");

    /// <summary>The food catalog: live from the phone on USB, otherwise the last round's (claude-bridge.md section 4,
    /// find_foods), with the time it came.</summary>
    public JsonNode ReadCatalog() =>
        Read(ProviderContract.Foods, s => s["foods"], () => store.LoadCatalog() is { } c
            ? new JsonObject { ["from"] = "sync", ["computedAt"] = c.SavedAt.ToString("O"), ["data"] = JsonNode.Parse(c.Json) }
            : null);

    /// <summary>get_day: live from the phone on USB; otherwise the last round's day answer with the time it came, and
    /// for an older day the snapshot's records (claude-bridge.md section 7, "Hesaplanan okumalar").</summary>
    public JsonNode ReadDay(long day, Func<JsonNode, JsonNode?> fromSnapshot) =>
        Read(ProviderContract.Day(day), fromSnapshot, () => store.LoadDays() is { } d && d.Days.TryGetValue(day, out var answer)
            ? new JsonObject { ["from"] = "sync", ["computedAt"] = d.ReceivedAt.ToString("O"), ["data"] = WithoutHeartRate(answer) }
            : null);

    /// <summary>A kept day answer may still carry <c>heartRate</c> and <c>relations.heart</c>; until the next round
    /// replaces it, both are left out (tracking.md section 1, "Nabız İz'de yoktur").</summary>
    private static JsonObject WithoutHeartRate(JsonObject answer)
    {
        var copy = (JsonObject)answer.DeepClone();
        copy.Remove("heartRate");
        (copy["relations"] as JsonObject)?.Remove("heart");
        return copy;
    }
}
