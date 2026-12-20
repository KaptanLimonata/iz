using System.Globalization;
using System.Security.Cryptography;
using System.Text.Json.Nodes;
using IzBridge.Phone;
using IzBridge.Storage;

namespace IzBridge.Core;

/// <summary>
/// <c>IzBridge.exe cleanup-v02</c> and <c>restore-trackers</c> (architecture/tracking.md section 1 "v0.2 temizliği").
/// One-off and irreversible; only the user starts it, from this computer. Not among Claude's tools.
/// <list type="number">
/// <item>List: İz's read-only <c>cleanup</c> read (fields, records, counts); the user may leave fields out by number.</item>
/// <item>Full backup: İz's JSON full backup as a permanent <c>backups/v02-cleanup-YYYY-MM-DD.zip.dpapi</c>.</item>
/// <item>Check: the file is read back from disk, decrypted, unzipped and parsed; every field going and every record of
/// it (id, field, day, value or places) must be in it, with the same count per field. Otherwise nothing is deleted.</item>
/// <item>Confirmation: the list again, the backup's path and "geri alınamaz"; the user types the number of fields.</item>
/// <item>Delete: the field ids, the file's SHA-256 and step 1's counts go to İz, which refuses if the counts changed and
/// otherwise deletes in one transaction, logged in bridge_log.</item>
/// <item>Final check: the counts are read again: the fields' records are gone, the protected counts are unchanged.</item>
/// </list>
/// <paramref name="afterBackup"/> is a test seam: it runs right after the backup file is written.
/// </summary>
public sealed class V02Cleanup(PhoneClient phone, DataStore store, TextReader input, TextWriter output, Action<string>? afterBackup = null)
{
    /// <summary>The general field types the v0.2 cleanup covers, beside LOCATION.</summary>
    private static readonly string[] GenericTypes = ["NUMBER", "DURATION", "BOOLEAN", "RATING", "CHOICE"];

    private int Stop(string why)
    {
        output.WriteLine(why);
        output.WriteLine("Temizlik durdu; telefonda hiçbir şey silinmedi.");
        store.Log("v0.2 cleanup stopped: " + why);
        return 1;
    }

    private static string Describe(JsonNode c)
    {
        var created = DateTimeOffset.FromUnixTimeMilliseconds(c["createdAt"]?.GetValue<long>() ?? 0).ToLocalTime().ToString("yyyy-MM-dd", CultureInfo.InvariantCulture);
        var what = c["removesField"]!.GetValue<bool>() ? "alan ve kayıtları silinir" : "hazır alan kalır, yalnız elle konum günleri silinir";
        return $"{c["name"]} ({c["type"]}, oluşturulma {created}): {c["records"]} kayıt; {what}";
    }

    public int Run()
    {
        if (!phone.IsConnected()) return Stop("Telefon bağlı değil.");

        // 1. the list
        var list = JsonNode.Parse(phone.Phone.Read(ProviderContract.Cleanup))!;
        var all = list["candidates"]!.AsArray().Select(n => n!).ToList();
        if (all.Count == 0) { output.WriteLine("Telefonda v0.2 temizliğine girecek alan yok."); return 0; }
        var chosen = ChooseFields(all, out var exit);
        if (chosen == null) return exit;
        var chosenIds = chosen.Select(c => c["id"]!.GetValue<long>()).ToHashSet();

        // 2. the permanent full backup
        var path = store.SaveCleanupBackup(phone.Phone.Read(ProviderContract.Backup));
        output.WriteLine($"Tam yedek: {path}");
        store.Log($"v0.2 cleanup backup {Path.GetFileName(path)}");
        afterBackup?.Invoke(path);

        // 3. the backup read back from disk and checked record by record
        string? why;
        try { why = Check(store.LoadCleanupBackup(Path.GetFileName(path)), list, chosen, chosenIds); }
        catch (Exception e) { why = $"yedek açılamadı ({e.GetType().Name})"; }
        if (why != null) return Stop($"Yedek doğrulanamadı: {why}.");
        var records = chosen.Sum(c => c["records"]!.GetValue<int>());
        output.WriteLine($"Yedek diskten açıldı ve doğrulandı: silinecek {records} kaydın hepsi içinde.");

        // 4. the typed confirmation
        if (!Confirmed(chosen, path)) return Stop("Onay tutmadı; vazgeçildi, hiçbir şey silinmedi.");

        // 5. İz's guarded delete
        if (!Delete(list, chosenIds, path)) return 1;

        // 6. the final check
        return FinalCheck(list, chosen);
    }

