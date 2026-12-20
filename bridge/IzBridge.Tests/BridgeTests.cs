using System.Net;
using Microsoft.AspNetCore.Builder;
using System.Net.Http.Headers;
using System.Reflection;
using System.Text;
using System.Text.Json.Nodes;
using IzBridge.Core;
using IzBridge.Http;
using IzBridge.Mcp;
using IzBridge.Phone;
using IzBridge.Storage;
using ModelContextProtocol.Server;
using Xunit;

namespace IzBridge.Tests;

public sealed class Rig
{
    public readonly FakePhone Phone = new();
    public readonly ManualClock Clock = new(new DateTimeOffset(2026, 12, 17, 12, 0, 0, TimeSpan.Zero));
    public readonly DataStore Store;
    public readonly List<string> Events = [];
    public Bridge Bridge;

    public Rig(Func<IBackupStore, IBackupStore>? wrap = null)
    {
        Store = new DataStore(TestDirs.New(), new PlainProtector(), Clock);
        var backups = wrap?.Invoke(Store) ?? new OrderRecorder(Store, Events);
        Bridge = new Bridge(new PhoneClient(new RecordingPhone(Phone, Events)), Store, backups, new BridgeConfig(), Clock);
    }

    public WriteRequest Insert(string table, JsonObject values) => new(Bridge.NewRequestId(), "insert", table, null, null, values);

    public long SeedMeal()
    {
        var id = Phone.Seed("sessions", new JsonObject { ["trackerId"] = 2, ["startAt"] = 100, ["endAt"] = 120, ["note"] = "öğle" });
        Phone.Seed("meal_items", new JsonObject { ["sessionId"] = id, ["position"] = 0, ["foodKey"] = "makarna", ["name"] = "Makarna", ["unit"] = "tabak", ["quantity"] = 3, ["grams"] = 471, ["kcal"] = 744.2 });
        Phone.Seed("meal_items", new JsonObject { ["sessionId"] = id, ["position"] = 1, ["foodKey"] = "ayran", ["name"] = "Ayran", ["unit"] = "su_bardagi", ["quantity"] = 1, ["grams"] = 200, ["kcal"] = 61 });
        return id;
    }
}

/// <summary>Adds the phone's writes to the shared event list, so tests can check the order against backups.</summary>
public sealed class RecordingPhone(IPhone inner, List<string> events) : IPhone
{
    public bool IsConnected() => inner.IsConnected();
    public string Read(string path) => inner.Read(path);
    public void Write(string path, string payload) { events.Add("phone " + path); inner.Write(path, payload); }
}

public class AdbCommandTests
{
    private const string Serial = "R5CT1234ABC";
    private static readonly AdbCommand Command = new(Serial);

    [Fact]
    public void Device_command_is_built_from_the_whitelist_only()
    {
        var args = Command.Content(write: false, ProviderContract.Records(3, 20000, 20010));
        Assert.Equal(["-s", Serial, "shell", "content", "read", "--uri", "'content://io.github.kaptanlimonata.iz.bridge/records?tracker=3&from=20000&to=20010'"], args);
        foreach (var bad in new[] { "records?x=a b", "row?table=sessions;rm", "a'b", "a\"b", "a$b", "a|b", "a`b", "a\nb", "kayıt" })
            Assert.Throws<ArgumentException>(() => Command.Content(write: false, bad));
    }

    [Fact]
    public void Only_the_phone_and_the_release_authority_are_reachable()
    {
        Assert.All(new[] { Command.Content(write: false, "trackers"), Command.Content(write: true, "apply") }, args => Assert.Equal(["-s", Serial], args.Take(2)));
        foreach (var bad in new[] { "", "emulator-5554 shell reboot", "a;b", "-d", "a'b", new string('a', 65) })
            Assert.Throws<ArgumentException>(() => new AdbCommand(bad));
        Assert.All(Command.Content(write: true, "apply"), a => Assert.DoesNotContain("io.github.kaptanlimonata.iz.debug", a));
        Assert.Throws<ArgumentException>(() => ProviderContract.Row("mood_entries", 1));
        Assert.Throws<ArgumentException>(() => ProviderContract.Result("x; reboot"));
    }

