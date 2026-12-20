using System.Text.Json.Nodes;
using IzBridge.Phone;
using IzBridge.Storage;

namespace IzBridge.Core;

/// <summary>
/// <c>IzBridge.exe restore NAME</c> (claude-bridge.md section 2, "Tam geri yükleme"; tracking.md section 1, "v0.2
/// temizliği", "Geri yükleme"): NAME is a daily <c>full-YYYY-MM-DD</c> or the cleanup's <c>v02-cleanup-YYYY-MM-DD</c>.
/// Writes it back to the phone through İz's restore path; only the user runs it, after typing EVET; today's data is
/// first kept as an operation backup. Not among Claude's tools.
/// </summary>
public static class FullRestore
{
    public static int Run(PhoneClient phone, DataStore store, string name, TextReader input, TextWriter output, Action? refreshSnapshot = null)
    {
        string? json;
        try { json = store.LoadRestorableBackup(name); }
        catch (ArgumentException e) { output.WriteLine(e.Message); return 1; }
        if (json == null) { output.WriteLine($"{name} bulunamadı"); return 1; }
        output.WriteLine($"Bu işlem İz'deki bütün veriyi {name} hâline döndürür. Önce bugünkü veri ayrı bir yedeğe alınır.");
        output.Write("Onaylıyorsan EVET yaz: ");
        if (input.ReadLine()?.Trim() != "EVET") { output.WriteLine("vazgeçildi; hiçbir şey yazılmadı"); return 1; }
        if (!phone.IsConnected()) { output.WriteLine("telefon bağlı değil"); return 1; }
        var current = phone.Phone.Read(ProviderContract.Backup);
        store.SaveOpBackup(new OpBackup(Bridge.NewRequestId(), "pre-restore", "*", null, JsonNode.Parse(current) as JsonObject, null, DateTimeOffset.UtcNow));
        phone.Phone.Write(ProviderContract.Restore, json);
        store.Log($"restore {name} written");
        refreshSnapshot?.Invoke();
        output.WriteLine("geri yüklendi");
        return 0;
    }
}
