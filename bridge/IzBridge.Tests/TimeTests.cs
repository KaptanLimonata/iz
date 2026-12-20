using System.Reflection;
using System.Text.Json.Nodes;
using IzBridge.Core;
using IzBridge.Mcp;
using ModelContextProtocol.Server;
using Xunit;

namespace IzBridge.Tests;

/// <summary>
/// İz keeps session, mood and instant times as naive local epoch minutes, passive and place times as UTC ms. Every
/// read answer carries times as local ISO with the offset, days as yyyy-MM-dd and its time zone; the writes take back
/// what the reads give; reads from the copy keep the asked days, as the phone does.
/// </summary>
public class TimeTests
{
    private static readonly TimeZoneInfo Istanbul = TimeZoneInfo.FindSystemTimeZoneById("Europe/Istanbul");

    /// <summary>A naive local time as İz stores it (TimeUtil.kt: the wall clock counted as if UTC, in minutes).</summary>
    private static long Minutes(int y, int mo, int d, int h, int mi) => (long)(new DateTime(y, mo, d, h, mi, 0, DateTimeKind.Utc) - DateTime.UnixEpoch).TotalMinutes;

    private static long UtcMs(int y, int mo, int d, int h, int mi) => new DateTimeOffset(y, mo, d, h, mi, 0, TimeSpan.Zero).ToUnixTimeMilliseconds();

    private static Rig UserRig()
    {
        var rig = new Rig();
        rig.Clock.Zone = Istanbul;
        rig.Clock.Now = new DateTimeOffset(2026, 12, 19, 14, 0, 0, TimeSpan.Zero);
        return rig;
    }

    private static JsonArray Records(JsonNode answer) => answer["data"]!["records"]!.AsArray();

    [Fact]
    public void A_bedtime_near_01_00_reads_as_01_00_with_its_offset_from_the_phone_and_from_the_copy()
    {
        var rig = UserRig();
        rig.Phone.Seed("sessions", new JsonObject { ["trackerId"] = 1L, ["startAt"] = Minutes(2026, 12, 10, 1, 5), ["endAt"] = Minutes(2026, 12, 10, 7, 50), ["updatedAt"] = 1797000000123L });
        var tools = new IzTools(rig.Bridge);
        foreach (var connected in new[] { true, false })
        {
            if (!connected) { rig.Bridge.RefreshSnapshot(); rig.Phone.Connected = false; }
            var text = tools.GetRecords(1, "2026-12-10", "2026-12-10");
            // Claude reads the answer as text: the offset is written as it is, not escaped (\u002B)
            Assert.Contains("\"2026-12-10T01:05+03:00\"", text);
            var answer = JsonNode.Parse(text)!;
            var row = Records(answer).Single()!;
            Assert.Equal("2026-12-10T01:05+03:00", row["startAt"]!.GetValue<string>());
            Assert.Equal("2026-12-10T07:50+03:00", row["endAt"]!.GetValue<string>());
            Assert.Equal(1797000000123L, row["updatedAt"]!.GetValue<long>());     // the conflict token stays as it is
            Assert.Contains("+03:00", answer["timeZone"]!.GetValue<string>());
            if (!connected) Assert.Equal("2026-12-19T17:00:00+03:00", answer["snapshotAt"]!.GetValue<string>());
        }
    }

