using System.Net;
using System.Net.Http.Headers;
using System.Text;
using System.Text.Json.Nodes;
using IzBridge.Core;
using IzBridge.Http;
using IzBridge.Storage;
using Microsoft.AspNetCore.Builder;
using Xunit;

namespace IzBridge.Tests;

/// <summary>
/// The Duet tunnel's code (claude-bridge.md section 4 "Duet için tünel"): the Duet entry wants its own key and a
/// client address inside Anthropic's published outbound ranges; rotate-key retires the old key at once; duet off closes
/// the entry; the access log has no key and no content. Tailscale is a fake process: no real tunnel is opened here.
/// </summary>
public class DuetEntryTests : IAsyncLifetime
{
    private WebApplication _app = null!;
    private Uri _local = null!, _duet = null!;
    private readonly DataStore _store = new(TestDirs.New(), new PlainProtector(), TimeProvider.System);
    private readonly List<string> _access = [];
    private readonly DuetConfig _cfg = DuetConfig.Parse("""{"allowedCidrs":["160.79.104.0/21","153.61.208.0/20"],"clientIpHeader":"X-Forwarded-For","funnelPort":443}""", _ => { });

    public async Task InitializeAsync()
    {
        var rig = new Rig();
        _app = BridgeHost.Build(new EntryOptions(0, 0, "local-secret", () => _store.DuetOff ? null : _store.GetOrCreateToken("duet"), _cfg), rig.Bridge, l => { lock (_access) _access.Add(l); });
        await _app.StartAsync();
        var urls = _app.Urls.ToArray();
        _local = new Uri(urls[0]);
        _duet = new Uri(urls[1]);
    }

    public async Task DisposeAsync() => await _app.DisposeAsync();

    private static async Task<HttpStatusCode> Post(Uri baseUri, string? token, string? forwardedFor = null, string method = "tools/list", string path = "/mcp")
    {
        using var http = new HttpClient();
        var body = method == "tools/call"
            ? """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"list_trackers","arguments":{}}}"""
            : """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"t","version":"1"}}}""";
        var req = new HttpRequestMessage(HttpMethod.Post, new Uri(baseUri, path)) { Content = new StringContent(body, Encoding.UTF8, "application/json") };
        req.Headers.Accept.ParseAdd("application/json");
        req.Headers.Accept.ParseAdd("text/event-stream");
        if (token != null) req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", token);
        if (forwardedFor != null) req.Headers.Add("X-Forwarded-For", forwardedFor);
        return (await http.SendAsync(req)).StatusCode;
    }

