using System.Text.Json;
using System.Text.Json.Nodes;
using IzBridge.Phone;

namespace IzBridge.Core;

/// <summary>
/// The bridge's numbers. Session limits come from İz's <c>tracking.json</c> (a copy beside the executable), the
/// bridge's own numbers from its <c>bridge</c> section (claude-bridge.md section 4). Every value has a range; a missing,
/// malformed or out-of-range value keeps its default and is logged. The phone's adb serial comes from the
/// <see cref="PhoneSerialVariable"/> environment variable instead: tracking.json also ships inside the app, so it
/// carries no device id.
/// </summary>
public sealed record BridgeConfig
{
    /// <summary>The environment variable that holds the phone's adb serial.</summary>
    public const string PhoneSerialVariable = "IZ_PHONE_SERIAL";

    /// <summary>What the bridge says when a USB step needs the phone and no serial is set.</summary>
    public const string PhoneSerialMissing =
        "the phone's adb serial is not set: set the environment variable " + PhoneSerialVariable + " to the serial `adb devices` shows";

    public int MaxRangeDays { get; init; } = 92;
    public int MaxFoodResults { get; init; } = 20;
    public int NoteMaxChars { get; init; } = 500;
    public int OpsKeepDays { get; init; } = 180;
    public int FullKeepCount { get; init; } = 30;
    public int FullBackupMaxAgeDays { get; init; } = 7;
    public int LocalPort { get; init; } = 47801;
    public int DuetPort { get; init; } = 47802;
    /// <summary>The phone entry (claude-bridge.md section 7): loopback port, Serve's tailnet port, body limit, ops per
    /// round, and whether Serve's identity header is required (off only for a trial without Serve).</summary>
    public int PhonePort { get; init; } = 47803;
    public int ServePort { get; init; } = 8443;
    public int SyncMaxBytes { get; init; } = 50 * 1024 * 1024;
    public int SyncMaxOps { get; init; } = 50;
    public bool PhoneRequireIdentityHeader { get; init; } = true;
    /// <summary>How long <c>phone pair</c> waits for İz's trial round, and how often it reads <c>pair</c> (seconds).</summary>
    public int PairWaitSeconds { get; init; } = 30;
    public int PairPollSeconds { get; init; } = 2;
    /// <summary>How often the server reads Funnel's real state (claude-bridge.md section 7, "Claude bağlantısı İz'de"; minutes).</summary>
    public int DuetCheckMinutes { get; init; } = 10;
    public int OpenLimitHoursDefault { get; init; } = 6;
    public IReadOnlyDictionary<string, int> OpenLimitHoursByKey { get; init; } = new Dictionary<string, int> { ["sleep"] = 20 };
    /// <summary>The adb serial of the one phone the bridge talks to; null turns the USB path off (the tailnet still works).</summary>
    public string? PhoneSerial { get; init; }

    public static readonly (int Min, int Max) MaxRangeDaysRange = (1, 366);
    public static readonly (int Min, int Max) MaxFoodResultsRange = (1, 100);
    public static readonly (int Min, int Max) NoteMaxCharsRange = (1, 5000);
    public static readonly (int Min, int Max) OpsKeepDaysRange = (7, 3650);
    public static readonly (int Min, int Max) FullKeepCountRange = (3, 365);
    public static readonly (int Min, int Max) FullBackupMaxAgeDaysRange = (1, 30);
    public static readonly (int Min, int Max) PortRange = (1024, 65535);
    public static readonly (int Min, int Max) OpenLimitRange = (1, 48);
    /// <summary>Serve listens on the tailnet, not on this computer: any TCP port (443 among them).</summary>
    public static readonly (int Min, int Max) ServePortRange = (1, 65535);
    /// <summary>1-200 MB (claude-bridge.md section 7, "Telefon girişi").</summary>
    public static readonly (int Min, int Max) SyncMaxBytesRange = (1024 * 1024, 200 * 1024 * 1024);
    public static readonly (int Min, int Max) SyncMaxOpsRange = (1, 1000);
    public static readonly (int Min, int Max) PairWaitRange = (5, 300);
    public static readonly (int Min, int Max) PairPollRange = (1, 30);
    public static readonly (int Min, int Max) DuetCheckMinutesRange = (1, 60);

    public int OpenLimitHours(string? builtinKey) =>
        builtinKey != null && OpenLimitHoursByKey.TryGetValue(builtinKey, out var h) ? h : OpenLimitHoursDefault;

