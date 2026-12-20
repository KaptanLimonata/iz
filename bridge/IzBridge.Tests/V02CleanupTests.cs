using System.IO.Compression;
using System.Text.Json.Nodes;
using IzBridge.Core;
using IzBridge.Phone;
using IzBridge.Storage;
using Xunit;

namespace IzBridge.Tests;

/// <summary>
/// IzBridge.exe cleanup-v02 and restore-trackers (architecture/tracking.md section 1 "v0.2 temizliği"):
/// the list, a permanent full backup read back from disk and checked record by record, a typed confirmation, İz's
/// guarded delete and the final check. Nothing is deleted unless every step holds.
/// </summary>
public class V02CleanupTests
{
    private sealed class Setup
    {
        public readonly FakePhone Phone = new();
        public readonly DataStore Store;
        public readonly StringWriter Out = new();
        public Setup()
        {
            Store = new DataStore(TestDirs.New(), new PlainProtector(), new ManualClock(new DateTimeOffset(2026, 12, 18, 12, 0, 0, TimeSpan.Zero)));
            Phone.Trackers.Add(new JsonObject { ["id"] = 10, ["name"] = "Kahve", ["type"] = "NUMBER", ["builtinKey"] = null, ["createdAt"] = 1_700_000_000_000 });
            Phone.Trackers.Add(new JsonObject { ["id"] = 11, ["name"] = "Spor yaptım", ["type"] = "BOOLEAN", ["builtinKey"] = null, ["createdAt"] = 1_700_000_000_000 });
            Phone.Trackers.Add(new JsonObject { ["id"] = 12, ["name"] = "Konum", ["type"] = "LOCATION", ["builtinKey"] = "location", ["createdAt"] = 1_700_000_000_000 });
            for (var d = 0; d < 3; d++) Phone.Seed("day_entries", new JsonObject { ["trackerId"] = 10, ["epochDay"] = 20400 + d, ["value"] = 2.0 + d, ["text"] = "" });
            for (var d = 0; d < 2; d++) Phone.Seed("day_entries", new JsonObject { ["trackerId"] = 11, ["epochDay"] = 20400 + d, ["value"] = 1.0, ["text"] = "" });
            for (var d = 0; d < 2; d++) Phone.Seed("location_days", new JsonObject { ["trackerId"] = 12, ["epochDay"] = 20400 + d, ["places"] = "A" });
            Phone.Seed("sessions", new JsonObject { ["trackerId"] = 1, ["startAt"] = 100, ["endAt"] = 580 });
            Phone.Seed("mood_entries", new JsonObject { ["trackerId"] = 5, ["epochDay"] = 20400, ["slot"] = 10, ["at"] = 700 });
        }
        public int Run(string answers, Action<string>? afterBackup = null) =>
            new V02Cleanup(new PhoneClient(Phone), Store, new StringReader(answers), Out, afterBackup).Run();
        public int DayEntries(long tracker) => Phone.Table("day_entries").Values.Count(r => long.Parse(r["trackerId"]!.ToJsonString()) == tracker);
        public bool Wrote => Phone.Calls.Contains("write cleanup");
    }

    [Fact]
    public void The_whole_run_lists_backs_up_checks_deletes_and_checks_again()
    {
        var s = new Setup();
        Assert.Equal(0, s.Run("\n3\n"));
        var text = s.Out.ToString();
        Assert.Contains("Kahve", text); Assert.Contains("Spor yaptım", text); Assert.Contains("Konum", text);
        var file = Directory.GetFiles(s.Store.BackupsDir, "v02-cleanup-*.zip.dpapi").Single();
        Assert.Contains(file, text);
        Assert.Contains("son kontrol: tamam", text);
        Assert.Equal(0, s.DayEntries(10)); Assert.Equal(0, s.DayEntries(11));
        Assert.Empty(s.Phone.Table("location_days"));
        Assert.DoesNotContain(s.Phone.Trackers, t => t!["name"]!.GetValue<string>() is "Kahve" or "Spor yaptım");
        Assert.Contains(s.Phone.Trackers, t => t!["name"]!.GetValue<string>() == "Konum");
        Assert.Single(s.Phone.Table("sessions")); Assert.Single(s.Phone.Table("mood_entries"));
        // the cleanup backup is permanent: retention never removes it, and backup export includes it
        s.Store.ApplyRetention(7, 3);
        Assert.True(File.Exists(file));
        var zip = Path.Combine(s.Store.Root, "export.zip");
        s.Store.ExportBackups(zip);
        using var archive = ZipFile.OpenRead(zip);
        Assert.Contains(archive.Entries, e => e.Name.StartsWith("v02-cleanup-", StringComparison.Ordinal));
        Assert.Contains("v0.2 cleanup", File.ReadAllText(Path.Combine(s.Store.Root, "log.txt")));
    }