    /// <summary>The shape of İz's get_day answer (BridgeApi.kt day(), dayRelations()), with every time form it has.</summary>
    [Fact]
    public void Every_time_form_of_a_day_answer_becomes_local_with_its_offset_and_every_day_a_date()
    {
        var day = JsonNode.Parse($$$"""
        {"from":"sync","computedAt":"2026-12-11T13:53:00.0000000+00:00","data":{
          "day":20797,"awakeFrom":"2026-12-10T07:50","awakeTo":"2026-12-11T01:05",
          "relations":{"night":{"bedAt":"2026-12-10T01:05","asleepAt":"2026-12-10T01:20","sleepMinutes":405}},
          "sessions":[{"id":1,"startAt":{{{Minutes(2026, 12, 10, 1, 5)}}},"endAt":null,"updatedAt":1797000000123,"items":[{"updatedAt":5}]}],
          "moods":[{"epochDay":20797,"at":{{{Minutes(2026, 12, 10, 9, 30)}}},"sat":0.4,"updatedAt":7}],
          "instants":[{"at":{{{Minutes(2026, 12, 10, 10, 35)}}},"value":250}],
          "watchSleep":{"sleepMinutes":400,"records":[{"id":"w","startUtc":{{{UtcMs(2026, 12, 9, 22, 17)}}},"endUtc":{{{UtcMs(2026, 12, 10, 4, 50)}}}}]},
          "values":[{"epochDay":20797,"value":3}]}}
        """)!;
        var shaped = LocalTimes.Apply(day, Istanbul);
        var d = shaped["data"]!;
        Assert.Equal("2026-12-10", d["day"]!.GetValue<string>());
        Assert.Equal("2026-12-10T07:50+03:00", d["awakeFrom"]!.GetValue<string>());
        Assert.Equal("2026-12-10T01:05+03:00", d["relations"]!["night"]!["bedAt"]!.GetValue<string>());
        Assert.Equal("2026-12-10T01:20+03:00", d["relations"]!["night"]!["asleepAt"]!.GetValue<string>());
        Assert.Equal(405, d["relations"]!["night"]!["sleepMinutes"]!.GetValue<int>());
        Assert.Equal("2026-12-10T01:05+03:00", d["sessions"]![0]!["startAt"]!.GetValue<string>());
        Assert.Null(d["sessions"]![0]!["endAt"]);
        Assert.Equal(1797000000123L, d["sessions"]![0]!["updatedAt"]!.GetValue<long>());
        Assert.Equal("2026-12-10T09:30+03:00", d["moods"]![0]!["at"]!.GetValue<string>());
        Assert.Equal("2026-12-10", d["moods"]![0]!["epochDay"]!.GetValue<string>());
        Assert.Equal(0.4, d["moods"]![0]!["sat"]!.GetValue<double>());
        Assert.Equal("2026-12-10T10:35+03:00", d["instants"]![0]!["at"]!.GetValue<string>());
        Assert.Equal("2026-12-10T01:17+03:00", d["watchSleep"]!["records"]![0]!["startUtc"]!.GetValue<string>());
        Assert.Equal("2026-12-10T07:50+03:00", d["watchSleep"]!["records"]![0]!["endUtc"]!.GetValue<string>());
        Assert.Equal("2026-12-10", d["values"]![0]!["epochDay"]!.GetValue<string>());
        Assert.Equal("2026-12-11T16:53:00+03:00", shaped["computedAt"]!.GetValue<string>());
        Assert.Equal("Europe/Istanbul (+03:00)", shaped["timeZone"]!.GetValue<string>());
    }

    [Fact]
    public void A_passive_or_place_time_takes_the_offset_stored_with_it()
    {
        var shaped = LocalTimes.Apply(JsonNode.Parse($$$"""{"data":{"records":[{"startUtc":{{{UtcMs(2026, 12, 10, 22, 30)}}},"endUtc":{{{UtcMs(2026, 12, 10, 23, 0)}}},"zoneOffsetMin":60}]}}""")!, Istanbul);
        var r = shaped["data"]!["records"]![0]!;
        Assert.Equal("2026-12-10T23:30+01:00", r["startUtc"]!.GetValue<string>());
        Assert.Equal("2026-12-11T00:00+01:00", r["endUtc"]!.GetValue<string>());
    }

    [Fact]
    public void A_field_s_creation_time_reads_as_local()
    {
        var rig = UserRig();
        rig.Phone.Trackers[0]!["createdAt"] = UtcMs(2026, 3, 1, 21, 30);
        var list = JsonNode.Parse(new IzTools(rig.Bridge).ListTrackers())!;
        Assert.Equal("2026-03-02T00:30+03:00", list["data"]!["trackers"]![0]!["createdAt"]!.GetValue<string>());
    }

    [Fact]
    public void The_profile_birth_date_reads_as_a_date()
    {
        var rig = UserRig();
        rig.Phone.Seed("profile", new JsonObject { ["id"] = 1L, ["birthDate"] = 11000, ["heightCm"] = 180.0 });
        var p = JsonNode.Parse(new IzTools(rig.Bridge).GetProfile())!;
        Assert.Equal(DateOnly.FromDayNumber(DateOnly.FromDateTime(DateTime.UnixEpoch).DayNumber + 11000).ToString("yyyy-MM-dd"), p["data"]!["birthDate"]!.GetValue<string>());
    }

