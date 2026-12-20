using System.Net;
using System.Net.Http.Headers;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json.Nodes;
using IzBridge.Core;
using IzBridge.Http;
using IzBridge.Storage;
using Xunit;

namespace IzBridge.Tests;

/// <summary>
/// The Claude connection in the bridge (claude-bridge.md section 7, "Claude bağlantısı İz'de"): the round's
/// <c>duetRequest</c> and <c>duetUrlSha256</c>, the answer's <c>duet</c> part, a request applied once, Funnel's real state
/// from <c>tailscale funnel status --json</c>, <c>duet-last</c>. Tailscale is a fake process: no real tunnel is opened.
/// </summary>
public class DuetLinkTests
{
    private const string Name = "my-pc.tailnet-x.ts.net";
    private static readonly DuetConfig Cfg443 = DuetConfig.Parse("""{"allowedCidrs":["160.79.104.0/21"],"clientIpHeader":"X-Forwarded-For","funnelPort":443}""", _ => { });

    private sealed class Setup
    {
        public readonly Rig Rig = new();
        public readonly FakeTailscale Ts = new();
        public DuetLink Link = null!;

        public Setup(DuetConfig? cfg = null, Action<FakeTailscale>? ts = null)
        {
            ts?.Invoke(Ts);
            Ts.FunnelPort = (cfg ?? Cfg443).FunnelPort;
            Link = new DuetLink(Rig.Store, Ts, cfg ?? Cfg443, 47802, Rig.Clock, checkMinutes: 10);
            Rig.Bridge.Duet = Link;
        }

        /// <summary>One round from İz with the Duet fields.</summary>
        public JsonObject Round(string? id = null, string? want = null, string? urlSha = null)
        {
            var body = IzBridge.Tests.Round.Of(Rig.Phone);
            if (id != null) body["duetRequest"] = new JsonObject { ["id"] = id, ["want"] = want };
            if (urlSha != null) body["duetUrlSha256"] = urlSha;
            return JsonNode.Parse(IzBridge.Tests.Round.Sync(Rig, body).ToJson())!.AsObject();
        }

        public string Key => Rig.Store.GetOrCreateToken("duet");
    }

