using System.Globalization;
using System.IO.Compression;
using System.Net;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Text.RegularExpressions;
using IzBridge.Core;
using IzBridge.Mcp;
using Microsoft.AspNetCore.Http.Features;

namespace IzBridge.Http;

/// <summary>The entries' ports and keys. <c>DuetToken</c> and <c>PhoneToken</c> are read on every request (null: duet
/// off, or phone not paired or off), so a rotated key takes effect at once. <c>PhonePort</c> null: no phone entry.
/// <c>DuetAccessed</c> runs after a Duet request answered 200 (duet-last).</summary>
public sealed record EntryOptions(int LocalPort, int DuetPort, string LocalToken, Func<string?> DuetToken, DuetConfig Duet,
    int? PhonePort = null, Func<string?>? PhoneToken = null, bool PhoneRequireIdentityHeader = true, long SyncMaxBytes = 50 * 1024 * 1024,
    Action? DuetAccessed = null);

/// <summary>
/// Three loopback entries (claude-bridge.md sections 4 and 7): the local entry for Claude Code, the Duet entry the tunnel
/// forwards to and the phone entry Tailscale Serve forwards to. All listen on 127.0.0.1 only; each request
/// needs <c>Authorization: Bearer</c> with the entry's own token, compared in constant time (401); the Duet entry takes
/// its token as <c>/mcp/&lt;key&gt;</c> too (claude.ai's custom connector has no key field). The Duet entry also
/// wants the client address the tunnel forwards in <see cref="DuetConfig.ClientIpHeader"/> (its last value: the tunnel's own hop)
/// inside Anthropic's outbound ranges (403). The phone entry is not MCP: it takes only <c>POST /phone/sync</c> (else
/// 404), wants Serve's <c>Tailscale-User-Login</c> header (403) and a body within syncMaxBytes (413); a body that does
/// not follow the contract is 400. Every request is written to the access log: entry, client address, MCP method and
/// tool (<c>sync</c> on the phone entry), result; never a path, a key, a login or content.
/// </summary>
public static partial class BridgeHost
{
    public const string IdentityHeader = "Tailscale-User-Login";
    private const string McpPath = "/mcp";
    private const string SyncPath = "/phone/sync";
    private const int BodyBufferBytes = 81920;

    [GeneratedRegex("^[A-Za-z0-9_/.-]{1,64}$")]
    private static partial Regex SafeName();

    public static WebApplication Build(EntryOptions options, Bridge bridge, Action<string>? access = null)
    {
        // Production whatever ASPNETCORE_ENVIRONMENT says: Development would add the developer exception page, whose 500
        // body (stack trace, local paths) would leave through the Duet tunnel
        var builder = WebApplication.CreateSlimBuilder(new WebApplicationOptions { EnvironmentName = Environments.Production });
        builder.Logging.ClearProviders();
        builder.WebHost.ConfigureKestrel(k =>
        {
            // IPAddress.Loopback, not "localhost": no [::1] listener
            k.Listen(IPAddress.Loopback, options.LocalPort);
            k.Listen(IPAddress.Loopback, options.DuetPort);
            if (options.PhonePort is { } phonePort) k.Listen(IPAddress.Loopback, phonePort);
        });
        builder.Services.AddSingleton(bridge);
        builder.Services.AddMcpServer(o => o.ServerInfo = new() { Name = "iz", Version = "0.1.0" })
            .WithHttpTransport(t => t.Stateless = true)
            .WithTools<IzTools>();
        var app = builder.Build();

        int[]? ports = null;
        app.Use(async (ctx, next) =>
        {
            ports ??= app.Urls.Select(u => new Uri(u).Port).ToArray();
            var port = ctx.Connection.LocalPort;
            if (options.PhonePort != null && port == ports[2])
            {
                var code = await PhoneEntry(ctx, options, bridge);
                access?.Invoke($"phone {ctx.Connection.RemoteIpAddress?.ToString() ?? "-"} sync {code}");
                return;   // the phone entry never reaches the MCP endpoint
            }
            var local = port == ports[0];
            var duet = port == ports[1];
            var entry = local ? "local" : duet ? "duet" : "?";
            var expected = local ? options.LocalToken : duet ? options.DuetToken() : null;
            var client = ctx.Connection.RemoteIpAddress?.ToString() ?? "-";
            var addressOk = true;
            string? pathKey = null;
            if (duet)
            {
                var forwarded = ForwardedClient(ctx.Request, options.Duet);
                addressOk = forwarded != null && options.Duet.Allows(forwarded);
                client = forwarded?.ToString() ?? "-";
                pathKey = TakePathKey(ctx.Request);
            }
            var tool = await MethodOf(ctx.Request);
            void Log(string result) => access?.Invoke($"{entry} {client} {tool} {result}");
            // a key in the path is the one checked; the header then does not count
            var keyOk = expected != null && (pathKey != null ? KeyMatches(pathKey, expected) : TokenMatches(ctx.Request.Headers.Authorization.ToString(), expected));
            if (!keyOk)
            {
                ctx.Response.StatusCode = StatusCodes.Status401Unauthorized;
                Log("401");
                return;
            }
            if (!addressOk)
            {
                ctx.Response.StatusCode = StatusCodes.Status403Forbidden;
                Log("403");
                return;
            }
            await next();
            // the last Duet access İz shows: only a request that passed the key and the address and got 200
            if (duet && ctx.Response.StatusCode == StatusCodes.Status200OK) options.DuetAccessed?.Invoke();
            Log(ctx.Response.StatusCode.ToString(CultureInfo.InvariantCulture));
        });
        // routing after the entry check: the endpoint is chosen from the path the Duet entry rewrote
        app.UseRouting();
        app.MapMcp(McpPath);
        return app;
    }

