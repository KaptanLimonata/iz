using System.Globalization;
using System.IO.Compression;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using IzBridge.Phone;

namespace IzBridge.Storage;

/// <summary>
/// The bridge's files under one root (by default <c>%LOCALAPPDATA%\IzBridge</c>; tests use their own folder):
/// <c>snapshot.bin</c> (the phone's full backup, gzip, encrypted), <c>catalog.json.dpapi</c> and <c>days.json.dpapi</c>
/// (the last tailnet round's food catalog and day answers), <c>queue.jsonl.dpapi</c> (waiting writes),
/// <c>results.jsonl.dpapi</c> (answers to queued writes Claude has not read yet), the backups under <c>backups/</c>,
/// <c>token-NAME</c> (entry tokens), the marks, <c>log.txt</c> and <c>access.log</c> (no record content). Every
/// encrypted file is replaced atomically (written beside, then moved over).
/// </summary>
public sealed partial class DataStore(string root, IProtector protector, TimeProvider clock) : IBackupStore
{
    private static readonly JsonSerializerOptions Json = ProviderContract.Json;
    private readonly Lock _gate = new();

    public string Root => root;
    private string SnapshotPath => Path.Combine(root, "snapshot.bin");
    private string CatalogPath => Path.Combine(root, "catalog.json.dpapi");
    private string DaysPath => Path.Combine(root, "days.json.dpapi");
    private string QueuePath => Path.Combine(root, "queue.jsonl.dpapi");
    private string ResultsPath => Path.Combine(root, "results.jsonl.dpapi");

    private DateOnly Today => DateOnly.FromDateTime(clock.GetLocalNow().DateTime);
    private long NowMs => clock.GetUtcNow().ToUnixTimeMilliseconds();

    private void WriteProtected(string path, byte[] plain)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        var tmp = path + ".tmp";
        File.WriteAllBytes(tmp, protector.Protect(plain));
        File.Move(tmp, path, overwrite: true);
    }

    private byte[]? ReadProtected(string path) => File.Exists(path) ? protector.Unprotect(File.ReadAllBytes(path)) : null;

    /// <summary>A JSON object, gzipped and encrypted.</summary>
    private void WriteEnvelope(string path, JsonObject envelope)
    {
        using var ms = new MemoryStream();
        using (var gz = new GZipStream(ms, CompressionLevel.Optimal)) gz.Write(Encoding.UTF8.GetBytes(envelope.ToJsonString()));
        var data = ms.ToArray();
        lock (_gate) WriteProtected(path, data);
    }

    private JsonNode? ReadEnvelope(string path)
    {
        byte[]? data;
        lock (_gate) data = ReadProtected(path);
        if (data == null) return null;
        using var gz = new GZipStream(new MemoryStream(data), CompressionMode.Decompress);
        using var r = new StreamReader(gz, Encoding.UTF8);
        return JsonNode.Parse(r.ReadToEnd())!;
    }

    private static DateTimeOffset Ms(JsonNode? node) => DateTimeOffset.FromUnixTimeMilliseconds(node!.GetValue<long>());

    private static List<T> ParseLines<T>(byte[] data) =>
        Encoding.UTF8.GetString(data).Split('\n', StringSplitOptions.RemoveEmptyEntries).Select(l => JsonSerializer.Deserialize<T>(l, Json)!).ToList();

    // ------------------------------------------------------------------ snapshot

    /// <summary>The snapshot and, when it came from a tailnet round, İz's digest of it (<c>backupSha256</c>), in one file.
    /// A snapshot read over USB has no digest: the next round then carries the backup.</summary>
    public void SaveSnapshot(string backupJson, string? sha256 = null) =>
        WriteEnvelope(SnapshotPath, new JsonObject { ["savedAt"] = NowMs, ["backup"] = backupJson, ["sha256"] = sha256 });

    public (string Json, DateTimeOffset SavedAt)? LoadSnapshot() =>
        ReadEnvelope(SnapshotPath) is { } e ? (e["backup"]!.GetValue<string>(), Ms(e["savedAt"])) : null;

    public string? LoadSnapshotSha() => ReadEnvelope(SnapshotPath)?["sha256"]?.GetValue<string>();

    // ------------------------------------------------------------------ the last round's catalog and days

    /// <summary>The provider's <c>foods</c> answer a tailnet round brought, with İz's digest of it.</summary>
    public void SaveCatalog(string foodsJson, string sha256) =>
        WriteEnvelope(CatalogPath, new JsonObject { ["savedAt"] = NowMs, ["sha256"] = sha256, ["foods"] = foodsJson });

    public (string Json, DateTimeOffset SavedAt, string Sha256)? LoadCatalog() =>
        ReadEnvelope(CatalogPath) is { } e ? (e["foods"]!.GetValue<string>(), Ms(e["savedAt"]), e["sha256"]!.GetValue<string>()) : null;

    /// <summary>The <c>day</c> answers of the last tailnet round (claude-bridge.md section 7, "Hesaplanan okumalar"),
    /// keyed by their epoch day; each round replaces the set.</summary>
    public void SaveDays(IReadOnlyList<JsonObject> days)
    {
        var map = new JsonObject();
        foreach (var d in days) map[d["day"]!.GetValue<long>().ToString(CultureInfo.InvariantCulture)] = d.DeepClone();
        WriteEnvelope(DaysPath, new JsonObject { ["receivedAt"] = NowMs, ["days"] = map });
    }

    public (DateTimeOffset ReceivedAt, IReadOnlyDictionary<long, JsonObject> Days)? LoadDays()
    {
        if (ReadEnvelope(DaysPath) is not { } e) return null;
        var days = e["days"]!.AsObject().ToDictionary(p => long.Parse(p.Key, CultureInfo.InvariantCulture), p => p.Value!.AsObject());
        return (Ms(e["receivedAt"]), days);
    }

    // ------------------------------------------------------------------ queue and the results of queued writes

    public IReadOnlyList<WriteRequest> LoadQueue()
    {
        byte[]? data;
        lock (_gate) data = ReadProtected(QueuePath);
        return data == null ? [] : ParseLines<WriteRequest>(data);
    }

    public void SaveQueue(IReadOnlyList<WriteRequest> queue)
    {
        var text = string.Concat(queue.Select(q => JsonSerializer.Serialize(q, Json) + "\n"));
        lock (_gate) WriteProtected(QueuePath, Encoding.UTF8.GetBytes(text));
    }

    /// <summary>Keeps the phone's answer to a queued write until Claude's next read (claude-bridge.md section 2).</summary>
    public void AddPendingResult(WriteResult result)
    {
        lock (_gate)
        {
            var old = ReadProtected(ResultsPath);
            var text = (old == null ? "" : Encoding.UTF8.GetString(old)) + JsonSerializer.Serialize(result, Json) + "\n";
            WriteProtected(ResultsPath, Encoding.UTF8.GetBytes(text));
        }
    }

    public IReadOnlyList<WriteResult> TakePendingResults()
    {
        lock (_gate)
        {
            var data = ReadProtected(ResultsPath);
            if (data == null) return [];
            File.Delete(ResultsPath);
            return ParseLines<WriteResult>(data);
        }
    }
}