    [Fact]
    public void What_a_read_gives_is_taken_back_by_the_writes()
    {
        var rig = UserRig();
        var tools = new IzTools(rig.Bridge);
        var id = rig.Phone.Seed("sessions", new JsonObject { ["trackerId"] = 1L, ["startAt"] = Minutes(2026, 12, 10, 1, 5), ["endAt"] = Minutes(2026, 12, 10, 7, 50) });
        var row = Records(JsonNode.Parse(tools.GetRecords(1, "2026-12-10", "2026-12-10"))!).Single()!;
        var (start, end) = (row["startAt"]!.GetValue<string>(), row["endAt"]!.GetValue<string>());

        var add = JsonNode.Parse(tools.AddSession(1, start, end))!;   // a night: the sleep field takes 7 hours
        Assert.True(add["result"]!.GetValue<string>() == "applied", add.ToJsonString());
        var added = rig.Phone.Table("sessions")[add["rowId"]!.GetValue<long>()];
        Assert.Equal("2026-12-10T01:05", added["startAt"]!.GetValue<string>());     // the phone's form: naive local

        var edit = JsonNode.Parse(tools.EditRecord("sessions", id, row["updatedAt"]!.GetValue<long>(), new JsonObject { ["startAt"] = "2026-12-10T00:35+03:00", ["endAt"] = end }))!;
        Assert.Equal("applied", edit["result"]!.GetValue<string>());
        Assert.Equal("2026-12-10T00:35", rig.Phone.Table("sessions")[id]["startAt"]!.GetValue<string>());
        Assert.Equal("2026-12-10T07:50", rig.Phone.Table("sessions")[id]["endAt"]!.GetValue<string>());

        // another offset is turned into the user's local time; the old form stays accepted
        var utc = JsonNode.Parse(tools.AddInstant(3, "2026-12-10T07:00+00:00", 250))!;
        Assert.Equal("applied", utc["result"]!.GetValue<string>());
        Assert.Equal("2026-12-10T10:00", rig.Phone.Table("instant_entries")[utc["rowId"]!.GetValue<long>()]["at"]!.GetValue<string>());
        Assert.Equal("applied", JsonNode.Parse(tools.AddInstant(3, "2026-12-10T11:00", 250))!["result"]!.GetValue<string>());

        // a day read as yyyy-MM-dd goes back as İz's epoch day (a day value; mood rows are not writable through the bridge)
        var value = rig.Phone.Seed("day_entries", new JsonObject { ["trackerId"] = 5L, ["epochDay"] = 20797L, ["value"] = 3.0 });
        var valueRow = Records(JsonNode.Parse(tools.GetRecords(5, "2026-12-10", "2026-12-10"))!).Single()!;
        Assert.Equal("2026-12-10", valueRow["epochDay"]!.GetValue<string>());
        var valueEdit = JsonNode.Parse(tools.EditRecord("day_entries", value, valueRow["updatedAt"]!.GetValue<long>(),
            new JsonObject { ["epochDay"] = valueRow["epochDay"]!.GetValue<string>(), ["value"] = 4.0 }))!;
        Assert.True(valueEdit["result"]!.GetValue<string>() == "applied", valueEdit.ToJsonString());
        Assert.Equal(20797L, rig.Phone.Table("day_entries")[value]["epochDay"]!.GetValue<long>());
    }