    /// <summary>Lists the fields and takes the numbers the user leaves out. Null (with <paramref name="exit"/>) when
    /// an answer is invalid or nothing is left to delete.</summary>
    private List<JsonNode>? ChooseFields(List<JsonNode> all, out int exit)
    {
        output.WriteLine("v0.2 temizliği: silinecek alanlar");
        for (var i = 0; i < all.Count; i++) output.WriteLine($"  {i + 1}. {Describe(all[i])}");
        output.Write("Listeden çıkarmak istediğin alanların numaraları (boşlukla ayır; hiçbiri için Enter): ");
        var leaveOut = new HashSet<int>();
        foreach (var part in (input.ReadLine() ?? "").Split(' ', StringSplitOptions.RemoveEmptyEntries))
        {
            if (!int.TryParse(part, out var n) || n < 1 || n > all.Count) { exit = Stop($"Geçersiz numara: {part}. Hiçbir şey silinmedi."); return null; }
            leaveOut.Add(n);
        }
        var chosen = all.Where((_, i) => !leaveOut.Contains(i + 1)).ToList();
        exit = 0;
        if (chosen.Count > 0) return chosen;
        output.WriteLine("Silinecek alan kalmadı; hiçbir şey silinmedi.");
        return null;
    }

    /// <summary>Shows what goes and the backup, says it cannot be undone, and wants the number of fields typed.</summary>
    private bool Confirmed(List<JsonNode> chosen, string path)
    {
        output.WriteLine("Silinecekler:");
        foreach (var c in chosen) output.WriteLine($"  - {Describe(c)}");
        output.WriteLine($"Yedek: {path}");
        output.WriteLine("Bu işlem GERİ ALINAMAZ (kayıtlar yalnız bu yedekten restore-trackers ile geri getirilebilir).");
        output.Write($"Onaylıyorsan silinecek alan sayısını yaz ({chosen.Count}): ");
        return (input.ReadLine() ?? "").Trim() == chosen.Count.ToString(CultureInfo.InvariantCulture);
    }

    /// <summary>Sends the field ids, the backup file's SHA-256 and the list's counts; true when İz applied the delete.</summary>
    private bool Delete(JsonNode list, HashSet<long> chosenIds, string path)
    {
        var sha = Convert.ToHexStringLower(SHA256.HashData(File.ReadAllBytes(path)));
        var requestId = Bridge.NewRequestId();
        phone.Phone.Write(ProviderContract.CleanupDelete, new JsonObject
        {
            ["requestId"] = requestId,
            ["trackerIds"] = new JsonArray(chosenIds.Order().Select(i => (JsonNode)i).ToArray()),
            ["backupSha256"] = sha,
            ["counts"] = list["counts"]!.DeepClone(),
        }.ToJsonString());
        var result = JsonNode.Parse(phone.Phone.Read(ProviderContract.Result(requestId)))!;
        if (result["result"]?.GetValue<string>() != "applied")
        {
            output.WriteLine($"İz reddetti: {result["message"]}");
            output.WriteLine("Telefonda hiçbir şey silinmedi. Yedek duruyor; temizliği baştan başlatabilirsin.");
            store.Log($"v0.2 cleanup refused by Iz: {result["message"]}");
            return false;
        }
        store.Log($"v0.2 cleanup applied {requestId} sha256={sha}");
        return true;
    }

    /// <summary>Reads the counts again: every chosen field's records are gone (a removed field is gone too) and the
    /// protected counts are unchanged.</summary>
    private int FinalCheck(JsonNode list, List<JsonNode> chosen)
    {
        var after = JsonNode.Parse(phone.Phone.Read(ProviderContract.Cleanup))!;
        var ok = true;
        void Report(string line)
        {
            output.WriteLine("  " + line);
            store.Log("v0.2 cleanup final: " + line);
        }
        foreach (var c in chosen)
        {
            var now = after["candidates"]!.AsArray().FirstOrDefault(n => n!["id"]!.GetValue<long>() == c["id"]!.GetValue<long>());
            var left = now?["records"]?.GetValue<int>() ?? 0;
            var line = now == null ? $"{c["name"]}: alan silindi, {c["records"]} kayıt silindi" : $"{c["name"]}: {left} kayıt kaldı";
            if (left != 0 || (now != null && c["removesField"]!.GetValue<bool>())) { ok = false; line += " (BEKLENMEYEN)"; }
            Report(line);
        }
        foreach (var (key, before) in list["protected"]!.AsObject())
        {
            var now = after["protected"]?[key];
            var same = JsonNode.DeepEquals(before, now);
            if (!same) ok = false;
            Report($"{key}: {before} → {now}{(same ? "" : " (DEĞİŞTİ)")}");
        }
        output.WriteLine(ok ? "son kontrol: tamam" : "son kontrol: UYARI, yukarıdaki satırlara bak");
        store.Log("v0.2 cleanup final check " + (ok ? "ok" : "WARNING"));
        return ok ? 0 : 1;
    }

