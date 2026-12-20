using System.Globalization;
using System.IO.Compression;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace IzBridge.Storage;

/// <summary>
/// Backups under <c>backups/</c>: <c>ops-YYYY-MM-DD.zip.dpapi</c> (one entry per operation, named by its request id),
/// <c>full-YYYY-MM-DD.zip.dpapi</c> (the phone's full backup of that day) and the permanent
/// <c>v02-cleanup-YYYY-MM-DD[-HHmmss].zip.dpapi</c>, which retention never touches.
/// </summary>
public sealed partial class DataStore
{
    private const string Extension = ".zip.dpapi";
    private const string FullBackupEntry = "backup.json";
    private const string RestorableNames = "expected full-YYYY-MM-DD or v02-cleanup-YYYY-MM-DD";

    public string BackupsDir => Path.Combine(root, "backups");

    [GeneratedRegex(@"^(ops|full)-(\d{4}-\d{2}-\d{2})\.zip\.dpapi$")]
    private static partial Regex BackupName();

    /// <summary>The v0.2 cleanup's backup (tracking.md section 1): permanent, never touched by retention.</summary>
    [GeneratedRegex(@"^v02-cleanup-\d{4}-\d{2}-\d{2}(-\d{6})?\.zip\.dpapi$")]
    private static partial Regex CleanupName();

