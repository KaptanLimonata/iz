using IzBridge.Storage;

namespace IzBridge.Core;

/// <summary>
/// <c>IzBridge.exe setup</c>, <c>duet off</c>, <c>duet rotate-key</c> (claude-bridge.md section 4). Tailscale Funnel
/// forwards its public HTTPS port to the Duet entry on 127.0.0.1; installing Tailscale and signing in are
/// the user's steps, setup checks them and says what to do. Off closes the funnel and leaves a mark the server reads on
/// every request, so the Duet entry stays closed after a logon too; setup removes the mark. Rotate-key replaces the
/// Duet key; the running server reads the key on every request, so the old one fails at once. Both print the connector
/// address with the key in it (<c>https://&lt;DNSName&gt;/mcp/&lt;key&gt;</c>) and write it nowhere else.
/// </summary>
public sealed class DuetControl(DataStore store, ICommandRunner tailscale, DuetConfig cfg, int duetPort, TextWriter output, string tailscaleExe = "tailscale")
{
    private (int Code, string Output)? Try(params string[] args) => TailscaleCheck.Try(tailscale, tailscaleExe, args);

    /// <summary>The address claude.ai's connector takes, with the key in it.</summary>
    public static string ConnectorUrl(string dns, int funnelPort, string key) => $"https://{dns}{(funnelPort == 443 ? "" : ":" + funnelPort)}/mcp/{key}";

    /// <summary>setup's steps without the screen, for İz's request in a round: Tailscale signed in with a name, ranges in duet.json, Funnel
    /// pointed at the Duet entry, the mark removed, a key made if there is none. <paramref name="say"/> (setup's screen) gets what to
    /// do and Tailscale's refusal; null (a round) says nothing.
    /// Returns <c>done</c>, <c>tailscale</c>, <c>ranges</c> or <c>funnel</c>; Tailscale's text never leaves here.</summary>
    public string Open(TextWriter? say, out string? dns)
    {
        dns = TailscaleCheck.DnsName(tailscale, tailscaleExe, say);
        if (dns == null) return "tailscale";
        if (cfg.AllowedNetworks.Count == 0) return "ranges";
        var on = Try("funnel", "--bg", $"--https={cfg.FunnelPort}", $"http://127.0.0.1:{duetPort}");
        if (on is not { Code: 0 })
        {
            // Tailscale's own words, on the user's screen only (setup); never in a round answer or a log
            say?.WriteLine("Tünel açılamadı: " + (on?.Output.Trim() ?? "tailscale çalışmadı"));
            return "funnel";
        }
        store.SetDuetOff(false);
        store.GetOrCreateToken("duet");
        return "done";
    }

    /// <summary>duet off's steps without the screen: Funnel off, and the mark written even when Tailscale is not reached.
    /// Returns <c>done</c>, <c>tailscale</c> (not reached) or <c>funnel</c> (the command failed).</summary>
    public string Close()
    {
        var off = Try("funnel", $"--https={cfg.FunnelPort}", "off");
        store.SetDuetOff(true);
        return off switch { null => "tailscale", { Code: 0 } => "done", _ => "funnel" };
    }

    public int Setup()
    {
        var result = Open(output, out var dns);
        if (result == "ranges") output.WriteLine("duet.json yok ya da bozuk: Duet girişi kapalı kalır, tünel açılmadı.");
        if (result != "done") return 1;   // "tailscale" and "funnel" have already said what to do
        output.WriteLine("Duet tüneli açık.");
        PrintAddress(dns!, store.GetOrCreateToken("duet"));
        store.Log($"duet setup: funnel {cfg.FunnelPort} -> 127.0.0.1:{duetPort}");
        return 0;
    }

    /// <summary>The connector address with the key in it (claude.ai's custom connector has no key field). Shown
    /// on screen only: never written to a file or a log.</summary>
    private void PrintAddress(string dns, string key)
    {
        output.WriteLine($"Bağlantı adresi: {ConnectorUrl(dns, cfg.FunnelPort, key)}");
        output.WriteLine("claude.ai > Ayarlar > Bağlayıcılar > özel bağlayıcı ekle: bu adresi olduğu gibi yapıştır. Anahtar adresin içinde; adresi kimseyle paylaşma.");
    }

    public int Off()
    {
        var code = Close();
        output.WriteLine(code == "done" ? "Duet tüneli kapandı; Duet girişi kapalı." : "Tünel kapatılamadı ya da Tailscale yok; Duet girişi yine de kapalı.");
        store.Log($"duet off (funnel {(code == "done" ? "off" : "not reached")})");
        return 0;
    }

    /// <summary>A new Duet key; the old one is refused from the next request on. Prints the new connector address (or,
    /// without Tailscale's sign-in, the key and what to do) and returns the key.</summary>
    public string RotateKey()
    {
        var key = store.RotateToken("duet");
        store.Log("duet key rotated");
        output.WriteLine("Yeni Duet anahtarı hazır; eski anahtar artık kabul edilmez. claude.ai'deki bağlayıcıyı silip yeni adresle yeniden ekle.");
        var dns = TailscaleCheck.DnsName(tailscale, tailscaleExe, output);
        if (dns != null) PrintAddress(dns, key);
        else output.WriteLine($"Anahtar: {key}. Adres: https://<bilgisayarın Tailscale adı>/mcp/{key}");
        return key;
    }
}