    private static string Sha(string s) => Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes(s)));

    [Fact]
    public void On_opens_funnel_removes_the_mark_and_answers_the_url_with_the_key()
    {
        var x = new Setup();
        x.Rig.Store.SetDuetOff(true);
        var id = Guid.NewGuid().ToString();
        var duet = x.Round(id, "on")["duet"]!;
        Assert.Contains("funnel --bg --https=443 http://127.0.0.1:47802", x.Ts.Calls);
        Assert.False(x.Rig.Store.DuetOff);
        Assert.Equal(id, duet["request"]!["id"]!.GetValue<string>());
        Assert.Equal("done", duet["request"]!["result"]!.GetValue<string>());
        Assert.True(duet["open"]!.GetValue<bool>());
        Assert.Equal("on", duet["funnel"]!.GetValue<string>());          // read again after the request
        Assert.Equal($"https://{Name}/mcp/{x.Key}", duet["url"]!.GetValue<string>());
        Assert.Contains("duet on (phone): done", File.ReadAllText(Path.Combine(x.Rig.Store.Root, "log.txt")));
    }

    [Fact]
    public void On_another_funnel_port_the_url_has_the_port()
    {
        var x = new Setup(DuetConfig.Parse("""{"allowedCidrs":["160.79.104.0/21"],"clientIpHeader":"X-Forwarded-For","funnelPort":8443}""", _ => { }));
        var duet = x.Round(Guid.NewGuid().ToString(), "on")["duet"]!;
        Assert.Contains("funnel --bg --https=8443 http://127.0.0.1:47802", x.Ts.Calls);
        Assert.Equal($"https://{Name}:8443/mcp/{x.Key}", duet["url"]!.GetValue<string>());
    }

    [Fact]
    public void The_same_request_runs_no_command_the_second_time_and_answers_its_kept_result()
    {
        var x = new Setup();
        var id = Guid.NewGuid().ToString();
        x.Round(id, "on");
        var funnelCommands = x.Ts.Calls.Count(c => c.StartsWith("funnel --", StringComparison.Ordinal));
        x.Rig.Store.SetDuetOff(true);                                    // the computer's duet off after the phone's request
        var again = x.Round(id, "on")["duet"]!;
        Assert.Equal(funnelCommands, x.Ts.Calls.Count(c => c.StartsWith("funnel --", StringComparison.Ordinal)));
        Assert.Equal("done", again["request"]!["result"]!.GetValue<string>());
        Assert.True(x.Rig.Store.DuetOff);                                // the old request does not undo the later command
        Assert.False(again["open"]!.GetValue<bool>());
    }

    [Fact]
    public void Off_writes_the_mark_even_when_tailscale_is_gone()
    {
        var x = new Setup();
        x.Round(Guid.NewGuid().ToString(), "on");
        x.Ts.Installed = false;
        var duet = x.Round(Guid.NewGuid().ToString(), "off")["duet"]!;
        Assert.True(x.Rig.Store.DuetOff);
        Assert.Equal("tailscale", duet["request"]!["result"]!.GetValue<string>());
        Assert.False(duet["open"]!.GetValue<bool>());
        Assert.Null(duet["url"]);
        Assert.True(duet.AsObject().ContainsKey("url"));                // closed: url is null, not left out

        var y = new Setup();
        y.Round(Guid.NewGuid().ToString(), "on");
        var off = y.Round(Guid.NewGuid().ToString(), "off")["duet"]!;
        Assert.Contains("funnel --https=443 off", y.Ts.Calls);
        Assert.Equal("done", off["request"]!["result"]!.GetValue<string>());
        Assert.Equal("off", off["funnel"]!.GetValue<string>());
    }

    [Fact]
    public void Failures_answer_their_code_and_never_tailscale_s_text()
    {
        var signedOut = new Setup(ts: t => t.State = "NeedsLogin");
        Assert.Equal("tailscale", signedOut.Round(Guid.NewGuid().ToString(), "on")["duet"]!["request"]!["result"]!.GetValue<string>());
        Assert.DoesNotContain(signedOut.Ts.Calls, c => c.StartsWith("funnel --", StringComparison.Ordinal));

        var noRanges = new Setup(DuetConfig.Parse(null, _ => { }));
        Assert.Equal("ranges", noRanges.Round(Guid.NewGuid().ToString(), "on")["duet"]!["request"]!["result"]!.GetValue<string>());

        var refused = new Setup(ts: t => t.FunnelExit = 1);
        var answer = refused.Round(Guid.NewGuid().ToString(), "on");
        Assert.Equal("funnel", answer["duet"]!["request"]!["result"]!.GetValue<string>());
        foreach (var x in new[] { signedOut, noRanges, refused })
        {
            var text = x.Round()["duet"]!.ToJsonString() + answer.ToJsonString();
            Assert.DoesNotContain("not allowed", text);
            Assert.DoesNotContain("1.106.6", text);
            Assert.DoesNotContain("not allowed", File.ReadAllText(Path.Combine(x.Rig.Store.Root, "log.txt")));
        }
    }

    [Fact]
    public void Funnel_status_tells_on_from_off_and_an_unreadable_answer_is_unknown()
    {
        var x = new Setup(ts: t => t.FunnelOn = true);
        x.Link.Refresh();
        Assert.Equal("on", x.Link.Funnel);
        x.Ts.FunnelTarget = "http://127.0.0.1:9999";                     // pointed at another port: not the Duet entry
        x.Link.Refresh();
        Assert.Equal("off", x.Link.Funnel);
        x.Ts.FunnelOn = false;
        x.Link.Refresh();
        Assert.Equal("off", x.Link.Funnel);
        x.Ts.StatusOverride = "not json";
        x.Link.Refresh();
        Assert.Equal("unknown", x.Link.Funnel);
        x.Ts.StatusOverride = "fail";
        x.Link.Refresh();
        Assert.Equal("unknown", x.Link.Funnel);
        x.Ts.StatusOverride = null;
        x.Ts.FunnelOn = true;
        x.Ts.FunnelTarget = "http://127.0.0.1:47802";
        x.Ts.AllowOverride = false;                                      // served on the tailnet only, not Funnel
        x.Link.Refresh();
        Assert.Equal("off", x.Link.Funnel);
    }

    [Fact]
    public void The_url_is_left_out_while_İz_holds_it_and_comes_again_after_rotate_key()
    {
        var x = new Setup();
        var url = x.Round(Guid.NewGuid().ToString(), "on")["duet"]!["url"]!.GetValue<string>();
        var held = x.Round(urlSha: Sha(url))["duet"]!.AsObject();
        Assert.False(held.ContainsKey("url"));
        Assert.Null(held["request"]);
        new DuetControl(x.Rig.Store, x.Ts, Cfg443, 47802, new StringWriter()).RotateKey();
        var fresh = x.Round(urlSha: Sha(url))["duet"]!["url"]!.GetValue<string>();
        Assert.NotEqual(url, fresh);
        Assert.Equal($"https://{Name}/mcp/{x.Key}", fresh);
    }

    [Fact]
    public void The_state_is_read_at_start_when_the_mark_changes_and_every_check_interval()
    {
        var x = new Setup(ts: t => t.FunnelOn = true);
        int Reads() => x.Ts.Calls.Count(c => c == "funnel status --json");
        x.Link.Tick();                                                   // the first tick is the start
        Assert.Equal(1, Reads());
        x.Rig.Clock.Now += TimeSpan.FromMinutes(9);
        x.Link.Tick();
        Assert.Equal(1, Reads());
        x.Rig.Store.SetDuetOff(true);                                    // the computer's duet off
        x.Link.Tick();
        Assert.Equal(2, Reads());
        x.Rig.Clock.Now += TimeSpan.FromMinutes(10);
        x.Link.Tick();
        Assert.Equal(3, Reads());
        x.Round();                                                       // a round answers the last reading, it runs no process
        Assert.Equal(3, Reads());
    }

    [Fact]
    public void The_check_interval_comes_from_tracking_json_within_its_range()
    {
        var log = new List<string>();
        Assert.Equal(10, new BridgeConfig().DuetCheckMinutes);
        Assert.Equal(5, BridgeConfig.Parse("""{"bridge":{"duetCheckMinutes":5}}""", log.Add).DuetCheckMinutes);
        Assert.Equal(10, BridgeConfig.Parse("""{"bridge":{"duetCheckMinutes":61}}""", log.Add).DuetCheckMinutes);
        Assert.Single(log);
        var shipped = File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "tracking.json"));   // İz's file, copied beside the bridge
        Assert.Equal(10, BridgeConfig.Parse(shipped, e => throw new Xunit.Sdk.XunitException(e)).DuetCheckMinutes);
        Assert.NotNull(JsonNode.Parse(shipped)!["bridge"]!["duetCheckMinutes"]);
    }

    [Fact]
    public void A_round_s_duet_fields_follow_the_contract()
    {
        var x = new Setup();
        var body = Round.Of(x.Rig.Phone);
        body["duetRequest"] = new JsonObject { ["id"] = "not-a-uuid", ["want"] = "on" };
        Assert.Throws<FormatException>(() => SyncRound.Parse(body));
        body["duetRequest"] = new JsonObject { ["id"] = Guid.NewGuid().ToString(), ["want"] = "maybe" };
        Assert.Throws<FormatException>(() => SyncRound.Parse(body));
        body.Remove("duetRequest");
        body["duetUrlSha256"] = "ABC";
        Assert.Throws<FormatException>(() => SyncRound.Parse(body));
        // a bridge without the link answers no duet part at all
        var old = new Rig();
        Assert.False(JsonNode.Parse(Round.Sync(old, Round.Of(old.Phone)).ToJson())!.AsObject().ContainsKey("duet"));
    }

    [Fact]
    public void The_key_is_in_no_log_and_not_in_duet_request()
    {
        var x = new Setup();
        x.Round(Guid.NewGuid().ToString(), "on");
        x.Round(Guid.NewGuid().ToString(), "off");
        x.Round(Guid.NewGuid().ToString(), "on");
        x.Rig.Store.Access("tool list_trackers");
        foreach (var file in new[] { "log.txt", "access.log", "duet-request" })
        {
            var text = File.ReadAllText(Path.Combine(x.Rig.Store.Root, file));
            Assert.DoesNotContain(x.Key, text);
            Assert.DoesNotContain(Name, text);
        }
        var kept = JsonNode.Parse(File.ReadAllText(Path.Combine(x.Rig.Store.Root, "duet-request")))!.AsObject();
        Assert.Equal(["at", "id", "result", "want"], kept.Select(p => p.Key).Order().ToArray());
    }
}

