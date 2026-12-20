using System.Text.Json;
using System.Text.Json.Nodes;
using IzBridge.Phone;
using IzBridge.Storage;

namespace IzBridge.Core;

/// <summary>
/// The write path and the reads (claude-bridge.md section 2):
/// - phone connected: a full backup is taken before the day's first write and when the last is older than
///   <see cref="BridgeConfig.FullBackupMaxAgeDays"/>; an update or delete first reads the row (with its children)
///   from the phone and saves the operation backup; a failed backup stops the write; then the request is applied
///   and the encrypted snapshot is refreshed.
/// - phone not connected: an edit takes its operation backup from the snapshot and carries it as expectedBefore
///   (section 7); the request waits in the encrypted queue and goes to the phone on the next USB connection or tailnet
///   round (<see cref="Sync"/>); an entry leaves the queue only when the phone has answered it.
/// - reads come from the phone when connected, otherwise from the snapshot with its date.
/// </summary>
public sealed partial class Bridge(PhoneClient phone, DataStore store, IBackupStore backups, BridgeConfig cfg, TimeProvider clock)
{
    private readonly Lock _writeGate = new();

    public BridgeConfig Config => cfg;
    public TimeProvider Clock => clock;
    public DataStore Store => store;
    public bool PhoneConnected => phone.IsConnected();

    public static string NewRequestId() => Guid.NewGuid().ToString("D");

    private sealed class BackupFailedException(Exception inner) : Exception("backup could not be written", inner);

    private DateOnly Today => DateOnly.FromDateTime(clock.GetLocalNow().DateTime);

    /// <summary>Applies now or queues. Never throws for a disconnected phone; a failed backup gives "rejected".</summary>
    public WriteResult Submit(WriteRequest r)
    {
        try
        {
            ProviderContract.CheckRequestId(r.RequestId);
            ProviderContract.CheckTable(r.Table);
            if (!WriteRequest.Ops.Contains(r.Op)) throw new ArgumentException($"unknown op {r.Op}");
            if (r.Op is "update" or "delete" && (r.RowId == null || r.ExpectedUpdatedAt == null))
                throw new ArgumentException("update and delete need the row id and the updatedAt that was read");
        }
        catch (ArgumentException e) { return new WriteResult(r.RequestId, "rejected", r.RowId, e.Message); }

        lock (_writeGate)
        {
            try
            {
                if (phone.IsConnected())
                {
                    try { return ApplyOnline(r); }
                    catch (PhoneUnavailableException) { }
                }
                if (PrepareOffline(ref r) is { } refused)
                {
                    store.Log($"{r.Op} {r.Table} {r.RowId} {r.RequestId} rejected: not in the snapshot as read");
                    return refused;
                }
            }
            catch (BackupFailedException e)
            {
                store.Log($"{r.Op} {r.Table} {r.RowId} {r.RequestId} rejected: {e.InnerException?.GetType().Name}");
                return new WriteResult(r.RequestId, "rejected", r.RowId, "işlem yedeği yazılamadı; yazma yapılmadı");
            }
            var queue = store.LoadQueue().ToList();
            queue.Add(r);
            store.SaveQueue(queue);
            store.Log($"{r.Op} {r.Table} {r.RowId} {r.RequestId} queued");
            return new WriteResult(r.RequestId, "queued", r.RowId, "telefon bağlı değil; bağlanınca aktarılacak");
        }
    }

    /// <summary>Applies queued requests in order; stops at the first one the phone could not answer. Returns the number applied.</summary>
    public int DrainQueue()
    {
        lock (_writeGate)
        {
            var queue = store.LoadQueue().ToList();
            var applied = 0;
            while (queue.Count > 0 && phone.IsConnected())
            {
                try { store.AddPendingResult(ApplyOnline(queue[0])); }
                catch (PhoneUnavailableException) { break; }
                catch (BackupFailedException) { break; }
                queue.RemoveAt(0);
                store.SaveQueue(queue);
                applied++;
            }
            return applied;
        }
    }

    private WriteResult ApplyOnline(WriteRequest r)
    {
        EnsureFullBackup();
        var now = clock.GetUtcNow();
        if (r.Op is "update" or "delete")
        {
            var node = JsonNode.Parse(phone.Phone.Read(ProviderContract.Row(r.Table, r.RowId!.Value)))!;
            SaveBackup(new OpBackup(r.RequestId, r.Op, r.Table, r.RowId, node["row"]?.DeepClone() as JsonObject, node["children"]?.DeepClone() as JsonObject, now));
        }
        else if (r.Op == "restore")
        {
            SaveBackup(new OpBackup(r.RequestId, r.Op, r.Table, r.RowId, null, null, now));
        }
        var result = phone.Apply(r);
        RecordOutcome(r, result);
        store.Log($"{r.Op} {r.Table} {result.RowId} {r.RequestId} {result.Result}");
        try { RefreshSnapshot(); } catch (PhoneUnavailableException) { }
        return result;
    }

    private void SaveBackup(OpBackup b)
    {
        try { backups.SaveOpBackup(b); }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { throw new BackupFailedException(e); }
    }

    /// <summary>A full backup before the day's first write (claude-bridge.md section 2); then retention.</summary>
    private void EnsureFullBackup()
    {
        if (backups.LastFullBackupDay() != Today) TakeFullBackup();
    }