    [Fact]
    public void Phone_serial_comes_from_the_environment_and_is_checked()
    {
        var logs = new List<string>();
        Assert.Null(new BridgeConfig().PhoneSerial);
        Assert.Null(new BridgeConfig().WithPhoneSerial(null, logs.Add).PhoneSerial);
        Assert.Null(new BridgeConfig().WithPhoneSerial("  ", logs.Add).PhoneSerial);
        Assert.Equal(Serial, new BridgeConfig().WithPhoneSerial($" {Serial} ", logs.Add).PhoneSerial);
        Assert.Equal("emulator-5554", new BridgeConfig().WithPhoneSerial("emulator-5554", logs.Add).PhoneSerial);
        Assert.Equal("192.168.1.5:5555", new BridgeConfig().WithPhoneSerial("192.168.1.5:5555", logs.Add).PhoneSerial);
        Assert.Empty(logs);
        Assert.Null(new BridgeConfig().WithPhoneSerial("a b;reboot", logs.Add).PhoneSerial);
        Assert.Contains(BridgeConfig.PhoneSerialVariable, Assert.Single(logs));
        Assert.DoesNotContain("reboot", logs[0]);
    }

    [Fact]
    public void Without_a_serial_the_phone_is_not_connected_and_says_why()
    {
        var phone = new AdbPhone("adb-that-is-never-run", serial: null);
        Assert.False(phone.IsConnected());
        Assert.Contains(BridgeConfig.PhoneSerialVariable, Assert.Throws<PhoneUnavailableException>(() => phone.Read("trackers")).Message);
        Assert.Contains(BridgeConfig.PhoneSerialVariable, Assert.Throws<PhoneUnavailableException>(() => phone.Write("apply", "{}")).Message);
    }
}

public class ValidatorTests
{
    private static readonly BridgeConfig Cfg = new();
    private static readonly TrackerInfo Meal = new(2, "Yemek", "SESSION", "meal", null);
    private static readonly TrackerInfo Sleep = new(1, "Uyku", "SLEEP", "sleep", null);
    private static readonly TrackerInfo Water = new(3, "Su", "INSTANT", "water", "ml");
    private static readonly TrackerInfo Weight = new(4, "Kilo", "INSTANT", "weight", "kg");
    private static readonly IReadOnlyList<CatalogFood> Catalog = [new("makarna", null, ["tabak", "kase"]), new(null, 7, ["dilim"])];
    private static readonly DateTime Now = new(2026, 12, 17, 12, 0, 0);

    [Fact]
    public void Session_times_duration_type_and_note()
    {
        Assert.Null(Validator.Session(Meal, Now.AddMinutes(-30), Now.AddMinutes(-10), Now, "öğle", [], Catalog, Cfg));
        Assert.NotNull(Validator.Session(Meal, Now.AddMinutes(-10), Now.AddMinutes(-30), Now, null, [], Catalog, Cfg));
        Assert.NotNull(Validator.Session(Meal, Now.AddMinutes(-10), Now.AddMinutes(5), Now, null, [], Catalog, Cfg));
        Assert.NotNull(Validator.Session(Meal, Now.AddHours(-7), Now, Now, null, [], Catalog, Cfg));
        Assert.Null(Validator.Session(Sleep, Now.AddHours(-9), Now, Now, null, [], Catalog, Cfg));
        Assert.NotNull(Validator.Session(Sleep, Now.AddHours(-21), Now, Now, null, [], Catalog, Cfg));
        Assert.NotNull(Validator.Session(Water, Now.AddMinutes(-30), Now, Now, null, [], Catalog, Cfg));
        Assert.NotNull(Validator.Session(Meal, Now.AddMinutes(-30), Now, Now, new string('a', 501), [], Catalog, Cfg));
        Assert.NotNull(Validator.Session(Sleep, Now.AddHours(-8), Now, Now, null, [new MealItemInput("makarna", null, "tabak", 1, null)], Catalog, Cfg));
    }

    [Fact]
    public void Meal_items_need_a_known_food_its_unit_and_ranges()
    {
        Assert.Null(Validator.MealItem(new("makarna", null, "tabak", 3, null), Catalog));
        Assert.Null(Validator.MealItem(new(null, 7, "dilim", 0.25, 30), Catalog));
        Assert.NotNull(Validator.MealItem(new("pizza", null, "tabak", 1, null), Catalog));
        Assert.NotNull(Validator.MealItem(new("makarna", null, "dilim", 1, null), Catalog));
        Assert.NotNull(Validator.MealItem(new("makarna", null, "tabak", 0.3, null), Catalog));
        Assert.NotNull(Validator.MealItem(new("makarna", null, "tabak", 21, null), Catalog));
        Assert.NotNull(Validator.MealItem(new("makarna", null, "tabak", 1, 3001), Catalog));
        Assert.NotNull(Validator.MealItem(new("makarna", 7, "tabak", 1, null), Catalog));
    }