/// <summary>duet-last: only a Duet request that passed the key and the address and got 200 counts.</summary>
public class DuetLastTests : IAsyncLifetime
{
    private WebApplicationHolder _h = null!;
    private sealed record WebApplicationHolder(Microsoft.AspNetCore.Builder.WebApplication App, Uri Local, Uri Duet, Uri Phone);
    private readonly Rig _rig = new();

    public async Task InitializeAsync()
    {
        var cfg = DuetConfig.Parse("""{"allowedCidrs":["160.79.104.0/21"],"clientIpHeader":"X-Forwarded-For","funnelPort":443}""", _ => { });
        var app = BridgeHost.Build(new EntryOptions(0, 0, "local-secret", () => _rig.Store.GetOrCreateToken("duet"), cfg,
            PhonePort: 0, PhoneToken: () => "phone-secret", PhoneRequireIdentityHeader: false,
            DuetAccessed: () => _rig.Store.SetDuetLast(_rig.Clock.GetUtcNow().ToUnixTimeMilliseconds())), _rig.Bridge);
        await app.StartAsync();
        var urls = app.Urls.ToArray();
        _h = new(app, new Uri(urls[0]), new Uri(urls[1]), new Uri(urls[2]));
    }

    public async Task DisposeAsync() => await _h.App.DisposeAsync();

