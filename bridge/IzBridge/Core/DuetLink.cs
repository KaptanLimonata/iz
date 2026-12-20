using System.Security.Cryptography;
using System.Text;
using System.Text.Json.Nodes;
using IzBridge.Storage;

namespace IzBridge.Core;

/// <summary>İz's last tap on the Claude connection, as the round carries it: <c>want</c> is <c>on</c> or <c>off</c>.</summary>
public sealed record DuetRequest(string Id, string Want);

/// <summary>
/// The Claude connection in the round (claude-bridge.md section 7, "Claude bağlantısı İz'de"): applies İz's request
/// once (<c>duet-request</c> keeps the last one with its result), reads Funnel's real state from
/// <c>tailscale funnel status --json</c> at start, after a request, when the <c>duet-off</c> mark changes and every
/// <c>duetCheckMinutes</c>, and answers the round's <c>duet</c> part from the last reading (a round starts no process
/// unless it carries a new request). Only result codes reach the answer and log.txt: Tailscale's own text can name the
/// computer. The address with the key goes only into the answer, and only when İz does not hold it already.
/// </summary>
public sealed class DuetLink(DataStore store, ICommandRunner tailscale, DuetConfig cfg, int duetPort, TimeProvider clock, int checkMinutes, string tailscaleExe = "tailscale")
{
    private readonly DuetControl _control = new(store, tailscale, cfg, duetPort, TextWriter.Null, tailscaleExe);
    private readonly Lock _gate = new();
    private string? _dns;
    private DateTimeOffset? _readAt;
    private bool _markSeen;

    /// <summary><c>on</c>, <c>off</c> or <c>unknown</c>, from the last reading.</summary>
    public string Funnel { get; private set; } = "unknown";

    public void Refresh()
    {
        lock (_gate)
        {
            _markSeen = store.DuetOff;
            _dns = TailscaleCheck.DnsName(tailscale, tailscaleExe, null);
            Funnel = _dns == null ? "unknown" : ReadFunnel(_dns);
            _readAt = clock.GetUtcNow();
        }
    }

    /// <summary>The server's 30-second timer: reads when never read, when the mark changed, or once per interval.</summary>
    public void Tick()
    {
        bool due;
        lock (_gate) due = _readAt == null || store.DuetOff != _markSeen || clock.GetUtcNow() - _readAt.Value >= TimeSpan.FromMinutes(checkMinutes);
        if (due) Refresh();
    }

    /// <summary>Funnel is on only when its port is allowed on the internet and proxies to the Duet entry.</summary>
    private string ReadFunnel(string dns)
    {
        var r = TailscaleCheck.Try(tailscale, tailscaleExe, "funnel", "status", "--json");
        if (r is not { Code: 0 }) return "unknown";
        try
        {
            if (JsonNode.Parse(r.Value.Output) is not JsonObject status) return "unknown";
            var key = $"{dns}:{cfg.FunnelPort}";
            var allowed = (status["AllowFunnel"] as JsonObject)?[key] is JsonValue a && a.TryGetValue<bool>(out var on) && on;
            var proxy = ((status["Web"] as JsonObject)?[key]?["Handlers"]?["/"]?["Proxy"] as JsonValue)?.TryGetValue<string>(out var p) == true ? p : null;
            return allowed && proxy == $"http://127.0.0.1:{duetPort}" ? "on" : "off";
        }
        catch (Exception e) when (e is System.Text.Json.JsonException or InvalidOperationException) { return "unknown"; }
    }

    /// <summary>The round's <c>duet</c> part, after applying <paramref name="request"/> if it is new. <c>url</c> is
    /// left out while its SHA-256 equals <paramref name="urlSha256"/> (İz holds it already) and null when closed.</summary>
    public JsonObject Answer(DuetRequest? request, string? urlSha256)
    {
        var applied = request == null ? null : Apply(request);
        bool unread;
        lock (_gate) unread = _readAt == null;
        if (unread) Refresh();
        lock (_gate)
        {
            var open = !store.DuetOff;
            var answer = new JsonObject { ["open"] = open, ["funnel"] = Funnel };
            var url = open && Funnel == "on" && _dns != null ? DuetControl.ConnectorUrl(_dns, cfg.FunnelPort, store.GetOrCreateToken("duet")) : null;
            if (url == null) answer["url"] = null;
            else if (Convert.ToHexStringLower(SHA256.HashData(Encoding.UTF8.GetBytes(url))) != urlSha256) answer["url"] = url;
            answer["lastAccessAt"] = store.DuetLast;
            answer["request"] = applied;
            return answer;
        }
    }

    /// <summary>Runs a request once: a request id already in <c>duet-request</c> answers its kept result.</summary>
    private JsonObject Apply(DuetRequest request)
    {
        var kept = store.LoadDuetRequest();
        string result;
        if (kept?["id"]?.GetValue<string>() == request.Id) result = kept["result"]!.GetValue<string>();
        else
        {
            lock (_gate) result = request.Want == "on" ? _control.Open(null, out _) : _control.Close();
            store.SaveDuetRequest(new JsonObject { ["id"] = request.Id, ["want"] = request.Want, ["result"] = result, ["at"] = clock.GetUtcNow().ToUnixTimeMilliseconds() });
            store.Log($"duet {request.Want} (phone): {result}");
            Refresh();
        }
        return new JsonObject { ["id"] = request.Id, ["result"] = result };
    }
}
