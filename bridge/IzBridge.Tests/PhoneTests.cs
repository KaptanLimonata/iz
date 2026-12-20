using System.IO.Compression;
using System.Net;
using System.Net.Http.Headers;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using IzBridge.Core;
using IzBridge.Http;
using IzBridge.Mcp;
using IzBridge.Phone;
using IzBridge.Storage;
using Microsoft.AspNetCore.Builder;
using Xunit;

namespace IzBridge.Tests;

/// <summary>Builds the body İz sends in one round (claude-bridge.md section 7, "Eşitleme turu").</summary>
public static class Round
{
    public static JsonObject Of(FakePhone phone, IEnumerable<WriteResult>? results = null, bool withBackup = true, string? sha = null, params long[] days) =>
        WithCatalog(phone, results, withBackup, sha, false, days);

    /// <summary>A round that also carries the catalog (the provider's <c>foods</c> answer) when [catalog] is true; its digest always.</summary>
    public static JsonObject WithCatalog(FakePhone phone, IEnumerable<WriteResult>? results = null, bool withBackup = true, string? sha = null, bool catalog = true, params long[] days)
    {
        // İz builds the round on the phone itself: the fake provider answers whether or not the cable is in
        var wasConnected = phone.Connected;
        phone.Connected = true;
        var backup = JsonNode.Parse(phone.Read(ProviderContract.Backup))!.AsObject();
        var dayAnswers = days.Select(d => JsonNode.Parse(phone.Read(ProviderContract.Day(d)))).ToArray();
        var foods = JsonNode.Parse(phone.Read(ProviderContract.Foods))!.AsObject();
        phone.Connected = wasConnected;
        var body = new JsonObject
        {
            ["backupSha256"] = sha ?? Sha(backup),
            ["days"] = new JsonArray(dayAnswers),
            ["results"] = JsonSerializer.SerializeToNode(results ?? [], ProviderContract.Json),
        };
        if (withBackup) body["backup"] = backup;
        else body["status"] = backup["status"]!.DeepClone();
        body["catalogSha256"] = Sha(foods);
        if (catalog) body["catalog"] = foods;
        return body;
    }

    /// <summary>A stand-in for İz's digest of the backup without its status part.</summary>
    public static string Sha(JsonObject backup)
    {
        var c = (JsonObject)backup.DeepClone();
        c.Remove("status");
        return Convert.ToHexStringLower(System.Security.Cryptography.SHA256.HashData(Encoding.UTF8.GetBytes(c.ToJsonString())));
    }

    /// <summary>İz applying the ops of an answer through the provider's apply path, returning their results.</summary>
    public static List<WriteResult> Apply(FakePhone phone, SyncAnswer answer) =>
        answer.Ops.Select(op => new PhoneClient(phone).Apply(op)).ToList();

    public static SyncAnswer Sync(Rig rig, JsonObject body) => rig.Bridge.Sync(SyncRound.Parse(body));
}

/// <summary>
/// The phone entry (claude-bridge.md section 7, "Bilgisayar tarafı", "Kimlik doğrulama"): a third loopback entry
/// that takes only <c>POST /phone/sync</c> with the phone key and Serve's identity header; the other keys do not pass
/// there and the phone key does not pass elsewhere; a body over syncMaxBytes is 413.
/// </summary>
public class PhoneEntryTests : IAsyncLifetime
{
    private const int MaxBytes = 2 * 1024 * 1024;
    private WebApplication _app = null!;
    private Uri _local = null!, _duet = null!, _phone = null!;
    private readonly Rig _rig = new();
    private readonly List<string> _access = [];
    private readonly DuetConfig _cfg = DuetConfig.Parse("""{"allowedCidrs":["160.79.104.0/21"],"clientIpHeader":"X-Forwarded-For","funnelPort":443}""", _ => { });
    private DataStore Store => _rig.Store;

    public async Task InitializeAsync()
    {
        Store.SetToken("phone", "phone-secret");
        _app = BridgeHost.Build(new EntryOptions(0, 0, "local-secret", () => Store.GetOrCreateToken("duet"), _cfg,
            PhonePort: 0, PhoneToken: () => Store.PhoneOff ? null : Store.ReadToken("phone"), SyncMaxBytes: MaxBytes), _rig.Bridge, l => { lock (_access) _access.Add(l); });
        await _app.StartAsync();
        var urls = _app.Urls.Select(u => new Uri(u)).ToArray();
        (_local, _duet, _phone) = (urls[0], urls[1], urls[2]);
    }

    public async Task DisposeAsync() => await _app.DisposeAsync();

    private static byte[] Gzip(string s)
    {
        using var ms = new MemoryStream();
        using (var gz = new GZipStream(ms, CompressionLevel.Fastest)) gz.Write(Encoding.UTF8.GetBytes(s));
        return ms.ToArray();
    }

    private async Task<(HttpStatusCode Code, string Body)> Sync(string? token, string? login = "someone@example.com", byte[]? body = null, string path = "/phone/sync", Uri? at = null, bool chunked = false)
    {
        using var http = new HttpClient();
        body ??= Gzip(Round.Of(_rig.Phone).ToJsonString());
        HttpContent content = chunked ? new StreamContent(new UnknownLength(body)) : new ByteArrayContent(body);
        content.Headers.ContentType = new MediaTypeHeaderValue("application/json");
        content.Headers.ContentEncoding.Add("gzip");
        var req = new HttpRequestMessage(HttpMethod.Post, new Uri(at ?? _phone, path)) { Content = content };
        if (token != null) req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", token);
        if (login != null) req.Headers.Add("Tailscale-User-Login", login);
        var res = await http.SendAsync(req);
        return (res.StatusCode, await res.Content.ReadAsStringAsync());
    }