    [Fact]
    public void Instants_profile_passive_and_range()
    {
        Assert.Null(Validator.Instant(Water, 250, null, Cfg));
        Assert.NotNull(Validator.Instant(Water, 3001, null, Cfg));
        Assert.Null(Validator.Instant(Weight, 72.4, null, Cfg));
        Assert.NotNull(Validator.Instant(Weight, 19.9, null, Cfg));
        Assert.NotNull(Validator.Instant(Weight, 72.45, null, Cfg));
        Assert.NotNull(Validator.Instant(Meal, 1, null, Cfg));
        var today = new DateOnly(2026, 12, 17);
        Assert.Null(Validator.Profile(new DateOnly(1998, 5, 1), 178.5, today));
        Assert.NotNull(Validator.Profile(null, null, today));
        Assert.NotNull(Validator.Profile(new DateOnly(1899, 12, 31), null, today));
        Assert.NotNull(Validator.Profile(today.AddDays(1), null, today));
        Assert.NotNull(Validator.Profile(null, 178.3, today));
        Assert.NotNull(Validator.Profile(null, 251, today));
        Assert.Null(Validator.Passive("steps", 12000, null, null, false, Cfg));
        Assert.NotNull(Validator.Passive("steps", 100001, null, null, false, Cfg));
        // heart rate is not in İz (tracking.md section 1, "Nabız İz'de yoktur"): no value and no hiding of it is accepted
        Assert.NotNull(Validator.Passive("heart_rate", 60, null, null, false, Cfg));
        Assert.NotNull(Validator.Passive("heart_rate", null, null, null, true, Cfg));
        Assert.NotNull(Validator.Passive("watch_sleep", null, Now, Now.AddHours(-1), false, Cfg));
        Assert.NotNull(Validator.Passive("motion", 1, null, null, false, Cfg));
        Assert.Null(Validator.Range(today.AddDays(-91), today, Cfg));
        Assert.NotNull(Validator.Range(today.AddDays(-92), today, Cfg));
        Assert.NotNull(Validator.Range(today, today.AddDays(-1), Cfg));
    }

    [Fact]
    public void Food_needs_kcal_units_and_one_default()
    {
        Assert.Null(Validator.Food("Mantı", "hamur_isleri", 188, [("tabak", 250, null, true)]));
        Assert.Null(Validator.Food("Annemin keki", "tatlilar", null, [("dilim", null, 220, true)]));
        Assert.NotNull(Validator.Food("", "tatlilar", 100, [("dilim", 50, null, true)]));
        Assert.NotNull(Validator.Food("X", "tatlilar", 901, [("dilim", 50, null, true)]));
        Assert.NotNull(Validator.Food("X", "tatlilar", 100, [("dilim", 50, null, false)]));
        Assert.NotNull(Validator.Food("X", "tatlilar", null, [("dilim", 50, null, true)]));
    }
}

public class ConfigTests
{
    [Fact]
    public void Reads_open_limits_and_the_bridge_section_with_ranges()
    {
        var logs = new List<string>();
        var c = BridgeConfig.Parse("""{"sessions":{"openLimitHours":{"default":6,"sleep":20,"meal":3}},"bridge":{"maxRangeDays":60,"noteMaxChars":9000,"localPort":5000}}""", logs.Add);
        Assert.Equal(60, c.MaxRangeDays);
        Assert.Equal(500, c.NoteMaxChars);
        Assert.Equal(5000, c.LocalPort);
        Assert.Equal(3, c.OpenLimitHours("meal"));
        Assert.Equal(20, c.OpenLimitHours("sleep"));
        Assert.Equal(6, c.OpenLimitHours(null));
        Assert.Single(logs);
        Assert.Equal(new BridgeConfig().MaxRangeDays, BridgeConfig.Parse(null, logs.Add).MaxRangeDays);
    }
}