    [Fact]
    public async Task The_Duet_entry_wants_its_key_and_an_Anthropic_address()
    {
        var key = _store.GetOrCreateToken("duet");
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_duet, null, "160.79.104.10"));
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_duet, "wrong", "160.79.104.10"));
        Assert.Equal(HttpStatusCode.OK, await Post(_duet, key, "160.79.104.10"));
        Assert.Equal(HttpStatusCode.OK, await Post(_duet, key, "203.0.113.7, 153.61.223.254"));   // the tunnel's hop is the last one
        Assert.Equal(HttpStatusCode.Forbidden, await Post(_duet, key, "203.0.113.7"));
        Assert.Equal(HttpStatusCode.Forbidden, await Post(_duet, key, "160.79.104.10, 203.0.113.7"));
        Assert.Equal(HttpStatusCode.Forbidden, await Post(_duet, key, null));
        Assert.Equal(HttpStatusCode.Forbidden, await Post(_duet, key, "not-an-address"));
        Assert.Equal(HttpStatusCode.OK, await Post(_local, "local-secret"));     // the local entry has no address filter
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_local, key));
    }

    /// <summary>claude.ai's custom connector has no key field, so the key rides in the address.</summary>
    [Fact]
    public async Task The_Duet_entry_takes_its_key_in_the_path_too()
    {
        var key = _store.GetOrCreateToken("duet");
        Assert.Equal(HttpStatusCode.OK, await Post(_duet, null, "160.79.104.10", path: "/mcp/" + key));
        Assert.Equal(HttpStatusCode.OK, await Post(_duet, null, "160.79.104.10", "tools/call", "/mcp/" + key));
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_duet, null, "160.79.104.10", path: "/mcp/wrong"));
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_duet, null, "160.79.104.10", path: "/mcp/" + key[..^1]));
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_duet, null, "160.79.104.10", path: "/mcp/"));
        Assert.Equal(HttpStatusCode.OK, await Post(_duet, key, "160.79.104.10", path: "/mcp/"));                   // "/mcp/" carries no key: the header decides
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_duet, key, "160.79.104.10", path: "/mcp/wrong"));   // a wrong key in the path is not saved by the header
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_duet, null, "160.79.104.10", path: "/mcp/local-secret"));
        Assert.Equal(HttpStatusCode.Forbidden, await Post(_duet, null, "203.0.113.7", path: "/mcp/" + key));
        Assert.Equal(HttpStatusCode.Forbidden, await Post(_duet, null, null, path: "/mcp/" + key));
        Assert.Equal(HttpStatusCode.OK, await Post(_duet, key, "160.79.104.10"));                                   // the header path stays
        // the local entry (Claude Code) takes its key only in the header
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_local, null, path: "/mcp/local-secret"));
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_local, null, path: "/mcp/" + key));
        Assert.Equal(HttpStatusCode.OK, await Post(_local, "local-secret"));
    }

    /// <summary>claude.ai sends GETs too: a GET with the key in the path is answered as one with the header.</summary>
    [Fact]
    public async Task A_GET_with_the_key_in_the_path_is_answered_like_one_with_the_header()
    {
        var key = _store.GetOrCreateToken("duet");
        async Task<HttpStatusCode> Get(string path, string? token)
        {
            using var http = new HttpClient();
            var req = new HttpRequestMessage(HttpMethod.Get, new Uri(_duet, path));
            req.Headers.Accept.ParseAdd("text/event-stream");
            if (token != null) req.Headers.Authorization = new AuthenticationHeaderValue("Bearer", token);
            req.Headers.Add("X-Forwarded-For", "160.79.104.10");
            return (await http.SendAsync(req)).StatusCode;
        }
        var withHeader = await Get("/mcp", key);
        Assert.NotEqual(HttpStatusCode.Unauthorized, withHeader);
        Assert.Equal(withHeader, await Get("/mcp/" + key, null));
        Assert.Equal(HttpStatusCode.Unauthorized, await Get("/mcp/wrong", null));
        Assert.Equal(HttpStatusCode.Unauthorized, await Get("/mcp", null));
    }

    [Fact]
    public async Task The_access_log_has_no_path_and_no_key_from_the_path()
    {
        var key = _store.GetOrCreateToken("duet");
        await Post(_duet, null, "160.79.104.10", "tools/call", "/mcp/" + key);
        await Post(_duet, null, "203.0.113.7", path: "/mcp/" + key);
        await Post(_duet, null, "160.79.104.10", path: "/mcp/wrong-key-in-path");
        string[] lines;
        lock (_access) lines = _access.ToArray();
        Assert.Contains(lines, l => l == "duet 160.79.104.10 tools/call:list_trackers 200");
        Assert.Contains(lines, l => l == "duet 203.0.113.7 initialize 403");
        Assert.Contains(lines, l => l == "duet 160.79.104.10 initialize 401");
        Assert.DoesNotContain(lines, l => l.Contains(key) || l.Contains("wrong-key-in-path") || l.Contains("/mcp"));
    }

    [Fact]
    public async Task Rotate_key_retires_the_old_key_at_once()
    {
        var old = _store.GetOrCreateToken("duet");
        var fresh = new DuetControl(_store, new FakeTailscale(), _cfg, 47802, new StringWriter()).RotateKey();
        Assert.NotEqual(old, fresh);
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_duet, old, "160.79.104.10"));
        Assert.Equal(HttpStatusCode.OK, await Post(_duet, fresh, "160.79.104.10"));
    }

    [Fact]
    public async Task Duet_off_closes_the_entry_and_setup_opens_it_again()
    {
        var key = _store.GetOrCreateToken("duet");
        var control = new DuetControl(_store, new FakeTailscale(), _cfg, 47802, new StringWriter());
        Assert.Equal(0, control.Off());
        Assert.Equal(HttpStatusCode.Unauthorized, await Post(_duet, key, "160.79.104.10"));
        Assert.Equal(HttpStatusCode.OK, await Post(_local, "local-secret"));
        Assert.Equal(0, control.Setup());
        Assert.Equal(HttpStatusCode.OK, await Post(_duet, _store.GetOrCreateToken("duet"), "160.79.104.10"));
    }

    [Fact]
    public async Task The_access_log_has_entry_address_tool_and_result_but_no_key_and_no_content()
    {
        var key = _store.GetOrCreateToken("duet");
        await Post(_duet, key, "160.79.104.10", "tools/call");
        await Post(_duet, key, "203.0.113.7");
        await Post(_duet, "wrong", "160.79.104.10");
        string[] lines;
        lock (_access) lines = _access.ToArray();
        Assert.Contains(lines, l => l.StartsWith("duet 160.79.104.10 tools/call:list_trackers ", StringComparison.Ordinal));
        Assert.Contains(lines, l => l.StartsWith("duet 203.0.113.7 initialize ", StringComparison.Ordinal) && l.EndsWith("403", StringComparison.Ordinal));
        Assert.Contains(lines, l => l.EndsWith("401", StringComparison.Ordinal));
        Assert.DoesNotContain(lines, l => l.Contains(key) || l.Contains("wrong") || l.Contains("arguments") || l.Contains("protocolVersion"));
    }
}