    private static async Task<HttpStatusCode> Mcp(Uri at, string token, string? forwardedFor = null)
    {
        using var http = new HttpClient();
        var req = new HttpRequestMessage(HttpMethod.Post, new Uri(at, "/mcp"))
        {
            Content = new StringContent("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"t","version":"1"}}}""", Encoding.UTF8, "application/json"),
        };
        req.Headers.Accept.ParseAdd("application/json");
        req.Headers.Accept.ParseAdd("text/event-stream");
        req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", token);
        req.Headers.Add("Tailscale-User-Login", "someone@example.com");
        if (forwardedFor != null) req.Headers.Add("X-Forwarded-For", forwardedFor);
        return (await http.SendAsync(req)).StatusCode;
    }

    [Fact]
    public async Task Only_the_phone_key_passes_the_phone_entry_and_only_there()
    {
        var duet = Store.GetOrCreateToken("duet");
        Assert.Equal(HttpStatusCode.Unauthorized, (await Sync(null)).Code);
        Assert.Equal(HttpStatusCode.Unauthorized, (await Sync("wrong")).Code);
        Assert.Equal(HttpStatusCode.Unauthorized, (await Sync("local-secret")).Code);
        Assert.Equal(HttpStatusCode.Unauthorized, (await Sync(duet)).Code);
        Assert.Equal(HttpStatusCode.OK, (await Sync("phone-secret")).Code);
        Assert.Equal(HttpStatusCode.Unauthorized, await Mcp(_local, "phone-secret"));
        Assert.Equal(HttpStatusCode.Unauthorized, await Mcp(_duet, "phone-secret", "160.79.104.10"));
        Assert.Equal(HttpStatusCode.OK, await Mcp(_local, "local-secret"));
    }

    [Fact]
    public async Task Without_Serves_identity_header_the_answer_is_403()
    {
        Assert.Equal(HttpStatusCode.Forbidden, (await Sync("phone-secret", login: null)).Code);
        Assert.Equal(HttpStatusCode.Forbidden, (await Sync("phone-secret", login: "")).Code);
        Assert.Equal(HttpStatusCode.Unauthorized, (await Sync("wrong", login: null)).Code);   // the key is checked first
    }

    [Fact]
    public async Task A_body_over_the_limit_is_413_with_or_without_its_length()
    {
        var big = new byte[MaxBytes + 1];
        Assert.Equal(HttpStatusCode.RequestEntityTooLarge, (await Sync("phone-secret", body: big)).Code);
        Assert.Equal(HttpStatusCode.RequestEntityTooLarge, (await Sync("phone-secret", body: big, chunked: true)).Code);
        Assert.Equal(0, _rig.Bridge.QueueLength);
        Assert.Null(Store.LoadSnapshot());
    }

    [Fact]
    public async Task A_body_over_Kestrels_own_default_limit_but_under_syncMaxBytes_is_read()
    {
        // Kestrel refuses bodies over 30,000,000 bytes by default; the phone entry raises it to syncMaxBytes
        await _app.DisposeAsync();
        _app = BridgeHost.Build(new EntryOptions(0, 0, "local-secret", () => null, _cfg, PhonePort: 0, PhoneToken: () => "phone-secret", SyncMaxBytes: 50 * 1024 * 1024), _rig.Bridge);
        await _app.StartAsync();
        _phone = new Uri(_app.Urls.ToArray()[2]);
        var body = Round.Of(_rig.Phone);
        body["padding"] = new string('x', 31_000_000);
        var raw = Encoding.UTF8.GetBytes(body.ToJsonString());
        using var http = new HttpClient();
        var req = new HttpRequestMessage(HttpMethod.Post, new Uri(_phone, "/phone/sync")) { Content = new ByteArrayContent(raw) };
        req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", "phone-secret");
        req.Headers.Add("Tailscale-User-Login", "someone@example.com");
        Assert.Equal(HttpStatusCode.OK, (await http.SendAsync(req)).StatusCode);
    }

    [Fact]
    public async Task The_phone_entry_serves_no_MCP_and_the_other_entries_no_sync()
    {
        Assert.Equal(HttpStatusCode.NotFound, await Mcp(_phone, "phone-secret"));
        Assert.Equal(HttpStatusCode.NotFound, (await Sync("phone-secret", path: "/phone/other")).Code);
        Assert.NotEqual(HttpStatusCode.OK, (await Sync("local-secret", at: _local)).Code);
        Assert.NotEqual(HttpStatusCode.OK, (await Sync("phone-secret", at: _local)).Code);
        Assert.Null(Store.LoadSnapshot());
    }

    [Fact]
    public async Task A_malformed_round_is_400_and_changes_nothing()
    {
        Assert.Equal(HttpStatusCode.BadRequest, (await Sync("phone-secret", body: Gzip("{\"days\":[]}"))).Code);
        Assert.Equal(HttpStatusCode.BadRequest, (await Sync("phone-secret", body: Encoding.UTF8.GetBytes("not gzip"))).Code);
        Assert.Null(Store.LoadSnapshot());
    }