    /// <summary>Null when every chosen field and every record of it is in the backup with the same count; else why not.</summary>
    private static string? Check(string? backupJson, JsonNode list, List<JsonNode> chosen, HashSet<long> chosenIds)
    {
        if (backupJson == null) return "dosya yok";
        var backup = JsonNode.Parse(backupJson)!;
        var trackers = backup["trackers"]!.AsArray().Select(n => n!["id"]!.GetValue<long>()).ToHashSet();
        foreach (var c in chosen)
        {
            var id = c["id"]!.GetValue<long>();
            if (!trackers.Contains(id)) return $"{c["name"]} alanı yedekte yok";
            var inBackup = new[] { "day_entries", "location_days" }.Sum(t => backup["tables"]?[t]?.AsArray().Count(r => r!["trackerId"]!.GetValue<long>() == id) ?? 0);
            if (inBackup != c["records"]!.GetValue<int>()) return $"{c["name"]}: telefonda {c["records"]}, yedekte {inBackup} kayıt";
        }
        foreach (var (table, key) in new[] { ("day_entries", "value"), ("location_days", "places") })
        {
            var rows = backup["tables"]?[table]?.AsArray().Select(r => r!).ToDictionary(r => r["id"]!.GetValue<long>()) ?? [];
            foreach (var r in list["records"]![table]!.AsArray().Select(n => n!).Where(r => chosenIds.Contains(r["trackerId"]!.GetValue<long>())))
            {
                var id = r["id"]!.GetValue<long>();
                if (!rows.TryGetValue(id, out var b)
                    || !JsonNode.DeepEquals(b["trackerId"], r["trackerId"]) || !JsonNode.DeepEquals(b["epochDay"], r["epochDay"])
                    || !JsonNode.DeepEquals(b[key], r[key]) || (table == "day_entries" && !JsonNode.DeepEquals(b["text"], r["text"])))
                    return $"{table} kaydı {id} yedekte yok ya da farklı";
            }
        }
        return null;
    }

    /// <summary>
    /// Brings fields of a cleanup backup back to the phone with their records; nothing else is touched. With no
    /// names, every field the cleanup removes or empties comes back. An existing field and an existing day are skipped.
    /// </summary>
    public int RestoreTrackers(string name, IReadOnlyList<string> names)
    {
        string? json;
        try { json = store.LoadCleanupBackup(name); }
        catch (Exception e) { output.WriteLine($"{name} açılamadı ({e.GetType().Name})"); return 1; }
        if (json == null) { output.WriteLine($"{name} bulunamadı"); return 1; }
        var backup = JsonNode.Parse(json)!;
        var fields = backup["trackers"]!.AsArray().Select(n => n!).Where(t =>
            t["type"]!.GetValue<string>() == "LOCATION" || (t["builtinKey"] == null && GenericTypes.Contains(t["type"]!.GetValue<string>()))).ToList();
        if (names.Count > 0)
        {
            var missing = names.Where(n => fields.All(f => f["name"]!.GetValue<string>() != n)).ToList();
            if (missing.Count > 0) { output.WriteLine($"Yedekte böyle bir v0.2 alanı yok: {string.Join(", ", missing)}"); return 1; }
            fields = fields.Where(f => names.Contains(f["name"]!.GetValue<string>())).ToList();
        }
        var ids = fields.Select(f => f["id"]!.GetValue<long>()).ToHashSet();
        JsonArray Rows(string table) => new((backup["tables"]?[table]?.AsArray() ?? []).Where(r => ids.Contains(r!["trackerId"]!.GetValue<long>())).Select(r => r!.DeepClone()).ToArray());
        if (!phone.IsConnected()) { output.WriteLine("Telefon bağlı değil."); return 1; }
        var requestId = Bridge.NewRequestId();
        phone.Phone.Write(ProviderContract.RestoreTrackers, new JsonObject
        {
            ["requestId"] = requestId,
            ["trackers"] = new JsonArray(fields.Select(f => f.DeepClone()).ToArray()),
            ["day_entries"] = Rows("day_entries"),
            ["location_days"] = Rows("location_days"),
        }.ToJsonString());
        var result = JsonNode.Parse(phone.Phone.Read(ProviderContract.Result(requestId)))!;
        var applied = result["result"]?.GetValue<string>() == "applied";
        output.WriteLine(applied ? $"geri yüklendi: {string.Join(", ", fields.Select(f => f["name"]))} ({result["message"]})" : $"İz reddetti: {result["message"]}");
        store.Log($"restore-trackers {name}: {result["result"]} {result["message"]}");
        return applied ? 0 : 1;
    }
}
