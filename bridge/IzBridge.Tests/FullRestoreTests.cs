using System.Text.Json.Nodes;
using IzBridge.Core;
using IzBridge.Phone;
using IzBridge.Storage;
using Xunit;

namespace IzBridge.Tests;

/// <summary>
/// IzBridge.exe restore (claude-bridge.md section 2; tracking.md section 1 "v0.2 temizliği", "Geri yükleme"): a daily
/// full backup or the v0.2 cleanup's backup goes back to the phone whole, after EVET, with today's data kept first.
/// </summary>
public class FullRestoreTests
{
    private readonly FakePhone _phone = new();
    private readonly DataStore _store = new(TestDirs.New(), new PlainProtector(), new ManualClock(new DateTimeOffset(2026, 12, 18, 12, 0, 0, TimeSpan.Zero)));
    private static string Backup(string marker) => new JsonObject { ["version"] = 3, ["marker"] = marker, ["trackers"] = new JsonArray(), ["tables"] = new JsonObject() }.ToJsonString();
    private int Run(string name, string answer, StringWriter o) => FullRestore.Run(new PhoneClient(_phone), _store, name, new StringReader(answer), o);

    [Fact]
    public void The_cleanup_backup_restores_the_whole_phone_too()
    {
        var path = _store.SaveCleanupBackup(Backup("cleanup"));
        var name = Path.GetFileName(path)[..^".zip.dpapi".Length];
        Assert.Equal("v02-cleanup-2026-12-18", name);
        var o = new StringWriter();
        Assert.Equal(0, Run(name, "EVET\n", o));
        Assert.Equal(Backup("cleanup"), _phone.Restored);
        Assert.Contains("geri yüklendi", o.ToString());
        // a second cleanup backup that day carries the time and is restorable by that name
        var second = Path.GetFileName(_store.SaveCleanupBackup(Backup("second")))[..^".zip.dpapi".Length];
        Assert.Matches(@"^v02-cleanup-2026-12-18-\d{6}$", second);
        Assert.Equal(0, Run(second, "EVET\n", new StringWriter()));
        Assert.Equal(Backup("second"), _phone.Restored);
    }

    [Fact]
    public void A_daily_full_backup_still_restores_and_today_is_kept_first()
    {
        _store.SaveFullBackup(Backup("full"));
        Assert.Equal(0, Run("full-2026-12-18", "EVET\n", new StringWriter()));
        Assert.Equal(Backup("full"), _phone.Restored);
        Assert.Contains(_phone.Calls, c => c == "read " + ProviderContract.Backup);
    }

    [Fact]
    public void Without_EVET_or_with_an_unknown_name_nothing_is_written()
    {
        _store.SaveCleanupBackup(Backup("cleanup"));
        var o = new StringWriter();
        Assert.Equal(1, Run("v02-cleanup-2026-12-18", "evet\n", o));
        Assert.Contains("hiçbir şey yazılmadı", o.ToString());
        Assert.Equal(1, Run("v02-cleanup-2026-12-17", "EVET\n", new StringWriter()));
        Assert.Equal(1, Run("ops-2026-12-18", "EVET\n", new StringWriter()));
        Assert.Equal(1, Run("../snapshot", "EVET\n", new StringWriter()));
        Assert.Null(_phone.Restored);
    }
}