    private async Task<HttpStatusCode> Post(Uri baseUri, string path, string? forwardedFor, string body, string? bearer = null) =>
        (await Send(baseUri, path, forwardedFor, body, bearer)).StatusCode;

    private static async Task<HttpResponseMessage> Send(Uri baseUri, string path, string? forwardedFor, string body, string? bearer = null)
    {
        using var http = new HttpClient();
        var req = new HttpRequestMessage(HttpMethod.Post, new Uri(baseUri, path)) { Content = new StringContent(body, Encoding.UTF8, "application/json") };
        req.Headers.Accept.ParseAdd("application/json");
        req.Headers.Accept.ParseAdd("text/event-stream");
        if (forwardedFor != null) req.Headers.Add("X-Forwarded-For", forwardedFor);
        if (bearer != null) req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", bearer);
        return await http.SendAsync(req);
    }

    private const string Init = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"t","version":"1"}}}""";

    [Fact]
    public async Task Only_a_Duet_request_that_got_200_moves_it_and_a_restart_reads_it_from_the_file()
    {
        var key = _rig.Store.GetOrCreateToken("duet");
        Assert.Null(_rig.Store.DuetLast);
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_h.Duet, "/mcp/wrong", "160.79.104.10", Init));
        Assert.Equal(HttpStatusCode.Forbidden, await Post(_h.Duet, "/mcp/" + key, "203.0.113.7", Init));
        Assert.Equal(HttpStatusCode.BadRequest, await Post(_h.Duet, "/mcp/" + key, "160.79.104.10", "{not json"));
        Assert.Equal(HttpStatusCode.OK, await Post(_h.Local, "/mcp", null, Init, "local-secret"));    // the local entry is not Duet
        Assert.Null(_rig.Store.DuetLast);
        _rig.Clock.Now = new DateTimeOffset(2026, 12, 11, 9, 30, 0, TimeSpan.Zero);
        Assert.Equal(HttpStatusCode.OK, await Post(_h.Duet, "/mcp/" + key, "160.79.104.10", Init));
        var at = _rig.Clock.Now.ToUnixTimeMilliseconds();
        Assert.Equal(at, _rig.Store.DuetLast);
        Assert.Equal(at, new DataStore(_rig.Store.Root, new PlainProtector(), _rig.Clock).DuetLast);     // after a restart
        var link = new DuetLink(_rig.Store, new FakeTailscale(), DuetConfig.Parse(null, _ => { }), 47802, _rig.Clock, 10);
        Assert.Equal(at, link.Answer(null, null)["lastAccessAt"]!.GetValue<long>());
    }

    [Fact]
    public async Task Only_the_phone_entry_takes_a_round_that_opens_Duet()
    {
        _rig.Store.SetDuetOff(true);
        var ts = new FakeTailscale();
        _rig.Bridge.Duet = new DuetLink(_rig.Store, ts, DuetConfig.Parse("""{"allowedCidrs":["160.79.104.0/21"],"clientIpHeader":"X-Forwarded-For","funnelPort":443}""", _ => { }), 47802, _rig.Clock, 10);
        var round = Round.Of(_rig.Phone);
        round["duetRequest"] = new JsonObject { ["id"] = Guid.NewGuid().ToString(), ["want"] = "on" };
        Assert.NotEqual(HttpStatusCode.OK, await Post(_h.Local, "/phone/sync", null, round.ToJsonString(), "local-secret"));
        Assert.NotEqual(HttpStatusCode.OK, await Post(_h.Duet, "/phone/sync", "160.79.104.10", round.ToJsonString(), _rig.Store.GetOrCreateToken("duet")));
        Assert.True(_rig.Store.DuetOff);
        Assert.DoesNotContain(ts.Calls, c => c.StartsWith("funnel", StringComparison.Ordinal));
        // the same body through the phone entry opens it: the round's own path, end to end over HTTP
        var res = await Send(_h.Phone, "/phone/sync", null, round.ToJsonString(), "phone-secret");
        Assert.Equal(HttpStatusCode.OK, res.StatusCode);
        var duet = JsonNode.Parse(await res.Content.ReadAsStringAsync())!["duet"]!;
        Assert.Equal("done", duet["request"]!["result"]!.GetValue<string>());
        Assert.False(_rig.Store.DuetOff);
        Assert.Contains("funnel --bg --https=443 http://127.0.0.1:47802", ts.Calls);
    }
}