/// <summary>
/// The key in the path is written nowhere. Requests with the right and a wrong key in the path go to a
/// Duet entry whose access log and server log are the real files of a data folder; one refused request makes the access
/// log throw before the answer starts, so the 500 path runs too; then rounds open and close Duet from İz. No file of
/// the folder but the token files, no response body and no round answer but its url has a key or the computer's name.
/// </summary>
public class DuetKeyNowhereTests
{
    [Fact]
    public async Task The_key_in_the_path_is_in_no_file_and_no_response_body()
    {
        var rig = new Rig();
        var store = rig.Store;
        var key = store.GetOrCreateToken("duet");
        const string wrong = "Wr0ngKeyInThePath_abcdefghijklmnopqrstuvwxyz0";
        // a range that is not CIDR is logged: log.txt exists and is scanned below
        var cfg = DuetConfig.Parse("""{"allowedCidrs":["160.79.104.0/21","x"],"clientIpHeader":"X-Forwarded-For","funnelPort":443}""", store.Log);
        var app = BridgeHost.Build(new EntryOptions(0, 0, "local-secret", () => store.GetOrCreateToken("duet"), cfg,
            DuetAccessed: () => store.SetDuetLast(rig.Clock.GetUtcNow().ToUnixTimeMilliseconds())), rig.Bridge, line =>
        {
            store.Access(line);
            if (line.Contains("tools/list", StringComparison.Ordinal)) throw new IOException("access log failed");
        });
        await app.StartAsync();
        var duet = new Uri(app.Urls.ToArray()[1]);
        var bodies = new List<string>();
        var codes = new List<int>();
        async Task Send(HttpMethod method, string path, string? body, string? forwardedFor = "160.79.104.10")
        {
            using var http = new HttpClient();
            var req = new HttpRequestMessage(method, new Uri(duet, path));
            if (body != null) req.Content = new StringContent(body, Encoding.UTF8, "application/json");
            req.Headers.Accept.ParseAdd("application/json");
            req.Headers.Accept.ParseAdd("text/event-stream");
            if (forwardedFor != null) req.Headers.Add("X-Forwarded-For", forwardedFor);
            var res = await http.SendAsync(req);
            codes.Add((int)res.StatusCode);
            bodies.Add(await res.Content.ReadAsStringAsync());
        }
        const string init = """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"t","version":"1"}}}""";
        await Send(HttpMethod.Post, "/mcp/" + key, init);                                       // 200
        await Send(HttpMethod.Post, "/mcp/" + wrong, init);                                     // 401
        await Send(HttpMethod.Post, "/mcp/" + key, init, "203.0.113.7");                        // 403
        await Send(HttpMethod.Post, "/mcp/" + key, "{not json");                                // the SDK's own refusal
        await Send(HttpMethod.Get, "/mcp/" + key, null);
        await Send(HttpMethod.Post, "/mcp/" + key + "/x", init);                               // 401: not the key
        await Send(HttpMethod.Post, "/mcp/" + wrong, """{"jsonrpc":"2.0","id":2,"method":"tools/list"}""");  // the access log throws before the answer: 500
        await app.DisposeAsync();
        // rounds that open and close Duet from İz; the address with the key goes only into the answer's url
        var ts = new FakeTailscale();
        rig.Bridge.Duet = new DuetLink(store, ts, cfg, 47802, rig.Clock, 10);
        var name = ts.DnsName.TrimEnd('.');
        foreach (var want in new[] { "on", "off", "on" })
        {
            var body = Round.Of(rig.Phone);
            body["duetRequest"] = new JsonObject { ["id"] = Guid.NewGuid().ToString(), ["want"] = want };
            var answer = JsonNode.Parse(Round.Sync(rig, body).ToJson())!.AsObject();
            var url = answer["duet"]!["url"]?.GetValue<string>();
            if (want == "on") Assert.Equal($"https://{name}/mcp/{key}", url);
            answer["duet"]!.AsObject().Remove("url");
            bodies.Add(answer.ToJsonString());
        }
        rig.Bridge.Duet.Refresh();
        Assert.Contains(200, codes);
        Assert.Contains(401, codes);
        Assert.Contains(403, codes);
        Assert.Contains(400, codes);
        Assert.Contains(500, codes);
        Assert.DoesNotContain(bodies, b => b.Contains(key, StringComparison.Ordinal) || b.Contains(wrong, StringComparison.Ordinal));
        var files = Directory.GetFiles(store.Root, "*", SearchOption.AllDirectories).Where(f => !Path.GetFileName(f).StartsWith("token-", StringComparison.Ordinal)).ToArray();
        Assert.Contains(files, f => Path.GetFileName(f) == "access.log");
        Assert.Contains(files, f => Path.GetFileName(f) == "log.txt");
        Assert.Contains(files, f => Path.GetFileName(f) == "duet-request");
        Assert.Contains(files, f => Path.GetFileName(f) == "duet-last");
        Assert.DoesNotContain(bodies, b => b.Contains(name, StringComparison.Ordinal));
        foreach (var f in files)
        {
            var text = File.ReadAllText(f);
            Assert.DoesNotContain(key, text);
            Assert.DoesNotContain(wrong, text);
            Assert.DoesNotContain(name, text);
        }
    }
}