    [Fact]
    public async Task With_the_identity_header_check_off_a_round_without_it_passes()
    {
        // only a trial without Serve turns it off (İz on the emulator, reaching 10.0.2.2)
        await _app.DisposeAsync();
        _app = BridgeHost.Build(new EntryOptions(0, 0, "local-secret", () => null, _cfg, PhonePort: 0, PhoneToken: () => "phone-secret",
            PhoneRequireIdentityHeader: false, SyncMaxBytes: MaxBytes), _rig.Bridge);
        await _app.StartAsync();
        _phone = new Uri(_app.Urls.ToArray()[2]);
        Assert.Equal(HttpStatusCode.OK, (await Sync("phone-secret", login: null)).Code);
        Assert.Equal(HttpStatusCode.Unauthorized, (await Sync("wrong", login: null)).Code);
    }

    [Fact]
    public async Task Phone_off_refuses_even_the_right_key()
    {
        Store.SetPhoneOff(true);
        Assert.Equal(HttpStatusCode.Unauthorized, (await Sync("phone-secret")).Code);
        Store.SetPhoneOff(false);
        Assert.Equal(HttpStatusCode.OK, (await Sync("phone-secret")).Code);
    }

    [Fact]
    public async Task A_round_answers_ops_sha_and_acks_and_the_access_log_has_no_key_login_or_content()
    {
        var (code, body) = await Sync("phone-secret");
        Assert.Equal(HttpStatusCode.OK, code);
        var answer = JsonNode.Parse(body)!;
        Assert.NotNull(answer["ops"]!.AsArray());
        Assert.Equal(64, answer["backupSha256"]!.GetValue<string>().Length);
        Assert.NotNull(answer["ackedResults"]!.AsArray());
        await Sync("wrong");
        string[] lines;
        lock (_access) lines = _access.ToArray();
        Assert.Contains("phone 127.0.0.1 sync 200", lines);
        Assert.Contains("phone 127.0.0.1 sync 401", lines);
        Assert.DoesNotContain(lines, l => l.Contains("phone-secret") || l.Contains("someone@") || l.Contains("wrong") || l.Contains("backup"));
    }

    [Fact]
    public async Task A_tool_write_reaches_the_phone_in_a_round_and_its_result_comes_back_on_the_next_read()
    {
        // the bridge's own flow with a fake phone client over HTTP
        Assert.All(_app.Urls, u => Assert.StartsWith("http://127.0.0.1:", u));
        _rig.Phone.Connected = false;
        Assert.Equal(HttpStatusCode.OK, (await Sync("phone-secret")).Code);          // the first round brings the snapshot
        var tools = new IzTools(_rig.Bridge);
        var add = JsonNode.Parse(tools.AddSession(2, "2026-12-17T08:00", "2026-12-17T08:30", "kahvaltı"))!;
        Assert.Equal("queued", add["result"]!.GetValue<string>());
        var (code, body) = await Sync("phone-secret");
        Assert.Equal(HttpStatusCode.OK, code);
        var answer = JsonSerializer.Deserialize<SyncAnswer>(body, ProviderContract.Json)!;
        Assert.Equal(add["requestId"]!.GetValue<string>(), answer.Ops.Single().RequestId);
        _rig.Phone.Connected = true;
        var results = Round.Apply(_rig.Phone, answer);
        _rig.Phone.Connected = false;
        (code, body) = await Sync("phone-secret", body: Gzip(Round.Of(_rig.Phone, results).ToJsonString()));
        Assert.Equal([add["requestId"]!.GetValue<string>()], JsonNode.Parse(body)!["ackedResults"]!.AsArray().Select(n => n!.GetValue<string>()));
        Assert.Empty(JsonNode.Parse(body)!["ops"]!.AsArray());
        Assert.Contains(_rig.Phone.Table("sessions").Values, r => r["note"]!.GetValue<string>() == "kahvaltı" && r["addedBy"]!.GetValue<string>() == "claude");
        var read = JsonNode.Parse(tools.ListTrackers())!;
        Assert.Equal("snapshot", read["from"]!.GetValue<string>());
        var queued = read["queuedResults"]!.AsArray().Single()!;
        Assert.Equal((add["requestId"]!.GetValue<string>(), "applied"), (queued["requestId"]!.GetValue<string>(), queued["result"]!.GetValue<string>()));
    }

    /// <summary>A stream that hides its length, so the client sends the body chunked (no Content-Length).</summary>
    private sealed class UnknownLength(byte[] data) : MemoryStream(data)
    {
        public override bool CanSeek => false;
    }
}

/// <summary>
/// The round and the queue (claude-bridge.md section 7, "Eşitleme turu", "Yedek ve çakışma kuralları bu yolda"):
/// the snapshot, the days and the day's full backup come from the round; edits take their operation backup from the
/// snapshot and carry it as expectedBefore; results leave the queue once; undo takes updatedAt from the snapshot.
/// </summary>
public class PhoneRoundTests
{
    private static Rig Offline(out long sessionId)
    {
        var rig = new Rig();
        sessionId = rig.SeedMeal();
        rig.Phone.Connected = false;
        return rig;
    }

    private static void FirstRound(Rig rig) => Round.Sync(rig, Round.Of(rig.Phone));

    private static long UpdatedAt(Rig rig, long id) => rig.Phone.Table("sessions")[id]["updatedAt"]!.GetValue<long>();

    /// <summary>A kept day answer that still carries <c>heartRate</c> and <c>relations.heart</c>: until the next round
    /// replaces it, <c>get_day</c> leaves both out (tracking.md section 1, "Nabız İz'de yoktur").</summary>
    [Fact]
    public void A_day_kept_from_before_the_update_leaves_heart_rate_out()
    {
        var rig = Offline(out _);
        rig.Store.SaveDays([new JsonObject
        {
            ["day"] = 20439L, ["heartRate"] = new JsonObject { ["count"] = 2, ["min"] = 52, ["max"] = 61 },
            ["relations"] = new JsonObject { ["heart"] = new JsonObject { ["minBpm"] = 52 }, ["steps"] = 6400 },
        }]);
        var day = JsonNode.Parse(new IzTools(rig.Bridge).GetDay("2025-12-17"))!;
        Assert.Equal("sync", day["from"]!.GetValue<string>());
        Assert.False(day["data"]!.AsObject().ContainsKey("heartRate"));
        Assert.False(day["data"]!["relations"]!.AsObject().ContainsKey("heart"));
        Assert.Equal(6400, day["data"]!["relations"]!["steps"]!.GetValue<int>());
    }

