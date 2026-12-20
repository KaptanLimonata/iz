using IzBridge.Core;
using IzBridge.Http;
using IzBridge.Phone;
using IzBridge.Storage;

namespace IzBridge;

/// <summary>
/// <c>IzBridge.exe [--data DIR] [--adb PATH] COMMAND</c>; the commands are in <see cref="Usage"/>. The data folder
/// defaults to %LOCALAPPDATA%\IzBridge (claude-bridge.md section 2). The phone's adb serial comes from the
/// <see cref="BridgeConfig.PhoneSerialVariable"/> environment variable; only the commands that need the phone on USB
/// refuse to run without it.
/// </summary>
public static class Cli
{
    private const string Usage = "kullanım: IzBridge.exe [--data DIR] [--adb PATH] serve | token local|duet | undo REQUESTID | restore full-YYYY-MM-DD|v02-cleanup-YYYY-MM-DD | backup export ZIP | cleanup-v02 | restore-trackers v02-cleanup-YYYY-MM-DD [ALAN ...] | setup | duet off | duet rotate-key | phone pair | phone off";

    private const string SerialMissingMessage =
        "Telefonun adb seri numarası ayarlı değil. `adb devices` çıktısındaki seri numarasını " + BridgeConfig.PhoneSerialVariable +
        " ortam değişkenine yaz (örnek: setx " + BridgeConfig.PhoneSerialVariable + " SERİ), yeni bir terminal açıp komutu yeniden çalıştır.";

    private static readonly TimeSpan PollInterval = TimeSpan.FromSeconds(30);

    public static int Run(string[] args)
    {
        var rest = new List<string>(args);
        string Option(string name, string fallback)
        {
            var i = rest.IndexOf(name);
            if (i < 0 || i + 1 >= rest.Count) return fallback;
            var v = rest[i + 1];
            rest.RemoveRange(i, 2);
            return v;
        }
        var localAppData = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
        var dataDir = Option("--data", Path.Combine(localAppData, "IzBridge"));
        var sdkAdb = Path.Combine(localAppData, "Android", "Sdk", "platform-tools", "adb.exe");
        var adb = Option("--adb", File.Exists(sdkAdb) ? sdkAdb : "adb");

        var store = new DataStore(dataDir, new DpapiProtector(), TimeProvider.System);
        var trackingJson = Path.Combine(AppContext.BaseDirectory, "tracking.json");
        var cfg = BridgeConfig.Parse(File.Exists(trackingJson) ? File.ReadAllText(trackingJson) : null, store.Log)
            .WithPhoneSerial(Environment.GetEnvironmentVariable(BridgeConfig.PhoneSerialVariable), store.Log);
        var phone = new AdbPhone(adb, cfg.PhoneSerial);
        var bridge = new Bridge(new PhoneClient(phone), store, store, cfg, TimeProvider.System);

        // the commands that only work with the phone on USB: a clear refusal instead of "not connected"
        int Usb(Func<PhoneClient, int> command)
        {
            if (cfg.PhoneSerial != null) return command(new PhoneClient(phone));
            Console.Error.WriteLine(SerialMissingMessage);
            return 1;
        }

        switch (rest)
        {
            case ["serve"]:
                return Serve(bridge, store, cfg, phone);
            case ["token", "local" or "duet"]:
                Console.WriteLine(store.GetOrCreateToken(rest[1]));
                return 0;
            case ["undo", var id]:
            {
                var r = bridge.Undo(id);
                Console.WriteLine($"{r.Result} {r.RequestId} {r.Message}");
                return r.Result is "applied" or "queued" ? 0 : 1;
            }
            // the Duet tunnel (claude-bridge.md section 4): only the user runs these
            case ["setup"]:
                return DuetControl(store, cfg).Setup();
            case ["duet", "off"]:
                return DuetControl(store, cfg).Off();
            case ["duet", "rotate-key"]:
                DuetControl(store, cfg).RotateKey();
                return 0;
            // the phone entry (claude-bridge.md section 7): only the user runs these; pair needs the phone on USB
            case ["phone", "pair"]:
                return Usb(_ => PhoneControl(store, cfg, phone).Pair());
            case ["phone", "off"]:
                return PhoneControl(store, cfg, phone).Off();
            case ["restore", var name]:
                return Usb(p => FullRestore.Run(p, store, name, Console.In, Console.Out, bridge.RefreshSnapshot));
            // the v0.2 cleanup (tracking.md section 1): only the user runs these, from this computer; not Claude's tools
            case ["cleanup-v02"]:
                return Usb(p => new V02Cleanup(p, store, Console.In, Console.Out).Run());
            case ["restore-trackers", var name, .. var names]:
                return Usb(p => new V02Cleanup(p, store, Console.In, Console.Out).RestoreTrackers(name, names));
            case ["backup", "export", var zip]:
                var zipPath = Path.GetFullPath(zip);
                store.ExportBackups(zipPath);
                Console.WriteLine($"yazıldı: {zipPath}");
                return 0;
            default:
                Console.Error.WriteLine(Usage);
                return 2;
        }
    }