    private static string Day(DateOnly d) => d.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture);
    private static DateOnly ParseDay(string s) => DateOnly.ParseExact(s, "yyyy-MM-dd", CultureInfo.InvariantCulture);

    /// <summary>A backup name with its extension, whether or not it was given.</summary>
    private static string WithExtension(string name) => name.EndsWith(Extension, StringComparison.Ordinal) ? name : name + Extension;

    private static byte[] AddEntry(byte[]? zip, string name, string content)
    {
        using var ms = new MemoryStream();
        if (zip != null) ms.Write(zip);
        using (var archive = new ZipArchive(ms, zip == null ? ZipArchiveMode.Create : ZipArchiveMode.Update, leaveOpen: true))
        {
            if (zip != null) archive.GetEntry(name)?.Delete();
            using var w = new StreamWriter(archive.CreateEntry(name, CompressionLevel.Optimal).Open(), new UTF8Encoding(false));
            w.Write(content);
        }
        return ms.ToArray();
    }

    private static string? ReadEntry(byte[] zip, string name)
    {
        using var archive = new ZipArchive(new MemoryStream(zip), ZipArchiveMode.Read);
        var e = archive.GetEntry(name);
        if (e == null) return null;
        using var r = new StreamReader(e.Open(), Encoding.UTF8);
        return r.ReadToEnd();
    }

    private static string OpEntry(string requestId) => requestId + ".json";

    // ------------------------------------------------------------------ operation backups

    public void SaveOpBackup(OpBackup backup)
    {
        lock (_gate)
        {
            if (FindWithFile(backup.RequestId).Backup != null) return;
            var path = Path.Combine(BackupsDir, $"ops-{Day(Today)}{Extension}");
            WriteProtected(path, AddEntry(ReadProtected(path), OpEntry(backup.RequestId), JsonSerializer.Serialize(backup, Json)));
        }
    }

    public OpBackup? FindOpBackup(string requestId)
    {
        lock (_gate) return FindWithFile(requestId).Backup;
    }

    public void SetOutcome(string requestId, string outcome) => Amend(requestId, b => b with { Outcome = outcome });
    public void SetUndone(string requestId, string undoRequestId) => Amend(requestId, b => b with { UndoneBy = undoRequestId });
    public void SetUndoes(string undoRequestId, string requestId) => Amend(undoRequestId, b => b with { Undoes = requestId });

    private void Amend(string requestId, Func<OpBackup, OpBackup> change)
    {
        lock (_gate)
        {
            var (file, backup) = FindWithFile(requestId);
            if (backup == null) return;
            WriteProtected(file!, AddEntry(ReadProtected(file!), OpEntry(requestId), JsonSerializer.Serialize(change(backup), Json)));
        }
    }

    /// <summary>Searches the newest day first. Callers hold the gate.</summary>
    private (string? File, OpBackup? Backup) FindWithFile(string requestId)
    {
        if (!Directory.Exists(BackupsDir)) return (null, null);
        foreach (var f in Directory.GetFiles(BackupsDir, $"ops-*{Extension}").OrderDescending())
        {
            var text = ReadEntry(ReadProtected(f)!, OpEntry(requestId));
            if (text != null) return (f, JsonSerializer.Deserialize<OpBackup>(text, Json));
        }
        return (null, null);
    }

    // ------------------------------------------------------------------ full backups

    public void SaveFullBackup(string backupJson)
    {
        var path = Path.Combine(BackupsDir, $"full-{Day(Today)}{Extension}");
        lock (_gate) WriteProtected(path, AddEntry(null, FullBackupEntry, backupJson));
    }

    public DateOnly? LastFullBackupDay()
    {
        if (!Directory.Exists(BackupsDir)) return null;
        var days = Directory.GetFiles(BackupsDir, $"full-*{Extension}")
            .Select(f => BackupName().Match(Path.GetFileName(f))).Where(m => m.Success)
            .Select(m => ParseDay(m.Groups[2].Value)).ToList();
        return days.Count == 0 ? null : days.Max();
    }

    /// <summary>
    /// A backup for <c>IzBridge.exe restore</c>: a daily full backup (<c>full-YYYY-MM-DD</c>) or the v0.2 cleanup's
    /// (<c>v02-cleanup-YYYY-MM-DD</c>, a second one that day with its time), decrypted; null when the file is not there.
    /// </summary>
    public string? LoadRestorableBackup(string name)
    {
        var file = Path.GetFileName(WithExtension(name));
        if (file != name && file != name + Extension) throw new ArgumentException(RestorableNames);
        if (CleanupName().IsMatch(file)) return LoadCleanupBackup(file);
        var m = BackupName().Match(file);
        if (m.Success && m.Groups[1].Value == "full") return LoadFullBackup(file);
        throw new ArgumentException(RestorableNames);
    }

    /// <summary>The full backup of one day, decrypted (for <c>IzBridge.exe restore</c>).</summary>
    public string? LoadFullBackup(string name)
    {
        var m = BackupName().Match(WithExtension(name));
        if (!m.Success || m.Groups[1].Value != "full") throw new ArgumentException("expected full-YYYY-MM-DD");
        lock (_gate)
        {
            var data = ReadProtected(Path.Combine(BackupsDir, m.Value));
            return data == null ? null : ReadEntry(data, FullBackupEntry);
        }
    }

    /// <summary>
    /// Writes the v0.2 cleanup's full backup as <c>backups/v02-cleanup-YYYY-MM-DD.zip.dpapi</c> (a second one that day
    /// gets the time too, so none is overwritten) and returns its path. Retention never deletes it.
    /// </summary>
    public string SaveCleanupBackup(string backupJson)
    {
        lock (_gate)
        {
            var path = Path.Combine(BackupsDir, $"v02-cleanup-{Day(Today)}{Extension}");
            if (File.Exists(path)) path = Path.Combine(BackupsDir, $"v02-cleanup-{Day(Today)}-{clock.GetLocalNow():HHmmss}{Extension}");
            WriteProtected(path, AddEntry(null, FullBackupEntry, backupJson));
            return path;
        }
    }

    /// <summary>
    /// A cleanup backup read back from disk: decrypted, unzipped, its JSON returned. Throws when the file does not open
    /// (the cleanup stops then); null when there is no such file.
    /// </summary>
    public string? LoadCleanupBackup(string name)
    {
        var file = Path.GetFileName(WithExtension(name));
        if (!CleanupName().IsMatch(file)) throw new ArgumentException("expected v02-cleanup-YYYY-MM-DD");
        lock (_gate)
        {
            var data = ReadProtected(Path.Combine(BackupsDir, file));
            if (data == null) return null;
            return ReadEntry(data, FullBackupEntry) ?? throw new InvalidDataException("backup.json is missing in the zip");
        }
    }

    /// <summary>Deletes operation backups older than <paramref name="opsKeepDays"/> and all but the newest
    /// <paramref name="fullKeepCount"/> full backups; touches only <c>ops-*.zip.dpapi</c> and <c>full-*.zip.dpapi</c> in <see cref="BackupsDir"/>.</summary>
    public IReadOnlyList<string> ApplyRetention(int opsKeepDays, int fullKeepCount)
    {
        if (!Directory.Exists(BackupsDir)) return [];
        var dir = Path.GetFullPath(BackupsDir) + Path.DirectorySeparatorChar;
        var files = Directory.GetFiles(BackupsDir)
            .Select(f => (Path: Path.GetFullPath(f), M: BackupName().Match(Path.GetFileName(f))))
            .Where(x => x.M.Success && x.Path.StartsWith(dir, StringComparison.OrdinalIgnoreCase))
            .Select(x => (x.Path, Kind: x.M.Groups[1].Value, Day: ParseDay(x.M.Groups[2].Value)))
            .ToList();
        var cutoff = Today.AddDays(-opsKeepDays);
        var doomed = files.Where(f => f.Kind == "ops" && f.Day < cutoff).Select(f => f.Path)
            .Concat(files.Where(f => f.Kind == "full").OrderByDescending(f => f.Day).Skip(fullKeepCount).Select(f => f.Path))
            .ToList();
        lock (_gate) foreach (var f in doomed) File.Delete(f);
        return doomed;
    }

    /// <summary>Writes every backup, decrypted, into one plain zip (the user's own copy).</summary>
    public void ExportBackups(string zipPath)
    {
        lock (_gate)
        {
            using var archive = ZipFile.Open(zipPath, ZipArchiveMode.Create);
            if (!Directory.Exists(BackupsDir)) return;
            foreach (var f in Directory.GetFiles(BackupsDir).Where(f => BackupName().IsMatch(Path.GetFileName(f)) || CleanupName().IsMatch(Path.GetFileName(f))).Order())
            {
                using var s = archive.CreateEntry(Path.GetFileName(f)[..^".dpapi".Length]).Open();
                s.Write(ReadProtected(f)!);
            }
        }
    }
}