    /// <summary>On connection: a full backup when the last one is older than <see cref="BridgeConfig.FullBackupMaxAgeDays"/>.</summary>
    public void FullBackupIfOld()
    {
        var last = backups.LastFullBackupDay();
        if (last == null || Today.DayNumber - last.Value.DayNumber >= cfg.FullBackupMaxAgeDays) TakeFullBackup();
    }

    private void TakeFullBackup() => SaveFullBackup(phone.Phone.Read(ProviderContract.Backup));

    /// <summary>Saves a full backup, then applies retention.</summary>
    private void SaveFullBackup(string backupJson)
    {
        try { backups.SaveFullBackup(backupJson); }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { throw new BackupFailedException(e); }
        var deleted = store.ApplyRetention(cfg.OpsKeepDays, cfg.FullKeepCount);
        if (deleted.Count > 0) store.Log($"retention removed {deleted.Count} backup file(s)");
    }

    /// <summary>Undoes one operation from its backup (a delete is restored with its children; an update goes back to the
    /// old values; an insert or restore is deleted). The undo is a new operation with its own backup.</summary>
    public WriteResult Undo(string requestId)
    {
        var undoId = NewRequestId();
        var b = backups.FindOpBackup(requestId);
        if (b == null) return new WriteResult(undoId, "rejected", null, "bu işlemin yedeği yok");
        if (b.Outcome != "applied") return new WriteResult(undoId, "rejected", b.RowId, "bu işlem uygulanmadı; geri alınacak bir şey yok");
        if (b.UndoneBy != null) return new WriteResult(undoId, "rejected", b.RowId, $"bu işlem zaten geri alındı ({b.UndoneBy})");
        var result = UndoFrom(b, undoId);
        if (result.Result == "applied") backups.SetUndone(requestId, undoId);
        // a queued undo marks the operation when its result comes (see RecordOutcome)
        else if (result.Result == "queued")
        {
            try { backups.SetUndoes(undoId, requestId); }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException) { store.Log($"undo {undoId}: link not recorded ({e.GetType().Name})"); }
        }
        return result;
    }

    private WriteResult UndoFrom(OpBackup b, string undoId)
    {
        try
        {
            switch (b.Op)
            {
                case "delete":
                    if (b.Before == null) return new WriteResult(undoId, "rejected", b.RowId, "silinen kayıt yedekte yok");
                    return Submit(new WriteRequest(undoId, "restore", b.Table, b.RowId, null, (JsonObject)b.Before.DeepClone(), b.Children?.DeepClone() as JsonObject));
                case "update":
                {
                    if (b.Before == null) return new WriteResult(undoId, "rejected", b.RowId, "eski hâl yedekte yok");
                    var current = CurrentUpdatedAt(b.Table, b.RowId!.Value);
                    var values = (JsonObject)b.Before.DeepClone();
                    values.Remove("id");
                    values.Remove("updatedAt");
                    return Submit(new WriteRequest(undoId, "update", b.Table, b.RowId, current, values));
                }
                default:
                {
                    if (b.RowId == null) return new WriteResult(undoId, "rejected", null, "eklenen kaydın kimliği yedekte yok");
                    var current = CurrentUpdatedAt(b.Table, b.RowId.Value);
                    return Submit(new WriteRequest(undoId, "delete", b.Table, b.RowId, current, null));
                }
            }
        }
        catch (RowGoneException) { return new WriteResult(undoId, "rejected", b.RowId, "kayıt telefonda da kopyada da yok; eşitlemeden sonra yeniden dene"); }
    }

    /// <summary>A read from the phone, or from the snapshot when the phone is not connected (with "from":"snapshot" and its date).</summary>
    public JsonNode Read(string path, Func<JsonNode, JsonNode?> fromSnapshot) => Read(path, fromSnapshot, null);

    private JsonNode Read(string path, Func<JsonNode, JsonNode?> fromSnapshot, Func<JsonObject?>? fromRound)
    {
        var answer = ReadAnswer(path, fromSnapshot, fromRound);
        var pending = store.TakePendingResults();
        if (pending.Count > 0)
            answer["queuedResults"] = JsonSerializer.SerializeToNode(pending, ProviderContract.Json);
        return answer;
    }

    private JsonObject ReadAnswer(string path, Func<JsonNode, JsonNode?> fromSnapshot, Func<JsonObject?>? fromRound)
    {
        if (phone.IsConnected())
        {
            try { return new JsonObject { ["from"] = "phone", ["data"] = JsonNode.Parse(phone.Phone.Read(path)) }; }
            catch (PhoneUnavailableException) { }
        }
        if (fromRound?.Invoke() is { } computed) return computed;
        var snap = store.LoadSnapshot();
        if (snap == null) return new JsonObject { ["from"] = "none", ["error"] = "telefon bağlı değil ve kopya yok" };
        return new JsonObject
        {
            ["from"] = "snapshot",
            ["snapshotAt"] = snap.Value.SavedAt.ToString("O"),
            ["data"] = fromSnapshot(JsonNode.Parse(snap.Value.Json)!)?.DeepClone(),
        };
    }

    /// <summary>Reads the full backup from the phone into the snapshot.</summary>
    public void RefreshSnapshot() => store.SaveSnapshot(phone.Phone.Read(ProviderContract.Backup));

    public int QueueLength => store.LoadQueue().Count;
}
