using System.Net;
using System.Text.Json.Nodes;

namespace IzBridge.Core;

/// <summary>
/// The Duet entry's settings, from duet.json beside the executable (claude-bridge.md section 4, "Duet için tünel"):
/// Anthropic's published outbound ranges, the header the tunnel forwards the client address in, Funnel's public port
/// (443, 8443 or 10000). A missing or broken file leaves no range: the Duet entry then refuses every request.
/// </summary>
public sealed record DuetConfig(IReadOnlyList<IPNetwork> AllowedNetworks, string ClientIpHeader, int FunnelPort)
{
    public static readonly int[] FunnelPorts = [443, 8443, 10000];

    public bool Allows(IPAddress ip)
    {
        var a = ip.IsIPv4MappedToIPv6 ? ip.MapToIPv4() : ip;
        return AllowedNetworks.Any(n => n.Contains(a));
    }

    public static DuetConfig Parse(string? json, Action<string> log)
    {
        JsonObject? root = null;
        try { root = json == null ? null : JsonNode.Parse(json) as JsonObject; } catch (Exception e) { log($"duet.json: {e.GetType().Name}"); }
        if (root == null) { log("duet.json missing or not an object: the Duet entry is closed"); return new([], "", FunnelPorts[0]); }
        var nets = new List<IPNetwork>();
        foreach (var n in root["allowedCidrs"] as JsonArray ?? [])
        {
            var s = (n as JsonValue)?.TryGetValue<string>(out var v) == true ? v : null;
            if (s != null && IPNetwork.TryParse(s, out var net) && net.ToString() == s) nets.Add(net);
            else log($"duet.allowedCidrs: {n?.ToJsonString()} is not a network in CIDR form; left out");
        }
        var header = (root["clientIpHeader"] as JsonValue)?.TryGetValue<string>(out var h) == true ? h : "";
        if (string.IsNullOrWhiteSpace(header)) { log("duet.clientIpHeader is empty: the Duet entry is closed"); header = ""; }
        var port = (root["funnelPort"] as JsonValue)?.TryGetValue<int>(out var p) == true ? p : 0;
        if (!FunnelPorts.Contains(port)) { log($"duet.funnelPort {root["funnelPort"]?.ToJsonString()} is not one of {string.Join(", ", FunnelPorts)}; using {FunnelPorts[0]}"); port = FunnelPorts[0]; }
        return new(header == "" ? [] : nets, header, port);
    }
}