    [Fact]
    public void A_round_writes_the_snapshot_with_its_digest_and_the_days()
    {
        var rig = Offline(out _);
        var body = Round.Of(rig.Phone, days: [20439, 20440]);
        var answer = Round.Sync(rig, body);
        Assert.Equal(body["backupSha256"]!.GetValue<string>(), answer.BackupSha256);
        Assert.Equal(body["backupSha256"]!.GetValue<string>(), rig.Store.LoadSnapshotSha());
        Assert.Equal("öğle", JsonNode.Parse(rig.Store.LoadSnapshot()!.Value.Json)!["tables"]!["sessions"]![0]!["note"]!.GetValue<string>());
        var day = JsonNode.Parse(new IzTools(rig.Bridge).GetDay("2025-12-17"))!;   // epoch day 20439
        Assert.Equal("sync", day["from"]!.GetValue<string>());
        Assert.Equal("2025-12-17", day["data"]!["day"]!.GetValue<string>());   // days read as dates
        Assert.NotNull(day["computedAt"]);
        Assert.Equal("snapshot", JsonNode.Parse(new IzTools(rig.Bridge).GetDay("2025-12-01"))!["from"]!.GetValue<string>());
    }

    [Fact]
    public void A_round_without_the_backup_keeps_the_snapshot_and_takes_the_new_status()
    {
        var rig = Offline(out _);
        FirstRound(rig);
        var sha = rig.Store.LoadSnapshotSha()!;
        var body = Round.Of(rig.Phone, withBackup: false);
        body["status"]!["computedAt"] = "2026-12-17T13:00";
        Assert.Equal(sha, Round.Sync(rig, body).BackupSha256);
        Assert.Equal("2026-12-17T13:00", JsonNode.Parse(rig.Store.LoadSnapshot()!.Value.Json)!["status"]!["computedAt"]!.GetValue<string>());
        // the bridge's digest differs (it lost its snapshot, say): it answers its own, so İz sends the backup next time
        var other = Round.Of(rig.Phone, withBackup: false, sha: new string('0', 64));
        Assert.Equal(sha, Round.Sync(rig, other).BackupSha256);
    }

    [Fact]
    public void An_edit_without_the_row_in_the_snapshot_or_with_another_updatedAt_is_refused_and_not_queued()
    {
        var rig = Offline(out var id);
        var noSnapshot = rig.Bridge.Submit(new WriteRequest(Bridge.NewRequestId(), "update", "sessions", id, UpdatedAt(rig, id), new JsonObject { ["note"] = "x" }));
        Assert.Equal("rejected", noSnapshot.Result);
        Assert.Contains("kopya eski", noSnapshot.Message);
        FirstRound(rig);
        var stale = rig.Bridge.Submit(new WriteRequest(Bridge.NewRequestId(), "delete", "sessions", id, UpdatedAt(rig, id) - 1, null));
        Assert.Equal("rejected", stale.Result);
        Assert.Contains("kopya eski", stale.Message);
        var gone = rig.Bridge.Submit(new WriteRequest(Bridge.NewRequestId(), "delete", "sessions", 999, 1, null));
        Assert.Equal("rejected", gone.Result);
        Assert.Equal(0, rig.Bridge.QueueLength);
    }

    [Fact]
    public void An_edit_takes_its_operation_backup_from_the_snapshot_and_carries_it_as_expectedBefore()
    {
        var rig = Offline(out var id);
        FirstRound(rig);
        var req = new WriteRequest(Bridge.NewRequestId(), "delete", "sessions", id, UpdatedAt(rig, id), null);
        Assert.Equal("queued", rig.Bridge.Submit(req).Result);
        var saved = rig.Store.FindOpBackup(req.RequestId)!;
        Assert.Equal("öğle", saved.Before!["note"]!.GetValue<string>());
        Assert.Equal(2, saved.Children!["meal_items"]!.AsArray().Count);
        var queued = rig.Store.LoadQueue().Single();
        Assert.True(JsonNode.DeepEquals(saved.Before, queued.ExpectedBefore!["row"]));
        Assert.True(JsonNode.DeepEquals(saved.Children, queued.ExpectedBefore!["children"]));
        rig.Phone.Connected = true;
        Assert.True(JsonNode.DeepEquals(JsonNode.Parse(rig.Phone.Read(ProviderContract.Row("sessions", id))), queued.ExpectedBefore), "the same shape as İz's row path");
    }