    private static DuetConfig DuetSettings(DataStore store)
    {
        var path = Path.Combine(AppContext.BaseDirectory, "duet.json");
        return DuetConfig.Parse(File.Exists(path) ? File.ReadAllText(path) : null, store.Log);
    }

    private static string TailscaleExe()
    {
        var installed = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles), "Tailscale", "tailscale.exe");
        return File.Exists(installed) ? installed : "tailscale";
    }

    private static DuetControl DuetControl(DataStore store, BridgeConfig cfg) =>
        new(store, new ProcessRunner(), DuetSettings(store), cfg.DuetPort, Console.Out, TailscaleExe());

    private static PhoneControl PhoneControl(DataStore store, BridgeConfig cfg, IPhone phone) =>
        new(store, new ProcessRunner(), phone, cfg, DuetSettings(store).FunnelPort, Console.Out, Thread.Sleep, TailscaleExe());

    private static int Serve(Bridge bridge, DataStore store, BridgeConfig cfg, IPhone phone)
    {
        var duetSettings = DuetSettings(store);
        var options = new EntryOptions(cfg.LocalPort, cfg.DuetPort, store.GetOrCreateToken("local"), () => store.DuetOff ? null : store.GetOrCreateToken("duet"), duetSettings,
            cfg.PhonePort, () => store.PhoneOff ? null : store.ReadToken("phone"), cfg.PhoneRequireIdentityHeader, cfg.SyncMaxBytes,
            DuetAccessed: () => store.SetDuetLast(DateTimeOffset.UtcNow.ToUnixTimeMilliseconds()));
        var duetLink = new DuetLink(store, new ProcessRunner(), duetSettings, cfg.DuetPort, TimeProvider.System, cfg.DuetCheckMinutes, TailscaleExe());
        bridge.Duet = duetLink;
        var app = BridgeHost.Build(options, bridge, store.Access);
        if (cfg.PhoneSerial == null) store.Log($"serve: {BridgeConfig.PhoneSerialVariable} is not set; the USB path is off");
        var poller = new Poller(bridge, store, duetLink, () => PhoneControl(store, cfg, phone).CheckName());
        using var timer = new Timer(_ => poller.Tick(), null, TimeSpan.Zero, PollInterval);
        store.Log($"serve on 127.0.0.1:{cfg.LocalPort}, 127.0.0.1:{cfg.DuetPort} and 127.0.0.1:{cfg.PhonePort}");
        app.Run();
        return 0;
    }

    /// <summary>
    /// The server's timer. The phone comes and goes: on a new USB connection it takes an overdue full backup and
    /// refreshes the snapshot, and while connected it sends the queue. It also compares the paired tailnet name with
    /// this computer's (claude-bridge.md section 7, "Hedef adı") at start and after each <c>phone pair</c>, so the
    /// notice clears once the user pairs again, and reads Funnel's state when <see cref="DuetLink.Tick"/> says so.
    /// </summary>
    private sealed class Poller(Bridge bridge, DataStore store, DuetLink duetLink, Func<string?> checkName)
    {
        private bool _wasConnected;
        private bool _nameChecked;
        private string? _checkedHost;

        public void Tick()
        {
            try
            {
                CheckPairedName();
                try { duetLink.Tick(); } catch (Exception e) { store.Log($"duet check: {e.GetType().Name}"); }
                var connected = bridge.PhoneConnected;
                if (connected && !_wasConnected)
                {
                    bridge.FullBackupIfOld();
                    bridge.RefreshSnapshot();
                }
                if (connected && bridge.QueueLength > 0) store.Log($"queue: {bridge.DrainQueue()} applied");
                _wasConnected = connected;
            }
            catch (Exception e) { store.Log($"poll: {e.GetType().Name}"); }
        }

        private void CheckPairedName()
        {
            var host = store.PhoneHost;
            if (_nameChecked && host == _checkedHost) return;
            bridge.PhoneNotice = checkName();
            if (bridge.PhoneNotice != null) store.Log("phone: the tailnet name differs from the paired one; run phone pair again");
            (_nameChecked, _checkedHost) = (true, host);
        }
    }
}
