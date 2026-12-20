using System.Globalization;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace IzBridge.Storage;

/// <summary>
/// Entry tokens (<c>token-NAME</c>, encrypted), the marks the entries read on every request (<c>duet-off</c>,
/// <c>phone-off</c>: empty files), the paired tailnet name, İz's last Duet request and access, and the two logs.
/// </summary>
public sealed partial class DataStore
{
    private const string DuetOffMark = "duet-off";
    private const string PhoneOffMark = "phone-off";

    private string TokenPath(string name) => Path.Combine(root, "token-" + name);

    /// <summary>An entry token (256 random bits, base64url), created on first use and kept encrypted.</summary>
    public string GetOrCreateToken(string name)
    {
        lock (_gate)
        {
            if (ReadProtected(TokenPath(name)) is { } existing) return Encoding.UTF8.GetString(existing);
            var token = NewToken();
            WriteProtected(TokenPath(name), Encoding.UTF8.GetBytes(token));
            return token;
        }
    }

    /// <summary>An entry token if there is one; never creates it (the phone token exists only after <c>phone pair</c>).</summary>
    public string? ReadToken(string name)
    {
        lock (_gate) return ReadProtected(TokenPath(name)) is { } b ? Encoding.UTF8.GetString(b) : null;
    }

    /// <summary>Writes an entry token; null deletes it.</summary>
    public void SetToken(string name, string? token)
    {
        lock (_gate)
        {
            if (token == null) File.Delete(TokenPath(name));
            else WriteProtected(TokenPath(name), Encoding.UTF8.GetBytes(token));
        }
    }

    public static string NewToken() =>
        Convert.ToBase64String(RandomNumberGenerator.GetBytes(32)).TrimEnd('=').Replace('+', '-').Replace('/', '_');

    public string RotateToken(string name)
    {
        lock (_gate) File.Delete(TokenPath(name));
        return GetOrCreateToken(name);
    }

    private bool HasMark(string mark) => File.Exists(Path.Combine(root, mark));

    private void SetMark(string mark, bool on)
    {
        Directory.CreateDirectory(root);
        var path = Path.Combine(root, mark);
        lock (_gate) { if (on) File.WriteAllText(path, ""); else File.Delete(path); }
    }

    /// <summary>The mark of <c>duet off</c>: while it is there the Duet entry refuses every request.</summary>
    public bool DuetOff => HasMark(DuetOffMark);
    public void SetDuetOff(bool off) => SetMark(DuetOffMark, off);

    /// <summary>The mark of <c>phone off</c>: while it is there the phone entry refuses every request.</summary>
    public bool PhoneOff => HasMark(PhoneOffMark);
    public void SetPhoneOff(bool off) => SetMark(PhoneOffMark, off);

    /// <summary>The tailnet name written to the phone by the last <c>phone pair</c> (encrypted: it names the user's computer).</summary>
    public string? PhoneHost
    {
        get { lock (_gate) return ReadProtected(Path.Combine(root, "phone-host")) is { } b ? Encoding.UTF8.GetString(b) : null; }
    }

    public void SetPhoneHost(string host)
    {
        lock (_gate) WriteProtected(Path.Combine(root, "phone-host"), Encoding.UTF8.GetBytes(host));
    }

    /// <summary>The last Duet request that passed the key and the address and got 200 (UTC ms); the file holds only that
    /// moment, so a restarted server still knows it (claude-bridge.md section 7, "Claude bağlantısı İz'de").</summary>
    public long? DuetLast
    {
        get
        {
            var path = Path.Combine(root, "duet-last");
            lock (_gate) return File.Exists(path) && long.TryParse(File.ReadAllText(path).Trim(), NumberStyles.None, CultureInfo.InvariantCulture, out var ms) ? ms : null;
        }
    }

    public void SetDuetLast(long ms)
    {
        Directory.CreateDirectory(root);
        lock (_gate) File.WriteAllText(Path.Combine(root, "duet-last"), ms.ToString(CultureInfo.InvariantCulture));
    }

    /// <summary>İz's last applied Duet request: <c>{"id","want","result","at"}</c>; no key, no address.</summary>
    public JsonObject? LoadDuetRequest()
    {
        var path = Path.Combine(root, "duet-request");
        lock (_gate)
        {
            if (!File.Exists(path)) return null;
            try { return JsonNode.Parse(File.ReadAllText(path)) as JsonObject; }
            catch (JsonException) { return null; }
        }
    }

    public void SaveDuetRequest(JsonObject request)
    {
        Directory.CreateDirectory(root);
        lock (_gate) File.WriteAllText(Path.Combine(root, "duet-request"), request.ToJsonString());
    }

    public void Log(string line) => Append("log.txt", line);
    public void Access(string line) => Append("access.log", line);

    private void Append(string file, string line)
    {
        Directory.CreateDirectory(root);
        lock (_gate) File.AppendAllText(Path.Combine(root, file), $"{clock.GetUtcNow():O} {line}\n");
    }
}