    [Fact]
    public void ExpectedBefore_lists_meal_items_as_the_row_path_does_by_position()
    {
        var rig = new Rig();
        var id = rig.Phone.Seed("sessions", new JsonObject { ["trackerId"] = 2, ["startAt"] = 100, ["endAt"] = 120, ["note"] = "akşam" });
        // the later item (higher id) comes first in the meal: the backup lists by id, İz's row path by position
        rig.Phone.Seed("meal_items", new JsonObject { ["sessionId"] = id, ["position"] = 1, ["foodKey"] = "ayran", ["unit"] = "su_bardagi", ["quantity"] = 1 });
        rig.Phone.Seed("meal_items", new JsonObject { ["sessionId"] = id, ["position"] = 0, ["foodKey"] = "makarna", ["unit"] = "tabak", ["quantity"] = 1 });
        rig.Phone.Connected = false;
        FirstRound(rig);
        rig.Bridge.Submit(new WriteRequest(Bridge.NewRequestId(), "delete", "sessions", id, UpdatedAt(rig, id), null));
        rig.Phone.Connected = true;
        Assert.True(JsonNode.DeepEquals(JsonNode.Parse(rig.Phone.Read(ProviderContract.Row("sessions", id))), rig.Store.LoadQueue().Single().ExpectedBefore));
    }

    [Fact]
    public void The_profile_row_is_found_in_the_snapshot_by_its_fixed_id()
    {
        var rig = new Rig();
        rig.Phone.Seed("profile", new JsonObject { ["id"] = 1L, ["birthDate"] = 10000, ["heightCm"] = 180.0 });
        rig.Phone.Connected = false;
        FirstRound(rig);
        var at = rig.Phone.Table("profile")[1]["updatedAt"]!.GetValue<long>();
        var set = JsonNode.Parse(new IzTools(rig.Bridge).SetProfile(at, heightCm: 181))!;
        Assert.Equal("queued", set["result"]!.GetValue<string>());
    }

    [Fact]
    public void An_operation_backup_that_cannot_be_written_keeps_the_request_out_of_the_queue()
    {
        var rig = new Rig(store => new FailingBackups(store));
        var id = rig.SeedMeal();
        rig.Phone.Connected = false;
        FirstRound(rig);
        var res = rig.Bridge.Submit(new WriteRequest(Bridge.NewRequestId(), "update", "sessions", id, UpdatedAt(rig, id), new JsonObject { ["note"] = "x" }));
        Assert.Equal("rejected", res.Result);
        Assert.Equal(0, rig.Bridge.QueueLength);
    }