    [Fact]
    public void A_field_can_be_left_out_of_the_list()
    {
        var s = new Setup();
        Assert.Equal(0, s.Run("2\n2\n"));
        Assert.Equal(0, s.DayEntries(10)); Assert.Equal(2, s.DayEntries(11)); Assert.Empty(s.Phone.Table("location_days"));
    }

    [Fact]
    public void A_wrong_confirmation_deletes_nothing()
    {
        var s = new Setup();
        Assert.Equal(1, s.Run("\n2\n"));
        Assert.Equal(1, new Setup().Run("\nevet\n"));
        Assert.False(s.Wrote);
        Assert.Equal(3, s.DayEntries(10));
        Assert.Contains("hiçbir şey silinmedi", s.Out.ToString());
    }

    [Fact]
    public void A_backup_that_does_not_open_deletes_nothing()
    {
        var s = new Setup();
        Assert.Equal(1, s.Run("\n3\n", path => File.WriteAllBytes(path, [1, 2, 3])));
        Assert.False(s.Wrote);
        Assert.Equal(3, s.DayEntries(10));
        Assert.Contains("hiçbir şey silinmedi", s.Out.ToString());
    }

    [Fact]
    public void A_backup_missing_a_record_deletes_nothing()
    {
        var s = new Setup();
        void DropOne(string path)
        {
            // a valid file whose backup lacks one of Kahve's days
            var json = JsonNode.Parse(s.Phone.Read(ProviderContract.Backup))!;
            var rows = json["tables"]!["day_entries"]!.AsArray();
            rows.Remove(rows.First(r => long.Parse(r!["trackerId"]!.ToJsonString()) == 10));
            using var ms = new MemoryStream();
            using (var a = new ZipArchive(ms, ZipArchiveMode.Create, true))
            using (var w = new StreamWriter(a.CreateEntry("backup.json").Open())) w.Write(json.ToJsonString());
            File.WriteAllBytes(path, ms.ToArray());
        }
        Assert.Equal(1, s.Run("\n3\n", DropOne));
        Assert.False(s.Wrote);
        Assert.Equal(3, s.DayEntries(10));
    }

    [Fact]
    public void A_record_added_after_the_list_makes_Iz_refuse()
    {
        var s = new Setup();
        // the late record goes in after step 1 (here: after the backup), before the delete
        var code = s.Run("\n3\n", _ => s.Phone.Seed("day_entries", new JsonObject { ["trackerId"] = 10, ["epochDay"] = 20500, ["value"] = 9.0, ["text"] = "" }));
        Assert.Equal(1, code);
        Assert.True(s.Wrote);
        Assert.Equal(4, s.DayEntries(10));
        Assert.Contains("İz reddetti", s.Out.ToString());
    }

    [Fact]
    public void Restore_trackers_brings_a_field_back_with_its_records()
    {
        var s = new Setup();
        Assert.Equal(0, s.Run("\n3\n"));
        var name = Path.GetFileName(Directory.GetFiles(s.Store.BackupsDir, "v02-cleanup-*.zip.dpapi").Single());
        var restore = new V02Cleanup(new PhoneClient(s.Phone), s.Store, new StringReader(""), s.Out);
        Assert.Equal(0, restore.RestoreTrackers(name, ["Kahve"]));
        var kahve = s.Phone.Trackers.Single(t => t!["name"]!.GetValue<string>() == "Kahve")!;
        Assert.Equal(3, s.DayEntries(long.Parse(kahve["id"]!.ToJsonString())));
        Assert.DoesNotContain(s.Phone.Trackers, t => t!["name"]!.GetValue<string>() == "Spor yaptım");
        Assert.Equal(1, restore.RestoreTrackers(name, ["Yok böyle"]));
    }
}