public class QueueTests
{
    [Fact]
    public void Offline_writes_wait_and_are_applied_in_order_on_connection()
    {
        var rig = new Rig();
        rig.Phone.Connected = false;
        var a = rig.Bridge.Submit(rig.Insert("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 1, ["value"] = 250, ["addedBy"] = "claude" }));
        var b = rig.Bridge.Submit(rig.Insert("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 2, ["value"] = 300, ["addedBy"] = "claude" }));
        Assert.Equal("queued", a.Result);
        Assert.Equal("queued", b.Result);
        Assert.Equal(2, rig.Bridge.QueueLength);
        Assert.Equal(0, rig.Phone.Applied);
        rig.Phone.Connected = true;
        Assert.Equal(2, rig.Bridge.DrainQueue());
        Assert.Equal(0, rig.Bridge.QueueLength);
        Assert.Equal([250.0, 300.0], rig.Phone.Table("instant_entries").Values.Select(r => r["value"]!.GetValue<double>()));
    }

    [Fact]
    public void A_lost_answer_keeps_the_entry_and_the_replay_is_applied_once()
    {
        var rig = new Rig();
        rig.Phone.Connected = false;
        var req = rig.Insert("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 1, ["value"] = 250, ["addedBy"] = "claude" });
        rig.Bridge.Submit(req);
        rig.Phone.Connected = true;
        rig.Phone.LoseNextAnswer = true;          // applied on the phone, the result read fails
        Assert.Equal(0, rig.Bridge.DrainQueue());
        Assert.Equal(1, rig.Bridge.QueueLength);  // still queued: the phone has not answered
        rig.Phone.Connected = true;
        Assert.Equal(1, rig.Bridge.DrainQueue());
        Assert.Equal(1, rig.Phone.Applied);       // the same requestId was not applied twice
        Assert.Single(rig.Phone.Table("instant_entries"));
        Assert.Equal(2, rig.Phone.Calls.Count(c => c == "write apply"));
    }

    [Fact]
    public void The_queue_survives_a_restart_of_the_bridge()
    {
        var rig = new Rig();
        rig.Phone.Connected = false;
        rig.Bridge.Submit(rig.Insert("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 1, ["value"] = 250 }));
        var again = new Bridge(new PhoneClient(rig.Phone), rig.Store, rig.Store, new BridgeConfig(), rig.Clock);
        Assert.Equal(1, again.QueueLength);
    }
}

public class BackupOrderTests
{
    [Fact]
    public void The_operation_backup_with_children_is_saved_before_the_delete()
    {
        var rig = new Rig();
        var id = rig.SeedMeal();
        var updatedAt = rig.Phone.Table("sessions")[id]["updatedAt"]!.GetValue<long>();
        var req = new WriteRequest(Bridge.NewRequestId(), "delete", "sessions", id, updatedAt, null);
        Assert.Equal("applied", rig.Bridge.Submit(req).Result);
        var backupAt = rig.Events.IndexOf("opbackup " + req.RequestId);
        var writeAt = rig.Events.LastIndexOf("phone apply");
        Assert.True(backupAt >= 0 && backupAt < writeAt, string.Join(", ", rig.Events));
        var saved = rig.Store.FindOpBackup(req.RequestId)!;
        Assert.Equal("öğle", saved.Before!["note"]!.GetValue<string>());
        Assert.Equal(2, saved.Children!["meal_items"]!.AsArray().Count);
    }

    [Fact]
    public void A_backup_that_cannot_be_written_stops_the_write_and_keeps_the_queue()
    {
        var rig = new Rig(store => new FailingBackups(store));
        var id = rig.SeedMeal();
        var updatedAt = rig.Phone.Table("sessions")[id]["updatedAt"]!.GetValue<long>();
        var res = rig.Bridge.Submit(new WriteRequest(Bridge.NewRequestId(), "delete", "sessions", id, updatedAt, null));
        Assert.Equal("rejected", res.Result);
        Assert.Equal(0, rig.Phone.Applied);
        Assert.DoesNotContain("write apply", rig.Phone.Calls);

        // off the cable the backup comes from the snapshot (claude-bridge.md section 7): a failed one keeps it out of the queue
        rig.Bridge.RefreshSnapshot();
        rig.Phone.Connected = false;
        Assert.Equal("rejected", rig.Bridge.Submit(new WriteRequest(Bridge.NewRequestId(), "delete", "sessions", id, updatedAt, null)).Result);
        Assert.Equal(0, rig.Bridge.QueueLength);
        Assert.Equal(0, rig.Phone.Applied);
    }

    [Fact]
    public void A_full_backup_is_taken_before_the_first_write_of_the_day()
    {
        var rig = new Rig();
        rig.Bridge.Submit(rig.Insert("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 1, ["value"] = 250 }));
        rig.Bridge.Submit(rig.Insert("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 2, ["value"] = 260 }));
        Assert.Equal(1, rig.Events.Count(e => e == "fullbackup"));
        Assert.True(rig.Events.IndexOf("fullbackup") < rig.Events.IndexOf("phone apply"));
        rig.Clock.Now = rig.Clock.Now.AddDays(1);
        rig.Bridge.Submit(rig.Insert("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 3, ["value"] = 270 }));
        Assert.Equal(2, rig.Events.Count(e => e == "fullbackup"));
    }
}

public class ConflictAndUndoTests
{
    [Fact]
    public void A_stale_updatedAt_is_a_conflict_and_changes_nothing()
    {
        var rig = new Rig();
        var id = rig.Phone.Seed("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 1, ["value"] = 250 });
        var read = rig.Phone.Table("instant_entries")[id]["updatedAt"]!.GetValue<long>();
        rig.Phone.Table("instant_entries")[id]["updatedAt"] = read + 1;    // the user edited it in the app meanwhile
        var res = rig.Bridge.Submit(new WriteRequest(Bridge.NewRequestId(), "update", "instant_entries", id, read, new JsonObject { ["value"] = 500 }));
        Assert.Equal("conflict", res.Result);
        Assert.Equal(250, rig.Phone.Table("instant_entries")[id]["value"]!.GetValue<int>());
    }

    [Fact]
    public void Undo_brings_a_deleted_meal_back_with_its_items_and_addedBy()
    {
        var rig = new Rig();
        var id = rig.SeedMeal();
        var before = rig.Phone.Table("sessions")[id].ToJsonString();
        var updatedAt = rig.Phone.Table("sessions")[id]["updatedAt"]!.GetValue<long>();
        var del = new WriteRequest(Bridge.NewRequestId(), "delete", "sessions", id, updatedAt, null);
        Assert.Equal("applied", rig.Bridge.Submit(del).Result);
        Assert.Empty(rig.Phone.Table("meal_items"));

        var undo = rig.Bridge.Undo(del.RequestId);
        Assert.Equal("applied", undo.Result);
        var back = rig.Phone.Table("sessions")[id];
        Assert.Equal("öğle", back["note"]!.GetValue<string>());
        Assert.Equal("user", back["addedBy"]!.GetValue<string>());
        Assert.Equal(2, rig.Phone.Table("meal_items").Count);
        Assert.NotNull(rig.Store.FindOpBackup(undo.RequestId));                   // the undo left its own backup
        Assert.Equal("rejected", rig.Bridge.Undo(Guid.NewGuid().ToString("D")).Result); // no backup, nothing to undo
        Assert.NotEqual(before, back.ToJsonString());                              // updatedAt moved on
    }

    [Fact]
    public void Undo_of_an_edit_restores_the_old_values()
    {
        var rig = new Rig();
        var id = rig.Phone.Seed("instant_entries", new JsonObject { ["trackerId"] = 4, ["at"] = 1, ["value"] = 72.4 });
        var u = rig.Phone.Table("instant_entries")[id]["updatedAt"]!.GetValue<long>();
        var edit = new WriteRequest(Bridge.NewRequestId(), "update", "instant_entries", id, u, new JsonObject { ["value"] = 74.0, ["addedBy"] = "claude" });
        Assert.Equal("applied", rig.Bridge.Submit(edit).Result);
        Assert.Equal("applied", rig.Bridge.Undo(edit.RequestId).Result);
        Assert.Equal(72.4, rig.Phone.Table("instant_entries")[id]["value"]!.GetValue<double>());
        Assert.Equal("user", rig.Phone.Table("instant_entries")[id]["addedBy"]!.GetValue<string>());
    }
}

public class UndoSafetyTests
{
    private static (Rig, long, long) Meal() { var rig = new Rig(); var id = rig.SeedMeal(); return (rig, id, rig.Phone.Table("sessions")[id]["updatedAt"]!.GetValue<long>()); }

    [Fact]
    public void A_lost_answer_on_a_delete_keeps_the_first_backup_and_undo_brings_the_meal_back()
    {
        var (rig, id, u) = Meal();
        rig.Phone.LoseNextAnswer = true;
        var del = new WriteRequest(Bridge.NewRequestId(), "delete", "sessions", id, u, null);
        Assert.Equal("queued", rig.Bridge.Submit(del).Result);   // applied on the phone, the answer was lost
        rig.Phone.Connected = true;
        Assert.Equal(1, rig.Bridge.DrainQueue());               // replay: the row is already gone
        Assert.Equal("applied", rig.Bridge.Undo(del.RequestId).Result);
        Assert.Equal("öğle", rig.Phone.Table("sessions")[id]["note"]!.GetValue<string>());
        Assert.Equal(2, rig.Phone.Table("meal_items").Count);
    }

    [Fact]
    public void A_lost_answer_on_an_update_keeps_the_old_values_for_undo()
    {
        var rig = new Rig();
        var id = rig.Phone.Seed("instant_entries", new JsonObject { ["trackerId"] = 4, ["at"] = 1, ["value"] = 72.4 });
        var u = rig.Phone.Table("instant_entries")[id]["updatedAt"]!.GetValue<long>();
        rig.Phone.LoseNextAnswer = true;
        var edit = new WriteRequest(Bridge.NewRequestId(), "update", "instant_entries", id, u, new JsonObject { ["value"] = 74.0, ["addedBy"] = "claude" });
        rig.Bridge.Submit(edit);
        rig.Phone.Connected = true;
        rig.Bridge.DrainQueue();
        Assert.Equal("applied", rig.Bridge.Undo(edit.RequestId).Result);
        Assert.Equal(72.4, rig.Phone.Table("instant_entries")[id]["value"]!.GetValue<double>());
    }

    [Fact]
    public void An_operation_that_did_not_apply_cannot_be_undone()
    {
        var rig = new Rig();
        var id = rig.Phone.Seed("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 1, ["value"] = 250 });
        var read = rig.Phone.Table("instant_entries")[id]["updatedAt"]!.GetValue<long>();
        rig.Phone.Table("instant_entries")[id]["updatedAt"] = read + 1;
        rig.Phone.Table("instant_entries")[id]["value"] = 400;              // the user's later edit
        var stale = new WriteRequest(Bridge.NewRequestId(), "update", "instant_entries", id, read, new JsonObject { ["value"] = 500 });
        Assert.Equal("conflict", rig.Bridge.Submit(stale).Result);
        Assert.Equal("rejected", rig.Bridge.Undo(stale.RequestId).Result);
        Assert.Equal(400, rig.Phone.Table("instant_entries")[id]["value"]!.GetValue<int>());
    }

    [Fact]
    public void An_operation_is_undone_once()
    {
        var (rig, id, u) = Meal();
        var del = new WriteRequest(Bridge.NewRequestId(), "delete", "sessions", id, u, null);
        rig.Bridge.Submit(del);
        Assert.Equal("applied", rig.Bridge.Undo(del.RequestId).Result);
        Assert.Equal("rejected", rig.Bridge.Undo(del.RequestId).Result);
        Assert.Single(rig.Phone.Table("sessions"));
    }

    [Fact]
    public void The_result_of_a_queued_write_comes_back_on_the_next_read()
    {
        var rig = new Rig();
        var id = rig.Phone.Seed("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 1, ["value"] = 250 });
        var read = rig.Phone.Table("instant_entries")[id]["updatedAt"]!.GetValue<long>();
        rig.Bridge.RefreshSnapshot();                    // an edit off the cable checks the row in the snapshot
        rig.Phone.Connected = false;
        var edit = new WriteRequest(Bridge.NewRequestId(), "update", "instant_entries", id, read, new JsonObject { ["value"] = 500 });
        Assert.Equal("queued", rig.Bridge.Submit(edit).Result);
        rig.Phone.Table("instant_entries")[id]["updatedAt"] = read + 1;    // changed in the app before the cable came back
        rig.Phone.Connected = true;
        rig.Bridge.DrainQueue();
        var first = rig.Bridge.Read(ProviderContract.Trackers, s => s["trackers"]);
        var results = first["queuedResults"]!.AsArray();
        Assert.Equal(edit.RequestId, results.Single()!["requestId"]!.GetValue<string>());
        Assert.Equal("conflict", results.Single()!["result"]!.GetValue<string>());
        Assert.Null(rig.Bridge.Read(ProviderContract.Trackers, s => s["trackers"])["queuedResults"]);   // told once
    }
}

public class ToolWiringTests
{
    [Fact]
    public void An_invalid_tool_call_never_reaches_the_phone()
    {
        var rig = new Rig();
        var tools = new IzTools(rig.Bridge);
        var r = JsonNode.Parse(tools.AddInstant(3, "2026-12-17T10:00", 5000))!;
        Assert.Equal("rejected", r["result"]!.GetValue<string>());
        r = JsonNode.Parse(tools.AddSession(2, "2026-12-17T10:00", "2026-12-17T10:30", items: [new MealItemArg("pizza", null, "tabak", 1, null)]))!;
        Assert.Equal("rejected", r["result"]!.GetValue<string>());
        r = JsonNode.Parse(tools.DeleteRecord("mood_entries", 1, 1))!;
        Assert.Equal("rejected", r["result"]!.GetValue<string>());
        Assert.DoesNotContain("write apply", rig.Phone.Calls);
    }

    [Fact]
    public void A_valid_session_is_written_with_its_meal_items_as_claude()
    {
        var rig = new Rig();
        var tools = new IzTools(rig.Bridge);
        var r = JsonNode.Parse(tools.AddSession(2, "2026-12-17T10:00", "2026-12-17T10:30", "öğle", [new MealItemArg("makarna", null, "tabak", 3, null)]))!;
        Assert.Equal("applied", r["result"]!.GetValue<string>());
        var row = rig.Phone.Table("sessions").Values.Single();
        Assert.Equal("claude", row["addedBy"]!.GetValue<string>());
        Assert.Equal("manual", row["source"]!.GetValue<string>());
        Assert.Equal("2026-12-17T10:00", row["startAt"]!.GetValue<string>());
    }
}

public class StorageTests
{
    [Fact]
    public void Dpapi_round_trip_and_the_file_is_not_plain()
    {
        var p = new DpapiProtector();
        var data = Encoding.UTF8.GetBytes("{\"note\":\"uyku iyi\"}");
        var enc = p.Protect(data);
        Assert.NotEqual(data, enc);
        Assert.Equal(data, p.Unprotect(enc));
        var store = new DataStore(TestDirs.New(), p, TimeProvider.System);
        store.SaveSnapshot("{\"note\":\"uyku iyi\"}");
        var raw = File.ReadAllBytes(Path.Combine(store.Root, "snapshot.bin"));
        Assert.DoesNotContain("uyku", Encoding.UTF8.GetString(raw));
        Assert.Equal("{\"note\":\"uyku iyi\"}", store.LoadSnapshot()!.Value.Json);
    }

    [Fact]
    public void Retention_deletes_only_old_backup_files()
    {
        var clock = new ManualClock(new DateTimeOffset(2026, 12, 17, 12, 0, 0, TimeSpan.Zero));
        var store = new DataStore(TestDirs.New(), new PlainProtector(), clock);
        Directory.CreateDirectory(store.BackupsDir);
        foreach (var d in new[] { "2026-01-01", "2026-12-10" }) File.WriteAllText(Path.Combine(store.BackupsDir, $"ops-{d}.zip.dpapi"), "x");
        foreach (var d in new[] { "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04" }) File.WriteAllText(Path.Combine(store.BackupsDir, $"full-{d}.zip.dpapi"), "x");
        File.WriteAllText(Path.Combine(store.BackupsDir, "notes.txt"), "keep");
        var deleted = store.ApplyRetention(opsKeepDays: 180, fullKeepCount: 3);
        Assert.Equal(["full-2026-12-01.zip.dpapi", "ops-2026-01-01.zip.dpapi"], deleted.Select(Path.GetFileName).Order());
        Assert.True(File.Exists(Path.Combine(store.BackupsDir, "notes.txt")));
        Assert.True(File.Exists(Path.Combine(store.BackupsDir, "ops-2026-12-10.zip.dpapi")));
    }

    [Fact]
    public void Export_gives_a_plain_zip_of_every_backup()
    {
        var rig = new Rig();
        var id = rig.SeedMeal();
        var u = rig.Phone.Table("sessions")[id]["updatedAt"]!.GetValue<long>();
        rig.Bridge.Submit(new WriteRequest(Bridge.NewRequestId(), "delete", "sessions", id, u, null));
        var zip = Path.Combine(rig.Store.Root, "export.zip");
        rig.Store.ExportBackups(zip);
        using var archive = System.IO.Compression.ZipFile.OpenRead(zip);
        Assert.Contains(archive.Entries, e => e.FullName.StartsWith("full-", StringComparison.Ordinal));
        Assert.Contains(archive.Entries, e => e.FullName.StartsWith("ops-", StringComparison.Ordinal));
    }
}

public class ReadTests
{
    [Fact]
    public void Offline_reads_come_from_the_snapshot_with_its_date()
    {
        var rig = new Rig();
        rig.Phone.Seed("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 1, ["value"] = 250 });
        rig.Bridge.RefreshSnapshot();
        rig.Phone.Connected = false;
        var node = rig.Bridge.Read(ProviderContract.Trackers, snap => snap["trackers"]);
        Assert.Equal("snapshot", node["from"]!.GetValue<string>());
        Assert.NotNull(node["snapshotAt"]);
        Assert.Equal(5, node["data"]!.AsArray().Count);
        rig.Phone.Connected = true;
        Assert.Equal("phone", rig.Bridge.Read(ProviderContract.Trackers, snap => snap["trackers"])["from"]!.GetValue<string>());
    }
}

public class RetiredFieldTests
{
    /// <summary>(e) The copy holds an earlier version's heart rate field and a sample of it; reads from the copy leave both out
    /// (tracking.md section 1, "Kaldırılan hazır alan"; claude-bridge.md section 4).</summary>
    [Fact]
    public void Reads_from_the_copy_leave_the_retired_heart_rate_field_out()
    {
        var rig = new Rig();
        rig.Phone.Trackers.Add(new JsonObject { ["id"] = 9, ["name"] = "Nabız", ["type"] = "PASSIVE", ["builtinKey"] = "heart_rate", ["unit"] = "atım/dk" });
        rig.Phone.Seed("passive_samples", new JsonObject { ["trackerId"] = 9, ["startUtc"] = 1, ["endUtc"] = 1, ["zoneOffsetMin"] = 180, ["value"] = 61, ["kind"] = "heart_rate" });
        rig.Bridge.RefreshSnapshot();
        rig.Phone.Connected = false;
        var tools = new IzTools(rig.Bridge);
        var list = JsonNode.Parse(tools.ListTrackers())!;
        Assert.Equal("snapshot", list["from"]!.GetValue<string>());
        Assert.DoesNotContain(list["data"]!.AsArray(), t => t!["builtinKey"]?.GetValue<string>() == "heart_rate");
        var records = JsonNode.Parse(tools.GetRecords(9, "1970-01-01", "1970-01-01"))!;
        Assert.Equal("rejected", records["result"]?.GetValue<string>());
    }
}

public class ToolSetTests
{
    public static readonly string[] Expected =
    [
        "list_trackers", "get_records", "get_day", "get_profile", "correct_passive", "revert_passive", "get_status", "find_foods",
        "add_session", "save_food", "revert_food", "set_profile", "add_instant", "set_day_value", "add_location_day",
        "edit_record", "delete_record", "undo_operation",
    ];

    [Fact]
    public void Exactly_the_tools_of_section_4()
    {
        var names = typeof(IzTools).GetMethods()
            .Select(m => m.GetCustomAttribute<McpServerToolAttribute>()?.Name).Where(n => n != null).Order().ToArray();
        Assert.Equal(Expected.Order().ToArray(), names);
    }
}

public class AuthTests : IAsyncLifetime
{
    private WebApplication _app = null!;
    private Uri _local = null!, _duet = null!;

    public async Task InitializeAsync()
    {
        var rig = new Rig();
        _app = BridgeHost.Build(new EntryOptions(0, 0, "local-secret", () => "duet-secret", DuetConfig.Parse("""{"allowedCidrs":["127.0.0.0/8"],"clientIpHeader":"X-Forwarded-For","funnelPort":443}""", _ => { })), rig.Bridge);
        await _app.StartAsync();
        var urls = _app.Urls.ToArray();
        _local = new Uri(urls[0]);
        _duet = new Uri(urls[1]);
    }

    public async Task DisposeAsync() => await _app.DisposeAsync();

    private static async Task<HttpStatusCode> Post(Uri baseUri, string? token)
    {
        using var http = new HttpClient();
        var req = new HttpRequestMessage(HttpMethod.Post, new Uri(baseUri, "/mcp"))
        {
            Content = new StringContent("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"t","version":"1"}}}""", Encoding.UTF8, "application/json"),
        };
        req.Headers.Accept.ParseAdd("application/json");
        req.Headers.Accept.ParseAdd("text/event-stream");
        if (token != null) req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", token);
        req.Headers.Add("X-Forwarded-For", "127.0.0.1");   // the tunnel's client address (the Duet entry's filter)
        return (await http.SendAsync(req)).StatusCode;
    }

    [Fact]
    public async Task Missing_wrong_and_crossed_tokens_are_refused()
    {
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_local, null));
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_local, "wrong"));
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_local, "duet-secret"));
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_duet, "local-secret"));
        Assert.Equal(HttpStatusCode.OK, await Post(_local, "local-secret"));
        Assert.Equal(HttpStatusCode.OK, await Post(_duet, "duet-secret"));
    }

    [Fact]
    public void Both_entries_listen_on_127_0_0_1_only()
    {
        Assert.All(_app.Urls, u => Assert.Equal("127.0.0.1", new Uri(u).Host));
    }
}

/// <summary>
/// get_status (status.md section 7): İz computes, the server only carries; connected it is the provider's read, away it is
/// the status part of the last full export with its age. The fixture is an emulator read of synthetic data.
/// </summary>
public class StatusTests
{
    private static void AssertStatus(JsonNode data)
    {
        Assert.Equal("2026-12-18", data["day"]!.GetValue<string>());
        Assert.NotNull(data["computedAt"]);
        // four dimensions and twelve measures: heart rate and its Toparlanma dimension are not in İz (status.md section 2)
        Assert.Equal(4, data["dimensions"]!.AsArray().Count);
        var measures = data["measures"]!.AsArray();
        Assert.Equal(12, measures.Count);
        Assert.DoesNotContain(measures, m => m!["key"]!.GetValue<string>() == "sleep_heart_rate");
        foreach (var m in measures)
            foreach (var key in new[] { "key", "state", "s", "r", "M", "S", "evalDay" })
                Assert.True(m!.AsObject().ContainsKey(key), $"{m["key"]} has {key}");
    }

    [Fact]
    public void Get_status_is_Izs_computation_from_the_phone_and_from_the_copy_when_away()
    {
        var rig = new Rig();
        var tools = new IzTools(rig.Bridge);
        var phone = JsonNode.Parse(tools.GetStatus("2026-12-18"))!;
        Assert.Equal("phone", phone["from"]!.GetValue<string>());
        AssertStatus(phone["data"]!);
        rig.Bridge.RefreshSnapshot();
        rig.Phone.Connected = false;
        var away = JsonNode.Parse(tools.GetStatus())!;
        Assert.Equal("snapshot", away["from"]!.GetValue<string>());
        Assert.NotNull(away["snapshotAt"]);
        AssertStatus(away["data"]!);
    }
}