    [Fact]
    public void Ops_go_out_with_the_round_and_their_results_leave_the_queue_once()
    {
        var rig = Offline(out var id);
        FirstRound(rig);
        var add = rig.Bridge.Submit(rig.Insert("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 1, ["value"] = 250, ["addedBy"] = "claude" }));
        var edit = rig.Bridge.Submit(new WriteRequest(Bridge.NewRequestId(), "update", "sessions", id, UpdatedAt(rig, id), new JsonObject { ["note"] = "akşam" }));
        var answer = Round.Sync(rig, Round.Of(rig.Phone));
        Assert.Equal([add.RequestId, edit.RequestId], answer.Ops.Select(o => o.RequestId));
        Assert.Equal(2, rig.Bridge.QueueLength);                 // they stay until their results come
        rig.Phone.Connected = true;                               // İz applies them (the fake phone is İz)
        var results = Round.Apply(rig.Phone, answer);
        rig.Phone.Connected = false;
        Assert.Empty(Round.Sync(rig, Round.Of(rig.Phone)).AckedResults);   // a round whose answer got lost: no results yet
        var next = Round.Sync(rig, Round.Of(rig.Phone, results));
        Assert.Equal([add.RequestId, edit.RequestId], next.AckedResults);
        Assert.Empty(next.Ops);
        Assert.Equal(0, rig.Bridge.QueueLength);
        Assert.Equal("akşam", rig.Phone.Table("sessions")[id]["note"]!.GetValue<string>());
        // İz sends the results again until it sees them acked: acked again, reported once
        Assert.Equal([add.RequestId, edit.RequestId], Round.Sync(rig, Round.Of(rig.Phone, results)).AckedResults);
        var read = JsonNode.Parse(new IzTools(rig.Bridge).ListTrackers())!;
        Assert.Equal(2, read["queuedResults"]!.AsArray().Count);
        Assert.Null(JsonNode.Parse(new IzTools(rig.Bridge).ListTrackers())!["queuedResults"]);
    }

    [Fact]
    public void A_lost_answer_sends_the_same_ops_again()
    {
        var rig = Offline(out _);
        FirstRound(rig);
        var add = rig.Bridge.Submit(rig.Insert("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 1, ["value"] = 250 }));
        Round.Sync(rig, Round.Of(rig.Phone));
        Assert.Equal([add.RequestId], Round.Sync(rig, Round.Of(rig.Phone)).Ops.Select(o => o.RequestId));
    }

    [Fact]
    public void At_most_syncMaxOps_go_out_in_one_round()
    {
        var rig = new Rig();
        rig.Bridge = new Bridge(new PhoneClient(rig.Phone), rig.Store, rig.Store, new BridgeConfig { SyncMaxOps = 2 }, rig.Clock);
        rig.Phone.Connected = false;
        Round.Sync(rig, Round.Of(rig.Phone));
        for (var i = 0; i < 3; i++) rig.Bridge.Submit(rig.Insert("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = i, ["value"] = 250 }));
        Assert.Equal(2, Round.Sync(rig, Round.Of(rig.Phone)).Ops.Count);
    }

    [Fact]
    public void The_days_full_backup_is_written_from_the_round_before_the_first_op_goes_out()
    {
        var rig = Offline(out _);
        FirstRound(rig);
        Assert.Single(rig.Events, "fullbackup");                  // there was none at all: the weekly rule takes one
        rig.Clock.Now = rig.Clock.Now.AddDays(1);
        FirstRound(rig);
        Assert.Single(rig.Events, "fullbackup");                  // a day without writes needs none
        rig.Bridge.Submit(rig.Insert("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 1, ["value"] = 250 }));
        Assert.Single(Round.Sync(rig, Round.Of(rig.Phone, withBackup: false)).Ops);
        Assert.Equal(2, rig.Events.Count(e => e == "fullbackup"));
        Assert.Equal(rig.Store.LoadSnapshot()!.Value.Json, rig.Store.LoadFullBackup("full-2026-12-18"));
        Round.Sync(rig, Round.Of(rig.Phone, withBackup: false));
        Assert.Equal(2, rig.Events.Count(e => e == "fullbackup"));   // once a day
    }

    [Fact]
    public void When_the_days_full_backup_cannot_be_written_no_op_goes_out()
    {
        var rig = new Rig(store => new FailingFullBackups(store));
        rig.Phone.Connected = false;
        Round.Sync(rig, Round.Of(rig.Phone));
        rig.Bridge.Submit(rig.Insert("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 1, ["value"] = 250 }));
        Assert.Empty(Round.Sync(rig, Round.Of(rig.Phone)).Ops);
        Assert.Equal(1, rig.Bridge.QueueLength);
    }

    [Fact]
    public void The_same_request_over_USB_and_over_the_tailnet_is_applied_once_and_reported_once()
    {
        var rig = Offline(out _);
        FirstRound(rig);
        var add = rig.Bridge.Submit(rig.Insert("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 1, ["value"] = 250 }));
        var answer = Round.Sync(rig, Round.Of(rig.Phone));        // out over the tailnet
        rig.Phone.Connected = true;
        var results = Round.Apply(rig.Phone, answer);              // İz applies it ...
        Assert.Equal(1, rig.Bridge.DrainQueue());                  // ... and the cable comes in before the next round
        rig.Phone.Connected = false;
        Assert.Equal([add.RequestId], Round.Sync(rig, Round.Of(rig.Phone, results)).AckedResults);
        Assert.Equal(1, rig.Phone.Applied);
        Assert.Single(rig.Phone.Table("instant_entries"));
        Assert.Single(JsonNode.Parse(new IzTools(rig.Bridge).ListTrackers())!["queuedResults"]!.AsArray());
    }

    [Fact]
    public void An_insert_applied_over_the_tailnet_can_be_undone_and_the_undo_takes_updatedAt_from_the_snapshot()
    {
        var rig = Offline(out _);
        FirstRound(rig);
        var add = rig.Bridge.Submit(rig.Insert("instant_entries", new JsonObject { ["trackerId"] = 3, ["at"] = 1, ["value"] = 250 }));
        var answer = Round.Sync(rig, Round.Of(rig.Phone));
        rig.Phone.Connected = true;
        var results = Round.Apply(rig.Phone, answer);
        rig.Phone.Connected = false;
        Round.Sync(rig, Round.Of(rig.Phone, results));             // the snapshot now has the new row
        var rowId = results.Single().RowId!.Value;
        var undo = rig.Bridge.Undo(add.RequestId);
        Assert.Equal("queued", undo.Result);
        var op = rig.Store.LoadQueue().Single();
        Assert.Equal(("delete", rowId), (op.Op, op.RowId!.Value));
        Assert.Equal(rig.Phone.Table("instant_entries")[rowId]["updatedAt"]!.GetValue<long>(), op.ExpectedUpdatedAt);
        // once its result comes, the operation counts as undone
        answer = Round.Sync(rig, Round.Of(rig.Phone));
        rig.Phone.Connected = true;
        results = Round.Apply(rig.Phone, answer);
        rig.Phone.Connected = false;
        Round.Sync(rig, Round.Of(rig.Phone, results));
        Assert.Empty(rig.Phone.Table("instant_entries"));
        Assert.Contains("zaten geri alındı", rig.Bridge.Undo(add.RequestId).Message);
    }

    [Fact]
    public void Off_the_cable_the_catalog_of_the_last_round_answers_find_foods_and_checks_meal_items()
    {
        var rig = Offline(out _);
        var tools = new IzTools(rig.Bridge);
        Assert.Empty(JsonNode.Parse(tools.FindFoods("makarna"))!["foods"]!.AsArray());   // no round has brought a catalog yet
        var body = Round.WithCatalog(rig.Phone);
        var answer = Round.Sync(rig, body);
        Assert.Equal(body["catalogSha256"]!.GetValue<string>(), answer.CatalogSha256);
        Assert.Equal("makarna", JsonNode.Parse(tools.FindFoods("makarna"))!["foods"]![0]!["key"]!.GetValue<string>());
        var add = JsonNode.Parse(tools.AddSession(2, "2026-12-17T08:00", "2026-12-17T08:30", "kahvaltı",
            [new MealItemArg("makarna", null, "tabak", 1.5, null)]))!;
        Assert.Equal("queued", add["result"]!.GetValue<string>());
        var bad = JsonNode.Parse(tools.AddSession(2, "2026-12-17T09:00", "2026-12-17T09:30", null, [new MealItemArg("yok", null, "tabak", 1, null)]))!;
        Assert.Equal("rejected", bad["result"]!.GetValue<string>());
        // a round without the catalog (İz saw the bridge's digest) keeps the one it has
        Assert.Equal(body["catalogSha256"]!.GetValue<string>(), Round.Sync(rig, Round.Of(rig.Phone)).CatalogSha256);
        Assert.Single(JsonNode.Parse(tools.FindFoods("makarna"))!["foods"]!.AsArray());
    }

    [Fact]
    public void Get_status_carries_the_rename_notice()
    {
        var rig = Offline(out _);
        FirstRound(rig);
        Assert.Null(JsonNode.Parse(new IzTools(rig.Bridge).GetStatus())!["phoneNotice"]);
        rig.Bridge.PhoneNotice = "yeniden eşleştir";
        Assert.Equal("yeniden eşleştir", JsonNode.Parse(new IzTools(rig.Bridge).GetStatus())!["phoneNotice"]!.GetValue<string>());
    }

    [Fact]
    public void The_round_and_its_answer_follow_the_contract()
    {
        Assert.Throws<FormatException>(() => SyncRound.Parse(JsonNode.Parse("""{"days":[],"results":[]}""")!));                        // no digest
        Assert.Throws<FormatException>(() => SyncRound.Parse(JsonNode.Parse($$"""{"backupSha256":"{{new string('a', 64)}}","days":[{"x":1}],"results":[]}""")!));   // a day without its day
        Assert.Throws<FormatException>(() => SyncRound.Parse(JsonNode.Parse($$"""{"backupSha256":"{{new string('a', 64)}}","days":[],"results":[{"requestId":"x","result":"applied"}]}""")!));
        var rig = Offline(out var id);
        FirstRound(rig);
        rig.Bridge.Submit(new WriteRequest(Bridge.NewRequestId(), "update", "sessions", id, UpdatedAt(rig, id), new JsonObject { ["note"] = "x" }));
        var json = JsonNode.Parse(Round.Sync(rig, Round.Of(rig.Phone)).ToJson())!;
        Assert.Equal(["ops", "backupSha256", "ackedResults", "catalogSha256"], json.AsObject().Select(p => p.Key));
        Assert.Equal(["requestId", "op", "table", "rowId", "expectedUpdatedAt", "values", "children", "expectedBefore"], json["ops"]![0]!.AsObject().Select(p => p.Key));
        // over USB the apply payload has no expectedBefore
        var usb = JsonSerializer.Serialize(new WriteRequest(Bridge.NewRequestId(), "delete", "sessions", 1, 1, null), ProviderContract.Json);
        Assert.DoesNotContain("expectedBefore", usb);
    }
}

/// <summary>A backup store whose full backups fail and whose operation backups work.</summary>
public sealed class FailingFullBackups(IBackupStore inner) : IBackupStore
{
    public void SaveOpBackup(OpBackup backup) => inner.SaveOpBackup(backup);
    public OpBackup? FindOpBackup(string requestId) => inner.FindOpBackup(requestId);
    public void SetOutcome(string requestId, string outcome) => inner.SetOutcome(requestId, outcome);
    public void SetUndone(string requestId, string undoRequestId) => inner.SetUndone(requestId, undoRequestId);
    public void SetUndoes(string undoRequestId, string requestId) => inner.SetUndoes(undoRequestId, requestId);
    public void SaveFullBackup(string backupJson) => throw new IOException("disk full");
    public DateOnly? LastFullBackupDay() => inner.LastFullBackupDay();
}

/// <summary>
/// <c>phone pair</c> and <c>phone off</c> (claude-bridge.md section 7, "Eşleştirme"): Tailscale is a fake process, the
/// phone the fake provider; no real <c>tailscale serve</c> runs and the user's Tailscale settings are not touched.
/// </summary>
public class PhoneControlTests
{
    private readonly DataStore _store = new(TestDirs.New(), new PlainProtector(), TimeProvider.System);
    private readonly FakePhone _phone = new();
    private readonly FakeTailscale _ts = new() { DnsName = "pc-test.tailnet-test.ts.net." };
    private readonly StringWriter _out = new();
    private readonly List<TimeSpan> _slept = [];

    private PhoneControl Control(BridgeConfig? cfg = null, int funnelPort = 443) =>
        new(_store, _ts, _phone, cfg ?? new BridgeConfig(), funnelPort, _out, _slept.Add);

    [Fact]
    public void Pair_opens_serve_writes_host_port_and_key_to_the_phone_and_shows_the_trial_round()
    {
        _store.SetToken("phone", "old");
        _store.SetPhoneOff(true);
        // the pair write clears İz's lastSyncAt and lastError; any time after it counts (the phone's clock may lag the PC's)
        _phone.PairAnswer = () => new JsonObject { ["paired"] = true, ["host"] = "pc-test.tailnet-test.ts.net", ["port"] = 8443,
            ["lastSyncAt"] = DateTimeOffset.UtcNow.AddMinutes(-3).ToUnixTimeMilliseconds(), ["lastError"] = null }.ToJsonString();
        Assert.Equal(0, Control().Pair());
        Assert.Contains("serve --bg --https=8443 http://127.0.0.1:47803", _ts.Calls);
        var written = JsonNode.Parse(_phone.PairWritten!)!;
        Assert.Equal("pc-test.tailnet-test.ts.net", written["host"]!.GetValue<string>());
        Assert.Equal(8443, written["port"]!.GetValue<int>());
        var key = written["key"]!.GetValue<string>();
        Assert.Equal(key, _store.ReadToken("phone"));
        Assert.NotEqual("old", key);
        Assert.True(Convert.FromBase64String(key.Replace('-', '+').Replace('_', '/') + "=").Length >= 32);
        Assert.False(_store.PhoneOff);
        Assert.Equal("pc-test.tailnet-test.ts.net", _store.PhoneHost);
        Assert.DoesNotContain(key, _out.ToString());
        Assert.DoesNotContain(key, File.ReadAllText(Path.Combine(_store.Root, "log.txt")));
        Assert.Contains("deneme turu", _out.ToString());
    }

    [Fact]
    public void Pair_waits_for_the_trial_round_and_reports_its_error()
    {
        var reads = 0;
        _phone.PairAnswer = () => ++reads < 3
            ? new JsonObject { ["paired"] = true, ["lastSyncAt"] = null, ["lastError"] = null }.ToJsonString()
            : new JsonObject { ["paired"] = true, ["lastSyncAt"] = null, ["lastError"] = "bağlanılamadı" }.ToJsonString();
        Assert.Equal(1, Control().Pair());
        Assert.Contains("bağlanılamadı", _out.ToString());
        Assert.Equal(2, _slept.Count);
    }

    [Fact]
    public void Pair_without_the_phone_on_USB_changes_nothing()
    {
        _store.SetToken("phone", "old");
        _phone.Connected = false;
        Assert.Equal(1, Control().Pair());
        Assert.Contains("USB", _out.ToString());
        Assert.DoesNotContain(_ts.Calls, c => c.StartsWith("serve", StringComparison.Ordinal));
        Assert.Equal("old", _store.ReadToken("phone"));
    }

    [Fact]
    public void Pair_whose_write_to_the_phone_fails_keeps_the_old_key()
    {
        _store.SetToken("phone", "old");
        _phone.FailPairWrite = true;
        Assert.Equal(1, Control().Pair());
        Assert.Equal("old", _store.ReadToken("phone"));
    }

    [Fact]
    public void Pair_refuses_a_serve_port_equal_to_the_funnel_port_and_a_signed_out_tailscale()
    {
        Assert.Equal(1, Control(new BridgeConfig { ServePort = 443 }).Pair());
        Assert.Contains("443", _out.ToString());
        _ts.State = "NeedsLogin";
        Assert.Equal(1, Control().Pair());
        Assert.Contains("tailscale up", _out.ToString());
        Assert.DoesNotContain(_ts.Calls, c => c.StartsWith("serve", StringComparison.Ordinal));
        Assert.Null(_phone.PairWritten);
    }

    [Fact]
    public void Phone_off_turns_serve_off_and_leaves_the_mark()
    {
        Assert.Equal(0, Control().Off());
        Assert.Contains("serve --https=8443 off", _ts.Calls);
        Assert.True(_store.PhoneOff);
        Assert.True(new DataStore(_store.Root, new PlainProtector(), TimeProvider.System).PhoneOff);
        _ts.Installed = false;
        Assert.Equal(0, Control().Off());                          // the mark is written even without Tailscale
        Assert.True(_store.PhoneOff);
    }

    [Fact]
    public void A_changed_tailnet_name_gives_the_rename_notice()
    {
        Assert.Null(Control().CheckName());                        // never paired
        _store.SetPhoneHost("pc-test.tailnet-test.ts.net");
        Assert.Null(Control().CheckName());
        _ts.DnsName = "pc-renamed.tailnet-test.ts.net.";
        Assert.Contains("phone pair", Control().CheckName());
    }
}

public class PhoneConfigTests
{
    [Fact]
    public void The_phone_numbers_are_read_with_their_ranges()
    {
        var d = new BridgeConfig();
        Assert.Equal((47803, 8443, 50 * 1024 * 1024, 50, true), (d.PhonePort, d.ServePort, d.SyncMaxBytes, d.SyncMaxOps, d.PhoneRequireIdentityHeader));
        var log = new List<string>();
        var c = BridgeConfig.Parse("""{"bridge":{"phonePort":47900,"servePort":10001,"syncMaxBytes":1048576,"syncMaxOps":5,"phoneRequireIdentityHeader":false}}""", log.Add);
        Assert.Equal((47900, 10001, 1048576, 5, false), (c.PhonePort, c.ServePort, c.SyncMaxBytes, c.SyncMaxOps, c.PhoneRequireIdentityHeader));
        Assert.Empty(log);
        var bad = BridgeConfig.Parse("""{"bridge":{"syncMaxBytes":1000,"syncMaxOps":0,"phoneRequireIdentityHeader":"no"}}""", log.Add);
        Assert.Equal((d.SyncMaxBytes, d.SyncMaxOps, true), (bad.SyncMaxBytes, bad.SyncMaxOps, bad.PhoneRequireIdentityHeader));
        Assert.Equal(3, log.Count);
    }

    [Fact]
    public void Pair_waits_and_reads_as_configured()
    {
        var d = new BridgeConfig();
        Assert.Equal((30, 2), (d.PairWaitSeconds, d.PairPollSeconds));
        var log = new List<string>();
        var c = BridgeConfig.Parse("""{"bridge":{"pairWaitSeconds":6,"pairPollSeconds":3}}""", log.Add);
        Assert.Equal((6, 3), (c.PairWaitSeconds, c.PairPollSeconds));
        var bad = BridgeConfig.Parse("""{"bridge":{"pairWaitSeconds":4,"pairPollSeconds":31}}""", log.Add);
        Assert.Equal((30, 2), (bad.PairWaitSeconds, bad.PairPollSeconds));
        Assert.Equal(2, log.Count);
        // phone pair reads every pairPollSeconds until pairWaitSeconds
        var store = new DataStore(TestDirs.New(), new PlainProtector(), TimeProvider.System);
        var slept = new List<TimeSpan>();
        var phone = new FakePhone { PairAnswer = () => """{"paired":true,"lastSyncAt":null,"lastError":null}""" };
        var o = new StringWriter();
        Assert.Equal(1, new PhoneControl(store, new FakeTailscale { DnsName = "pc-test.tailnet-test.ts.net." }, phone, c, 443, o, slept.Add).Pair());
        Assert.Equal([TimeSpan.FromSeconds(3), TimeSpan.FromSeconds(3)], slept);
        Assert.Contains("6 sn", o.ToString());
    }
}
