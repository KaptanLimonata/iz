using System.Text.Json.Nodes;
using IzBridge.Phone;
using IzBridge.Storage;

namespace IzBridge.Core;

/// <summary>
/// <c>IzBridge.exe phone pair</c> and <c>phone off</c> (claude-bridge.md section 7, "Eşleştirme"). Pair, with the
/// phone on USB: checks Tailscale as <c>setup</c> does, makes a new phone key, opens Tailscale Serve from
/// <see cref="BridgeConfig.ServePort"/> to the phone entry, removes the <c>phone-off</c> mark, writes
/// <c>{"host","port","key"}</c> to İz's <c>pair</c> path (stdin, never the command line) and waits for İz's trial round in
/// the <c>pair</c> read. The write clears İz's <c>lastSyncAt</c> and <c>lastError</c> (İz's side of the contract), so any
/// value read after it is the trial round's: the phone's clock is never compared with this computer's. The key is
/// never printed or logged; a failed write to the phone puts the old key back.
/// Off closes Serve and leaves the mark the server reads on every request. <see cref="CheckName"/> compares this
/// computer's tailnet name with the paired one (the server's start).
/// </summary>
public sealed class PhoneControl(DataStore store, ICommandRunner tailscale, IPhone phone, BridgeConfig cfg, int funnelPort, TextWriter output, Action<TimeSpan> sleep, string tailscaleExe = "tailscale")
{
    public int Pair()
    {
        if (cfg.ServePort == funnelPort)
        {
            output.WriteLine($"servePort ({cfg.ServePort}) Duet tünelinin funnelPort'uyla aynı; Tailscale ikisini aynı bağlantı noktasında açmaz. tracking.json'da bridge.servePort'u değiştir.");
            return 1;
        }
        var dns = TailscaleCheck.DnsName(tailscale, tailscaleExe, output);
        if (dns == null) return 1;
        if (!phone.IsConnected())
        {
            output.WriteLine("Telefon USB ile bağlı değil. Telefonu kabloyla tak, sonra bu komutu yeniden çalıştır.");
            return 1;
        }
        var serve = TailscaleCheck.Try(tailscale, tailscaleExe, "serve", "--bg", $"--https={cfg.ServePort}", $"http://127.0.0.1:{cfg.PhonePort}");
        if (serve is not { Code: 0 })
        {
            output.WriteLine("Tailscale Serve açılamadı: " + (serve?.Output.Trim() ?? "tailscale çalışmadı"));
            return 1;
        }

        var oldKey = store.ReadToken("phone");
        var wasOff = store.PhoneOff;
        var key = DataStore.NewToken();
        store.SetToken("phone", key);          // before the write: İz's trial round comes with the new key
        store.SetPhoneOff(false);
        try
        {
            phone.Write(ProviderContract.Pair, new JsonObject { ["host"] = dns, ["port"] = cfg.ServePort, ["key"] = key }.ToJsonString());
        }
        catch (PhoneUnavailableException)
        {
            store.SetToken("phone", oldKey);
            store.SetPhoneOff(wasOff);
            output.WriteLine("Eşleştirme telefona yazılamadı; önceki eşleştirme geçerli. Telefonun kilidini açıp yeniden dene.");
            store.Log("phone pair: the write to the phone failed; the old key stays");
            return 1;
        }
        store.SetPhoneHost(dns);
        store.Log($"phone pair: serve {cfg.ServePort} -> 127.0.0.1:{cfg.PhonePort}, key written to the phone");
        output.WriteLine($"Eşleştirildi: {dns}:{cfg.ServePort}. İz'in deneme turu bekleniyor...");

        TimeSpan wait = TimeSpan.FromSeconds(cfg.PairWaitSeconds), poll = TimeSpan.FromSeconds(cfg.PairPollSeconds);
        for (var waited = TimeSpan.Zero; ; waited += poll)
        {
            JsonNode? state = null;
            try { state = JsonNode.Parse(phone.Read(ProviderContract.Pair)); }
            catch (Exception e) when (e is PhoneUnavailableException or System.Text.Json.JsonException) { }
            if (state?["lastSyncAt"] is JsonValue at && at.TryGetValue<long>(out var ms))
            {
                output.WriteLine($"İz'in deneme turu geldi ({DateTimeOffset.FromUnixTimeMilliseconds(ms).ToLocalTime():HH:mm:ss}). Eşitleme açık.");
                return 0;
            }
            if (state?["lastError"] is JsonValue err && err.TryGetValue<string>(out var message))
            {
                output.WriteLine($"İz'in deneme turu başarısız: {message}. `IzBridge.exe serve` çalışıyor mu, telefonda Tailscale açık mı?");
                return 1;
            }
            if (waited >= wait)
            {
                output.WriteLine($"İz'in deneme turu {wait.TotalSeconds:0} sn içinde gelmedi. İz'i açıp bekle; `IzBridge.exe serve` çalışıyor mu, telefonda Tailscale açık mı?");
                return 1;
            }
            sleep(poll);
        }
    }

    public int Off()
    {
        var off = TailscaleCheck.Try(tailscale, tailscaleExe, "serve", $"--https={cfg.ServePort}", "off");
        store.SetPhoneOff(true);
        output.WriteLine(off is { Code: 0 } ? "Tailscale Serve kapandı; telefon girişi kapalı." : "Serve kapatılamadı ya da Tailscale yok; telefon girişi yine de kapalı.");
        store.Log($"phone off (serve {(off is { Code: 0 } ? "off" : "not reached")})");
        return 0;
    }

    /// <summary>A notice when this computer's tailnet name is not the paired one (MagicDNS follows the device name);
    /// null when never paired, the same, or Tailscale cannot be asked.</summary>
    public string? CheckName()
    {
        var paired = store.PhoneHost;
        if (paired == null) return null;
        var now = TailscaleCheck.DnsName(tailscale, tailscaleExe, null);
        if (now == null || now == paired) return null;
        return "Bilgisayarın tailnet adı eşleştirmeden sonra değişti; telefon eski ada gönderiyor. Telefonu USB ile takıp `IzBridge.exe phone pair` çalıştır (yeniden eşleştir).";
    }
}
