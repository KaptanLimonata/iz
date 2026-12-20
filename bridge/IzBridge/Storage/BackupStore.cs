using System.Text.Json.Nodes;

namespace IzBridge.Storage;

/// <summary>Encryption bound to the Windows account (DPAPI, CurrentUser) or a test stand-in.</summary>
public interface IProtector
{
    byte[] Protect(byte[] data);
    byte[] Unprotect(byte[] data);
}

/// <summary>The full state of a row before a bridge operation changed it (claude-bridge.md section 2, operation backup).</summary>
public sealed record OpBackup(
    string RequestId,
    string Op,
    string Table,
    long? RowId,
    JsonObject? Before,
    JsonObject? Children,
    DateTimeOffset At,
    string? Outcome = null,
    string? UndoneBy = null,
    string? Undoes = null);

/// <summary>Operation and full backups. A failed save throws, and the write it guards is not made.</summary>
public interface IBackupStore
{
    /// <summary>Saves the backup of a request once; a later save under the same request id keeps the first one
    /// (a replayed request reads a row it already changed).</summary>
    void SaveOpBackup(OpBackup backup);
    OpBackup? FindOpBackup(string requestId);
    /// <summary>Records the phone's answer (applied, conflict, rejected) beside the backup.</summary>
    void SetOutcome(string requestId, string outcome);
    /// <summary>Records that the operation was undone, by which request.</summary>
    void SetUndone(string requestId, string undoRequestId);
    /// <summary>Records on a queued undo which operation it undoes, so its result can mark that one undone.</summary>
    void SetUndoes(string undoRequestId, string requestId);
    void SaveFullBackup(string backupJson);
    DateOnly? LastFullBackupDay();
}