/// <summary>tailscale as a fake process: answers what the test sets, records every call. Funnel's state follows the
/// funnel commands; <c>funnel status --json</c> answers in the shape Tailscale prints, with a made-up device name.</summary>
public sealed class FakeTailscale : ICommandRunner
{
    public bool Installed = true;
    public string State = "Running";
    public string DnsName = "my-pc.tailnet-x.ts.net.";
    public readonly List<string> Calls = [];
    /// <summary>What the funnel on and off commands return; a failure prints this text (it names the computer).</summary>
    public int FunnelExit;
    public const string FailureText = "error: my-pc.tailnet-x.ts.net: funnel not allowed";
    public bool FunnelOn;
    public int FunnelPort = 443;
    public string FunnelTarget = "http://127.0.0.1:47802";
    /// <summary>Set to answer <c>funnel status --json</c> with this text instead (or exit 1 when "fail").</summary>
    public string? StatusOverride;
    /// <summary>False: the port is served on the tailnet only (no AllowFunnel entry).</summary>
    public bool AllowOverride = true;

    public (int Code, string Output) Run(string file, IReadOnlyList<string> args)
    {
        var call = string.Join(' ', args);
        Calls.Add(call);
        if (!Installed) throw new System.ComponentModel.Win32Exception("not found");
        if (call == "version") return (0, "1.106.6\n");
        if (call == "status --json") return (0, "{\"BackendState\":\"" + State + "\",\"Self\":{\"DNSName\":\"" + DnsName + "\"}}");
        if (call == "funnel status --json")
        {
            if (StatusOverride == "fail") return (1, FailureText);
            if (StatusOverride != null) return (0, StatusOverride);
            var name = DnsName.TrimEnd('.');
            JsonObject Proxy(string to) => new() { ["Handlers"] = new JsonObject { ["/"] = new JsonObject { ["Proxy"] = to } } };
            var tcp = new JsonObject { ["8443"] = new JsonObject { ["HTTPS"] = true } };
            var web = new JsonObject { [$"{name}:8443"] = Proxy("http://127.0.0.1:47803") };
            var status = new JsonObject { ["TCP"] = tcp, ["Web"] = web };
            if (FunnelOn)
            {
                tcp[$"{FunnelPort}"] = new JsonObject { ["HTTPS"] = true };
                web[$"{name}:{FunnelPort}"] = Proxy(FunnelTarget);
                if (AllowOverride) status["AllowFunnel"] = new JsonObject { [$"{name}:{FunnelPort}"] = true };
            }
            return (0, status.ToJsonString());
        }
        if (args.Count > 0 && args[0] == "funnel")
        {
            if (FunnelExit != 0) return (FunnelExit, FailureText);
            FunnelOn = !args.Contains("off");
            return (0, "");
        }
        if (args.Count > 0 && args[0] == "serve") return (0, "");
        return (1, "unknown");
    }
}

