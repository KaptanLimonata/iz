using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.Json.Serialization;

namespace IzBridge.Phone;

/// <summary>
/// The bridge's contract with İz's content provider (architecture/claude-bridge.md section 1); the fake phone of the
/// tests follows it.
///
/// Reads: <c>adb -s SERIAL shell content read --uri 'content://io.github.kaptanlimonata.iz.bridge/PATH'</c>, UTF-8 JSON on stdout.
/// Writes: <c>adb -s SERIAL shell content write --uri 'content://io.github.kaptanlimonata.iz.bridge/PATH'</c>, UTF-8 JSON on stdin.
/// Paths carry only numbers, table names and request ids the server generates; nothing Claude wrote.
///
/// Read paths:
/// <list type="bullet">
/// <item><c>trackers</c> → <c>{"trackers":[{"id","name","type","builtinKey","unit"}]}</c></item>
/// <item><c>records?tracker=ID&amp;from=EPOCHDAY&amp;to=EPOCHDAY</c> → <c>{"records":[{"table","id",...,"addedBy","updatedAt"}]}</c></item>
/// <item><c>day?day=EPOCHDAY</c> → İz's day summary (sleep, mood rhythm, sessions, meal items and kcal, water, weight, screen, steps)</item>
/// <item><c>profile</c> → <c>{"birthDate","heightCm","updatedAt"}</c></item>
/// <item><c>status?day=EPOCHDAY</c> → İz's <c>StatusRules</c> result (status.md section 7; never recomputed here)</item>
/// <item><c>foods</c> → the merged catalog: foods.json foods with the user's user_foods applied, and the catalog version</item>
/// <item><c>row?table=TABLE&amp;id=ID</c> → <c>{"row":{...},"children":{"meal_items":[...]}}</c> (the whole row, for the operation backup)</item>
/// <item><c>backup</c> → the JSON full backup (version 3) with ids and updatedAt on every record and a <c>status</c> part</item>
/// <item><c>result?request=UUID</c> → the <see cref="WriteResult"/> stored in <c>bridge_log</c> for that request</item>
/// <item><c>cleanup</c> → the v0.2 set: <c>candidates</c>, <c>counts</c>, <c>records</c>, <c>protected</c> (only <c>IzBridge.exe cleanup-v02</c>)</item>
/// </list>
/// Write paths: <c>apply</c> (one <see cref="WriteRequest"/>), <c>restore</c> (a full backup; only <c>IzBridge.exe restore</c>),
/// <c>cleanup</c> (<c>requestId</c>, <c>trackerIds</c>, <c>backupSha256</c>, the <c>counts</c> of the read; only <c>cleanup-v02</c>),
/// <c>restore-trackers</c> (<c>requestId</c>, <c>trackers</c>, <c>day_entries</c>, <c>location_days</c>; only <c>IzBridge.exe restore-trackers</c>).
/// A request id already in <c>bridge_log</c> is not applied again; <c>result</c> returns the first outcome.
/// </summary>
public static class ProviderContract
{
    public const string Authority = "io.github.kaptanlimonata.iz.bridge";

    public static string Trackers => "trackers";
    public static string Records(long tracker, long fromDay, long toDay) => $"records?tracker={tracker}&from={fromDay}&to={toDay}";
    public static string Day(long day) => $"day?day={day}";
    public static string Profile => "profile";
    public static string Status(long day) => $"status?day={day}";
    public static string Foods => "foods";
    public static string Row(string table, long id) => $"row?table={CheckTable(table)}&id={id}";
    public static string Backup => "backup";
    public static string Result(string requestId) => $"result?request={CheckRequestId(requestId)}";
    public static string Apply => "apply";
    public static string Restore => "restore";
    /// <summary>v0.2 cleanup (tracking.md section 1): read = the set, its counts and records; write = the guarded delete.</summary>
    public static string Cleanup => "cleanup";
    public static string CleanupDelete => "cleanup";
    /// <summary>Fields from a cleanup backup with their records; an existing field and an existing day are skipped.</summary>
    public static string RestoreTrackers => "restore-trackers";
    /// <summary>Tailnet pairing (claude-bridge.md section 7, "Eşleştirme"): write <c>{"host","port","key"}</c> (stdin, never
    /// the command line); read <c>{"paired","host","port","lastSyncAt","lastError"}</c>, İz's state after its trial round.</summary>
    public static string Pair => "pair";

    /// <summary>The tables Claude may write (claude-bridge.md section 4); mood and passive samples are not among them.</summary>
    public static readonly IReadOnlySet<string> WritableTables = new HashSet<string>
    {
        "sessions", "instant_entries", "day_entries", "location_days", "meal_items", "user_foods", "profile", "passive_overrides",
    };

    public static string CheckTable(string table) =>
        WritableTables.Contains(table) ? table : throw new ArgumentException($"table {table} is not writable through the bridge");

    public static string CheckRequestId(string id) =>
        Guid.TryParseExact(id, "D", out _) ? id : throw new ArgumentException("request id must be a UUID");

    public static readonly JsonSerializerOptions Json = new(JsonSerializerDefaults.Web) { WriteIndented = false };
}

/// <summary>One write. <c>Op</c>: insert, update, delete, restore (re-insert a deleted row with its id and children).
/// <c>ExpectedBefore</c>: for an update or delete that goes over the tailnet, the row as the operation backup holds it, in
/// the <c>row</c> path's shape (<c>{"row","children"}</c>); İz applies the write only if its row is still that
/// (claude-bridge.md section 7, "Telefonda denetim"). Left out of the JSON when null: the USB payload never has it.</summary>
public sealed record WriteRequest(
    string RequestId,
    string Op,
    string Table,
    long? RowId,
    long? ExpectedUpdatedAt,
    JsonObject? Values,
    JsonObject? Children = null,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    JsonObject? ExpectedBefore = null)
{
    public static readonly IReadOnlySet<string> Ops = new HashSet<string> { "insert", "update", "delete", "restore" };
}

/// <summary><c>Result</c>: applied, conflict (the row's updatedAt differs), rejected (İz's validation), queued (bridge only).</summary>
public sealed record WriteResult(string RequestId, string Result, long? RowId, string? Message);

public sealed class PhoneUnavailableException(string message, Exception? inner = null) : Exception(message, inner);