    /// <summary>The client address the tunnel forwards: the header's last value, the tunnel's own hop (earlier values
    /// are the client's to choose). Null when the header is unset, missing or not an address.</summary>
    private static IPAddress? ForwardedClient(HttpRequest request, DuetConfig duet)
    {
        var forwarded = duet.ClientIpHeader == "" ? "" : request.Headers[duet.ClientIpHeader].ToString();
        var last = forwarded.Split(',').Select(s => s.Trim()).LastOrDefault(s => s != "");
        return IPAddress.TryParse(last, out var ip) ? ip : null;
    }

    /// <summary>
    /// The Duet entry also takes its key as the path's last segment (<c>/mcp/&lt;key&gt;</c>): claude.ai's custom
    /// connector has no key field. The path is rewritten to <c>/mcp</c>; <c>/mcp/</c> carries no key (the header decides).
    /// </summary>
    private static string? TakePathKey(HttpRequest request)
    {
        if (!request.Path.StartsWithSegments(McpPath, out var rest) || !rest.HasValue) return null;
        var given = rest.Value!.TrimStart('/');
        request.Path = McpPath;
        return given == "" ? null : given;
    }

    /// <summary>The phone entry: key (401), Serve's identity header (403), path (404), size (413), contract (400), round (200).</summary>
    private static async Task<int> PhoneEntry(HttpContext ctx, EntryOptions options, Bridge bridge)
    {
        async Task<int> Answer(int code, string? json = null)
        {
            ctx.Response.StatusCode = code;
            if (json != null)
            {
                ctx.Response.ContentType = "application/json";
                await ctx.Response.WriteAsync(json);
            }
            return code;
        }
        var expected = options.PhoneToken?.Invoke();
        if (expected == null || !TokenMatches(ctx.Request.Headers.Authorization.ToString(), expected)) return await Answer(StatusCodes.Status401Unauthorized);
        if (options.PhoneRequireIdentityHeader && string.IsNullOrWhiteSpace(ctx.Request.Headers[IdentityHeader].ToString())) return await Answer(StatusCodes.Status403Forbidden);
        if (!HttpMethods.IsPost(ctx.Request.Method) || ctx.Request.Path != SyncPath) return await Answer(StatusCodes.Status404NotFound);
        if (ctx.Request.ContentLength > options.SyncMaxBytes) return await Answer(StatusCodes.Status413PayloadTooLarge);
        // Kestrel's own limit (30,000,000 bytes) would cut a backup under syncMaxBytes; this entry counts the bytes itself
        if (ctx.Features.Get<IHttpMaxRequestBodySizeFeature>() is { IsReadOnly: false } limit) limit.MaxRequestBodySize = null;
        var body = new MemoryStream();
        var buffer = new byte[BodyBufferBytes];
        int n;
        while ((n = await ctx.Request.Body.ReadAsync(buffer)) > 0)
        {
            if (body.Length + n > options.SyncMaxBytes) return await Answer(StatusCodes.Status413PayloadTooLarge);
            body.Write(buffer, 0, n);
        }
        body.Position = 0;
        SyncRound round;
        try
        {
            Stream content = ctx.Request.Headers.ContentEncoding.ToString().Trim().Equals("gzip", StringComparison.OrdinalIgnoreCase)
                ? new GZipStream(body, CompressionMode.Decompress) : body;
            round = SyncRound.Parse(await JsonNode.ParseAsync(content));
        }
        catch (Exception e) when (e is FormatException or JsonException or InvalidDataException) { return await Answer(StatusCodes.Status400BadRequest); }
        return await Answer(StatusCodes.Status200OK, bridge.Sync(round).ToJson());
    }

    /// <summary>The JSON-RPC method, and for tools/call the tool's name ("tools/call:list_trackers"); "-" when there is none. Nothing else of the body.</summary>
    private static async Task<string> MethodOf(HttpRequest request)
    {
        if (!HttpMethods.IsPost(request.Method)) return request.Method;
        request.EnableBuffering();
        try
        {
            var node = await JsonNode.ParseAsync(request.Body);
            var method = node?["method"]?.GetValue<string>();
            var tool = method == "tools/call" ? node?["params"]?["name"]?.GetValue<string>() : null;
            var name = tool == null ? method : $"{method}:{tool}";
            return name != null && SafeName().IsMatch(name.Replace(":", "/")) ? name : "-";
        }
        catch (Exception e) when (e is JsonException or InvalidOperationException or FormatException) { return "-"; }
        finally { request.Body.Position = 0; }
    }

    /// <summary><c>Authorization: Bearer &lt;token&gt;</c>, compared in constant time.</summary>
    private static bool TokenMatches(string header, string token)
    {
        var expected = Encoding.UTF8.GetBytes("Bearer " + token);
        var given = Encoding.UTF8.GetBytes(header);
        return CryptographicOperations.FixedTimeEquals(given, expected);
    }

    /// <summary>A key given bare (the Duet entry's path), compared in constant time.</summary>
    private static bool KeyMatches(string given, string token) =>
        CryptographicOperations.FixedTimeEquals(Encoding.UTF8.GetBytes(given), Encoding.UTF8.GetBytes(token));
}