public class DuetControlTests
{
    private readonly DataStore _store = new(TestDirs.New(), new PlainProtector(), TimeProvider.System);
    private readonly DuetConfig _cfg = DuetConfig.Parse("""{"allowedCidrs":["160.79.104.0/21"],"clientIpHeader":"X-Forwarded-For","funnelPort":443}""", _ => { });

    [Fact]
    public void Setup_checks_tailscale_and_points_funnel_at_the_Duet_port_and_prints_address_and_key()
    {
        var ts = new FakeTailscale();
        var o = new StringWriter();
        Assert.Equal(0, new DuetControl(_store, ts, _cfg, 47802, o).Setup());
        Assert.Contains("funnel --bg --https=443 http://127.0.0.1:47802", ts.Calls);
        Assert.Contains("https://my-pc.tailnet-x.ts.net/mcp/" + _store.GetOrCreateToken("duet"), o.ToString());
        Assert.False(_store.DuetOff);
    }

    [Fact]
    public void Setup_on_another_funnel_port_puts_the_port_before_the_path()
    {
        var cfg = DuetConfig.Parse("""{"allowedCidrs":["160.79.104.0/21"],"clientIpHeader":"X-Forwarded-For","funnelPort":8443}""", _ => { });
        var o = new StringWriter();
        Assert.Equal(0, new DuetControl(_store, new FakeTailscale(), cfg, 47802, o).Setup());
        Assert.Contains("https://my-pc.tailnet-x.ts.net:8443/mcp/" + _store.GetOrCreateToken("duet"), o.ToString());
    }