    /// <summary>This config with the phone serial from <paramref name="value"/> (the environment variable's value).
    /// Unset or blank leaves the USB path off; a value that is not a valid serial is logged and left out.</summary>
    public BridgeConfig WithPhoneSerial(string? value, Action<string> log)
    {
        var serial = value?.Trim();
        if (string.IsNullOrEmpty(serial)) return this with { PhoneSerial = null };
        if (AdbCommand.IsValidSerial(serial)) return this with { PhoneSerial = serial };
        log($"{PhoneSerialVariable} is not 1-64 characters of [A-Za-z0-9._:-]; the USB path is off");
        return this with { PhoneSerial = null };
    }

    /// <summary>Parses tracking.json text; <paramref name="text"/> null means the file is missing.</summary>
    public static BridgeConfig Parse(string? text, Action<string> log)
    {
        var d = new BridgeConfig();
        if (text == null) { log("tracking.json missing; using defaults"); return d; }
        JsonObject root;
        try { root = JsonNode.Parse(text) as JsonObject ?? throw new FormatException("top level is not an object"); }
        catch (Exception e) when (e is JsonException or FormatException) { log($"tracking.json unreadable ({e.Message}); using defaults"); return d; }

        int Int(JsonObject? obj, string key, string path, (int Min, int Max) range, int fallback)
        {
            var node = obj?[key];
            if (node == null) return fallback;
            if (node is JsonValue v && v.TryGetValue<int>(out var i) && i >= range.Min && i <= range.Max) return i;
            log($"{path} = {node.ToJsonString()} is not an integer in {range.Min}..{range.Max}; using default {fallback}");
            return fallback;
        }

        var limits = (root["sessions"] as JsonObject)?["openLimitHours"] as JsonObject;
        var byKey = new Dictionary<string, int>(d.OpenLimitHoursByKey);
        if (limits != null)
            foreach (var (key, _) in limits)
                if (key != "default") byKey[key] = Int(limits, key, $"sessions.openLimitHours.{key}", OpenLimitRange, byKey.GetValueOrDefault(key, d.OpenLimitHoursDefault));

        var b = root["bridge"] as JsonObject;
        int BridgeInt(string key, (int Min, int Max) range, int fallback) => Int(b, key, $"bridge.{key}", range, fallback);
        bool BridgeBool(string key, bool fallback)
        {
            var node = b?[key];
            if (node == null) return fallback;
            if (node is JsonValue v && v.TryGetValue<bool>(out var x)) return x;
            log($"bridge.{key} = {node.ToJsonString()} is not true or false; using default {fallback}");
            return fallback;
        }
        return new BridgeConfig
        {
            OpenLimitHoursDefault = Int(limits, "default", "sessions.openLimitHours.default", OpenLimitRange, d.OpenLimitHoursDefault),
            OpenLimitHoursByKey = byKey,
            MaxRangeDays = BridgeInt("maxRangeDays", MaxRangeDaysRange, d.MaxRangeDays),
            MaxFoodResults = BridgeInt("maxFoodResults", MaxFoodResultsRange, d.MaxFoodResults),
            NoteMaxChars = BridgeInt("noteMaxChars", NoteMaxCharsRange, d.NoteMaxChars),
            OpsKeepDays = BridgeInt("opsKeepDays", OpsKeepDaysRange, d.OpsKeepDays),
            FullKeepCount = BridgeInt("fullKeepCount", FullKeepCountRange, d.FullKeepCount),
            FullBackupMaxAgeDays = BridgeInt("fullBackupMaxAgeDays", FullBackupMaxAgeDaysRange, d.FullBackupMaxAgeDays),
            LocalPort = BridgeInt("localPort", PortRange, d.LocalPort),
            DuetPort = BridgeInt("duetPort", PortRange, d.DuetPort),
            PhonePort = BridgeInt("phonePort", PortRange, d.PhonePort),
            ServePort = BridgeInt("servePort", ServePortRange, d.ServePort),
            SyncMaxBytes = BridgeInt("syncMaxBytes", SyncMaxBytesRange, d.SyncMaxBytes),
            SyncMaxOps = BridgeInt("syncMaxOps", SyncMaxOpsRange, d.SyncMaxOps),
            PhoneRequireIdentityHeader = BridgeBool("phoneRequireIdentityHeader", d.PhoneRequireIdentityHeader),
            PairWaitSeconds = BridgeInt("pairWaitSeconds", PairWaitRange, d.PairWaitSeconds),
            PairPollSeconds = BridgeInt("pairPollSeconds", PairPollRange, d.PairPollSeconds),
            DuetCheckMinutes = BridgeInt("duetCheckMinutes", DuetCheckMinutesRange, d.DuetCheckMinutes),
        };
    }
}