    [Fact]
    public void Reads_from_the_copy_keep_the_asked_days_as_the_phone_does()
    {
        var rig = UserRig();
        var inSession = rig.Phone.Seed("sessions", new JsonObject { ["trackerId"] = 2L, ["startAt"] = Minutes(2026, 12, 10, 12, 0), ["endAt"] = Minutes(2026, 12, 10, 12, 30) });
        rig.Phone.Seed("sessions", new JsonObject { ["trackerId"] = 2L, ["startAt"] = Minutes(2025, 11, 2, 12, 0), ["endAt"] = Minutes(2025, 11, 2, 12, 30) });
        rig.Phone.Seed("sessions", new JsonObject { ["trackerId"] = 2L, ["startAt"] = null, ["endAt"] = Minutes(2026, 12, 9, 23, 50) });   // its end's day
        rig.Phone.Seed("meal_items", new JsonObject { ["sessionId"] = inSession, ["position"] = 0, ["name"] = "Makarna" });
        rig.Phone.Seed("instant_entries", new JsonObject { ["trackerId"] = 3L, ["at"] = Minutes(2026, 12, 10, 10, 0), ["value"] = 250 });
        rig.Phone.Seed("instant_entries", new JsonObject { ["trackerId"] = 3L, ["at"] = Minutes(2026, 12, 11, 0, 10), ["value"] = 250 });
        // a stay at 01:30 local on the 18th is still the 17th in UTC: its day comes from its own offset
        rig.Phone.Seed("place_stays", new JsonObject { ["trackerId"] = 3L, ["startUtc"] = UtcMs(2026, 12, 9, 22, 30), ["endUtc"] = UtcMs(2026, 12, 10, 6, 0), ["zoneOffsetMin"] = 180, ["kind"] = "stay", ["source"] = "manual" });
        rig.Phone.Seed("place_stays", new JsonObject { ["trackerId"] = 3L, ["startUtc"] = UtcMs(2025, 6, 14, 9, 0), ["endUtc"] = UtcMs(2025, 6, 14, 10, 0), ["zoneOffsetMin"] = 180, ["kind"] = "stay", ["source"] = "manual" });
        rig.Phone.Seed("passive_samples", new JsonObject { ["trackerId"] = 3L, ["startUtc"] = UtcMs(2026, 12, 10, 21, 30), ["endUtc"] = UtcMs(2026, 12, 10, 21, 40), ["zoneOffsetMin"] = 180, ["kind"] = "screen_on" });   // 00:30 on the 19th
        rig.Bridge.RefreshSnapshot();
        rig.Phone.Connected = false;
        var tools = new IzTools(rig.Bridge);

        var meals = Records(JsonNode.Parse(tools.GetRecords(2, "2026-12-10", "2026-12-10"))!);
        Assert.Equal(["sessions", "meal_items"], meals.Select(r => r!["table"]!.GetValue<string>()).ToArray());
        Assert.Equal(inSession, meals[0]!["id"]!.GetValue<long>());
        Assert.Single(Records(JsonNode.Parse(tools.GetRecords(2, "2026-12-09", "2026-12-09"))!));

        var other = Records(JsonNode.Parse(tools.GetRecords(3, "2026-12-10", "2026-12-10"))!);
        Assert.Equal(["instant_entries", "place_stays"], other.Select(r => r!["table"]!.GetValue<string>()).Order().ToArray());
        Assert.Equal(["instant_entries", "passive_samples"], Records(JsonNode.Parse(tools.GetRecords(3, "2026-12-11", "2026-12-11"))!)
            .Select(r => r!["table"]!.GetValue<string>()).Order().ToArray());

        // get_day from the copy has the day's sessions and instants too
        var day = JsonNode.Parse(tools.GetDay("2026-12-10"))!;
        Assert.Equal("snapshot", day["from"]!.GetValue<string>());
        var tables = day["data"]!["records"]!.AsArray().Select(r => r!["table"]!.GetValue<string>()).ToArray();
        Assert.Contains("sessions", tables);
        Assert.Contains("instant_entries", tables);
        Assert.Contains("meal_items", tables);
        Assert.Equal(2, day["data"]!["records"]!.AsArray().Count(r => r!["table"]!.GetValue<string>() is "sessions" or "instant_entries"));
    }

    [Fact]
    public void The_descriptions_say_local_time_and_what_updatedAt_is()
    {
        string Text(MethodInfo m) => string.Join(" ", new[] { m.GetCustomAttribute<System.ComponentModel.DescriptionAttribute>()?.Description }
            .Concat(m.GetParameters().Select(p => p.GetCustomAttribute<System.ComponentModel.DescriptionAttribute>()?.Description)));
        var tools = typeof(IzTools).GetMethods().Where(m => m.GetCustomAttribute<McpServerToolAttribute>() != null).ToDictionary(m => m.GetCustomAttribute<McpServerToolAttribute>()!.Name!);
        foreach (var name in new[] { "get_records", "get_day", "add_session", "add_instant", "correct_passive", "edit_record" })
            Assert.Contains("yerel saat", Text(tools[name]));
        foreach (var name in new[] { "get_records", "edit_record" })
            Assert.Contains("sürüm damgası", Text(tools[name]));
    }
}