    [Fact]
    public void Rotate_key_prints_the_new_connector_address_with_the_key_and_writes_it_nowhere()
    {
        var old = _store.GetOrCreateToken("duet");
        var o = new StringWriter();
        var key = new DuetControl(_store, new FakeTailscale(), _cfg, 47802, o).RotateKey();
        Assert.NotEqual(old, key);
        Assert.Contains("https://my-pc.tailnet-x.ts.net/mcp/" + key, o.ToString());
        Assert.DoesNotContain(old, o.ToString());
        foreach (var f in Directory.GetFiles(_store.Root, "*", SearchOption.AllDirectories))
            if (!Path.GetFileName(f).StartsWith("token-", StringComparison.Ordinal))
                Assert.DoesNotContain(key, File.ReadAllText(f));
        // without Tailscale's sign-in the address cannot be built: the key is still shown, with what to do
        var signedOut = new StringWriter();
        var key2 = new DuetControl(_store, new FakeTailscale { State = "NeedsLogin" }, _cfg, 47802, signedOut).RotateKey();
        Assert.Contains(key2, signedOut.ToString());
        Assert.Contains("tailscale up", signedOut.ToString());
    }

    /// <summary>On the user's screen setup still shows Tailscale's own refusal (it tells them what to fix); the round
    /// answer never carries it (DuetLinkTests.Failures_answer_their_code_and_never_tailscale_s_text).</summary>
    [Fact]
    public void A_refused_funnel_shows_tailscale_s_text_on_setup_s_screen()
    {
        var o = new StringWriter();
        Assert.Equal(1, new DuetControl(_store, new FakeTailscale { FunnelExit = 1 }, _cfg, 47802, o).Setup());
        Assert.Contains(FakeTailscale.FailureText, o.ToString());
        Assert.DoesNotContain(FakeTailscale.FailureText, File.Exists(Path.Combine(_store.Root, "log.txt")) ? File.ReadAllText(Path.Combine(_store.Root, "log.txt")) : "");
    }

    [Fact]
    public void Without_tailscale_or_its_sign_in_setup_says_what_to_do_and_opens_nothing()
    {
        var missing = new FakeTailscale { Installed = false };
        var o = new StringWriter();
        Assert.Equal(1, new DuetControl(_store, missing, _cfg, 47802, o).Setup());
        Assert.Contains("Tailscale kurulu değil", o.ToString());
        var signedOut = new FakeTailscale { State = "NeedsLogin" };
        o = new StringWriter();
        Assert.Equal(1, new DuetControl(_store, signedOut, _cfg, 47802, o).Setup());
        Assert.Contains("tailscale up", o.ToString());
        Assert.DoesNotContain(signedOut.Calls, c => c.StartsWith("funnel", StringComparison.Ordinal));
    }

    [Fact]
    public void Duet_off_turns_funnel_off_and_stays_off()
    {
        var ts = new FakeTailscale();
        Assert.Equal(0, new DuetControl(_store, ts, _cfg, 47802, new StringWriter()).Off());
        Assert.Contains("funnel --https=443 off", ts.Calls);
        Assert.True(_store.DuetOff);
        Assert.True(new DataStore(_store.Root, new PlainProtector(), TimeProvider.System).DuetOff, "kept on disk: it stays off after a logon");
    }

    [Fact]
    public void The_ranges_come_from_duet_json_and_a_bad_file_closes_the_entry()
    {
        var log = new List<string>();
        var bad = DuetConfig.Parse("""{"allowedCidrs":["160.79.104.0/33","x"],"clientIpHeader":"","funnelPort":80}""", log.Add);
        Assert.Empty(bad.AllowedNetworks);
        Assert.Equal(4, log.Count);
        Assert.Empty(DuetConfig.Parse(null, log.Add).AllowedNetworks);
        var shipped = DuetConfig.Parse(File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "duet.json")), e => throw new Xunit.Sdk.XunitException(e));
        Assert.Equal(["160.79.104.0/21", "153.61.208.0/20"], shipped.AllowedNetworks.Select(n => n.ToString()));
        Assert.True(shipped.Allows(IPAddress.Parse("153.61.223.254")));
        Assert.False(shipped.Allows(IPAddress.Parse("153.61.224.1")));
    }
}
